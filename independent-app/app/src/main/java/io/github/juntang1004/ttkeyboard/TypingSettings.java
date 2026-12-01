package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Map;

/** Settings sections for suggestions, correction rules and touch calibration. */
final class TypingSettings {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity activity;
    private final int surface, ink, muted, accent, border;
    private LinearLayout ruleList;
    private TextView ruleCount, samples;
    private Button addRule, reset;
    private Switch touchSwitch;

    TypingSettings(Activity activity) {
        this.activity = activity;
        boolean dark = KeyboardOptions.isDark(activity);
        boolean contrast = KeyboardOptions.highContrast(activity);
        surface = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        ink = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        muted = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff605b6c;
        accent = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        border = contrast ? Color.WHITE : dark ? 0xff565060 : 0xffd7d3df;
    }

    /** Appends all typing-correction sections to the settings page. */
    void addTo(LinearLayout page) {
        addCorrection(page);
        addRules(page);
        addTouch(page);
        refresh();
    }

    /** Re-reads stored values; safe to call from onResume. */
    void refresh() {
        if (ruleList == null) return;
        renderRules();
        long stored = TouchLearning.sampleCount(activity);
        int count = (int) Math.max(0, Math.min(stored, Integer.MAX_VALUE));
        samples.setText(count > 0 ? activity.getString(R.string.tt_touch_samples, count)
                : activity.getString(R.string.tt_touch_samples_none));
        reset.setEnabled(count > 0);
        reset.setAlpha(count > 0 ? 1f : 0.45f);
        boolean enabled = TouchLearning.enabled(activity);
        if (touchSwitch.isChecked() != enabled) {
            touchSwitch.setOnCheckedChangeListener(null);
            touchSwitch.setChecked(enabled);
            touchSwitch.setOnCheckedChangeListener(this::onTouchToggle);
        }
    }

    private void addCorrection(LinearLayout page) {
        LinearLayout group = group(page, R.string.tt_typing_title);
        toggle(group, R.id.tt_suggestions_switch, R.string.tt_typing_suggestions, R.drawable.ic_suggestion,
                TypingOptions.suggestions(activity), (b, v) -> TypingOptions.setSuggestions(activity, v));
        divider(group);
        toggle(group, R.id.tt_autocorrect_switch, R.string.tt_typing_auto, R.drawable.ic_spelling,
                TypingOptions.autoCorrect(activity), (b, v) -> TypingOptions.setAutoCorrect(activity, v));
        group.addView(note(activity.getString(R.string.tt_typing_auto_hint)), params(0, 0, 0, 8));
    }

    private void addRules(LinearLayout page) {
        LinearLayout group = group(page, R.string.tt_typing_rules_title);
        group.addView(note(activity.getString(R.string.tt_typing_rules_hint)), params(6, 0, 0, 0));
        TextView examples = text(activity.getString(R.string.tt_typing_examples), 14, accent, true);
        group.addView(examples, params(6, 0, 0, 0));
        ruleCount = text("", 13, muted, false);
        group.addView(ruleCount, params(10, 0, 0, 4));
        ruleList = new LinearLayout(activity);
        ruleList.setId(R.id.tt_rule_list);
        ruleList.setOrientation(LinearLayout.VERTICAL);
        group.addView(ruleList, params(0, 0, 0, 0));
        divider(group);
        addRule = button(R.string.tt_typing_add, accent);
        addRule.setId(R.id.tt_rule_add_button);
        addRule.setOnClickListener(v -> showRuleDialog(null));
        group.addView(addRule, params(2, 0, 0, 4));
    }

