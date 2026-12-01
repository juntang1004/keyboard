package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Each list has its own back-stack entry so Back returns to the same place and search. */
public final class CorrectionSettingsActivity extends Activity {
    enum Screen {
        OVERVIEW(R.string.tt_correct_title), LEARNED(R.string.tt_learned_title),
        RULES(R.string.tt_rule_page_title), SPELLING(R.string.tt_spelling_title);
        final int title;
        Screen(int title) { this.title = title; }
    }

    private TypingSettings settings;
    private ScrollView scroll;

    static Intent intent(Context context, Screen screen) {
        return new Intent(context, CorrectionSettingsActivity.class).putExtra("screen", screen.name());
    }

    private Screen screen() {
        String value = getIntent().getStringExtra("screen");
        for (Screen screen : Screen.values()) if (screen.name().equals(value)) return screen;
        return Screen.OVERVIEW;
    }

    @Override protected void onCreate(Bundle state) {
        boolean dark = KeyboardOptions.isDark(this);
        setTheme(dark ? R.style.TTSettingsDark : R.style.TTSettingsLight);
        super.onCreate(state);
        int paper = KeyboardOptions.highContrast(this) ? Color.BLACK : dark ? 0xff191720 : 0xfff8f7fb;
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(paper);
        FrameLayout frame = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                getChildAt(0).getLayoutParams().width = Math.min(MeasureSpec.getSize(width), dp(640));
                super.onMeasure(width, height);
            }
        };
        scroll.addView(frame);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        page.setPadding(dp(20), dp(12), dp(20), dp(28));
        frame.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        Screen screen = screen();
        setTitle(screen.title);
        settings = new TypingSettings(this);
        settings.addDetail(page, screen, state);
        Object retained = getLastNonConfigurationInstance();
        settings.restoreDraft(retained);
        if (screen == Screen.SPELLING) {
            LinearLayout shell = new LinearLayout(this);
            shell.setOrientation(LinearLayout.VERTICAL);
            shell.setBackgroundColor(paper);
            shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            settings.addSpellFooter(shell);
            setContentView(shell);
        } else setContentView(scroll);
        page.requestFocus();
        if (state != null) scroll.post(() -> scroll.scrollTo(0, state.getInt("scroll")));
    }

    @Override protected void onResume() {
        super.onResume();
        settings.refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("scroll", scroll.getScrollY());
        settings.saveFilters(state);
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return settings.retainDraft();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
