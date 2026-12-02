package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Toolbar on/off options of DOROK 4.3.1 Ext.applyLayoutOptions(): every tool defaults on
 * (Ext.opt), the up/down arrows default off (Ext.optOff("tb_updown")).
 */
final class ToolbarOptions {
    static final String FILE = "keyboard_toolbar";
    static final String EDIT = "tb_edit", PHRASES = "tb_msg", CLIPBOARD = "tb_clip", SKETCH = "tb_sketch",
            CLIP_CHIP = "tb_clipchip", MIC = "tb_mic", ARROWS = "tb_arrows", UP_DOWN = "tb_updown",
            SETTINGS = "tb_settings", SCALE10 = "tb_scale10", GAP = "tb_gap";

    private ToolbarOptions() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Ext.opt(k): on unless turned off. */
    static boolean on(Context context, String key) {
        return prefs(context).getBoolean(key, !UP_DOWN.equals(key));
    }

    static void set(Context context, String key, boolean value) {
        prefs(context).edit().putBoolean(key, value).apply();
    }

    /** Toolbar size 0.5 to 1.0 times (Ext: tb_scale10 5..10). */
    static float scale(Context context) {
        return Math.max(5, Math.min(10, prefs(context).getInt(SCALE10, 10))) / 10f;
    }

    /** Gap under the toolbar in dp (Ext.tbGap 0..30). */
    static int gap(Context context) {
        return Math.max(0, Math.min(30, prefs(context).getInt(GAP, 0)));
    }

    static void setScale10(Context context, int value) {
        prefs(context).edit().putInt(SCALE10, Math.max(5, Math.min(10, value))).apply();
    }

    static void setGap(Context context, int value) {
        prefs(context).edit().putInt(GAP, Math.max(0, Math.min(30, value))).apply();
    }
}
