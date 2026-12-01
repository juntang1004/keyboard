package io.github.juntang1004.ttkeyboard;

import android.content.ContentResolver;
import android.content.Context;
import android.media.AudioManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Uses platform keyboard effects and the user's current system sound and haptic settings. */
final class KeyFeedback {
    private KeyFeedback() {}

    static void play(View keyView, String key) {
        Context context = keyView.getContext();
        ContentResolver settings = context.getContentResolver();
        if (KeyboardOptions.keySound(context)
                && Settings.System.getInt(settings, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0) {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio != null && audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL) {
                // The system effects stream supplies the user's volume.
                audio.playSoundEffect(effectFor(key));
            }
        }
        if (KeyboardOptions.keyVibration(context)
                && Settings.System.getInt(settings, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0) {
            // Buttons disable their built-in long-press vibration. Issue one explicit keyboard tap,
            // while retaining the platform-wide haptic and hardware checks.
            keyView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        }
    }

    private static int effectFor(String key) {
        switch (key) {
            case "@space": return AudioManager.FX_KEYPRESS_SPACEBAR;
            case "@enter": return AudioManager.FX_KEYPRESS_RETURN;
            case "@backspace": return AudioManager.FX_KEYPRESS_DELETE;
            default: return AudioManager.FX_KEYPRESS_STANDARD;
        }
    }
}