    private void addTouch(LinearLayout page) {
        LinearLayout group = group(page, R.string.tt_touch_title);
        touchSwitch = toggle(group, R.id.tt_touch_switch, R.string.tt_touch_learning, R.drawable.ic_touch,
                TouchLearning.enabled(activity), this::onTouchToggle);
        group.addView(note(activity.getString(R.string.tt_touch_hint)), params(0, 0, 0, 4));
        samples = text("", 15, ink, true);
        samples.setId(R.id.tt_touch_samples_text);
        samples.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        group.addView(samples, params(6, 0, 0, 2));
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(activity.getResources().getConfiguration().fontScale > 1.3f
                ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        Button calibrate = button(R.string.tt_touch_calibrate, accent);
        calibrate.setId(R.id.tt_touch_calibrate_button);
        calibrate.setOnClickListener(v -> openCalibration());
        actions.addView(calibrate);
        reset = button(R.string.tt_touch_reset, muted);
        reset.setId(R.id.tt_touch_reset_button);
        reset.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setMessage(R.string.tt_touch_reset_confirm)
                .setPositiveButton(R.string.tt_typing_delete, (d, w) -> {
                    TouchLearning.reset(activity);
                    refresh();
                    Toast.makeText(activity, R.string.tt_touch_reset_done, Toast.LENGTH_SHORT).show();
                }).setNegativeButton(android.R.string.cancel, null).show());
        actions.addView(reset);
        group.addView(actions, params(2, 0, 0, 4));
    }

    private void onTouchToggle(CompoundButton button, boolean value) {
        TouchLearning.setEnabled(activity, value);
    }

