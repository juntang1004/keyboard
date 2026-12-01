package io.github.juntang1004.ttkeyboard;

import android.content.Context;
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
    private final LearnedTypos.Tracker learning = new LearnedTypos.Tracker();
    private Context context;
    private int awaitedDeleteCaret = -1;
    private boolean edited, personalAuto;
    private SpellBook.Match spelling, undoSpelling;
    private List<String> matchedRules = Collections.emptyList();
    private Map<String, String> rules = Collections.emptyMap();
    private boolean suggestions, automatic, overflow;
    private int start = -1;
    private final DorokTypo dorok = new DorokTypo();
    private String original, replacement, chipText;
    private int candidateStart = -1;
    private DorokTypo.Stroke suggestedStroke;
    private boolean autoEligible;
    private String trailing = "";
    private String undoOriginal, undoReplacement;
    private long undoTime;
    private int undoEnd = -1;
    private String confirmedNeighbor;

    void configure(Context context, boolean suggestions, boolean automatic, Map<String, String> rules) {
        this.context = context.getApplicationContext();
        personalAuto = TypingOptions.personalRulesEnabled(context);
        this.suggestions = suggestions;
        this.automatic = automatic;
        this.rules = rules;
        clear();
    }

    String label() {
        if (spelling == null) return suggestions ? (chipText == null ? replacement : chipText) : null;
        if (!SpellBook.active(context)) return null;
        for (String id : spelling.ruleIds) if (!SpellBook.enabled(context, id)) return null;
        return replacement;
    }

    boolean expectsDeleteSelection(int start, int end) {
        boolean expected = awaitedDeleteCaret >= 0 && start == awaitedDeleteCaret && start == end;
        awaitedDeleteCaret = -1;
        return expected;
    }

    String takeConfirmedNeighbor() {
        String result = confirmedNeighbor;
        confirmedNeighbor = null;
        return result;
    }

    void clear() {
        dorok.log.clear();
        resetTrace();
        undoOriginal = undoReplacement = confirmedNeighbor = null;
        undoSpelling = null;
    }

    private void resetTrace() {
        keys.setLength(0);
        neighbors.clear();
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        autoEligible = false;
        start = -1;
        trailing = "";
        overflow = false;
        edited = false;
        spelling = null;
        awaitedDeleteCaret = -1;
        matchedRules = Collections.emptyList();
        learning.reset();
    }

    boolean dispatch(String key, String alternative, float x, float y, boolean landscape,
                     EditorAdapter adapter, InputConnection connection) {
        if (key == null || key.isEmpty()) return false;
        if (!EditorPolicy.isTextPage(adapter.page())) {
            clear();
            return adapter.onKey(key);
        }
        if ("@dismiss".equals(key)) { clear(); return false; }
        if ("@accept".equals(key)) {
            if (label() != null) apply(adapter, connection, true);
            return false;
        }
        if ("@backspace".equals(key)) {
            dorok.log.clear();
            boolean undone = undoReplacement != null && undoEnd == adapter.caretPosition()
                    && SystemClock.uptimeMillis() - undoTime <= 15000
                    && replace(adapter, connection, undoReplacement, undoOriginal);
            if (undone) {
                if (undoSpelling != null) SpellBook.undone(context, undoSpelling);
                clear();
                return false;
            }
            undoOriginal = undoReplacement = null;
            undoSpelling = null;
            return delete(adapter, connection);
        }
        undoOriginal = undoReplacement = null;
        undoSpelling = null;
        if ("@shift".equals(key)) return adapter.onKey(key);
        boolean space = "@space".equals(key);
        boolean korean = adapter.page() == EditorPolicy.Page.KOREAN;
        String boundary = null;
        if (space) boundary = " ";
        else if ("@enter".equals(key)) boundary = adapter.entersNewline() ? "\n" : "";
        else if (key.length() == 1 && ".,!?;:…".contains(key)) boundary = key;
        if (boundary != null) {
            boolean redraw = boundary(key, boundary, adapter, connection);
            if (korean && space && (suggestions || automatic))
                dorok.push(' ', x, y, context, landscape);
            else dorok.log.clear();
            return redraw;
        }
        boolean isLetter = key.length() == 1 && Character.isLetter(key.charAt(0));
        if (!isLetter) { clear(); return adapter.onKey(key); }
        if (!trailing.isEmpty()) resetTrace();
        if (keys.length() == MAX_KEYS) {
            resetTrace();
            overflow = true;
        }
        if (!overflow) {
            if (keys.length() == 0) start = adapter.caretPosition();
            if (alternative != null && !Float.isFinite(x)) neighbors.put(keys.length(), "@space".equals(alternative) ? " " : alternative);
            keys.append(key);
            if (korean && !edited && (suggestions || automatic)) {
                dorok.push(key.charAt(0), x, y, context, landscape);
            }
        }
        boolean redraw = adapter.onKey(key);
        if (!overflow) {
            evaluate(adapter, connection);
            if (suggestions && replacement == null && !edited) evaluateDorok(adapter, connection, false);
        }
        return redraw;
    }

    private void evaluate(EditorAdapter adapter, InputConnection ic) {
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        matchedRules = Collections.emptyList();
        autoEligible = false;
        if (start < 0 || keys.length() == 0) return;
        Map<Integer, String> evidence = neighbors;
        if (evidence.isEmpty() && rules.isEmpty()) return;
        String raw = edited ? ownedEditedWord(adapter, ic) : keys.toString();
        if (edited) evidence = Collections.emptyMap();
        String typed = TypoEngine.compose(raw);
        if (start + typed.length() != adapter.caretPosition()) return;
        // Score this token as a complete word for the toolbar. Only a real boundary can auto-commit it.
        String scoredText = typed + " ";
        List<TypoEngine.Candidate> candidates = KoreanLexicon.current().analyze(raw + " ", evidence, rules);
        for (TypoEngine.Candidate c : candidates) {
            boolean auto = c.automaticEligible
                    && (c.source == TypoEngine.Source.RULE ? personalAuto : automatic)
                    && (c.matchedRules.isEmpty() || personalAuto);
            if (!suggestions && !auto) continue;
            if (!scoredText.startsWith(c.original, c.start)) continue;
            String result = scoredText.substring(0, c.start) + c.replacement
                    + scoredText.substring(c.start + c.original.length());
            if (!result.endsWith(" ")) continue;
            original = typed;
            candidateStart = start;
            replacement = result.substring(0, result.length() - 1);
            autoEligible = auto;
            matchedRules = c.matchedRules;
            return;
        }
    }

    private void evaluateDorok(EditorAdapter adapter, InputConnection ic, boolean atBoundary) {
        if ((!suggestions && !automatic) || adapter.page() != EditorPolicy.Page.KOREAN
                || !dorok.hasAlternatives() || ic == null || adapter.hasSelection() || adapter.caretPosition() < 0) return;
        CharSequence before = ic.getTextBeforeCursor(Math.min(adapter.caretPosition(), 256), 0);
        if (before == null) return;
        DorokTypo.Fix fix = dorok.findInText(dorok.log, before.toString());
        if (fix == null || (replacement != null && !matchedRules.isEmpty() && fix.delta <= DorokTypo.T_AUTO_UU)) return;
        boolean auto = automatic && fix.delta > DorokTypo.T_AUTO_UU;
        if (!suggestions && !auto) return;
        suggestedStroke = dorok.log.get(fix.strokeIndex);
        original = fix.oldTail;
        replacement = fix.newTail;
        chipText = fix.label;
        candidateStart = adapter.caretPosition() - original.length();
        autoEligible = auto;
        if (atBoundary && auto) {
            // Re-evaluate remaining taps as in DOROK beforeBoundary; the final edit has one undo.
            java.util.ArrayList<DorokTypo.Stroke> working = new java.util.ArrayList<>(dorok.log);
            String actual = before.toString(), result = actual;
            int changedStart = actual.length();
            while (fix != null && fix.delta > DorokTypo.T_AUTO_UU) {
                int at = result.length() - fix.oldTail.length();
                changedStart = Math.min(changedStart, at);
                result = result.substring(0, at) + fix.newTail;
                working.set(fix.strokeIndex, new DorokTypo.Stroke(fix.replacement, (char) 0, 0));
                fix = dorok.findInText(working, result);
            }
            original = actual.substring(changedStart);
            replacement = result.substring(changedStart);
            candidateStart = adapter.caretPosition() - original.length();
            if (personalAuto) {
                CorrectionBatch.Result batch = CorrectionBatch.apply(replacement, rules);
                replacement = batch.text;
                matchedRules = batch.hits;
            } else matchedRules = Collections.emptyList();
        }
    }

    private void applyExtraVowelRules(String typed) {
        Map<String,String> activeRules = personalAuto ? rules : Collections.emptyMap();
        List<DorokTypo.ExtraVowelFix> extra = DorokTypo.extraVowelFixes(typed, activeRules);
        if (extra.isEmpty()) return;
        if (extra.size() == 1 && CorrectionBatch.apply(typed, activeRules).hits.isEmpty()) {
            String candidate = extra.get(0).after;
            // DOROK also finds plausible deletions in valid words. Accept a single deletion only
            // with independent dictionary evidence and a strong improvement in the original LM.
            if (KoreanLexicon.attested(typed) || !KoreanLexicon.attested(candidate)
                    || DorokTypo.score(candidate) - DorokTypo.score(typed) < 15.0) return;
        }
        CorrectionBatch.Result result = CorrectionBatch.apply(extra.get(extra.size() - 1).after, activeRules);
        original = typed;
        replacement = result.text;
        matchedRules = result.hits;
        candidateStart = start;
        autoEligible = true;
    }

    private boolean boundary(String key, String separator, EditorAdapter adapter, InputConnection ic) {
        if (!trailing.isEmpty()) resetTrace();
        String typed = edited ? ownedEditedWord(adapter, ic) : TypoEngine.compose(keys.toString());
        boolean ownWord = !typed.isEmpty() && !overflow && start >= 0
                && start + typed.length() == adapter.caretPosition() && !adapter.hasSelection();
        if (ownWord) {
            LearnedTypos.recordCompletedWord(context);
            SpellBook.countedWord(context);
            if (edited && LearnedTypos.enabled(context) && suffixMatches(ic, typed)) {
                learning.onWordEnd(context, typed);
            }
        }
        if (ownWord) {
            evaluate(adapter, ic);
            if (!edited && adapter.page() == EditorPolicy.Page.KOREAN) {
                evaluateDorok(adapter, ic, true);
                if (automatic && (candidateStart >= start || replacement == null))
                    applyExtraVowelRules(typed);
            }
        }
        if (replacement == null && ownWord && adapter.page() == EditorPolicy.Page.KOREAN) {
            spelling = SpellBook.suggest(context, typed);
            if (spelling != null) {
                original = typed;
                candidateStart = start;
                replacement = spelling.replacement;
                autoEligible = SpellBook.automatic(context) && spellingCanAutoApply(typed, ic);
            }
        }
        boolean changed = replacement != null && autoEligible && apply(adapter, ic, false);
        boolean redraw = adapter.onKey(key);
        if (changed && !separator.isEmpty()) {
            undoOriginal += separator;
            undoReplacement += separator;
            undoEnd += separator.length();
        } else if (changed) {
            undoOriginal = undoReplacement = null;
        }
        if (!changed && label() != null && !separator.isEmpty()) {
            trailing = separator;
        } else resetTrace();
        return redraw;
    }

    private boolean spellingCanAutoApply(String word, InputConnection ic) {
        // The bare form can also be the verb 배다 as in '냄새가 배게'. Preserve ambiguous
        // running prose and let the user tap the candidate; the noun with a particle is explicit.
        if (!"배게".equals(word) || start == 0) return true;
        if (ic == null) return false;
        int lookback = Math.min(start, 32);
        CharSequence tail = ic.getTextBeforeCursor(lookback + word.length(), 0);
        if (tail == null || tail.length() != lookback + word.length()) return false;
        String before = tail.subSequence(0, lookback).toString();
        int end = before.length();
        while (end > 0 && (before.charAt(end - 1) == ' ' || before.charAt(end - 1) == '\t')) end--;
        if (end == 0) return lookback == start;
        if ("\n.!?…".indexOf(before.charAt(end - 1)) >= 0) return true;
        int index = end;
        while (index > 0 && Character.isLetter(before.charAt(index - 1))) index--;
        switch (before.substring(index, end)) {
            case "새": case "이": case "그": case "저": case "내": case "제": case "우리":
            case "푹신한": case "부드러운": case "딱딱한": case "낮은": case "높은": return true;
            default: return false;
        }
    }

    private boolean apply(EditorAdapter adapter, InputConnection ic, boolean manual) {
        String oldValue = original + trailing;
        String newValue = replacement + trailing;
        boolean matchesAnchor = candidateStart >= 0 && candidateStart + oldValue.length() == adapter.caretPosition();
        boolean success = matchesAnchor && replace(adapter, ic, oldValue, newValue);
        if (success) {
            undoOriginal = oldValue;
            undoReplacement = newValue;
            undoTime = SystemClock.uptimeMillis();
            undoEnd = adapter.caretPosition();
            undoSpelling = spelling;
            if (spelling != null) SpellBook.accepted(context, spelling);
            if (!manual) for (String rule : matchedRules) LearnedTypos.recordAutoCorrection(context, rule);
            if (manual && spelling == null) {
                if (suggestedStroke != null) recordAcceptedTouch(suggestedStroke);
                else confirmedNeighbor = verifiedNeighbor();
            }
        }
        dorok.log.clear();
        resetTrace();
        return success;
    }

    private void recordAcceptedTouch(DorokTypo.Stroke stroke) {
        if (stroke.revision < 0 || !TouchLearning.enabled(context)
                || stroke.revision != TouchLearning.revision(context)
                || SystemClock.uptimeMillis() - stroke.time > 15000) return;
        EditorPolicy.Page page = EditorPolicy.Page.KOREAN;
        int wanted = TouchGeometry.index(page, String.valueOf(stroke.alternate));
        int actual = TouchGeometry.index(page, String.valueOf(stroke.c));
        TouchHistory.record(context, page, stroke.landscape, wanted, actual,
                stroke.x, stroke.y, TouchHistory.Source.CORRECTION);
    }

    private boolean delete(EditorAdapter adapter, InputConnection ic) {
        String before = edited ? ownedEditedWord(adapter, ic) : TypoEngine.compose(keys.toString());
        if (adapter.page() != EditorPolicy.Page.KOREAN || !LearnedTypos.enabled(context)
                || before.isEmpty() || !trailing.isEmpty() || adapter.hasSelection() || start < 0
                || start + before.length() != adapter.caretPosition() || !suffixMatches(ic, before)) {
            clear();
            return adapter.onKey("@backspace");
        }
        learning.onDelete(before, true);
        edited = true;
        boolean composing = adapter.composing();
        boolean redraw = adapter.onKey("@backspace");
        int newEnd = composing ? adapter.caretPosition() : start + before.length() - 1;
        if (newEnd < start) { clear(); return redraw; }
        if (keys.length() > 0) keys.setLength(keys.length() - 1);
        if (!composing) awaitedDeleteCaret = newEnd;
        neighbors.keySet().removeIf(i -> i >= keys.length());
        original = replacement = chipText = null;
        candidateStart = -1;
        suggestedStroke = null;
        spelling = null;
        autoEligible = false;
        return redraw;
    }

    // Backspace in the live composer can leave a different syllable split from replaying its raw prefix.
    // Only inspect the short word whose start was anchored by this IME, after a user initiated an edit.
    private String ownedEditedWord(EditorAdapter adapter, InputConnection ic) {
        int len = adapter.caretPosition() - start;
        if (start < 0 || len <= 0 || len > MAX_KEYS || ic == null || adapter.hasSelection()) return "";
        CharSequence word = ic.getTextBeforeCursor(len, 0);
        if (word == null || word.length() != len) return "";
        for (int i = 0; i < len; i++) if (!Character.isLetter(word.charAt(i))) return "";
        return word.toString();
    }

    private static boolean suffixMatches(InputConnection ic, String text) {
        if (ic == null || text.isEmpty()) return false;
        CharSequence before = ic.getTextBeforeCursor(text.length(), 0);
        return before != null && text.contentEquals(before);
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
