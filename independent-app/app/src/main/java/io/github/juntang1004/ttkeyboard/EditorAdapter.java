package io.github.juntang1004.ttkeyboard;

import io.github.juntang1004.ttkeyboard.EditorPolicy.Page;
import io.github.juntang1004.ttkeyboard.engine.HangulComposer;

import java.util.function.LongSupplier;

/**
 * Key handling and editor transactions, independent of Android classes so it runs as a JVM test.
 * State kept here is limited to the current composing syllable, page/shift flags, integer editor
 * flags and whether a selection exists. An eligible editor can reopen its preceding syllable.
 */
final class EditorAdapter {
    /** Narrow editor surface. Implementations must tolerate a missing connection. */
    interface Editor {
        void beginBatch();
        void endBatch();
        /** setComposingText(text, 1): replaces the composing region, or the selection if none. */
        boolean setComposing(String text);
        /** commitText(text, 1): replaces the composing region, or the selection if none. */
        boolean commit(String text);
        /** Returns the absolute start of a previous character reopened as a composing region. */
        default int reopenPrevious(HangulComposer composing, int expectedCaret, boolean deleting) { return -1; }
        /** Reopens the two adjacent characters just produced by moving a final consonant. */
        default int reopenSplit(String expected, int expectedCaret) { return -1; }
        /** Replace only the IME's own last committed password syllable, inside a batch. */
        boolean replaceOwned(int start, int end, String text);
        void finishComposing();
        /** Deletes one character (grapheme as the editor defines it) before the cursor via a DEL key. */
        void deleteBackward();
        void moveCursor(boolean left);
        /**
         * Raw editors only: delivers one printable ASCII character as hardware-style key events.
         * Returns false when no key mapping exists so the caller can commit text instead.
         */
        boolean sendKeyChar(char c);
        /** Sends an Enter key event, for raw or single-line editors without an action. */
        void sendEnter();
        boolean performAction(int action);
    }

    static final long DOUBLE_TAP_MS = 350;

    private final Editor editor;
    private final LongSupplier clock;
    private final HangulComposer composer = new HangulComposer();

    private Page basePage = Page.KOREAN;
    private boolean asciiOnly;
    private boolean numericPin;
    private Page page = Page.KOREAN;
    private Page returnPage = Page.KOREAN;
    private Page emojiReturnPage = Page.KOREAN;
    private Page textPage = Page.KOREAN;
    private boolean secondSymbols;
    private boolean shifted;
    private boolean capsLock;
    private long lastShift = Long.MIN_VALUE / 2;
    private int inputType;
    private int enterAction = EditorPolicy.ENTER_NEWLINE;
    private boolean raw;
    private boolean selection;
    private boolean password;
    // Absolute UTF-16 offsets only. No existing editor text is inspected, including passwords.
    private int caret = -1;
    private int pendingStart = -1;
    private String splitPrefix = "";
    private char beforeSplit;
    private final java.util.ArrayDeque<Integer> unacknowledgedEnds = new java.util.ArrayDeque<>();
    private boolean passwordRangeConfirmed;
    // At most the keystrokes of one unfinished syllable while a new masked cell is unconfirmed.
    private final StringBuilder waitingJamo = new StringBuilder(5);
    private boolean started;

    EditorAdapter(Editor editor, LongSupplier clock) {
        this.editor = editor;
        this.clock = clock;
    }

    Page page() { return page; }
    Page basePage() { return basePage; }
    Page textPage() { return textPage; }
    boolean secondSymbols() { return secondSymbols; }
    boolean asciiOnly() { return asciiOnly; }
    boolean numericPin() { return numericPin; }
    boolean limitKeyboard() { return asciiOnly || numericPin; }
    boolean shifted() { return shifted || capsLock; }
    boolean capsLocked() { return capsLock; }
    boolean composing() { return !composer.isEmpty(); }
    int caretPosition() { return caret; }
    int composingStart() { return pendingStart; }
    boolean hasSelection() { return selection; }
    boolean entersNewline() {
        return enterAction == EditorPolicy.ENTER_NEWLINE && !raw && EditorPolicy.multiLine(inputType);
    }
    void replacementCommitted(int end) {
        caret = end;
        selection = false;
    }

