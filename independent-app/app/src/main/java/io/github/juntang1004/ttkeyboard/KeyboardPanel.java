package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;

/** The visible keys and their hit areas share the same row geometry. */
final class KeyboardPanel extends LinearLayout {
    interface Listener {
        void onKey(String key);
        /** Clipboard panel (DOROK ClipPanel); {@code close} closes it from inside. */
        default View createClipboardPanel(Runnable close) { return null; }
        /** Sketch panel (DOROK SketchPanel) with its own 완료 row; compact height = the key area. */
        default View createSketchPanel(Runnable close, int keyboardHeight) { return null; }
        /**
         * Explicit toolbar/edit/phrase interaction only: finishes composition, clears suggestions
         * and returns the editor (DOROK Ext.finishComposing + getCurrentInputConnection), or null
         * when tools may not touch this field.
         */
        default InputConnection toolConnection() { return null; }
        default boolean trainingEditor() { return false; }
        default void onTouchKey(String key, String alternative, float x, float y, boolean landscape) {
            if (alternative == null) onKey(key);
            else onKeyWithNeighbor(key, alternative);
        }
        default void onRemappedTouchKey(String key, float rawX, boolean landscape) { onKey(key); }
        default void onKeyWithNeighbor(String key, String alternative) { onKey(key); }
    }

    enum Tool { PHRASES, CLIPBOARD, SKETCH }

    boolean splitKeyLayout() { return splitKeys; }

    private static final String[] KOREAN = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final String[] KOREAN_SHIFT = {"ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", KOREAN[1], KOREAN[2]};

    static String horizontalVowels(char key, boolean shifted) {
        String[] rows = shifted || key == 'ㅒ' || key == 'ㅖ' ? KOREAN_SHIFT : KOREAN;
        for (String row : rows) {
            int at = row.indexOf(key);
            if (at < 0) continue;
            StringBuilder vowels = new StringBuilder(2);
            if (at > 0 && BrokenWordCorrection.isVowel(row.charAt(at - 1))) vowels.append(row.charAt(at - 1));
            if (at + 1 < row.length() && BrokenWordCorrection.isVowel(row.charAt(at + 1))) vowels.append(row.charAt(at + 1));
            return vowels.toString();
        }
        return "";
    }
    private static final String[] ENGLISH = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[][] SYMBOLS = {
            {"%=&·*_+-<>", "!@#:;^/()", "'\"~♡.,?"},
            {"≠₩÷×$¥|\\{}", "○●□■※☆★[]", "←↑↓→↔≪≫"}
    };
    private static final String[][] ASCII_SYMBOLS = {
            {"+*-=/_<>[]", "!@#$%^&*()", "-'\":;,?"},
            {"`~\\|{}()[]", "0123456789", "@#$&*?!"}
    };
    private static final String[][] LETTER_ALTERNATES = {
            {"%", "=", "&", "·", "*", "_", "+", "-", "<", ">"},
            {"!", "@", "#", ":", ";", "^", "/", "(", ")"},
            {"'", "\"", "~`", "♡", ".", ",", "?"}
    };
    private static final String[][][] SYMBOL_ALTERNATES = {
            {{"", "", "", "", "±", "", "", "", "", ""}, null, {"°", "", "`", "", "…", "", ""}},
            {{"", "", "", "", "£", "€", "§", "", "≤", "≥"},
                    {"", "", "", "", "", "♪", "♩", "「", "」"}, null}
    };

    private final Listener listener;
    private final TouchPointers pointers;
    private final AlternateKeys alternateKeys;
    private final ArrayList<TouchPointers.Cell> cells = new ArrayList<>();
    private final TouchSession touchSession = new TouchSession();
    private boolean privateField = true;
    private boolean searchTools, searchClipboard;
    private boolean selectionToolbar;
    private boolean sketchToolbar;
    private boolean shiftedLetters;
    private boolean renderedShift, renderedCaps;
    private ImageButton shiftKey;
    private final List<AlternateKeys.Key> alphabetKeys = new ArrayList<>();
    private String suggestion;
    // DOROK Ext.buildToolbar views
    private LinearLayout toolbar;
    private View tbClip, tbMsg, tbSketch, tbMic, tbUndo, tbSettings;
    private TextView tbFix, tbChip;
    private boolean correctionApplied, holdCorrectionSlot;
    private ToolPanels tools;
    private ImageClipboardController.Chip clipChip;
    private View toolPanel;
    private EmojiPanel emojiPanel;
    private Tool openTool;
    private Object toolToken;
    private boolean passthru;
    private final android.util.SparseArray<View> trainerPresses = new android.util.SparseArray<>();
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
    private boolean alternateHints;
    private boolean splitKeys;
    private boolean compact;
    private float height;
    private int ink, paper, keyColor, function, accent, onAccent, ripple;
    private int pressedColor, hintColor, toolFill, toolAccent;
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
        alternateKeys = new AlternateKeys(this, (view, key) -> activate(view, key, false));
        setOrientation(VERTICAL);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setGravity(Gravity.BOTTOM);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setPrivateField(boolean value) {
        setEditorAccess(value, false, false, false);
    }

    void setEditorAccess(boolean value, boolean selection, boolean searchTools, boolean searchClipboard) {
        if (value != privateField || selection != selectionToolbar) cancelKeyRepeats();
        privateField = value;
        selectionToolbar = value && selection;
        this.searchTools = searchTools;
        this.searchClipboard = searchClipboard;
        if (value) {
            if (emojiPanel != null) emojiPanel.hideRecent();
            if (!selectionToolbar && !searchClipboard) clipChip = null;
            if (!searchTools) setSuggestion(null);
        }
        updateToolAvailability();
    }

    private boolean toolsAllowed() {
        return (listener.trainingEditor() || !privateField || searchTools) && !EditorPolicy.isNumericPage(basePage)
                && !numericPin;
    }

