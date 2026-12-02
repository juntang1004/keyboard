package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Port of DOROK 4.3.1 SettingsUi.java (user's code): scaffold, row primitives and the pages
 * typo / typo_learned / typo_rules / spell / calib / calib_train / calib_result / calib_detail / clip,
 * plus the "툴바 버튼" card of pageLayout as route "toolbar".
 *
 * Adapters only: package, 0.4 colour palette instead of the burgundy theme, app drawables instead of
 * LineIcon, data reads/writes through this app's stores (TypingOptions, LearnedTypos, SpellBook,
 * ImageClipboardSettings/AutoScreenshots/MixedClips, Calib "tt_calib"), and an Activity host
 * (CorrectionSettingsActivity / TouchCalibrationActivity) instead of MainActivity's home page.
 */
public final class SettingsUi {
    private final Activity a;
    private final boolean dark;

    private final int ACCENT, ON_ACCENT;
    private final int bg, card, text, sub, line, soft, chip;
    private final boolean contrast;

    private final FrameLayout root;
    private final String rootPage;
    private final List<String> stack = new ArrayList<>();
    private Object backCallback;

    // ------------------------------------------------------------------ entry
    static final String EXTRA_PAGE = "dorok_page";
    static final String TOOLBAR_FILE = "keyboard_toolbar";

    /** Activity that hosts a route: calib* -> TouchCalibrationActivity, everything else -> CorrectionSettingsActivity. */
    public static Intent intent(Context c, String page) {
        Class<?> host = page != null && page.startsWith("calib") ? TouchCalibrationActivity.class : CorrectionSettingsActivity.class;
        return new Intent(c, host).putExtra(EXTRA_PAGE, page);
    }

    /** Builds the page tree into the activity. */
    static SettingsUi attach(Activity act, String rootPage, Bundle saved) {
        SettingsUi ui;
        try {
            ui = new SettingsUi(act, rootPage, saved);
            act.setContentView(ui.root);
        } catch (Throwable t) {
            android.util.Log.e("TTSettings", "build", t);
            TextView tv = new TextView(act);
            tv.setText("설정 화면 오류: " + t);
            act.setContentView(tv);
            return null;
        }
        return ui;
    }

