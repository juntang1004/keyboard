package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class TypingSettings {
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private final Activity activity;
    private final int surface, ink, muted, accent, border;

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

    void addTo(LinearLayout page) {
        LinearLayout entries = group(page, R.string.tt_typing_title);
        entry(entries, R.id.tt_correction_entry, R.drawable.ic_suggestion, R.string.tt_correct_title,
                activity.getString(R.string.tt_correct_entry_body), () -> activity.startActivity(SettingsUi.intent(activity, "typo")));
        divider(entries);
        entry(entries, R.id.tt_touch_calibrate_button, R.drawable.ic_touch, R.string.tt_touch_entry_title,
                activity.getString(R.string.tt_touch_entry_body),
                () -> activity.startActivity(SettingsUi.intent(activity, "calib")));
    }

    private LinearLayout group(LinearLayout page, int title) {
        TextView heading = text(activity.getString(title), 18, ink, true);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        page.addView(heading, params(22, 0, 0, 0));
        return card(page);
    }

    private LinearLayout card(LinearLayout page) {
        LinearLayout group = new LinearLayout(activity);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackground(round(surface, 14, border, 1));
        group.setPadding(dp(14), dp(5), dp(14), dp(5));
        page.addView(group, params(8, 0, 0, 0));
        return group;
    }

    private TextView entry(LinearLayout group, int id, int icon, int label, String detail, Runnable clicked) {
        return entry(group, id, icon, activity.getString(label), detail, clicked);
    }

    private TextView entry(LinearLayout group, int id, int icon, String label, String detail, Runnable clicked) {
        LinearLayout row = new LinearLayout(activity);
        row.setId(id);
        row.setMinimumHeight(dp(66));
        row.setPadding(0, dp(7), 0, dp(7));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setOnClickListener(v -> clicked.run());
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40776bb3), null, round(Color.WHITE, 8, 0, 0)));
        ImageView mark = new ImageView(activity);
        mark.setImageResource(icon);
        mark.setImageTintList(ColorStateList.valueOf(accent));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark, new LinearLayout.LayoutParams(dp(24), dp(24)));
        LinearLayout textBlock = new LinearLayout(activity);
        textBlock.setOrientation(LinearLayout.VERTICAL);
        textBlock.setPadding(dp(12), 0, dp(4), 0);
        TextView title = text(label, 16, ink, true);
        textBlock.addView(title);
        TextView description = note(detail);
        textBlock.addView(description, params(2, 0, 0, 0));
        row.addView(textBlock, new LinearLayout.LayoutParams(0, WRAP, 1));
        ImageView next = new ImageView(activity);
        next.setImageResource(R.drawable.ic_next);
        next.setColorFilter(muted);
        next.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(next, new LinearLayout.LayoutParams(dp(18), dp(18)));
        group.addView(row, params(0, 0, 0, 0));
        return description;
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
