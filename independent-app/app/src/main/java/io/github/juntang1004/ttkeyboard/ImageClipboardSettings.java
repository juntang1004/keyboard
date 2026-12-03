package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Privacy state for automatic clipboard history, plus keys used by older clipboard migrations. */
final class ImageClipboardSettings {
    /** 0.4 only. Read once by AutoScreenshots' migration to keep an explicit screenshot opt-out. */
    static final String LEGACY_SCREENSHOTS = "screenshots";
    private static final String BLOCKED = "private_editor";
    private static final String LEGACY_OBSERVED = "last_observed_clip_ms";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("image_clipboard_settings", Context.MODE_PRIVATE);
    }

    static boolean editorBlocked(Context c) { return prefs(c).getBoolean(BLOCKED, false); }
    /** Collection is off in password/no-learning editors (0.4 sensitive-field behaviour). */
    static boolean collecting(Context c) { return !editorBlocked(c); }

    static void setEditorBlocked(Context c, boolean value) {
        if (value != editorBlocked(c)) {
            prefs(c).edit().putBoolean(BLOCKED, value).apply();
            AutoScreenshots.refresh(c);
        }
    }

    static long legacyObserved(Context c) { return prefs(c).getLong(LEGACY_OBSERVED, 0); }

    private ImageClipboardSettings() {}
}
