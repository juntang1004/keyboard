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
    static int row(int key) { return (int) CELLS[key].top + 1; }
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

    static int nominal(float x, float y) {
        for (int i = 0; i < COUNT; i++) if (CELLS[i].contains(x, y)) return i;
        return -1;
    }

    /** DOROK Calib 자리 id: 글자 26개는 한글 기본 자모(영어는 같은 자리), 기능키는 SH/BS/SY/LG/EM/SP/DT/EN. */
    private static final String[] CALIB_COMMANDS = {Calib.SH, Calib.BS, Calib.SY, Calib.LG, Calib.EM, Calib.SP, Calib.DT, Calib.EN};
    private static final String CALIB_LETTERS = Calib.R1 + Calib.R2 + Calib.R3;

    static String calibId(int key) {
        if (!valid(key)) return null;
        return key < SHIFT ? CALIB_LETTERS.substring(key, key + 1) : CALIB_COMMANDS[key - SHIFT];
    }

    static int fromCalibId(String id) {
        if (id == null) return -1;
        int i = id.length() == 1 ? CALIB_LETTERS.indexOf(id) : -1;
        if (i >= 0) return i;
        for (int k = 0; k < CALIB_COMMANDS.length; k++) if (CALIB_COMMANDS[k].equals(id)) return SHIFT + k;
        return -1;
    }

    private static Calib.Geo geo;

    /** Ext.calibGeo() 대신: 이 앱 쿼티 자판의 키 칸 (글자 키 한 칸 = 1). 순번은 TouchGeometry 순번과 같다. */
    static Calib.Geo geo() {
        if (geo != null) return geo;
        Calib.Geo g = new Calib.Geo();
        for (int i = 0; i < COUNT; i++) {
            RectF r = CELLS[i];
            g.add(calibId(i), r.left, r.top, r.right, r.bottom, i);
        }
        g.uw = CELLS[0].width();
        g.uh = CELLS[0].height();
        return geo = g;
    }
}
