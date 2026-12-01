package com.thock.keyboard;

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
import android.provider.MediaStore.Images.Media;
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
    // Notifications can name a concrete volume or its Files collection, while the query
    // uses the merged external Images collection. Watch the common MediaStore ancestor.
    private static final Uri MEDIA_CHANGES = Uri.parse("content://" + android.provider.MediaStore.AUTHORITY);
    private static final int JOB = 8314;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Executor worker = Executors.newSingleThreadExecutor();
    private static ContentObserver observer;
    private static boolean queued;
    private static volatile long revision;
    private JobParameters running;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("auto_screenshots", MODE_PRIVATE);
    }

    private static String permission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean("enabled", false)
                && c.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean active(Context c) {
        return enabled(c) && new Prefs(c).getClipboard();
    }

    static synchronized void reset(Context c) {
        revision++;
        prefs(c).edit().putLong("since", System.currentTimeMillis()).remove("checked").apply();
    }

    static void configure(Context c, boolean on) {
        reset(c);
        prefs(c).edit().putBoolean("enabled", on).apply();
        refresh(c);
    }

    /** Keep observing with the application context when the IME window closes. */
    static void refresh(Context context) {
        Context c = context.getApplicationContext();
        // An update keeps the old persisted picker grant until the app releases it.
        SharedPreferences legacy = c.getSharedPreferences("screenshot_folder", MODE_PRIVATE);
        String tree = legacy.getString("tree", null);
        if (tree != null) {
            try {
                c.getContentResolver().releasePersistableUriPermission(android.net.Uri.parse(tree),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException alreadyReleased) { /* The user may have revoked it. */ }
            legacy.edit().clear().apply();
        }
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        if (!active(c)) {
            if (observer != null) c.getContentResolver().unregisterContentObserver(observer);
            observer = null;
            if (jobs.getPendingJob(JOB) != null) jobs.cancel(JOB);
            return;
        }
        if (observer == null) {
            observer = new ContentObserver(main) {
                @Override public void onChange(boolean self, Uri uri) { enqueue(c); }
            };
            c.getContentResolver().registerContentObserver(MEDIA_CHANGES, true, observer);
        }
        JobInfo job = jobs.getPendingJob(JOB);
        if (job == null || job.getTriggerContentUris() == null
                || job.getTriggerContentUris().length != 1
                || !MEDIA_CHANGES.equals(job.getTriggerContentUris()[0].getUri())) schedule(c);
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
        c.getSystemService(JobScheduler.class).schedule(job);
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!active(this)) return false;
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

    private static void scan(Context c) {
        if (!active(c)) return;
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis() / 1000;
        long token, lower;
        Set<String> seen;
        synchronized (AutoScreenshots.class) {
            token = revision;
            lower = Math.max(p.getLong("since", System.currentTimeMillis()) / 1000,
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
                new String[]{Media._ID, Media.DATE_ADDED, Media.SIZE}, where, args,
                Media.DATE_ADDED + " ASC, " + Media._ID + " ASC")) {
            if (rows == null) return;
            while (rows.moveToNext()) {
                long id = rows.getLong(0), time = rows.getLong(1);
                String key = time + "/" + id;
                if (rows.getLong(2) <= 0) continue;
                synchronized (AutoScreenshots.class) { if (token != revision) return; }
                if (!active(c)) return;
                if (!seen.contains(key) && !MixedClips.importScreenshot(c,
                        ContentUris.withAppendedId(IMAGES, id), time * 1000, () -> token == revision && active(c))) continue;
                if (time >= now - 120) recent.add(key);
            }
            synchronized (AutoScreenshots.class) {
                if (token == revision) p.edit().putLong("checked", now).putStringSet("seen", recent).apply();
            }
        } catch (RuntimeException ex) {
            Log.w("ThockClip", "Screenshot media index unavailable", ex);
        }
    }

    public static final class PermissionActivity extends Activity {
        static void enable(Activity owner) {
            owner.startActivity(new Intent(owner, PermissionActivity.class));
        }

        @Override protected void onCreate(Bundle saved) {
            super.onCreate(saved);
            if (saved != null) return;
            if (checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED) finishRequest();
            else requestPermissions(Build.VERSION.SDK_INT >= 34
                    ? new String[]{permission(), "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"}
                    : new String[]{permission()}, 1);
        }

        @Override public void onRequestPermissionsResult(int request, String[] names, int[] grants) {
            super.onRequestPermissionsResult(request, names, grants);
            if (request == 1) finishRequest();
        }

        private void finishRequest() {
            boolean granted = checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED;
            configure(this, granted);
            Toast.makeText(this, granted ? "새 스크린샷을 클립보드에도 저장해요"
                    : "자동 저장을 쓰려면 앱 권한에서 사진 전체 접근을 허용해 주세요", Toast.LENGTH_LONG).show();
            finish();
        }
    }
}
