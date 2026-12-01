package io.github.juntang1004.ttkeyboard;

import android.os.SystemClock;
import android.view.inputmethod.InputConnection;
import io.github.juntang1004.ttkeyboard.engine.HangulComposer;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An in-memory window of keys typed in the current ordinary text field. */
final class CorrectionSession {
    private static final int MAX_KEYS = 64;
    private final StringBuilder keys = new StringBuilder();
    private final Map<Integer, String> neighbors = new HashMap<>();
    private Map<String, String> rules = Collections.emptyMap();
    private boolean suggestions, automatic, overflow;
    private int start = -1;
    private String original, replacement;
    private boolean autoEligible;
    private String trailing = "";
    private String undoOriginal, undoReplacement;
    private long undoTime;
    private int undoEnd = -1;
    private String confirmedNeighbor;

    void configure(boolean suggestions, boolean automatic, Map<String, String> rules) {
        this.suggestions = suggestions;
        this.automatic = automatic;
        this.rules = rules;
        clear();
    }

    String label() { return suggestions ? replacement : null; }

    String takeConfirmedNeighbor() {
        String result = confirmedNeighbor;
        confirmedNeighbor = null;
        return result;
    }

    void clear() {
        resetTrace();
        undoOriginal = undoReplacement = confirmedNeighbor = null;
    }

    private void resetTrace() {
        keys.setLength(0);
        neighbors.clear();
        original = replacement = null;
        autoEligible = false;
        start = -1;
        trailing = "";
        overflow = false;
    }

    boolean dispatch(String key, String alternative, EditorAdapter adapter, InputConnection connection) {
        if (key == null || key.isEmpty()) return false;
        if ((!suggestions && !automatic) || !EditorPolicy.isTextPage(adapter.page())) {
            clear();
            return adapter.onKey(key);
        }
        if ("@dismiss".equals(key)) { clear(); return false; }
        if ("@accept".equals(key)) {
            if (replacement != null && suggestions) apply(adapter, connection, true);
            return false;
        }
        if ("@backspace".equals(key)) {
            boolean undone = undoReplacement != null && undoEnd == adapter.caretPosition()
                    && SystemClock.uptimeMillis() - undoTime <= 15000
                    && replace(adapter, connection, undoReplacement, undoOriginal);
            clear();
            if (undone) return false;
            return adapter.onKey(key);
        }
        undoOriginal = undoReplacement = null;
        if ("@shift".equals(key)) return adapter.onKey(key);
        boolean space = "@space".equals(key);
        boolean softSpace = space && alternative != null && keys.length() > 0 && replacement == null;
        String boundary = null;
        if (space && !softSpace) boundary = " ";
        else if ("@enter".equals(key)) boundary = adapter.entersNewline() ? "\n" : "";
        else if (key.length() == 1 && ".,!?;:…".contains(key)) boundary = key;
        if (boundary != null) return boundary(key, boundary, adapter, connection);
        boolean isLetter = key.length() == 1 && Character.isLetter(key.charAt(0));
        if (!isLetter && !softSpace) { clear(); return adapter.onKey(key); }
        if (!trailing.isEmpty()) resetTrace();
        if (keys.length() == MAX_KEYS) {
            resetTrace();
            overflow = true;
        }
        if (!overflow) {
            if (keys.length() == 0) start = adapter.caretPosition();
            if (alternative != null) neighbors.put(keys.length(), "@space".equals(alternative) ? " " : alternative);
            keys.append(softSpace ? " " : key);
        }
        boolean redraw = adapter.onKey(key);
        if (!overflow) evaluate(adapter, false);
        return redraw;
    }

