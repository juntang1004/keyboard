package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import io.github.juntang1004.ttkeyboard.EditorPolicy.Page;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

public class EditorAdapterTest {
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;

    /**
     * Models the documented InputConnection semantics: composing/commit replace the composing span
     * or else the selection, DEL removes the selection or one code point, and selection updates
     * are delivered once per outermost batch.
     */
    static final class FakeEditor implements EditorAdapter.Editor {
        final StringBuilder text = new StringBuilder();
        int selStart, selEnd, compStart = -1, compEnd = -1, depth;
        EditorAdapter adapter;
        final List<String> events = new ArrayList<>();
        int updates;

        void load(String content, int start, int end) {
            text.setLength(0);
            text.append(content);
            selStart = start;
            selEnd = end;
            compStart = compEnd = -1;
        }

        private void replace(String value, boolean composing) {
            int start = compStart >= 0 ? compStart : selStart;
            int end = compStart >= 0 ? compEnd : selEnd;
            text.replace(start, end, value);
            selStart = selEnd = start + value.length();
            if (composing && !value.isEmpty()) {
                compStart = start;
                compEnd = start + value.length();
            } else {
                compStart = compEnd = -1;
            }
            changed();
        }

        private void changed() {
            if (depth == 0) report();
        }

        void report() {
            updates++;
            if (adapter != null) adapter.selectionChanged(selStart, selEnd,
                    omitCandidates ? -1 : compStart, omitCandidates ? -1 : compEnd);
        }

        /** User taps elsewhere in the editor. */
        void tap(int start, int end) {
            selStart = start;
            selEnd = end;
            report();
        }

        @Override public void beginBatch() { depth++; }
        @Override public void endBatch() {
            assertTrue("unbalanced batch", depth > 0);
            if (--depth == 0) report();
        }
        boolean allowComposing = true;
        boolean allowCommit = true;
        boolean ignoreCommittedText;
        boolean allowReplace = true;
        boolean omitCandidates;
        @Override public boolean setComposing(String value) {
            events.add("compose:" + value);
            if (allowComposing) replace(value, true);
            return allowComposing;
        }
        @Override public boolean commit(String value) {
            events.add("commit:" + value);
            if (allowCommit && !ignoreCommittedText) replace(value, false);
            return allowCommit;
        }
        @Override public boolean replaceOwned(int start, int end, String value) {
            assertEquals("only the immediately preceding UTF-16 unit belongs to the IME", 1, end - start);
            assertTrue("an owned replacement must be batched", depth > 0);
            events.add("owned:" + start + "-" + end);
            if (!allowReplace || !allowCommit) return false;
            selStart = start;
            selEnd = end;
            replace(value, false);
            return true;
        }
        @Override public void finishComposing() {
            events.add("finish");
            compStart = compEnd = -1;
            changed();
        }
        @Override public void deleteBackward() {
            events.add("del");
            compStart = compEnd = -1;
            if (selStart != selEnd) {
                text.delete(selStart, selEnd);
                selEnd = selStart;
            } else if (selStart > 0) {
                int before = text.offsetByCodePoints(selStart, -1);
                text.delete(before, selStart);
                selStart = selEnd = before;
            }
            changed();
        }
        @Override public void moveCursor(boolean left) {
            events.add(left ? "left" : "right");
            int at = left ? selStart : selEnd;
            if (selStart == selEnd) {
                if (left && at > 0) at = text.offsetByCodePoints(at, -1);
                if (!left && at < text.length()) at = text.offsetByCodePoints(at, 1);
            }
            selStart = selEnd = at;
            changed();
        }
        boolean keyMapMissing;
        @Override public boolean sendKeyChar(char c) {
            if (keyMapMissing) return false;
            events.add("key:" + c);
            return true;
        }
        @Override public void sendEnter() { events.add("enter"); }
        boolean acceptsAction = true;
        @Override public boolean performAction(int action) {
            events.add("action:" + action);
            return acceptsAction;
        }

        String visible() { return text.toString(); }
    }

    private FakeEditor editor;
    private long now;
    private EditorAdapter adapter;

    @Before
    public void setUp() {
        editor = new FakeEditor();
        adapter = new EditorAdapter(editor, () -> now);
        editor.adapter = adapter;
        start(TEXT, 0);
    }

