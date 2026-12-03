package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Toolbar visibility and sizing preferences. */
final class ToolbarOptions {
    static final String FILE = "keyboard_toolbar";
    static final String PHRASES = "tb_msg", CLIPBOARD = "tb_clip", SKETCH = "tb_sketch",
            CLIP_CHIP = "tb_clipchip", MIC = "tb_mic", UNDO = "tb_undo",
            SETTINGS = "tb_settings", SCALE10 = "tb_scale10";

    private ToolbarOptions() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Ext.opt(k): on unless turned off. */
    static boolean on(Context context, String key) {
        return prefs(context).getBoolean(key, true);
    }

    static void set(Context context, String key, boolean value) {
        prefs(context).edit().putBoolean(key, value).apply();
    }

    /** Keep the icon size chosen by users of builds that exposed the size slider. */
    static float scale(Context context) {
        return Math.max(5, Math.min(10, prefs(context).getInt(SCALE10, 10))) / 10f;
    }

    static int height(float scale) {
        int original = Math.round(38 * scale);
        return original >= 30 ? original - 2 : original;
    }
}
