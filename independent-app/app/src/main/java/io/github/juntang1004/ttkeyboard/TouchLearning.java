package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;

/** Opt-in switch and migration from 0.2.0 aggregate-only calibration. */
final class TouchLearning {
    private static final String FILE = "tt_touch_calibration";

    private TouchLearning() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static SharedPreferences migrate(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getInt("schema", 0) >= 3) return p;
        synchronized (TouchHistory.class) {
            if (p.getInt("schema", 0) >= 3) return p;
            // Existing aggregates establish starting key centers, never fabricated sample dots.
            for (EditorPolicy.Page page : new EditorPolicy.Page[] {EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH}) {
                for (boolean land : new boolean[] {false, true}) for (int key = 0; key < 26; key++) {
                    String prefix = (page == EditorPolicy.Page.KOREAN ? "ko." : "en.") + (land ? "land." : "port.") + key;
                    if (p.getInt(prefix + ".n", 0) < 3) continue;
                    float x = Math.max(-.28f, Math.min(.28f, p.getFloat(prefix + ".x", 0)));
                    float y = Math.max(-.28f, Math.min(.28f, p.getFloat(prefix + ".y", 0)));
                    TouchHistory.setParams(c, page, land, key, x * TouchGeometry.bounds(key).width(), y, 1);
                }
            }
            // 0.2.0 consent covered aggregate offsets, not retained point records.
            p.edit().clear().putInt("schema", 3).putBoolean("enabled", false).apply();
        }
        return p;
    }

    static boolean enabled(Context c) { return migrate(c).getBoolean("enabled", false); }
    static void setEnabled(Context c, boolean value) {
        SharedPreferences p = migrate(c);
        if (p.getBoolean("enabled", false) != value)
            p.edit().putBoolean("enabled", value).putInt("revision", p.getInt("revision", 0) + 1).apply();
    }
    static int revision(Context c) { return migrate(c).getInt("revision", 0); }
    static void invalidatePending(Context c) {
        SharedPreferences p = migrate(c);
        p.edit().putInt("revision", p.getInt("revision", 0) + 1).apply();
    }
    static void reset(Context c) {
        migrate(c);
        TouchHistory.clearPoints(c, null);
        TouchHistory.clearAllGeometry(c);
    }
    static int sampleCount(Context c) { return TouchHistory.size(c); }
    static int readyKeys(Context c, EditorPolicy.Page page, boolean landscape) {
        TouchHistory.Snapshot snap = TouchHistory.snapshot(c, page, landscape);
        int count = 0;
        for (int key = 0; key < 26; key++) if (snap.ready(key)) count++;
        return count;
    }
    static String strongestBias(Context c, EditorPolicy.Page page, boolean land, String labels) {
        TouchHistory.Snapshot snap = TouchHistory.snapshot(c, page, land);
        int strongest = -1;
        float strength = -1;
        float[] offset = null;
        for (int i = 0; i < labels.length(); i++) if (snap.ready(i)) {
            float[] value = snap.params(TouchHistory.Mode.RECOMMENDED_ONLY, i);
            float distance = value[0] * value[0] + value[1] * value[1];
            if (distance > strength) { strongest = i; strength = distance; offset = value; }
        }
        if (strongest < 0) return "";
        int x = Math.round(Math.abs(offset[0]) * 100), y = Math.round(Math.abs(offset[1]) * 100);
        return labels.charAt(strongest) + "  ·  " + (x == 0 ? "가로 중앙" : (offset[0] < 0 ? "왼쪽 " : "오른쪽 ") + x + "%")
                + ", " + (y == 0 ? "세로 중앙" : (offset[1] < 0 ? "위 " : "아래 ") + y + "%");
    }

    /** Adapter for the original single-target practice interface. */
    static boolean record(Context c, EditorPolicy.Page page, boolean land, int key, float dx, float dy) {
        if (key < 0 || key >= 26 || Math.abs(dx) > .72f || Math.abs(dy) > .72f) return false;
        RectF r = TouchGeometry.bounds(key);
        float x = r.centerX() + dx * r.width(), y = r.centerY() + dy;
        return TouchHistory.record(c, page, land, key, TouchGeometry.nominal(x,y), x, y, TouchHistory.Source.PRACTICE);
    }
}
