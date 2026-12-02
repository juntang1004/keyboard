package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.RectF;

import java.util.Random;

/**
 * 0.4.0 call sites kept; forwards to DOROK Calib "평소 타자에서 일부 기록" (Ext.calibNoteDown/calibNoteTyped):
 * letters, space and dot -> Calib.noteKey, backspace -> Calib.noteBackspace, finish -> Calib.settle(finish).
 * Pending touches live in Calib (SETTLE = 6 later keys without a delete).
 */
final class TouchSession {
    TouchSession() {}
    TouchSession(Random random) {}

    /** Ext: Calib.discardPending() (cursor drag, correction undo, page switch). */
    void clear() { Calib.discardPending(); }

    /** Ext.onFinishInput: Calib.settle(s, true). */
    void finish(Context c) { Calib.settle(c, true); }

    /** Ext: held delete keeps deleting -> Calib.noteBackspaceRepeat(). */
    void repeatDelete() { Calib.noteBackspaceRepeat(); }

    void touch(Context c, EditorPolicy.Page p, boolean land, int chosen, int actual, float x, float y) {
        touch(c, p, land, chosen, actual, x, y, true);
    }

    /** chosen = key that was entered (after calibration), x/y = touch in TouchGeometry units. */
    void touch(Context c, EditorPolicy.Page p, boolean land, int chosen, int actual, float x, float y,
               boolean confirmedSeparator) {
        if (!TouchGeometry.page(p) || !TouchGeometry.valid(chosen) || !Calib.isOn(c)) return;
        RectF r = TouchGeometry.bounds(chosen);
        Calib.Geo g = TouchGeometry.geo();
        float dx = (x - r.centerX()) / g.uw, dy = (y - r.centerY()) / g.uh;
        String id = TouchGeometry.calibId(chosen);
        if (chosen == TouchGeometry.DELETE) Calib.noteBackspace(c, dx, dy);
        else if (Calib.isLetter(id) || Calib.SP.equals(id) || Calib.DT.equals(id)) Calib.noteKey(c, id, dx, dy);
    }
}
