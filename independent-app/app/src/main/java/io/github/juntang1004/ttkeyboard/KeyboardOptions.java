package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

final class KeyboardOptions {
    static final int MIN_HEIGHT = 80;
    static final int MAX_HEIGHT = 150;
    static final String SYSTEM = "system";
    static final String LIGHT = "light";
    static final String DARK = "dark";
    static final String CONTRAST = "contrast";
    private static final String HEIGHT = "height_percent";
    private static final String NUMBERS = "number_row";
    private static final String TALL_NUMBER_ROW = "tall_number_row";
    private static final String ALTERNATE_HINTS = "alternate_hints";
    private static final String RESUME_HANGUL = "resume_hangul";
    private static final String DELETE_COMMITTED_JAMO = "delete_committed_jamo";
    private static final String THEME = "theme";
    private static final String KEY_SOUND = "key_sound";
    private static final String KEY_VIBRATION = "key_vibration";
    private static final String VIBRATION_STRENGTH = "vibration_strength";
    static final int DEFAULT_VIBRATION_STRENGTH = 60;

    private KeyboardOptions() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("keyboard_appearance", Context.MODE_PRIVATE);
    }

    static int heightPercent(Context context) {
        return boundedHeight(prefs(context).getInt(HEIGHT, 100));
    }

    static void setHeightPercent(Context context, int percent) {
        prefs(context).edit().putInt(HEIGHT, boundedHeight(percent)).apply();
    }

    private static int boundedHeight(int value) {
        return Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, value));
    }

    static boolean numberRow(Context context) {
        return prefs(context).getBoolean(NUMBERS, false);
    }

    static boolean resumeHangul(Context context) {
        return prefs(context).getBoolean(RESUME_HANGUL, true);
    }

    static void setResumeHangul(Context context, boolean enabled) {
        SharedPreferences options = prefs(context);
        SharedPreferences.Editor update = options.edit().putBoolean(RESUME_HANGUL, enabled);
        if (!options.contains(DELETE_COMMITTED_JAMO))
            update.putBoolean(DELETE_COMMITTED_JAMO, deleteCommittedJamo(context));
        update.apply();
    }

    static boolean deleteCommittedJamo(Context context) {
        return prefs(context).getBoolean(DELETE_COMMITTED_JAMO, resumeHangul(context));
    }

    static void setDeleteCommittedJamo(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(DELETE_COMMITTED_JAMO, enabled).apply();
    }

    static void setNumberRow(Context context, boolean visible) {
        prefs(context).edit().putBoolean(NUMBERS, visible).apply();
    }

    static boolean tallNumberRow(Context context) {
        return prefs(context).getBoolean(TALL_NUMBER_ROW, true);
    }

    static void setTallNumberRow(Context context, boolean tall) {
        prefs(context).edit().putBoolean(TALL_NUMBER_ROW, tall).apply();
    }

    static boolean alternateHints(Context context) {
        return prefs(context).getBoolean(ALTERNATE_HINTS, true);
    }

    static void setAlternateHints(Context context, boolean visible) {
        prefs(context).edit().putBoolean(ALTERNATE_HINTS, visible).apply();
    }

    static boolean keySound(Context context) {
        return prefs(context).getBoolean(KEY_SOUND, true);
    }

    static void setKeySound(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_SOUND, enabled).apply();
    }

    static int vibrationStrength(Context context) {
        SharedPreferences options = prefs(context);
        if (options.contains(VIBRATION_STRENGTH)) {
            return Math.max(0, Math.min(100, options.getInt(VIBRATION_STRENGTH, DEFAULT_VIBRATION_STRENGTH)));
        }
        return options.getBoolean(KEY_VIBRATION, true) ? DEFAULT_VIBRATION_STRENGTH : 0;
    }

    static void setVibrationStrength(Context context, int strength) {
        prefs(context).edit().putInt(VIBRATION_STRENGTH, Math.max(0, Math.min(100, strength)))
                .remove(KEY_VIBRATION).apply();
    }

    static String theme(Context context) {
        return validTheme(prefs(context).getString(THEME, SYSTEM));
    }

    static void setTheme(Context context, String theme) {
        prefs(context).edit().putString(THEME, validTheme(theme)).apply();
    }

    private static String validTheme(String theme) {
        if (LIGHT.equals(theme) || DARK.equals(theme) || CONTRAST.equals(theme)) return theme;
        return SYSTEM;
    }

    static boolean highContrast(Context context) {
        return CONTRAST.equals(theme(context));
    }

    static boolean isDark(Context context) {
        String selected = theme(context);
        if (SYSTEM.equals(selected)) {
            int mask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mask == Configuration.UI_MODE_NIGHT_YES;
        }
        return DARK.equals(selected) || CONTRAST.equals(selected);
    }
}
