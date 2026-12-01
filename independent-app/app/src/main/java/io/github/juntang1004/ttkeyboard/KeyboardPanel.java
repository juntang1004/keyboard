package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.Locale;
import java.util.ArrayList;

/** The visible keys and their hit areas share the same row geometry. */
final class KeyboardPanel extends LinearLayout {
    interface Listener {
        void onKey(String key);
        default View createImageClipboardPanel(Runnable close) { return null; }
        default void onTouchKey(String key, String alternative, float x, float y, boolean landscape) {
            if (alternative == null) onKey(key);
            else onKeyWithNeighbor(key, alternative);
        }
        default void onKeyWithNeighbor(String key, String alternative) { onKey(key); }
    }

    interface PracticeListener { void onSample(boolean recorded); }

    private static final String[] KOREAN = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final String[] KOREAN_SHIFT = {"ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", KOREAN[1], KOREAN[2]};
    private static final String[] ENGLISH = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[][] SYMBOLS = {
            {"+×÷=/_<>[]", "!@#$%^&*()", "-'\":;,?"},
            {"`~\\|{}€£¥₩", "°•○●□■♤♡♢♧", "☆▪¤《》¡¿"}
    };
    private static final String[][] ASCII_SYMBOLS = {
            {"+*-=/_<>[]", "!@#$%^&*()", "-'\":;,?"},
            {"`~\\|{}()[]", "0123456789", "@#$&*?!"}
    };
    private static final String[][] EMOJI = {
            {"😀", "😂", "😊", "😍", "😘", "😎", "😮", "😢", "😭", "😡"},
            {"👍", "👎", "👏", "🙌", "🙏", "👋", "👌", "✌️", "💪"},
            {"🎉", "✨", "🔥", "⭐", "💡", "✅", "🌈"}
    };

    private final Listener listener;
    private final TouchPointers pointers;
    private final ArrayList<TouchPointers.Cell> cells = new ArrayList<>();
    private final TouchSession touchSession = new TouchSession();
    private boolean privateField = true;
    private boolean shiftedLetters;
    private String suggestion;
    private LinearLayout suggestionStrip;
    private ImageButton clipboardButton, microphoneButton;
    private Bitmap recentClipboardImage;
    private View clipboardPanel;
    private Object clipboardToken;
    private String practiceKey;
    private PracticeListener practiceListener;
    private boolean practiceEditor;
    private TouchPointers.Cell suggestedTarget;
    private float suggestedX, suggestedY;
    private int suggestedActual, suggestedRevision;
    private long suggestedAt;
    private EditorPolicy.Page basePage = EditorPolicy.Page.KOREAN;
    private EditorPolicy.Page sourceTextPage = EditorPolicy.Page.KOREAN;
    private EditorPolicy.Page currentPage;
    private boolean asciiOnly;
    private boolean numericPin;
    private boolean numberRow;
    private boolean compact;
    private float height;
    private int ink, paper, keyColor, function, accent, onAccent, ripple;
    private boolean highContrast;
    private String signature;
    private String enterLabel;
    private String shiftDescription;
    private View heldRepeatKey;
    private Runnable repeatAction;