    private void start(int type, int options) {
        adapter.startInput(type, options, 0, false, editor.selStart, editor.selEnd, false);
    }

    private void keys(String... keys) {
        for (String key : keys) adapter.onKey(key);
    }

    private void typeEach(String jamo) {
        for (int i = 0; i < jamo.length(); i++) adapter.onKey(String.valueOf(jamo.charAt(i)));
    }

    @Test
    public void composesKoreanInsideTheComposingRegion() {
        typeEach("ㅎㅏㄴㄱㅡㄹ");
        assertEquals("한글", editor.visible());
        assertEquals(1, editor.compStart);
        assertEquals(2, editor.compEnd);
        assertTrue(adapter.composing());
        assertEquals(0, editor.depth);
    }

    @Test
    public void spaceFinishesCompositionOnce() {
        typeEach("ㅇㅏㄴ");
        keys("@space");
        typeEach("ㄴㅕㅇ");
        assertEquals("안 녕", editor.visible());
        assertFalse("no duplicated syllable", editor.visible().contains("안안"));
    }

    @Test
    public void commitAndComposeShareOneBatch() {
        typeEach("ㄷㅏㄹ");
        int before = editor.updates;
        typeEach("ㄱ");
        typeEach("ㅏ"); // commits 달, composes 가 in one transaction
        assertEquals("달가", editor.visible());
        assertEquals(before + 2, editor.updates);
        assertTrue("composition survives its own selection updates", adapter.composing());
    }

    @Test
    public void backspaceWalksBackThroughJamoThenDeletes() {
        typeEach("ㄱㅏㄱㅏㅂㅅ");
        assertEquals("가값", editor.visible());
        keys("@backspace");
        assertEquals("가갑", editor.visible());
        keys("@backspace", "@backspace", "@backspace");
        assertEquals("가", editor.visible());
        assertFalse(adapter.composing());
        assertEquals(-1, editor.compStart);
        keys("@backspace");
        assertEquals("", editor.visible());
        keys("@backspace");
        assertEquals("", editor.visible());
    }

    @Test
    public void backspaceDeletesSelectionInsteadOfCharacter() {
        editor.load("abcdef", 1, 4);
        start(TEXT, 0);
        keys("@backspace");
        assertEquals("aef", editor.visible());
        assertTrue(editor.events.contains("commit:"));
    }

    @Test
    public void selectionMadeDuringCompositionIsDeletedWholly() {
        editor.load("xyz", 3, 3);
        start(TEXT, 0);
        typeEach("ㄱㅏ");
        editor.tap(0, 2);
        assertFalse("composition dropped when selection appears", adapter.composing());
        keys("@backspace");
        assertEquals("z가", editor.visible());
    }

    @Test
    public void typingReplacesSelection() {
        editor.load("hello", 0, 5);
        start(TEXT, 0);
        typeEach("ㅇㅏ");
        assertEquals("아", editor.visible());
        keys("@backspace");
        assertEquals("ㅇ", editor.visible());
    }

    @Test
    public void backspaceAfterReplacingSelectionDoesNotTreatStaleSelection() {
        editor.load("hello", 0, 5);
        start(TEXT, 0);
        editor.adapter = null; // updates arrive late
        keys("@language", "x", "@backspace");
        assertEquals("", editor.visible());
        assertTrue(editor.events.contains("del"));
    }

    @Test
    public void cursorTapAwayEndsCompositionWithoutLosingText() {
        editor.load("abc", 3, 3);
        start(TEXT, 0);
        typeEach("ㄴㅏ");
        editor.tap(1, 1);
        assertFalse(adapter.composing());
        typeEach("ㄱ");
        assertEquals("aㄱbc나", editor.visible());
    }

    @Test
    public void arrowKeysFinishCompositionFirst() {
        typeEach("ㄱㅏ");
        keys("@left");
        assertEquals(List.of("compose:ㄱ", "compose:가", "finish", "left"), editor.events);
        typeEach("ㄴ");
        assertEquals("ㄴ가", editor.visible());
        keys("@right", "@right");
        assertEquals(2, editor.selStart);
    }

