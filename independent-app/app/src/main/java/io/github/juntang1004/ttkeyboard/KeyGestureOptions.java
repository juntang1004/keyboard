package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * DOROK 4.3.1 Ext options for key-surface gestures, with the same preference keys and defaults:
 * {@code opt("fast_delete")}, {@code keyCursorOn() = opt("key_cursor")} (both default true) and
 * {@code cursorSpeed() = clamp(cursor_speed10, 1, 20) / 10f} (default 10 = 1.0x).
 * Only the storage file is this app's own; DOROK's {@code thock_ext} file does not exist here.
 */
final class KeyGestureOptions {
    static final String FILE = "key_gestures";
    static final String FAST_DELETE = "fast_delete";
    static final String KEY_CURSOR = "key_cursor";
    private static final String SHIFT_SELECTION = "shift_selection";
    static final String CURSOR_SPEED10 = "cursor_speed10";

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean fastDelete(Context context) { return prefs(context).getBoolean(FAST_DELETE, true); }

    static boolean keyCursor(Context context) { return prefs(context).getBoolean(KEY_CURSOR, true); }
    static boolean shiftSelection(Context context) { return prefs(context).getBoolean(SHIFT_SELECTION, true); }

    static int cursorSpeed10(Context context) {
        return Math.max(1, Math.min(20, prefs(context).getInt(CURSOR_SPEED10, 10)));
    }

    /** Ext.cursorSpeed(): speed multiplier, 1.0 = default. */
    static float cursorSpeed(Context context) { return cursorSpeed10(context) / 10f; }

    static void setFastDelete(Context context, boolean on) { prefs(context).edit().putBoolean(FAST_DELETE, on).apply(); }

    static void setKeyCursor(Context context, boolean on) { prefs(context).edit().putBoolean(KEY_CURSOR, on).apply(); }
    static void setShiftSelection(Context context, boolean on) { prefs(context).edit().putBoolean(SHIFT_SELECTION, on).apply(); }

    static void setCursorSpeed10(Context context, int value) {
        prefs(context).edit().putInt(CURSOR_SPEED10, Math.max(1, Math.min(20, value))).apply();
    }

    /** Cursor speed multiplier shown in settings. */
    static String speedLabel(int v) { return (v / 10) + "." + (v % 10) + "배"; }

    private KeyGestureOptions() {}
}
