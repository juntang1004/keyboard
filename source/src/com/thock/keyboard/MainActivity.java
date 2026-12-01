package com.thock.keyboard;

import android.app.Activity;
import android.os.Bundle;

public final class MainActivity extends Activity {
    private SoundEngine sound;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        sound = new SoundEngine(this);
        setContentView(SettingsUi.build(this, sound));
    }

    @Override protected void onDestroy() {
        sound.release();
        super.onDestroy();
    }
}
