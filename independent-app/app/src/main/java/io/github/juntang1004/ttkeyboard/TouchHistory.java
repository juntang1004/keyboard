package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.RectF;

import java.util.Collections;

/**
 * 0.4.0 call sites (KeyboardPanel, CorrectionSession, DorokTypo) kept as a thin adapter over the
 * DOROK 4.3.1 Calib touch model. Coordinates are TouchGeometry units (letter key = 1).
 */
final class TouchHistory {
    enum Source {
        PRACTICE('T'), NORMAL('N'), CORRECTION('F');
        final char code;
        Source(char code) { this.code = code; }
    }

    static final int LIMIT = 100_000;

    private TouchHistory() {}

    /** Only call for physical touches on an eligible field. Stored as a Calib.Sample relative to the intended key. */
    static synchronized boolean record(Context c, EditorPolicy.Page page, boolean landscape, int intended,
                                      int actual, float x, float y, Source source) {
        if (!Calib.isOn(c) || !TouchGeometry.page(page) || !TouchGeometry.valid(intended)
                || !TouchGeometry.valid(actual) || source == null || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        RectF r = TouchGeometry.bounds(intended);
        Calib.Geo g = TouchGeometry.geo();
        float dx = (x - r.centerX()) / g.uw, dy = (y - r.centerY()) / g.uh;
        String want = TouchGeometry.calibId(intended), pressed = TouchGeometry.calibId(actual);
        if (!want.equals(pressed) && !Calib.nearError(want, dx, dy)) return false;
        if (source == Source.CORRECTION) {
            // Calib.addLearned: 오타 교정에서 찾은 오타는 F 기록으로 바로 저장
            Calib.addLearned(c, Collections.singletonList(new Calib.Learned(want, pressed, dx, dy, !want.equals(pressed))));
        } else {
            Calib.addSample(c, new Calib.Sample(want, pressed, dx, dy, source.code));
        }
        return true;
    }

    static int size(Context c) { Calib.loadHistory(c); return Calib.samples.size(); }

    /** Calib.pickIme (Ext.nearestKey). -1 when calibration is off or unused. */
    static synchronized int pickCurrent(Context c, EditorPolicy.Page page, boolean landscape, float x, float y) {
        if (!TouchGeometry.page(page)) return -1;
        return Calib.pickIme(c, x, y);
    }

    /** Current shift of a key centre in key widths / heights (Calib.param). */
    static synchronized float[] keyOffset(Context context, boolean landscape, int key) {
        Calib.load(context);
        float[] p = Calib.param(TouchGeometry.calibId(key));
        return new float[]{p[0], p[1]};
    }

    static synchronized void clearPoints(Context c, Source source) {
        Calib.load(c);
        Calib.discardPending();
        if (source == null) Calib.clearSamples(c);
        else Calib.removeSrc(c, source.code);
    }

    static synchronized void clearAllGeometry(Context c) { Calib.resetParams(c); }
}
