package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;

public final class SettingsActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int SAVE_TOUCH_HISTORY = 402;
    private static final String SCROLL = "scroll_y";
    private static final String[] THEMES = {
            KeyboardOptions.SYSTEM, KeyboardOptions.LIGHT, KeyboardOptions.DARK, KeyboardOptions.CONTRAST
    };
    private static final int[] THEME_LABELS = {
            R.string.tt_theme_system, R.string.tt_theme_light, R.string.tt_theme_dark,
            R.string.tt_theme_contrast
    };

    private int paper, surface, ink, muted, accent, border;
    private ScrollView scroll;
    private ScrollView galleryScroll;
    private EditText sample;
    private TextView stateTitle;
    private Button setupAction, manageAction;
    private Button galleryAccess;

    @Override protected void onCreate(Bundle state) {
        boolean dark = KeyboardOptions.isDark(this);
        boolean contrast = KeyboardOptions.highContrast(this);
        setTheme(dark ? R.style.TTSettingsDark : R.style.TTSettingsLight);
        super.onCreate(state);
        paper = contrast ? Color.BLACK : dark ? 0xff191720 : 0xfff8f7fb;
        surface = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        ink = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        muted = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff605b6c;
        accent = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        border = contrast ? Color.WHITE : dark ? 0xff565060 : 0xffd7d3df;
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(paper);
        FrameLayout frame = new FrameLayout(this) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                getChildAt(0).getLayoutParams().width = Math.min(MeasureSpec.getSize(widthMeasureSpec), dp(640));
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        frame.setFocusableInTouchMode(true);
        scroll.addView(frame);
        LinearLayout page = column();
        frame.addView(page, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        page.setPadding(dp(20), dp(24), dp(20), dp(28));
        addHeader(page);
        addStatus(page, contrast);
        addTest(page);
        addAppearance(page);
        addEditing(page);
        addCorrection(page);
        addCalibration(page);
        addClipboardSettings(page);
        Button gallery = action(R.string.tt_icon_gallery, accent, surface);
        gallery.setId(R.id.tt_gallery_button);
        gallery.setOnClickListener(v -> showIconGallery(0));
        page.addView(gallery, full(16));
        Button export = action(R.string.tt_export_touch_history, accent, surface);
        export.setId(R.id.tt_export_touch_history_button);
        export.setOnClickListener(v -> chooseTouchHistoryDestination());
        page.addView(export, full(8));
        setContentView(scroll);
        frame.requestFocus();
        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof TestDraft) {
            TestDraft draft = (TestDraft) retained;
            sample.setText(draft.text);
            sample.setSelection(draft.start, draft.end);
            if (draft.focused) sample.requestFocus();
        }
        if (state != null) {
            int position = state.getInt(SCROLL);
            scroll.post(() -> scroll.scrollTo(0, position));
            if (state.containsKey("gallery_scroll")) showIconGallery(state.getInt("gallery_scroll"));
        }
    }

    private void chooseTouchHistoryDestination() {
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, "tt-keyboard-touch-history.csv")
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        try {
            startActivityForResult(picker, SAVE_TOUCH_HISTORY);
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(this, R.string.tt_export_touch_picker_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SAVE_TOUCH_HISTORY && resultCode == RESULT_OK && data != null && data.getData() != null) {
            TouchHistoryExport.save(getApplicationContext(), data.getData());
        }
    }

    /** Retain the test field across rotation in process memory only. */
    private static final class TestDraft {
        final String text;
        final int start, end;
        final boolean focused;
        TestDraft(EditText field) {
            text = field.getText().toString();
            start = Math.max(0, field.getSelectionStart());
            end = Math.max(0, field.getSelectionEnd());
            focused = field.hasFocus();
        }
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return new TestDraft(sample);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(SCROLL, scroll.getScrollY());
        if (galleryScroll != null) state.putInt("gallery_scroll", galleryScroll.getScrollY());
    }

    @Override protected void onStart() {
        super.onStart();
        KeyFeedback.acquire(this);
    }

    @Override protected void onStop() {
        KeyFeedback.release();
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        updateStatus();
        AutoScreenshots.refresh(this);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && stateTitle != null) updateStatus();
    }

    private void addHeader(LinearLayout page) {
        LinearLayout row = row();
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.mipmap.launcher);
        brand.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(brand, size(52, 52));
        LinearLayout title = column();
        TextView name = label(R.string.app_name, 28, ink, true);
        heading(name);
        title.addView(name);
        try {
            String versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (versionName != null) {
                TextView version = label(R.string.tt_settings_version, 12, muted, false);
                version.setText(getString(R.string.tt_settings_version, versionName));
                title.addView(version);
            }
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // The title is still available if package metadata cannot be read.
        }
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP, 1);
        nameParams.setMarginStart(dp(14));
        row.addView(title, nameParams);
        page.addView(row);
    }

    private void showIconGallery(int initialScroll) {
        LinearLayout list = column();
        list.setPadding(dp(16), dp(6), dp(16), dp(12));
        int width = getResources().getConfiguration().screenWidthDp;
        float font = getResources().getConfiguration().fontScale;
        int columns = font > 1.5f || width < 300 ? 1 : width >= 600 ? 4 : 2;
        addGalleryGroup(list, R.string.tt_gallery_features, R.id.tt_gallery_feature_grid,
                R.array.tt_feature_icon_legend, columns);
        addGalleryGroup(list, R.string.tt_gallery_keys, R.id.tt_gallery_key_grid,
                R.array.tt_key_icon_legend, columns);
        ScrollView viewport = new ScrollView(this);
        viewport.setId(R.id.tt_gallery_viewport);
        viewport.setBackgroundColor(paper);
        viewport.addView(list);
        galleryScroll = viewport;
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.tt_icon_gallery)
                .setView(viewport).setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnDismissListener(d -> galleryScroll = null);
        dialog.show();
        if (initialScroll > 0) viewport.post(() -> viewport.scrollTo(0, initialScroll));
    }

    private void addGalleryGroup(LinearLayout list, int title, int id, int entries, int columns) {
        TextView header = label(title, 16, ink, true);
        heading(header);
        list.addView(header, full(12));
        LinearLayout group = column();
        group.setId(id);
        list.addView(group, full(4));
        android.content.res.TypedArray legend = getResources().obtainTypedArray(entries);
        try {
            for (int i = 0; i < legend.length(); ) {
                LinearLayout line = row();
                line.setGravity(Gravity.TOP);
                group.addView(line, full(0));
                for (int col = 0; col < columns; col++) {
                    LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, WRAP, 1);
                    cell.setMargins(dp(3), dp(3), dp(3), dp(3));
                    if (i < legend.length()) {
                        int icon = legend.getResourceId(i++, 0);
                        CharSequence name = legend.getText(i++);
                        line.addView(galleryCard(icon, name), cell);
                    } else {
                        line.addView(new android.widget.Space(this), cell);
                    }
                }
            }
        } finally {
            legend.recycle();
        }
    }

    private LinearLayout galleryCard(int icon, CharSequence name) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(5), dp(8), dp(5), dp(8));
        card.setMinimumHeight(dp(68));
        card.setBackground(round(surface, 12, border, 1));
        ImageView mark = new ImageView(this);
        mark.setImageResource(icon);
        mark.setImageTintList(ColorStateList.valueOf(accent));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(mark, size(24, 24));
        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(ink);
        title.setTextSize(15);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        card.addView(title, full(5));
        return card;
    }

    private void addStatus(LinearLayout page, boolean contrast) {
        LinearLayout panel = column();
        GradientDrawable brand = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                contrast ? new int[]{Color.BLACK, Color.BLACK} : new int[]{0xff352967, 0xff493785});
        brand.setCornerRadius(dp(18));
        if (contrast) brand.setStroke(dp(1), Color.WHITE);
        panel.setBackground(brand);
        panel.setPadding(dp(18), dp(16), dp(18), dp(14));
        panel.addView(label(R.string.tt_setup_caption, 13, contrast ? Color.WHITE : 0xffded6ff, true));
        stateTitle = label(R.string.tt_setup_disabled, 23, Color.WHITE, true);
        stateTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(stateTitle, full(4));
        LinearLayout actions = row();
        if (getResources().getConfiguration().fontScale > 1.3f
                || getResources().getConfiguration().screenWidthDp < 320) {
            actions.setOrientation(LinearLayout.VERTICAL);
            actions.setGravity(Gravity.START);
        }
        setupAction = action(R.string.tt_enable, 0xff312254, 0xffeee8ff);
        setupAction.setId(R.id.tt_setup_action);
        actions.addView(setupAction);
        manageAction = action(R.string.tt_manage, Color.WHITE, Color.TRANSPARENT);
        manageAction.setOnClickListener(v -> openSystemSettings());
        actions.addView(manageAction);
        galleryAccess = action(R.string.tt_gallery_access, Color.WHITE, Color.TRANSPARENT);
        galleryAccess.setId(R.id.tt_gallery_access_action);
        galleryAccess.setOnClickListener(v -> AutoScreenshots.PermissionActivity.request(this));
        boolean inline = getResources().getConfiguration().screenWidthDp >= 405
                && getResources().getConfiguration().fontScale <= 1.05f;
        if (inline) {
            galleryAccess.setPadding(dp(8), dp(4), dp(8), dp(4));
            actions.addView(galleryAccess);
        }
        panel.addView(actions, full(12));
        if (!inline) panel.addView(galleryAccess, new LinearLayout.LayoutParams(WRAP, WRAP));
        page.addView(panel, full(20));
    }

    private void updateStatus() {
        ComponentName service = new ComponentName(this, KeyboardService.class);
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        boolean enabled = false;
        for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
            if (service.equals(info.getComponent())) {
                enabled = true;
                break;
            }
        }
        String currentId = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean current = currentId != null && service.equals(ComponentName.unflattenFromString(currentId));
        int status = current ? R.string.tt_setup_current : enabled ? R.string.tt_setup_enabled : R.string.tt_setup_disabled;
        String nextStatus = getString(status);
        if (!nextStatus.contentEquals(stateTitle.getText())) stateTitle.setText(nextStatus);
        int action = current ? R.string.tt_change : enabled ? R.string.tt_pick : R.string.tt_enable;
        setupAction.setText(action);
        setupAction.setOnClickListener(enabled ? v -> imm.showInputMethodPicker() : v -> openSystemSettings());
        manageAction.setVisibility(enabled ? View.VISIBLE : View.GONE);
        galleryAccess.setVisibility(AutoScreenshots.hasPhotoAccess(this) ? View.GONE : View.VISIBLE);
    }

    private void openSystemSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.tt_open_settings_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void addTest(LinearLayout page) {
        addSection(page, R.string.tt_input_test);
        sample = new EditText(this);
        sample.setId(R.id.tt_test_field);
        sample.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        sample.setImeOptions(EditorInfo.IME_ACTION_NONE);
        sample.setMinLines(2);
        sample.setMaxLines(4);
        sample.setGravity(Gravity.TOP | Gravity.START);
        sample.setTextSize(18);
        sample.setTextColor(ink);
        sample.setHintTextColor(muted);
        sample.setHint(R.string.tt_test_hint);
        sample.setSaveEnabled(false);
        sample.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sample.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
        sample.setPadding(dp(16), dp(12), dp(16), dp(12));
        android.graphics.drawable.StateListDrawable box = new android.graphics.drawable.StateListDrawable();
        box.addState(new int[]{android.R.attr.state_focused}, round(surface, 12, accent, 2));
        box.addState(new int[0], round(surface, 12, border, 1));
        sample.setBackground(box);
        page.addView(sample, full(8));
    }

    private LinearLayout addSettingsGroup(LinearLayout page, int title) {
        addSection(page, title);
        LinearLayout options = column();
        options.setBackground(round(surface, 14, border, 1));
        options.setPadding(dp(14), dp(5), dp(14), dp(5));
        page.addView(options, full(8));
        return options;
    }

    private void addAppearance(LinearLayout page) {
        LinearLayout options = addSettingsGroup(page, R.string.tt_appearance);
        settingsSlider(options, R.id.tt_height_slider, R.string.tt_height, KeyboardOptions.MIN_HEIGHT,
                KeyboardOptions.MAX_HEIGHT, 1, KeyboardOptions.heightPercent(this), this::percent,
                value -> KeyboardOptions.setHeightPercent(this, value), null);

        LinearLayout numbers = settingRow(options, R.string.tt_number_row, null);
        LinearLayout picker = numberHeightPicker();
        numbers.addView(picker);
        Switch visible = settingsSwitch(R.id.tt_number_switch, R.string.tt_number_row, KeyboardOptions.numberRow(this));
        LinearLayout.LayoutParams visibilityParams = new LinearLayout.LayoutParams(WRAP, dp(48));
        visibilityParams.setMarginStart(dp(10));
        numbers.addView(visible, visibilityParams);
        visible.setOnCheckedChangeListener((button, value) -> {
            KeyboardOptions.setNumberRow(this, value);
            picker.setVisibility(value ? View.VISIBLE : View.GONE);
        });
        numbers.setOnClickListener(v -> visible.toggle());

        switchRow(options, R.id.tt_alternate_hints_switch, R.string.tt_alternate_hints, 0,
                KeyboardOptions.alternateHints(this), enabled -> KeyboardOptions.setAlternateHints(this, enabled));
        navigationRow(options, R.id.tt_theme_button, R.string.tt_theme, null,
                getString(THEME_LABELS[themeIndex()]), this::pickTheme);
        Switch sound = switchRow(options, R.id.tt_sound_switch, R.string.tt_key_sound, 0, KeyboardOptions.keySound(this),
                on -> {
                    KeyboardOptions.setKeySound(this, on);
                    if (on) KeyFeedback.playSound(this);
                });
        sound.setSoundEffectsEnabled(false);
        settingsSlider(options, R.id.tt_vibration_strength_slider, R.string.tt_vibration_strength, 0, 100, 5,
                KeyboardOptions.vibrationStrength(this), this::percent,
                value -> KeyboardOptions.setVibrationStrength(this, value), () -> KeyFeedback.vibrate(this));
        navigationRow(options, View.NO_ID, R.string.tt_toolbar_options, getString(R.string.tt_toolbar_summary),
                null, () -> openSettings("toolbar"));
    }

    private LinearLayout numberHeightPicker() {
        LinearLayout picker = row();
        picker.setVisibility(KeyboardOptions.numberRow(this) ? View.VISIBLE : View.GONE);
        boolean dark = KeyboardOptions.isDark(this);
        int fill = KeyboardOptions.highContrast(this) ? 0xff353045 : dark ? 0xff49406a : 0xffeee8ff;
        InsetDrawable capsule = new InsetDrawable(
                round(fill, 22, 0, 0), 0, dp(6), 0, dp(6));
        picker.setBackground(capsule);
        picker.setPadding(dp(3), 0, dp(3), 0);
        TextView low = numberHeightButton(R.id.tt_number_height_low, R.string.tt_number_row_low);
        TextView high = numberHeightButton(R.id.tt_number_height_high, R.string.tt_number_row_high);
        Switch height = new Switch(this);
        height.setId(R.id.tt_number_height_switch);
        height.setContentDescription(getString(R.string.tt_number_row_height));
        styleSwitch(height, dp(42), controlShape(border, dp(11), dp(42), dp(22)),
                switchThumb(accent, 0, dp(22), dp(2), null));
        height.setChecked(KeyboardOptions.tallNumberRow(this));
        setNumberHeightLabels(low, high, height.isChecked());
        height.setOnCheckedChangeListener((view, tall) -> {
            KeyboardOptions.setTallNumberRow(this, tall);
            setNumberHeightLabels(low, high, tall);
        });
        low.setOnClickListener(v -> height.setChecked(false));
        high.setOnClickListener(v -> height.setChecked(true));
        picker.addView(low, size(38, 48));
        picker.addView(height, new LinearLayout.LayoutParams(WRAP, dp(48)));
        picker.addView(high, size(38, 48));
        return picker;
    }

    private TextView numberHeightButton(int id, int title) {
        TextView button = label(title, 14, muted, false);
        button.setId(id);
        button.setGravity(Gravity.CENTER);
        button.setMaxLines(1);
        button.setFocusable(true);
        button.setBackground(ripple(Color.TRANSPARENT, 8));
        return button;
    }

    private void setNumberHeightLabels(TextView low, TextView high, boolean tall) {
        low.setTypeface(Typeface.DEFAULT, tall ? Typeface.NORMAL : Typeface.BOLD);
        high.setTypeface(Typeface.DEFAULT, tall ? Typeface.BOLD : Typeface.NORMAL);
        low.setTextColor(tall ? muted : accent);
        high.setTextColor(tall ? accent : muted);
        low.setSelected(!tall);
        high.setSelected(tall);
    }

    private void addEditing(LinearLayout page) {
        LinearLayout options = addSettingsGroup(page, R.string.tt_editing);
        switchRow(options, View.NO_ID, R.string.tt_resume_hangul, R.string.tt_resume_hangul_example,
                KeyboardOptions.resumeHangul(this), on -> KeyboardOptions.setResumeHangul(this, on));
        switchRow(options, View.NO_ID, R.string.tt_delete_hangul, R.string.tt_delete_hangul_example,
                KeyboardOptions.deleteCommittedJamo(this), on -> KeyboardOptions.setDeleteCommittedJamo(this, on));
        switchRow(options, View.NO_ID, R.string.tt_fast_delete, R.string.tt_fast_delete_summary,
                KeyGestureOptions.fastDelete(this), on -> KeyGestureOptions.setFastDelete(this, on));
        switchRow(options, View.NO_ID, R.string.tt_cursor_swipe, 0,
                KeyGestureOptions.keyCursor(this), on -> KeyGestureOptions.setKeyCursor(this, on));
        settingsSlider(options, View.NO_ID, R.string.tt_cursor_speed, 1, 20, 1, KeyGestureOptions.cursorSpeed10(this),
                KeyGestureOptions::speedLabel, value -> KeyGestureOptions.setCursorSpeed10(this, value), null);
        switchRow(options, R.id.tt_shift_selection_switch, R.string.tt_shift_selection,
                R.string.tt_shift_selection_summary, KeyGestureOptions.shiftSelection(this),
                on -> KeyGestureOptions.setShiftSelection(this, on));
    }

    private void addCorrection(LinearLayout page) {
        LinearLayout options = addSettingsGroup(page, R.string.tt_home_correction);
        switchRow(options, R.id.tt_home_suggestions_switch, R.string.tt_home_suggestions, 0,
                TypingOptions.suggestions(this), on -> TypingOptions.setSuggestions(this, on));
        switchRow(options, View.NO_ID, R.string.tt_learn_retyped_typos, 0,
                LearnedTypos.enabled(this), on -> LearnedTypos.setEnabled(this, on));
        int fill = KeyboardOptions.highContrast(this) ? 0xff2a2a2a : KeyboardOptions.isDark(this) ? 0xff342d45 : 0xffefebfa;
        LinearLayout.LayoutParams learnedParams = full(0);
        learnedParams.setMarginStart(dp(12));
        learnedParams.bottomMargin = dp(8);
        options.addView(learnedListButton(this, accent, fill, -1, () -> openSettings("typo_learned")), learnedParams);
        navigationRow(options, R.id.tt_correction_entry, R.string.tt_home_auto_correction,
                getString(R.string.tt_home_auto_correction_summary), null, () -> openSettings("typo_rules"));
        switchRow(options, View.NO_ID, R.string.tt_home_spelling_suggestions, R.string.tt_spelling_suggestions_summary,
                SpellBook.active(this), on -> SpellBook.setActive(this, on));
        switchRow(options, View.NO_ID, R.string.tt_home_auto_spelling, R.string.tt_auto_spelling_summary,
                SpellBook.automatic(this), on -> SpellBook.setAutomatic(this, on));
        navigationRow(options, View.NO_ID, R.string.tt_home_spelling_list, null, null, () -> openSettings("spell"));
    }

    private void addCalibration(LinearLayout page) {
        LinearLayout options = addSettingsGroup(page, R.string.tt_home_touch);
        switchRow(options, View.NO_ID, R.string.tt_home_touch_enable, R.string.tt_home_touch_enable_summary,
                TouchLearning.enabled(this), on -> TouchLearning.setEnabled(this, on));
        navigationRow(options, R.id.tt_touch_calibrate_button, R.string.tt_home_touch_train,
                getString(R.string.tt_home_touch_train_summary, Calib.SENTENCES.length), null, () -> openSettings("calib_train"));
        navigationRow(options, View.NO_ID, R.string.tt_home_touch_results, null, null, () -> openSettings("calib_result"));
    }

    private void addClipboardSettings(LinearLayout page) {
        LinearLayout options = addSettingsGroup(page, R.string.tt_clipboard_title);
        navigationRow(options, R.id.tt_clipboard_entry, R.string.tt_clipboard_manage,
                null, null, () -> openSettings("clip"));
    }

    private void openSettings(String route) {
        startActivity(SettingsUi.intent(this, route));
    }

    private LinearLayout settingRow(LinearLayout group, int title, String description) {
        return settingRow(group, title, description, 1);
    }

    private LinearLayout settingRow(LinearLayout group, int title, String description, int descriptionLines) {
        if (group.getChildCount() > 0) divider(group);
        LinearLayout row = row();
        row.setMinimumHeight(dp(50));
        row.setPadding(0, dp(5), 0, dp(5));
        LinearLayout labels = column();
        labels.addView(label(title, 16, ink, true));
        if (description != null) {
            TextView summary = label(title, 13, muted, false);
            summary.setText(description);
            summary.setMaxLines(descriptionLines);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(summary, full(2));
        }
        row.addView(labels, elastic());
        group.addView(row, full(0));
        return row;
    }

    private LinearLayout navigationRow(LinearLayout group, int id, int title, String description, String value, Runnable open) {
        LinearLayout row = settingRow(group, title, description);
        row.setId(id);
        if (value != null) {
            TextView status = label(title, 13, muted, false);
            status.setText(value);
            status.setMaxLines(1);
            row.addView(status);
        }
        row.setBackground(ripple(Color.TRANSPARENT, 8));
        row.setFocusable(true);
        row.setOnClickListener(v -> open.run());
        return row;
    }

    private Switch switchRow(LinearLayout group, int id, int title, int description, boolean checked, SettingsUi.Bool change) {
        LinearLayout row = settingRow(group, title, description == 0 ? null : getString(description), 2);
        Switch toggle = settingsSwitch(id, title, checked);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, dp(48));
        params.setMarginStart(dp(8));
        row.addView(toggle, params);
        row.setOnClickListener(v -> toggle.toggle());
        toggle.setOnCheckedChangeListener((view, on) -> change.set(on));
        return toggle;
    }

    private Switch settingsSwitch(int id, int title, boolean checked) {
        Switch toggle = styledSwitch(this, checked, accent, surface, muted);
        toggle.setId(id);
        toggle.setContentDescription(getString(title));
        return toggle;
    }

    static Switch styledSwitch(android.content.Context context, boolean checked, int accent, int surface, int muted) {
        Switch toggle = new Switch(context);
        float density = context.getResources().getDisplayMetrics().density;
        int width = Math.round(56 * density), height = Math.round(32 * density), inset = Math.round(4 * density);
        GradientDrawable off = controlShape(surface, height / 2, width, height);
        off.setStroke(Math.round(1.5f * density), muted);
        StateListDrawable track = checkedDrawable(controlShape(accent, height / 2, width, height), off);
        StateListDrawable thumb = checkedDrawable(
                switchThumb(surface, accent, height, inset, true),
                switchThumb(muted, surface, height, inset, false));
        styleSwitch(toggle, width, track, thumb);
        toggle.setMinimumHeight(Math.round(48 * density));
        toggle.setChecked(checked);
        return toggle;
    }

    private static void styleSwitch(Switch toggle, int width, Drawable track, Drawable thumb) {
        toggle.setSwitchMinWidth(width);
        toggle.setSplitTrack(false);
        toggle.setShowText(false);
        toggle.setTrackTintList(null);
        toggle.setThumbTintList(null);
        toggle.setTrackDrawable(track);
        toggle.setThumbDrawable(thumb);
    }

    private static StateListDrawable checkedDrawable(Drawable on, Drawable off) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_checked}, on);
        states.addState(new int[0], off);
        return states;
    }

    private static Drawable switchThumb(int fill, int mark, int extent, int inset, Boolean checked) {
        GradientDrawable circle = new GradientDrawable() {
            private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override public void draw(Canvas canvas) {
                Rect bounds = getBounds();
                float x = bounds.exactCenterX(), y = bounds.exactCenterY();
                float radius = Math.min(bounds.width(), bounds.height()) / 2f - inset;
                pen.setColor(fill);
                canvas.drawCircle(x, y, radius, pen);
                if (checked == null) return;
                float unit = radius / 12f;
                pen.setColor(mark);
                pen.setStrokeWidth(2 * unit);
                pen.setStrokeCap(Paint.Cap.ROUND);
                if (checked) {
                    canvas.drawLine(x - 5 * unit, y, x - unit, y + 4 * unit, pen);
                    canvas.drawLine(x - unit, y + 4 * unit, x + 5 * unit, y - 3 * unit, pen);
                } else {
                    canvas.drawLine(x - 4 * unit, y, x + 4 * unit, y, pen);
                }
            }
        };
        circle.setSize(extent, extent);
        return circle;
    }

    private static GradientDrawable controlShape(int fill, int radius, int width, int height) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        shape.setSize(width, height);
        return shape;
    }

    static View learnedListButton(android.content.Context context, int accent, int fill, int count, Runnable open) {
        float density = context.getResources().getDisplayMetrics().density;
        int inset = Math.round(12 * density);
        LinearLayout button = new LinearLayout(context);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPaddingRelative(inset, 0, inset, 0);
        button.setMinimumHeight(Math.round(44 * density));
        GradientDrawable shape = controlShape(fill, inset, 0, 0);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x336e60a0), shape, null));
        TextView title = new TextView(context);
        title.setText(R.string.tt_home_learned_typos);
        title.setTextColor(accent);
        title.setTextSize(14);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView arrow = new TextView(context);
        arrow.setText(count < 0 ? "›" : count + "개   ›");
        arrow.setTextColor(accent);
        arrow.setTextSize(count < 0 ? 20 : 13);
        arrow.setPaddingRelative(Math.round(6 * density), 0, 0, 0);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(arrow, new LinearLayout.LayoutParams(WRAP, WRAP));
        button.setFocusable(true);
        button.setOnClickListener(v -> open.run());
        return button;
    }

    private void settingsSlider(LinearLayout group, int id, int title, int min, int max, int step, int value,
                                IntFunction<String> format, IntConsumer save, Runnable preview) {
        LinearLayout header = settingRow(group, title, null);
        TextView amount = label(title, 15, accent, true);
        header.addView(amount);
        SeekBar slider = new SeekBar(this);
        slider.setId(id);
        slider.setMin(min);
        slider.setMax(max);
        slider.setKeyProgressIncrement(step);
        int trackHeight = dp(8), thumbSize = dp(24);
        GradientDrawable remaining = controlShape(border, trackHeight / 2, 0, trackHeight);
        GradientDrawable filled = controlShape(accent, trackHeight / 2, 0, trackHeight);
        LayerDrawable track = new LayerDrawable(new Drawable[]{
                remaining, new ClipDrawable(filled, Gravity.START, ClipDrawable.HORIZONTAL)
        });
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        for (int layer = 0; layer < 2; layer++) {
            track.setLayerHeight(layer, trackHeight);
            track.setLayerGravity(layer, Gravity.FILL_HORIZONTAL | Gravity.CENTER_VERTICAL);
        }
        slider.setProgressDrawable(track);
        slider.setProgressTintList(ColorStateList.valueOf(accent));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(border));
        slider.setSplitTrack(false);
        GradientDrawable thumb = controlShape(accent, thumbSize / 2, thumbSize, thumbSize);
        thumb.setStroke(dp(2), surface);
        slider.setThumb(thumb);
        slider.setThumbOffset(thumbSize / 2);
        slider.setProgress(value);
        amount.setText(format.apply(value));
        slider.setContentDescription(getString(title) + " " + format.apply(value));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                String formatted = format.apply(progress);
                amount.setText(formatted);
                bar.setContentDescription(getString(title) + " " + formatted);
                if (fromUser) {
                    save.accept(progress);
                    if (preview != null && !dragging) preview.run();
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (preview != null) preview.run();
            }
        });
        group.addView(slider, new LinearLayout.LayoutParams(MATCH, dp(44)));
    }

    private String percent(int value) {
        return getString(R.string.tt_percent, value);
    }

    private int themeIndex() {
        String selected = KeyboardOptions.theme(this);
        for (int i = 0; i < THEMES.length; i++) if (THEMES[i].equals(selected)) return i;
        return 0;
    }

    private void pickTheme() {
        String[] labels = new String[THEME_LABELS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(THEME_LABELS[i]);
        new AlertDialog.Builder(this).setTitle(R.string.tt_theme)
                .setSingleChoiceItems(labels, themeIndex(), (dialog, index) -> {
                    dialog.dismiss();
                    if (index == themeIndex()) return;
                    KeyboardOptions.setTheme(this, THEMES[index]);
                    recreate();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void addSection(LinearLayout page, int title) {
        TextView text = label(title, 18, ink, true);
        heading(text);
        page.addView(text, full(22));
    }

    private void heading(View view) {
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    private Button action(int resource, int textColor, int background) {
        Button button = new Button(this);
        button.setText(resource);
        button.setTextSize(14);
        button.setTextColor(textColor);
        button.setAllCaps(false);
        button.setLetterSpacing(0f);
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setPadding(dp(14), dp(4), dp(14), dp(4));
        button.setBackground(ripple(background, 9));
        return button;
    }

    private void divider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(border);
        parent.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));
    }

    private TextView label(int resource, int sp, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(resource);
        text.setTextColor(color);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    private GradientDrawable round(int fill, int radius, int outline, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        if (width > 0) d.setStroke(dp(width), outline);
        return d;
    }

    private RippleDrawable ripple(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x556e60a0), round(fill, radius, 0, 0),
                round(Color.WHITE, radius, 0, 0));
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout.LayoutParams full(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(top);
        return params;
    }

    private LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(dp(width), dp(height));
    }

    private LinearLayout.LayoutParams elastic() { return new LinearLayout.LayoutParams(0, WRAP, 1); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
