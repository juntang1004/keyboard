package io.github.juntang1004.ttkeyboard;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

/** Moves or extends a selection for keyboard swipe gestures. */
final class ToolCursor {
    private ToolCursor() {}

    static void arrow(InputConnection ic, int code, boolean selectMode) {
        if (ic == null) return;
        // Only the editor knows visual line breaks created by wrapping.
        // Let it handle vertical movement instead of treating paragraph breaks as lines.
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) {
            sendArrowKey(ic, code, selectMode);
            return;
        }
        // Handle horizontal movement ourselves to keep it within the text field.
        ExtractedText et = null;
        try { et = ic.getExtractedText(new ExtractedTextRequest(), 0); } catch (Throwable ignored) {}
        if (et != null && et.text != null && et.selectionStart >= 0) {
            CharSequence txt = et.text;
            int len = txt.length();
            int anchor = et.startOffset + et.selectionStart;
            int cur = et.startOffset + et.selectionEnd;
            int pos = cur - et.startOffset;
            int np = pos;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (!selectMode && et.selectionStart != et.selectionEnd) np = Math.min(et.selectionStart, et.selectionEnd);
                    else if (pos > 0) { np = pos - 1; if (np > 0 && Character.isLowSurrogate(txt.charAt(np)) && Character.isHighSurrogate(txt.charAt(np - 1))) np--; }
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (!selectMode && et.selectionStart != et.selectionEnd) np = Math.max(et.selectionStart, et.selectionEnd);
                    else if (pos < len) { np = pos + 1; if (np < len && Character.isLowSurrogate(txt.charAt(np)) && Character.isHighSurrogate(txt.charAt(np - 1))) np++; }
                    break;
                default:
                    sendArrowKey(ic, code, selectMode); return;
            }
            int abs = et.startOffset + np;
            if (selectMode) ic.setSelection(anchor, abs);
            else ic.setSelection(abs, abs);
            return;
        }
        sendArrowKey(ic, code, selectMode);
    }

    private static void sendArrowKey(InputConnection ic, int code, boolean selectMode) {
        long t = SystemClock.uptimeMillis();
        int meta = selectMode ? (KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON) : 0;
        if (selectMode) ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta));
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta));
        ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta));
        if (selectMode) ic.sendKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, 0));
    }
}