    private SettingsUi(Activity act, String rootPage, Bundle saved) {
        a = act;
        this.rootPage = rootPage == null ? "typo" : rootPage;
        dark = KeyboardOptions.isDark(act);
        contrast = KeyboardOptions.highContrast(act);
        // TT palette (same values as the 0.4 settings) in place of DOROK's burgundy/cream
        ACCENT = contrast ? 0xffffe184 : dark ? 0xffc4b8ff : 0xff5342be;
        ON_ACCENT = contrast || dark ? 0xff1d1530 : Color.WHITE;
        bg = contrast ? Color.BLACK : dark ? 0xff191720 : 0xfff8f7fb;
        card = contrast ? Color.BLACK : dark ? 0xff26232f : Color.WHITE;
        text = contrast ? Color.WHITE : dark ? 0xfff4f0fb : 0xff24202f;
        sub = contrast ? Color.WHITE : dark ? 0xffc7c1d2 : 0xff605b6c;
        line = contrast ? Color.WHITE : dark ? 0xff3a3545 : 0xffe9e6ef;
        soft = contrast ? 0xff2a2a2a : dark ? 0xff342d45 : 0xffefebfa;
        chip = contrast ? 0xff333333 : dark ? 0xff2f2a3b : 0xffeceaf3;

        if (saved != null) {
            ArrayList<String> st = saved.getStringArrayList("dorok_stack");
            if (st != null) stack.addAll(st);
            trainIdx = saved.getInt("dorok_train", 0);
            calibSel = saved.getString("dorok_sel");
            ruleSort = saved.getInt("rule_sort");
            personalRuleTab = saved.getBoolean("personal_rule_tab", true);
            spellSort = saved.getInt("spell_sort");
            spellOffOnly = saved.getBoolean("spell_off");
            spellCat = saved.getString("spell_category");
        }
        Object draft = a.getLastNonConfigurationInstance();
        if (draft instanceof String[]) {
            String[] d = (String[]) draft;
            draftFrom = d[0]; draftTo = d[1]; ruleQuery = d[2]; spellQuery = d[3]; learnQuery = d[4];
            recommendationQuery = d[5];
        }

        root = new FrameLayout(a);
        root.setBackgroundColor(bg);
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int top = in.getSystemWindowInsetTop(), bottom = in.getSystemWindowInsetBottom();
            v.setPadding(in.getSystemWindowInsetLeft(), top, in.getSystemWindowInsetRight(), bottom);
            return in.consumeSystemWindowInsets();
        });
        styleWindow();
        root.getViewTreeObserver().addOnWindowFocusChangeListener(f -> {
            if (!f) return;
            if ("clip".equals(current())) {
                AutoScreenshots.refresh(a);
                show("clip", false);
            }
        });
        show(current(), false);
        updateBack();
    }

    void save(Bundle out) {
        out.putStringArrayList("dorok_stack", new ArrayList<>(stack));
        out.putInt("dorok_train", trainIdx);
        out.putString("dorok_sel", calibSel);
        out.putInt("rule_sort", ruleSort);
        out.putBoolean("personal_rule_tab", personalRuleTab);
        out.putInt("spell_sort", spellSort);
        out.putBoolean("spell_off", spellOffOnly);
        out.putString("spell_category", spellCat);
    }

    String[] retainDraft() {
        return new String[]{draftFrom, draftTo, ruleQuery, spellQuery, learnQuery, recommendationQuery};
    }

    /** Host onResume: redraw the current page in place (permissions, counts changed elsewhere). */
    void resume() {
        String p = current();
        if (!"calib_train".equals(p) || !Calib.training) show(p, false);
    }

    /** Host onDestroy/onStop of the training page. */
    void stop() { Calib.stopTraining(a); }

    private void styleWindow() {
        try {
            if (a.getActionBar() != null) a.getActionBar().hide();
            Window w = a.getWindow();
            w.setStatusBarColor(bg);
            w.setNavigationBarColor(bg);
            int flags = w.getDecorView().getSystemUiVisibility();
            if (!dark && !contrast) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ navigation
    private String current() { return stack.isEmpty() ? rootPage : stack.get(stack.size() - 1); }

    private void open(String page) { stack.add(page); show(page, true); updateBack(); }

    /** Back: sub page -> previous page, root page -> close this settings screen (the app home is SettingsActivity). */
    boolean back() {
        if (stack.isEmpty()) { Calib.stopTraining(a); a.finish(); return true; }
        stack.remove(stack.size() - 1);
        show(current(), true);
        updateBack();
        return true;
    }

    private void updateBack() {
        if (Build.VERSION.SDK_INT < 33 || backCallback != null) return;
        try {
            android.window.OnBackInvokedCallback cb = this::back;
            a.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        } catch (Throwable ignored) {}
    }

    private void show(String page, boolean animate) {
        // In-place refresh (animate=false): keep scroll position, applied before the first frame is drawn.
        final int keepY = !animate && pageScroll != null && page.equals(current()) ? pageScroll.getScrollY() : 0;
        if (!"calib_train".equals(page)) Calib.stopTraining(a);   // 따라 쓰기 화면을 벗어나면 키보드를 바로 원래대로
        View v;
        switch (page) {
            case "typo_rules": v = pageTypoRules(); break;
            case "typo_learned": v = pageTypoLearned(); break;
            case "spell": v = pageSpell(); break;
            case "calib": v = pageCalib(); break;
            case "calib_train": v = pageCalibTrain(); break;
            case "calib_result": v = pageCalibResult(); break;
            case "calib_detail": v = pageCalibDetail(); break;
            case "clip": v = pageClip(); break;
            case "toolbar": v = pageToolbar(); break;
            default: v = pageTypo();
        }
        root.removeAllViews();
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        if (keepY > 0 && pageScroll != null) {
            final ScrollView sv = pageScroll;
            sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                public boolean onPreDraw() {
                    sv.getViewTreeObserver().removeOnPreDrawListener(this);
                    sv.scrollTo(0, keepY);
                    return true;
                }
            });
        }
        if (animate) { v.setAlpha(0f); v.setTranslationX(dp(16)); v.animate().alpha(1f).translationX(0).setDuration(160).start(); }
    }

    /** For tests: the route currently shown. */
    String currentPage() { return current(); }

    // ------------------------------------------------------------------ primitives
    private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()); }

    private GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(r));
        return d;
    }

    private GradientDrawable stroke(int fill, int strokeColor, float r, float w) {
        GradientDrawable d = round(fill, r);
        d.setStroke(dp(w), strokeColor);
        return d;
    }

    private void ripple(View v, android.graphics.drawable.Drawable base, float r) {
        int rc = dark || contrast ? Color.parseColor("#33FFFFFF") : Color.parseColor("#1A000000");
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

    /** Page scaffold: header (with back if sub page) + scrolling body. */
    private LinearLayout scaffold(String title, String subtitle, boolean sub_) {
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout body = col();
        body.setPadding(dp(18), dp(sub_ ? 6 : 28), dp(18), dp(32));
        sv.addView(body);
        if (sub_) {
            android.widget.ImageView b = icon(LineIcon.BACK, text, 10);
            ripple(b, round(Color.TRANSPARENT, 22), 22);
            b.setContentDescription("뒤로");
            b.setOnClickListener(v -> back());
            body.addView(b, mlp(dp(44), dp(44), -8, 0, 0, 4));
        }
        TextView h = tv(title, sub_ ? 26 : 30, text, true);
        if (Build.VERSION.SDK_INT >= 28) h.setAccessibilityHeading(true);
        body.addView(h, mlp(-1, -2, 4, 0, 4, 0));
        if (subtitle != null) body.addView(tv(subtitle, 14, sub, false), mlp(-1, -2, 4, 4, 4, 0));
        root.setTag(sv);
        pageScroll = sv;
        a.setTitle(title);
        return body;
    }

    private ScrollView pageScroll;

    /** 한 화면에 더 많이 넣는 페이지(오타 제안)에서만: 줄·카드 간격을 줄임 */
    private boolean compact;

    private LinearLayout card(LinearLayout parent, String label) {
        if (label != null) {
            TextView l = tv(label, 13, sub, true);
            parent.addView(l, mlp(-1, -2, 8, compact ? 12 : 22, 8, compact ? 5 : 8));
        }
        LinearLayout c = col();
        c.setBackground(contrast ? stroke(card, Color.WHITE, 22, 1) : round(card, 22));
        c.setPadding(dp(6), dp(6), dp(6), dp(6));
        parent.addView(c, mlp(-1, -2, 0, label == null ? 18 : 0, 0, 0));
        return c;
    }

    private void divider(LinearLayout c) {
        View v = new View(a);
        v.setBackgroundColor(line);
        c.addView(v, mlp(-1, 1, 16, 0, 16, 0));
    }

    /** DOROK LineIcon types -> this app's line drawables (icon palette adapter). */
    private static final class LineIcon {
        static final int BACK = R.drawable.ic_previous, CHEVRON = R.drawable.ic_next, PENCIL = R.drawable.ic_sketch,
                THEME = R.drawable.ic_theme, KEYBOARD = R.drawable.ic_keyboard, SWAP = R.drawable.ic_switch,
                CLIPBOARD = R.drawable.ic_clipboard, ROBOT = R.drawable.ic_robot, MESSAGE = R.drawable.ic_suggestion;
    }

    private android.widget.ImageView icon(int type, int color, float padDp) {
        android.widget.ImageView iv = new android.widget.ImageView(a);
        iv.setImageResource(type);
        iv.setImageTintList(ColorStateList.valueOf(color));
        iv.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        return iv;
    }

    private View iconBubble(int type) {
        android.widget.ImageView i = icon(type, ACCENT, 10);
        i.setBackground(round(soft, 14));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return i;
    }

    /** Menu row: icon, title, summary, chevron. */
    private View navRow(LinearLayout c, int iconType, String title, String summary, Runnable go) {
        LinearLayout r = row();
        int pv = compact ? 7 : 12;
        r.setPadding(dp(12), dp(pv), dp(12), dp(pv));
        ripple(r, round(Color.TRANSPARENT, 18), 18);
        r.addView(iconBubble(iconType), mlp(dp(compact ? 36 : 42), dp(compact ? 36 : 42), 0, 0, 14, 0));
        LinearLayout t = col();
        t.addView(tv(title, 16, text, true));
        if (summary != null && !summary.isEmpty()) {
            TextView s = tv(summary, 13, sub, false);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            t.addView(s, mlp(-1, -2, 0, 2, 0, 0));
        }
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.ImageView ch = icon(LineIcon.CHEVRON, sub, 0);
        ch.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(ch, mlp(dp(20), dp(20), 8, 0, 4, 0));
        r.setOnClickListener(v -> go.run());
        c.addView(r);
        return r;
    }

    private Switch toggle(boolean on) {
        Switch s = new Switch(a);
        s.setChecked(on);
        // Own drawables: the platform track is drawn semi-transparent, which made "on" look washed out.
        android.graphics.drawable.StateListDrawable track = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on_ = round(ACCENT, 14);
        on_.setSize(dp(46), dp(28));
        GradientDrawable off_ = round(contrast ? 0xff666666 : dark ? 0xff4d4857 : 0xffd9d5e0, 14);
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

    interface Bool { void set(boolean b); }

    private Switch switchRow(LinearLayout c, String title, String desc, boolean on, Bool onChange) {
        LinearLayout r = row();
        int pv = compact ? 9 : 14;
        r.setPadding(dp(14), dp(pv), dp(10), dp(pv));
        ripple(r, round(Color.TRANSPARENT, 18), 18);
        LinearLayout t = col();
        t.addView(tv(title, 16, text, true));
        if (desc != null) t.addView(tv(desc, 13, sub, false), mlp(-1, -2, 0, compact ? 1 : 3, 0, 0));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch s = toggle(on);
        s.setContentDescription(title);
        r.addView(s, mlp(-2, -2, 12, 0, 0, 0));
        s.setOnCheckedChangeListener((b, v) -> onChange.set(v));
        r.setOnClickListener(v -> s.toggle());
        c.addView(r);
        return s;
    }

    interface IntSet { void set(int v); }

    private SeekBar slider(LinearLayout c, String title, int min, int max, int value, String unit, IntSet onChange, Runnable onDone) {
        LinearLayout box = col();
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout head = row();
        head.addView(tv(title, 15, text, true), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = tv(value + unit, 15, ACCENT, true);
        head.addView(val);
        box.addView(head);
        SeekBar sb = new SeekBar(a);
        sb.setContentDescription(title);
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
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(contrast ? 0xff666666 : dark ? 0xff3d3848 : 0xffe2dee8));
        sb.setPadding(dp(14), dp(10), dp(14), dp(6));   // room for the thumb at 0 and max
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

    interface Fmt { String f(int v); }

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

    private void note(LinearLayout parent, String s) {
        parent.addView(tv(s, 12.5f, sub, false), mlp(-1, -2, 10, 10, 10, 0));
    }

    private TextView primaryBtn(String label, Runnable go) {
        TextView b = tv(label, 15, ON_ACCENT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        ripple(b, round(ACCENT, 16), 16);
        b.setOnClickListener(v -> go.run());
        return b;
    }

    private TextView ghostBtn(String label, int color, Runnable go) {
        TextView b = tv(label, 15, color, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        ripple(b, round(chip, 16), 16);
        b.setOnClickListener(v -> go.run());
        return b;
    }

    // ------------------------------------------------------------------ state helpers
    private boolean imeDefault() {
        String d = Settings.Secure.getString(a.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return d != null && d.startsWith(a.getPackageName() + "/");
    }

    private void pickIme() {
        InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.showInputMethodPicker();
    }

    // ---- toolbar buttons (DOROK pageLayout "툴바 버튼" card)
    private SharedPreferences tb() { return a.getSharedPreferences(TOOLBAR_FILE, Context.MODE_PRIVATE); }

    private View pageToolbar() {
        LinearLayout b = scaffold("툴바 버튼", null, true);
        LinearLayout tb = card(b, "툴바 버튼");
        sliderF(tb, "툴바 크기", 5, 10, tb().getInt("tb_scale10", 10), v -> (v / 10) + "." + (v % 10) + "배",
                v -> tb().edit().putInt("tb_scale10", v).apply());
        divider(tb);
        slider(tb, "툴바 아래 간격", 0, 30, tb().getInt("tb_gap", 0), "dp", v -> tb().edit().putInt("tb_gap", v).apply(), null);
        divider(tb);
        switchRow(tb, "편집", "방향키·전체선택·복사·붙여넣기 화면", tb().getBoolean("tb_edit", true), on -> tb().edit().putBoolean("tb_edit", on).apply());
        divider(tb);
        switchRow(tb, "문구", "저장한 문구 빠르게 넣기", tb().getBoolean("tb_msg", true), on -> tb().edit().putBoolean("tb_msg", on).apply());
        divider(tb);
        switchRow(tb, "클립보드", "복사한 글 기록", tb().getBoolean("tb_clip", true), on -> tb().edit().putBoolean("tb_clip", on).apply());
        divider(tb);
        switchRow(tb, "스케치", "키보드에 손으로 그린 그림을 클립보드에 복사해요", tb().getBoolean("tb_sketch", true), on -> tb().edit().putBoolean("tb_sketch", on).apply());
        divider(tb);
        switchRow(tb, "최근 복사 바로 붙여넣기", "클립보드 아이콘 옆에 방금 복사한 글 앞 5자를 보여주고, 누르면 바로 붙여넣어요", tb().getBoolean("tb_clipchip", true), on -> tb().edit().putBoolean("tb_clipchip", on).apply());
        divider(tb);
        switchRow(tb, "음성 입력", "마이크 버튼을 누르면 고르는 창 없이 바로 Google 음성 입력으로 바뀌어요", tb().getBoolean("tb_mic", true), on -> tb().edit().putBoolean("tb_mic", on).apply());
        divider(tb);
        switchRow(tb, "커서 이동 ◀ ▶", "툴바 오른쪽 좌우 이동 버튼", tb().getBoolean("tb_arrows", true), on -> tb().edit().putBoolean("tb_arrows", on).apply());
        divider(tb);
        switchRow(tb, "커서 이동 ▲ ▼", "툴바 오른쪽 위아래 이동 버튼 (좌우와 함께면 ◀ ▶ ▲ ▼ 순서)", tb().getBoolean("tb_updown", false), on -> tb().edit().putBoolean("tb_updown", on).apply());
        divider(tb);
        switchRow(tb, "설정", "툴바 맨 오른쪽 ⚙ 버튼으로 언제든 설정 열기", tb().getBoolean("tb_settings", true), on -> tb().edit().putBoolean("tb_settings", on).apply());
        note(b, "모두 끄면 툴바 줄이 사라져요. 바꾼 설정은 키보드를 다시 열면 적용돼요.");
        return (View) b.getParent();
    }

    // ---- clipboard
    private View pageClip() {
        LinearLayout b = scaffold("클립보드", null, true);
        LinearLayout c = card(b, null);
        switchRow(c, "클립보드 기록", "복사한 글·이미지와 새 스크린샷을 최근 30개까지 저장해요",
                ImageClipboardSettings.enabled(a), on -> {
                    ImageClipboardSettings.setCombined(a, on);     // prefs.setClipboard + includeNewScreenshots + requestIfNew
                    AutoScreenshots.refresh(a);
                    show("clip", false);
                });
        if (ImageClipboardSettings.enabled(a)) {
            if (!AutoScreenshots.hasPhotoAccess(a)) {
                divider(c);
                navRow(c, LineIcon.CLIPBOARD, "새 스크린샷을 위한 사진 접근", "권한 설정",
                        () -> AutoScreenshots.PermissionActivity.request(a));
            } else if (AutoScreenshots.previouslyDisabled(a)) {
                divider(c);
                navRow(c, LineIcon.CLIPBOARD, "이전에 제외한 스크린샷", "기록에 포함", () -> {
                    AutoScreenshots.includeNewScreenshots(a);
                    AutoScreenshots.refresh(a);
                    show("clip", false);
                });
            }
            note(b, "사진 전체 접근을 허용하면 새 스크린샷도 함께 보관해요. 갤러리에서 원본을 지워도 보관한 이미지를 붙여넣을 수 있어요.");
        }
        note(b, "키보드 위 📋 클립 버튼이나 !#1 키를 길게 누르면 기록이 열려요. 비밀번호처럼 '민감'으로 표시된 복사는 저장하지 않아요.");
        int count = MixedClips.items(a).size();
        TextView clr = ghostBtn("클립보드 기록 모두 지우기" + (count > 0 ? " (" + count + "개)" : ""), Color.parseColor("#E5484D"), () -> {
            AutoScreenshots.reset(a);
            MixedClips.clear(a);
            Toast.makeText(a, "클립보드 기록을 지웠어요", Toast.LENGTH_SHORT).show();
            show("clip", false);
        });
        b.addView(clr, mlp(-1, -2, 0, 20, 0, 0));
        return (View) b.getParent();
    }

    // ================================================================== 오타 학습 · 터치 보정
    private static final int RED = Color.parseColor("#E5484D");
    private int trainIdx;
    private String calibSel;
    private TextView trainProg, trainTarget, trainTyped;
    private EditText trainEt;

    private View pageCalib() {
        Calib.load(a);
        LinearLayout b = scaffold("터치 범위 자동 학습 · 수동 보정", "쿼티 자판(한글·영어)에서 내 손가락 습관에 맞게 키 인식 범위를 옮겨요", true);
        LinearLayout c = card(b, null);
        switchRow(c, "터치 보정 사용", "학습했거나 직접 맞춘 범위로 키를 인식해요", Calib.isOn(a), on -> TouchLearning.setEnabled(a, on));
        int n = Calib.samples.size(), typos = 0;
        for (Calib.Sample s : Calib.samples) if (!s.ok()) typos++;
        LinearLayout m = card(b, "학습");
        navRow(m, LineIcon.PENCIL, "따라 쓰기로 학습", "문장 " + Calib.SENTENCES.length + "개 · 3분쯤 걸려요", () -> { trainIdx = 0; open("calib_train"); });
        divider(m);
        navRow(m, LineIcon.THEME, "학습 결과 보기", n == 0 ? "아직 기록이 없어요" : "기록된 터치 " + n + "번 · 오타 " + typos + "번", () -> { calibSel = null; open("calib_result"); });
        divider(m);
        navRow(m, LineIcon.KEYBOARD, "터치 범위 상세 설정", Calib.params().isEmpty() ? "모든 키가 기본 범위예요" : "키 " + Calib.params().size() + "개를 조정했어요", () -> { calibSel = null; open("calib_detail"); });
        note(b, "따라 쓰기에서 모은 터치로 키마다 실제로 누르는 위치를 계산해서, 그쪽으로 인식 범위를 옮겨요. 여러 번 하면 기록이 쌓여서 더 정확해져요.");
        return (View) b.getParent();
    }

    private void showKeyboard() {
        if (trainEt == null) return;
        try {
            trainEt.requestFocus();
            ((InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(trainEt, 0);
        } catch (Throwable ignored) {}
    }

    private View pageCalibTrain() {
        Calib.load(a);
        if (trainIdx >= Calib.SENTENCES.length) trainIdx = 0;
        LinearLayout b = scaffold("따라 쓰기", "아래 문장을 평소 속도로 그대로 쳐 주세요", true);
        if (!imeDefault()) {
            LinearLayout w = card(b, null);
            navRow(w, LineIcon.SWAP, a.getString(R.string.tt_switch_to_this_keyboard, a.getString(R.string.app_name)),
                    "지금 다른 키보드가 선택돼 있어서 기록할 수 없어요", this::pickIme);
        }
        trainProg = tv("", 13, sub, true);
        b.addView(trainProg, mlp(-1, -2, 8, 20, 8, 8));
        LinearLayout c = col();
        c.setBackground(contrast ? stroke(card, Color.WHITE, 22, 1) : round(card, 22));
        c.setPadding(dp(18), dp(18), dp(18), dp(16));
        trainTarget = tv("", 21, text, true);
        trainTarget.setLineSpacing(0, 1.3f);
        c.addView(trainTarget);
        View ln = new View(a);
        ln.setBackgroundColor(line);
        c.addView(ln, mlp(-1, 1, 0, 14, 0, 14));
        trainTyped = tv("", 21, text, false);
        trainTyped.setLineSpacing(0, 1.3f);
        trainTyped.setMinLines(2);
        trainTyped.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        c.addView(trainTyped);
        trainEt = new EditText(a);                       // 키보드를 띄우기 위한 안 보이는 입력칸
        trainEt.setPrivateImeOptions(Calib.TRAINING_EDITOR);
        trainEt.setBackground(null);
        trainEt.setCursorVisible(false);
        trainEt.setAlpha(0f);
        trainEt.setPadding(0, 0, 0, 0);
        trainEt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 1);
        trainEt.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        trainEt.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        trainEt.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        trainEt.setSaveEnabled(false);
        c.addView(trainEt, new LinearLayout.LayoutParams(-1, dp(1)));
        c.setOnClickListener(v -> showKeyboard());
        b.addView(c, mlp(-1, -2, 0, 0, 0, 0));
        note(b, "틀린 글자는 빨갛게 보여요. 지우기 키로 지우고 다시 쳐서 문장을 똑같이 만들면 다음 문장으로 넘어가요. 조심해서 치지 말고 평소처럼 쳐야 정확해요.");
        LinearLayout btns = row();
        btns.addView(ghostBtn("이 문장 건너뛰기", text, this::trainNext), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = dp(10);
        btns.addView(primaryBtn("끝내고 결과 보기", this::trainFinish), lp);
        b.addView(btns, mlp(-1, -2, 0, 18, 0, 0));
        trainLoad();
        trainEt.postDelayed(this::showKeyboard, 250);
        return (View) b.getParent();
    }

    private void trainLoad() {
        final Calib.Trainer t = new Calib.Trainer(Calib.SENTENCES[trainIdx]);
        trainProg.setText((trainIdx + 1) + " / " + Calib.SENTENCES.length + " 문장");
        trainTarget.setText(t.sentence);
        t.onChange = () -> {
            renderTyped(t);
            if (t.done()) root.postDelayed(() -> { if (Calib.trainer == t) trainNext(); }, 450);
        };
        Calib.trainer = t;
        Calib.training = true;
        renderTyped(t);
    }

    private void renderTyped(Calib.Trainer t) {
        Calib.Composed c = Calib.compose(t.stack);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(c.text);
        for (int i = 0; i < c.span.size(); i++) {
            boolean bad = false;
            for (int j : c.span.get(i)) if (t.badAt(j)) bad = true;
            if (!bad) continue;
            sb.setSpan(new android.text.style.ForegroundColorSpan(RED), i, i + 1, 0);
            sb.setSpan(new android.text.style.BackgroundColorSpan(dark ? 0x40E5484D : 0x26E5484D), i, i + 1, 0);   // 잘못 친 띄어쓰기도 보이게
        }
        int n = sb.length();
        sb.append(t.done() ? " ✓" : "▏");
        sb.setSpan(new android.text.style.ForegroundColorSpan(t.done() ? Color.parseColor("#2EAD5B") : ACCENT), n, sb.length(), 0);
        trainTyped.setText(sb);
    }

    private void trainNext() {
        if (!"calib_train".equals(current())) return;
        trainIdx++;
        if (trainIdx >= Calib.SENTENCES.length) trainFinish();
        else { Calib.saveSamples(a); trainLoad(); }
    }

    private void trainFinish() {
        Calib.stopTraining(a);
        try { ((InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(root.getWindowToken(), 0); } catch (Throwable ignored) {}
        if (!stack.isEmpty() && "calib_train".equals(current())) stack.remove(stack.size() - 1);
        calibSel = null;
        open("calib_result");
    }

    private static String pct(float v) { return Math.round(Math.abs(v) * 100) + "%"; }

    private String keyInfo(String id) {
        if (id == null) return "자판의 키를 누르면 그 키를 누르려던 터치만 볼 수 있어요.";
        int[] st = Calib.stats().get(id);
        if (st == null) return Calib.nameOf(id) + " 키를 누르려던 기록이 없어요.";
        float[] mean = Calib.meanOf(id);
        StringBuilder sb = new StringBuilder();
        sb.append(st[0]).append("번 중 오타 ").append(st[1]).append("번");
        if (st[1] > 0) sb.append("\n대신 눌린 키: ").append(Calib.confusions(id));
        sb.append("\n평균적으로 키 가운데에서 ");
        boolean any = false;
        if (Math.abs(mean[0]) >= 0.03f && !Calib.SP.equals(id)) { sb.append(mean[0] > 0 ? "오른쪽으로 " : "왼쪽으로 ").append(pct(mean[0])); any = true; }
        if (Math.abs(mean[1]) >= 0.03f) { if (any) sb.append(", "); sb.append(mean[1] > 0 ? "아래로 " : "위로 ").append(pct(mean[1])); any = true; }
        sb.append(any ? " 치우쳐 눌러요. (키 크기 기준)" : "거의 벗어나지 않아요.");
        return sb.toString();
    }

    private void addTouchLegend(LinearLayout card, String key) {
        int[] stats = Calib.stats().get(key);
        int wrong = stats == null ? 0 : stats[1];
        int correct = stats == null ? 0 : stats[0] - wrong;
        int incoming = 0;
        for (Calib.Sample sample : Calib.samples) {
            if (!sample.t.equals(key) && sample.p.equals(key)) incoming++;
        }
        String name = Calib.nameOf(key);
        addTouchLegendRow(card, Calib.MapView.HIT_DOT, "초록: " + name + " 키를 제대로 누른 터치 " + correct + "번", 0);
        addTouchLegendRow(card, Calib.MapView.MISS_DOT, "빨강: " + name + " 키를 누르려다 다른 키가 눌린 터치 " + wrong + "번", 0);
        addTouchLegendRow(card, Calib.MapView.incomingDot(dark || contrast),
                "파랑: 다른 키를 누르려다 " + name + " 키로 눌린 터치 " + incoming + "번", 8);
    }

    private void addTouchLegendRow(LinearLayout card, int color, String label, int bottom) {
        TextView line = tv(label, 12.5f, sub, false);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setBounds(0, 0, dp(7), dp(7));
        line.setCompoundDrawablesRelative(dot, null, null, null);
        line.setCompoundDrawablePadding(dp(6));
        card.addView(line, mlp(-1, -2, 12, 3, 12, bottom));
    }

    private View pageCalibResult() {
        Calib.load(a);
        LinearLayout b = scaffold("학습 결과", null, true);
        int n = Calib.samples.size(), typos = 0;
        for (Calib.Sample s : Calib.samples) if (!s.ok()) typos++;
        if (n == 0) {
            note(b, "아직 기록이 없어요. 따라 쓰기를 먼저 해 주세요.");
            b.addView(primaryBtn("따라 쓰기 시작", () -> { trainIdx = 0; if (!stack.isEmpty()) stack.remove(stack.size() - 1); open("calib_train"); }), mlp(-1, -2, 0, 18, 0, 0));
            return (View) b.getParent();
        }
        LinearLayout s = card(b, null);
        s.addView(tv("기록된 터치 " + n + "번 · 오타 " + typos + "번 (" + Math.round(typos * 100f / n) + "%)", 16, text, true), mlp(-1, -2, 14, 12, 14, 4));
        s.addView(tv("점은 키를 누르려던 위치에 찍혀요. 점 색은 기록할 때의 범위 기준이에요.", 13, sub, false), mlp(-1, -2, 14, 0, 14, 4));
        int nT = Calib.countSrc('T'), nN = Calib.countSrc('N'), nF = Calib.countSrc('F'), nOld = Calib.countSrc('?');
        s.addView(tv("따라 쓰기 " + nT + " · 평소 타자 " + nN + " · 오타 교정 " + nF + (nOld > 0 ? " · 예전 기록 " + nOld : ""), 13, text, false), mlp(-1, -2, 14, 4, 14, 12));
        if (nOld > 0) {
            s.addView(tv("예전 기록은 출처를 구분하기 전에 모은 것이라, 오타 교정 때만 쌓인 기록이 섞여 있을 수 있어요.", 12.5f, sub, false), mlp(-1, -2, 14, 0, 14, 4));
            TextView rm = tv("예전 기록 " + nOld + "개 지우기", 14, RED, true);
            rm.setPadding(dp(14), dp(8), dp(14), dp(12));
            rm.setOnClickListener(v -> { Calib.removeSrc(a, '?'); Toast.makeText(a, "예전 기록을 지웠어요", Toast.LENGTH_SHORT).show(); show("calib_result", false); });
            s.addView(rm);
        }

        LinearLayout mc = card(b, calibSel == null ? "전체 터치" : Calib.nameOf(calibSel) + " 키를 누르려던 터치");
        Calib.MapView mv = new Calib.MapView(a, false, text, contrast ? Color.WHITE : dark ? 0xff5a5466 : 0xffcbc6d4, ACCENT, dark || contrast);
        mv.sel = calibSel;
        mv.pick = id -> root.post(() -> { calibSel = (id == null || id.equals(calibSel)) ? null : id; show("calib_result", false); });
        mv.setContentDescription("터치 기록 지도");
        mc.addView(mv, new LinearLayout.LayoutParams(-1, -2));
        mc.addView(tv(keyInfo(calibSel), 14, text, false), mlp(-1, -2, 12, 8, 12, 10));

        if (calibSel != null) {
            mc.addView(tv("색칠된 곳은 지금 " + Calib.nameOf(calibSel) + " 키로 인식되는 범위예요" + (Calib.isOn(a) ? "." : " (터치 보정이 꺼져 있어서 실제로는 기본 범위로 인식해요)."), 12.5f, sub, false), mlp(-1, -2, 12, 0, 12, 10));
            addTouchLegend(mc, calibSel);
        } else {
            addTouchLegendRow(mc, Calib.MapView.HIT_DOT, "초록: 제대로 누른 터치", 0);
            addTouchLegendRow(mc, Calib.MapView.MISS_DOT, "빨강: 다른 키가 눌린 터치", 10);
        }

        // 키별 결과: 오타가 많은 순, "모든 키 보기"로 나머지도
        final Map<String, int[]> st = Calib.stats();
        List<String> keys = new ArrayList<>(st.keySet());
        java.util.Collections.sort(keys, (x, y) -> {
            int[] p = st.get(x), q = st.get(y);
            if (p[1] != q[1]) return q[1] - p[1];
            return q[0] - p[0];
        });
        int withErr = 0;
        for (String k : keys) if (st.get(k)[1] > 0) withErr++;
        int shown = calibShowAll ? keys.size() : Math.min(keys.size(), Math.max(6, Math.min(withErr, 6)));
        LinearLayout w = card(b, calibShowAll ? "모든 키 (" + keys.size() + "개)" : "오타가 많은 키");
        for (int i = 0; i < shown; i++) {
            final String k = keys.get(i);
            int[] v = st.get(k);
            if (i > 0) divider(w);
            LinearLayout r = col();
            r.setPadding(dp(14), dp(10), dp(14), dp(10));
            ripple(r, round(k.equals(calibSel) ? soft : Color.TRANSPARENT, 16), 16);
            r.addView(tv(Calib.nameOf(k) + "   " + v[0] + "번 중 " + v[1] + "번 (" + Math.round(v[1] * 100f / v[0]) + "%)", 15, text, true));
            r.addView(tv(v[1] > 0 ? "대신 눌린 키: " + Calib.confusions(k) : "오타 없음", 13, sub, false), mlp(-1, -2, 0, 2, 0, 0));
            r.setOnClickListener(vv -> { calibSel = k; show("calib_result", false); if (pageScroll != null) pageScroll.post(() -> pageScroll.smoothScrollTo(0, 0)); });
            w.addView(r);
        }
        if (keys.size() > shown || calibShowAll) {
            divider(w);
            TextView more = tv(calibShowAll ? "접기" : "모든 키 보기 (" + keys.size() + "개)", 14, ACCENT, true);
            more.setGravity(Gravity.CENTER);
            more.setPadding(dp(14), dp(12), dp(14), dp(12));
            ripple(more, round(Color.TRANSPARENT, 16), 16);
            more.setOnClickListener(vv -> { calibShowAll = !calibShowAll; show("calib_result", false); });
            w.addView(more);
        }
        List<String> none = new ArrayList<>();
        for (String id : Calib.standard().ids) if (!st.containsKey(id)) none.add(Calib.nameOf(id));
        if (calibShowAll && !none.isEmpty()) note(b, "기록이 없는 키: " + TextUtils.join(", ", none));

        LinearLayout rc = card(b, "추천 범위");
        addCompare(rc);
        rc.addView(tv("키마다 최근에 실제로 누른 위치의 평균 쪽으로 인식 범위를 옮겨요. 오래된 기록일수록 덜 반영하고, 기록이 5번보다 적은 키는 그대로 둬요.", 13, sub, false), mlp(-1, -2, 14, 0, 14, 12));
        addRecommendButtons(b, "calib_result");
        b.addView(ghostBtn("터치 범위 상세 설정", text, () -> { calibSel = null; open("calib_detail"); }), mlp(-1, -2, 0, 10, 0, 0));
        b.addView(ghostBtn("따라 쓰기 더 하기", text, () -> { trainIdx = 0; open("calib_train"); }), mlp(-1, -2, 0, 10, 0, 0));
        b.addView(ghostBtn("기록 모두 지우기", RED, () -> {
            TouchLearning.invalidatePending(a);
            Calib.clearSamples(a);
            Toast.makeText(a, "터치 기록을 지웠어요", Toast.LENGTH_SHORT).show();
            show("calib_result", false);
        }), mlp(-1, -2, 0, 10, 0, 0));
        return (View) b.getParent();
    }

    private boolean calibEditing, calibShowAll;
    private int calibTool;

    /** 기록된 터치를 세 가지 설정으로 다시 인식했을 때 오타 수 */
    private void addCompare(LinearLayout rc) {
        int n = Calib.samples.size();
        boolean on = Calib.isOn(a);
        Map<String, float[]> rec = Calib.recommend();
        int cur = on ? Calib.errorsWith(Calib.params(), true) : Calib.errorsWith(null, false);
        int recKeep = Calib.errorsWith(rec, true), recOnly = Calib.errorsWith(rec, false);
        rc.addView(tv("기록된 터치 " + n + "번을 다시 인식하면", 14, text, true), mlp(-1, -2, 14, 12, 14, 6));
        String[][] rows = {
                {"지금 설정" + (on ? "" : " (보정 꺼짐)"), String.valueOf(cur)},
                {"추천 범위 + 그린 범위 유지", String.valueOf(recKeep)},
                {"그린 범위 지우고 추천 범위만", String.valueOf(recOnly)}};
        int best = Math.min(cur, Math.min(recKeep, recOnly));
        for (String[] r : rows) {
            LinearLayout line = row();
            line.setPadding(dp(14), dp(4), dp(14), dp(4));
            boolean top = Integer.parseInt(r[1]) == best;
            line.addView(tv(r[0], 14, text, top), new LinearLayout.LayoutParams(0, -2, 1f));
            line.addView(tv("오타 " + r[1] + "번", 14, top ? ACCENT : text, true));
            rc.addView(line);
        }
        if (Calib.painted == 0) rc.addView(tv("지금은 직접 그린 범위가 없어서 아래 두 줄이 같아요.", 12.5f, sub, false), mlp(-1, -2, 14, 4, 14, 0));
        rc.addView(new View(a), new LinearLayout.LayoutParams(1, dp(8)));
    }

    /** 추천 범위 적용: 모든 키 / 그린 범위 지우고 / 고른 키만 */
    private void addRecommendButtons(LinearLayout b, final String page) {
        if (Calib.samples.isEmpty()) return;
        b.addView(primaryBtn("모든 키에 추천 범위 적용", () -> {
            Calib.applyRecommended(a);
            Toast.makeText(a, "모든 키에 추천 범위를 적용하고 터치 보정을 켰어요" + (Calib.painted > 0 ? " (그린 범위는 유지)" : ""), Toast.LENGTH_SHORT).show();
            show(page, false);
        }), mlp(-1, -2, 0, 16, 0, 0));
        if (Calib.painted > 0)
            b.addView(ghostBtn("그린 범위 지우고 모든 키에 추천 범위 적용", text, () -> {
                Calib.applyRecommendedClean(a);
                Toast.makeText(a, "그린 범위를 지우고 추천 범위를 적용했어요", Toast.LENGTH_SHORT).show();
                show(page, false);
            }), mlp(-1, -2, 0, 10, 0, 0));
        if (calibSel != null) {
            final String id = calibSel;
            b.addView(ghostBtn(Calib.nameOf(id) + " 키만 추천 범위 적용", text, () -> {
                if (Calib.applyRecommendedKey(a, id)) Toast.makeText(a, Calib.nameOf(id) + " 키에 추천 범위를 적용했어요", Toast.LENGTH_SHORT).show();
                else Toast.makeText(a, Calib.nameOf(id) + " 키는 기록이 5번보다 적어서 추천할 수 없어요", Toast.LENGTH_SHORT).show();
                show(page, false);
            }), mlp(-1, -2, 0, 10, 0, 0));
        }
    }
    private float calibBrush = 14;

    private TextView chipBtn(String label, boolean on, Runnable go) {
        TextView t = tv(label, 14, on ? ON_ACCENT : text, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(9), dp(12), dp(9));
        ripple(t, round(on ? ACCENT : chip, 12), 12);
        t.setSelected(on);
        t.setOnClickListener(v -> go.run());
        return t;
    }

    private View pageCalibDetail() {
        Calib.load(a);
        if (calibSel == null) calibEditing = false;
        LinearLayout b = scaffold("터치 범위 상세 설정", calibSel == null ? "색칠된 곳이 그 키로 인식되는 범위예요. 키를 눌러 고른 뒤 옮기거나 크기를 바꾸거나 직접 그려요"
                : "색칠된 곳이 " + Calib.nameOf(calibSel) + " 키로 인식되는 범위예요", true);
        LinearLayout c = card(b, null);
        switchRow(c, "터치 보정 사용", "꺼 두면 아래 범위는 저장만 되고 쓰이지 않아요", Calib.isOn(a), on -> TouchLearning.setEnabled(a, on));
        LinearLayout mc = card(b, calibSel == null ? "인식 범위" : Calib.nameOf(calibSel) + " 키 인식 범위");
        final Calib.MapView mv = new Calib.MapView(a, true, text, line, ACCENT, dark || contrast);
        mv.sel = calibSel;
        mv.editing = calibEditing;
        mv.tool = calibTool;
        mv.brushDp = calibBrush;
        mv.setContentDescription("키 인식 범위 지도");
        mv.pick = id -> root.post(() -> { calibSel = (id == null || id.equals(calibSel)) ? null : id; calibEditing = false; Calib.MapView.resetView(); show("calib_detail", false); });

        final TextView[] undoBtn = new TextView[1];
        if (calibEditing) {                                       // 편집 도구: 지도 바로 위에 떠 있게
            LinearLayout tools = row();
            tools.setPadding(dp(6), dp(6), dp(6), dp(6));
            tools.addView(chipBtn("그리기", calibTool == 0, () -> { calibTool = 0; show("calib_detail", false); }), mlp(-2, -2, 0, 0, 6, 0));
            tools.addView(chipBtn("지우개", calibTool == 1, () -> { calibTool = 1; show("calib_detail", false); }), mlp(-2, -2, 0, 0, 6, 0));
            undoBtn[0] = chipBtn("되돌리기", false, () -> { Calib.undo(a); mv.refresh(); if (undoBtn[0] != null) undoBtn[0].setAlpha(Calib.canUndo() ? 1f : 0.4f); });
            undoBtn[0].setAlpha(Calib.canUndo() ? 1f : 0.4f);
            tools.addView(undoBtn[0], mlp(-2, -2, 0, 0, 6, 0));
            tools.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            TextView done = chipBtn("완료", true, () -> { calibEditing = false; Calib.clearUndo(); Calib.MapView.resetView(); show("calib_detail", false); });
            tools.addView(done);
            mc.addView(tools);
            LinearLayout sz = row();
            sz.setPadding(dp(6), 0, dp(6), dp(6));
            sz.addView(tv("붓 크기", 13, sub, true), mlp(-2, -2, 6, 0, 10, 0));
            float[] sizes = {8, 14, 22};
            String[] names = {"가늘게", "보통", "굵게"};
            for (int i = 0; i < 3; i++) {
                final float bs = sizes[i];
                sz.addView(chipBtn(names[i], Math.abs(calibBrush - bs) < 0.1f, () -> { calibBrush = bs; show("calib_detail", false); }), mlp(-2, -2, 0, 0, 6, 0));
            }
            sz.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            final TextView dots = chipBtn(Calib.MapView.hideDots ? "점 보기" : "점 숨기기", false, () -> {});
            dots.setOnClickListener(v -> { mv.setHideDots(!Calib.MapView.hideDots); dots.setText(Calib.MapView.hideDots ? "점 보기" : "점 숨기기"); });
            sz.addView(dots);
            mc.addView(sz);
        }
        if (calibSel != null) {                                   // 확대·축소·이동
            LinearLayout nav = row();
            nav.setPadding(dp(6), 0, dp(6), dp(6));
            TextView zo = chipBtn("−", false, () -> mv.zoomBy(1 / 1.5f));
            zo.setContentDescription("축소");
            nav.addView(zo, mlp(dp(44), -2, 0, 0, 4, 0));
            TextView zi = chipBtn("+", false, () -> mv.zoomBy(1.5f));
            zi.setContentDescription("확대");
            nav.addView(zi, mlp(dp(44), -2, 0, 0, 10, 0));
            nav.addView(chipBtn("◀", false, () -> mv.panBy(-0.25f, 0)), mlp(dp(40), -2, 0, 0, 4, 0));
            nav.addView(chipBtn("▲", false, () -> mv.panBy(0, -0.25f)), mlp(dp(40), -2, 0, 0, 4, 0));
            nav.addView(chipBtn("▼", false, () -> mv.panBy(0, 0.25f)), mlp(dp(40), -2, 0, 0, 4, 0));
            nav.addView(chipBtn("▶", false, () -> mv.panBy(0.25f, 0)), mlp(dp(40), -2, 0, 0, 4, 0));
            nav.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            nav.addView(chipBtn("전체", false, mv::fit));
            mc.addView(nav);
        }
        mv.onEdited = () -> { if (undoBtn[0] != null) undoBtn[0].setAlpha(Calib.canUndo() ? 1f : 0.4f); };
        mc.addView(mv, new LinearLayout.LayoutParams(-1, -2));

        if (calibSel == null) {
            mc.addView(tv("작은 점은 옮겨진 범위의 중심이에요.", 12.5f, sub, false), mlp(-1, -2, 12, 6, 12, 8));
            note(b, "위 자판에서 키를 하나 눌러 주세요.");
        } else {
            final String id = calibSel;
            String nm = Calib.nameOf(id);
            addTouchLegend(mc, id);
            if (calibEditing) {
                note(b, calibTool == 0 ? "색칠된 범위 밖을 손가락으로 칠하면 그만큼 " + nm + " 키 범위가 넓어져요. 빨간 점이 색칠 안으로 들어오게 그려 보세요. 다른 키의 가운데 부분은 칠해지지 않아요."
                        : "색칠된 곳을 문지르면 " + nm + " 키 범위에서 빠지고, 가장 가까운 다른 키가 그 자리를 가져가요.");
            } else {
                b.addView(primaryBtn("직접 그리기", () -> { calibEditing = true; Calib.clearUndo(); show("calib_detail", false); }), mlp(-1, -2, 0, 14, 0, 0));
            }
            float[] q = Calib.param(id);
            LinearLayout k = card(b, nm + " 키 이동 · 크기");
            sliderF(k, "좌우 이동", -40, 40, Math.round(q[0] * 100), v -> v == 0 ? "가운데" : (v < 0 ? "왼쪽 " : "오른쪽 ") + Math.abs(v) + "%",
                    v -> { float[] p = Calib.param(id); Calib.setParam(a, id, v / 100f, p[1], p[2]); mv.refresh(); });
            divider(k);
            sliderF(k, "상하 이동", -40, 40, Math.round(q[1] * 100), v -> v == 0 ? "가운데" : (v < 0 ? "위 " : "아래 ") + Math.abs(v) + "%",
                    v -> { float[] p = Calib.param(id); Calib.setParam(a, id, p[0], v / 100f, p[2]); mv.refresh(); });
            divider(k);
            sliderF(k, "범위 크기", 70, 140, Math.round(q[2] * 100), v -> v + "%",
                    v -> { float[] p = Calib.param(id); Calib.setParam(a, id, p[0], p[1], v / 100f); mv.refresh(); });
            k.addView(tv("이동은 키 크기 기준이에요. 직접 그린 범위는 이동·크기보다 먼저 적용돼요.", 13, sub, false), mlp(-1, -2, 14, 0, 14, 10));
            b.addView(ghostBtn(nm + " 키 기본값으로 (그린 범위 포함)", text, () -> {
                Calib.setParam(a, id, 0, 0, 1); Calib.clearKeyPaint(a, id); calibEditing = false; show("calib_detail", false);
            }), mlp(-1, -2, 0, 16, 0, 0));
        }
        b.addView(ghostBtn("모든 키 기본값으로", RED, () -> {
            Calib.resetParams(a);
            calibEditing = false;
            Toast.makeText(a, "모든 키를 기본 범위로 되돌렸어요 (그린 범위 포함)", Toast.LENGTH_SHORT).show();
            show("calib_detail", false);
        }), mlp(-1, -2, 0, 10, 0, 0));
        if (!Calib.samples.isEmpty()) { LinearLayout rc = card(b, "추천 범위 비교"); addCompare(rc); }
        addRecommendButtons(b, "calib_detail");
        if (Calib.painted > 0) note(b, "\"모든 키에 추천 범위 적용\"은 직접 그린 범위를 남겨 둬요. 그린 범위가 맞지 않으면 \"그린 범위 지우고\"를 고르세요.");
        return (View) b.getParent();
    }

    // ================================================================== 오타 제안 · 자동 교정
    private String ruleQuery = "";
    private String recommendationQuery = "";
    private boolean personalRuleTab = true;
    private RecommendedCorrections.Group expandedRecommendation;
    private String draftFrom = "", draftTo = "";

    private EditText field(String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(sub);
        e.setTextColor(text);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        e.setSingleLine(true);
        e.setBackground(round(chip, 12));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        // TT: no learning from settings fields
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setSaveEnabled(false);
        return e;
    }

    private void onText(EditText e, final Runnable r) {
        e.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) { r.run(); }
        });
    }

    private View pageTypo() {
        compact = true;
        LinearLayout b = scaffold("오타 제안 · 자동 교정", null, true);
        b.addView(tv("쿼티 한글에서 띄어쓰기 대신 누른 ㅊ·ㅍ·ㅠ·ㅜ를 찾아요. 옆 키를 누른 오타는 지우고 다시 칠 때 모아서 자동 교정에 등록할 수 있어요", 12.5f, sub, false), mlp(-1, -2, 4, 3, 4, 0));
        LinearLayout c = card(b, null);
        ((LinearLayout.LayoutParams) c.getLayoutParams()).topMargin = dp(12);
        switchRow(c, "오타 제안", "고칠 말을 툴바에 보여줘요", TypingOptions.suggestions(a), v -> TypingOptions.setSuggestions(a, v));
        divider(c);
        switchRow(c, "ㅊ·ㅍ·ㅠ·ㅜ 오타 자동 교정", "띄어쓰기 대신 누른 것으로 판단하면 자동으로 고쳐요", TypingOptions.autoCorrect(a), v -> TypingOptions.setAutoCorrect(a, v));
        divider(c);
        switchRow(c, "자동 학습", "지우고 다시 친 오타를 모아요", LearnedTypos.enabled(a), v -> LearnedTypos.setEnabled(a, v));
        LinearLayout m = card(b, "내 오타");
        int learnedN = LearnedTypos.pending(a).size(), rulesN = TypingOptions.ruleCount(a);
        navRow(m, LineIcon.PENCIL, "자동 학습한 오타", learnedN == 0 ? "아직 없어요" : learnedN + "개 · 눌러서 등록", () -> { learnQuery = ""; open("typo_learned"); });
        divider(m);
        navRow(m, LineIcon.SWAP, "자동 교정", rulesN == 0 ? "오타 → 바꿀 말 등록" : rulesN + "개", () -> {
            ruleQuery = "";
            recommendationQuery = "";
            expandedRecommendation = null;
            personalRuleTab = true;
            open("typo_rules");
        });
        LinearLayout sc = card(b, "맞춤법");
        switchRow(sc, "맞춤법 제안", "틀린 맞춤법을 툴바에 제안해요", SpellBook.active(a), v -> SpellBook.setActive(a, v));
        divider(sc);
        switchRow(sc, "맞춤법 자동 교정", "끄면 툴바에서 후보를 직접 골라요", SpellBook.automatic(a), v -> SpellBook.setAutomatic(a, v));
        divider(sc);
        SpellBook.Summary sum = SpellBook.summary(a);
        int spellOff = sum.disabled;
        navRow(sc, LineIcon.SWAP, "맞춤법 목록", sum.total + "개" + (spellOff > 0 ? " · 꺼짐 " + spellOff + "개" : ""), () -> { spellQuery = ""; spellOffOnly = false; spellCat = null; open("spell"); });
        compact = false;
        note(b, "비밀번호·이메일·주소 입력칸에서는 제안도 학습도 하지 않아요. 배운 내용은 이 폰 안에만 저장돼요 (이 앱은 인터넷 권한이 없어요).");
        note(b, "ㅠㅠ, ㅜㅜ 처럼 같은 키를 겹쳐 친 것은 건드리지 않아요.");
        note(b, "오타 제안과 맞춤법 제안이 같이 생기면 오타 제안을 먼저 보여줘요.");
        note(b, "자동 교정 직후 지우기를 누르면 원래 입력으로 돌아가요.");
        return (View) b.getParent();
    }

    // ================================================================== 자동 학습한 오타
    private String learnQuery = "";

    /** DOROK Typo.matchRule(word)[2]: 이 오타를 이미 고치는 등록 규칙 (TypingOptions 규칙 기준) */
    static String coveredBy(Map<String, String> rules, String typo) {
        String best = null;
        for (String k : rules.keySet()) {
            if (TypingOptions.jamoOnly(k) || (best != null && k.length() <= best.length())) continue;
            int i = typo.startsWith(k) ? 0 : hasLoneJamo(k) ? typo.indexOf(k) : -1;
            if (i >= 0) best = k;
        }
        return best;
    }

    /** DOROK Typo.hasLoneJamo */
    static boolean hasLoneJamo(String s) {
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= 0x3131 && ch <= 0x3163) return true; }
        return false;
    }

    /**
     * 자동 교정 등록: 자음·모음만 / 한 글자 오타는 막고, 이미 이 오타를 고치는 규칙이 있으면 (보ㅓ 가 있는데 해보ㅓ) 물어본다.
     */
    private void tryAddRule(final String typo, final String right, final Runnable done) {
        if (TypingOptions.jamoOnly(typo)) { Toast.makeText(a, "자음·모음만으로 된 오타는 등록할 수 없어요 (그 글자를 칠 때마다 바뀌어 버려요)", Toast.LENGTH_LONG).show(); return; }
        if (typo.length() < 2) { Toast.makeText(a, "한 글자 오타는 등록할 수 없어요 (앞뒤 문맥 없이는 오타인지 알 수 없고, 그 글자로 시작하는 말이 모두 바뀌어요)", Toast.LENGTH_LONG).show(); return; }
        final Runnable add = () -> {
            if (!TypingOptions.addRule(a, typo, right).ok()) { Toast.makeText(a, "등록할 수 없는 오타예요", Toast.LENGTH_SHORT).show(); return; }
            done.run();
        };
        Map<String, String> rules = TypingOptions.rules(a);
        String by = rules.containsKey(typo) ? null : coveredBy(rules, typo);
        if (by == null) { add.run(); return; }
        new android.app.AlertDialog.Builder(a)
                .setMessage("이미 \"" + by + "\"가 등록되어 있어서 \"" + typo + "\"도 고쳐져요.\n그래도 등록하시겠습니까?")
                .setPositiveButton("등록", (d, w) -> add.run())
                .setNegativeButton("취소", null)
                .show();
    }

    /** Typo.learned ("오타\t바꿀 말" -> 횟수) from LearnedTypos */
    private View pageTypoLearned() {
        LinearLayout b = scaffold("자동 학습한 오타", null, true);
        LinearLayout lc = card(b, null);
        final EditText q = field("검색");
        q.setText(learnQuery);
        final LinearLayout list = col();
        LinearLayout search = row();
        search.addView(q, new LinearLayout.LayoutParams(0, -2, 1));
        search.addView(learnedMenuButton("학습 목록 관리", () -> new android.app.AlertDialog.Builder(a)
                .setItems(new String[]{"무시한 오타 보기", "한 번만 고친 오타 지우기", "모든 목록 지우기"}, (d, item) -> {
                    if (item == 0) { ignoredOpen = true; show("typo_learned", false); }
                    else clearLearned(list, item == 1);
                }).show()));
        lc.addView(search, mlp(-1, -2, 8, 8, 2, 6));
        lc.addView(list);
        onText(q, () -> { learnQuery = q.getText().toString().trim(); fillLearned(list); });
        fillLearned(list);
        if (ignoredOpen) {
            final LinearLayout ig = col();
            final TextView[] tog = new TextView[1];
            tog[0] = ghostBtn("무시한 오타", ACCENT, () -> {
                ignoredOpen = !ignoredOpen;
                fillIgnored(ig, tog[0]);
            });
            b.addView(tog[0], mlp(-1, -2, 0, 12, 0, 0));
            b.addView(ig);
            fillIgnored(ig, tog[0]);
        }
        return (View) b.getParent();
    }

    private TextView learnedMenuButton(String description, Runnable run) {
        TextView menu = tv("⋮", 18, sub, true);
        menu.setContentDescription(description);
        menu.setGravity(Gravity.CENTER);
        menu.setMinimumWidth(dp(48));
        menu.setMinimumHeight(dp(48));
        ripple(menu, round(Color.TRANSPARENT, 10), 10);
        menu.setOnClickListener(v -> run.run());
        return menu;
    }

    private boolean ignoredOpen;
    private boolean showSingleLearned;

    private void fillIgnored(final LinearLayout box, final TextView tog) {
        box.removeAllViews();
        List<String> ks = LearnedTypos.ignored(a);
        tog.setText((ignoredOpen ? "무시한 오타 접기" : "무시한 오타 보기") + " (" + ks.size() + "개)");
        if (!ignoredOpen) return;
        LinearLayout c = card(box, "무시한 오타");
        if (ks.isEmpty()) c.addView(tv("무시한 오타가 없어요.", 14, sub, false), mlp(-1, -2, 14, 10, 14, 12));
        for (final String k : ks) {
            int t = k.indexOf('\t');
            String title = t < 0 ? k : k.substring(0, t) + "  →  " + k.substring(t + 1);
            c.addView(toggleRow(title, "앞으로 모으지 않음", "무시 목록에서 빼기", ACCENT, () -> {
                LearnedTypos.unignore(a, k);
                fillIgnored(box, tog);
            }));
        }
    }

    private void clearLearned(LinearLayout list, boolean singlesOnly) {
        String scope = singlesOnly ? "한 번만 고친 오타" : "자동 학습한 오타";
        confirmClear(scope + "를 모두 지울까요? 등록한 자동 교정 규칙과 무시 목록은 유지됩니다.", () -> {
            if (singlesOnly) {
                List<LearnedTypos.Candidate> ones = new ArrayList<>();
                for (LearnedTypos.Candidate c : LearnedTypos.list(a, LearnedTypos.Order.COUNT)) if (c.count == 1) ones.add(c);
                LearnedTypos.deleteCandidates(a, ones);
            } else LearnedTypos.clear(a);
            fillLearned(list);
        });
    }

    private void fillLearned(final LinearLayout list) {
        list.removeAllViews();
        List<LearnedTypos.Candidate> pending = LearnedTypos.pending(a);
        Map<String, List<LearnedTypos.Candidate>> bySource = new LinkedHashMap<>();
        for (LearnedTypos.Candidate c : pending)
            bySource.computeIfAbsent(c.from, key -> new ArrayList<>()).add(c);
        List<LearnedTypos.Candidate> singles = new ArrayList<>();
        List<List<LearnedTypos.Candidate>> conflicts = new ArrayList<>();
        for (List<LearnedTypos.Candidate> group : bySource.values()) {
            if (group.stream().noneMatch(c -> learnQuery.isEmpty()
                    || c.from.contains(learnQuery) || c.to.contains(learnQuery))) continue;
            if (group.size() > 1) conflicts.add(group);
            else if (group.get(0).count == 1 && learnQuery.isEmpty()) singles.add(group.get(0));
            else addLearnedRow(list, group);
        }
        for (List<LearnedTypos.Candidate> group : conflicts) addLearnedRow(list, group);
        if (!singles.isEmpty()) {
            String label = (showSingleLearned ? "한 번 고친 오타 접기" : "한 번 고친 오타 보기")
                    + " (" + singles.size() + "개)";
            list.addView(ghostBtn(label, ACCENT, () -> {
                showSingleLearned = !showSingleLearned;
                fillLearned(list);
            }));
            if (showSingleLearned) {
                for (LearnedTypos.Candidate c : singles) addLearnedRow(list, java.util.Collections.singletonList(c));
            }
        }
        if (list.getChildCount() == 0) list.addView(tv(learnQuery.isEmpty() ? "등록할 오타가 없어요."
                : "검색 결과가 없어요.", 14, sub, false), mlp(-1, -2, 14, 10, 14, 12));
    }

    private void addLearnedRow(LinearLayout list, List<LearnedTypos.Candidate> group) {
        LearnedTypos.Candidate first = group.get(0);
        boolean conflict = group.size() > 1;
        String pair = conflict ? first.from : first.from + "  →  " + first.to;
        LinearLayout item = row();
        item.setPadding(dp(12), 0, dp(2), 0);
        item.addView(tv(pair, 15, text, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (!conflict) item.addView(tv(first.count + "회", 12, sub, false), mlp(-2, -2, 6, 0, 4, 0));
        TextView register = tv(conflict ? "바꿀 말 선택" : "등록", 13, ACCENT, true);
        register.setPadding(dp(8), 0, dp(8), 0);
        register.setMinHeight(dp(48));
        register.setGravity(Gravity.CENTER);
        ripple(register, round(Color.TRANSPARENT, 12), 12);
        register.setOnClickListener(v -> {
            if (conflict) chooseLearnedCorrection(list, group);
            else registerLearned(list, first);
        });
        item.addView(register);
        item.addView(learnedMenuButton(pair + " 관리", () -> new android.app.AlertDialog.Builder(a)
                .setItems(new String[]{"삭제", "앞으로 무시"}, (d, which) -> {
                    for (LearnedTypos.Candidate c : group) {
                        if (which == 0) LearnedTypos.delete(a, c.from, c.to);
                        else LearnedTypos.ignorePair(a, c.from, c.to);
                    }
                    fillLearned(list);
                }).show()));
        list.addView(item);
    }

    private void chooseLearnedCorrection(LinearLayout list, List<LearnedTypos.Candidate> group) {
        String[] options = new String[group.size()];
        for (int i = 0; i < group.size(); i++) {
            LearnedTypos.Candidate c = group.get(i);
            options[i] = c.from + " → " + c.to + " · " + c.count + "회";
        }
        new android.app.AlertDialog.Builder(a).setTitle("등록할 교정")
                .setItems(options, (d, which) -> registerLearned(list, group.get(which)))
                .setNegativeButton("취소", null).show();
    }

    private void registerLearned(LinearLayout list, LearnedTypos.Candidate c) {
        tryAddRule(c.from, c.to, () -> {
            LearnedTypos.delete(a, c.from, c.to);
            fillLearned(list);
        });
    }

    // ================================================================== 맞춤법 목록
    private String spellQuery = "";
    private boolean spellOffOnly;

    private String spellCat;      // null = 전체

    private View pageSpell() {
        // 검색, 정렬, 목록 관리는 고정하고 맞춤법 항목만 스크롤한다.
        LinearLayout pg = col();
        pg.setPadding(dp(18), dp(6), dp(18), dp(12));
        android.widget.ImageView back = icon(LineIcon.BACK, text, 10);
        ripple(back, round(Color.TRANSPARENT, 22), 22);
        back.setContentDescription("뒤로");
        back.setOnClickListener(v -> back());
        pg.addView(back, mlp(dp(44), dp(44), -8, 0, 0, 4));
        pg.addView(tv("맞춤법 목록", 26, text, true), mlp(-1, -2, 4, 0, 4, 0));
        a.setTitle("맞춤법 목록");
        LinearLayout lc = card(pg, null);
        final EditText q = field("검색 (예: 되요, 베개)");
        q.setText(spellQuery);
        lc.addView(q, mlp(-1, -2, 8, 8, 8, 6));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = row();
        chips.addView(chipBtn("전체", !spellOffOnly && spellCat == null, () -> { spellOffOnly = false; spellCat = null; show("spell", false); }), mlp(-2, -2, 0, 0, 8, 0));
        chips.addView(chipBtn("꺼진 것만", spellOffOnly, () -> { spellOffOnly = true; spellCat = null; show("spell", false); }), mlp(-2, -2, 0, 0, 8, 0));
        List<SpellBook.Item> items = SpellBook.items(a);
        List<String> cats = new ArrayList<>();
        for (SpellBook.Item it : items) if (!cats.contains(it.category)) cats.add(it.category);
        for (final String c : cats)
            chips.addView(chipBtn(c, !spellOffOnly && c.equals(spellCat), () -> { spellOffOnly = false; spellCat = c; show("spell", false); }), mlp(-2, -2, 0, 0, 8, 0));
        hs.addView(chips);
        lc.addView(hs, mlp(-1, -2, 8, 2, 8, 8));
        spellCount = sortBar(pg, spellSort, v -> { spellSort = v; show("spell", false); });
        LinearLayout actions = row();
        TextView clear = ghostBtn("맞춤법 기록 지우기", RED, () -> confirmClear("맞춤법 제안 횟수와 날짜 기록을 모두 지울까요? 목록과 켜고 끈 설정은 그대로 남아요.",
                () -> { SpellBook.clearStats(a); show("spell", false); }));
        actions.addView(clear, new LinearLayout.LayoutParams(0, -2, 1f));
        int offN = SpellBook.summary(a).disabled;
        if (offN > 0) {
            TextView all = ghostBtn("모두 켜기 (" + offN + "개)", ACCENT, () -> {
                SpellBook.enableAll(a);
                show("spell", false);
            });
            all.setContentDescription("꺼진 항목 모두 다시 켜기 (" + offN + "개)");
            LinearLayout.LayoutParams allParams = mlp(0, -2, 8, 0, 0, 0);
            allParams.weight = 1f;
            actions.addView(all, allParams);
        }
        pg.addView(actions, mlp(-1, -2, 0, 0, 0, 8));
        final ScrollView sv = new ScrollView(a);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout inner = col();
        LinearLayout listCard = card(inner, null);
        ((LinearLayout.LayoutParams) listCard.getLayoutParams()).topMargin = 0;
        final LinearLayout list = col();
        listCard.addView(list);
        sv.addView(inner, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0, 1f);
        sl.setMargins(0, dp(4), 0, 0);
        pg.addView(sv, sl);
        onText(q, () -> { spellQuery = q.getText().toString().trim(); fillSpell(list); });
        fillSpell(list);
        root.setTag(sv);
        pageScroll = sv;
        return pg;
    }

    private static boolean anyContains(List<String> values, String part) {
        for (String v : values) if (v.contains(part)) return true;
        return false;
    }

    private void fillSpell(final LinearLayout list) {
        list.removeAllViews();
        List<SpellBook.Item> items = SpellBook.items(a);
        List<SpellBook.Item> ks = new ArrayList<>();
        final Map<String, CorrectionListStats.Usage> use = new HashMap<>();
        for (SpellBook.Item it : items) {
            if (spellOffOnly && SpellBook.enabled(a, it.id)) continue;
            if (spellCat != null && !spellCat.equals(it.category)) continue;
            boolean hit = spellQuery.isEmpty() || it.display.contains(spellQuery) || anyContains(it.wrongs, spellQuery) || anyContains(it.rights, spellQuery);
            if (hit) {
                ks.add(it);
                SpellBook.Stats u = SpellBook.stats(a, it.id);
                use.put(it.id, new CorrectionListStats.Usage(u.last30, u.accepted, u.lastAcceptedMillis));
            }
        }
        final int today = CorrectionListStats.day(System.currentTimeMillis());
        java.util.Collections.sort(ks, (x, y) -> CorrectionListStats.sortCmp(spellSort, today, use.get(x.id), use.get(y.id), x.display, y.display));
        if (spellCount != null) {
            int total = 0;
            for (SpellBook.Item it : items) if ((!spellOffOnly || !SpellBook.enabled(a, it.id)) && (spellCat == null || spellCat.equals(it.category))) total++;
            spellCount.setText("총 " + total + "개 등록" + (ks.size() != total ? " · 찾은 것 " + ks.size() + "개" : ""));
        }
        if (ks.isEmpty()) list.addView(tv(items.isEmpty() ? "목록을 불러오지 못했어요." : spellOffOnly && spellQuery.isEmpty() ? "꺼진 항목이 없어요." : "'" + spellQuery + "' 에 맞는 항목이 없어요.", 14, sub, false), mlp(-1, -2, 14, 10, 14, 12));
        for (int i = 0; i < ks.size() && i < 200; i++) {
            final SpellBook.Item it = ks.get(i);
            final boolean en = SpellBook.enabled(a, it.id);
            String st = en ? "켜짐" : SpellBook.autoDisabled(a, it.id) ? "되돌려서 꺼짐" : "꺼짐";
            String desc = st + " · " + use.get(it.id).line(today) + (it.wrongs.size() > 1 ? " · 형태 " + it.wrongs.size() + "개" : "");
            list.addView(toggleRow(it.display, desc, en ? "끄기" : "켜기", en ? RED : ACCENT, () -> {
                SpellBook.setEnabled(a, it.id, !en);
                show("spell", false);
            }));
        }
        if (ks.size() > 200) list.addView(tv("외 " + (ks.size() - 200) + "개 · 검색으로 찾아 주세요.", 13, sub, false), mlp(-1, -2, 14, 8, 14, 10));
    }

    private View toggleRow(String title, String desc, String btn, int color, Runnable go) {
        LinearLayout r = row();
        r.setPadding(dp(14), dp(8), dp(8), dp(8));
        LinearLayout t = col();
        t.addView(tv(title, 15, text, true));
        if (desc != null) t.addView(tv(desc, 12.5f, sub, false), mlp(-1, -2, 0, 2, 0, 0));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView d = tv(btn, 13, color, true);
        d.setPadding(dp(12), dp(8), dp(12), dp(8));
        ripple(d, round(Color.TRANSPARENT, 12), 12);
        d.setContentDescription(title + " " + btn);
        d.setOnClickListener(v -> go.run());
        r.addView(d);
        return r;
    }

    private View itemRow(String title, String desc, Runnable del) {
        LinearLayout r = row();
        r.setPadding(dp(14), dp(8), dp(8), dp(8));
        LinearLayout t = col();
        t.addView(tv(title, 15, text, true));
        if (desc != null) t.addView(tv(desc, 12.5f, sub, false), mlp(-1, -2, 0, 2, 0, 0));
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView d = tv("삭제", 13, RED, true);
        d.setPadding(dp(12), dp(8), dp(12), dp(8));
        ripple(d, round(Color.TRANSPARENT, 12), 12);
        d.setContentDescription(title + " 삭제");
        d.setOnClickListener(v -> del.run());
        r.addView(d);
        return r;
    }

    /** 정렬: 0 최근 30일 많은 순(기본), 1 최근 30일 적은 순, 2 전체 많은 순, 3 전체 적은 순, 4 오래 안 쓴 순, 5 가나다, 6 가나다 거꾸로 */
    private int ruleSort, spellSort;

    /** "총 N개 등록" 줄 + 정렬 칩 줄 (같은 칩을 다시 누르면 방향이 바뀜). 개수 글자를 돌려준다 */
    private TextView sortBar(LinearLayout parent, int state, java.util.function.IntConsumer set) {
        TextView count = tv("", 13, sub, true);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        parent.addView(count, mlp(-1, -2, 8, 12, 0, 4));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout hr = row();
        hr.addView(chipBtn("최근 30일 " + (state == 1 ? "▲" : "▼"), state == 0 || state == 1, () -> set.accept(state == 0 ? 1 : 0)), mlp(-2, -2, 0, 0, 6, 0));
        hr.addView(chipBtn("전체 " + (state == 3 ? "▲" : "▼"), state == 2 || state == 3, () -> set.accept(state == 2 ? 3 : 2)), mlp(-2, -2, 0, 0, 6, 0));
        hr.addView(chipBtn("오래 안 쓴 순", state == 4, () -> set.accept(4)), mlp(-2, -2, 0, 0, 6, 0));
        hr.addView(chipBtn("가나다 " + (state == 6 ? "▼" : "▲"), state == 5 || state == 6, () -> set.accept(state == 5 ? 6 : 5)));
        hs.addView(hr);
        parent.addView(hs, mlp(-1, -2, 4, 0, 0, 8));
        return count;
    }

    private void confirmClear(String msg, Runnable go) {
        new android.app.AlertDialog.Builder(a).setMessage(msg)
                .setPositiveButton("지우기", (d, w) -> go.run()).setNegativeButton("취소", null).show();
    }

    private View pageTypoRules() {
        LinearLayout b = scaffold("자동 교정", null, true);
        LinearLayout tabs = row();
        tabs.setGravity(Gravity.BOTTOM);
        tabs.addView(ruleTab("나의 목록", true), mlp(-2, -2, 0, 0, 4, 0));
        tabs.addView(ruleTab("추천 목록", false));
        b.addView(tabs, mlp(-1, -2, 0, 16, 0, 0));

        LinearLayout sheet = col();
        sheet.setPadding(dp(6), dp(6), dp(6), dp(6));
        sheet.setBackground(folderShape(card, personalRuleTab ? 0 : 14, 18, 18));
        b.addView(sheet, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout list = col();
        EditText query = field("검색");
        query.setText(personalRuleTab ? ruleQuery : recommendationQuery);
        sheet.addView(query, mlp(-1, -2, 8, 8, 8, 6));
        if (personalRuleTab) {
            addPersonalRuleForm(sheet, list);
            ruleCount = sortBar(sheet, ruleSort, v -> { ruleSort = v; show("typo_rules", false); });
            sheet.addView(list);
            onText(query, () -> { ruleQuery = query.getText().toString().trim(); fillRules(list); });
            fillRules(list);
            switchRow(card(b, null), "나의 규칙 자동 적용", "등록한 오타를 띄어쓰기·마침표·엔터에서 바꿔요", TypingOptions.personalRulesEnabled(a), v -> TypingOptions.setPersonalRulesEnabled(a, v));
            b.addView(ghostBtn("자동 교정 기록 지우기", RED, () -> confirmClear("자동 교정 횟수와 날짜 기록을 모두 지울까요? 규칙은 그대로 남아요.",
                    () -> { LearnedTypos.resetStats(a); LearnedTypos.resetUsage(a); show("typo_rules", false); })), mlp(-1, -2, 0, 12, 0, 0));
        } else {
            sheet.addView(list);
            onText(query, () -> { recommendationQuery = query.getText().toString().trim(); fillRecommendations(list); });
            fillRecommendations(list);
        }
        return (View) b.getParent();
    }

    private View ruleTab(String label, boolean personal) {
        boolean selected = personalRuleTab == personal;
        TextView tab = new android.widget.Button(a);
        tab.setText(label);
        tab.setTextColor(selected ? ACCENT : sub);
        tab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tab.setAllCaps(false);
        tab.setStateListAnimator(null);
        tab.setSelected(selected);
        tab.setPadding(dp(16), dp(selected ? 13 : 10), dp(16), dp(10));
        tab.setMinHeight(dp(selected ? 52 : 48));
        tab.setMinimumHeight(dp(selected ? 52 : 48));
        int tint = dark || contrast ? 0x33ffffff : 0x1a000000;
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(tint),
                folderShape(selected ? card : chip, 14, 14, 0), folderShape(Color.WHITE, 14, 14, 0)));
        tab.setOnClickListener(v -> {
            if (selected) return;
            personalRuleTab = personal;
            show("typo_rules", false);
        });
        return tab;
    }

    private GradientDrawable folderShape(int color, int left, int right, int bottom) {
        float l = dp(left), r = dp(right), b = dp(bottom);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadii(new float[]{l, l, r, r, b, b, b, b});
        return shape;
    }

    private void addPersonalRuleForm(LinearLayout sheet, LinearLayout list) {
        LinearLayout ar = row();
        ar.setGravity(Gravity.CENTER_VERTICAL);
        ar.setPadding(dp(4), dp(4), dp(4), dp(4));
        final EditText from = field("오타");
        final EditText to = field("바꿀 말");
        from.setText(draftFrom);
        to.setText(draftTo);
        onText(from, () -> draftFrom = from.getText().toString());
        onText(to, () -> draftTo = to.getText().toString());
        ar.addView(from, new LinearLayout.LayoutParams(0, -2, 1f));
        ar.addView(to, mlp(0, -2, 6, 0, 6, 0));
        ((LinearLayout.LayoutParams) to.getLayoutParams()).weight = 1f;
        TextView ok = primaryBtn("등록", () -> {
            String f = from.getText().toString().trim(), t = to.getText().toString().trim();
            if (f.isEmpty() || t.isEmpty() || f.equals(t) || f.length() > 30) { Toast.makeText(a, "오타와 바꿀 말을 서로 다르게 넣어 주세요 (오타는 30자까지)", Toast.LENGTH_SHORT).show(); return; }
            tryAddRule(f, t, () -> { from.setText(""); to.setText(""); fillRules(list); });
        });
        ok.setPadding(dp(16), dp(10), dp(16), dp(10));
        ar.addView(ok, new LinearLayout.LayoutParams(-2, -2));
        sheet.addView(ar);
    }

    private void fillRecommendations(LinearLayout list) {
        list.removeAllViews();
        Set<String> excluded = TypingOptions.excludedRecommendations(a);
        Map<String, String> personal = TypingOptions.personalRulesEnabled(a)
                ? TypingOptions.rules(a) : java.util.Collections.emptyMap();
        for (RecommendedCorrections.Group group : RecommendedCorrections.GROUPS) {
            LinearLayout entries = list;
            if (recommendationQuery.isEmpty()) {
                boolean open = group == expandedRecommendation;
                if (open) {
                    entries = col();
                    entries.setBackground(round(soft, 14));
                    list.addView(entries, mlp(-1, -2, 4, 3, 4, 4));
                }
                String desc = "학습 " + group.misses + "회 · " + group.examples;
                entries.addView(toggleRow(group.keys, desc,
                        open ? "접기" : "펼치기", ACCENT, () -> {
                            expandedRecommendation = open ? null : group;
                            fillRecommendations(list);
                        }));
                if (!open) continue;
            }
            for (RecommendedCorrections.Pair pair : group.pairs) {
                if (pair.from.contains(recommendationQuery) || pair.to.contains(recommendationQuery)
                        || group.keys.contains(recommendationQuery)) {
                    boolean enabled = !excluded.contains(pair.from);
                    String custom = personal.get(pair.from);
                    String desc = enabled && custom != null && !custom.equals(pair.to)
                            ? "나의 교정 우선 · " + custom : null;
                    entries.addView(toggleRow(pair.from + "  →  " + pair.to, desc,
                            enabled ? "제외" : "등록", enabled ? RED : ACCENT, () -> {
                                TypingOptions.setRecommendationEnabled(a, pair.from, !enabled);
                                fillRecommendations(list);
                            }));
                }
            }
        }
        if (list.getChildCount() == 0) {
            list.addView(tv("검색 결과가 없어요.", 14, sub, false), mlp(-1, -2, 14, 10, 14, 12));
        }
    }

    private TextView ruleCount, spellCount;

    private void fillRules(final LinearLayout list) {
        list.removeAllViews();
        final Map<String, String> rules = TypingOptions.rules(a);
        Set<String> excluded = TypingOptions.excludedRecommendations(a);
        final Map<String, CorrectionListStats.Usage> use = new HashMap<>();
        long now = System.currentTimeMillis();
        for (LearnedTypos.RuleUsage u : LearnedTypos.ruleUsages(a, now)) use.put(u.from, new CorrectionListStats.Usage(u.last30, u.total, u.lastUsed));
        final CorrectionListStats.Usage none = new CorrectionListStats.Usage(0, 0, 0);
        List<String> ks = new ArrayList<>();
        for (String k : rules.keySet()) if (ruleQuery.isEmpty() || k.contains(ruleQuery) || rules.get(k).contains(ruleQuery)) ks.add(k);
        java.util.Collections.sort(ks);
        final int today = CorrectionListStats.day(now);
        java.util.Collections.sort(ks, (x, y) -> CorrectionListStats.sortCmp(ruleSort, today, use.getOrDefault(x, none), use.getOrDefault(y, none), x, y));
        if (ruleCount != null) ruleCount.setText("총 " + rules.size() + "개 등록" + (ks.size() != rules.size() ? " · 찾은 것 " + ks.size() + "개" : ""));
        if (ks.isEmpty()) list.addView(tv(ruleQuery.isEmpty() ? "아직 없어요." : "'" + ruleQuery + "' 에 맞는 것이 없어요.", 14, sub, false), mlp(-1, -2, 14, 10, 14, 12));
        for (int i = 0; i < ks.size() && i < 200; i++) {
            final String k = ks.get(i);
            String desc = (TypingOptions.jamoOnly(k) ? "자음·모음만으로 된 오타라 동작하지 않아요 · " : "") + use.getOrDefault(k, none).line(today);
            if (RecommendedCorrections.excludedPair(excluded, k, rules.get(k))) desc = "추천 목록에서 제외됨 · " + desc;
            list.addView(itemRow(k + "  →  " + rules.get(k), desc, () -> { TypingOptions.removeRule(a, k); fillRules(list); }));
        }
        if (ks.size() > 200) list.addView(tv("외 " + (ks.size() - 200) + "개 · 검색으로 찾아 주세요.", 13, sub, false), mlp(-1, -2, 14, 8, 14, 10));
    }
}
