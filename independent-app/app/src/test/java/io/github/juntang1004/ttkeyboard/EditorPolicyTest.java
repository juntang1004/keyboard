package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

import io.github.juntang1004.ttkeyboard.EditorPolicy.Page;

import org.junit.Test;

/** Uses only compile-time constants from android.jar, so no Android runtime is required. */
public class EditorPolicyTest {
    @Test public void searchToolsRespectTheEditorKindAndClipboardPrivacyFlag() {
        EditorInfo info = new EditorInfo();
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        assertTrue(EditorPolicy.allowsSearchTools(info));
        assertTrue(EditorPolicy.allowsSearchClipboard(info));
        assertFalse(EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions));
        info.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        assertTrue(EditorPolicy.allowsSearchTools(info));
        assertFalse(EditorPolicy.allowsSearchClipboard(info));
        info.imeOptions = EditorInfo.IME_ACTION_DONE;
        assertFalse(EditorPolicy.allowsSearchTools(info));
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        assertFalse(EditorPolicy.allowsSearchTools(info));
    }

    @Test public void asciiEditorsStartWithTheEnglishKeys() {
        assertEquals(EditorPolicy.Page.ENGLISH, EditorPolicy.initialPage(
                InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_FORCE_ASCII));
        assertEquals(EditorPolicy.Page.NUMBER, EditorPolicy.initialPage(
                InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_FLAG_FORCE_ASCII));
    }
    private static final int TEXT = InputType.TYPE_CLASS_TEXT;

    @Test public void onlyTextPasswordEditorsUseMaskedHangulComposition() {
        assertTrue(EditorPolicy.passwordText(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        assertTrue(EditorPolicy.passwordText(TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD));
        assertTrue(EditorPolicy.passwordText(TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD));
        assertFalse(EditorPolicy.passwordText(TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        assertFalse(EditorPolicy.passwordText(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD));
    }

    @Test
    public void initialPageFollowsInputClass() {
        assertEquals(Page.KOREAN, EditorPolicy.initialPage(TEXT));
        assertEquals(Page.KOREAN, EditorPolicy.initialPage(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        assertEquals(Page.KOREAN, EditorPolicy.initialPage(TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME));
        assertEquals(Page.NUMBER, EditorPolicy.initialPage(InputType.TYPE_CLASS_NUMBER));
        assertEquals(Page.NUMBER, EditorPolicy.initialPage(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED));
        assertEquals(Page.NUMBER, EditorPolicy.initialPage(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD));
        assertEquals(Page.PHONE, EditorPolicy.initialPage(InputType.TYPE_CLASS_PHONE));
        assertEquals(Page.DATE, EditorPolicy.initialPage(InputType.TYPE_CLASS_DATETIME));
        assertEquals(Page.DATE, EditorPolicy.initialPage(InputType.TYPE_CLASS_DATETIME
                | InputType.TYPE_DATETIME_VARIATION_TIME));
        assertEquals(Page.ENGLISH, EditorPolicy.initialPage(InputType.TYPE_NULL));
    }

    @Test
    public void latinOnlyTextFieldsStartInEnglish() {
        int[] variations = {
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD};
        for (int variation : variations) {
            assertEquals(Integer.toHexString(variation), Page.ENGLISH, EditorPolicy.initialPage(TEXT | variation));
        }
    }

    @Test
    public void passwordsAndOptOutsArePrivate() {
        assertTrue(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0));
        assertTrue(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, 0));
        assertTrue(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0));
        assertTrue(EditorPolicy.privateField(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0));
        assertTrue(EditorPolicy.privateField(TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
        assertTrue(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0));
        assertTrue(EditorPolicy.privateField(InputType.TYPE_CLASS_PHONE, 0));
        assertTrue(EditorPolicy.privateField(InputType.TYPE_CLASS_DATETIME, 0));
        assertTrue("unspecified editors are private", EditorPolicy.privateField(InputType.TYPE_NULL, 0));
        assertTrue(EditorPolicy.privateField(InputType.TYPE_CLASS_NUMBER,
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING));
    }

    @Test
    public void ordinaryFieldsAreNotPrivate() {
        assertFalse(EditorPolicy.privateField(TEXT, 0));
        assertFalse(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_SEND));
        assertFalse(EditorPolicy.privateField(TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0));
        assertFalse(EditorPolicy.privateField(InputType.TYPE_CLASS_NUMBER, 0));
    }

    @Test
    public void rawAndMultiLineDetection() {
        assertTrue(EditorPolicy.rawKeys(InputType.TYPE_NULL));
        assertFalse(EditorPolicy.rawKeys(TEXT));
        assertTrue(EditorPolicy.multiLine(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        assertTrue(EditorPolicy.multiLine(TEXT | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE));
        assertFalse(EditorPolicy.multiLine(TEXT));
        assertFalse(EditorPolicy.multiLine(InputType.TYPE_CLASS_NUMBER));
    }

    @Test
    public void enterActionResolution() {
        assertEquals(EditorInfo.IME_ACTION_SEARCH, EditorPolicy.enterAction(EditorInfo.IME_ACTION_SEARCH, 0, false));
        assertEquals(EditorInfo.IME_ACTION_DONE, EditorPolicy.enterAction(
                EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI, 0, false));
        assertEquals(EditorPolicy.ENTER_NEWLINE, EditorPolicy.enterAction(EditorInfo.IME_ACTION_UNSPECIFIED, 0, false));
        assertEquals(EditorPolicy.ENTER_NEWLINE, EditorPolicy.enterAction(EditorInfo.IME_ACTION_NONE, 0, false));
        assertEquals(EditorPolicy.ENTER_NEWLINE, EditorPolicy.enterAction(
                EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_ENTER_ACTION, 0, false));
        assertEquals(0x77, EditorPolicy.enterAction(EditorInfo.IME_ACTION_DONE, 0x77, true));
        assertEquals("custom id without a label is ignored",
                EditorInfo.IME_ACTION_DONE, EditorPolicy.enterAction(EditorInfo.IME_ACTION_DONE, 0x77, false));
    }

    @Test
    public void actionLabels() {
        assertEquals("검색", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_SEARCH, null, 0));
        assertEquals("보내기", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_SEND, null, 0));
        assertEquals("이동", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_GO, null, 0));
        assertEquals("다음", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_NEXT, null, 0));
        assertEquals("이전", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_PREVIOUS, null, 0));
        assertEquals("완료", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_DONE, null, 0));
        assertEquals("↵", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_UNSPECIFIED, null, 0));
        assertEquals("↵", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_ENTER_ACTION, "Post", 9));
        assertEquals("Post", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_DONE, "Post", 9));
        assertEquals("완료", EditorPolicy.actionLabel(EditorInfo.IME_ACTION_DONE, "", 9));
    }

    @Test
    public void pageGroups() {
        assertTrue(EditorPolicy.isTextPage(Page.KOREAN));
        assertTrue(EditorPolicy.isTextPage(Page.ENGLISH));
        assertFalse(EditorPolicy.isTextPage(Page.SYMBOLS));
        assertTrue(EditorPolicy.isNumericPage(Page.NUMBER));
        assertTrue(EditorPolicy.isNumericPage(Page.PHONE));
        assertTrue(EditorPolicy.isNumericPage(Page.DATE));
        assertFalse(EditorPolicy.isNumericPage(Page.SYMBOLS));
    }
}