    @Test
    public void emojiAndSupplementaryTextAreCommittedWhole() {
        keys("@language", "a", "😀", "b");
        assertEquals("a😀b", editor.visible());
        keys("@backspace", "@backspace");
        assertEquals("a", editor.visible());
        typeEach("😀");
        assertEquals("a😀", editor.visible());
    }

    @Test
    public void punctuationEndsCompositionAndLiteralAtSignIsText() {
        typeEach("ㄷㅏ");
        keys(".", "@", "@unknown");
        assertEquals("다.@", editor.visible());
        assertFalse(adapter.composing());
    }

    @Test
    public void jamoOnEnglishPageIsLiteral() {
        keys("@language");
        typeEach("ㄱㅏ");
        assertEquals("ㄱㅏ", editor.visible());
        assertEquals(-1, editor.compStart);
    }

    @Test
    public void enterPerformsEditorAction() {
        adapter.startInput(TEXT, EditorInfo.IME_ACTION_SEARCH, 0, false, 0, 0, false);
        typeEach("ㄱㅏ");
        keys("@enter");
        assertEquals("가", editor.visible());
        assertEquals("action:" + EditorInfo.IME_ACTION_SEARCH, editor.events.get(editor.events.size() - 1));
        assertFalse(adapter.composing());
    }

    @Test
    public void enterInsertsNewlineInMultiLineField() {
        adapter.startInput(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE,
                EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_ENTER_ACTION, 0, false, 0, 0, false);
        typeEach("ㄱㅏ");
        keys("@enter");
        typeEach("ㄴ");
        assertEquals("가\nㄴ", editor.visible());
    }

    @Test
    public void enterSendsKeyInSingleLineFieldWithoutAction() {
        keys("@enter");
        assertEquals(List.of("enter"), editor.events);
    }

    @Test
    public void customActionIdIsUsed() {
        adapter.startInput(TEXT, EditorInfo.IME_ACTION_DONE, 0x42, true, 0, 0, false);
        keys("@enter");
        assertEquals(List.of("action:66"), editor.events);
    }

    @Test
    public void rawEditorsNeverCompose() {
        adapter.startInput(InputType.TYPE_NULL, 0, 0, false, -1, -1, false);
        assertEquals(Page.ENGLISH, adapter.page());
        keys("@language");
        assertEquals(Page.KOREAN, adapter.page());
        typeEach("ㄱㅏ");
        assertEquals(List.of("commit:ㄱ", "commit:ㅏ"), editor.events);
        keys("@enter");
        assertEquals("enter", editor.events.get(editor.events.size() - 1));
    }

    @Test
    public void rawEditorsReceiveAsciiAsKeyEvents() {
        adapter.startInput(InputType.TYPE_NULL, 0, 0, false, -1, -1, false);
        keys("a", "@space", "Z", "~", "@", "é", "😀");
        assertEquals(List.of("key:a", "key: ", "key:Z", "key:~", "key:@", "commit:é", "commit:😀"), editor.events);
    }

    @Test
    public void rawEditorsFallBackToTextWithoutKeyMapping() {
        adapter.startInput(InputType.TYPE_NULL, 0, 0, false, -1, -1, false);
        editor.keyMapMissing = true;
        keys("q");
        assertEquals(List.of("commit:q"), editor.events);
    }

    @Test
    public void normalEditorsCommitAsciiAsText() {
        keys("@language", "a", "@space");
        assertEquals(List.of("commit:a", "commit: "), editor.events);
    }

    @Test
    public void printableAsciiRange() {
        assertTrue(EditorAdapter.printableAscii(' '));
        assertTrue(EditorAdapter.printableAscii('~'));
        assertFalse(EditorAdapter.printableAscii((char) 0x0A));
        assertFalse(EditorAdapter.printableAscii((char) 0x7F));
        assertFalse(EditorAdapter.printableAscii('가'));
    }