    private boolean mediaToolsAllowed() {
        return toolsAllowed() && (!privateField || searchClipboard || listener.trainingEditor());
    }

    private boolean clipboardAllowed() {
        return mediaToolsAllowed() || selectionToolbar && !EditorPolicy.isNumericPage(basePage) && !numericPin;
    }

    /** The photo editor uses the same toolbar while its original input field is paused. */
    void showSketchToolbar() {
        sketchToolbar = true;
        selectionToolbar = true;
        highContrast = KeyboardOptions.highContrast(getContext());
        palette(KeyboardOptions.isDark(getContext()));
        setBackgroundColor(paper);
        toolbar(ToolbarOptions.scale(getContext()));
        ToolPanels.deepNoFocus(toolbar);
        markSketchToolbar(false);
    }

    void markSketchToolbar(boolean clipboard) {
        markTool(tbSketch, !clipboard, "스케치");
        markTool(tbClip, clipboard, "클립보드");
    }

    private boolean toolAllowed(Tool tool) {
        if (tool == Tool.CLIPBOARD) return clipboardAllowed();
        return tool == Tool.SKETCH ? mediaToolsAllowed() : toolsAllowed();
    }

    private boolean option(String key) { return ToolbarOptions.on(getContext(), key); }

    /** Ext.applyLayoutOptions() visibility plus the field's privacy guard. */
    private void updateToolAvailability() {
        boolean allowed = toolsAllowed();
        boolean showTools = clipboardAllowed();
        if (openTool != null && !toolAllowed(openTool)) closeTools();
        setToolbarButton(tbMsg, (allowed || showTools) && option(ToolbarOptions.PHRASES), allowed);
        setToolbarButton(tbClip, showTools && option(ToolbarOptions.CLIPBOARD), showTools);
        setToolbarButton(tbSketch, showTools && option(ToolbarOptions.SKETCH), mediaToolsAllowed() || sketchToolbar);
        setToolbarButton(tbMic, (allowed || showTools) && option(ToolbarOptions.MIC), allowed);
        setToolbarButton(tbUndo, allowed && option(ToolbarOptions.UNDO), allowed);
        setShown(tbSettings, option(ToolbarOptions.SETTINGS));
        if (toolbar != null) {
            boolean visible = tbMsg.getVisibility() == VISIBLE
                    || tbClip.getVisibility() == VISIBLE || tbSketch.getVisibility() == VISIBLE
                    || tbMic.getVisibility() == VISIBLE || tbUndo.getVisibility() == VISIBLE
                    || tbSettings.getVisibility() == VISIBLE;
            setShown(toolbar, visible || searchTools || EditorPolicy.isNumericPage(basePage) && currentPage != basePage);
        }
        renderChips();
    }

    private static void setShown(View v, boolean shown) {
        if (v == null) return;
        int visibility = shown ? VISIBLE : GONE;
        if (v.getVisibility() != visibility) v.setVisibility(visibility);
    }

