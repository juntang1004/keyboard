package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.view.View;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputContentInfo;
import android.widget.EditText;
import android.widget.Switch;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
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

    @Test public void clipboardAndScreenshotPreferencesAreSeparateAndSurviveRecreation() {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        try {
            SettingsActivity settings = host.get();
            Switch images = settings.findViewById(R.id.tt_image_history_switch);
            Switch captures = settings.findViewById(R.id.tt_screenshot_history_switch);
            assertFalse(images.isChecked());
            assertFalse(captures.isEnabled());
            images.performClick();
            assertTrue(captures.isEnabled());
            assertFalse(ImageClipboardSettings.screenshotsEnabled(settings));
            captures.performClick();
            assertTrue(ImageClipboardSettings.screenshotsEnabled(settings));
            assertEquals(View.VISIBLE, settings.findViewById(R.id.tt_photo_access_button).getVisibility());
            host.recreate();
            images = host.get().findViewById(R.id.tt_image_history_switch);
            captures = host.get().findViewById(R.id.tt_screenshot_history_switch);
            assertTrue(images.isChecked());
            assertTrue(captures.isChecked());
            images.performClick();
            assertFalse(captures.isEnabled());
            assertEquals(View.GONE, host.get().findViewById(R.id.tt_photo_access_button).getVisibility());
        } finally {
            host.pause().stop().destroy();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void copyFromNoteThenTapToolbarChipInAnImageEditor() throws Exception {
        ActivityController<SettingsActivity> host = Robolectric.buildActivity(SettingsActivity.class).setup();
        ServiceController<KeyboardService> ime = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = ime.get();
            ImageClipboardSettings.setEnabled(service, true);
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
            service.getSystemService(ClipboardManager.class).setPrimaryClip(ImageClipboardTest.note(0xff31749a));
            long deadline = System.nanoTime() + 8_000_000_000L;
            while (panel.findViewWithTag("@pasteimage") == null && System.nanoTime() < deadline) {
                ShadowLooper.idleMainLooper();
                Thread.sleep(10);
            }
            View chip = panel.findViewWithTag("@pasteimage");
            assertNotNull("copied image is available on the keyboard", chip);
            assertTrue(chip.performClick());
            assertNotNull(delivered[0]);
            assertTrue(delivered[0].getDescription().hasMimeType("image/png"));
            assertEquals(ClipImages.AUTHORITY, delivered[0].getContentUri().getAuthority());
        } finally {
            ime.destroy();
            host.pause().stop().destroy();
        }
    }
}
