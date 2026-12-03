package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.text.InputType;
import android.text.SegmentFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.HandwritingGesture;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.SelectRangeGesture;
import android.view.inputmethod.TextBoundsInfo;
import android.view.inputmethod.TextBoundsInfoResult;
import android.widget.EditText;
import android.widget.TextView;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CorrectionFlowTest {
    private ActivityController<SettingsActivity> activity;
    private ServiceController<KeyboardService> controller;
    private KeyboardService service;
    private KeyboardPanel panel;
    private EditText field;
    private int reads;
    private int contextAction;
    private boolean deliverKeyEvents;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        controller = Robolectric.buildService(KeyboardService.class).create();
        service = controller.get();
        field = activity.get().findViewById(R.id.tt_test_field);
        field.requestFocus();
    }

    @After public void finish() {
        controller.destroy();
        activity.pause().stop().destroy();
    }

    private void open(int inputType, int options) {
        open(inputType, options, -1, -1);
    }

    private void open(int inputType, int options, int initialStart, int initialEnd) {
        field.setInputType(inputType);
        if (initialStart >= 0) field.setSelection(initialStart, initialEnd);
        EditorInfo info = new EditorInfo();
        InputConnection original = field.onCreateInputConnection(info);
        assertNotNull(original);
        info.imeOptions = options;
        info.initialSelStart = field.getSelectionStart();
        info.initialSelEnd = field.getSelectionEnd();
        service.onCreateInputMethodInterface().startInput(new InputConnectionWrapper(original, false) {
            @Override public boolean performContextMenuAction(int id) {
                contextAction = id;
                return super.performContextMenuAction(id);
            }

            @Override public boolean sendKeyEvent(KeyEvent event) {
                return deliverKeyEvents ? field.dispatchKeyEvent(event) : super.sendKeyEvent(event);
            }

            @Override public CharSequence getTextBeforeCursor(int max, int flags) {
                reads++;
                return super.getTextBeforeCursor(max, flags);
            }
            @Override public CharSequence getSelectedText(int flags) {
                reads++;
                return super.getSelectedText(flags);
            }
        }, info);
        panel = (KeyboardPanel)service.onCreateInputView();
        reads = 0;
    }
    private void type(String raw) {
        for (int i=0; i<raw.length(); i++) service.onKey(String.valueOf(raw.charAt(i)));
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(110, java.util.concurrent.TimeUnit.MILLISECONDS);
    }
    private static View suggestion(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if ("교정 제안 적용".contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()))
            return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++) {
                View found = suggestion(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test public void confirmedHangulResumesAtCaretAndLayoutSwitchDisablesIt() {
        field.setText("안고녕");
        open(InputType.TYPE_CLASS_TEXT, 0, 2, 2);
        service.onKey("ㅏ");
        assertEquals("안과녕", field.getText().toString());
        assertEquals(2, field.getSelectionEnd());
        service.onKey("@backspace");
        assertEquals("안고녕", field.getText().toString());

        SettingsTestViews.click(activity.get(), "앞글자 이어쓰기");
        assertFalse(KeyboardOptions.resumeHangul(service));
        open(InputType.TYPE_CLASS_TEXT, 0, 2, 2);
        service.onKey("ㅏ");
        assertEquals("안고ㅏ녕", field.getText().toString());
    }

    @Test public void resumeSkipsSelectionAndPersonalizationOptOut() {
        field.setText("고다");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 2);
        service.onKey("ㅏ");
        assertEquals("고ㅏ", field.getText().toString());
        service.onKey("@space");

        field.setText("고");
        open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, 1, 1);
        service.onKey("ㅏ");
        assertEquals("고ㅏ", field.getText().toString());
        assertEquals(0, reads);
    }

    @Test public void backspaceReopensCommittedHangulAfterTheCaretReturns() {
        field.setText("앞교뒤");
        open(InputType.TYPE_CLASS_TEXT, 0, 3, 3);
        field.setSelection(0);
        service.onUpdateSelection(3, 3, 0, 0, -1, -1);
        field.setSelection(2);
        service.onUpdateSelection(0, 0, 2, 2, -1, -1);
        service.onKey("@backspace");
        assertEquals("앞ㄱ뒤", field.getText().toString());
        assertEquals(2, field.getSelectionEnd());
        assertNull(suggestion(panel));
        service.onKey("@backspace");
        assertEquals("앞뒤", field.getText().toString());
        assertEquals(1, field.getSelectionEnd());
    }

    @Test public void committedBackspaceOptionIsIndependentOfResumingAndActiveComposition() {
        deliverKeyEvents = true;
        field.setText("교뒤");
        open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, 1, 1);
        service.onKey("@backspace");
        assertEquals(0, reads);

        SettingsTestViews.click(activity.get(), "완성 한글 자모 단위로 지우기");
        assertFalse(KeyboardOptions.deleteCommittedJamo(service));
        assertTrue(KeyboardOptions.resumeHangul(service));
        field.setText("교뒤");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 1);
        service.onKey("@backspace");
        assertEquals(0, reads);
        assertEquals("뒤", field.getText().toString());

        field.setText("교뒤");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 1);
        service.onKey("ㄹ");
        assertEquals("굘뒤", field.getText().toString());
        service.onKey("@backspace");
        assertEquals("교뒤", field.getText().toString());

        SettingsTestViews.click(activity.get(), "앞글자 이어쓰기");
        SettingsTestViews.click(activity.get(), "완성 한글 자모 단위로 지우기");
        assertFalse(KeyboardOptions.resumeHangul(service));
        assertTrue(KeyboardOptions.deleteCommittedJamo(service));
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 1);
        service.onKey("@backspace");
        assertEquals("ㄱ뒤", field.getText().toString());
    }

    @Test public void shiftSwipeMovesTheSelectionEndWithoutChangingTheText() {
        deliverKeyEvents = true;
        field.setText("가나다라");
        open(InputType.TYPE_CLASS_TEXT, 0, 2, 2);
        service.onKey(KeyGestures.SELECT_START);
        service.onKey(KeyGestures.SELECT_LEFT);
        assertEquals(2, field.getSelectionStart());
        assertEquals(1, field.getSelectionEnd());
        service.onKey(KeyGestures.SELECT_RIGHT);
        service.onKey(KeyGestures.SELECT_RIGHT);
        service.onKey(KeyGestures.SELECT_FINISH);
        assertEquals(2, field.getSelectionStart());
        assertEquals(3, field.getSelectionEnd());
        assertEquals("가나다라", field.getText().toString());
    }

    @Test public void reportedCaretTapExtendsFromHeldShiftAndStopsOnCancel() {
        field.setText("가나다라마");
        open(InputType.TYPE_CLASS_TEXT, 0, 2, 2);
        service.onKey(KeyGestures.SELECT_START);
        field.setSelection(4);
        service.onUpdateSelection(2, 2, 4, 4, -1, -1);
        assertEquals(2, field.getSelectionStart());
        assertEquals(4, field.getSelectionEnd());
        field.setSelection(1);
        service.onUpdateSelection(2, 4, 1, 1, -1, -1);
        assertEquals(2, field.getSelectionStart());
        assertEquals(1, field.getSelectionEnd());
        service.onKey(KeyGestures.SELECT_CANCEL);
        field.setSelection(3);
        service.onUpdateSelection(2, 1, 3, 3, -1, -1);
        assertEquals(3, field.getSelectionStart());
        assertEquals(3, field.getSelectionEnd());
    }

    @Test public void toolbarUndoUsesTheHostEditorsUndoAction() {
        field.setText("가나다");
        open(InputType.TYPE_CLASS_TEXT, 0, 3, 3);
        assertTrue(panel.findViewWithTag("@undo").performClick());
        assertEquals(android.R.id.undo, contextAction);
    }

    @Test public void toolbarUndoRestoresAnAutomaticCorrectionInOneTap() {
        assertTrue(TypingOptions.addRule(service, "고ㅓ", "과").ok());
        open(InputType.TYPE_CLASS_TEXT, 0, 0, 0);
        type("ㄱㅗㅓ");
        service.onKey("@space");
        assertEquals("과 ", field.getText().toString());
        assertTrue(panel.findViewWithTag("@undo").performClick());
        assertEquals("고ㅓ ", field.getText().toString());
        assertNotEquals(android.R.id.undo, contextAction);
    }

    @Test public void toolbarUndoRestoresEachRecentClipboardPasteOnOneTap() {
        field.setText("앞");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 1);
        var clipboard = service.getSystemService(android.content.ClipboardManager.class);
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("sample", "다도도더"));
        service.onStartInputView(service.getCurrentInputEditorInfo(), false);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        service.onKey("@pasteclip");
        service.onKey("@pasteclip");
        assertEquals("앞다도도더다도도더", field.getText().toString());
        assertTrue(panel.findViewWithTag("@undo").performClick());
        assertEquals("앞다도도더", field.getText().toString());
        assertTrue(panel.findViewWithTag("@undo").performClick());
        assertEquals("앞", field.getText().toString());
        assertNotEquals(android.R.id.undo, contextAction);
    }

    @Test @Config(sdk = 35)
    public void floatingToolbarRequestKeepsTheExactSelectedCharacters() {
        field.setText("가나다라");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 3);
        EditorInfo info = service.getCurrentInputEditorInfo();
        info.setSupportedHandwritingGestures(java.util.List.of(SelectRangeGesture.class));
        var characters = new SegmentFinder.PrescribedSegmentFinder(new int[]{0, 1, 1, 2, 2, 3, 3, 4});
        var line = new SegmentFinder.PrescribedSegmentFinder(new int[]{0, 4});
        Matrix screen = new Matrix();
        screen.setTranslate(100, 200);
        TextBoundsInfo geometry = new TextBoundsInfo.Builder(0, 4)
                .setMatrix(screen)
                .setCharacterBounds(new float[]{0, 0, 10, 20, 10, 0, 20, 20, 20, 0, 30, 20, 30, 0, 40, 20})
                .setCharacterFlags(new int[4]).setCharacterBidiLevel(new int[4])
                .setGraphemeSegmentFinder(characters).setWordSegmentFinder(line).setLineSegmentFinder(line).build();
        java.util.ArrayList<SelectRangeGesture> requests = new java.util.ArrayList<>();
        InputConnection connection = new InputConnectionWrapper(service.getCurrentInputConnection(), false) {
            @Override public void requestTextBoundsInfo(RectF bounds, java.util.concurrent.Executor executor,
                                                         java.util.function.Consumer<TextBoundsInfoResult> receiver) {
                executor.execute(() -> receiver.accept(new TextBoundsInfoResult(TextBoundsInfoResult.CODE_SUCCESS, geometry)));
            }

            @Override public void performHandwritingGesture(HandwritingGesture gesture, java.util.concurrent.Executor executor,
                                                             java.util.function.IntConsumer result) {
                requests.add((SelectRangeGesture) gesture);
            }
        };
        SelectionToolbar.show(service, field, connection, () -> false);
        SelectionToolbar.show(service, field, connection, () -> true);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(1, requests.size());
        assertEquals(115f, requests.get(0).getSelectionStartArea().centerX(), 0.01f);
        assertEquals(125f, requests.get(0).getSelectionEndArea().centerX(), 0.01f);
        assertEquals(210f, requests.get(0).getSelectionStartArea().centerY(), 0.01f);
        assertEquals("나다", field.getText().subSequence(field.getSelectionStart(), field.getSelectionEnd()).toString());
    }

    @Test @Config(sdk = 35)
    public void editorWithoutNativeSelectionGestureUsesFallbackOnce() {
        field.setText("가나다라");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 3);
        service.getCurrentInputEditorInfo().setSupportedHandwritingGestures(java.util.Collections.emptyList());
        java.util.concurrent.atomic.AtomicInteger fallbacks = new java.util.concurrent.atomic.AtomicInteger();
        SelectionToolbar.show(service, field, service.getCurrentInputConnection(), () -> false, fallbacks::incrementAndGet);
        SelectionToolbar.show(service, field, service.getCurrentInputConnection(), () -> true, fallbacks::incrementAndGet);
        assertEquals(1, fallbacks.get());
    }

    @Test public void fallbackPopupOpensAndCopiesThroughTheHostEditor() {
        field.setText("가나다라");
        open(InputType.TYPE_CLASS_TEXT, 0, 1, 3);
        activity.get().addContentView(panel, new ViewGroup.LayoutParams(360, 250));
        panel.layout(0, 0, 360, 250);
        java.util.ArrayList<Integer> actions = new java.util.ArrayList<>();
        InputConnection connection = new InputConnectionWrapper(service.getCurrentInputConnection(), false) {
            @Override public boolean performContextMenuAction(int action) {
                actions.add(action);
                return true;
            }
        };
        android.widget.PopupWindow[] menu = new android.widget.PopupWindow[1];
        menu[0] = SelectionActions.show(panel, connection, true, () -> menu[0].dismiss());
        assertTrue(menu[0].isShowing());
        ((ViewGroup) menu[0].getContentView()).getChildAt(1).performClick();
        assertEquals(java.util.List.of(android.R.id.copy), actions);
        assertFalse(menu[0].isShowing());
        assertEquals(1, field.getSelectionStart());
        assertEquals(3, field.getSelectionEnd());
        menu[0] = SelectionActions.show(panel, connection, false, () -> menu[0].dismiss());
        assertTrue(menu[0].isShowing());
        ViewGroup buttons = (ViewGroup) menu[0].getContentView();
        assertFalse(buttons.getChildAt(0).isEnabled());
        assertFalse(buttons.getChildAt(1).isEnabled());
        assertTrue(buttons.getChildAt(2).isEnabled());
        buttons.getChildAt(2).performClick();
        assertEquals(java.util.List.of(android.R.id.copy, android.R.id.paste), actions);
    }

    @Test public void resumingExistingTextDoesNotGiveCorrectionOwnershipOfThatWord() {
        TypingOptions.addRule(service, "과학", "과목");
        TypingOptions.addRule(service, "계석", "계속");
        field.setText("기존 고");
        open(InputType.TYPE_CLASS_TEXT, 0, field.length(), field.length());
        type("ㅏㅎㅏㄱ");
        service.onKey("@space");
        assertEquals("기존 과학 ", field.getText().toString());
        type("ㄱㅖㅅㅓㄱ");
        service.onKey("@space");
        assertEquals("기존 과학 계속 ", field.getText().toString());
    }

    @Test public void registeredRuleCommitsAndUndoRetainsBoundary() {
        TypingOptions.addRule(service, "teh","the");
        open(InputType.TYPE_CLASS_TEXT,0);
        service.onKey("@language");
        type("teh");
        assertNotNull(suggestion(panel));
        service.onKey("@space");
        assertEquals("the ",field.getText().toString());
        service.onKey("@backspace");
        assertEquals("teh ",field.getText().toString());
    }

    @Test public void suggestionCanBeDismissedOrAcceptedAfterSpace() {
        TypingOptions.addRule(service,"teh","the");
        TypingOptions.setAutoCorrect(service,false);
        TypingOptions.setPersonalRulesEnabled(service,false);
        open(InputType.TYPE_CLASS_TEXT,0);
        service.onKey("@language");
        type("teh");
        service.onKey("@dismiss");
        assertNull(suggestion(panel));
        service.onKey("@space");
        type("teh");
        service.onKey("@space");
        assertEquals("teh teh ",field.getText().toString());
        assertTrue(suggestion(panel).performClick());
        assertEquals("teh the ",field.getText().toString());
    }

    @Test public void privateEditorsNeverReadSurroundingTextOrApplyRules() {
        TypingOptions.addRule(service,"teh","the");
        int[] variations = {InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI, 0};
        for (int variation : variations) {
            field.setText("");
            open(InputType.TYPE_CLASS_TEXT | variation, variation == 0 ? EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING : 0);
            type("teh");
            service.onKey("@space");
            assertEquals("teh ",field.getText().toString());
            assertEquals(0,reads);
            assertNull(suggestion(panel));
        }
    }

    @Test public void staleCandidateCannotReplaceSelectedOrChangedText() {
        TypingOptions.addRule(service,"teh","the");
        open(InputType.TYPE_CLASS_TEXT,0);
        service.onKey("@language");
        type("teh");
        assertNotNull(suggestion(panel));
        field.setSelection(0, 2);
        service.onKey("@accept");
        assertEquals("teh",field.getText().toString());
        assertEquals(0,field.getSelectionStart());
        assertEquals(2,field.getSelectionEnd());
    }

    @Test public void shippedDictionaryAndTouchProduceAWorkingKoreanSuggestion() throws Exception {
        TypingOptions.setAutoCorrect(service,false);
        open(InputType.TYPE_CLASS_TEXT,0);
        String raw = "ㅂㅏㅂㅜㅁㅓㄱㅈㅏ";
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (KoreanLexicon.current().analyze(raw + " ", Collections.singletonMap(3, " "), Collections.emptyMap()).isEmpty()
                && System.nanoTime() < deadline) Thread.sleep(20);
        for (int i=0; i<raw.length(); i++) {
            String key = String.valueOf(raw.charAt(i));
            if (i == 3) service.onKeyWithNeighbor(key,"@space");
            else service.onKey(key);
        }
        assertEquals("바부먹자", field.getText().toString());
        View accept = suggestion(panel);
        assertNotNull(accept);
        assertEquals("밥 먹자", ((TextView)accept).getText().toString());
        assertTrue(accept.performClick());
        assertEquals("밥 먹자",field.getText().toString());
        assertEquals("바부먹자",TypoEngine.compose(raw));
    }

    @Test public void twoKoreanRulesAtNewlineCanBeUndoneTogether() {
        TypingOptions.addRule(service,"가나","하나");
        TypingOptions.addRule(service,"다라","둘");
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_NONE);
        type("ㄱㅏㄴㅏㄷㅏㄹㅏ");
        service.onKey("@enter");
        assertEquals("하나둘\n", field.getText().toString());
        assertEquals(1, LearnedTypos.ruleUsage(service,"가나",System.currentTimeMillis()).total);
        assertEquals(1, LearnedTypos.ruleUsage(service,"다라",System.currentTimeMillis()).total);
        service.onKey("@backspace");
        assertEquals("가나다라\n", field.getText().toString());
    }

    @Test public void spellingIsSuggestedWhileTypingAndRemainsAvailableAfterUndo() {
        SpellBook.setAutomatic(service, false);
        TypingOptions.setSuggestions(service,false);
        open(InputType.TYPE_CLASS_TEXT,0);
        type("ㄷㅗㅣㅇㅛ");
        assertEquals("돼요", ((TextView)suggestion(panel)).getText().toString());
        service.onKey("@space");
        assertEquals("되요 ", field.getText().toString());
        assertEquals("돼요", ((TextView)suggestion(panel)).getText().toString());
        suggestion(panel).performClick();
        assertEquals("돼요 ", field.getText().toString());
        service.onKey("@backspace");
        assertEquals("되요 ", field.getText().toString());
        assertTrue(SpellBook.enabled(service,"되요"));
        assertEquals(1, SpellBook.stats(service,"되요").undone);
        type("ㄷㅗㅣㅇㅛ");
        service.onKey("@space");
        assertEquals("되요 되요 ", field.getText().toString());
        assertEquals("돼요", ((TextView)suggestion(panel)).getText().toString());
    }

    @Test public void automaticSpellingShowsResultInToolbarThenExpires() {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT, 0);
        type("ㅂㅐㄱㅔ");
        assertEquals("배게", field.getText().toString());
        assertEquals("베개", ((TextView) suggestion(panel)).getText().toString());
        assertTrue(suggestion(panel).isClickable());
        service.onKey("@space");
        assertEquals("베개 ", field.getText().toString());
        View chip = suggestion(panel);
        assertEquals("베개", ((TextView) chip).getText().toString());
        assertFalse(chip.isClickable());
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(350));
        assertNull(suggestion(panel));
        service.onKey("@backspace");
        assertEquals("배게 ", field.getText().toString());
    }

    @Test public void spellingChipAppliesBeforeAnySeparator() {
        open(InputType.TYPE_CLASS_TEXT, 0);
        type("ㅂㅐㄱㅔ");
        assertEquals("베개", ((TextView) suggestion(panel)).getText().toString());
        assertTrue(suggestion(panel).performClick());
        assertEquals("베개", field.getText().toString());
    }

    @Test public void loanwordSpellingRespectsItsOptOutAtTheWordBoundary() {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT, 0);
        type("ㅇㅠㅌㅜㅂㅡ");
        service.onKey("@space");
        assertEquals("유튜브 ", field.getText().toString());

        type("ㅇㅠㅌㅡㅂㅜㅇㅔㅅㅓ");
        service.onKey("@space");
        assertEquals("유튜브 유튜브에서 ", field.getText().toString());

        SpellBook.setEnabled(service, "유투브", false);
        type("ㅇㅠㅌㅡㅂㅜ");
        service.onKey("@space");
        assertEquals("유튜브 유튜브에서 유트부 ", field.getText().toString());
    }

    @Test public void doubleSpaceCancelsAutomaticSpellingAndKeepsOneSpace() {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT, 0);
        type("ㅂㅐㄱㅔ");
        service.onKey("@space");
        assertEquals("베개 ", field.getText().toString());
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(1100));
        service.onKey("@space");
        assertEquals("배게 ", field.getText().toString());
        String ruleId = SpellBook.suggest(service, "배게").ruleIds.get(0);
        assertEquals(1, SpellBook.stats(service, ruleId).undone);
        service.onKey("@space");
        assertEquals("배게  ", field.getText().toString());
    }

    @Test public void spaceAfterTheDoubleSpaceWindowInsertsAnotherSpace() {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT, 0);
        type("ㅂㅐㄱㅔ");
        service.onKey("@space");
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(1201));
        service.onKey("@space");
        assertEquals("베개  ", field.getText().toString());
        String ruleId = SpellBook.suggest(service, "배게").ruleIds.get(0);
        assertEquals(0, SpellBook.stats(service, ruleId).undone);
    }

    @Test public void sentenceEndingSpellingAppliesAtPeriodAndEnter() {
        SpellBook.setAutomatic(service, true);
        field.setText("하면 ");
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0, 3, 3);
        type("ㅇㅏㄴㄷㅗㅣ");
        assertEquals("하면 안되", field.getText().toString());
        service.onKey(".");
        assertEquals("하면 안 돼.", field.getText().toString());

        field.setText("그렇게 하면 ");
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 0, 7, 7);
        type("ㄷㅗㅣ");
        service.onKey("@enter");
        assertEquals("그렇게 하면 돼\n", field.getText().toString());
    }

    @Test public void sentenceEndingSpellingRespectsBoundariesAndSettings() {
        open(InputType.TYPE_CLASS_TEXT, 0, 0, 0);
        type("ㅇㅏㄴㄷㅗㅣ");
        service.onKey("@space");
        assertEquals("안되 ", field.getText().toString());

        field.setText("쌀 한 ");
        open(InputType.TYPE_CLASS_TEXT, 0, 4, 4);
        type("ㄷㅗㅣ");
        service.onKey(".");
        assertEquals("쌀 한 되.", field.getText().toString());

        SpellBook.setEnabled(service, "문장끝.되", false);
        field.setText("");
        open(InputType.TYPE_CLASS_TEXT, 0, 0, 0);
        type("ㅇㅏㄴㄷㅗㅣ");
        service.onKey(".");
        assertEquals("안되.", field.getText().toString());
    }

    @Test public void typoRuleWinsWhenSpellingMatchesSameWord() {
        TypingOptions.addRule(service,"되요","되나요");
        open(InputType.TYPE_CLASS_TEXT,0);
        type("ㄷㅗㅣㅇㅛ");
        service.onKey("@space");
        assertEquals("되나요 ", field.getText().toString());
    }

    @Test public void disablingDisplayedSpellingRulePreventsStaleAcceptance() {
        SpellBook.setAutomatic(service, false);
        open(InputType.TYPE_CLASS_TEXT,0);
        type("ㄷㅗㅣㅇㅛ");
        service.onKey("@space");
        assertNotNull(suggestion(panel));
        SpellBook.setEnabled(service, "되요", false);
        service.onKey("@accept");
        assertEquals("되요 ", field.getText().toString());
    }

    @Test public void learnByDeletingAndRetypingOnlyInEligibleFields() {
        open(InputType.TYPE_CLASS_TEXT,0);
        type("ㅈㅏㅇㅏ");
        service.onKey("@backspace");
        service.onKey("@backspace");
        // Correct the last vowel on a newly typed syllable before finishing the word.
        type("ㅇㅓ");
        service.onKey("@space");
        assertEquals("자어 ",field.getText().toString());
        assertEquals(1,LearnedTypos.count(service));
        LearnedTypos.Candidate pair = LearnedTypos.list(service, LearnedTypos.Order.COUNT).get(0);
        assertTrue("자아".endsWith(pair.from));
        assertTrue("자어".endsWith(pair.to));
        LearnedTypos.clear(service);
        field.setText("");
        open(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD,0);
        service.onKey("@language");
        type("ㅈㅏㅇㅣ");
        service.onKey("@backspace");
        type("ㅗ");
        service.onKey("@space");
        assertEquals(0,reads);
        assertEquals(0,LearnedTypos.count(service));
    }
}
