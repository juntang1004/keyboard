package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Storage adapter for DOROK's base-app Prefs.getClipboard()/setClipboard(): one combined
 * "클립보드 기록" switch for copied text, images, sketches and new screenshots. The 0.4
 * key "enabled" is reused so an existing choice carries over. The 0.4 private-editor flag stays.
 */
final class ImageClipboardSettings {
    static final String ENABLED = "enabled";
    /** 0.4 only. Read once by AutoScreenshots' migration to keep an explicit screenshot opt-out. */
    static final String LEGACY_SCREENSHOTS = "screenshots";
    private static final String BLOCKED = "private_editor";
    private static final String LEGACY_OBSERVED = "last_observed_clip_ms";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("image_clipboard_settings", Context.MODE_PRIVATE);
    }

    /** Prefs.getClipboard() */
    static boolean enabled(Context c) { return prefs(c).getBoolean(ENABLED, false); }
    static boolean editorBlocked(Context c) { return prefs(c).getBoolean(BLOCKED, false); }
    /** Collection is off in password/no-learning editors (0.4 sensitive-field behaviour). */
    static boolean collecting(Context c) { return enabled(c) && !editorBlocked(c); }

    /** Prefs.setClipboard(); call setCombined from settings UI for the original side effects. */
    static void setEnabled(Context c, boolean value) {
        prefs(c).edit().putBoolean(ENABLED, value).apply();
        refresh(c);
    }

    /** Original SettingsUi.pageClip switch handler, minus show("clip") which the activity owns. */
    static void setCombined(Activity a, boolean on) {
        prefs(a).edit().putBoolean(ENABLED, on).apply();
        if (on) AutoScreenshots.includeNewScreenshots(a);
        AutoScreenshots.refresh(a);
        if (on) AutoScreenshots.PermissionActivity.requestIfNew(a);
    }

    static void setEditorBlocked(Context c, boolean value) {
        if (value != editorBlocked(c)) {
            prefs(c).edit().putBoolean(BLOCKED, value).apply();
            refresh(c);
        }
    }

    static long legacyObserved(Context c) { return prefs(c).getLong(LEGACY_OBSERVED, 0); }

    static boolean hasFullPhotoAccess(Context c) { return AutoScreenshots.hasPhotoAccess(c); }

    static void refresh(Context c) { AutoScreenshots.refresh(c); }

    // ---- 0.4 SettingsActivity compatibility only; remove when the combined page is wired.
    @Deprecated static boolean screenshotsEnabled(Context c) {
        return enabled(c) && AutoScreenshots.hasPhotoAccess(c) && !AutoScreenshots.previouslyDisabled(c);
    }
    @Deprecated static void setScreenshotsEnabled(Context c, boolean value) {
        if (value) AutoScreenshots.includeNewScreenshots(c);
        refresh(c);
    }
    @Deprecated static String[] photoPermissions() { return AutoScreenshots.requestedPermissions(); }

    private ImageClipboardSettings() {}
}
