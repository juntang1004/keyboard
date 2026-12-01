package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Local physical touches, without editor text, timestamps, identifiers or application names. */
final class TouchHistory {
    enum Source { PRACTICE, NORMAL, CORRECTION }
    enum Mode { CURRENT, RECOMMENDED_WITH_DRAWING, RECOMMENDED_ONLY }
    static final int LIMIT = 4000;
    private static final int KEYS = TouchGeometry.COUNT;
    private static final int RECENT = 300;
    private static final double DECAY = Math.pow(.5, 1d / 150);
    private static final int PRECISION = 4096;

    static final class Point {
        final int intended, actual;
        final float x, y;
        final Source source;
        Point(int intended, int actual, float x, float y, Source source) {
            this.intended = intended; this.actual = actual; this.x = x; this.y = y; this.source = source;
        }
    }

    static final class Snapshot {
        final List<Point> points;
        private final TouchGeometry.Shape[] current, recommended;
        private final int[] counts = new int[KEYS];

        Snapshot(List<Point> input, TouchGeometry.Shape[] geometry) {
            points = Collections.unmodifiableList(input);
            current = geometry;
            recommended = new TouchGeometry.Shape[KEYS];
            double[] sx = new double[KEYS], sy = new double[KEYS], sw = new double[KEYS];
            for (int i = points.size() - 1; i >= 0; i--) {
                Point p = points.get(i);
                int key = p.intended;
                int age = counts[key]++;
                if (age >= RECENT) continue;
                double w = Math.pow(DECAY, age);
                // A guided target or confirmed correction identifies intent; routine typing is weaker evidence.
                if (p.source == Source.NORMAL) w *= .25;
                RectF r = TouchGeometry.bounds(key);
                sx[key] += (p.x - r.centerX()) * w; sy[key] += (p.y - r.centerY()) * w; sw[key] += w;
            }
            for (int i = 0; i < KEYS; i++) {
                TouchGeometry.Shape s = recommended[i] = current[i].copy();
                s.dx = 0; s.dy = 0;
                if (ready(i)) {
                    double n = Math.min(Math.min(counts[i], RECENT), 2 * sw[i]);
                    double shrink = n / (n + 4);
                    s.dx = i == TouchGeometry.SPACE ? 0 : clamp((float)(sx[i] * shrink / sw[i]), -.40f, .40f);
                    s.dy = clamp((float)(sy[i] * shrink / sw[i]), -.40f, .40f);
                }
            }
        }

        boolean ready(int key) { return TouchGeometry.valid(key) && counts[key] >= 5; }
        int pick(Mode mode, float x, float y) {
            return TouchGeometry.pick(mode == Mode.CURRENT ? current : recommended,
                    mode != Mode.RECOMMENDED_ONLY, x, y);
        }
        int errors(Mode mode) {
            int errors = 0;
            for (Point p : points) if (pick(mode, p.x, p.y) != p.intended) errors++;
            return errors;
        }
        float[] params(Mode mode, int key) {
            TouchGeometry.Shape s = mode == Mode.CURRENT ? current[key] : recommended[key];
            return new float[] {s.dx, s.dy, s.scale};
        }
        float[] polygon(int key) { return current[key].polygon.clone(); }
    }

    private static SharedPreferences geometryOwner;
    private static final TouchGeometry.Shape[][] layouts = new TouchGeometry.Shape[4][];
    private static long version = -1;

