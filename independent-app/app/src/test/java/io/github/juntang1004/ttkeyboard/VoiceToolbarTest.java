package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowInputMethodManager;
import org.robolectric.shadows.ShadowService;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {VoiceToolbarTest.PlatformSwitch.class, VoiceToolbarTest.Picker.class})
public class VoiceToolbarTest {
    @Implements(InputMethodService.class)
    public static class PlatformSwitch extends ShadowService {
        static String target;
        @Implementation protected void switchInputMethod(String id) { target = id; }
    }
    @Implements(InputMethodManager.class)
    public static class Picker extends ShadowInputMethodManager {
        static boolean requested;
        @Implementation protected void showInputMethodPicker() { requested = true; }
    }

    @Test public void microphoneClickSwitchesToAnEnabledVoiceKeyboardOrOpensThePicker() {
        ServiceController<KeyboardService> lifecycle = Robolectric.buildService(KeyboardService.class).create();
        try {
            KeyboardService service = lifecycle.get();
            EditorInfo info = new EditorInfo();
            info.inputType = InputType.TYPE_CLASS_TEXT;
            service.onStartInput(info, false);
            KeyboardPanel panel = (KeyboardPanel)service.onCreateInputView();
            View microphone = byDescription(panel, "음성 입력");
            assertNotNull(microphone);
            assertEquals(View.VISIBLE, microphone.getVisibility());
            InputMethodInfo self = new InputMethodInfo(service.getPackageName(), "Voice", "self", null);
            InputMethodInfo ordinary = new InputMethodInfo("vendor.keys", "Keyboard", "keys", null);
            InputMethodInfo other = new InputMethodInfo("vendor.asr", "Speech", "speech", null);
            InputMethodInfo google = new InputMethodInfo("com.google.voice", "Voice", "voice", null);
            ShadowInputMethodManager manager = Shadows.shadowOf(service.getSystemService(InputMethodManager.class));
            manager.setEnabledInputMethodInfoList(Arrays.asList(self, ordinary, other, google));
            assertTrue(microphone.performClick());
            assertEquals(google.getId(), PlatformSwitch.target);
            manager.setEnabledInputMethodInfoList(Collections.singletonList(ordinary));
            microphone.performClick();
            assertTrue(Picker.requested);
            info.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
            service.onStartInput(info, false);
            assertEquals(View.GONE, microphone.getVisibility());
        } finally {
            lifecycle.destroy();
        }
    }

    private static View byDescription(View view, String name) {
        if (name.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View target = byDescription(group.getChildAt(i), name);
                if (target != null) return target;
            }
        }
        return null;
    }
}
