package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.View;

/** One short, preloaded click shared by the IME and its foreground settings screen. */
final class KeyFeedback {
    private static final AudioAttributes TOUCH_AUDIO = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

    private static int owners;
    private static SoundPool pool;
    private static int sampleId;
    private static boolean ready;
    private static boolean pendingClick;

    private KeyFeedback() {}

    static synchronized void acquire(Context owner) {
        if (++owners != 1) return;
        Context app = owner.getApplicationContext();
        pool = new SoundPool.Builder().setMaxStreams(4).setAudioAttributes(TOUCH_AUDIO).build();
        pool.setOnLoadCompleteListener((source, sample, status) -> loaded(app, source, sample, status));
        sampleId = pool.load(app, R.raw.keyboard_click, 1);
    }

    private static synchronized void loaded(Context app, SoundPool source, int sample, int status) {
        if (pool != source || sample != sampleId) return;
        ready = status == 0;
        if (ready && pendingClick && soundAllowed(app)) playSample();
        pendingClick = false;
    }

    static synchronized void release() {
        if (owners == 0 || --owners != 0) return;
        SoundPool previous = pool;
        pool = null;
        sampleId = 0;
        ready = false;
        pendingClick = false;
        if (previous != null) previous.release();
    }

    static void play(View keyView, String ignoredKey) {
        Context context = keyView.getContext();
        playSound(context);
        vibrate(context);
    }

    static synchronized void playSound(Context context) {
        if (pool == null || sampleId == 0 || !soundAllowed(context)) return;
        if (ready) playSample();
        else pendingClick = true; // One audible initial tap when asynchronous decoding completes.
    }

    private static void playSample() {
        pool.play(sampleId, 1f, 1f, 1, 0, 1f);
    }

    private static boolean soundAllowed(Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        return KeyboardOptions.keySound(context) && audio != null
                && audio.getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
    }

    static void vibrate(Context context) {
        int strength = KeyboardOptions.vibrationStrength(context);
        if (strength == 0 || Settings.System.getInt(context.getContentResolver(),
                Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0) return;
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        VibrationEffect pulse = pulseFor(strength, vibrator.hasAmplitudeControl());
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(pulse, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
        } else {
            vibrator.vibrate(pulse, TOUCH_AUDIO);
        }
    }

    static VibrationEffect pulseFor(int strength, boolean amplitudeControl) {
        int amplitude = amplitudeControl ? 32 + Math.round(223f * strength / 100f)
                : VibrationEffect.DEFAULT_AMPLITUDE;
        // Pulse duration also varies on motors without amplitude control.
        long duration = 8L + Math.round(28f * strength / 100f);
        return VibrationEffect.createOneShot(duration, amplitude);
    }
}
