package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Saved-phrase layout and shared toolbar styling. */
final class ToolPanels {
    /** Ext colour fields, mapped from the ㅠㅜ keyboard palette. */
    static final class Palette {
        final int bg, key, special, text, pressed, accent, fill;
        Palette(int bg, int key, int special, int text, int pressed, int accent, int fill) {
            this.bg = bg; this.key = key; this.special = special; this.text = text; this.pressed = pressed;
            this.accent = accent; this.fill = fill;
        }
    }

    interface Host {
        /** Finishes composition and returns the editor (Ext.finishComposing + getCurrentInputConnection). */
        InputConnection connection();
        /** Ext.hidePanels() + updateToolbar(). */
        void closeTools();
        void tick(View v);
    }

    private final Context c;
    private final Palette p;
    private final Host host;

    ToolPanels(Context context, Palette palette, Host host) {
        c = context;
        p = palette;
        this.host = host;
    }

    // Ext.dp truncates fractional pixels for the toolbar and its panels.
    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    GradientDrawable shape(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(6));
        return d;
    }

    StateListDrawable bg(int normal) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(p.pressed));
        sl.addState(new int[]{android.R.attr.state_selected}, shape(p.accent));
        sl.addState(new int[0], shape(normal));
        return sl;
    }

    /** Ext.toolBg: selected = tool fill. */
    StateListDrawable toolBg(int normal) {
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, shape(p.pressed));
        sl.addState(new int[]{android.R.attr.state_selected}, shape(p.fill));
        sl.addState(new int[0], shape(normal));
        return sl;
    }

    static void noFocus(View v) {
        v.setFocusable(false);
        v.setFocusableInTouchMode(false);
        v.setDefaultFocusHighlightEnabled(false);
    }

    TextView btn(String label, float sp, int color, Runnable onTap) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(p.text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setBackground(bg(color));
        t.setSingleLine(true);
        t.setClickable(true);
        noFocus(t);
        t.setSoundEffectsEnabled(false);
        t.setOnClickListener(v -> { host.tick(v); onTap.run(); });
        return t;
    }

    LinearLayout.LayoutParams cell(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, w);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    View buildPhrasePanel() {
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(p.bg);
        panel.setClickable(true);
        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        panel.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout bottom = row();
        LinearLayout[] pageGroups = {row(), row()};
        for (LinearLayout group : pageGroups) bottom.addView(group, cell(1));
        TextView[] tabs = new TextView[ToolPhrases.PAGES];
        int[] page = {ToolPhrases.lastPage(c)};
        Runnable refresh = () -> {
            showPhrasePage(grid, page[0]);
            for (int i = 0; i < tabs.length; i++) tabs[i].setSelected(i == page[0]);
        };
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            TextView tab = btn(Integer.toString(i + 1), 14, p.special, () -> {
                page[0] = index;
                ToolPhrases.setLastPage(c, index);
                refresh.run();
            });
            tab.setContentDescription(c.getString(R.string.tt_phrase_page, i + 1));
            tab.setBackground(toolBg(p.special));
            tab.setSingleLine(false);
            tab.setMaxLines(1);
            tabs[i] = tab;
            LinearLayout.LayoutParams tabCell = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % 2 == 0) tabCell.rightMargin = dp(3);
            else tabCell.leftMargin = dp(3);
            pageGroups[i / 2].addView(tab, tabCell);
        }
        TextView edit = btn(c.getString(R.string.tt_phrase_edit), 14, p.special,
                () -> PhraseEditActivity.open(c, page[0]));
        edit.setSingleLine(false);
        edit.setMaxLines(1);
        bottom.addView(edit, cell(1));
        panel.addView(bottom, new LinearLayout.LayoutParams(-1, dp(38)));
        refresh.run();
        return panel;
    }

    private void showPhrasePage(LinearLayout grid, int page) {
        grid.removeAllViews();
        List<String> phrases = ToolPhrases.load(c);
        for (int r = 0; r < 3; r++) {
            LinearLayout line = row();
            for (int k = 0; k < 3; k++) {
                int slot = page * ToolPhrases.SLOTS_PER_PAGE + r * 3 + k;
                String text = slot < phrases.size() ? phrases.get(slot) : "";
                View tile;
                if (text.trim().isEmpty()) {
                    tile = new View(c);
                    tile.setBackground(shape(p.special));
                    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                } else {
                    TextView label = btn(text, 14, p.key, () -> {
                        InputConnection input = host.connection();
                        host.closeTools();
                        if (input != null) input.commitText(text, 1);
                    });
                    label.setSingleLine(false);
                    label.setMaxLines(3);
                    label.setEllipsize(TextUtils.TruncateAt.END);
                    label.setPadding(dp(7), dp(2), dp(7), dp(2));
                    tile = label;
                }
                tile.setTag("phrase-slot-" + slot);
                line.addView(tile, cell(1));
            }
            grid.addView(line, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
    }

    /** Ext.deepNoFocus. */
    static void deepNoFocus(View v) {
        if (v == null) return;
        noFocus(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            g.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            for (int i = 0; i < g.getChildCount(); i++) deepNoFocus(g.getChildAt(i));
        }
    }
}
