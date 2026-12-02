package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * The "지우기" and "커서 이동" cards of DOROK 4.3.1 SettingsUi.pageLayout() (lines 888-898),
 * with the SettingsUi primitives they use (card, divider, switchRow, toggle, slider, sliderF,
 * tv, mlp, round, ripple) and its palette. Values go to KeyGestureOptions (same keys as
 * DOROK's thock_ext: fast_delete, key_cursor, cursor_speed10) instead of SettingsUi.ext().
 */
final class KeyGestureSettings {
    private final Activity a;
    private final boolean dark;
    private final int ACCENT, card, text, sub, line;

    private KeyGestureSettings(Activity activity, boolean dark) {
        a = activity;
        this.dark = dark;
        boolean contrast = KeyboardOptions.highContrast(a);
        ACCENT = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        card = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        text = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        sub = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff605b6c;
        line = contrast ? Color.WHITE : dark ? 0xff3a3545 : 0xffe9e6ef;
    }

    /** Adds the Korean input, delete and cursor cards from DOROK's layout settings. */
    static void addTo(Activity activity, LinearLayout b, boolean dark) {
        new KeyGestureSettings(activity, dark).build(b);
    }

    private void build(LinearLayout b) {
        LinearLayout rejoin = card(b, "한글 입력");
        switchRow(rejoin, "앞글자 이어쓰기", "커서를 다시 놓은 자리에서 앞 한글에 자모를 이어 붙여요",
                KeyboardOptions.resumeHangul(a), on -> KeyboardOptions.setResumeHangul(a, on));
        divider(rejoin);
        switchRow(rejoin, "완성 한글 자모 단위로 지우기", "켜면 ‘교 → ㄱ’처럼 지워요. 끄면 완성된 글자는 한 번에 지워요",
                KeyboardOptions.deleteCommittedJamo(a), on -> KeyboardOptions.setDeleteCommittedJamo(a, on));
        LinearLayout del = card(b, "지우기");
        switchRow(del, "빠른 지우기", "길게 누르면 글자 → 단어 → 전체 순으로 지워요", KeyGestureOptions.fastDelete(a),
                on -> KeyGestureOptions.setFastDelete(a, on));

        LinearLayout cm = card(b, "커서 이동");
        switchRow(cm, "자판 위에서 밀어 커서 이동", "자판을 상하좌우로 밀어 커서를 움직여요",
                KeyGestureOptions.keyCursor(a), on -> KeyGestureOptions.setKeyCursor(a, on));
        divider(cm);
        sliderF(cm, "커서 이동 속도", 1, 20, KeyGestureOptions.cursorSpeed10(a), KeyGestureOptions::speedLabel,
                v -> KeyGestureOptions.setCursorSpeed10(a, v));
        cm.addView(tv("밀어 움직인 거리만큼 이동해요. 낮추면 느리게, 올리면 빠르게 움직여요.", 13, sub, false), mlp(-1, -2, 14, 0, 14, 10));
    }

    // ------------------------------------------------------------------ SettingsUi primitives
    interface Bool { void set(boolean b); }
    interface IntSet { void set(int v); }
    interface Fmt { String f(int v); }

    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()); }

    private GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(r));
        return d;
    }

    private void ripple(View v, android.graphics.drawable.Drawable base, float r) {
        int rc = dark ? Color.parseColor("#33FFFFFF") : Color.parseColor("#1A000000");
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(rc), base, round(Color.BLACK, r)));
        v.setClickable(true);
    }

    private TextView tv(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private LinearLayout col() { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(a); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }

    private LinearLayout.LayoutParams mlp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private LinearLayout card(LinearLayout parent, String label) {
        if (label != null) {
            TextView l = tv(label, 13, sub, true);
            parent.addView(l, mlp(-1, -2, 8, 22, 8, 8));
        }
        LinearLayout c = col();
        c.setBackground(round(card, 22));
        c.setPadding(dp(6), dp(6), dp(6), dp(6));
        parent.addView(c, mlp(-1, -2, 0, label == null ? 18 : 0, 0, 0));
        return c;
    }

    private void divider(LinearLayout c) {
        View v = new View(a);
        v.setBackgroundColor(line);
        c.addView(v, mlp(-1, 1, 16, 0, 16, 0));
    }

    private Switch toggle(boolean on) {
        Switch s = new Switch(a);
        s.setChecked(on);
        // Own drawables: the platform track is drawn semi-transparent, which made "on" look washed out.
        android.graphics.drawable.StateListDrawable track = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on_ = round(ACCENT, 14);
        on_.setSize(dp(46), dp(28));
        GradientDrawable off_ = round(Color.parseColor(dark ? "#4D4547" : "#D9D1CF"), 14);
        off_.setSize(dp(46), dp(28));
        track.addState(new int[]{android.R.attr.state_checked}, on_);
        track.addState(new int[0], off_);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(3), Color.TRANSPARENT);
        thumb.setSize(dp(28), dp(28));
        s.setTrackDrawable(track);
        s.setThumbDrawable(thumb);
        s.setTrackTintList(null);
        s.setThumbTintList(null);
        s.setSwitchMinWidth(dp(46));
        s.setBackground(null);
        return s;
    }

    private Switch switchRow(LinearLayout c, String title, String desc, boolean on, Bool onChange) {
        LinearLayout r = row();
        int pv = 14;
        r.setPadding(dp(14), dp(pv), dp(10), dp(pv));
        ripple(r, round(Color.TRANSPARENT, 18), 18);
        LinearLayout t = col();
        t.addView(tv(title, 16, text, true));
        if (desc != null) t.addView(tv(desc, 13, sub, false), mlp(-1, -2, 0, 3, 0, 0));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch s = toggle(on);
        s.setContentDescription(title);
        r.addView(s, mlp(-2, -2, 12, 0, 0, 0));
        s.setOnCheckedChangeListener((b, v) -> onChange.set(v));
        r.setOnClickListener(v -> s.toggle());
        c.addView(r);
        return s;
    }

    private SeekBar slider(LinearLayout c, String title, int min, int max, int value, String unit, IntSet onChange, Runnable onDone) {
        LinearLayout box = col();
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout head = row();
        head.addView(tv(title, 15, text, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = tv(value + unit, 15, ACCENT, true);
        head.addView(val);
        box.addView(head);
        SeekBar sb = new SeekBar(a);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        // own round thumb: the system one is clipped to the track at 0 / max on some phones
        GradientDrawable th = new GradientDrawable();
        th.setShape(GradientDrawable.OVAL);
        th.setColor(ACCENT);
        th.setSize(dp(22), dp(22));
        sb.setThumb(th);
        sb.setThumbOffset(dp(11));
        sb.setSplitTrack(false);
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(Color.parseColor(dark ? "#3D3638" : "#E2DAD8")));
        sb.setPadding(dp(14), dp(10), dp(14), dp(6));   // room for the thumb at 0 and max
        sb.setContentDescription(title);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) { val.setText((p + min) + unit); onChange.set(p + min); } }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { if (onDone != null) onDone.run(); }
        });
        box.addView(sb, mlp(-1, -2, -12, 4, -12, 0));
        // the bar reaches into the box padding: don't clip the thumb there
        box.setClipToPadding(false);
        box.setClipChildren(false);
        c.setClipToPadding(false);
        c.setClipChildren(false);
        c.addView(box);
        return sb;
    }

    /** Slider whose value is shown through {@code fmt} (e.g. 10 -> "1.0배"). */
    private SeekBar sliderF(LinearLayout c, String title, int min, int max, int value, Fmt fmt, IntSet onChange) {
        SeekBar sb = slider(c, title, min, max, value, "", onChange, null);
        LinearLayout box = (LinearLayout) sb.getParent();
        TextView val = (TextView) ((LinearLayout) box.getChildAt(0)).getChildAt(1);
        val.setText(fmt.f(value));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) { val.setText(fmt.f(p + min)); onChange.set(p + min); } }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {}
        });
        return sb;
    }
}
