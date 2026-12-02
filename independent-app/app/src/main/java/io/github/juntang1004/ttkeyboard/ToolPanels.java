package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Keyboard editing and saved-phrase tools. */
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
        /** Ext call(mDoBackspace): the keyboard's own delete path. */
        void backspace();
        /** Ext.hidePanels() + updateToolbar(). */
        void closeTools();
        void tick(View v);
    }

    private static final Handler H = new Handler(Looper.getMainLooper());
    private final Context c;
    private final Palette p;
    private final Host host;
    private final ToolCursor cursor;
    private TextView selectBtn;
    private final java.util.ArrayList<Runnable> loops = new java.util.ArrayList<>();

    ToolPanels(Context context, Palette palette, Host host, ToolCursor cursor) {
        c = context;
        p = palette;
        this.host = host;
        this.cursor = cursor;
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

    /** Button that auto-repeats while held (arrows, backspace): fires on down, then after 400 ms every 45 ms. */
    TextView repeatBtn(String label, float sp, int color, Runnable action) {
        TextView t = btn(label, sp, color, () -> {});
        t.setOnClickListener(v -> { host.tick(v); action.run(); }); // accessibility click only
        holdRepeat(t, action);
        return t;
    }

    /** Ext.repeatBtn / Ext.iconBtn(repeat=true) touch handling. */
    void holdRepeat(View t, Runnable action) {
        final Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (!t.isPressed() || !t.isAttachedToWindow()) return;
            action.run();
            H.postDelayed(loop[0], 45);
        };
        t.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    host.tick(v);
                    action.run();
                    if (!loops.contains(loop[0])) loops.add(loop[0]);
                    H.postDelayed(loop[0], 400);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    H.removeCallbacks(loop[0]);
                    loops.remove(loop[0]);
                    return true;
            }
            return true;
        });
    }

    /** Stops every held repeat started by these tools (field change, lifecycle). */
    void cancelRepeats() {
        for (Runnable r : loops) H.removeCallbacks(r);
        loops.clear();
    }

    LinearLayout.LayoutParams cell(float w) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, w);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private LinearLayout.LayoutParams fixed(int wDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), -1);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        return lp;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    /** Ext.ctx(id). */
    private void ctx(int id) {
        ToolCursor.context(host.connection(), id);
    }

    void arrow(int code) {
        cursor.arrow(host.connection(), code);
    }

    // ---------------------------------------------------------------- edit panel
    View buildEditPanel() {
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(p.bg);
        panel.setClickable(true);

        LinearLayout r1 = row();
        r1.addView(btn("전체선택", 14, p.special, () -> ctx(android.R.id.selectAll)), cell(1));
        r1.addView(described(repeatBtn("▲", 18, p.key, () -> arrow(KeyEvent.KEYCODE_DPAD_UP)), "커서 위로"), cell(1));
        r1.addView(btn("복사", 14, p.special, () -> { ctx(android.R.id.copy); setSelectMode(false); }), cell(1));
        r1.addView(described(repeatBtn("⌫", 18, p.special, host::backspace), "지우기"), cell(1));

        LinearLayout r2 = row();
        r2.addView(described(repeatBtn("◀", 18, p.key, () -> arrow(KeyEvent.KEYCODE_DPAD_LEFT)), "커서 왼쪽으로"), cell(1));
        selectBtn = btn("선택", 14, p.special, () -> setSelectMode(!cursor.selectMode()));
        selectBtn.setBackground(toolBg(p.special));
        r2.addView(selectBtn, cell(1));
        r2.addView(described(repeatBtn("▶", 18, p.key, () -> arrow(KeyEvent.KEYCODE_DPAD_RIGHT)), "커서 오른쪽으로"), cell(1));
        r2.addView(btn("붙여넣기", 14, p.special, () -> { ctx(android.R.id.paste); setSelectMode(false); }), cell(1));

        LinearLayout r3 = row();
        r3.addView(btn("처음", 14, p.special, () -> arrow(KeyEvent.KEYCODE_MOVE_HOME)), cell(1));
        r3.addView(described(repeatBtn("▼", 18, p.key, () -> arrow(KeyEvent.KEYCODE_DPAD_DOWN)), "커서 아래로"), cell(1));
        r3.addView(btn("끝", 14, p.special, () -> arrow(KeyEvent.KEYCODE_MOVE_END)), cell(1));
        r3.addView(btn("잘라내기", 14, p.special, () -> { ctx(android.R.id.cut); setSelectMode(false); }), cell(1));

        for (LinearLayout r : new LinearLayout[]{r1, r2, r3}) panel.addView(r, new LinearLayout.LayoutParams(-1, 0, 1f));
        return panel;
    }

    private static View described(View v, String description) {
        v.setContentDescription(description);
        return v;
    }

    void setSelectMode(boolean on) {
        cursor.setSelectMode(on);
        if (selectBtn != null) {
            selectBtn.setSelected(on);
            selectBtn.setContentDescription(on ? "선택 켜짐" : "선택");
        }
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
