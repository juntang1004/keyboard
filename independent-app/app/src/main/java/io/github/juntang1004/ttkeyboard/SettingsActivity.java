package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class SettingsActivity extends Activity {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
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
    private TypingSettings typingSettings;
    private static final int PHOTO_ACCESS = 12;
    private Switch imageHistory, screenshotHistory;
    private Button photoAccess;
    private boolean updatingClipboardSettings;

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
        addFeedback(page);
        typingSettings = new TypingSettings(this);
        typingSettings.addTo(page);
        addClipboardSettings(page);
        Button gallery = action(R.string.tt_icon_gallery, accent, surface);
        gallery.setId(R.id.tt_gallery_button);
        gallery.setOnClickListener(v -> showIconGallery(0));
        page.addView(gallery, full(16));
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
        if (typingSettings != null) typingSettings.refresh();
        ImageClipboardSettings.refresh(this);
        updateClipboardSettings();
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
        TextView name = label(R.string.app_name, 28, ink, true);
        heading(name);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP, 1);
        nameParams.setMarginStart(dp(14));
        row.addView(name, nameParams);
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
        panel.addView(actions, full(12));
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
        LinearLayout height = row();
        height.setMinimumHeight(dp(44));
        icon(height, R.drawable.ic_height);
        height.addView(label(R.string.tt_height, 16, ink, true), elastic());
        TextView amount = label(R.string.tt_percent, 15, accent, true);
        height.addView(amount);
        options.addView(height);
        SeekBar slider = new SeekBar(this);
        slider.setId(R.id.tt_height_slider);
        slider.setMin(KeyboardOptions.MIN_HEIGHT);
        slider.setMax(KeyboardOptions.MAX_HEIGHT);
        slider.setKeyProgressIncrement(1);
        slider.setProgress(KeyboardOptions.heightPercent(this));
        slider.setMinimumHeight(dp(48));
        slider.setThumbTintList(ColorStateList.valueOf(accent));
        slider.setProgressTintList(ColorStateList.valueOf(accent));
        updateHeightLabel(amount, slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) KeyboardOptions.setHeightPercent(SettingsActivity.this, value);
                updateHeightLabel(amount, bar);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        options.addView(slider, new LinearLayout.LayoutParams(MATCH, dp(48)));
        divider(options);

        addSwitch(options, R.id.tt_number_switch, R.string.tt_number_row, R.drawable.ic_number_row,
                KeyboardOptions.numberRow(this), (button, value) -> KeyboardOptions.setNumberRow(this, value));
        divider(options);

        Button theme = new Button(this);
        theme.setId(R.id.tt_theme_button);
        theme.setText(getString(R.string.tt_theme_choice, getString(THEME_LABELS[themeIndex()])));
        theme.setTextSize(16);
        theme.setTextColor(ink);
        theme.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        theme.setAllCaps(false);
        theme.setLetterSpacing(0f);
        theme.setMinimumHeight(dp(56));
        theme.setCompoundDrawablePadding(dp(12));
        theme.setCompoundDrawablesRelativeWithIntrinsicBounds(getDrawable(R.drawable.ic_theme), null,
                getDrawable(R.drawable.ic_next), null);
        theme.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        theme.setBackground(ripple(Color.TRANSPARENT, 8));
        theme.setPadding(0, dp(4), 0, dp(4));
        theme.setStateListAnimator(null);
        theme.setOnClickListener(v -> pickTheme());
        options.addView(theme, full(0));
    }

    private void addFeedback(LinearLayout page) {
        LinearLayout group = addSettingsGroup(page, R.string.tt_key_feedback);
        addSwitch(group, R.id.tt_sound_switch, R.string.tt_key_sound, R.drawable.ic_sound,
                KeyboardOptions.keySound(this), (button, value) -> {
                    KeyboardOptions.setKeySound(this, value);
                    if (value) KeyFeedback.playSound(this);
                });
        group.findViewById(R.id.tt_sound_switch).setSoundEffectsEnabled(false);
        divider(group);
        LinearLayout header = row();
        header.setMinimumHeight(dp(48));
        icon(header, R.drawable.ic_vibration);
        header.addView(label(R.string.tt_vibration_strength, 16, ink, true), elastic());
        TextView amount = label(R.string.tt_percent, 15, accent, true);
        header.addView(amount);
        group.addView(header);

        SeekBar strength = new SeekBar(this);
        strength.setId(R.id.tt_vibration_strength_slider);
        strength.setMax(100);
        strength.setKeyProgressIncrement(5);
        strength.setProgress(KeyboardOptions.vibrationStrength(this));
        strength.setThumbTintList(ColorStateList.valueOf(accent));
        strength.setProgressTintList(ColorStateList.valueOf(accent));
        updateVibrationLabel(amount, strength);
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                updateVibrationLabel(amount, bar);
                if (fromUser) {
                    KeyboardOptions.setVibrationStrength(SettingsActivity.this, value);
                    if (!dragging) KeyFeedback.vibrate(SettingsActivity.this);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                KeyFeedback.vibrate(SettingsActivity.this);
            }
        });
        group.addView(strength, new LinearLayout.LayoutParams(MATCH, dp(48)));
    }

    private void addClipboardSettings(LinearLayout page) {
        LinearLayout group = addSettingsGroup(page, R.string.tt_image_clipboard_settings);
        imageHistory = addSwitch(group, R.id.tt_image_history_switch, R.string.tt_image_history_setting,
                R.drawable.ic_clipboard, ImageClipboardSettings.enabled(this), (button, checked) -> {
                    if (updatingClipboardSettings) return;
                    ImageClipboardSettings.setEnabled(this, checked);
                    updateClipboardSettings();
                });
        divider(group);
        screenshotHistory = addSwitch(group, R.id.tt_screenshot_history_switch,
                R.string.tt_screenshot_history_setting, R.drawable.ic_clipboard,
                ImageClipboardSettings.screenshotsEnabled(this), (button, checked) -> {
                    if (updatingClipboardSettings) return;
                    ImageClipboardSettings.setScreenshotsEnabled(this, checked);
                    updateClipboardSettings();
                    if (checked && !ImageClipboardSettings.hasFullPhotoAccess(this)) requestPhotoAccess();
                });
        photoAccess = action(R.string.tt_photo_access_action, accent, surface);
        photoAccess.setId(R.id.tt_photo_access_button);
        photoAccess.setOnClickListener(v -> requestPhotoAccess());
        group.addView(photoAccess, full(0));
        group.addView(label(R.string.tt_photo_access_note, 14, muted, false), full(4));
        updateClipboardSettings();
    }

    private void updateClipboardSettings() {
        if (photoAccess == null) return;
        updatingClipboardSettings = true;
        boolean history = ImageClipboardSettings.enabled(this);
        boolean capture = ImageClipboardSettings.screenshotsEnabled(this);
        boolean granted = ImageClipboardSettings.hasFullPhotoAccess(this);
        imageHistory.setChecked(history);
        screenshotHistory.setEnabled(history);
        screenshotHistory.setChecked(capture);
        photoAccess.setVisibility(history && capture ? View.VISIBLE : View.GONE);
        photoAccess.setEnabled(!granted);
        photoAccess.setText(granted ? R.string.tt_photo_access_ready : R.string.tt_photo_access_action);
        updatingClipboardSettings = false;
    }

    private void requestPhotoAccess() {
        String[] permissions = ImageClipboardSettings.photoPermissions();
        SharedPreferences ui = getPreferences(MODE_PRIVATE);
        if (ui.getBoolean("requested_photo_access", false)
                && !shouldShowRequestPermissionRationale(permissions[0])) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        ui.edit().putBoolean("requested_photo_access", true).apply();
        requestPermissions(permissions, PHOTO_ACCESS);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == PHOTO_ACCESS) {
            ImageClipboardSettings.refresh(this);
            updateClipboardSettings();
        }
    }

    private void updateVibrationLabel(TextView amount, SeekBar bar) {
        amount.setText(getString(R.string.tt_percent, bar.getProgress()));
        bar.setContentDescription(getString(R.string.tt_vibration_value, bar.getProgress()));
    }

    private Switch addSwitch(LinearLayout group, int id, int label, int icon, boolean checked,
                           CompoundButton.OnCheckedChangeListener listener) {
        Switch toggle = new Switch(this);
        toggle.setId(id);
        toggle.setText(label);
        toggle.setTextSize(16);
        toggle.setTextColor(ink);
        toggle.setMinimumHeight(dp(56));
        toggle.setCompoundDrawablePadding(dp(12));
        toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(getDrawable(icon), null, null, null);
        toggle.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        toggle.setSwitchPadding(dp(8));
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        group.addView(toggle, full(0));
        return toggle;
    }

    private void updateHeightLabel(TextView value, SeekBar bar) {
        value.setText(getString(R.string.tt_percent, bar.getProgress()));
        bar.setContentDescription(getString(R.string.tt_height_value, bar.getProgress()));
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

    private void icon(LinearLayout row, int resource) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(resource);
        icon.setImageTintList(ColorStateList.valueOf(accent));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams params = size(24, 24);
        params.setMarginEnd(dp(12));
        row.addView(icon, params);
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
