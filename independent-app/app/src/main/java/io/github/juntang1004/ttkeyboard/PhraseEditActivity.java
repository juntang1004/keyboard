package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Edits the page's slots without reading the host application's editor. */
public final class PhraseEditActivity extends Activity {
    private int paper, surface, ink, hint, line, lavender, accent, onAccent;

    static void open(Context context, int page) {
        context.startActivity(new Intent(context, PhraseEditActivity.class).putExtra("page", page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override protected void onCreate(Bundle saved) {
        boolean dark = KeyboardOptions.isDark(this);
        boolean contrast = KeyboardOptions.highContrast(this);
        setTheme(dark ? R.style.TTSettingsDark : R.style.TTSettingsLight);
        super.onCreate(saved);
        palette(dark, contrast);
        getWindow().setStatusBarColor(paper);
        getWindow().setNavigationBarColor(paper);
        getWindow().getDecorView().setSystemUiVisibility(dark || contrast ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        int page = ToolPhrases.validPage(getIntent().getIntExtra("page", 0));
        int first = page * ToolPhrases.SLOTS_PER_PAGE;
        List<String> phrases = ToolPhrases.load(this);
        int count = page == ToolPhrases.PAGES - 1
                ? Math.max(ToolPhrases.SLOTS_PER_PAGE, phrases.size() - first) : ToolPhrases.SLOTS_PER_PAGE;
        ArrayList<EditText> inputs = new ArrayList<>(count);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(paper);
        root.setFocusableInTouchMode(true);
        TextView title = label(getString(R.string.tt_phrase_editor_page, page + 1), 25, ink);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        title.setPadding(dp(20), dp(20), dp(20), dp(14));
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(true);
        scroll.setPadding(dp(16), 0, dp(16), dp(8));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < count; i++) {
            int slot = first + i;
            EditText field = new EditText(this);
            field.setId(0x02010000 + slot);
            field.setHint(R.string.tt_phrase_input_hint);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            field.setText(slot < phrases.size() ? phrases.get(slot) : "");
            field.setTextColor(ink);
            field.setHintTextColor(hint);
            field.setTextSize(16);
            field.setMaxLines(4);
            field.setMinHeight(dp(40));
            field.setGravity(Gravity.TOP | Gravity.START);
            field.setBackground(null);
            field.setPadding(dp(8), dp(9), 0, dp(9));
            field.setTag("phrase-editor-slot-" + slot);
            field.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);

            LinearLayout card = new LinearLayout(this);
            card.setGravity(Gravity.TOP | Gravity.START);
            card.setPadding(dp(12), dp(8), dp(14), dp(8));
            card.setBackground(shape(surface, 16, line));
            TextView index = label(Integer.toString(slot + 1), 13, accent);
            index.setContentDescription(getString(R.string.tt_phrase_slot, slot + 1));
            index.setLabelFor(field.getId());
            index.setGravity(Gravity.CENTER);
            index.setMinWidth(dp(32));
            index.setPadding(dp(6), 0, dp(6), 0);
            index.setBackground(shape(lavender, 10, 0));
            LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(-2, dp(32));
            badge.topMargin = dp(4);
            card.addView(index, badge);
            card.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
            cardParams.bottomMargin = dp(8);
            list.addView(card, cardParams);
            inputs.add(field);
        }
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setBackgroundColor(paper);
        controls.setPadding(dp(16), dp(8), dp(16), dp(14));
        LinearLayout.LayoutParams cancelSize = new LinearLayout.LayoutParams(0, dp(48), 1);
        cancelSize.setMarginEnd(dp(8));
        controls.addView(action("취소", false, this::finish), cancelSize);
        controls.addView(action("저장", true, () -> {
            List<String> values = new ArrayList<>(inputs.size());
            for (EditText field : inputs) values.add(field.getText().toString());
            ToolPhrases.savePage(this, page, values);
            finish();
        }), new LinearLayout.LayoutParams(0, dp(48), 1.6f));
        root.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        if (saved == null) root.requestFocus();
    }

    private void palette(boolean dark, boolean contrast) {
        paper = contrast ? Color.BLACK : dark ? 0xff191720 : 0xfff8f7fb;
        surface = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        ink = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        hint = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff6c6578;
        line = contrast ? Color.WHITE : dark ? 0xff3a3545 : 0xffe9e6ef;
        lavender = contrast ? 0xff222222 : dark ? 0xff342d45 : 0xffefebfa;
        accent = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        onAccent = dark || contrast ? 0xff1d1530 : Color.WHITE;
    }

    private Button action(String text, boolean primary, Runnable click) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(15);
        button.setAllCaps(false);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? onAccent : accent);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33000000),
                shape(primary ? accent : lavender, 14, 0), null));
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private TextView label(String text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    private GradientDrawable shape(int color, int corner, int border) {
        GradientDrawable face = new GradientDrawable();
        face.setColor(color);
        face.setCornerRadius(dp(corner));
        if (border != 0) face.setStroke(dp(1), border);
        return face;
    }

    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
}