    /** Called from onStartInput. A restart in the same field type keeps the visible page (rotation). */
    void startInput(int type, int options, int customActionId, boolean customLabel,
                    int selStart, int selEnd, boolean restarting) {
        waitingJamo.setLength(0); // An old editor's queued characters never go to a new field.
        flush();
        password = EditorPolicy.passwordText(type);
        caret = replacementStart(selStart, selEnd);
        Page initial = EditorPolicy.initialPage(type, options);
        boolean nextAsciiOnly = EditorPolicy.asciiOnly(options);
        boolean keep = restarting && started && initial == basePage && type == inputType && asciiOnly == nextAsciiOnly;
        asciiOnly = nextAsciiOnly;
        numericPin = EditorPolicy.numericPassword(type);
        inputType = type;
        raw = EditorPolicy.rawKeys(type);
        enterAction = EditorPolicy.enterAction(options, customActionId, customLabel);
        selection = selStart >= 0 && selEnd >= 0 && selStart != selEnd;
        started = true;
        if (keep) return;
        basePage = initial;
        page = initial;
        secondSymbols = false;
        returnPage = initial;
        emojiReturnPage = initial;
        if (EditorPolicy.isTextPage(initial)) textPage = initial;
        shifted = false;
        capsLock = false;
    }

    /** Called from onFinishInputView/onFinishInput, before IME switching and settings. */
    void flush() {
        unacknowledgedEnds.clear();
        boolean finishSpan = !password && !composer.isEmpty();
        String undelivered = waitingJamo.toString();
        waitingJamo.setLength(0);
        passwordRangeConfirmed = false;
        composer.reset();
        splitPrefix = "";
        pendingStart = -1;
        if (finishSpan) editor.finishComposing();
        if (!undelivered.isEmpty()) {
            int next = following(caret, undelivered);
            caret = editor.commit(undelivered) ? next : -1;
        }
    }

    void finishInput() {
        flush();
        selection = false;
        caret = -1;
    }

    /** A remote editor can acknowledge the previous composing syllable after the next one is shown. */
    boolean consumeEarlierComposingSelection(int start, int end, int spanStart, int spanEnd) {
        if (start != end || end < 1 || spanEnd != end || spanStart != end - 1
                || !unacknowledgedEnds.contains(end)) return false;
        while (unacknowledgedEnds.removeFirst() != end) { /* discard earlier acknowledged spans */ }
        return !composer.isEmpty() && end < caret;
    }

    /** Mirrors onUpdateSelection. Drops composition when the cursor leaves the composing region. */
    void selectionChanged(int newStart, int newEnd, int candStart, int candEnd) {
        selection = newStart >= 0 && newEnd >= 0 && newStart != newEnd;
        int reported = replacementStart(newStart, newEnd);
        if (!composer.isEmpty()) {
            boolean collapsed = newStart >= 0 && newStart == newEnd;
            boolean matchingCaret = collapsed && caret >= 0 && newEnd == caret;
            boolean missingSpan = candStart == -1 && candEnd == -1;
            boolean reportedSpan = candStart >= 0 && candEnd == newEnd
                    && candEnd - candStart == composer.pending().length();
            if (password) {
                if (matchingCaret && missingSpan) {
                    passwordRangeConfirmed = true;
                    if (waitingJamo.length() != 0) {
                        waitingJamo.setLength(0);
                        editor.beginBatch();
                        try {
                            if (!editor.replaceOwned(pendingStart, caret, composer.pending())) flush();
                        } finally {
                            editor.endBatch();
                        }
                    }
                } else {
                    waitingJamo.setLength(0); // The user moved; never replay into a different selection.
                    flush();
                }
            } else if (collapsed && reportedSpan && (caret < 0 || matchingCaret)) {
                pendingStart = candStart;
            } else if (!matchingCaret || !missingSpan || pendingStart < 0) {
                flush();
            }
        }
        caret = reported;
    }

    private static int replacementStart(int start, int end) {
        return start < 0 || end < 0 ? -1 : Math.min(start, end);
    }

    private static int following(int position, String text) {
        return position < 0 ? -1 : position + text.length();
    }

    /** Handles one panel key. Returns true when page or shift state changed and the panel must redraw. */
    boolean onKey(String key) {
        if (key == null || key.isEmpty()) return false;
        if (isCommand(key)) return command(key);
        return literal(key);
    }

