package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

/** Aggregates by physical letter, language and orientation. No words or event log are retained. */
final class TouchLearning {
    private static final int LIMIT = 64;
    private static final String FILE = "tt_touch_calibration";
    private static final String ENABLE = "enabled";

    private TouchLearning() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) { return prefs(context).getBoolean(ENABLE, false); }

    static void setEnabled(Context context, boolean value) {
        prefs(context).edit().putBoolean(ENABLE, value).apply();
    }

    static void reset(Context context) {
        SharedPreferences p = prefs(context);
        p.edit().clear().putBoolean(ENABLE, p.getBoolean(ENABLE, false)).apply();
    }

    static int sampleCount(Context context) {
        int count = 0;
        for (java.util.Map.Entry<String, ?> entry : prefs(context).getAll().entrySet()) {
            if (entry.getKey().endsWith(".n") && entry.getValue() instanceof Integer) {
                count += (Integer) entry.getValue();
            }
        }
        return count;
    }

    static int readyKeys(Context context, EditorPolicy.Page page, boolean landscape) {
        int ready = 0;
        SharedPreferences p = prefs(context);
        for (int key = 0; key < 26; key++) {
            if (p.getInt(prefix(page, landscape, key) + ".n", 0) >= 3) ready++;
        }
        return ready;
    }

    /** Largest measured displacement among keys eligible for correction in this layout. */
    static String strongestBias(Context context, EditorPolicy.Page page, boolean landscape, String labels) {
        SharedPreferences p = prefs(context);
        int strongest = -1;
        float strength = -1, offsetX = 0, offsetY = 0;
        for (int key = 0; key < labels.length(); key++) {
            String id = prefix(page, landscape, key);
            if (p.getInt(id + ".n", 0) < 3) continue;
            float x = p.getFloat(id + ".x", 0), y = p.getFloat(id + ".y", 0);
            float distance = x * x + y * y;
            if (distance > strength) { strongest = key; strength = distance; offsetX = x; offsetY = y; }
        }
        if (strongest < 0) return "";
        int x = Math.round(Math.abs(offsetX) * 100), y = Math.round(Math.abs(offsetY) * 100);
        return labels.charAt(strongest) + "  ·  " + (x == 0 ? "가로 중앙" : (offsetX < 0 ? "왼쪽 " : "오른쪽 ") + x + "%")
                + ", " + (y == 0 ? "세로 중앙" : (offsetY < 0 ? "위 " : "아래 ") + y + "%");
    }

    private static String prefix(EditorPolicy.Page page, boolean landscape, int key) {
        return (page == EditorPolicy.Page.KOREAN ? "ko." : "en.") + (landscape ? "land." : "port.") + key;
    }

    static boolean record(Context context, EditorPolicy.Page page, boolean landscape, int key, float x, float y) {
        if (!enabled(context) || !EditorPolicy.isTextPage(page) || key < 0 || key >= 26
                || !Float.isFinite(x) || !Float.isFinite(y) || Math.abs(x) > .72f || Math.abs(y) > .72f) return false;
        SharedPreferences p = prefs(context);
        String id = prefix(page, landscape, key);
        int n = Math.min(LIMIT, p.getInt(id + ".n", 0) + 1);
        float mx = p.getFloat(id + ".x", 0), my = p.getFloat(id + ".y", 0);
        float rate = 1f / n;
        float dx = x - mx, dy = y - my;
        float vx = (1 - rate) * (p.getFloat(id + ".vx", 0) + rate * dx * dx);
        float vy = (1 - rate) * (p.getFloat(id + ".vy", 0) + rate * dy * dy);
        p.edit().putInt(id + ".n", n)
                .putFloat(id + ".x", mx + rate * dx).putFloat(id + ".y", my + rate * dy)
                .putFloat(id + ".vx", vx).putFloat(id + ".vy", vy).apply();
        return true;
    }

    /** A candidate needs multiple known targets before it can claim an adjacent boundary. */
    static float score(Context context, EditorPolicy.Page page, boolean landscape, int key,
                       float x, float y, boolean candidate) {
        SharedPreferences p = prefs(context);
        String id = prefix(page, landscape, key);
        boolean ready = p.getInt(id + ".n", 0) >= 3;
        if (!ready && candidate) return Float.POSITIVE_INFINITY;
        float mx = ready ? limit(p.getFloat(id + ".x", 0)) : 0;
        float my = ready ? limit(p.getFloat(id + ".y", 0)) : 0;
        float vx = ready ? Math.min(.08f, p.getFloat(id + ".vx", 0)) : 0;
        float vy = ready ? Math.min(.08f, p.getFloat(id + ".vy", 0)) : 0;
        float dx = x - mx, dy = y - my;
        return dx * dx / (.11f + vx) + dy * dy / (.11f + vy);
    }

    private static float limit(float v) { return Math.max(-.28f, Math.min(.28f, v)); }
}