    private void openCalibration() {
        Intent intent = new Intent().setClassName(activity, activity.getPackageName() + ".TouchCalibrationActivity");
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.tt_touch_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private void renderRules() {
        Map<String, String> rules = TypingOptions.rules(activity);
        ruleList.removeAllViews();
        ruleCount.setText(activity.getString(R.string.tt_typing_rules_count, rules.size(), TypingOptions.MAX_RULES));
        addRule.setEnabled(rules.size() < TypingOptions.MAX_RULES);
        addRule.setAlpha(addRule.isEnabled() ? 1f : 0.45f);
        if (rules.isEmpty()) {
            ruleList.addView(note(activity.getString(R.string.tt_typing_rules_empty)), params(0, 0, 0, 8));
            return;
        }
        for (Map.Entry<String, String> rule : rules.entrySet()) {
            ruleList.addView(ruleRow(rule.getKey(), rule.getValue()), params(0, 0, 0, 0));
        }
    }

    private View ruleRow(String from, String to) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        TextView pair = text(activity.getString(R.string.tt_typing_rule_item, from, to), 17, ink, true);
        pair.setContentDescription(activity.getString(R.string.tt_typing_rule_desc, from, to));
        row.addView(pair, new LinearLayout.LayoutParams(0, WRAP, 1));
        Button edit = button(R.string.tt_typing_edit, accent);
        edit.setId(R.id.tt_rule_edit_button);
        edit.setContentDescription(activity.getString(R.string.tt_typing_edit_rule, from));
        edit.setOnClickListener(v -> showRuleDialog(from));
        row.addView(edit);
        Button delete = button(R.string.tt_typing_delete, muted);
        delete.setId(R.id.tt_rule_delete_button);
        delete.setContentDescription(activity.getString(R.string.tt_typing_delete_rule, from));
        delete.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.tt_typing_delete_confirm,
                        activity.getString(R.string.tt_typing_rule_item, from, to)))
                .setPositiveButton(R.string.tt_typing_delete, (d, w) -> {
                    TypingOptions.Result result = TypingOptions.removeRule(activity, from);
                    refresh();
                    if (result.ok()) Toast.makeText(activity, R.string.tt_typing_deleted, Toast.LENGTH_SHORT).show();
                }).setNegativeButton(android.R.string.cancel, null).show());
        row.addView(delete);
        return row;
    }

    /** Opens the add dialog, or the edit dialog when {@code editing} names an existing rule. */
    private void showRuleDialog(String editing) {
        String current = editing == null ? null : TypingOptions.rules(activity).get(editing);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(8), dp(24), 0);
        EditText from = field(R.id.tt_rule_from_field, R.string.tt_typing_from_hint, editing);
        EditText to = field(R.id.tt_rule_to_field, R.string.tt_typing_to_hint, current);
        form.addView(from, new LinearLayout.LayoutParams(MATCH, WRAP));
        form.addView(to, new LinearLayout.LayoutParams(MATCH, WRAP));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(editing == null ? R.string.tt_typing_dialog_add : R.string.tt_typing_dialog_edit)
                .setView(form)
                .setPositiveButton(R.string.tt_typing_save, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            TypingOptions.Result result = editing == null
                    ? TypingOptions.addRule(activity, from.getText().toString(), to.getText().toString())
                    : TypingOptions.editRule(activity, editing, from.getText().toString(), to.getText().toString());
            if (result.ok()) {
                dialog.dismiss();
                refresh();
                Toast.makeText(activity, R.string.tt_typing_saved, Toast.LENGTH_SHORT).show();
            } else {
                showError(result, from, to);
            }
        });
    }

    private void showError(TypingOptions.Result result, EditText from, EditText to) {
        EditText target = result == TypingOptions.Result.EMPTY && from.getText().toString().trim().length() > 0
                ? to : from;
        String message;
        switch (result) {
            case EMPTY: message = activity.getString(R.string.tt_typing_err_empty); break;
            case SAME: message = activity.getString(R.string.tt_typing_err_same); break;
            case TOO_LONG: message = activity.getString(R.string.tt_typing_err_long, TypingOptions.MAX_LENGTH); break;
            case SPACE: message = activity.getString(R.string.tt_typing_err_space); break;
            case JAMO_ONLY: message = activity.getString(R.string.tt_typing_err_jamo); break;
            case CONTROL: message = activity.getString(R.string.tt_typing_err_control); break;
            case TOO_MANY: message = activity.getString(R.string.tt_typing_err_many, TypingOptions.MAX_RULES); break;
            default: message = activity.getString(R.string.tt_typing_err_missing); break;
        }
        target.setError(message);
        target.requestFocus();
    }

    private EditText field(int id, int hint, String value) {
        EditText field = new EditText(activity);
        field.setId(id);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(TypingOptions.MAX_LENGTH * 2)});
        field.setTextSize(18);
        field.setTextColor(ink);
        field.setHintTextColor(muted);
        field.setMinimumHeight(dp(48));
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (value != null) {
            field.setText(value);
            field.setSelection(value.length());
        }
        return field;
    }

    private LinearLayout group(LinearLayout page, int title) {
        TextView heading = text(activity.getString(title), 18, ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        page.addView(heading, params(22, 0, 0, 0));
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(round(surface, 14, border, 1));
        group.setPadding(dp(14), dp(5), dp(14), dp(5));
        page.addView(group, params(8, 0, 0, 0));
        return group;
    }

    private Switch toggle(LinearLayout group, int id, int label, int icon, boolean checked,
                          CompoundButton.OnCheckedChangeListener listener) {
        Switch toggle = new Switch(activity);
        toggle.setId(id);
        toggle.setText(label);
        toggle.setTextSize(16);
        toggle.setTextColor(ink);
        toggle.setMinimumHeight(dp(56));
        toggle.setCompoundDrawablePadding(dp(12));
        toggle.setCompoundDrawablesRelativeWithIntrinsicBounds(activity.getDrawable(icon), null, null, null);
        toggle.setCompoundDrawableTintList(ColorStateList.valueOf(accent));
        toggle.setSwitchPadding(dp(8));
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        group.addView(toggle, params(0, 0, 0, 0));
        return toggle;
    }

    private Button button(int label, int color) {
        Button button = new Button(activity);
        button.setText(label);
        button.setTextSize(14);
        button.setTextColor(color);
        button.setAllCaps(false);
        button.setLetterSpacing(0f);
        button.setMinimumWidth(dp(48));
        button.setMinimumHeight(dp(48));
        button.setStateListAnimator(null);
        button.setPadding(dp(12), dp(4), dp(12), dp(4));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x556e60a0),
                round(Color.TRANSPARENT, 9, 0, 0), round(Color.WHITE, 9, 0, 0)));
        return button;
    }

    private TextView note(String message) {
        return text(message, 13, muted, false);
    }

    private TextView text(String message, int sp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(message);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private void divider(LinearLayout parent) {
        View line = new View(activity);
        line.setBackgroundColor(border);
        parent.addView(line, new LinearLayout.LayoutParams(MATCH, dp(1)));
    }

    private GradientDrawable round(int fill, int radius, int outline, int width) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radius));
        d.setColor(fill);
        if (width > 0) d.setStroke(dp(width), outline);
        return d;
    }

    private LinearLayout.LayoutParams params(int top, int start, int end, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(top);
        p.bottomMargin = dp(bottom);
        p.setMarginStart(dp(start));
        p.setMarginEnd(dp(end));
        return p;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