    static boolean isCommand(String key) {
        if (key.length() < 2 || key.charAt(0) != '@') return false;
        for (int i = 1; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return true;
    }

    private boolean command(String key) {
        switch (key) {
            case "@shift": return shift();
            case "@backspace": backspace(); return false;
            case "@enter": enter(); return false;
            case "@space": return literal(" ");
            case "@left": cursor(true); return false;
            case "@right": cursor(false); return false;
            case "@language": return language();
            case "@keypad":
                if (!EditorPolicy.isNumericPage(basePage) || page == basePage) return false;
                flush();
                setPage(basePage);
                return true;
            case "@symbols": return symbols();
            case "@more":
                if (page != Page.SYMBOLS) return false;
                secondSymbols = !secondSymbols;
                return true;
            case "@emoji":
                if (limitKeyboard()) return false;
                flush();
                if (page == Page.EMOJI) {
                    setPage(emojiReturnPage);
                } else {
                    emojiReturnPage = page;
                    setPage(Page.EMOJI);
                }
                return true;
            default: return false; // The service handles @settings and @ime.
        }
    }

    private boolean literal(String text) {
        if (numericPin && (text.length() != 1 || text.charAt(0) < '0' || text.charAt(0) > '9')) return false;
        if (asciiOnly && !text.chars().allMatch(c -> c >= 0x20 && c < 0x7f)) return false;
        boolean jamo = text.length() == 1 && page == Page.KOREAN && !raw
                && HangulComposer.isJamo(text.charAt(0));
        editor.beginBatch();
        try {
            if (jamo) {
                typeJamo(text.charAt(0));
            } else {
                flush();
                int next = following(caret, text);
                if (!raw || !rawKeys(text)) caret = editor.commit(text) ? next : -1;
                else caret = -1;
            }
        } finally {
            editor.endBatch();
        }
        selection = false;
        return releaseShift();
    }

    /** TYPE_NULL editors may ignore commitText; printable ASCII goes as key events when possible. */
    private boolean rawKeys(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!printableAscii(text.charAt(i))) return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!editor.sendKeyChar(text.charAt(i))) {
                editor.commit(text.substring(i));
                break;
            }
        }
        return true;
    }

    static boolean printableAscii(char c) {
        return c >= 0x20 && c < 0x7F;
    }

    private boolean releaseShift() {
        if (!shifted || capsLock) return false;
        shifted = false;
        return true;
    }

    private void reopenPreviousHangul(boolean deleting) {
        if (page != Page.KOREAN || password || selection || caret == 0 || !composer.isEmpty()) return;
        int start = editor.reopenPrevious(composer, caret, deleting);
        if (start >= 0) {
            pendingStart = start;
            caret = start + 1;
        }
    }

    private void typeJamo(char key) {
        reopenPreviousHangul(false);
        int start = pendingStart >= 0 ? pendingStart : caret;
        String before = composer.pending();
        String done = composer.type(key);
        String pending = composer.pending();
        if (password) {
            // The editor displays an ordinary masked character. Rewrite only our own one-unit
            // range, never an adjacent character inferred from editor text.
            if (pendingStart >= 0 && !passwordRangeConfirmed) {
                if (done.isEmpty() && waitingJamo.length() < 5) {
                    waitingJamo.append(key);
                } else {
                    // A broken/delayed editor may never acknowledge the first cell. Once this
                    // syllable ends, append only the new keystrokes, without rewriting that cell.
                    waitingJamo.append(key);
                    flush();
                }
                return;
            }
            String replacement = done + pending;
            boolean written = pendingStart < 0 ? editor.commit(replacement)
                    : caret == pendingStart + 1 && editor.replaceOwned(pendingStart, caret, replacement);
            if (!written || start < 0) {
                composer.reset();
                pendingStart = caret = -1;
                passwordRangeConfirmed = false;
                return;
            }
            // A length-preserving change to a previously confirmed cell stays in that cell.
            passwordRangeConfirmed = passwordRangeConfirmed && done.isEmpty();
            pendingStart = following(start, done);
            caret = following(pendingStart, pending);
            return;
        }
        if (!done.isEmpty()) {
            if (!editor.commit(done)) {
                flush();
                caret = -1;
                return;
            }
            start = following(start, done);
            boolean split = before.length() == 1 && !before.equals(done);
            splitPrefix = split ? done : "";
            if (split) beforeSplit = before.charAt(0);
        }
        displayPending(pending, start);
    }

    private void displayPending(String text, int start) {
        if (editor.setComposing(text)) {
            pendingStart = start;
            caret = following(start, text);
            if (start >= 0 && text.length() == 1 && (unacknowledgedEnds.isEmpty()
                    || unacknowledgedEnds.peekLast() != caret)) {
                if (unacknowledgedEnds.size() == 32) unacknowledgedEnds.removeFirst();
                unacknowledgedEnds.addLast(caret);
            }
        } else {
            // Plain-text editors may accept commits while rejecting composing spans.
            composer.reset();
            splitPrefix = "";
            pendingStart = -1;
            caret = editor.commit(text) ? following(start, text) : -1;
        }
    }

    private void backspace() {
        editor.beginBatch();
        try {
            if (selection) {
                // Close any composing region first so commitText replaces the selection itself.
                flush();
                editor.commit("");
            } else if (password && waitingJamo.length() > 0) {
                waitingJamo.setLength(waitingJamo.length() - 1);
                composer.backspace();
                if (waitingJamo.length() == 0) flush();
            } else if (password && passwordRangeConfirmed && pendingStart >= 0
                    && caret == pendingStart + 1 && composer.backspace()) {
                String remaining = composer.pending();
                int next = following(pendingStart, remaining);
                boolean replaced = editor.replaceOwned(pendingStart, caret, remaining);
                // Finalize the shortened syllable so stale offsets can never be reused after deletion.
                flush();
                caret = replaced ? next : -1;
            } else if (password) {
                flush();
                caret = -1;
                editor.deleteBackward();
            } else {
                reopenPreviousHangul(true);
                String before = composer.pending();
                if (composer.backspace()) {
                    String rest = composer.pending();
                    if (rest.isEmpty()) {
                        caret = editor.commit("") ? pendingStart : -1;
                        pendingStart = -1;
                    } else if (!restoreVowelSplit(before, rest)) displayPending(rest, pendingStart);
                } else {
                    caret = -1;
                    editor.deleteBackward();
                }
            }
        } finally {
            editor.endBatch();
        }
        selection = false;
    }

    private boolean restoreVowelSplit(String beforeDelete, String rest) {
        if (splitPrefix.isEmpty() || rest.length() != 1 || !HangulComposer.isJamo(rest.charAt(0))) return false;
        int start = editor.reopenSplit(splitPrefix + beforeDelete, caret);
        splitPrefix = "";
        if (start < 0) return false;
        composer.reset();
        composer.reopen(beforeSplit);
        unacknowledgedEnds.clear();
        displayPending(composer.pending(), start);
        return true;
    }

    private void enter() {
        flush();
        int before = caret;
        caret = -1;
        if (enterAction != EditorPolicy.ENTER_NEWLINE) {
            if (!editor.performAction(enterAction)) editor.sendEnter();
        } else if (!raw && EditorPolicy.multiLine(inputType)) {
            if (editor.commit("\n")) caret = following(before, "\n");
        } else {
            editor.sendEnter();
        }
        selection = false;
    }

    private void cursor(boolean left) {
        flush();
        caret = -1;
        editor.moveCursor(left);
        selection = false;
    }

    private boolean shift() {
        long now = clock.getAsLong();
        if (capsLock) {
            capsLock = false;
            shifted = false;
        } else if (shifted && now - lastShift < DOUBLE_TAP_MS) {
            capsLock = true;
        } else {
            shifted = !shifted;
        }
        lastShift = now;
        return true;
    }

    private boolean language() {
        if (limitKeyboard()) return false;
        flush();
        Page next;
        if (EditorPolicy.isTextPage(page) || page == Page.EMOJI
                || (page == Page.SYMBOLS && EditorPolicy.isTextPage(returnPage))) {
            next = textPage == Page.KOREAN ? Page.ENGLISH : Page.KOREAN;
        } else {
            next = textPage;
        }
        setPage(next);
        return true;
    }

    private boolean symbols() {
        if (numericPin) return false;
        flush();
        if (page == Page.SYMBOLS) {
            setPage(returnPage);
        } else {
            secondSymbols = false;
            if (page != Page.EMOJI) returnPage = page;
            else if (emojiReturnPage != Page.SYMBOLS) returnPage = emojiReturnPage;
            setPage(Page.SYMBOLS);
        }
        return true;
    }

    private void setPage(Page next) {
        page = next;
        if (next != Page.SYMBOLS && next != Page.EMOJI) secondSymbols = false;
        if (EditorPolicy.isTextPage(next)) textPage = next;
        shifted = false;
        capsLock = false;
    }
}