    @Test
    public void startPagesFollowFieldType() {
        start(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        assertEquals(Page.ENGLISH, adapter.page());
        start(InputType.TYPE_CLASS_PHONE, 0);
        assertEquals(Page.PHONE, adapter.page());
        start(InputType.TYPE_CLASS_DATETIME, 0);
        assertEquals(Page.DATE, adapter.page());
        start(TEXT, 0);
        assertEquals(Page.KOREAN, adapter.page());
    }

    @Test
    public void symbolsReturnToTheTextLanguageInUse() {
        assertTrue(adapter.onKey("@language"));
        assertEquals(Page.ENGLISH, adapter.page());
        assertTrue(adapter.onKey("@symbols"));
        assertEquals(Page.SYMBOLS, adapter.page());
        keys("!");
        assertEquals(Page.SYMBOLS, adapter.page());
        keys("@symbols");
        assertEquals(Page.ENGLISH, adapter.page());
        keys("@language", "@symbols", "@language");
        assertEquals("language key on symbols switches to the other language", Page.ENGLISH, adapter.page());
    }

    @Test
    public void symbolNumberSurvivesAnEditorRestartAndResetsForANewField() {
        assertFalse(adapter.onKey("@more"));
        keys("@symbols", "@more", "@emoji");
        adapter.startInput(TEXT, 0, 0, false, 0, 0, true);
        keys("@emoji");
        assertEquals(Page.SYMBOLS, adapter.page());
        assertTrue(adapter.secondSymbols());
        keys("@symbols", "@symbols");
        assertFalse(adapter.secondSymbols());
        keys("@more");
        assertTrue(adapter.secondSymbols());
        adapter.startInput(TEXT, 0, 0, false, 0, 0, false);
        keys("@symbols");
        assertFalse(adapter.secondSymbols());
    }

    @Test
    public void emojiClosesCompositionAndReturnsToItsOrigin() {
        typeEach("ㄱㅏ");
        keys("@symbols", "@emoji", "👩‍💻", "@emoji");
        assertEquals("가👩‍💻", editor.visible());
        assertEquals(Page.SYMBOLS, adapter.page());
        keys("@symbols");
        assertEquals(Page.KOREAN, adapter.page());
        keys("@language", "@emoji", "@symbols", "@symbols");
        assertEquals(Page.ENGLISH, adapter.page());
        keys("@emoji", "@language");
        assertEquals(Page.KOREAN, adapter.page());
    }

    @Test
    public void emojiCommandCannotEscapeRestrictedFields() {
        start(TEXT, EditorInfo.IME_FLAG_FORCE_ASCII);
        keys("@emoji", "🙂");
        assertEquals(Page.ENGLISH, adapter.page());
        start(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0);
        keys("@emoji", "🙂");
        assertEquals(Page.NUMBER, adapter.page());
        assertEquals("", editor.visible());
    }

    @Test
    public void symbolsToggleFinishesComposition() {
        typeEach("ㄱㅏ");
        keys("@symbols", "1", "@symbols");
        typeEach("ㄴ");
        assertEquals("가1ㄴ", editor.visible());
    }

    @Test
    public void numericFieldsReturnToTheirOwnPage() {
        start(InputType.TYPE_CLASS_PHONE, 0);
        keys("@symbols");
        assertEquals(Page.SYMBOLS, adapter.page());
        keys("@symbols");
        assertEquals(Page.PHONE, adapter.page());
        keys("@language");
        assertEquals(Page.KOREAN, adapter.page());
        keys("@language");
        assertEquals(Page.ENGLISH, adapter.page());
        keys("@keypad");
        assertEquals(Page.PHONE, adapter.page());
        start(InputType.TYPE_CLASS_NUMBER, 0);
        keys("@symbols", "@language");
        assertEquals(Page.ENGLISH, adapter.page());
        keys("@symbols", "@symbols");
        assertEquals(Page.ENGLISH, adapter.page());
    }

    @Test public void asciiFlagAndNumericPinBlockIncompatibleKeys() {
        start(TEXT, EditorInfo.IME_FLAG_FORCE_ASCII);
        keys("@language", "ㅏ", "@symbols", "π", "@symbols", "a");
        assertEquals(Page.ENGLISH, adapter.page());
        assertEquals("a", editor.visible());
        start(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0);
        keys("@language", "@symbols", ".", "2");
        assertEquals(Page.NUMBER, adapter.page());
        assertTrue(editor.visible().endsWith("2"));
        assertFalse(editor.visible().contains("."));
    }

    @Test
    public void restartInSameFieldKeepsPageButNewFieldResets() {
        keys("@language", "@symbols");
        adapter.startInput(TEXT, 0, 0, false, 0, 0, true);
        assertEquals("rotation keeps symbols page", Page.SYMBOLS, adapter.page());
        adapter.startInput(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, 0, false, 0, 0, true);
        assertEquals("changed type restarts page", Page.ENGLISH, adapter.page());
        keys("@symbols");
        adapter.startInput(TEXT, 0, 0, false, 0, 0, false);
        assertEquals(Page.KOREAN, adapter.page());
    }

    @Test
    public void restartWhileComposingClosesComposition() {
        typeEach("ㄱㅏ");
        adapter.startInput(TEXT, 0, 0, false, 1, 1, true);
        assertFalse(adapter.composing());
        assertEquals(-1, editor.compStart);
        assertEquals("가", editor.visible());
    }

    @Test
    public void finishInputCommitsPendingSyllable() {
        typeEach("ㅁㅜㄴ");
        adapter.finishInput();
        assertEquals("문", editor.visible());
        assertEquals(-1, editor.compStart);
        assertFalse(adapter.composing());
        adapter.finishInput();
        assertEquals(1, editor.events.stream().filter("finish"::equals).count());
    }

    @Test
    public void shiftIsOneShotAndDoubleTapLocks() {
        keys("@language");
        assertTrue(adapter.onKey("@shift"));
        assertTrue(adapter.shifted());
        assertTrue("redraw after one-shot release", adapter.onKey("A"));
        assertFalse(adapter.shifted());

        now = 1000;
        keys("@shift");
        now = 1200;
        keys("@shift");
        assertTrue(adapter.shifted());
        keys("A", "B");
        assertTrue("caps lock stays", adapter.shifted());
        now = 5000;
        keys("@shift");
        assertFalse(adapter.shifted());
    }

    @Test
    public void slowSecondShiftTapUnshifts() {
        now = 1000;
        keys("@shift");
        now = 2000;
        keys("@shift");
        assertFalse(adapter.shifted());
    }

    @Test
    public void pageChangeClearsShift() {
        keys("@shift", "@language");
        assertFalse(adapter.shifted());
    }

    @Test
    public void koreanShiftedDoubleConsonant() {
        keys("@shift", "ㅃ");
        assertFalse(adapter.shifted());
        typeEach("ㅏㅇ");
        assertEquals("빵", editor.visible());
    }

    @Test
    public void commandRecognition() {
        assertTrue(EditorAdapter.isCommand("@shift"));
        assertTrue(EditorAdapter.isCommand("@more"));
        assertFalse(EditorAdapter.isCommand("@"));
        assertFalse(EditorAdapter.isCommand("@A"));
        assertFalse(EditorAdapter.isCommand("@1"));
        assertFalse(EditorAdapter.isCommand("a@b"));
    }

    @Test
    public void serviceCommandsAndEmptyKeysDoNothingHere() {
        assertFalse(adapter.onKey("@settings"));
        assertFalse(adapter.onKey("@ime"));
        assertFalse(adapter.onKey("@more"));
        assertFalse(adapter.onKey(""));
        assertFalse(adapter.onKey(null));
        assertTrue(editor.events.isEmpty());
    }

    @Test
    public void absentCandidateOffsetsKeepAnAcceptedSpanAtItsExactUtf16Caret() {
        editor.omitCandidates = true;
        keys("😀");
        typeEach("ㄷㅏㄹㄱㅏ");
        assertEquals("😀달가", editor.visible());
        assertEquals(4, editor.selStart);
        assertTrue(adapter.composing());
        keys("@backspace");
        assertEquals("😀달ㄱ", editor.visible());
        editor.tap(2, 2);
        assertFalse(adapter.composing());
        typeEach("ㅂㅏ");
        assertEquals("😀바달ㄱ", editor.visible());
        editor.tap(2, 3);
        assertFalse(adapter.composing());
    }

    @Test public void passwordKoreanUsesOnlyCommitsAndOneOwnedCharacter() {
        for (int variation : new int[]{InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD}) {
            editor.load("😀끝", 2, 2);
            start(TEXT | variation, 0);
            keys("@language");
            typeEach("ㅎㅏㄴㄱㅡㄹ");
            assertEquals("😀한글끝", editor.visible());
            assertEquals(-1, editor.compStart);
            assertTrue(editor.events.contains("owned:2-3"));
            assertTrue(editor.events.contains("owned:3-4"));
            assertFalse(editor.events.stream().anyMatch(e -> e.startsWith("compose:")));
            adapter.flush();
            assertFalse(adapter.composing());
        }
    }

    @Test public void passwordCursorSelectionDeletionAndNewFieldReleaseOwnership() {
        editor.load("앞뒤", 1, 1);
        start(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        keys("@language");
        typeEach("ㄱㅏ");
        editor.tap(0, 0);
        typeEach("ㅅㅏ");
        assertEquals("사앞가뒤", editor.visible());
        editor.tap(1, 3);
        typeEach("ㄴㅏ");
        assertEquals("사나뒤", editor.visible());
        keys("@backspace");
        assertFalse(adapter.composing());
        assertEquals("사ㄴ뒤", editor.visible());
        keys("@backspace");
        typeEach("ㅁㅜ");
        assertEquals("사무뒤", editor.visible());
        adapter.finishInput();
        editor.load("새", 1, 1);
        start(TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0);
        keys("@language");
        typeEach("ㄹㅗ");
        assertEquals("새로", editor.visible());
    }

    @Test public void rejectingPasswordEditorsPreserveOtherTextAndDropOwnership() {
        editor.load("앞뒤", 1, 1);
        start(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        keys("@language");
        typeEach("ㄱ");
        editor.allowReplace = false;
        typeEach("ㅏ");
        assertEquals("앞ㄱ뒤", editor.visible());
        assertFalse(adapter.composing());
        editor.allowCommit = false;
        typeEach("ㄴ");
        assertEquals("앞ㄱ뒤", editor.visible());
        assertFalse(adapter.composing());
        editor.allowReplace = editor.allowCommit = true;
        typeEach("ㄴㅏ");
        assertEquals("앞ㄱ나뒤", editor.visible());
    }

    @Test public void passwordCoalescesRapidJamoUntilTheNewCellIsAcknowledged() {
        editor.adapter = null;
        start(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        keys("@language");
        typeEach("ㄱㅏㅂㅅ");
        assertEquals("ㄱ", editor.visible());
        assertFalse(editor.events.stream().anyMatch(e -> e.startsWith("owned:")));
        adapter.selectionChanged(1, 1, -1, -1);
        assertEquals("값", editor.visible());
        typeEach("ㅏ");
        assertEquals("갑사", editor.visible());
    }

    @Test public void missingPasswordAcknowledgementNeverSelectsTheFollowingText() {
        editor.load("앞뒤", 1, 1);
        editor.adapter = null;
        start(TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0);
        keys("@language");
        typeEach("ㄱㅏㄴㄷ");
        assertEquals("앞ㄱㅏㄴㄷ뒤", editor.visible());
        assertFalse(editor.events.stream().anyMatch(e -> e.startsWith("owned:")));
        assertFalse(adapter.composing());
    }

    @Test public void passwordInputFilterThatSilentlyIgnoresACommitCannotExposeAnotherCellToReplacement() {
        editor.load("앞뒤", 1, 1);
        start(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        keys("@language");
        editor.adapter = null;
        editor.ignoreCommittedText = true;
        typeEach("ㄱㅏ");
        adapter.selectionChanged(1, 1, -1, -1);
        assertEquals("앞뒤", editor.visible());
        assertFalse(editor.events.stream().anyMatch(e -> e.startsWith("owned:")));
        assertFalse(adapter.composing());
    }

    @Test public void anEditorRejectingCompositionStillReceivesEachLetter() {
        editor.allowComposing = false;
        typeEach("ㄱㅏ");
        assertEquals("ㄱㅏ", editor.visible());
        assertFalse(adapter.composing());
    }

    @Test public void rejectedEditorActionFallsBackToEnter() {
        start(TEXT, EditorInfo.IME_ACTION_SEARCH);
        editor.acceptsAction = false;
        keys("@enter");
        assertEquals(List.of("action:" + EditorInfo.IME_ACTION_SEARCH, "enter"), editor.events);
    }
}
