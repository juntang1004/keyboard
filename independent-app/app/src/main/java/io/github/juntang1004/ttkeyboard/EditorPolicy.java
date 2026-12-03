package io.github.juntang1004.ttkeyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

/** Pure decisions derived from EditorInfo fields. Only integer flags are read; never editor text. */
final class EditorPolicy {
    enum Page { KOREAN, ENGLISH, SYMBOLS, EMOJI, NUMBER, PHONE, DATE }

    /** Returned by {@link #enterAction} when Enter should insert a line break or send a raw Enter key. */
    static final int ENTER_NEWLINE = -1;

    static Page initialPage(int type) {
        return initialPage(type, 0);
    }

    static Page initialPage(int type, int imeOptions) {
        int kind = type & InputType.TYPE_MASK_CLASS;
        if (kind == InputType.TYPE_CLASS_NUMBER) return Page.NUMBER;
        if (kind == InputType.TYPE_CLASS_PHONE) return Page.PHONE;
        if (kind == InputType.TYPE_CLASS_DATETIME) return Page.DATE;
        if (kind != InputType.TYPE_CLASS_TEXT) return Page.ENGLISH;
        if ((imeOptions & EditorInfo.IME_FLAG_FORCE_ASCII) != 0) return Page.ENGLISH;
        switch (type & InputType.TYPE_MASK_VARIATION) {
            case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
            case InputType.TYPE_TEXT_VARIATION_URI:
            case InputType.TYPE_TEXT_VARIATION_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
                return Page.ENGLISH;
            default:
                return Page.KOREAN;
        }
    }

    static boolean isTextPage(Page page) {
        return page == Page.KOREAN || page == Page.ENGLISH;
    }

    static boolean passwordText(int type) {
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false;
        int variation = type & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    }

    static boolean isNumericPage(Page page) {
        return page == Page.NUMBER || page == Page.PHONE || page == Page.DATE;
    }

    static boolean numericPassword(int type) {
        return (type & (InputType.TYPE_MASK_CLASS | InputType.TYPE_MASK_VARIATION))
                == (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    static boolean asciiOnly(int options) {
        return (options & EditorInfo.IME_FLAG_FORCE_ASCII) != 0;
    }

    /**
     * Fields where learning, correction and history must stay off. Unknown classes are treated as
     * private so that a missing declaration never enables recording.
     */
    static boolean privateField(int type, int options) {
        if ((options & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return true;
        int kind = type & InputType.TYPE_MASK_CLASS;
        int variation = type & InputType.TYPE_MASK_VARIATION;
        if (kind == InputType.TYPE_CLASS_NUMBER) return variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        if (kind == InputType.TYPE_CLASS_PHONE || kind == InputType.TYPE_CLASS_DATETIME) return true;
        if (kind != InputType.TYPE_CLASS_TEXT) return true;
        return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || (type & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0;
    }

    static boolean allowsTypingAssistance(int type, int options) {
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
                || privateField(type, options) || asciiOnly(options)) return false;
        int variation = type & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_NORMAL
                || variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                || variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT;
    }

    static boolean allowsSearchTools(EditorInfo info) {
        if (info == null || (info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT
                || asciiOnly(info.imeOptions)
                || enterAction(info.imeOptions, info.actionId, info.actionLabel != null && info.actionLabel.length() > 0)
                    != EditorInfo.IME_ACTION_SEARCH) return false;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_NORMAL
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
                || variation == InputType.TYPE_TEXT_VARIATION_FILTER;
    }

    static boolean allowsSearchClipboard(EditorInfo info) {
        return allowsSearchTools(info) && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    /** TYPE_NULL editors (terminals, games) cannot hold a composing region; send plain text and keys. */
    static boolean rawKeys(int type) {
        return (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_NULL;
    }

    static boolean multiLine(int type) {
        return (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                && (type & (InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE)) != 0;
    }

    /** Editor action for Enter, or {@link #ENTER_NEWLINE}. A custom actionId takes precedence. */
    static int enterAction(int options, int customActionId, boolean hasCustomLabel) {
        if ((options & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return ENTER_NEWLINE;
        if (hasCustomLabel && customActionId != 0) return customActionId;
        int action = options & EditorInfo.IME_MASK_ACTION;
        if (action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED) {
            return ENTER_NEWLINE;
        }
        return action;
    }

    /** Short label for the Enter key. An app-supplied label wins when it is used for the action. */
    static String actionLabel(int options, CharSequence customLabel, int customActionId) {
        boolean custom = customLabel != null && customLabel.length() > 0;
        int action = enterAction(options, customActionId, custom);
        if (action == ENTER_NEWLINE) return "↵";
        if (custom && action == customActionId) return customLabel.toString();
        switch (action) {
            case EditorInfo.IME_ACTION_GO: return "이동";
            case EditorInfo.IME_ACTION_SEARCH: return "검색";
            case EditorInfo.IME_ACTION_SEND: return "보내기";
            case EditorInfo.IME_ACTION_NEXT: return "다음";
            case EditorInfo.IME_ACTION_PREVIOUS: return "이전";
            case EditorInfo.IME_ACTION_DONE: return "완료";
            default: return "↵";
        }
    }

    private EditorPolicy() {}
}
