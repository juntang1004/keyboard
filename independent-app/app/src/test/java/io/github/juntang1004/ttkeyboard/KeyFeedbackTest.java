package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Switch;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = KeyFeedbackTest.RecordingAudio.class)
public class KeyFeedbackTest {
    @Implements(AudioManager.class)
    public static class RecordingAudio extends ShadowAudioManager {
        static final List<Integer> effects = new ArrayList<>();
        @Implementation protected void playSoundEffect(int effect) { effects.add(effect); }
    }

    private static class RecordingView extends View {
        final List<Integer> taps = new ArrayList<>();
        RecordingView(Context context) { super(context); }
        @Override public boolean performHapticFeedback(int type, int flags) {
            assertEquals(HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING, flags);
            taps.add(type);
            return true;
        }
    }

    private Context context;
    private RecordingView key;
    private AudioManager audio;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        key = new RecordingView(context);
        audio = context.getSystemService(AudioManager.class);
        RecordingAudio.effects.clear();
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        systemSetting(Settings.System.SOUND_EFFECTS_ENABLED, true);
        systemSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, true);
    }

    private void systemSetting(String key, boolean enabled) {
        Settings.System.putInt(context.getContentResolver(), key, enabled ? 1 : 0);
    }

    @Test public void feedbackIsOnByDefaultAndSwitchesPersistIndependentlyForExistingProfiles() {
        assertTrue(KeyboardOptions.keySound(context));
        assertTrue(KeyboardOptions.keyVibration(context));
        KeyboardOptions.setHeightPercent(context, 117);
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        Switch sound = settings.findViewById(R.id.tt_sound_switch);
        Switch vibration = settings.findViewById(R.id.tt_vibration_switch);
        assertTrue(sound.isChecked());
        assertTrue(vibration.isChecked());
        sound.performClick();
        assertFalse(KeyboardOptions.keySound(context));
        assertTrue(KeyboardOptions.keyVibration(context));
        vibration.performClick();
        SettingsActivity reopened = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        assertFalse(((Switch) reopened.findViewById(R.id.tt_sound_switch)).isChecked());
        assertFalse(((Switch) reopened.findViewById(R.id.tt_vibration_switch)).isChecked());
        assertEquals(117, KeyboardOptions.heightPercent(reopened));
    }

    @Test public void eachLogicalKeyDispatchesItsPlatformEffectAndOneKeyboardTap() {
        for (String value : Arrays.asList("ㅎ", "@space", "@backspace", "@enter")) KeyFeedback.play(key, value);
        assertEquals(Arrays.asList(AudioManager.FX_KEYPRESS_STANDARD, AudioManager.FX_KEYPRESS_SPACEBAR,
                AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN), RecordingAudio.effects);
        assertEquals(Arrays.asList(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.KEYBOARD_TAP), key.taps);
    }

    @Test public void appAndSystemSettingsSuppressEachOutputIndependently() {
        KeyboardOptions.setKeySound(context, false);
        KeyFeedback.play(key, "a");
        assertTrue(RecordingAudio.effects.isEmpty());
        assertEquals(1, key.taps.size());
        KeyboardOptions.setKeySound(context, true);
        KeyboardOptions.setKeyVibration(context, false);
        KeyFeedback.play(key, "b");
        assertEquals(1, RecordingAudio.effects.size());
        assertEquals(1, key.taps.size());
        KeyboardOptions.setKeyVibration(context, true);
        systemSetting(Settings.System.HAPTIC_FEEDBACK_ENABLED, false);
        systemSetting(Settings.System.SOUND_EFFECTS_ENABLED, false);
        KeyFeedback.play(key, "c");
        assertEquals(1, RecordingAudio.effects.size());
        assertEquals(1, key.taps.size());
    }

    @Test public void vibrateAndSilentRingerModesSuppressKeySounds() {
        audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        KeyFeedback.play(key, "a");
        audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
        KeyFeedback.play(key, "b");
        assertTrue(RecordingAudio.effects.isEmpty());
        assertEquals(2, key.taps.size());
    }
}
