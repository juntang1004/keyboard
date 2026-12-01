package io.github.juntang1004.ttkeyboard;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

final class EditorPolicy {
    enum Page { KOREAN, ENGLISH, SYMBOLS, NUMBER, PHONE, DATE }

    static Page initialPage(int type) {
        int kind = type & InputType.TYPE_MASK_CLASS;
        if (kind == InputType.TYPE_CLASS_NUMBER) return Page.NUMBER;
        if (kind == InputType.TYPE_CLASS_PHONE) return Page.PHONE;
        if (kind == InputType.TYPE_CLASS_DATETIME) return Page.DATE;
        if (kind != InputType.TYPE_CLASS_TEXT) return Page.ENGLISH;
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

    private EditorPolicy() {}
}
