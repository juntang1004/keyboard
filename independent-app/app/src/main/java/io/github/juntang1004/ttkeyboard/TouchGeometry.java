package io.github.juntang1004.ttkeyboard;

import android.graphics.RectF;

/** The same four-row map is used by the editor, simulations and physical touch dispatch. */
final class TouchGeometry {
    static final int SHIFT = 26, DELETE = 27, SYMBOL = 28, LANGUAGE = 29, EMOJI = 30,
            SPACE = 31, DOT = 32, ENTER = 33, COUNT = 34;
    private static final String[] COMMANDS = {"@shift","@backspace","@symbols","@language","@emoji","@space",".","@enter"};
    private static final String[] NAMES = {"⇧","⌫","#!1","한/영","☺","공백",".","↵"};
    private static final RectF[] CELLS = new RectF[COUNT];
    static {
        for (int i = 0; i < 10; i++) CELLS[i] = new RectF(i, 0, i + 1, 1);
        float unit = 10f / 9.88f;
        for (int i = 0; i < 9; i++) CELLS[10 + i] = new RectF((.44f + i) * unit, 1, (1.44f + i) * unit, 2);
        CELLS[SHIFT] = new RectF(0, 2, 1.44f * unit, 3);
        for (int i = 0; i < 7; i++) CELLS[19 + i] = new RectF((1.44f + i) * unit, 2, (2.44f + i) * unit, 3);
        CELLS[DELETE] = new RectF(8.44f * unit, 2, 10, 3);
        float[] bottom = {0, 1.28f, 2.32f, 3.36f, 7.44f, 8.48f, 10};
        for (int i = 0; i < 6; i++) CELLS[SYMBOL + i] = new RectF(bottom[i], 3, bottom[i+1], 4);
    }

    private TouchGeometry() {}
    static RectF bounds(int key) { return new RectF(CELLS[key]); }
    static boolean valid(int key) { return key >= 0 && key < COUNT; }
    static boolean page(EditorPolicy.Page p) { return p == EditorPolicy.Page.KOREAN || p == EditorPolicy.Page.ENGLISH; }
    static int index(EditorPolicy.Page p, String key) {
        if (!page(p) || key == null) return -1;
        if (" ".equals(key)) return SPACE;
        for (int i = 0; i < COMMANDS.length; i++) if (COMMANDS[i].equals(key)) return SHIFT + i;
        return KeyboardPanel.letterIndex(p, key);
    }
    static String label(EditorPolicy.Page p, int key) {
        if (!valid(key)) return "";
        return key < SHIFT ? String.valueOf(KeyboardPanel.unshiftedLetters(p).charAt(key)) : NAMES[key - SHIFT];
    }

    static final class Shape {
        float dx, dy, scale = 1;
        float[] polygon = new float[0];
        long drawnAt;

        Shape copy() {
            Shape s = new Shape(); s.dx = dx; s.dy = dy; s.scale = scale; s.polygon = polygon; s.drawnAt = drawnAt;
            return s;
        }
    }

    static int nominal(float x, float y) {
        for (int i = 0; i < COUNT; i++) if (CELLS[i].contains(x, y)) return i;
        return -1;
    }

    static int pick(Shape[] shapes, boolean usePolygons, float x, float y) {
        int raw = nominal(x, y);
        if (raw < 0) return -1;
        RectF origin = CELLS[raw];
        if (Math.abs(x - origin.centerX()) < origin.width() * .18f
                && Math.abs(y - origin.centerY()) < .18f) return raw;
        if (usePolygons) {
            int drawn = -1;
            for (int i = 0; i < COUNT; i++)
                if ((drawn < 0 || shapes[i].drawnAt >= shapes[drawn].drawnAt)
                        && inside(shapes[i].polygon, x, y)) drawn = i;
            if (drawn >= 0) return drawn;
        }
        int best = raw;
        float bestScore = score(shapes[raw], origin, x, y);
        for (int i = 0; i < COUNT; i++) {
            float distance = score(shapes[i], CELLS[i], x, y);
            if (distance < bestScore) { best = i; bestScore = distance; }
        }
        return best;
    }

    private static float score(Shape s, RectF r, float x, float y) {
        return Math.max(Math.abs(x - r.centerX() - s.dx) / r.width(),
                Math.abs(y - r.centerY() - s.dy)) / s.scale;
    }

    private static boolean inside(float[] coordinates, float x, float y) {
        if (coordinates.length < 6) return false;
        boolean inside = false;
        for (int i = 0, j = coordinates.length - 2; i < coordinates.length; j = i, i += 2) {
            float a = coordinates[i + 1], b = coordinates[j + 1];
            if ((a > y) != (b > y) && x < (coordinates[j] - coordinates[i]) * (y - a) / (b - a) + coordinates[i]) inside = !inside;
        }
        return inside;
    }
}
