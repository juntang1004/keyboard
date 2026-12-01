package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.content.Context;
import android.media.AudioManager;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.widget.SeekBar;
import android.widget.Switch;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSoundPool;
import org.robolectric.shadows.ShadowVibrator;
import org.robolectric.util.ReflectionHelpers;

import java.io.DataInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeyFeedbackTest {
    private Context context;
    private View key;
    private AudioManager audio;
    private ShadowSoundPool pool;
    private ShadowVibrator motor;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        key = new View(context);
        audio = context.getSystemService(AudioManager.class);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        Settings.System.putInt(context.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 0);
        Settings.System.putInt(context.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        motor = Shadows.shadowOf(context.getSystemService(Vibrator.class));
        motor.setHasVibrator(true);
        motor.setHasAmplitudeControl(true);
        // Other host UI tests can leave an activity running in the test process.
        int owners = ReflectionHelpers.getStaticField(KeyFeedback.class, "owners");
        for (int i = 0; i < owners; i++) KeyFeedback.release();
        KeyFeedback.acquire(context);
        SoundPool actual = ReflectionHelpers.getStaticField(KeyFeedback.class, "pool");
        pool = Shadows.shadowOf(actual);
    }

    @After public void close() { KeyFeedback.release(); }

    private void completeLoad() {
        pool.notifyResourceLoaded(R.raw.keyboard_click, true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void bundledClickDecodesToShortNonSilentPcm() throws Exception {
        try (DataInputStream input = new DataInputStream(context.getResources().openRawResource(R.raw.keyboard_click))) {
            assertEquals(0x52494646, input.readInt()); // RIFF
            int remaining = Integer.reverseBytes(input.readInt()) - 4;
            assertEquals(0x57415645, input.readInt()); // WAVE
            boolean hasFormat = false;
            ByteBuffer samples = null;
            while (remaining > 0) {
                int chunk = input.readInt();
                int length = Integer.reverseBytes(input.readInt());
                assertTrue(length >= 0 && length <= remaining - 8);
                byte[] bytes = new byte[length];
                input.readFully(bytes);
                ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
                if (chunk == 0x666d7420) { // fmt
                    assertTrue(length >= 16);
                    assertEquals(1, data.getShort()); // linear PCM
                    assertEquals(1, data.getShort()); // mono
                    assertEquals(44_100, data.getInt());
                    assertEquals(88_200, data.getInt()); // bytes per second
                    assertEquals(2, data.getShort()); // bytes per frame
                    assertEquals(16, data.getShort());
                    hasFormat = true;
                } else if (chunk == 0x64617461) { // data
                    samples = data;
                }
                if ((length & 1) != 0) input.readUnsignedByte();
                remaining -= 8 + length + (length & 1);
            }
            assertEquals(0, remaining);
            assertTrue(hasFormat);
            assertNotNull(samples);
            assertEquals(0, samples.remaining() % 2);
            int frames = samples.remaining() / 2;
            assertTrue(frames > 300 && frames < 3000);
            int peak = 0;
            double energy = 0;
            while (samples.hasRemaining()) {
                short amplitude = samples.getShort();
                peak = Math.max(peak, Math.abs((int) amplitude));
                energy += (double) amplitude * amplitude;
            }
            assertTrue(peak > 16_000 && peak < 32767);
            assertTrue(Math.sqrt(energy / frames) > 1500);
        }
    }

    @Test public void initialTapBeforeLoadPlaysTheBundledClipEvenWithSystemTouchSoundsOff() {
        AudioAttributes attr = ReflectionHelpers.getStaticField(KeyFeedback.class, "TOUCH_AUDIO");
        assertEquals(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, attr.getUsage());
        assertEquals(AudioAttributes.CONTENT_TYPE_SONIFICATION, attr.getContentType());
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        KeyFeedback.play(key, "ㄱ");
        assertTrue(pool.getResourcePlaybacks(R.raw.keyboard_click).isEmpty());
        completeLoad();
        assertEquals(1, pool.getResourcePlaybacks(R.raw.keyboard_click).size());
        KeyFeedback.play(key, "@space");
        KeyFeedback.play(key, "@enter");
        assertEquals(3, pool.getResourcePlaybacks(R.raw.keyboard_click).size());
    }

    @Test public void quietModesAndAppMuteSuppressAudioEvenIfAFirstTapWasQueued() {
        KeyFeedback.playSound(context);
        audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
        completeLoad();
        KeyFeedback.playSound(context);
        audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        KeyFeedback.playSound(context);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        KeyboardOptions.setKeySound(context, false);
        KeyFeedback.playSound(context);
        assertTrue(pool.getResourcePlaybacks(R.raw.keyboard_click).isEmpty());
    }

    @Test public void migratedSliderAndSoundSwitchCanBeChangedAndPersistIndependently() {
        assertEquals(60, KeyboardOptions.vibrationStrength(context));
        KeyboardOptions.prefs(context).edit().putBoolean("key_vibration", true).apply();
        assertEquals(60, KeyboardOptions.vibrationStrength(context));
        KeyboardOptions.prefs(context).edit().putBoolean("key_vibration", false).apply();
        ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup();
        SettingsActivity settings = controller.get();
        SeekBar strength = settings.findViewById(R.id.tt_vibration_strength_slider);
        Switch sound = settings.findViewById(R.id.tt_sound_switch);
        assertEquals(0, strength.getProgress());
        assertEquals(100, strength.getMax());
        assertTrue(sound.isChecked());
        sound.performClick();
        assertTrue(strength.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertEquals(5, KeyboardOptions.vibrationStrength(context));
        assertFalse(KeyboardOptions.prefs(context).contains("key_vibration"));
        assertFalse(KeyboardOptions.keySound(context));
        controller.pause().stop().destroy();
        ActivityController<SettingsActivity> reopened = Robolectric.buildActivity(SettingsActivity.class).setup();
        assertEquals(5, ((SeekBar) reopened.get().findViewById(R.id.tt_vibration_strength_slider)).getProgress());
        reopened.pause().stop().destroy();
    }

    @Test public void strengthChangesPulseAndZeroOrSystemOptOutSuppressesIt() {
        assertEquals(34, (int) ReflectionHelpers.<Integer>callInstanceMethod(KeyFeedback.pulseFor(1, true), "getAmplitude"));
        assertEquals(255, (int) ReflectionHelpers.<Integer>callInstanceMethod(KeyFeedback.pulseFor(100, true), "getAmplitude"));
        assertEquals(VibrationEffect.DEFAULT_AMPLITUDE, (int) ReflectionHelpers.<Integer>callInstanceMethod(
                KeyFeedback.pulseFor(100, false), "getAmplitude"));
        KeyboardOptions.setVibrationStrength(context, 1);
        KeyFeedback.vibrate(context);
        assertEquals(8, motor.getMilliseconds());
        motor.setHasAmplitudeControl(false);
        KeyboardOptions.setVibrationStrength(context, 100);
        KeyFeedback.vibrate(context);
        assertEquals(36, motor.getMilliseconds());
        context.getSystemService(Vibrator.class).cancel();
        KeyboardOptions.setVibrationStrength(context, 0);
        KeyFeedback.vibrate(context);
        assertFalse(motor.isVibrating());
        KeyboardOptions.setVibrationStrength(context, 100);
        Settings.System.putInt(context.getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 0);
        KeyFeedback.vibrate(context);
        assertFalse(motor.isVibrating());
    }

    @Test public void lastOwnerReleasesAndLateLoadDoesNotReplayAnOldTap() {
        KeyFeedback.acquire(context);
        KeyFeedback.playSound(context);
        KeyFeedback.release();
        assertNotNull(ReflectionHelpers.getStaticField(KeyFeedback.class, "pool"));
        KeyFeedback.release();
        assertNull(ReflectionHelpers.getStaticField(KeyFeedback.class, "pool"));
        completeLoad();
        assertTrue(pool.getResourcePlaybacks(R.raw.keyboard_click).isEmpty());
    }
}
