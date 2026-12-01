package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/** Explicit, independent choices for clipboard events and newly published screenshots. */
final class ImageClipboardSettings {
    static final String ENABLED = "enabled";
    static final String SCREENSHOTS = "screenshots";
    private static final String BLOCKED = "private_editor";
    private static final String CLIP_FLOOR = "clipboard_start_ms";
    private static final String OBSERVED = "last_observed_clip_ms";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("image_clipboard_settings", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return prefs(c).getBoolean(ENABLED, false); }
    static boolean screenshotsEnabled(Context c) { return prefs(c).getBoolean(SCREENSHOTS, false); }
    static boolean editorBlocked(Context c) { return prefs(c).getBoolean(BLOCKED, false); }

    static void setEnabled(Context c, boolean value) {
        if (enabled(c) != value) {
            prefs(c).edit().putBoolean(ENABLED, value)
                    .putLong(CLIP_FLOOR, System.currentTimeMillis()).apply();
        }
        refresh(c);
    }

    static void setScreenshotsEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean(SCREENSHOTS, value).apply();
        refresh(c);
    }

    static void setEditorBlocked(Context c, boolean value) {
        if (value != editorBlocked(c)) {
            prefs(c).edit().putBoolean(BLOCKED, value)
                    .putLong(CLIP_FLOOR, System.currentTimeMillis()).apply();
            refresh(c);
        }
    }

    static long recoveryFloor(Context c) {
        SharedPreferences p = prefs(c);
        return Math.max(p.getLong(CLIP_FLOOR, Long.MAX_VALUE), p.getLong(OBSERVED, 0));
    }

    static synchronized void observed(Context c, long timestamp) {
        if (timestamp > prefs(c).getLong(OBSERVED, 0)) {
            prefs(c).edit().putLong(OBSERVED, timestamp).apply();
        }
    }

    static void primaryImage(Context c, long timestamp) {
        prefs(c).edit().putLong("last_image_clip_ms", timestamp).apply();
    }

    static boolean wasPrimaryImage(Context c, long timestamp) {
        return timestamp > prefs(c).getLong(CLIP_FLOOR, Long.MAX_VALUE)
                && timestamp == prefs(c).getLong("last_image_clip_ms", 0);
    }

    private static String imagePermission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_IMAGES"
                : "android.permission.READ_EXTERNAL_STORAGE";
    }

    static String[] photoPermissions() {
        return Build.VERSION.SDK_INT >= 34
                ? new String[]{imagePermission(), "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"}
                : new String[]{imagePermission()};
    }

    static boolean hasFullPhotoAccess(Context c) {
        return c.checkSelfPermission(imagePermission()) == PackageManager.PERMISSION_GRANTED;
    }

    static void refresh(Context c) { AutoScreenshots.refresh(c); }
    private ImageClipboardSettings() {}
}
