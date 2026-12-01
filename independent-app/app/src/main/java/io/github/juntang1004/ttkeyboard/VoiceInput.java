package io.github.juntang1004.ttkeyboard;

import android.inputmethodservice.InputMethodService;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.List;
import java.util.Locale;

/** Switch to an enabled voice IME, falling back to Android's keyboard picker. */
final class VoiceInput {
    private VoiceInput() {}

    static void switchToVoice(InputMethodService service) {
        InputMethodManager manager = service.getSystemService(InputMethodManager.class);
        if (manager == null) return;
        try {
            String id = preferred(service.getPackageName(), manager.getEnabledInputMethodList());
            if (id != null) {
                service.switchInputMethod(id);
                return;
            }
        } catch (RuntimeException unavailable) {
            // An IME can be disabled between enumeration and the requested switch.
        }
        try {
            manager.showInputMethodPicker();
        } catch (RuntimeException unavailable) {
            // The IME window or user profile may already have closed.
        }
    }

    static String preferred(String selfPackage, List<InputMethodInfo> enabled) {
        String best = null;
        int highest = 0;
        for (InputMethodInfo info : enabled) {
            if (selfPackage.equals(info.getPackageName())) continue;
            String id = info.getId().toLowerCase(Locale.ROOT);
            boolean voice = id.contains("voice") || id.contains("asr") || id.contains("dictation");
            for (int i = 0; !voice && i < info.getSubtypeCount(); i++)
                voice = "voice".equals(info.getSubtypeAt(i).getMode());
            if (!voice) continue;
            int score = id.contains("google") ? 3 : 2;
            if (score > highest) {
                best = info.getId();
                highest = score;
            }
        }
        return best;
    }
}
