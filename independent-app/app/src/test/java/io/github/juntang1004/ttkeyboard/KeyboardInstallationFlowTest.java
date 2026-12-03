package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.view.View;
import android.view.ViewGroup;
import android.content.ClipData;
import android.content.Intent;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethod;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import static org.robolectric.Shadows.shadowOf;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

/** The input-test box and clipboard controls as shipped on a fresh installation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeyboardInstallationFlowTest {
    @Test public void settingsInputUsesRealEditorFlagsAndCorrectsWithoutPersonalRules() {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            EditText field = host.get().findViewById(R.id.tt_test_field);
            field.requestFocus();
            EditorInfo info = new EditorInfo();
            InputConnection connection = field.onCreateInputConnection(info);
            assertTrue(EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions));
            assertTrue(TypingOptions.rules(ime.get()).isEmpty());
            ime.get().onCreateInputMethodInterface().startInput(connection, info);
            ime.get().onCreateInputView();
            ime.get().onStartInputView(info, false);
            for (char key : "ㄷㅗㅣㅇㅛ".toCharArray()) ime.get().onKey(String.valueOf(key));
            ime.get().onKey("@space");
            assertEquals("돼요 ", field.getText().toString());
            ime.get().onKey("@backspace");
            assertEquals("되요 ", field.getText().toString());
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }

    @Test public void settingsOpenClipboardHistoryManagementWithoutAnEnableSwitch() {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        try {
            assertTrue(host.get().findViewById(R.id.tt_clipboard_entry).performClick());
            Intent open = shadowOf(host.get()).getNextStartedActivity();
            assertNotNull(open);
            assertEquals(CorrectionSettingsActivity.class.getName(), open.getComponent().getClassName());
            assertEquals("clip", open.getStringExtra(SettingsUi.EXTRA_PAGE));
            ActivityController<CorrectionSettingsActivity> detail =
                    Robolectric.buildActivity(CorrectionSettingsActivity.class, open).setup();
            try {
                View content = detail.get().findViewById(android.R.id.content);
                assertNull(findSwitch(content));
                assertNotNull(SettingsTestViews.find(content, v -> v instanceof TextView
                        && ((TextView) v).getText().toString().startsWith("클립보드 기록 모두 지우기")));
            } finally {
                detail.pause().stop().destroy();
            }
        } finally {
            host.pause().stop().destroy();
        }
    }

    private static Switch findSwitch(View view) {
        if (view instanceof Switch) return (Switch) view;
        if (view instanceof ViewGroup) {
            ViewGroup children = (ViewGroup) view;
            for (int i = 0; i < children.getChildCount(); i++) {
                Switch result = findSwitch(children.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }

    @Test public void pastePlainTextFromTheToolbarIntoTheCurrentSelection() {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = ime.get();
            AutoScreenshots.refresh(service);
            EditText field = host.get().findViewById(R.id.tt_test_field);
            field.requestFocus();
            field.setText("abc");
            field.setSelection(1, 2);
            EditorInfo info = new EditorInfo();
            InputConnection editor = field.onCreateInputConnection(info);
            service.onCreateInputMethodInterface().startInput(editor, info);
            KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
            service.onStartInputView(info, false);
            service.getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("note","@space"));
            ShadowLooper.idleMainLooper();
            View chip = panel.findViewWithTag("@pasteclip");
            assertNotNull(chip);
            assertTrue(chip.performClick());
            assertEquals("a@spacec", field.getText().toString());
            assertEquals(7, field.getSelectionStart());
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void selectingReadOnlyTextInTheSameAppKeepsToolbarAndClipboardAvailable() throws Exception {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = ime.get();
            AutoScreenshots.refresh(service);
            EditText field = host.get().findViewById(R.id.tt_test_field);
            field.setText("입력란");
            field.setSelection(field.length());
            EditorInfo original = new EditorInfo();
            InputConnection editor = field.onCreateInputConnection(original);
            original.packageName = "test.selection.host";
            InputMethod method = service.onCreateInputMethodInterface();
            method.startInput(editor, original);
            KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
            service.onStartInputView(original, false);
            ClipData copied = ClipData.newPlainText("test", "복사한 글");
            service.getSystemService(ClipboardManager.class).setPrimaryClip(copied);
            ImageClipboardTest.stamp(copied, System.currentTimeMillis());
            ShadowLooper.idleMainLooper();
            ImageClipboardTest.drain(MixedClips.class, "copies");
            assertEquals(View.VISIBLE, panel.findViewWithTag("@pasteclip").getVisibility());

            EditorInfo selection = new EditorInfo();
            selection.packageName = original.packageName;
            selection.inputType = InputType.TYPE_NULL;
            selection.initialSelStart = selection.initialSelEnd = -1;
            InputConnection readOnly = new BaseInputConnection(field, false) {
                @Override public boolean commitText(CharSequence text, int cursor) {
                    throw new AssertionError("read-only selection must not receive clipboard text");
                }
            };
            service.onFinishInputView(true);
            method.startInput(readOnly, selection);
            service.onStartInputView(selection, false);
            method.restartInput(readOnly, selection);
            service.onStartInputView(selection, true);
            for (String tag : new String[]{"@tool:phrases", "@clipboard", "@tool:sketch", "@voice", "@pasteclip"}) {
                assertEquals(tag, View.VISIBLE, panel.findViewWithTag(tag).getVisibility());
            }
            assertEquals(View.GONE, panel.findViewWithTag("@undo").getVisibility());
            assertNull(service.toolConnection());
            assertTrue(panel.findViewWithTag("@pasteclip").performClick());
            assertEquals(KeyboardPanel.Tool.CLIPBOARD, panel.openTool());
            service.onUpdateSelection(-1, -1, 1, 3, -1, -1);
            assertEquals(KeyboardPanel.Tool.CLIPBOARD, panel.openTool());
            assertEquals("입력란", field.getText().toString());

            method.startInput(editor, original);
            service.onStartInputView(original, false);
            assertTrue(panel.findViewWithTag("@undo").isEnabled());
            assertTrue(panel.findViewWithTag("@pasteclip").performClick());
            assertEquals("입력란복사한 글", field.getText().toString());

            EditorInfo password = new EditorInfo();
            password.packageName = original.packageName;
            password.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
            method.startInput(readOnly, password);
            service.onStartInputView(password, false);
            assertEquals(View.GONE, panel.findViewWithTag("@clipboard").getVisibility());
            assertEquals(View.GONE, panel.findViewWithTag("@pasteclip").getVisibility());
            assertNull(service.createClipboardPanel(() -> {}));
            method.startInput(readOnly, selection);
            service.onStartInputView(selection, false);
            assertEquals(View.GONE, panel.findViewWithTag("@clipboard").getVisibility());
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void phrasePagesHaveThreeRowsAndBlankSlotsOnlyEditFromTheFooter() throws Exception {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = ime.get();
            EditText field = host.get().findViewById(R.id.tt_test_field);
            field.setText("입력 중 ");
            field.setSelection(field.length());
            EditorInfo info = new EditorInfo();
            InputConnection input = field.onCreateInputConnection(info);
            service.onCreateInputMethodInterface().startInput(input, info);
            KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
            service.onStartInputView(info, false);
            View phrases = panel.findViewWithTag("@tool:phrases");
            View clipboard = panel.findViewWithTag("@clipboard");
            clipboard.performClick();
            assertEquals(KeyboardPanel.Tool.CLIPBOARD, panel.openTool());
            assertTrue(clipboard.isSelected());
            assertEquals(0xffdcd3f7, selectedFill(clipboard));
            phrases.performClick();
            assertEquals(KeyboardPanel.Tool.PHRASES, panel.openTool());
            assertFalse(clipboard.isSelected());
            assertEquals(0, selectedFill(clipboard));
            assertEquals(0xffdcd3f7, selectedFill(phrases));
            String[] examples = {"포항항", "123456789 하나은행", "ttkeyboard@gmail.com", "工으후루꾸"};
            for (int slot = 0; slot < 9; slot++) {
                View tile = panel.findViewWithTag("phrase-slot-" + slot);
                assertNotNull(tile);
                assertEquals(slot < 4, tile.isClickable());
                if (slot < 4) assertTrue(((android.widget.TextView) tile).getText().toString().startsWith(examples[slot]));
            }
            assertFalse(panel.findViewWithTag("phrase-slot-4").performClick());
            assertEquals("입력 중 ", field.getText().toString());
            assertEquals(KeyboardPanel.Tool.PHRASES, panel.openTool());
            assertNull(shadowOf(host.get().getApplication()).getNextStartedActivity());

            phraseControl(panel, "4").performClick();
            assertTrue(phraseControl(panel, "4").isSelected());
            assertNull(panel.findViewWithTag("phrase-slot-0"));
            assertFalse(panel.findViewWithTag("phrase-slot-35").isClickable());
            phraseControl(panel, "편집").performClick();
            Intent edit = shadowOf(host.get().getApplication()).getNextStartedActivity();
            assertEquals(PhraseEditActivity.class.getName(), edit.getComponent().getClassName());
            assertEquals(3, edit.getIntExtra("page", -1));
            ActivityController<PhraseEditActivity> editor = Robolectric.buildActivity(PhraseEditActivity.class, edit).setup();
            try {
                EditText slot = editor.get().getWindow().getDecorView().findViewWithTag("phrase-editor-slot-35");
                slot.setText("둘째 줄\n그대로");
                phraseControl(editor.get().getWindow().getDecorView(), "저장").performClick();
            } finally {
                editor.pause().stop().destroy();
            }
            panel.findViewWithTag("@tool:phrases").performClick();
            panel.findViewWithTag("@tool:phrases").performClick();
            assertTrue(panel.findViewWithTag("phrase-slot-35").performClick());
            assertEquals("입력 중 둘째 줄\n그대로", field.getText().toString());
            assertEquals("123456789 하나은행", ToolPhrases.load(service).get(1));
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }

    private static View phraseControl(View root, String label) {
        if (root.getVisibility() != View.VISIBLE) return null;
        if (root instanceof android.widget.TextView && label.contentEquals(((android.widget.TextView) root).getText()))
            return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = phraseControl(group.getChildAt(i), label);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static int selectedFill(View tool) {
        return ((android.graphics.drawable.GradientDrawable) tool.getBackground().getCurrent())
                .getColor().getDefaultColor();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void copyFromNoteThenTapToolbarChipInAnImageEditor() throws Exception {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = ime.get();
            AutoScreenshots.refresh(service);
            EditText field = host.get().findViewById(R.id.tt_test_field);
            field.requestFocus();
            EditorInfo info = new EditorInfo();
            InputConnection base = field.onCreateInputConnection(info);
            info.contentMimeTypes = new String[]{"image/png"};
            InputContentInfo[] delivered = new InputContentInfo[1];
            InputConnectionWrapper editor = new InputConnectionWrapper(base, false) {
                @Override public boolean commitContent(InputContentInfo content, int flags, Bundle extras) {
                    assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags);
                    delivered[0] = content;
                    return true;
                }
            };
            service.onCreateInputMethodInterface().startInput(editor, info);
            KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
            service.onStartInputView(info, false);
            ClipData note = ImageClipboardTest.note(0xff31749a);
            service.getSystemService(ClipboardManager.class).setPrimaryClip(note);
            // Android gives each copy a wall-clock timestamp. The shadow uses its fixed uptime.
            ImageClipboardTest.stamp(note, System.currentTimeMillis());
            ShadowLooper.idleMainLooper();
            ImageClipboardTest.drain(MixedClips.class, "copies");
            assertFalse("note copy reached the mixed clipboard", MixedClips.items(service).isEmpty());
            assertTrue("note copy imported as an image", MixedClips.items(service).get(0).image);
            View chip = panel.findViewWithTag("@pasteclip");
            assertNotNull("copied image is available on the keyboard", chip);
            assertEquals(View.VISIBLE, chip.getVisibility());
            assertEquals("recent image chip after note import", "최근 이미지 붙여넣기", chip.getContentDescription());
            assertTrue(chip.performClick());
            assertNotNull("the receiving editor got the image via commitContent", delivered[0]);
            assertTrue(delivered[0].getDescription().hasMimeType("image/png"));
            assertEquals(ClipImages.AUTHORITY, delivered[0].getContentUri().getAuthority());
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }
}