    KeyboardPanel(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        pointers = new TouchPointers(this);
        setOrientation(VERTICAL);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setGravity(Gravity.BOTTOM);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setPrivateField(boolean value) {
        if (value != privateField) cancelKeyRepeats();
        privateField = value;
        if (value) {
            recentClipboardImage = null;
            closeImageClipboard();
            setSuggestion(null);
        }
        updateToolAvailability();
    }

    private boolean toolsAllowed() {
        return !privateField && !EditorPolicy.isNumericPage(basePage) && !numericPin && !training() && !practiceEditor;
    }

    private void updateToolAvailability() {
        int visible = toolsAllowed() ? VISIBLE : GONE;
        if (microphoneButton != null) microphoneButton.setVisibility(visible);
        if (clipboardButton != null) clipboardButton.setVisibility(visible);
        if (!toolsAllowed() && suggestionStrip != null) suggestionStrip.removeAllViews();
    }

    void setRecentClipboardImage(Bitmap thumbnail) {
        Bitmap next = toolsAllowed() && thumbnail != null && !thumbnail.isRecycled() ? thumbnail : null;
        if (next == recentClipboardImage) return;
        recentClipboardImage = next;
        renderSuggestion();
    }

    void setSuggestion(String label) {
        String next = privateField || TextUtils.isEmpty(label) ? null : label;
        if (TextUtils.equals(suggestion, next)) return;
        suggestion = next;
        renderSuggestion();
    }

    private void renderSuggestion() {
        if (suggestionStrip == null) return;
        suggestionStrip.removeAllViews();
        if (clipboardPanel != null || !toolsAllowed()) return;
        if (suggestion == null) {
            if (recentClipboardImage == null || recentClipboardImage.isRecycled()) return;
            Button paste = button("붙여넣기", "@pasteimage", "최근 이미지 붙여넣기", 13, keyColor, ink, true);
            paste.setPadding(dp(4), 0, dp(4), 0);
            BitmapDrawable thumbnail = new BitmapDrawable(getResources(), recentClipboardImage);
            int extent = dp(20);
            float scale = (float) extent / Math.max(recentClipboardImage.getWidth(), recentClipboardImage.getHeight());
            thumbnail.setBounds(0, 0, Math.max(1, Math.round(recentClipboardImage.getWidth()*scale)),
                    Math.max(1, Math.round(recentClipboardImage.getHeight()*scale)));
            paste.setCompoundDrawablePadding(dp(3));
            paste.setCompoundDrawables(thumbnail, null, null, null);
            suggestionStrip.addView(paste, new LayoutParams(-2, dp(32)));
            return;
        }
        Button accept = button(suggestion, "@accept", "교정 제안 적용", 14, keyColor, ink, true);
        accept.setPadding(dp(7), 0, dp(7), 0);
        accept.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setText(accept.getText());
                info.setContentDescription("교정 제안 적용, " + accept.getText());
            }
        });
        suggestionStrip.addView(accept, new LayoutParams(-2, dp(32)));
    }

    void setFieldPolicy(EditorPolicy.Page basePage, boolean asciiOnly) {
        setFieldPolicy(basePage, asciiOnly, false);
    }

    void setFieldPolicy(EditorPolicy.Page basePage, boolean asciiOnly, boolean numericPin) {
        if (this.basePage != basePage || this.asciiOnly != asciiOnly || this.numericPin != numericPin) {
            cancelKeyRepeats();
        }
        this.basePage = basePage;
        this.asciiOnly = asciiOnly;
        this.numericPin = numericPin;
    }

    void setSourceTextPage(EditorPolicy.Page page) {
        if (isAlphabet(page)) sourceTextPage = page;
    }

    void show(EditorPolicy.Page page, boolean shifted, boolean capsLocked, String actionLabel, boolean secondSymbols) {
        Context context = getContext();
        Configuration config = getResources().getConfiguration();
        if (numericPin || (asciiOnly && EditorPolicy.isNumericPage(basePage))) page = basePage;
        else if (asciiOnly && (page == EditorPolicy.Page.KOREAN || page == EditorPolicy.Page.EMOJI))
            page = EditorPolicy.Page.ENGLISH;
        setSourceTextPage(page);
        currentPage = page;
        shiftedLetters = shifted || capsLocked;
        enterLabel = TextUtils.isEmpty(actionLabel) ? "엔터" : actionLabel;
        boolean dark = KeyboardOptions.isDark(context);
        highContrast = KeyboardOptions.highContrast(context);
        numberRow = KeyboardOptions.numberRow(context) && !EditorPolicy.isNumericPage(page);
        int percent = KeyboardOptions.heightPercent(context);
        String next = page + "|" + shifted + "|" + capsLocked + "|" + enterLabel + "|" + secondSymbols + "|" + dark + "|"
                + highContrast + "|" + percent + "|" + numberRow + "|" + config.screenHeightDp + "|"
                + config.screenWidthDp + "|" + config.fontScale + "|" + config.orientation + "|" + basePage + "|" + asciiOnly
                + "|" + numericPin + "|" + sourceTextPage;
        if (next.equals(signature)) return;
        signature = next;
        cancelButtonRepeat();
        closeImageClipboard();
        removeAllViews();
        compact = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        int rows = numberRow ? 5 : 4;
        int screen = config.screenHeightDp > 0 ? config.screenHeightDp : 640;
        int barHeight = 38;
        int available = Math.round(screen * (compact ? .61f : .56f)) - barHeight - 8;
        height = Math.max(24f, Math.min(54.5f * percent / 100f, available / (float) rows));
        palette(dark);
        setBackgroundColor(paper);
        setPadding(0, 0, 0, dp(compact ? 2 : 5));
        toolbar(barHeight);
        if (numberRow) letters(row(), "1234567890", true);
        if (numericPin) pinKeypad();
        else if (isAlphabet(page)) alphabet(page, shifted, capsLocked);
        else if (page == EditorPolicy.Page.SYMBOLS) symbols(secondSymbols);
        else if (page == EditorPolicy.Page.EMOJI) emoji();
        else keypad(page);
        if (!EditorPolicy.isNumericPage(page)) bottomRow();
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
        ripple = dark || highContrast ? 0x55ffffff : 0x33000000;
    }

    private void toolbar(int barHeight) {
        LinearLayout bar = new LinearLayout(getContext());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        addView(bar, new LayoutParams(-1, dp(barHeight)));
        if (!EditorPolicy.isNumericPage(basePage)) {
            LinearLayout leading = new LinearLayout(getContext());
            leading.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            bar.addView(leading, new LayoutParams(0, -1, 4));
            clipboardButton = tool(leading, R.drawable.ic_clipboard, "이미지 클립보드 열기", "@clipboard");
            // Mirror the four trailing cells, keeping the candidate on the full keyboard centerline.
            leading.addView(new View(getContext()), new LayoutParams(0, 1, 3));
        } else {
            clipboardButton = null;
        }
        suggestionStrip = new LinearLayout(getContext());
        suggestionStrip.setGravity(Gravity.CENTER);
        bar.addView(suggestionStrip, new LayoutParams(0, -1, 3));
        LinearLayout controls = new LinearLayout(getContext());
        controls.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        bar.addView(controls, new LayoutParams(0, -1, EditorPolicy.isNumericPage(basePage) ? 7 : 4));
        renderSuggestion();
        if (EditorPolicy.isNumericPage(basePage) && currentPage != basePage) {
            String labelForKeypad = basePage == EditorPolicy.Page.DATE ? "날짜"
                    : basePage == EditorPolicy.Page.PHONE ? "전화" : "숫자";
            Button keypad = button(labelForKeypad, "@keypad", "원래 " + labelForKeypad + " 자판으로",
                    14, function, ink, false);
            controls.addView(keypad, new LayoutParams(0, -1, 1));
        }
        microphoneButton = tool(controls, R.drawable.ic_voice, "음성 입력", "@voice");
        tool(controls, R.drawable.ic_previous, "커서 왼쪽", "@left");
        tool(controls, R.drawable.ic_next, "커서 오른쪽", "@right");
        tool(controls, R.drawable.ic_controls, "키보드 설정", "@settings");
        updateToolAvailability();
    }

    private ImageButton tool(LinearLayout bar, int icon, String label, String command) {
        ImageButton b = new ImageButton(getContext());
        b.setImageResource(icon);
        b.setImageTintList(ColorStateList.valueOf(ink));
        b.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(label);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), null, null));
        bindAction(b, command);
        bar.addView(b, new LayoutParams(0, -1, 1));
        return b;
    }

    private void toggleImageClipboard() {
        if (clipboardPanel != null) { closeImageClipboard(); return; }
        if (!toolsAllowed() || getChildCount() < 2) return;
        Object token = new Object();
        View content = listener.createImageClipboardPanel(() -> {
            if (token == clipboardToken) closeImageClipboard();
        });
        if (content == null || !toolsAllowed()) return;
        cancelKeyRepeats();
        int keyHeight = 0;
        for (int i = 1; i < getChildCount(); i++) {
            View row = getChildAt(i);
            keyHeight += row.getLayoutParams().height;
            row.setVisibility(GONE);
        }
        clipboardPanel = content;
        clipboardToken = token;
        addView(content, new LayoutParams(-1, keyHeight));
        clipboardButton.setContentDescription("이미지 클립보드 닫기");
        renderSuggestion();
        cells.clear();
    }

    void closeImageClipboard() {
        View content = clipboardPanel;
        if (content == null) return;
        clipboardPanel = null;
        clipboardToken = null;
        removeView(content);
        for (int i = 1; i < getChildCount(); i++) getChildAt(i).setVisibility(VISIBLE);
        if (clipboardButton != null) clipboardButton.setContentDescription("이미지 클립보드 열기");
        renderSuggestion();
        cells.clear();
        collectCells(this, 0, 0);
    }

    private void alphabet(EditorPolicy.Page page, boolean shifted, boolean capsLocked) {
        boolean ko = page == EditorPolicy.Page.KOREAN;
        String[] chars = ko ? (shifted ? KOREAN_SHIFT : KOREAN) : ENGLISH;
        firstRow(shifted ? chars[0].toUpperCase(Locale.ROOT) : chars[0]);
        LinearLayout middle = row();
        spacer(middle, .44f);
        letters(middle, shifted ? chars[1].toUpperCase(Locale.ROOT) : chars[1], false);
        spacer(middle, .44f);
        LinearLayout last = row();
        String state = capsLocked ? "잠금" : shifted ? "한 번 켜짐" : "꺼짐";
        shiftDescription = (ko ? "쌍자음 전환, " : "대문자 전환, ") + state;
        int icon = capsLocked ? R.drawable.ic_key_caps : shifted ? R.drawable.ic_key_shift_on : R.drawable.ic_key_shift;
        iconKey(last, icon, "@shift", shiftDescription, 1.44f, shifted ? accent : function, shifted ? onAccent : ink);
        letters(last, shifted ? chars[2].toUpperCase(Locale.ROOT) : chars[2], false);
        deleteKey(last);
    }

    private void symbols(boolean secondSymbols) {
        String[] page = (asciiOnly ? ASCII_SYMBOLS : SYMBOLS)[secondSymbols ? 1 : 0];
        firstRow(page[0]);
        letters(row(), page[1], false);
        LinearLayout last = row();
        action(last, secondSymbols ? "2/2" : "1/2", "@more", "기호 페이지 전환", 1.44f, false);
        letters(last, page[2], false);
        deleteKey(last);
    }

    private void emoji() {
        firstRow(EMOJI[0]);
        LinearLayout middle = row();
        spacer(middle, .44f);
        for (String glyph : EMOJI[1]) literal(middle, glyph, 1, false);
        spacer(middle, .44f);
        LinearLayout last = row();
        literal(last, "❤️", 1.44f, false);
        for (String glyph : EMOJI[2]) literal(last, glyph, 1, false);
        deleteKey(last);
    }

    private void firstRow(String labels) {
        String[] keys = new String[labels.length()];
        for (int i = 0; i < labels.length(); i++) keys[i] = String.valueOf(labels.charAt(i));
        firstRow(keys);
    }

    private void firstRow(String[] labels) {
        LinearLayout row = row();
        for (int i = 0; i < labels.length; i++) {
            String label = labels[i];
            Button key = button(label, label, label, 21, keyColor, ink, false);
            if (!numberRow) {
                String digit = String.valueOf((i + 1) % 10);
                key.setOnLongClickListener(v -> {
                    activate(v, digit);
                    return true;
                });
                key.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(view, info);
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                                AccessibilityNodeInfo.ACTION_LONG_CLICK, "숫자 " + digit + " 입력"));
                    }
                });
                watchHeldKey(key, null);
            }
            add(row, key, 1);
        }
    }

    private void bottomRow() {
        LinearLayout bottom = row();
        boolean onSymbols = currentPage == EditorPolicy.Page.SYMBOLS;
        boolean onEmoji = currentPage == EditorPolicy.Page.EMOJI;
        boolean sourceKorean = !asciiOnly && sourceTextPage == EditorPolicy.Page.KOREAN;
        String mode = onSymbols ? (sourceKorean ? "가" : "ABC") : "#!1";
        action(bottom, mode, "@symbols", onSymbols ? "문자 자판으로" : "숫자와 기호", 128, false);
        if (asciiOnly) {
            literal(bottom, "@", 104, false);
            literal(bottom, "/", 104, false);
        } else {
            action(bottom, "한/영", "@language", sourceKorean ? "영어로 전환" : "한국어로 전환", 104, false);
            iconKey(bottom, R.drawable.ic_emoji, "@emoji", onEmoji ? "이모지 닫기" : "이모지 자판",
                    104, onEmoji ? accent : function, onEmoji ? onAccent : ink);
        }
        space(bottom, 408);
        literal(bottom, ".", 104, false);
        enter(bottom, 152);
    }

    private void deleteKey(LinearLayout row) {
        iconKey(row, R.drawable.ic_key_delete, "@backspace", "지우기", 1.44f, function, ink);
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
                if (i == 0) iconKey(r, R.drawable.ic_key_delete, "@backspace", "지우기", 1.35f, function, ink);
                else if (i == 1) action(r, "←", "@left", "커서 왼쪽", 1.35f, false);
                else action(r, "→", "@right", "커서 오른쪽", 1.35f, false);
            } else {
                for (char c : grid[i].toCharArray()) {
                    if (c == ' ') space(r, 1);
                    else literal(r, String.valueOf(c), 1, false);
                }
                if (!asciiOnly) action(r, "가/ABC", "@language", "문자 자판으로", 1.35f, false);
                enter(r, asciiOnly ? 2.35f : 1.35f);
            }
        }
    }

    private void pinKeypad() {
        letters(row(), "123", false);
        letters(row(), "456", false);
        letters(row(), "789", false);
        LinearLayout last = row();
        iconKey(last, R.drawable.ic_key_delete, "@backspace", "지우기", 1, function, ink);
        literal(last, "0", 1, false);
        enter(last, 1);
    }

    private void letters(LinearLayout r, String sequence, boolean numericRow) {
        for (char c : sequence.toCharArray()) literal(r, String.valueOf(c), 1, numericRow);
    }

    private void literal(LinearLayout r, String label, float weight, boolean auxiliary) {
        add(r, button(label, label, label, auxiliary ? 17 : 21, keyColor, ink, false), weight);
    }

    private void space(LinearLayout r, float weight) {
        iconKey(r, R.drawable.ic_key_space, "@space", "공백", weight, keyColor, ink);
    }

    private void enter(LinearLayout r, float weight) {
        String label = "↵".equals(enterLabel) ? "엔터" : enterLabel;
        String description = "엔터".equals(label) ? "엔터 키" : "엔터, " + label;
        iconKey(r, R.drawable.ic_key_return, "@enter", description, weight, accent, onAccent);
    }

    private void action(LinearLayout r, String label, String key, String desc, float weight, boolean active) {
        int font = label.equals("한/영") ? 12 : 15;
        add(r, button(label, key, desc, font, active ? accent : function, active ? onAccent : ink, false), weight);
    }

    private void iconKey(LinearLayout row, int resource, String key, String description,
                         float weight, int background, int foreground) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(resource);
        button.setImageTintList(ColorStateList.valueOf(foreground));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        styleKey(button, key, description, background, false);
        add(row, button, weight);
    }

    private Button button(String label, String key, String desc, int font, int bg, int fg, boolean flat) {
        Button b = new Button(getContext());
        b.setMinWidth(0);
        b.setMinHeight(0);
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
        float rowHeight = flat ? 38 : height;
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(scaledFont, dp(rowHeight) * .62f));
        b.setText(label);
        styleKey(b, key, desc, bg, flat);
        return b;
    }

    private void styleKey(View b, String key, String desc, int bg, boolean flat) {
        b.setContentDescription(desc);
        b.setStateListAnimator(null);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        GradientDrawable face = new GradientDrawable();
        face.setColor(bg);
        face.setCornerRadius(dp(6));
        if (!flat && highContrast) face.setStroke(dp(1), 0xffffffff);
        RippleDrawable pressed = new RippleDrawable(ColorStateList.valueOf(ripple), face, null);
        int dx = flat ? 0 : dp(2.25f);
        int dy = flat ? 0 : dp(3.25f);
        b.setBackground(new InsetDrawable(pressed, dx, dy, dx, dy));
        b.setPadding(dx, dy, dx, dy);
        bindAction(b, key);
    }

    private void bindAction(View b, String key) {
        b.setTag(key);
        b.setSoundEffectsEnabled(false);
        b.setHapticFeedbackEnabled(false);
        b.setOnClickListener(v -> activate(v, key));
        if ("@backspace".equals(key) || "@left".equals(key) || "@right".equals(key)) repeatWhileHeld(b, key);
    }

    private void activate(View button, String key) {
        // An accessibility click from the old panel can arrive after the editor has changed.
        if (numericPin && !pinKeyAllowed(key)) return;
        if (training()) return;
        if ("@voice".equals(key) || "@clipboard".equals(key) || "@pasteimage".equals(key)) {
            if (!toolsAllowed()) return;
            if ("@pasteimage".equals(key) && (recentClipboardImage == null || suggestion != null
                    || clipboardPanel != null || button.getParent() != suggestionStrip)) return;
            KeyFeedback.play(button, key);
            if ("@clipboard".equals(key)) toggleImageClipboard();
            else {
                if ("@voice".equals(key)) closeImageClipboard();
                listener.onKey(key);
            }
            return;
        }
        if (!"@accept".equals(key)) suggestedTarget = null;
        KeyFeedback.play(button, key);
        listener.onKey(key);
        if ("@shift".equals(key)) announceForAccessibility(shiftDescription);
    }

    private static boolean pinKeyAllowed(String key) {
        if (key.length() == 1) return key.charAt(0) >= '0' && key.charAt(0) <= '9';
        switch (key) {
            case "@backspace": case "@enter": case "@left": case "@right": case "@ime": case "@settings":
                return true;
            default:
                return false;
        }
    }

    private void repeatWhileHeld(View button, String key) {
        Runnable repeat = new Runnable() {
            @Override public void run() {
                if (heldRepeatKey != button || !button.isPressed()
                        || !button.isAttachedToWindow() || !button.isShown()) return;
                activate(button, key);
                if (heldRepeatKey == button) button.postDelayed(this, 90);
            }
        };
        button.setOnLongClickListener(v -> {
            if (heldRepeatKey == button) repeat.run();
            else if (!button.isPressed()) activate(button, key); // Accessibility long-click.
            return true;
        });
        watchHeldKey(button, repeat);
    }

    private void watchHeldKey(View button, Runnable repeat) {
        button.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                cancelButtonRepeat();
                heldRepeatKey = button;
                repeatAction = repeat;
            } else if (heldRepeatKey == button && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                if (repeat != null) button.removeCallbacks(repeat);
                heldRepeatKey = null;
                repeatAction = null;
            }
            return false;
        });
    }

    void cancelKeyRepeats() {
        pointers.cancel();
        clearTouchContext();
        cancelButtonRepeat();
    }

    void clearTouchContext() {
        touchSession.clear();
        suggestedTarget = null;
    }

    void finishTouchInput() {
        if (!privateField && !practiceEditor && !training()) touchSession.finish(getContext());
        else touchSession.clear();
    }

    private void cancelButtonRepeat() {
        if (heldRepeatKey == null) return;
        if (repeatAction != null) heldRepeatKey.removeCallbacks(repeatAction);
        heldRepeatKey.cancelPendingInputEvents();
        heldRepeatKey.setPressed(false);
        heldRepeatKey = null;
        repeatAction = null;
    }

    @Override protected void onDetachedFromWindow() {
        cancelKeyRepeats();
        super.onDetachedFromWindow();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        cells.clear();
        collectCells(this, 0, 0);
    }

    private void collectCells(android.view.ViewGroup group, int left, int top) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != VISIBLE) continue;
            int x = left + child.getLeft(), y = top + child.getTop();
            if (child instanceof android.view.ViewGroup) {
                collectCells((android.view.ViewGroup) child, x, y);
            } else if (child.getTag() instanceof String && child.getWidth() > 0 && child.getHeight() > 0) {
                String key = (String) child.getTag();
                int letter = letterIndex(currentPage, key);
                // Digit alternatives are attached only to the first physical typing row.
                int position = group.getParent() == this ? indexOfChild(group) : -1;
                boolean digitShortcut = position == 1 && !numberRow && !EditorPolicy.isNumericPage(currentPage);
                String digit = digitShortcut ? String.valueOf((i + 1) % 10) : null;
                cells.add(new TouchPointers.Cell(child, key, currentPage, letter, digit,
                        new Rect(x, y, x + child.getWidth(), y + child.getHeight())));
            }
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return clipboardPanel == null ? pointers.dispatch(event) : super.dispatchTouchEvent(event);
    }

    TouchPointers.Cell cellAt(float x, float y) {
        for (TouchPointers.Cell c : cells) if (c.bounds.contains((int) Math.floor(x), (int) Math.floor(y))) return c;
        return null;
    }

    static int letterIndex(EditorPolicy.Page language, String key) {
        if (!isAlphabet(language) || key == null || key.length() != 1) return -1;
        char letter = Character.toLowerCase(key.charAt(0));
        String[] rows = language == EditorPolicy.Page.ENGLISH ? ENGLISH : KOREAN;
        int offset = 0;
        for (int r = 0; r < rows.length; r++) {
            int col = rows[r].indexOf(letter);
            if (col < 0 && language == EditorPolicy.Page.KOREAN) col = KOREAN_SHIFT[r].indexOf(letter);
            if (col >= 0) return offset + col;
            offset += rows[r].length();
        }
        return -1;
    }

    static String unshiftedLetters(EditorPolicy.Page page) {
        String[] rows = page == EditorPolicy.Page.KOREAN ? KOREAN : ENGLISH;
        return rows[0] + rows[1] + rows[2];
    }

    private String letterGlyph(int letter) {
        String[] rows = currentPage == EditorPolicy.Page.ENGLISH ? ENGLISH : shiftedLetters ? KOREAN_SHIFT : KOREAN;
        for (String row : rows) {
            if (letter < row.length()) {
                char glyph = row.charAt(letter);
                return String.valueOf(shiftedLetters ? Character.toUpperCase(glyph) : glyph);
            }
            letter -= row.length();
        }
        throw new IllegalArgumentException("letter index");
    }

    void touchAction(View view, String key) {
        activate(view.isAttachedToWindow() ? view : this, key);
    }

    TouchPointers.Cell holdTarget(TouchPointers.Cell raw, float x, float y) {
        if (privateField || raw.page != currentPage || !isAlphabet(currentPage) || !TouchLearning.enabled(getContext()))
            return raw;
        int index = TouchGeometry.index(currentPage, raw.key);
        if (index < 0) return raw;
        RectF region = TouchGeometry.bounds(index);
        return mappedCell(raw, region.centerX() + raw.x(x) * region.width(), region.centerY() + raw.y(y));
    }

    void holdAction(TouchPointers.Cell raw, TouchPointers.Cell target, float x, float y, String key, boolean first) {
        if (first && "@backspace".equals(key) && !privateField && !practiceEditor
                && raw.page == currentPage && isAlphabet(currentPage) && TouchLearning.enabled(getContext())) {
            int index = TouchGeometry.index(currentPage, raw.key);
            if (index >= 0) {
                RectF bounds = TouchGeometry.bounds(index);
                touchSession.touch(getContext(), currentPage, compact, TouchGeometry.DELETE, index,
                        bounds.centerX() + raw.x(x) * bounds.width(), bounds.centerY() + raw.y(y));
            }
        } else {
            // A repeated delete no longer has a reliable one-to-one correspondence to the next tap.
            touchSession.clear();
        }
        touchAction(target.view, key);
    }

    private TouchPointers.Cell mappedCell(TouchPointers.Cell raw, float gx, float gy) {
        int target = TouchHistory.pickCurrent(getContext(), currentPage, compact, gx, gy);
        if (target >= 0 && target != TouchGeometry.index(currentPage, raw.key))
            for (TouchPointers.Cell cell : cells)
                if (TouchGeometry.index(currentPage, cell.key) == target) return cell;
        return raw;
    }

    void touchTap(TouchPointers.Cell hit, float x, float y) {
        if (training()) {
            samplePractice(hit, x, y);
            return;
        }
        if (hit.page != currentPage) {
            // A preceding pointer switched pages. Deliver the key the user actually saw at touch-down.
            touchAction(hit.view, hit.key);
            return;
        }
        boolean eligible = !privateField && isAlphabet(currentPage) && TouchLearning.enabled(getContext());
        int raw = !privateField && isAlphabet(currentPage) ? TouchGeometry.index(currentPage, hit.key) : -1;
        TouchPointers.Cell alternative = spaceNeighbor(hit, x, y);
        float gx = Float.NaN, gy = Float.NaN;
        TouchPointers.Cell chosen = hit;
        if (raw >= 0) {
            RectF rect = TouchGeometry.bounds(raw);
            gx = rect.centerX() + hit.x(x) * rect.width();
            gy = rect.centerY() + hit.y(y);
        }
        if (eligible && raw >= 0) {
            chosen = mappedCell(hit, gx, gy);
            int typed = TouchGeometry.index(currentPage, chosen.key);
            if (practiceEditor) {
                recordPractice(TouchGeometry.index(currentPage, practiceKey), typed, gx, gy);
            } else {
                touchSession.touch(getContext(), currentPage, compact, typed, raw, gx, gy, alternative == null);
            }
        } else {
            touchSession.clear();
        }
        String key = chosen.letter >= 0 ? letterGlyph(chosen.letter) : chosen.key;
        if (alternative != null && chosen == hit) {
            suggestedTarget = eligible && !practiceEditor ? alternative : null;
            suggestedX = gx;
            suggestedY = gy;
            suggestedActual = raw;
            if (suggestedTarget != null) suggestedRevision = TouchLearning.revision(getContext());
            suggestedAt = android.os.SystemClock.uptimeMillis();
            KeyFeedback.play(hit.view.isAttachedToWindow() ? hit.view : this, key);
            listener.onTouchKey(key, alternative.key, gx, gy, compact);
        } else if (!privateField && currentPage == EditorPolicy.Page.KOREAN && chosen == hit
                && (key.length() == 1 || "@space".equals(key))) {
            KeyFeedback.play(chosen.view.isAttachedToWindow() ? chosen.view : this, key);
            listener.onTouchKey(key, null, gx, gy, compact);
        } else {
            touchAction(chosen.view, key);
        }
    }

    private TouchPointers.Cell spaceNeighbor(TouchPointers.Cell hit, float x, float y) {
        if (privateField || hit.page != EditorPolicy.Page.KOREAN || currentPage != hit.page) return null;
        boolean space = "@space".equals(hit.key);
        if ((!space && !nearSpaceLetter(hit.key)) || (space ? hit.y(y) > -.32f : hit.y(y) < .32f)) return null;
        for (TouchPointers.Cell c : cells) {
            if (space ? !nearSpaceLetter(c.key) : !"@space".equals(c.key)) continue;
            if (x >= c.bounds.left && x < c.bounds.right && Math.abs(c.y(y)) < .70f) return c;
        }
        return null;
    }

    private static boolean nearSpaceLetter(String key) { return key.length() == 1 && "ㅊㅍㅠㅜ".contains(key); }

    void confirmSuggestedTouch(String intendedKey) {
        TouchPointers.Cell target = suggestedTarget;
        suggestedTarget = null;
        if (privateField || target == null || target.page != currentPage || !target.key.equals(intendedKey)
                || suggestedRevision != TouchLearning.revision(getContext())
                || android.os.SystemClock.uptimeMillis() - suggestedAt > 15000) return;
        touchSession.clear();
        TouchHistory.record(getContext(), currentPage, compact, TouchGeometry.index(currentPage, target.key),
                suggestedActual, suggestedX, suggestedY, TouchHistory.Source.CORRECTION);
    }

    void setTrainingTarget(String target) {
        practiceEditor = true;
        practiceKey = target;
        updateToolAvailability();
    }

    void setPractice(String target, PracticeListener callback) {
        practiceKey = target;
        practiceListener = callback;
        updateToolAvailability();
    }

    boolean training() { return practiceListener != null; }

    private void samplePractice(TouchPointers.Cell hit, float x, float y) {
        int actual = TouchGeometry.index(currentPage, hit.key);
        int wanted = TouchGeometry.index(currentPage, practiceKey);
        boolean ok = false;
        if (!privateField && hit.page == currentPage && actual >= 0 && wanted >= 0) {
            RectF r = TouchGeometry.bounds(actual);
            ok = recordPractice(wanted, actual, r.centerX() + hit.x(x) * r.width(), r.centerY() + hit.y(y));
        }
        if (ok) KeyFeedback.play(hit.view, hit.key);
        practiceListener.onSample(ok);
    }

    private boolean recordPractice(int wanted, int actual, float x, float y) {
        if (!TouchGeometry.valid(wanted)) return false;
        RectF r = TouchGeometry.bounds(wanted);
        if (x < r.left - 1 || x > r.right + 1 || y < r.top - 1 || y > r.bottom + 1) return false;
        return TouchHistory.record(getContext(), currentPage, compact, wanted, actual, x, y, TouchHistory.Source.PRACTICE);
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

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
