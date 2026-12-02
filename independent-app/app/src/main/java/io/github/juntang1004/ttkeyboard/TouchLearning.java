package io.github.juntang1004.ttkeyboard;

import android.content.Context;

/** 0.4.0 call sites kept: the switch is DOROK Calib's "터치 보정 사용" (calib_on). */
final class TouchLearning {
    private static int revision;

    private TouchLearning() {}

    static boolean enabled(Context c) { return Calib.isOn(c); }

    static void setEnabled(Context c, boolean value) {
        if (Calib.isOn(c) != value) { Calib.setOn(c, value); revision++; }
    }

    /** Changes whenever pending touches must not be attributed any more (switch or data cleared). */
    static int revision(Context c) { return revision; }

    static void invalidatePending(Context c) { revision++; Calib.discardPending(); }

    static void reset(Context c) {
        invalidatePending(c);
        Calib.clearSamples(c);
        Calib.resetParams(c);
    }

    static int sampleCount(Context c) { Calib.load(c); return Calib.samples.size(); }
}
