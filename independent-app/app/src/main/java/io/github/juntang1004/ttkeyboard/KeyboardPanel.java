package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.Locale;

/** The visible keys and their hit areas share the same row geometry. */
final class KeyboardPanel extends LinearLayout {
    interface Listener { void onKey(String key); }

    private static final String[] KOREAN = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final String[] KOREAN_SHIFT = {"ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", KOREAN[1], KOREAN[2]};
    private static final String[] ENGLISH = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[][] SYMBOLS = {
            {"1234567890", "@#$%&*-+()", "!?'\"/:;"},
            {"~`|•√π÷×¶∆", "£€¥¢^°={}\\", "[]<>_©®"}
    };
    private static final String[] ASCII_SYMBOLS = {"~`|^\\[]{}=", "<>_!?#$%&*", ":'\"/;+@"};

    private final Listener listener;
    private EditorPolicy.Page basePage = EditorPolicy.Page.KOREAN;
    private EditorPolicy.Page currentPage;
    private boolean asciiOnly;
    private boolean secondSymbols;
    private boolean compact;
    private int height;
    private int ink, paper, keyColor, function, accent, onAccent, stroke, ripple;
    private boolean highContrast;
    private String signature;
    private String enterLabel;
    private String shiftDescription;
    private View heldRepeatKey;
    private Runnable repeatAction;

