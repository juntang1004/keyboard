package io.github.juntang1004.ttkeyboard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

/**
 * IME entry point. Holds no editor text: composition lives in the engine's single syllable and
 * EditorInfo is reduced to integer flags plus the app's action label.
 */
public final class KeyboardService extends InputMethodService implements KeyboardPanel.Listener {
    private final EditorAdapter adapter = new EditorAdapter(new ConnectionEditor(), SystemClock::uptimeMillis);
    private KeyboardPanel panel;
    private String actionLabel = "↵";
    private SharedPreferences appearance;
    // SharedPreferences keeps listeners weakly; this field keeps it alive until onDestroy.
    private final SharedPreferences.OnSharedPreferenceChangeListener appearanceChanged =
            (prefs, key) -> refresh();

    @Override
    public void onCreate() {
        super.onCreate();
        appearance = KeyboardOptions.prefs(this);
        appearance.registerOnSharedPreferenceChangeListener(appearanceChanged);
    }

    @Override
    public View onCreateInputView() {
        // Called again after configuration changes (rotation, theme, density); a fresh panel
        // measures for the new window. Close composition so the old view cannot leave stale state.
        adapter.flush();
        panel = new KeyboardPanel(this, this);
        refresh();
        return panel;
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        // Keep the host editor visible in landscape instead of the extract-text UI.
        return false;
    }

    @Override
    public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        if (panel != null) panel.cancelKeyRepeats();
        if (info == null) {
            adapter.startInput(0, 0, 0, false, -1, -1, restarting);
            actionLabel = "↵";
            return;
        }
        boolean customLabel = info.actionLabel != null && info.actionLabel.length() > 0;
        adapter.startInput(info.inputType, info.imeOptions, info.actionId, customLabel,
                info.initialSelStart, info.initialSelEnd, restarting);
        actionLabel = EditorPolicy.actionLabel(info.imeOptions, info.actionLabel, info.actionId);
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        refresh();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        if (panel != null) panel.cancelKeyRepeats();
        adapter.flush();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onFinishInput() {
        adapter.finishInput();
        super.onFinishInput();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        adapter.selectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    }

    @Override
    public void onDestroy() {
        if (appearance != null) appearance.unregisterOnSharedPreferenceChangeListener(appearanceChanged);
        adapter.finishInput();
        panel = null;
        super.onDestroy();
    }

    @Override
    public void onKey(String key) {
        if ("@settings".equals(key)) {
            openSettings();
            return;
        }
        if ("@ime".equals(key)) {
            showPicker();
            return;
        }
        if (adapter.onKey(key)) refresh();
    }

    private void refresh() {
        if (panel != null) {
            panel.setFieldPolicy(adapter.basePage(), adapter.asciiOnly(), adapter.numericPin());
            panel.setSourceTextPage(adapter.textPage());
            panel.show(adapter.page(), adapter.shifted(), adapter.capsLocked(), actionLabel, adapter.secondSymbols());
        }
    }

    private void openSettings() {
        adapter.flush();
        Intent intent = new Intent(this, SettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        requestHideSelf(0);
        startActivity(intent);
    }

    private void showPicker() {
        adapter.flush();
        InputMethodManager manager = getSystemService(InputMethodManager.class);
        if (manager != null) manager.showInputMethodPicker();
    }

    /** Forwards edits to whichever connection is current; a missing connection makes edits no-ops. */
    private final class ConnectionEditor implements EditorAdapter.Editor {
        private InputConnection batchConnection;
        private boolean inBatch;

        private InputConnection connection() {
            return inBatch ? batchConnection : getCurrentInputConnection();
        }

        @Override public void beginBatch() {
            batchConnection = getCurrentInputConnection();
            inBatch = true;
            if (batchConnection != null) batchConnection.beginBatchEdit();
        }

        @Override public void endBatch() {
            try {
                if (batchConnection != null) batchConnection.endBatchEdit();
            } finally {
                batchConnection = null;
                inBatch = false;
            }
        }

        @Override public boolean setComposing(String text) {
            InputConnection ic = connection();
            return ic != null && ic.setComposingText(text, 1);
        }

        @Override public boolean commit(String text) {
            InputConnection ic = connection();
            return ic != null && ic.commitText(text, 1);
        }

        @Override public boolean replaceOwned(int start, int end, String text) {
            InputConnection ic = connection();
            if (ic == null || !ic.setSelection(start, end)) return false;
            if (ic.commitText(text, 1)) return true;
            // Keep the original masked character in place if this replacement was rejected.
            ic.setSelection(end, end);
            return false;
        }

        @Override public void finishComposing() {
            InputConnection ic = connection();
            if (ic != null) ic.finishComposingText();
        }

        @Override public void deleteBackward() {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }

        @Override public void moveCursor(boolean left) {
            if (CursorNavigator.move(connection(), left, getCurrentInputEditorInfo())) return;
            sendDownUpKeyEvents(left ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        }

        @Override public boolean sendKeyChar(char c) {
            InputConnection ic = connection();
            if (ic == null) return true; // nothing to deliver to; do not fall back to text
            KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                    .getEvents(new char[] {c});
            if (events == null) return false;
            for (KeyEvent event : events) ic.sendKeyEvent(event);
            return true;
        }

        @Override public void sendEnter() {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }

        @Override public boolean performAction(int action) {
            InputConnection ic = connection();
            return ic != null && ic.performEditorAction(action);
        }
    }
}
