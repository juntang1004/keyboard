package io.github.juntang1004.ttkeyboard;

// Ported from the user-authored keyboard/source implementation at ef84a7c.

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore.Images.Media;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Copies newly published screenshot images from the shared media index. */
public final class AutoScreenshots extends JobService {
    private static final Uri IMAGES = Media.EXTERNAL_CONTENT_URI;
    private static final int JOB = 8314;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor worker = Executors.newSingleThreadExecutor();
    private static ContentObserver observer;
    private static boolean queued;
    private static volatile long revision;
    private JobParameters running;

    static synchronized void resetAfterClear(Context c) {
        revision++;
        SharedPreferences.Editor editor = prefs(c).edit().remove("checked").remove("seen");
        if (active(c)) editor.putLong("since", System.currentTimeMillis());
        else editor.remove("since");
        editor.apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("auto_screenshots", MODE_PRIVATE);
    }

    private static boolean active(Context c) {
        return ImageClipboardSettings.enabled(c) && ImageClipboardSettings.screenshotsEnabled(c)
                && ImageClipboardSettings.hasFullPhotoAccess(c) && !ImageClipboardSettings.editorBlocked(c);
    }

    /** Initialize the time floor once, even on upgrades that never used gallery capture. */
    private static synchronized boolean prepare(Context c) {
        SharedPreferences p = prefs(c);
        boolean collecting = active(c);
        if (collecting != p.contains("since")) {
            revision++;
            SharedPreferences.Editor e = p.edit().remove("checked").remove("seen");
            if (collecting) e.putLong("since", System.currentTimeMillis());
            else e.remove("since");
            e.apply();
        }
        return collecting;
    }

    /** Keep observing with the application context when the IME window closes. */
    static synchronized void refresh(Context context) {
        Context c = context.getApplicationContext();
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (!prepare(c)) {
            if (observer != null) {
                try { c.getContentResolver().unregisterContentObserver(observer); }
                catch (SecurityException ignored) { /* Access was already revoked. */ }
            }
            observer = null;
            if (jobs.getPendingJob(JOB) != null) jobs.cancel(JOB);
            return;
        }
        if (observer == null) {
            ContentObserver next = new ContentObserver(main) {
                @Override public void onChange(boolean self, Uri uri) { enqueue(c); }
            };
            try {
                c.getContentResolver().registerContentObserver(IMAGES, true, next);
                observer = next;
            } catch (SecurityException unavailable) { return; }
        }
        JobInfo pending = jobs.getPendingJob(JOB);
        JobInfo.TriggerContentUri[] triggers = pending == null ? null : pending.getTriggerContentUris();
        if (triggers == null || triggers.length != 1 || !IMAGES.equals(triggers[0].getUri())) schedule(c);
        enqueue(c);
    }

    private static void enqueue(Context c) {
        if (queued) return;
        queued = true;
        main.postDelayed(() -> {
            worker.execute(() -> scan(c));
            queued = false;
        }, 120);
    }

    private static void schedule(Context c) {
        JobInfo job = new JobInfo.Builder(JOB, new ComponentName(c, AutoScreenshots.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(IMAGES,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(500).setTriggerContentMaxDelay(1000).build();
        try { c.getSystemService(JobScheduler.class).schedule(job); }
        catch (SecurityException | IllegalStateException unavailable) {
            // The live observer still handles changes if the system cannot queue a job.
        }
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!prepare(this)) return false;
        running = params;
        worker.execute(() -> {
            scan(getApplicationContext());
            main.post(() -> {
                if (running != params) return;
                running = null;
                if (active(this)) schedule(this);
                jobFinished(params, false);
            });
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        running = null;
        return active(this);
    }

    static void scan(Context c) {
        if (!prepare(c)) return;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis() / 1000;
        long token, lower, floor;
        Set<String> seen;
        synchronized (AutoScreenshots.class) {
            token = revision;
            floor = p.getLong("since", System.currentTimeMillis());
            lower = Math.max(floor / 1000,
                    Math.min(now, p.getLong("checked", 0)) - 120);
            seen = new HashSet<>(p.getStringSet("seen", Collections.emptySet()));
        }
        Set<String> recent = new HashSet<>();
        String bucket = Media.BUCKET_DISPLAY_NAME + " LIKE ?";
        String name = Media.DISPLAY_NAME + " LIKE ?";
        String where = Media.DATE_ADDED + " >= ? AND (" + bucket + " OR " + bucket + " OR "
                + bucket + " OR " + bucket + " OR " + name + " OR " + name + " OR " + name + ")";
        if (Build.VERSION.SDK_INT >= 29) where += " AND is_pending=0";
        if (Build.VERSION.SDK_INT >= 30) where += " AND is_trashed=0";
        String[] args = {Long.toString(lower), "screenshots", "screenshot", "스크린샷", "화면 캡처",
                "Screenshot%", "스크린샷%", "화면 캡처%"};
        try (Cursor rows = c.getContentResolver().query(IMAGES,
                new String[]{Media._ID, Media.DATE_ADDED, Media.SIZE, Media.DATE_TAKEN}, where, args,
                Media.DATE_ADDED + " ASC, " + Media._ID + " ASC")) {
            if (rows == null) return;
            while (rows.moveToNext()) {
                long id = rows.getLong(0), time = rows.getLong(1);
                String key = time + "/" + id;
                if (rows.getLong(2) <= 0 || !newSince(floor, time, rows.getLong(3))) continue;
                synchronized (AutoScreenshots.class) { if (token != revision) return; }
                if (!active(c)) return;
                long captured = rows.getLong(3);
                long imageTime = captured > 0 ? captured : time * 1000;
                if (!seen.contains(key) && !MixedClips.importScreenshot(c,
                        ContentUris.withAppendedId(IMAGES, id), imageTime, () -> token == revision && active(c))) continue;
                if (time >= now - 120) recent.add(key);
            }
            synchronized (AutoScreenshots.class) {
                if (token == revision) p.edit().putLong("checked", now).putStringSet("seen", recent).apply();
            }
        } catch (RuntimeException ex) {
            // Permission can change while the provider is serving a query.
        }
    }

    /** DATE_ADDED has second precision. Use capture milliseconds for its ambiguous boundary. */
    static boolean newSince(long floorMillis, long addedSeconds, long takenMillis) {
        if (addedSeconds < floorMillis / 1000) return false;
        if (takenMillis > 0 && takenMillis <= floorMillis) return false;
        return addedSeconds > floorMillis / 1000 || takenMillis > floorMillis;
    }
}
