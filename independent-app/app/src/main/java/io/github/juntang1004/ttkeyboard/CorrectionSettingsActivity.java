package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;

/** Android host for DOROK's settings page stack. */
public class CorrectionSettingsActivity extends Activity {
    private SettingsUi ui;
    private boolean paused;

    String initialPage() { return "typo"; }

    @Override protected void onCreate(Bundle saved) {
        setTheme(KeyboardOptions.isDark(this) ? R.style.TTSettingsDark : R.style.TTSettingsLight);
        super.onCreate(saved);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        String page = getIntent().getStringExtra(SettingsUi.EXTRA_PAGE);
        ui = SettingsUi.attach(this, page == null ? initialPage() : page, saved);
    }

    @Override protected void onResume() {
        super.onResume();
        if (paused && ui != null) ui.resume();
        paused = false;
    }

    @Override protected void onPause() {
        paused = true;
        super.onPause();
    }

    @Override protected void onStop() {
        if (ui != null) ui.stop();
        super.onStop();
    }

    @Override public void onBackPressed() {
        if (ui == null || !ui.back()) super.onBackPressed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (ui != null) ui.save(state);
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return ui == null ? null : ui.retainDraft();
    }
}