    private static void setToolbarButton(View button, boolean shown, boolean enabled) {
        if (button == null) return;
        setShown(button, shown);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .52f);
    }

    /** The clipboard worker's chip (Ext.refreshClipChip state): label, 20dp thumbnail, image flag. */
    void setClipboardChip(ImageClipboardController.Chip chip) {
        ImageClipboardController.Chip next = clipboardAllowed() ? chip : null;
        if (next == clipChip) return;
        clipChip = next;
        renderChips();
    }

    void setSuggestion(String label) {
        setCorrection(label, false, false, false);
    }

    private boolean combinedCorrection;

    void setCorrection(String label, boolean applied, boolean hold, boolean combined) {
        String next = (privateField && !searchTools) || TextUtils.isEmpty(label) ? null : label;
        boolean multiline = next != null && combined;
        if (TextUtils.equals(suggestion, next) && correctionApplied == applied
                && holdCorrectionSlot == hold && combinedCorrection == multiline) return;
        suggestion = next;
        correctionApplied = applied;
        holdCorrectionSlot = hold;
        combinedCorrection = multiline;
        renderChips();
    }

    /** Ext.showFix() + Ext.refreshClipChip(): the correction chip wins; the copy chip hides behind it. */
    private void renderChips() {
        if (tbFix == null || tbChip == null) return;
        boolean allowed = toolsAllowed();
        boolean fix = allowed && suggestion != null;
        int desiredLines = combinedCorrection ? 2 : 1;
        if (tbFix.getMaxLines() != desiredLines) {
            tbFix.setSingleLine(!combinedCorrection);
            tbFix.setMaxLines(desiredLines);
            tbFix.setEllipsize(combinedCorrection ? TextUtils.TruncateAt.END : TextUtils.TruncateAt.START);
            tbFix.setTextSize(TypedValue.COMPLEX_UNIT_SP, combinedCorrection ? 11.5f : 13);
            tbFix.getLayoutParams().height = combinedCorrection
                    ? Math.min(tools.dp(34), toolbar.getLayoutParams().height - toolbar.getPaddingTop())
                    : tools.dp(26);
            tbFix.requestLayout();
        }
        if (fix && !TextUtils.equals(suggestion, tbFix.getText())) tbFix.setText(suggestion);
        tbFix.setClickable(!correctionApplied && !holdCorrectionSlot);
        setShown(tbFix, fix);
        ImageClipboardController.Chip chip = clipChip;
        boolean show = clipboardAllowed() && !fix && !holdCorrectionSlot && chip != null && option(ToolbarOptions.CLIP_CHIP)
                && option(ToolbarOptions.CLIPBOARD);
        if (show) {
            if (!TextUtils.equals(chip.label, tbChip.getText())) tbChip.setText(chip.label);
            if (chip.thumbnail != null && !chip.thumbnail.isRecycled()) {
                BitmapDrawable d = new BitmapDrawable(getResources(), chip.thumbnail);
                d.setBounds(0, 0, tools.dp(20), tools.dp(20));
                tbChip.setCompoundDrawablePadding(tools.dp(3));
                tbChip.setCompoundDrawables(d, null, null, null);
            } else {
                tbChip.setCompoundDrawables(null, null, null, null);
            }
            tbChip.setContentDescription(selectionToolbar && !sketchToolbar ? "최근 복사 · 클립보드 열기"
                    : chip.image ? "최근 이미지 붙여넣기" : "최근 복사 붙여넣기, " + chip.label);
        } else {
            tbChip.setCompoundDrawables(null, null, null, null);
        }
        setShown(tbChip, show);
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
        updateToolAvailability();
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
        alternateHints = KeyboardOptions.alternateHints(context);
        boolean tallNumberRow = KeyboardOptions.tallNumberRow(context);
        int percent = KeyboardOptions.heightPercent(context);
        String next = page + "|" + enterLabel + "|" + secondSymbols + "|" + dark + "|"
                + highContrast + "|" + percent + "|" + numberRow + "|" + tallNumberRow + "|" + alternateHints + "|"
                + config.screenHeightDp + "|"
                + config.screenWidthDp + "|" + config.fontScale + "|" + config.orientation + "|" + basePage + "|" + asciiOnly
                + "|" + numericPin + "|" + sourceTextPage + "|" + ToolbarOptions.prefs(context).getAll();
        if (next.equals(signature)) {
            if (shiftKey != null && (renderedShift != shifted || renderedCaps != capsLocked))
                updateShiftKeys(shifted, capsLocked);
            updateToolAvailability();
            return;
        }
        signature = next;
        cancelButtonRepeat();
        alternateKeys.dismiss();
        closeTools();
        removeAllViews();
        cells.clear();
        alphabetKeys.clear();
        shiftKey = null;
        emojiPanel = null;
        compact = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        splitKeys = !EditorPolicy.isNumericPage(page)
                && config.screenWidthDp >= 600 && config.screenHeightDp >= 480;
        int rows = numberRow ? 5 : 4;
        int screen = config.screenHeightDp > 0 ? config.screenHeightDp : 640;
        float scale = ToolbarOptions.scale(context);
        int barHeight = ToolbarOptions.height(scale);
        int available = Math.round(screen * (compact ? .61f : .56f)) - barHeight - 8;
        height = Math.max(24f, Math.min(54.5f * percent / 100f, available / (float) rows));
        float numberHeight = tallNumberRow ? height : Math.max(20f, height * .78f);
        palette(dark);
        setBackgroundColor(paper);
        setPadding(0, 0, 0, dp(compact ? 2 : 5));
        toolbar(scale);
        ToolPanels.deepNoFocus(toolbar);
        if (page == EditorPolicy.Page.EMOJI) {
            emojiPanel = new EmojiPanel(context, ink, keyColor, paper, ripple,
                    () -> !privateField, this::touchAction);
            addView(emojiPanel, new LayoutParams(-1, 4 * dp(height) + (numberRow ? dp(numberHeight) : 0)));
            return;
        }
        if (numberRow) {
            LinearLayout numbers = row(numberHeight);
            letters(numbers, "1234567890");
            splitGap(numbers, 5, 3.6f);
        }
        if (numericPin) pinKeypad();
        else if (isAlphabet(page)) alphabet(page, shifted, capsLocked);
        else if (page == EditorPolicy.Page.SYMBOLS) symbols(secondSymbols);
        else keypad(page);
        if (!EditorPolicy.isNumericPage(page)) bottomRow();
    }

    private static boolean isAlphabet(EditorPolicy.Page page) {
        return page == EditorPolicy.Page.KOREAN || page == EditorPolicy.Page.ENGLISH;
    }

    private int selectionFill() { return KeyboardOptions.isDark(getContext()) || highContrast ? accent : toolFill; }

    private int selectionInk() { return KeyboardOptions.isDark(getContext()) || highContrast ? onAccent : ink; }

    private void palette(boolean dark) {
        paper = highContrast ? 0xff000000 : dark ? 0xff211f2a : 0xffe9e8ef;
        ink = dark || highContrast ? 0xfffcfaff : 0xff211f2b;
        keyColor = highContrast ? 0xff151515 : dark ? 0xff393640 : 0xffffffff;
        function = highContrast ? 0xff242424 : dark ? 0xff484350 : 0xffd5d1df;
        accent = highContrast ? 0xffffdf75 : dark ? 0xffd0bcff : 0xff51409d;
        onAccent = highContrast || dark ? 0xff201632 : 0xffffffff;
        ripple = dark || highContrast ? 0x55ffffff : 0x33000000;
        // DOROK Ext.cPressed / cHint / toolFill / toolAccent, in the ㅠㅜ purple family.
        pressedColor = highContrast ? 0xff4a4a4a : dark ? 0xff5c5766 : 0xffc3bdd0;
        hintColor = highContrast ? 0xffd0d0d0 : dark ? 0xffb2acbf : 0xff655f73;
        toolFill = highContrast ? 0xff4d4000 : dark ? 0xff54468c : 0xffdcd3f7;
        toolAccent = highContrast ? 0xffffdf75 : dark ? 0xffd0bcff : 0xff51409d;
        tools = new ToolPanels(getContext(), new ToolPanels.Palette(paper, keyColor, function, ink, pressedColor,
                accent, toolFill), toolHost);
    }

    // ================================================================ toolbar (DOROK 4.3.1 Ext.buildToolbar)

    /** Ext.buildToolbar's bar: icon cells are 38dp, shrinking (24dp minimum) only while 스케치 is shown. */
    private final class ToolbarRow extends LinearLayout {
        ToolbarRow(Context context) {
            super(context);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int count = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child instanceof FrameLayout && child.getVisibility() != View.GONE) count++;
            }
            if (count > 0 && MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                int width = combinedCorrection
                        ? Math.min(tools.dp(38), Math.max(tools.dp(24), (available - tools.dp(124)) / count))
                        : tbSketch != null && tbSketch.getVisibility() != View.GONE
                        ? Math.min(tools.dp(38), Math.max(tools.dp(24), (available - tools.dp(44)) / count))
                        : tools.dp(38);
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child instanceof FrameLayout && child.getLayoutParams().width != width) {
                        child.getLayoutParams().width = width;
                        child.forceLayout();
                    }
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void toolbar(float sc) {
        Context c = getContext();
        LinearLayout bar = new ToolbarRow(c);
        toolbar = bar;
        bar.setOrientation(HORIZONTAL);
        bar.setPadding(tools.dp(6), tools.dp(sc), tools.dp(6), 0);
        LayoutParams barLp = new LayoutParams(-1, tools.dp(ToolbarOptions.height(sc)));
        addView(bar, barLp);
        tbMsg = iconBtn(bar, R.drawable.ic_phrase, "자주 쓰는 문구", "@tool:phrases", sc,
                () -> onTool(Tool.PHRASES));
        tbClip = iconBtn(bar, R.drawable.ic_clipboard, "클립보드", "@clipboard", sc,
                () -> onTool(Tool.CLIPBOARD));     // 편집 · 문구 · 클립보드 [최근 복사]
        tbSketch = iconBtn(bar, R.drawable.ic_sketch, "스케치", "@tool:sketch", sc,
                () -> onTool(Tool.SKETCH));
        // flexible middle area: holds the correction chip and the "최근 복사" chip (left aligned, shrinks when full)
        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        tbFix = new TextView(c);                        // 오타 제안: 누르면 그 말로 바꾼다
        tbFix.setTextColor(ink);
        tbFix.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tbFix.setSingleLine(true);
        tbFix.setMaxLines(1);
        tbFix.setEllipsize(TextUtils.TruncateAt.START);
        tbFix.setGravity(Gravity.CENTER);
        tbFix.setPadding(tools.dp(8), 0, tools.dp(8), 0);
        tbFix.setBackground(tools.bg(toolFill));
        tbFix.setClickable(true);
        tbFix.setContentDescription("교정 제안 적용");
        tbFix.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setText(tbFix.getText());
                String action = holdCorrectionSlot ? "교정 제안 확인 중, "
                        : correctionApplied ? "자동 교정됨, " : "교정 제안 적용, ";
                info.setContentDescription(action + tbFix.getText());
            }
        });
        bindAction(tbFix, "@accept");
        tbFix.setVisibility(View.GONE);
        LayoutParams fixLp = new LayoutParams(-2, tools.dp(26));
        fixLp.setMargins(tools.dp(1), 0, tools.dp(1), 0);
        mid.addView(tbFix, fixLp);
        tbChip = new TextView(c);
        tbChip.setTextColor(ink);
        tbChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tbChip.setSingleLine(true);
        tbChip.setEllipsize(TextUtils.TruncateAt.END);
        tbChip.setGravity(Gravity.CENTER);
        tbChip.setPadding(tools.dp(7), 0, tools.dp(7), 0);
        tbChip.setBackground(tools.bg(keyColor));
        tbChip.setClickable(true);
        bindAction(tbChip, "@pasteclip");
        tbChip.setVisibility(View.GONE);
        LayoutParams chipLp = new LayoutParams(-2, tools.dp(26));
        chipLp.setMargins(tools.dp(1), 0, tools.dp(1), 0);
        mid.addView(tbChip, chipLp);
        bar.addView(mid, new LayoutParams(0, -1, 1f));
        if (EditorPolicy.isNumericPage(basePage) && currentPage != basePage) {
            String labelForKeypad = basePage == EditorPolicy.Page.DATE ? "날짜"
                    : basePage == EditorPolicy.Page.PHONE ? "전화" : "숫자";
            Button keypad = button(labelForKeypad, "@keypad", "원래 " + labelForKeypad + " 자판으로",
                    14, function, ink, true);
            keypad.setPadding(tools.dp(8), 0, tools.dp(8), 0);
            LayoutParams lp = new LayoutParams(-2, -1);
            lp.setMargins(0, tools.dp(3 * sc), 0, tools.dp(2 * sc));
            bar.addView(keypad, lp);
        }
        tbMic = iconBtn(bar, R.drawable.ic_voice, "음성 입력", "@voice", sc, () -> {
            closeTools();
            listener.onKey("@voice");
        });
        tbUndo = iconBtn(bar, R.drawable.ic_sketch_undo, getContext().getString(R.string.tt_toolbar_undo),
                "@undo", sc, () -> listener.onKey("@undo"));
        tbSettings = iconBtn(bar, R.drawable.ic_controls, "키보드 설정", "@settings", sc, () -> {
            closeTools();
            listener.onKey("@settings");
        });
        updateToolAvailability();
        updateToolbar();
    }

    private View iconBtn(LinearLayout bar, int icon, String label, String command, float sc,
                         Runnable onTap) {
        FrameLayout f = new FrameLayout(getContext());
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_pressed}, tools.shape(pressedColor));
        sl.addState(new int[]{android.R.attr.state_selected}, tools.shape(toolFill));
        sl.addState(new int[0], tools.shape(0));
        f.setBackground(sl);
        ImageView iv = new ImageView(getContext());
        iv.setImageResource(icon);
        iv.setImageTintList(ColorStateList.valueOf(ink));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(iv, new FrameLayout.LayoutParams(tools.dp(22 * sc), tools.dp(22 * sc), Gravity.CENTER));
        f.setContentDescription(label);
        f.setTag(command);
        f.setClickable(true);
        f.setSoundEffectsEnabled(false);
        f.setHapticFeedbackEnabled(false);
        f.setOnClickListener(v -> {
            if (!toolCommandAllowed(command)) return;
            KeyFeedback.play(v, command);
            onTap.run();
        });
        LayoutParams lp = new LayoutParams(tools.dp(38), -1);
        lp.setMargins(0, tools.dp(3 * sc), 0, tools.dp(2 * sc));
        bar.addView(f, lp);
        return f;
    }

    private final ToolPanels.Host toolHost = new ToolPanels.Host() {
        @Override public InputConnection connection() {
            return toolsAllowed() ? listener.toolConnection() : null;
        }
        @Override public void closeTools() { KeyboardPanel.this.closeTools(); }
        @Override public void tick(View v) { KeyFeedback.play(v, "@tool"); }
    };

    private boolean toolCommandAllowed(String command) {
        if (numericPin && !pinKeyAllowed(command)) return false;
        if (sketchToolbar) return "@tool:sketch".equals(command) || "@clipboard".equals(command)
                || "@settings".equals(command);
        switch (command) {
            case "@settings": case "@keypad":
                return true;
            case "@clipboard":
                return clipboardAllowed();
            default:
                return toolsAllowed();
        }
    }

    /** Ext.onToolEdit / onToolMsg / onToolClip / onToolSketch. */
    private void onTool(Tool kind) {
        if (sketchToolbar) {
            listener.onKey(kind == Tool.CLIPBOARD ? "@clipboard" : "@tool:sketch");
            return;
        }
        boolean was = openTool == kind;
        closeTools();
        if (!was) openToolPanel(kind);
    }

    Tool openTool() { return openTool; }

    private boolean openToolPanel(Tool kind) {
        if (!toolAllowed(kind) || toolbar == null || getChildCount() < 2) return false;
        Object token = new Object();
        Runnable close = () -> {
            if (token == toolToken) closeTools();
        };
        int keyHeight = 0;
        for (int i = 1; i < getChildCount(); i++) keyHeight += getChildAt(i).getLayoutParams().height;
        View content;
        switch (kind) {
            case CLIPBOARD: content = listener.createClipboardPanel(close); break;
            case SKETCH: content = listener.createSketchPanel(close, keyHeight); break;
            default:
                // Ext.toggle(): finishComposing before showing a tool window.
                if (listener.toolConnection() == null) return false;
                content = tools.buildPhrasePanel();
                content.setPadding(dp(6), dp(4), dp(6), dp(4));
                ToolPanels.deepNoFocus(content);
        }
        if (content == null || !toolAllowed(kind)) return false;
        cancelKeyRepeats();
        for (int i = 1; i < getChildCount(); i++) getChildAt(i).setVisibility(GONE);
        toolPanel = content;
        toolToken = token;
        openTool = kind;
        // The sketch switches its own height between this compact size and MATCH_PARENT (그림판 확대).
        addView(content, new LayoutParams(-1, keyHeight));
        cells.clear();
        renderChips();
        updateToolbar();
        return true;
    }

    /** Ext.closeTools(): close every tool window and go back to the keys. */
    void closeTools() {
        View content = toolPanel;
        if (content != null) {
            toolPanel = null;
            toolToken = null;
            openTool = null;
            removeView(content);
            for (int i = 1; i < getChildCount(); i++) getChildAt(i).setVisibility(VISIBLE);
            cells.clear();
            collectCells(this, 0, 0);
        }
        passthru = false;
        updateToolbar();
        renderChips();
    }

    /** Ext.updateToolbar() + markTool(): the open tool's icon takes the accent colour. */
    private void updateToolbar() {
        markTool(tbClip, openTool == Tool.CLIPBOARD, "클립보드");
        markTool(tbMsg, openTool == Tool.PHRASES, "자주 쓰는 문구");
        markTool(tbSketch, openTool == Tool.SKETCH, "스케치");
    }

    private void markTool(View b, boolean on, String name) {
        if (b == null) return;
        b.setSelected(on);
        b.setContentDescription(on ? name + " 닫기" : name);
        View iv = ((FrameLayout) b).getChildAt(0);
        ((ImageView) iv).setImageTintList(ColorStateList.valueOf(on ? toolAccent : ink));
    }

    /** TouchPointers key-surface gestures (DOROK Ext.attachKey cursor drag / staged delete). No click sound; TouchPointers vibrates like Ext.cursorStep. */
    void gestureCommand(String command) {
        if (training()) return;
        touchSession.clear();
        suggestedTarget = null;
        listener.onKey(command);
    }

    boolean canSelectByDrag() {
        return isAlphabet(currentPage) && !privateField && !training()
                && KeyGestureOptions.shiftSelection(getContext());
    }

    boolean shiftAlreadyOn() { return shiftedLetters; }
    void notifySelectionMoved() { pointers.selectionMoved(); }

    void showSelectionHint(View shift) {
        alternateKeys.showHint(shift, R.string.tt_selection_mode, selectionFill(), selectionInk());
    }

    void hideSelectionHint() {
        alternateKeys.dismiss();
    }

    /** DOROK: long-press on !#1 switches the base keyboard to its CLIP layer, which Ext.onRender turns into onToolClip() (clipboard panel). Called by TouchPointers for "@symbols" on non-numeric pages. */
    boolean openClipboardFromKey() {
        if (openTool == Tool.CLIPBOARD || !clipboardAllowed()) return false;
        KeyFeedback.play(this, "@clipboard");
        closeTools();
        return openToolPanel(Tool.CLIPBOARD);
    }


    private void alphabet(EditorPolicy.Page page, boolean shifted, boolean capsLocked) {
        boolean ko = page == EditorPolicy.Page.KOREAN;
        String[] chars = ko ? (shifted ? KOREAN_SHIFT : KOREAN) : ENGLISH;
        LinearLayout top = row();
        typingRow(top, shifted ? chars[0].toUpperCase(Locale.ROOT) : chars[0], LETTER_ALTERNATES[0], true);
        splitGap(top, 5, 3.6f);
        staggeredRow(shifted ? chars[1].toUpperCase(Locale.ROOT) : chars[1], LETTER_ALTERNATES[1]);
        LinearLayout last = row();
        String state = capsLocked ? "잠금" : shifted ? "한 번 켜짐" : "꺼짐";
        shiftDescription = (ko ? "쌍자음 전환, " : "대문자 전환, ") + state;
        int icon = capsLocked ? R.drawable.ic_key_caps : shifted ? R.drawable.ic_key_shift_on : R.drawable.ic_key_shift;
        shiftKey = iconKey(last, icon, "@shift", shiftDescription, 1.44f,
                shifted ? selectionFill() : function, shifted ? selectionInk() : ink);
        typingRow(last, shifted ? chars[2].toUpperCase(Locale.ROOT) : chars[2], LETTER_ALTERNATES[2], false);
        deleteKey(last);
        splitGap(last, 5, 3.6f);
        renderedShift = shifted;
        renderedCaps = capsLocked;
    }

    /** Change the labels and Shift face without discarding fingers already on the keys. */
    private void updateShiftKeys(boolean shifted, boolean capsLocked) {
        renderedShift = shifted;
        renderedCaps = capsLocked;
        String state = capsLocked ? "잠금" : shifted ? "한 번 켜짐" : "꺼짐";
        shiftDescription = (currentPage == EditorPolicy.Page.KOREAN ? "쌍자음 전환, " : "대문자 전환, ") + state;
        shiftKey.setImageResource(capsLocked ? R.drawable.ic_key_caps : shifted ? R.drawable.ic_key_shift_on : R.drawable.ic_key_shift);
        shiftKey.setImageTintList(ColorStateList.valueOf(shifted ? selectionInk() : ink));
        styleKey(shiftKey, "@shift", shiftDescription, shifted ? selectionFill() : function, false);
        for (int i = 0; i < alphabetKeys.size(); i++) {
            AlternateKeys.Key view = alphabetKeys.get(i);
            String glyph = letterGlyph(i);
            if (TextUtils.equals(view.getText(), glyph)) continue;
            view.setText(glyph);
            view.setContentDescription(glyph);
            bindAction(view, glyph);
        }
        for (int i = 0; i < cells.size(); i++) {
            TouchPointers.Cell cell = cells.get(i);
            if (cell.letter < 0) continue;
            String glyph = letterGlyph(cell.letter);
            if (!glyph.equals(cell.key))
                cells.set(i, new TouchPointers.Cell(cell.view, glyph, cell.page, cell.letter, cell.bounds));
        }
    }

    private void symbols(boolean secondSymbols) {
        int side = secondSymbols ? 1 : 0;
        String[] page = (asciiOnly ? ASCII_SYMBOLS : SYMBOLS)[side];
        String[][] alternates = asciiOnly ? new String[3][] : SYMBOL_ALTERNATES[side];
        LinearLayout top = row();
        typingRow(top, page[0], alternates[0], true);
        splitGap(top, 5, 3.6f);
        if (asciiOnly) {
            LinearLayout middle = row();
            typingRow(middle, page[1], alternates[1], false);
            splitGap(middle, (page[1].length() + 1) / 2, 3.6f);
        } else staggeredRow(page[1], alternates[1]);
        LinearLayout last = row();
        action(last, secondSymbols ? "2/2" : "1/2", "@more", "기호 페이지 전환", 1.44f, false);
        typingRow(last, page[2], alternates[2], false);
        deleteKey(last);
        splitGap(last, 5, 3.6f);
    }

    private void staggeredRow(String labels, String[] alternates) {
        LinearLayout middle = row();
        spacer(middle, .44f);
        typingRow(middle, labels, alternates, false);
        spacer(middle, .44f);
        splitGap(middle, 6, 3.6f);
    }

    private void typingRow(LinearLayout row, String labels, String[] alternates, boolean digitsWhenHidden) {
        boolean alphabet = isAlphabet(currentPage);
        int hintSize = alphabet ? (alternateHints ? 12 : 0) : 10;
        for (int i = 0; i < labels.length(); i++) {
            String label = String.valueOf(labels.charAt(i));
            AlternateKeys.Key key = button(label, label, label, 21, keyColor, ink, false);
            if (alphabet) alphabetKeys.add(key);
            String choices = alternates == null ? "" : alternates[i];
            if (asciiOnly && !choices.chars().allMatch(c -> c >= 32 && c < 127)) choices = "";
            String digit = digitsWhenHidden && !numberRow ? Integer.toString((i + 1) % 10) : "";
            char hangul = currentPage == EditorPolicy.Page.KOREAN && digitsWhenHidden
                    && KOREAN[0].charAt(i) != KOREAN_SHIFT[0].charAt(i) ? KOREAN_SHIFT[0].charAt(i) : 0;
            key.setAlternates(choices + digit, hangul, hintColor, hintSize, this::touchAction);
            add(row, key, 1);
        }
    }

    private void bottomRow() {
        LinearLayout bottom = row();
        boolean onSymbols = currentPage == EditorPolicy.Page.SYMBOLS;
        boolean sourceKorean = !asciiOnly && sourceTextPage == EditorPolicy.Page.KOREAN;
        String mode = onSymbols ? (sourceKorean ? "가나다" : "ABC") : "#!1";
        action(bottom, mode, "@symbols", onSymbols ? "문자 자판으로" : "숫자와 기호", 128, false);
        if (asciiOnly) {
            literal(bottom, "@", 104);
            literal(bottom, "/", 104);
        } else {
            action(bottom, "한/영", "@language", sourceKorean ? "영어로 전환" : "한국어로 전환", 104, false);
            iconKey(bottom, R.drawable.ic_emoji, "@emoji", "이모지 자판", 104, function, ink);
        }
        space(bottom, splitKeys ? 284 : 408);
        if (splitKeys) {
            splitGap(bottom, 4, 330);
            space(bottom, 364);
        }
        AlternateKeys.Key period = button(".", ".", ".", 21, keyColor, ink, false);
        period.setAlternates(",", (char) 0, hintColor, onSymbols ? 10 : alternateHints ? 12 : 0, this::touchAction);
        add(bottom, period, 104);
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
                letters(r, grid[i]);
                if (i == 0) iconKey(r, R.drawable.ic_key_delete, "@backspace", "지우기", 1.35f, function, ink);
                else if (i == 1) action(r, "←", "@left", "커서 왼쪽", 1.35f, false);
                else action(r, "→", "@right", "커서 오른쪽", 1.35f, false);
            } else {
                for (char c : grid[i].toCharArray()) {
                    if (c == ' ') space(r, 1);
                    else literal(r, String.valueOf(c), 1);
                }
                if (!asciiOnly) action(r, "가/ABC", "@language", "문자 자판으로", 1.35f, false);
                enter(r, asciiOnly ? 2.35f : 1.35f);
            }
        }
    }

    private void pinKeypad() {
        letters(row(), "123");
        letters(row(), "456");
        letters(row(), "789");
        LinearLayout last = row();
        iconKey(last, R.drawable.ic_key_delete, "@backspace", "지우기", 1, function, ink);
        literal(last, "0", 1);
        enter(last, 1);
    }

    private void letters(LinearLayout r, String sequence) {
        for (char c : sequence.toCharArray()) literal(r, String.valueOf(c), 1);
    }

    private void literal(LinearLayout r, String label, float weight) {
        AlternateKeys.Key key = button(label, label, label, 21, keyColor, ink, false);
        key.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(key.getTextSize(), r.getLayoutParams().height * .62f));
        add(r, key, weight);
    }

    private void space(LinearLayout r, float weight) {
        iconKey(r, R.drawable.ic_key_space, "@space", "공백", weight, keyColor, ink);
    }

    private void enter(LinearLayout r, float weight) {
        String label = "↵".equals(enterLabel) ? "엔터" : enterLabel;
        String description = "엔터".equals(label) ? "엔터 키" : "엔터, " + label;
        iconKey(r, R.drawable.ic_key_return, "@enter", description, weight, function, ink);
    }

    private void action(LinearLayout r, String label, String key, String desc, float weight, boolean active) {
        int font = label.equals("한/영") ? 12 : 15;
        add(r, button(label, key, desc, font, active ? accent : function, active ? onAccent : ink, false), weight);
    }

    private ImageButton iconKey(LinearLayout row, int resource, String key, String description,
                         float weight, int background, int foreground) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(resource);
        button.setImageTintList(ColorStateList.valueOf(foreground));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        styleKey(button, key, description, background, false);
        add(row, button, weight);
        return button;
    }

    private AlternateKeys.Key button(String label, String key, String desc, int font, int bg, int fg, boolean flat) {
        AlternateKeys.Key b = new AlternateKeys.Key(getContext());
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
        activate(button, key, true);
    }

    private void activate(View button, String key, boolean vibrate) {
        // An accessibility click from the old panel can arrive after the editor has changed.
        if (numericPin && !pinKeyAllowed(key)) return;
        boolean chip = button == tbFix || button == tbChip;
        if (listener.trainingEditor() && !chip) {
            trainAt(key, null, 0, 0);
            return;
        }
        if ("@accept".equals(key) && (!toolsAllowed() || suggestion == null || correctionApplied || holdCorrectionSlot || button != tbFix)) return;
        if ("@pasteclip".equals(key) && (!clipboardAllowed() || clipChip == null || suggestion != null || holdCorrectionSlot
                || button != tbChip || button.getVisibility() != VISIBLE)) return;
        if (!"@accept".equals(key)) suggestedTarget = null;
        if (vibrate) KeyFeedback.play(button, key);
        else KeyFeedback.playSound(getContext());
        if ("@pasteclip".equals(key) && selectionToolbar && !sketchToolbar) {
            onTool(Tool.CLIPBOARD);
            return;
        }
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
        alternateKeys.dismiss();
        clearTrainerPresses();
        clearTouchContext();
        cancelButtonRepeat();
    }

    void clearTouchContext() {
        touchSession.clear();
        suggestedTarget = null;
    }

    void finishTouchInput() {
        if (!privateField && !training()) touchSession.finish(getContext());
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
        if (isAlphabet(currentPage) && !splitKeys) for (TouchPointers.Cell cell : cells) {
            if (cell.letter == 0) {
                Calib.setKeyPixels(getContext(), cell.bounds.width(), cell.bounds.height());
                break;
            }
        }
    }

    private void collectCells(android.view.ViewGroup group, int left, int top) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != VISIBLE || child == toolbar || child == toolPanel || child == emojiPanel) continue;
            int x = left + child.getLeft(), y = top + child.getTop();
            if (child instanceof android.view.ViewGroup) {
                collectCells((android.view.ViewGroup) child, x, y);
            } else if (child.getTag() instanceof String && child.getWidth() > 0 && child.getHeight() > 0) {
                String key = (String) child.getTag();
                int letter = letterIndex(currentPage, key);
                cells.add(new TouchPointers.Cell(child, key, currentPage, letter,
                        new Rect(x, y, x + child.getWidth(), y + child.getHeight())));
            }
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            passthru = toolPanel != null || emojiPanel != null || toolbar != null && toolbar.getVisibility() == VISIBLE
                    && event.getY() >= toolbar.getTop() && event.getY() < toolbar.getBottom();
        }
        if (passthru) return super.dispatchTouchEvent(event);
        if (listener.trainingEditor()) {
            int index = event.getActionIndex(), id = event.getPointerId(index);
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
                float x = event.getX(index), y = event.getY(index);
                TouchPointers.Cell cell = cellAt(x, y);
                if (cell != null) {
                    trainerPresses.put(id, cell.view);
                    cell.view.setPressed(true);
                    KeyFeedback.play(cell.view, cell.key);
                    trainAt(cell.key, cell, x, y);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                View pressed = trainerPresses.get(id);
                if (pressed != null) pressed.setPressed(false);
                trainerPresses.remove(id);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                clearTrainerPresses();
            }
            return true;
        }
        return pointers.dispatch(event);
    }

    private void trainAt(String key, TouchPointers.Cell cell, float x, float y) {
        int index = TouchGeometry.index(currentPage, key);
        float gx = Float.NaN, gy = Float.NaN;
        if (index >= 0 && cell != null) {
            RectF bounds = TouchGeometry.bounds(index);
            gx = bounds.centerX() + cell.x(x) * bounds.width();
            gy = bounds.centerY() + cell.y(y) * bounds.height();
        }
        Calib.trainKey(currentPage, key, gx, gy);
    }

    private void clearTrainerPresses() {
        for (int i = 0; i < trainerPresses.size(); i++) trainerPresses.valueAt(i).setPressed(false);
        trainerPresses.clear();
    }

    TouchPointers.Cell cellAt(float x, float y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        TouchPointers.Cell edgeLetter = null;
        for (TouchPointers.Cell cell : cells) {
            if (cell.bounds.contains(ix, iy)) return cell;
            if (inLetterRowGutter(cell, ix, iy)) edgeLetter = cell;
        }
        return edgeLetter;
    }

    private boolean inLetterRowGutter(TouchPointers.Cell cell, int x, int y) {
        Rect bounds = cell.bounds;
        if (cell.letter < 0 || x < 0 || x >= getWidth() || y < bounds.top || y >= bounds.bottom) return false;
        int halfKey = bounds.width() / 2;
        int reach = Math.min(dp(6), bounds.width() / 4);
        return bounds.left <= halfKey && x < bounds.left && x >= bounds.left - reach
                || getWidth() - bounds.right <= halfKey && x >= bounds.right && x < bounds.right + reach;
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

    boolean openAlternates(View key, float touchX) {
        boolean opened = alternateKeys.show(key, touchX, selectionFill(), selectionInk(), accent, onAccent);
        if (opened) { touchSession.clear(); suggestedTarget = null; }
        return opened;
    }

    void moveAlternates(float x) { alternateKeys.select(x); }

    boolean alternatesReady() { return alternateKeys.isReady(); }

    void closeAlternates(boolean commit) {
        if (commit) alternateKeys.commit();
        else alternateKeys.dismiss();
    }

    TouchPointers.Cell holdTarget(TouchPointers.Cell raw, float x, float y) {
        if (privateField || splitKeys || raw.page != currentPage || !isAlphabet(currentPage) || !TouchLearning.enabled(getContext()))
            return raw;
        int index = TouchGeometry.index(currentPage, raw.key);
        if (index < 0) return raw;
        RectF region = TouchGeometry.bounds(index);
        return mappedCell(raw, region.centerX() + raw.x(x) * region.width(), region.centerY() + raw.y(y));
    }

    void holdAction(TouchPointers.Cell raw, TouchPointers.Cell target, float x, float y, String key, boolean first) {
        if (first && "@backspace".equals(key) && !privateField && !splitKeys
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
        if (training()) return;
        if (hit.page != currentPage) {
            // A preceding pointer switched pages. Deliver the key the user actually saw at touch-down.
            touchAction(hit.view, hit.key);
            return;
        }
        // The split space bar has two physical locations. Keep single-layout calibration intact.
        boolean eligible = !privateField && !splitKeys && isAlphabet(currentPage) && TouchLearning.enabled(getContext());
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
            touchSession.touch(getContext(), currentPage, compact, typed, raw, gx, gy, alternative == null);
        } else {
            touchSession.clear();
        }
        String key = chosen.letter >= 0 ? letterGlyph(chosen.letter) : chosen.key;
        if (alternative != null && chosen == hit) {
            suggestedTarget = eligible ? alternative : null;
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
        } else if (eligible && currentPage == EditorPolicy.Page.KOREAN && chosen != hit && chosen.letter >= 0) {
            KeyFeedback.play(chosen.view.isAttachedToWindow() ? chosen.view : this, key);
            listener.onRemappedTouchKey(key, gx, compact);
        } else {
            touchAction(chosen.view, key);
        }
    }

    private TouchPointers.Cell spaceNeighbor(TouchPointers.Cell hit, float x, float y) {
        if (privateField || hit.page != EditorPolicy.Page.KOREAN || currentPage != hit.page) return null;
        if (!nearSpaceLetter(hit.key) || hit.y(y) < .32f) return null;
        for (TouchPointers.Cell c : cells) {
            if (!"@space".equals(c.key)) continue;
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

    boolean training() { return listener.trainingEditor(); }

    private LinearLayout row() {
        return row(height);
    }

    private LinearLayout row(float rowHeight) {
        LinearLayout row = new LinearLayout(getContext());
        row.setBaselineAligned(false);
        addView(row, new LayoutParams(-1, dp(rowHeight)));
        return row;
    }

    private void spacer(LinearLayout row, float weight) {
        add(row, new View(getContext()), weight);
    }

    private void splitGap(LinearLayout row, int index, float weight) {
        if (splitKeys) row.addView(new View(getContext()), index, new LayoutParams(0, -1, weight));
    }

    private void add(LinearLayout row, View child, float weight) {
        row.addView(child, new LayoutParams(0, -1, weight));
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
