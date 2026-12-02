package io.github.juntang1004.ttkeyboard;

// Ported from the user-authored DOROK 4.3.1 keyboard/source AutoScreenshots.java (a08f1aa).
// Adapters: Prefs.getClipboard() -> ImageClipboardSettings, 0.4 "screenshots"/"requested_photo_access"
// migration in prefs(), 0.4 private-editor gate in active(). Kept 0.4 hardening: SecurityException
// guards, DATE_TAKEN boundary check (newSince).

import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.MediaStore.Images.Media;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import android.util.Log;
import android.widget.Toast;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Copies newly published screenshot images from the shared media index. */
public final class AutoScreenshots extends JobService {
    private static final Uri IMAGES = Media.EXTERNAL_CONTENT_URI;
    // DOROK 4.0.4 (a276b5e): providers can notify Files or a concrete volume
    // while the screenshot query reads the merged external Images collection.
    private static final Uri MEDIA_CHANGES = Uri.parse("content://" + android.provider.MediaStore.AUTHORITY);
    private static final int JOB = 8314;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor worker = Executors.newSingleThreadExecutor();
    private static ContentObserver observer;
    private static boolean queued;
    private static volatile long revision;
    private JobParameters running;

    private static synchronized SharedPreferences prefs(Context c) {
        SharedPreferences p = c.getSharedPreferences("auto_screenshots", MODE_PRIVATE);
        // The folder picker was available in 0.5.5. Release only this app's old folder grant.
        SharedPreferences folder = c.getSharedPreferences("screenshot_folder", MODE_PRIVATE);
        String tree = folder.getString("tree", null);
        if (tree != null) {
            try {
                c.getContentResolver().releasePersistableUriPermission(Uri.parse(tree),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) { /* Already revoked. */ }
            folder.edit().clear().apply();
        }
        if (p.contains("combined_history")) return p;
        // 0.4 stored a separate screenshot choice next to the image switch.
        SharedPreferences old = ImageClipboardSettings.prefs(c);
        boolean configured = old.contains(ImageClipboardSettings.LEGACY_SCREENSHOTS);
        boolean wasOn = old.getBoolean(ImageClipboardSettings.LEGACY_SCREENSHOTS, false);
        boolean asked = c.getSharedPreferences("SettingsActivity", MODE_PRIVATE)
                .getBoolean("requested_photo_access", false);
        boolean granted = hasPhotoAccess(c);
        SharedPreferences.Editor e = p.edit().remove("enabled").putBoolean("combined_history", true);
        if (configured || asked) e.putBoolean("photo_requested", true);
        // Older builds also wrote false after a denied permission request. If access is
        // already granted, preserve an ambiguous old false until the user chooses inclusion.
        if (configured && !wasOn && granted) e.putBoolean("legacy_opt_out", true);
        if (!wasOn || !granted || !ImageClipboardSettings.enabled(c)) {
            e.remove("since").remove("checked").remove("seen");
        }
        e.apply();
        old.edit().remove(ImageClipboardSettings.LEGACY_SCREENSHOTS).apply();
        return p;
    }

    private static String permission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    static String[] requestedPermissions() {
        return Build.VERSION.SDK_INT >= 34
                ? new String[]{permission(), "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"}
                : new String[]{permission()};
    }

    static boolean hasPhotoAccess(Context c) {
        return c.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED;
    }

    // A previous explicit opt-out is honored until the user enables the combined history.
    static boolean previouslyDisabled(Context c) {
        return prefs(c).getBoolean("legacy_opt_out", false);
    }

    private static boolean active(Context c) {
        return ImageClipboardSettings.collecting(c) && hasPhotoAccess(c) && !previouslyDisabled(c);
    }

    static synchronized void reset(Context c) {
        revision++;
        prefs(c).edit().putLong("since", System.currentTimeMillis()).remove("checked").apply();
    }

    static synchronized void includeNewScreenshots(Context c) {
        reset(c);
        prefs(c).edit().remove("legacy_opt_out").apply();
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
                c.getContentResolver().registerContentObserver(MEDIA_CHANGES, true, next);
                observer = next;
            } catch (SecurityException unavailable) { /* The scheduled and visible-window scans still run. */ }
        }
        JobInfo pending = jobs.getPendingJob(JOB);
        JobInfo.TriggerContentUri[] triggers = pending == null ? null : pending.getTriggerContentUris();
        if (triggers == null || triggers.length != 1 || !MEDIA_CHANGES.equals(triggers[0].getUri())) schedule(c);
        enqueue(c);
    }

    static boolean checkRecent(Context context) {
        Context c = context.getApplicationContext();
        if (!active(c)) return false;
        enqueue(c);
        return true;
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
                .addTriggerContentUri(new JobInfo.TriggerContentUri(MEDIA_CHANGES,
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
                + bucket + " OR " + bucket + " OR " + name + " OR " + name + " OR " + name;
        List<String> args = new ArrayList<>(Arrays.asList(Long.toString(lower),
                "screenshots", "screenshot", "스크린샷", "화면 캡처",
                "Screenshot%", "스크린샷%", "화면 캡처%"));
        List<String> columns = new ArrayList<>(Arrays.asList(Media._ID, Media.DATE_ADDED, Media.DATE_TAKEN));
        if (Build.VERSION.SDK_INT >= 29) {
            where += " OR " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"
                    + " OR " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
            args.add("%/Screenshots/%");
            args.add("Screenshots/%");
            columns.add(MediaStore.MediaColumns.VOLUME_NAME);
        }
        where += ")";
        if (Build.VERSION.SDK_INT >= 29) where += " AND is_pending=0";
        if (Build.VERSION.SDK_INT >= 30) where += " AND is_trashed=0";
        try (Cursor rows = c.getContentResolver().query(IMAGES, columns.toArray(new String[0]),
                where, args.toArray(new String[0]), Media.DATE_ADDED + " ASC, " + Media._ID + " ASC")) {
            if (rows == null) return;
            while (rows.moveToNext()) {
                long id = rows.getLong(0), time = rows.getLong(1);
                String key = time + "/" + id;
                if (!newSince(floor, time, rows.getLong(2))) continue;
                synchronized (AutoScreenshots.class) { if (token != revision) return; }
                if (!active(c)) return;
                long captured = rows.getLong(2);
                long imageTime = captured > 0 ? captured : time * 1000;
                Uri collection = IMAGES;
                if (Build.VERSION.SDK_INT >= 29 && !rows.isNull(3))
                    collection = Media.getContentUri(rows.getString(3));
                if (!seen.contains(key) && !MixedClips.importScreenshot(c,
                        ContentUris.withAppendedId(collection, id), imageTime, () -> token == revision && active(c))) continue;
                if (time >= now - 120) recent.add(key);
            }
            synchronized (AutoScreenshots.class) {
                if (token == revision) p.edit().putLong("checked", now).putStringSet("seen", recent).apply();
            }
        } catch (RuntimeException ex) {
            Log.w("TTClip", "Screenshot media index unavailable", ex);
        }
    }

    /** DATE_ADDED has second precision. Use capture milliseconds for its ambiguous boundary. */
    static boolean newSince(long floorMillis, long addedSeconds, long takenMillis) {
        if (addedSeconds < floorMillis / 1000) return false;
        if (takenMillis > 0 && takenMillis <= floorMillis) return false;
        return addedSeconds > floorMillis / 1000 || takenMillis > floorMillis;
    }

    public static final class PermissionActivity extends Activity {
        static void requestIfNew(Activity owner) {
            if (!hasPhotoAccess(owner) && !prefs(owner).getBoolean("photo_requested", false)) request(owner);
        }

        static void request(Context owner) {
            Intent request = new Intent(owner, PermissionActivity.class);
            if (!(owner instanceof Activity)) request.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            owner.startActivity(request);
        }

        @Override protected void onCreate(Bundle saved) {
            super.onCreate(saved);
            if (saved != null) return;
            if (hasPhotoAccess(this)) { finishRequest(); return; }
            if (prefs(this).getBoolean("photo_requested", false)
                    && !shouldShowRequestPermissionRationale(permission())) {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
                finish();
                return;
            }
            prefs(this).edit().putBoolean("photo_requested", true).apply();
            requestPermissions(requestedPermissions(), 1);
        }

        @Override public void onRequestPermissionsResult(int request, String[] names, int[] grants) {
            super.onRequestPermissionsResult(request, names, grants);
            if (request == 1) finishRequest();
        }

        private void finishRequest() {
            boolean granted = hasPhotoAccess(this);
            if (granted) includeNewScreenshots(this);
            refresh(this);
            Toast.makeText(this, granted ? "새 스크린샷을 클립보드에도 저장해요"
                    : "새 스크린샷을 보관하려면 사진 전체 접근을 허용해 주세요", Toast.LENGTH_LONG).show();
            finish();
        }
    }
}
