package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.text.InputType;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.widget.EditText;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CompositionCompatibilityTest {
    @Test public void deletingTheVowelReattachesTheFinalConsonantAcrossTheSplit() {
        Field field = new Field(InputType.TYPE_CLASS_TEXT, false);
        for (char key : "ㅌㅡㄱㅜ".toCharArray()) field.key(String.valueOf(key));
        assertEquals("트구", field.text());
        field.key("@backspace");
        assertEquals("특", field.text());
        field.key("@backspace");
        assertEquals("트", field.text());
    }

    @Test public void deletingTheVowelRestoresACompoundFinalConsonant() {
        Field field = new Field(InputType.TYPE_CLASS_TEXT, false);
        for (char key : "ㄱㅏㅂㅅㅏ".toCharArray()) field.key(String.valueOf(key));
        assertEquals("갑사", field.text());
        field.key("@backspace");
        assertEquals("값", field.text());
    }

    @Test public void passwordAcceptsHangulAndNeverExposesAnEditorComposingSpan() {
        for (int variation : new int[]{InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD}) {
            Field field = new Field(InputType.TYPE_CLASS_TEXT | variation, true);
            field.service.onKey("@language");
            for (String key : new String[]{"ㅇ", "ㅏ", "ㄴ", "ㄴ", "ㅕ", "ㅇ"}) {
                field.key(key);
                assertEquals(-1, BaseInputConnection.getComposingSpanStart(field.view.getText()));
            }
            assertEquals("안녕", field.text());
            field.key("@backspace");
            assertEquals("안녀", field.text());
            field.view.setSelection(0);
            field.service.onUpdateSelection(2, 2, 0, 0, -1, -1);
            field.key("ㄱ");
            field.key("ㅏ");
            assertEquals("가안녀", field.text());
            field.service.onFinishInput();
        }
    }

    @Test public void editorMayOmitTheComposingRangeFromSelectionNotifications() {
        Field field = new Field(InputType.TYPE_CLASS_TEXT, false);
        field.key("ㄱ");
        field.key("ㅏ");
        field.key("ㅂ");
        field.key("ㅅ");
        assertEquals("값", field.text());
        field.key("ㅏ");
        assertEquals("갑사", field.text());
        field.view.setSelection(0);
        field.service.onUpdateSelection(2, 2, 0, 0, -1, -1);
        field.key("ㄴ");
        assertEquals("ㄴ갑사", field.text());
    }

    private static final class Field {
        final EditText view;
        final KeyboardService service;

        Field(int type, boolean password) {
            SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
            view = settings.findViewById(R.id.tt_test_field);
            view.setInputType(type);
            view.requestFocus();
            EditorInfo info = new EditorInfo();
            InputConnection editor = view.onCreateInputConnection(info);
            assertNotNull(editor);
            if (password) {
                editor = new InputConnectionWrapper(editor, false) {
                    @Override public boolean setComposingText(CharSequence text, int position) {
                        throw new AssertionError("Password editor received a composing span");
                    }
                    @Override public CharSequence getTextBeforeCursor(int length, int flags) {
                        throw new AssertionError("Password text read");
                    }
                    @Override public CharSequence getTextAfterCursor(int length, int flags) {
                        throw new AssertionError("Password text read");
                    }
                    @Override public CharSequence getSelectedText(int flags) {
                        throw new AssertionError("Password selection read");
                    }
                };
            }
            service = Robolectric.buildService(KeyboardService.class).create().get();
            service.onCreateInputMethodInterface().startInput(editor, info);
        }

        String text() { return view.getText().toString(); }

        void key(String key) {
            int before = view.getSelectionStart();
            service.onKey(key);
            service.onUpdateSelection(before, before, view.getSelectionStart(), view.getSelectionEnd(), -1, -1);
        }
    }
}
