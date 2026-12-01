package com.thock.keyboard;

import android.content.Context;
import android.text.Annotation;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.SuggestionSpan;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** The editor moves the annotation with the word. Never act on a remembered offset alone. */
final class CorrectionMarks {
    private static final String KEY = "com.thock.keyboard.correction";
    private static final LinkedHashMap<String, Mark> marks = new LinkedHashMap<>();
    private static EditorInfo owner;
    private static Mark active;

    private static final class Mark {
        final String text, alternative;
        final List<String> spellingRules;
        int plainStart = -1;
        String leftContext;
        Mark(String text, String alternative, List<String> spellingRules) {
            this.text = text;
            this.alternative = alternative;
            this.spellingRules = spellingRules;
        }
    }

    static void reset() {
        owner = null;
        active = null;
        marks.clear();
    }

    static void clearSelection() { active = null; }

    static String label() {
        return active == null ? null : active.text + " → " + active.alternative;
    }

    static CharSequence decorate(Context c, Typo.Host h, CharSequence text, String alternative,
                                 List<String> spellingRules) {
        if (c == null || text.length() == 0 || alternative.isEmpty() || !Typo.usable(h)) return text;
        if (h.editor() != owner) { reset(); owner = h.editor(); }
        Mark mark = new Mark(text.toString(), alternative, spellingRules);
        String id = UUID.randomUUID().toString();
        SpannableString styled = new SpannableString(text);
        int flags = spellingRules == null ? SuggestionSpan.FLAG_EASY_CORRECT : SuggestionSpan.FLAG_MISSPELLED;
        // Android 8–11 only paint a misspelling when EASY_CORRECT is also present.
        if (spellingRules != null && android.os.Build.VERSION.SDK_INT < 31)
            flags |= SuggestionSpan.FLAG_EASY_CORRECT;
        styled.setSpan(new SuggestionSpan(c, new String[]{alternative}, flags),
                0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        styled.setSpan(new Annotation(KEY, id), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        marks.put(id, mark);
        if (marks.size() > 512) marks.remove(marks.keySet().iterator().next());
        return styled;
    }

    static boolean hasMarks(Typo.Host h) {
        return !marks.isEmpty() && owner == h.editor();
    }

    /** Keep unchanged words outside a batch correction's underline. */
    static CharSequence automatic(Context c, Typo.Host h, String text, String original) {
        if (c == null || text.isEmpty() || original.isEmpty()) return text;
        String[] before = original.split(" ", -1), after = text.split(" ", -1);
        if (before.length != after.length) return decorate(c, h, text, original, null);
        android.text.SpannableStringBuilder result = new android.text.SpannableStringBuilder();
        for (int i = 0; i < after.length; i++) {
            if (i > 0) result.append(' ');
            result.append(after[i].equals(before[i]) ? after[i] : decorate(c, h, after[i], before[i], null));
        }
        return result;
    }

    private static ExtractedText snapshot(InputConnection ic) {
        ExtractedTextRequest req = new ExtractedTextRequest();
        req.flags = InputConnection.GET_TEXT_WITH_STYLES;
        req.hintMaxChars = 512;
        try { return ic == null ? null : ic.getExtractedText(req, 0); }
        catch (RuntimeException unsupported) { return null; }
    }

    // Some web editors accept styled input but return only plain text to their IME.
    // Keep an exact, session-local anchor only after the editor confirms the commit.
    static void remember(Typo.Host h, CharSequence committed) {
        if (!(committed instanceof Spanned) || !hasMarks(h)) return;
        Spanned sent = (Spanned) committed;
        ExtractedText e = snapshot(h.ic());
        if (e == null || e.text == null || e.partialStartOffset > 0 ||
                e.selectionStart != e.selectionEnd || e.selectionEnd > e.text.length()) return;
        int base = e.selectionEnd - sent.length();
        if (base < 0 || !sent.toString().contentEquals(e.text.subSequence(base, e.selectionEnd))) return;
        for (Annotation tag : sent.getSpans(0, sent.length(), Annotation.class)) {
            if (!KEY.equals(tag.getKey())) continue;
            Mark m = marks.get(tag.getValue());
            if (m == null) continue;
            int from = base + sent.getSpanStart(tag);
            if (e.text instanceof Spanned) {
                Spanned returned = (Spanned) e.text;
                boolean retained = false;
                for (Annotation actual : returned.getSpans(from, from + m.text.length(), Annotation.class))
                    if (KEY.equals(actual.getKey()) && tag.getValue().equals(actual.getValue())) retained = true;
                if (retained) continue;
            }
            int start = e.startOffset + from;
            for (Mark older : marks.values()) {
                if (older.plainStart >= 0 && older.plainStart < start + m.text.length() &&
                        start < older.plainStart + older.text.length()) older.plainStart = -1;
            }
            m.plainStart = start;
            m.leftContext = e.text.subSequence(Math.max(0, from - 16), from).toString();
        }
    }

    /** Edit around a caret without putting the editor into word-selection mode. */
    private static boolean replace(InputConnection ic, int start, int end, String expected,
                                   CharSequence replacement, int cursor) {
        ic.beginBatchEdit();
        try {
            ExtractedText e = snapshot(ic);
            if (e == null || e.text == null || e.partialStartOffset > 0) return false;
            int from = start - e.startOffset, to = end - e.startOffset;
            if (from < 0 || to > e.text.length() || from >= to ||
                    !expected.contentEquals(e.text.subSequence(from, to)) ||
                    cursor != e.startOffset + e.selectionEnd || cursor < start || cursor > end) return false;
            if (e.selectionStart != e.selectionEnd) {
                if (e.selectionStart < from || e.selectionStart > to) return false;
                if (Math.min(e.selectionStart, e.selectionEnd) == from &&
                        Math.max(e.selectionStart, e.selectionEnd) == to)
                    return ic.commitText(replacement, 1);
                if (!ic.setSelection(cursor, cursor)) return false;
                ExtractedText caret = snapshot(ic);
                if (caret == null || caret.selectionStart != caret.selectionEnd ||
                        caret.startOffset + caret.selectionEnd != cursor) return false;
            }
            CharSequence original = e.text.subSequence(from, to);
            if (!ic.deleteSurroundingText(cursor - start, end - cursor)) return false;
            // Some editors acknowledge unsupported edits. Do not append a second copy.
            ExtractedText after = snapshot(ic);
            if (after != null && after.text != null && after.startOffset == e.startOffset &&
                    after.selectionStart == e.selectionStart && after.selectionEnd == e.selectionEnd &&
                    e.text.toString().contentEquals(after.text)) return false;
            if (ic.commitText(replacement, 1)) return true;
            if (after != null && after.selectionStart == after.selectionEnd &&
                    after.startOffset + after.selectionEnd == start) ic.commitText(original, 1);
            return false;
        } finally {
            ic.endBatchEdit();
        }
    }

    static void markSpelling(Context c, Typo.Host h, Spell.Sugg g) {
        if (c == null) return;
        InputConnection ic = h.ic();
        ExtractedText e = snapshot(ic);
        if (e == null || e.text == null || e.partialStartOffset > 0 ||
                e.selectionStart != e.selectionEnd || e.selectionEnd > e.text.length()) return;
        int start = e.selectionEnd - g.oldText.length();
        if (start < 0 || !g.oldText.contentEquals(e.text.subSequence(start, e.selectionEnd))) return;
        // Keep punctuation, the boundary character, and existing rich-text formatting intact.
        SpannableString decorated = new SpannableString(e.text.subSequence(start, e.selectionEnd));
        CharSequence word = decorate(c, h, g.word, g.correctWord, g.ids);
        if (!(word instanceof Spanned)) return;
        Spanned spans = (Spanned) word;
        for (Object span : spans.getSpans(0, word.length(), Object.class))
            decorated.setSpan(span, g.wordOffset, g.wordOffset + word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (replace(ic, e.startOffset + start, e.startOffset + e.selectionEnd, g.oldText,
                decorated, e.startOffset + e.selectionEnd)) remember(h, decorated);
    }

    private static final class Hit {
        final Mark mark;
        final int start, end, cursor;
        Hit(Mark mark, int start, int end, int cursor) {
            this.mark = mark; this.start = start; this.end = end; this.cursor = cursor;
        }
    }

    private static Hit hit(Typo.Host h) {
        if (!hasMarks(h) || !Typo.usable(h) || h.ic() == null) return null;
        ExtractedText e = snapshot(h.ic());
        if (e == null || e.partialStartOffset > 0 || e.text == null) return null;
        int lo = Math.min(e.selectionStart, e.selectionEnd), hi = Math.max(e.selectionStart, e.selectionEnd);
        if (lo < 0 || hi > e.text.length()) return null;
        if (e.text instanceof Spanned) {
            Spanned s = (Spanned) e.text;
            for (Annotation a : s.getSpans(lo, hi, Annotation.class)) {
                if (!KEY.equals(a.getKey())) continue;
                Mark m = marks.get(a.getValue());
                int from = s.getSpanStart(a), to = s.getSpanEnd(a);
                if (m != null && from <= lo && hi <= to && m.text.contentEquals(s.subSequence(from, to)))
                    return new Hit(m, e.startOffset + from, e.startOffset + to, e.startOffset + e.selectionEnd);
            }
        }
        for (Mark m : marks.values()) {
            if (m.plainStart < 0) continue;
            int from = m.plainStart - e.startOffset, to = from + m.text.length();
            if (from < 0 || from > lo || to < hi || to > e.text.length()) continue;
            if (from < m.leftContext.length() ||
                    !m.leftContext.contentEquals(e.text.subSequence(from - m.leftContext.length(), from)) ||
                    !m.text.contentEquals(e.text.subSequence(from, to))) {
                m.plainStart = -1;
                continue;
            }
            // A word that has since been extended is no longer the marked word.
            if (to < e.text.length() && Character.isLetterOrDigit(e.text.charAt(to))) continue;
            return new Hit(m, m.plainStart, e.startOffset + to, e.startOffset + e.selectionEnd);
        }
        return null;
    }

    static void selection(Typo.Host h) {
        Hit hit = hit(h);
        active = hit == null ? null : hit.mark;
    }

    static void apply(Context c, Typo.Host h) {
        Mark shown = active;
        active = null;
        Hit hit = hit(h);
        if (hit == null || shown != hit.mark) return;
        CharSequence replacement = shown.spellingRules == null
                ? decorate(c, h, shown.alternative, shown.text, null) : shown.alternative;
        if (replace(h.ic(), hit.start, hit.end, shown.text, replacement, hit.cursor)) {
            shown.plainStart = -1;
            remember(h, replacement);
            Typo.reset();
            Spell.reset(h);
            if (shown.spellingRules != null) Spell.record(c, shown.spellingRules);
        }
    }
}
