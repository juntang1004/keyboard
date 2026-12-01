package io.github.juntang1004.ttkeyboard;

import android.annotation.TargetApi;
import android.icu.text.BreakIterator;
import android.os.Build;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;

import java.text.Bidi;
import java.util.Locale;

/** Resolves an explicit cursor press without sending focus out of a cooperating text editor. */
final class CursorNavigator {
    private static final int CONTEXT = 32;

    static boolean move(InputConnection connection, boolean left, EditorInfo info) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || connection == null || info == null
                || EditorPolicy.privateField(info.inputType, info.imeOptions)) {
            return false;
        }
        try {
            return moveInEditor(connection, left);
        } catch (RuntimeException | AbstractMethodError unsupported) {
            // An editor may disappear, reject context access, or implement only the old contract.
            return false;
        }
    }

    @TargetApi(Build.VERSION_CODES.S)
    private static boolean moveInEditor(InputConnection connection, boolean left) {
        SurroundingText snapshot = connection.getSurroundingText(CONTEXT, CONTEXT, 0);
        if (snapshot == null || snapshot.getOffset() < 0) return false;
        CharSequence text = snapshot.getText();
        int start = Math.min(snapshot.getSelectionStart(), snapshot.getSelectionEnd());
        int end = Math.max(snapshot.getSelectionStart(), snapshot.getSelectionEnd());
        if (start < 0 || end > text.length() || start > CONTEXT || text.length() - end > CONTEXT
                || end - start > 2 * CONTEXT
                || snapshot.getOffset() > Integer.MAX_VALUE - text.length()) return false;

        // A physical left/right direction in a bidi run must be resolved by the editor's layout.
        String window = text.toString();
        char[] chars = window.toCharArray();
        if (Bidi.requiresBidi(chars, 0, chars.length)) return false;
        for (char ch : chars) {
            if (ch == '\u200e' || (ch >= '\u202a' && ch <= '\u202e')
                    || (ch >= '\u2066' && ch <= '\u2069')) return false;
        }

        int target = left ? start : end;
        BreakIterator clusters = BreakIterator.getCharacterInstance(Locale.ROOT);
        clusters.setText(window);
        if (start == end) {
            if (left && start == 0) return snapshot.getOffset() == 0;
            if (!left && end == chars.length) return true;
            target = left ? clusters.preceding(start) : clusters.following(end);
        } else if (!clusters.isBoundary(target)) {
            target = left ? clusters.preceding(target) : clusters.following(target);
        }
        // A window cut through an unusually long cluster cannot establish its outer boundary.
        if (target == BreakIterator.DONE || (left && target == 0 && snapshot.getOffset() > 0)
                || (!left && target == chars.length && chars.length - end >= CONTEXT)) return false;
        int absolute = snapshot.getOffset() + target;
        return connection.setSelection(absolute, absolute);
    }

    private CursorNavigator() {}
}
