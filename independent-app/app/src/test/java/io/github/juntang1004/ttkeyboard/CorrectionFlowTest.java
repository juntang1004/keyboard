package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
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
        field.setInputType(inputType);
        EditorInfo info = new EditorInfo();
        InputConnection original = field.onCreateInputConnection(info);
        assertNotNull(original);
        info.imeOptions = options;
        info.initialSelStart = field.getSelectionStart();
        info.initialSelEnd = field.getSelectionEnd();
        service.onCreateInputMethodInterface().startInput(new InputConnectionWrapper(original, false) {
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
    }
    private static View suggestion(View view) {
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

    @Test public void spellingIsSuggestedOnBoundaryAndRemainsAvailableAfterUndo() {
        SpellBook.setAutomatic(service, false);
        TypingOptions.setSuggestions(service,false);
        open(InputType.TYPE_CLASS_TEXT,0);
        type("ㄷㅗㅣㅇㅛ");
        assertNull(suggestion(panel));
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