    private void evaluate(EditorAdapter adapter, boolean boundary) {
        original = replacement = null;
        if (start < 0 || keys.length() == 0) return;
        Map<Integer, String> evidence = neighbors;
        boolean inferred = false;
        if (boundary && suggestions && neighbors.isEmpty() && keys.length() >= 5
                && adapter.page() == EditorPolicy.Page.KOREAN) {
            // A strong lexical split may be offered after a word even without recorded edge touches.
            Map<Integer, String> possible = new HashMap<>();
            for (int i = keys.length() - 2; i > 0 && possible.size() < 4; i--)
                if ("ㅠㅜ".indexOf(keys.charAt(i)) >= 0) possible.put(i, " ");
            if (!possible.isEmpty()) { evidence = possible; inferred = true; }
        }
        if (evidence.isEmpty() && rules.isEmpty()) return;
        String raw = keys.toString();
        String typed = TypoEngine.compose(raw);
        if (start + typed.length() != adapter.caretPosition()) return;
        // Score this token as a complete word for the toolbar. Only a real boundary can auto-commit it.
        String scoredText = typed + " ";
        List<TypoEngine.Candidate> candidates = KoreanLexicon.current().analyze(raw + " ", evidence, rules);
        for (TypoEngine.Candidate c : candidates) {
            boolean guess = inferred && c.source != TypoEngine.Source.RULE;
            if (guess && !c.automaticEligible) continue;
            if (!scoredText.startsWith(c.original, c.start)) continue;
            String result = scoredText.substring(0, c.start) + c.replacement
                    + scoredText.substring(c.start + c.original.length());
            if (!result.endsWith(" ")) continue;
            original = typed;
            replacement = result.substring(0, result.length() - 1);
            autoEligible = !guess && c.automaticEligible;
            return;
        }
    }

    private boolean boundary(String key, String separator, EditorAdapter adapter, InputConnection ic) {
        if (!trailing.isEmpty()) resetTrace();
        if (replacement == null && !overflow) evaluate(adapter, true);
        boolean changed = replacement != null && automatic && autoEligible && apply(adapter, ic, false);
        boolean redraw = adapter.onKey(key);
        if (changed && !separator.isEmpty()) {
            undoOriginal += separator;
            undoReplacement += separator;
            undoEnd += separator.length();
        } else if (changed) {
            undoOriginal = undoReplacement = null;
        }
        if (!changed && replacement != null && suggestions && !separator.isEmpty()) {
            trailing = separator;
        } else resetTrace();
        return redraw;
    }

    private boolean apply(EditorAdapter adapter, InputConnection ic, boolean manual) {
        String oldValue = original + trailing;
        String newValue = replacement + trailing;
        boolean matchesAnchor = start >= 0 && start + oldValue.length() == adapter.caretPosition();
        boolean success = matchesAnchor && replace(adapter, ic, oldValue, newValue);
        if (success) {
            undoOriginal = oldValue;
            undoReplacement = newValue;
            undoTime = SystemClock.uptimeMillis();
            undoEnd = adapter.caretPosition();
            if (manual) confirmedNeighbor = verifiedNeighbor();
        }
        resetTrace();
        return success;
    }

    /** Only a single confirmed space-to-letter change supplies a target for touch learning. */
    private String verifiedNeighbor() {
        if (neighbors.size() != 1) return null;
        Map.Entry<Integer, String> neighbor = neighbors.entrySet().iterator().next();
        String intended = neighbor.getValue();
        if (intended.length() != 1 || !HangulComposer.isJamo(intended.charAt(0))) return null;
        StringBuilder alternate = new StringBuilder(keys);
        alternate.setCharAt(neighbor.getKey(), intended.charAt(0));
        return TypoEngine.compose(alternate.toString()).equals(replacement) ? intended : null;
    }

    /** Select and verify the exact suffix before replacing it. Editors that decline leave it intact. */
    private boolean replace(EditorAdapter adapter, InputConnection ic, String expected, String replacement) {
        int end = adapter.caretPosition();
        if (ic == null || expected.isEmpty() || end < expected.length() || adapter.hasSelection()) return false;
        CharSequence before = ic.getTextBeforeCursor(expected.length(), 0);
        CharSequence selected = ic.getSelectedText(0);
        if (!expected.contentEquals(before == null ? "" : before) || (selected != null && selected.length() > 0))
            return false;
        int from = end - expected.length();
        ic.beginBatchEdit();
        try {
            adapter.flush();
            if (!ic.setSelection(from, end)) return false;
            CharSequence actual = ic.getSelectedText(0);
            if (actual == null || !expected.contentEquals(actual) || !ic.commitText(replacement, 1)) {
                ic.setSelection(end, end);
                return false;
            }
            adapter.replacementCommitted(from + replacement.length());
            return true;
        } finally {
            ic.endBatchEdit();
        }
    }
}