    private TouchHistory() {}
    private static SharedPreferences history(Context c) { return c.getSharedPreferences("tt_touch_points", Context.MODE_PRIVATE); }
    private static SharedPreferences geometry(Context c) { return c.getSharedPreferences("tt_touch_geometry", Context.MODE_PRIVATE); }
    private static int profile(EditorPolicy.Page page, boolean landscape) {
        return (page == EditorPolicy.Page.ENGLISH ? 2 : 0) + (landscape ? 1 : 0);
    }
    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }

    /** Only call for physical touches on an eligible field or the opt-in practice keyboard. */
    static synchronized boolean record(Context c, EditorPolicy.Page page, boolean landscape, int intended,
                                      int actual, float x, float y, Source source) {
        if (!TouchLearning.enabled(c) || !TouchGeometry.page(page) || !TouchGeometry.valid(intended)
                || !TouchGeometry.valid(actual) || source == null || !Float.isFinite(x) || !Float.isFinite(y)
                || x < 0 || x >= 10 || y < 0 || y >= 4) return false;
        int layout = profile(page, landscape);
        // Keep the layout coordinates to 1/4096 of a key pitch. Leave room for ten columns.
        long packed = ((long) Math.min(10 * PRECISION - 1, Math.round(x * PRECISION)) << 32)
                | ((long) Math.min(4 * PRECISION - 1, Math.round(y * PRECISION)) << 18)
                | (layout << 16) | (source.ordinal() << 12) | (actual << 6) | intended;
        SharedPreferences p = history(c);
        int next = p.getInt("next", 0);
        p.edit().putLong("p"+next, packed).putInt("next", (next+1) % LIMIT)
                .putInt("count", Math.min(LIMIT, p.getInt("count", 0) + 1)).apply();
        return true;
    }

    static int size(Context c) { return history(c).getInt("count", 0); }
    private static List<Long> stored(Context c) {
        Map<String, ?> all = history(c).getAll();
        int count = all.containsKey("count") ? (Integer)all.get("count") : 0;
        int next = all.containsKey("next") ? (Integer)all.get("next") : 0;
        List<Long> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Object value = all.get("p" + ((next - count + i + LIMIT) % LIMIT));
            if (value instanceof Long) result.add((Long)value);
        }
        return result;
    }

    static synchronized Snapshot snapshot(Context c, EditorPolicy.Page page, boolean landscape) {
        TouchLearning.enabled(c); // Migrate aggregate-only installs before the first settings preview.
        int layout = profile(page, landscape);
        List<Point> points = new ArrayList<>();
        for (long v : stored(c)) {
            if (((v >> 16) & 3) != layout) continue;
            int source = (int)((v >> 12) & 3);
            if (source >= Source.values().length) continue;
            int intended = (int)(v & 63), actual = (int)((v >> 6) & 63);
            if (TouchGeometry.valid(intended) && TouchGeometry.valid(actual))
                points.add(new Point(intended, actual, ((v >> 32) & 65535) / (float) PRECISION,
                        ((v >> 18) & 16383) / (float) PRECISION, Source.values()[source]));
        }
        return new Snapshot(points, shapes(c, layout));
    }

    static synchronized int pickCurrent(Context c, EditorPolicy.Page page, boolean landscape, float x, float y) {
        return TouchGeometry.pick(shapes(c, profile(page, landscape)), true, x, y);
    }

    private static TouchGeometry.Shape[] shapes(Context c, int layout) {
        SharedPreferences p = geometry(c);
        long generation = p.getLong("version", 0);
        if (p != geometryOwner || generation != version) {
            java.util.Arrays.fill(layouts, null);
            geometryOwner = p; version = generation;
        }
        if (layouts[layout] != null) return layouts[layout];
        TouchGeometry.Shape[] s = new TouchGeometry.Shape[KEYS];
        for (int i = 0; i < KEYS; i++) {
            s[i] = new TouchGeometry.Shape();
            String stored = p.getString(layout + "." + i, "");
            if (stored.isEmpty()) continue;
            String[] list = stored.split(",");
            s[i].dx = Float.parseFloat(list[0]); s[i].dy = Float.parseFloat(list[1]); s[i].scale = Float.parseFloat(list[2]);
            s[i].polygon = new float[list.length - 3];
            s[i].drawnAt = p.getLong("draw." + layout + "." + i, 0);
            for (int j = 3; j < list.length; j++) s[i].polygon[j - 3] = Float.parseFloat(list[j]);
        }
        return layouts[layout] = s;
    }
    private static void save(SharedPreferences.Editor e, int layout, int key, TouchGeometry.Shape s) {
        StringBuilder value = new StringBuilder().append(s.dx).append(',').append(s.dy).append(',').append(s.scale);
        for (float point : s.polygon) value.append(',').append(point);
        e.putString(layout + "." + key, value.toString());
        if (s.polygon.length > 0) e.putLong("draw." + layout + "." + key, s.drawnAt);
        else e.remove("draw." + layout + "." + key);
    }
    private static void change(Context c, SharedPreferences.Editor editor) {
        editor.putLong("version", geometry(c).getLong("version", 0) + 1).apply();
    }

    static synchronized float[] keyOffset(Context context, boolean landscape, int key) {
        TouchGeometry.Shape shape = shapes(context, profile(EditorPolicy.Page.KOREAN, landscape))[key];
        return new float[] {shape.dx, shape.dy};
    }

    static synchronized void setParams(Context c, EditorPolicy.Page page, boolean landscape, int key,
                                       float dx, float dy, float scale) {
        if (!TouchGeometry.page(page) || !TouchGeometry.valid(key) || !Float.isFinite(dx) || !Float.isFinite(dy)
                || !Float.isFinite(scale)) return;
        int layout = profile(page, landscape);
        TouchGeometry.Shape s = shapes(c, layout)[key].copy();
        s.dx = clamp(dx, -.4f, .4f); s.dy = clamp(dy, -.4f, .4f); s.scale = clamp(scale, .7f, 1.4f);
        SharedPreferences.Editor e = geometry(c).edit(); save(e, layout, key, s); change(c, e);
    }

    static synchronized void setPolygon(Context c, EditorPolicy.Page page, boolean landscape, int key, float[] xy) {
        if (!TouchGeometry.page(page) || !TouchGeometry.valid(key)) return;
        if (xy == null) xy = new float[0];
        if (xy.length != 0 && (xy.length < 6 || xy.length > 4096 || xy.length % 2 != 0)) return;
        for (int i = 0; i < xy.length; i++)
            if (!Float.isFinite(xy[i]) || xy[i] < 0 || xy[i] > (i % 2 == 0 ? 10 : 4)) return;
        int layout = profile(page, landscape);
        TouchGeometry.Shape s = shapes(c, layout)[key].copy();
        s.polygon = xy.clone();
        s.drawnAt = geometry(c).getLong("version", 0) + 1;
        SharedPreferences.Editor e = geometry(c).edit(); save(e, layout, key, s); change(c, e);
    }

    static synchronized void apply(Context c, EditorPolicy.Page page, boolean landscape, Mode mode) {
        if (mode == Mode.CURRENT) return;
        Snapshot snapshot = snapshot(c, page, landscape);
        int layout = profile(page, landscape);
        SharedPreferences.Editor edit = geometry(c).edit();
        for (int i = 0; i < KEYS; i++) {
            TouchGeometry.Shape s = snapshot.recommended[i].copy();
            if (mode == Mode.RECOMMENDED_ONLY) s.polygon = new float[0];
            save(edit, layout, i, s);
        }
        change(c, edit);
    }

    static synchronized boolean applyKey(Context c, EditorPolicy.Page page, boolean landscape, int key) {
        Snapshot snap = snapshot(c, page, landscape);
        if (!snap.ready(key)) return false;
        float[] values = snap.params(Mode.RECOMMENDED_ONLY, key);
        setParams(c, page, landscape, key, values[0], values[1], values[2]);
        return true;
    }

    static synchronized void clearPoints(Context c, Source source) {
        TouchLearning.invalidatePending(c);
        SharedPreferences.Editor edit = history(c).edit().clear();
        int kept = 0;
        if (source != null) for (long point : stored(c)) {
            if (((point >> 12) & 3) != source.ordinal()) edit.putLong("p" + kept++, point);
        }
        edit.putInt("count", kept).putInt("next", kept % LIMIT).apply();
    }

    static synchronized void clearGeometry(Context c, EditorPolicy.Page page, boolean landscape) {
        int layout = profile(page, landscape);
        SharedPreferences.Editor e = geometry(c).edit();
        for (int i = 0; i < KEYS; i++) e.remove(layout + "." + i).remove("draw." + layout + "." + i);
        change(c, e);
    }
    static synchronized void clearAllGeometry(Context c) { change(c, geometry(c).edit().clear()); }
}