    KeyboardPanel(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setGravity(Gravity.BOTTOM);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setFieldPolicy(EditorPolicy.Page basePage, boolean asciiOnly) {
        if (this.basePage != basePage || this.asciiOnly != asciiOnly) {
            cancelKeyRepeats();
            secondSymbols = false;
        }
        this.basePage = basePage;
        this.asciiOnly = asciiOnly;
    }

    void show(EditorPolicy.Page page, boolean shifted, boolean capsLocked, String actionLabel) {
        Context context = getContext();
        Configuration config = getResources().getConfiguration();
        if (asciiOnly && EditorPolicy.isNumericPage(basePage)) page = basePage;
        else if (asciiOnly && page == EditorPolicy.Page.KOREAN) page = EditorPolicy.Page.ENGLISH;
        if (page != currentPage) secondSymbols = false;
        currentPage = page;
        enterLabel = TextUtils.isEmpty(actionLabel) ? "엔터" : actionLabel;
        boolean dark = KeyboardOptions.isDark(context);
        highContrast = KeyboardOptions.highContrast(context);
        boolean numberRow = KeyboardOptions.numberRow(context) && isAlphabet(page);
        int percent = KeyboardOptions.heightPercent(context);
        String next = page + "|" + shifted + "|" + capsLocked + "|" + enterLabel + "|" + secondSymbols + "|" + dark + "|"
                + highContrast + "|" + percent + "|" + numberRow + "|" + config.screenHeightDp + "|"
                + config.screenWidthDp + "|" + config.fontScale + "|" + config.orientation + "|" + basePage + "|" + asciiOnly;
        if (next.equals(signature)) return;
        signature = next;
        cancelKeyRepeats();
        removeAllViews();
        compact = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        int rows = numberRow ? 5 : 4;
        int screen = config.screenHeightDp > 0 ? config.screenHeightDp : 640;
        int barHeight = compact ? 34 : 48;
        int available = Math.round(screen * (compact ? .61f : .56f)) - barHeight - 8;
        height = Math.max(24, Math.min(Math.round((compact ? 40 : 51) * percent / 100f), available / rows));
        palette(dark);
        setBackgroundColor(paper);
        setPadding(dp(2), 0, dp(2), dp(compact ? 2 : 5));
        toolbar(barHeight);
        if (numberRow) letters(row(), "1234567890", true);
        if (isAlphabet(page)) alphabet(page, shifted, capsLocked);
        else if (page == EditorPolicy.Page.SYMBOLS) symbols();
        else keypad(page);
    }

    private static boolean isAlphabet(EditorPolicy.Page page) {
        return page == EditorPolicy.Page.KOREAN || page == EditorPolicy.Page.ENGLISH;
    }

    private void palette(boolean dark) {
        paper = highContrast ? 0xff000000 : dark ? 0xff211f2a : 0xffe9e8ef;
        ink = dark || highContrast ? 0xfffcfaff : 0xff211f2b;
        keyColor = highContrast ? 0xff151515 : dark ? 0xff393640 : 0xffffffff;
        function = highContrast ? 0xff242424 : dark ? 0xff484350 : 0xffd5d1df;
        accent = highContrast ? 0xffffdf75 : dark ? 0xffd0bcff : 0xff51409d;
        onAccent = highContrast || dark ? 0xff201632 : 0xffffffff;
        stroke = highContrast ? 0xffffffff : dark ? 0xff504c5a : 0xffd0cdd7;
        ripple = dark || highContrast ? 0x55ffffff : 0x33000000;
    }

    private void toolbar(int barHeight) {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        addView(bar, new LayoutParams(-1, dp(barHeight)));
        String label;
        switch (currentPage) {
            case KOREAN: label = "한국어 · 두벌식"; break;
            case ENGLISH: label = "English · QWERTY"; break;
            case SYMBOLS: label = "기호"; break;
            case PHONE: label = "전화번호"; break;
            case DATE: label = "날짜 · 시간"; break;
            default: label = "숫자";
        }
        Button language = button(label, "@ime", label + ", 입력기 선택", 14, paper, ink, true);
        language.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        language.setPadding(dp(12), 0, dp(4), 0);
        bar.addView(language, new LayoutParams(0, -1, 1));
        if (EditorPolicy.isNumericPage(basePage) && currentPage != basePage) {
            String labelForKeypad = basePage == EditorPolicy.Page.DATE ? "날짜"
                    : basePage == EditorPolicy.Page.PHONE ? "전화" : "숫자";
            Button keypad = button(labelForKeypad, "@keypad", "원래 " + labelForKeypad + " 자판으로",
                    14, function, ink, false);
            bar.addView(keypad, new LayoutParams(dp(52), -1));
        }
        tool(bar, R.drawable.ic_previous, "커서 왼쪽", "@left");
        tool(bar, R.drawable.ic_next, "커서 오른쪽", "@right");
        tool(bar, R.drawable.ic_controls, "키보드 설정", "@settings");
    }

    private void tool(LinearLayout bar, int icon, String label, String command) {
        ImageButton b = new ImageButton(getContext());
        b.setImageResource(icon);
        b.setImageTintList(ColorStateList.valueOf(ink));
        b.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(label);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null, null));
        b.setOnClickListener(v -> listener.onKey(command));
        if ("@left".equals(command) || "@right".equals(command)) repeatWhileHeld(b, command);
        bar.addView(b, new LayoutParams(dp(48), -1));
    }

    private void alphabet(EditorPolicy.Page page, boolean shifted, boolean capsLocked) {
        boolean ko = page == EditorPolicy.Page.KOREAN;
        String[] chars = ko ? (shifted ? KOREAN_SHIFT : KOREAN) : ENGLISH;
        letters(row(), shifted ? chars[0].toUpperCase(Locale.ROOT) : chars[0], false);
        LinearLayout middle = row();
        spacer(middle, .5f);
        letters(middle, shifted ? chars[1].toUpperCase(Locale.ROOT) : chars[1], false);
        spacer(middle, .5f);
        LinearLayout last = row();
        String shiftLabel = ko ? "쌍자음" : "Shift";
        String state = "꺼짐";
        if (capsLocked) {
            shiftLabel = "잠금";
            state = "잠금";
        } else if (shifted) {
            shiftLabel = "한 번";
            state = "한 번 켜짐";
        }
        shiftDescription = (ko ? "쌍자음 전환, " : "대문자 전환, ") + state;
        action(last, shiftLabel, "@shift", shiftDescription, 1.5f, shifted);
        letters(last, shifted ? chars[2].toUpperCase(Locale.ROOT) : chars[2], false);
        action(last, "⌫", "@backspace", "지우기", 1.5f, false);
        LinearLayout bottom = row();
        action(bottom, "?123", "@symbols", "숫자와 기호", 1.45f, false);
        if (asciiOnly) literal(bottom, "@", 1.3f, false);
        else action(bottom, ko ? "ABC" : "한글", "@language", ko ? "영어로 전환" : "한국어로 전환", 1.3f, false);
        literal(bottom, ",", 0.8f, false);
        space(bottom, ko ? "스페이스" : "space", 3.8f);
        literal(bottom, ".", .8f, false);
        enter(bottom, 1.85f);
    }

    private void symbols() {
        String[] page = secondSymbols && asciiOnly ? ASCII_SYMBOLS : SYMBOLS[secondSymbols ? 1 : 0];
        letters(row(), page[0], false);
        letters(row(), page[1], false);
        LinearLayout third = row();
        action(third, secondSymbols ? "1/2" : "2/2", "@more", "기호 페이지 전환", 1.5f, false);
        letters(third, page[2], false);
        action(third, "⌫", "@backspace", "지우기", 1.5f, false);
        LinearLayout last = row();
        action(last, asciiOnly ? "ABC" : "가/ABC", "@symbols", "문자 자판으로", 2.1f, false);
        literal(last, ",", 1f, false);
        space(last, "스페이스", 4);
        literal(last, ".", 1f, false);
        enter(last, 1.9f);
    }

    private void keypad(EditorPolicy.Page page) {
        String[] grid = page == EditorPolicy.Page.PHONE
                ? new String[] {"123+", "456*", "789#", "0,;"}
                : page == EditorPolicy.Page.DATE ? new String[] {"123/", "456:", "789-", "0. "}
                : new String[] {"123+", "456-", "789.", "0, "};
        for (int i = 0; i < 4; i++) {
            LinearLayout r = row();
            if (i < 3) {
                letters(r, grid[i], false);
                if (i == 0) action(r, "⌫", "@backspace", "지우기", 1.35f, false);
                else if (i == 1) action(r, "←", "@left", "커서 왼쪽", 1.35f, false);
                else action(r, "→", "@right", "커서 오른쪽", 1.35f, false);
            } else {
                for (char c : grid[i].toCharArray()) {
                    if (c == ' ') space(r, "공백", 1);
                    else literal(r, String.valueOf(c), 1, false);
                }
                if (!asciiOnly) action(r, "가/ABC", "@language", "문자 자판으로", 1.35f, false);
                enter(r, asciiOnly ? 2.35f : 1.35f);
            }
        }
    }

    private void letters(LinearLayout r, String sequence, boolean numericRow) {
        for (char c : sequence.toCharArray()) literal(r, String.valueOf(c), 1, numericRow);
    }

    private void literal(LinearLayout r, String label, float weight, boolean auxiliary) {
        add(r, button(label, label, label, auxiliary ? 17 : 21, keyColor, ink, false), weight);
    }

    private void space(LinearLayout r, String label, float weight) {
        add(r, button(label, "@space", "공백", 14, keyColor, ink, false), weight);
    }

    private void enter(LinearLayout r, float weight) {
        String label = "↵".equals(enterLabel) ? "엔터" : enterLabel;
        String description = "엔터".equals(label) ? "엔터 키" : "엔터, " + label;
        action(r, label, "@enter", description, weight, true);
    }

    private void action(LinearLayout r, String label, String key, String desc, float weight, boolean active) {
        int font = label.equals("⌫") ? 23 : 15;
        add(r, button(label, key, desc, font, active ? accent : function, active ? onAccent : ink, false), weight);
    }

    private Button button(String label, String key, String desc, int font, int bg, int fg, boolean flat) {
        Button b = new Button(getContext());
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setIncludeFontPadding(false);
        b.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setTextColor(fg);
        // Weighted keys receive their width on the second measurement pass.
        // Use the known row height so labels also have a size on the first pass.
        float scaledFont = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, font,
                getResources().getDisplayMetrics());
        int rowHeight = flat ? (compact ? 34 : 48) : height;
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(scaledFont, dp(rowHeight) * .62f));
        b.setText(label);
        b.setContentDescription(desc);
        GradientDrawable face = new GradientDrawable();
        face.setColor(bg);
        face.setCornerRadius(dp(6));
        if (!flat) face.setStroke(dp(1), stroke);
        RippleDrawable pressed = new RippleDrawable(ColorStateList.valueOf(ripple), face, null);
        int dx = flat ? 0 : dp(1);
        int dy = flat ? 0 : dp(compact ? 1 : 2);
        b.setBackground(new InsetDrawable(pressed, dx, dy, dx, dy));
        b.setPadding(dx, dy, dx, dy);
        b.setOnClickListener(v -> {
            if ("@more".equals(key)) {
                secondSymbols = !secondSymbols;
                show(currentPage, false, false, enterLabel);
            } else {
                listener.onKey(key);
                if ("@shift".equals(key)) announceForAccessibility(shiftDescription);
            }
        });
        if ("@backspace".equals(key) || "@left".equals(key) || "@right".equals(key)) repeatWhileHeld(b, key);
        return b;
    }

    private void repeatWhileHeld(View button, String key) {
        Runnable repeat = new Runnable() {
            @Override public void run() {
                if (heldRepeatKey != button || !button.isPressed()
                        || !button.isAttachedToWindow() || !button.isShown()) return;
                listener.onKey(key);
                if (heldRepeatKey == button) button.postDelayed(this, 90);
            }
        };
        button.setOnLongClickListener(v -> {
            if (heldRepeatKey == button) repeat.run();
            else if (!button.isPressed()) listener.onKey(key); // Accessibility long-click.
            return true;
        });
        button.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelKeyRepeats();
                heldRepeatKey = button;
                repeatAction = repeat;
            } else if (heldRepeatKey == button && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                button.removeCallbacks(repeat);
                heldRepeatKey = null;
                repeatAction = null;
            }
            return false;
        });
    }

    void cancelKeyRepeats() {
        if (heldRepeatKey == null) return;
        heldRepeatKey.removeCallbacks(repeatAction);
        heldRepeatKey.cancelPendingInputEvents();
        heldRepeatKey.setPressed(false);
        heldRepeatKey = null;
        repeatAction = null;
    }

    @Override protected void onDetachedFromWindow() {
        cancelKeyRepeats();
        super.onDetachedFromWindow();
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setBaselineAligned(false);
        addView(row, new LayoutParams(-1, dp(height)));
        return row;
    }

    private void spacer(LinearLayout row, float weight) {
        add(row, new View(getContext()), weight);
    }

    private void add(LinearLayout row, View child, float weight) {
        row.addView(child, new LayoutParams(0, -1, weight));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
