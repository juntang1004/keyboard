package io.github.juntang1004.ttkeyboard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

/**
 * IME entry point. CorrectionSession keeps a bounded, transient keystroke window for
 * eligible text fields. Private fields bypass suggestion and touch learning.
 */
public final class KeyboardService extends InputMethodService implements KeyboardPanel.Listener {
    private final EditorAdapter adapter = new EditorAdapter(new ConnectionEditor(), SystemClock::uptimeMillis);
    private KeyboardPanel panel;
    private ImageClipboardController imageClipboard;
    private Uri clipboardChipUri;
    private final CorrectionSession corrections = new CorrectionSession();
    private boolean assistanceAllowed;
    private boolean processingKey;
    private String actionLabel = "↵";
    private SharedPreferences appearance;
    // SharedPreferences keeps listeners weakly; this field keeps it alive until onDestroy.
    private final SharedPreferences.OnSharedPreferenceChangeListener appearanceChanged =
            (prefs, key) -> refresh();
    private final SharedPreferences.OnSharedPreferenceChangeListener typingChanged =
            (prefs, key) -> { configureCorrections(); refresh(); };

    @Override
    public void onCreate() {
        super.onCreate();
        appearance = KeyboardOptions.prefs(this);
        appearance.registerOnSharedPreferenceChangeListener(appearanceChanged);
        TypingOptions.prefs(this).registerOnSharedPreferenceChangeListener(typingChanged);
        TypingOptions.rulePrefs(this).registerOnSharedPreferenceChangeListener(typingChanged);
        KeyFeedback.acquire(this);
        KoreanLexicon.preload(this);
        imageClipboard = new ImageClipboardController(this);
        imageClipboard.setOnChangedListener(this::refreshClipboardChip);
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
        imageClipboard.setActive(false);
        imageClipboard.setEditor(info);
        if (panel != null) panel.closeImageClipboard();
        assistanceAllowed = info != null && EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions);
        configureCorrections();
        if (panel != null) panel.setPrivateField(!assistanceAllowed);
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
        imageClipboard.setActive(assistanceAllowed);
        refresh();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        imageClipboard.setActive(false);
        if (panel != null) panel.closeImageClipboard();
        if (panel != null && assistanceAllowed) panel.finishTouchInput();
        corrections.clear();
        if (panel != null) panel.cancelKeyRepeats();
        adapter.flush();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onFinishInput() {
        imageClipboard.finishEditor();
        if (panel != null) panel.closeImageClipboard();
        if (panel != null && assistanceAllowed) panel.finishTouchInput();
        assistanceAllowed = false;
        if (panel != null) panel.setPrivateField(true);
        corrections.clear();
        adapter.finishInput();
        super.onFinishInput();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (!processingKey && !corrections.expectsDeleteSelection(newSelStart, newSelEnd)
                && (newSelStart != newSelEnd || newSelEnd != adapter.caretPosition())) {
            corrections.clear();
            if (panel != null) {
                panel.clearTouchContext();
                panel.setSuggestion(null);
            }
        }
        adapter.selectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    }

    @Override
    public void onDestroy() {
        imageClipboard.destroy();
        if (appearance != null) appearance.unregisterOnSharedPreferenceChangeListener(appearanceChanged);
        TypingOptions.prefs(this).unregisterOnSharedPreferenceChangeListener(typingChanged);
        TypingOptions.rulePrefs(this).unregisterOnSharedPreferenceChangeListener(typingChanged);
        KeyFeedback.release();
        corrections.clear();
        adapter.finishInput();
        panel = null;
        super.onDestroy();
    }

    @Override
    public void onKey(String key) {
        onKeyWithNeighbor(key, null);
    }

    @Override
    public void onKeyWithNeighbor(String key, String alternative) {
        onTouchKey(key, alternative, Float.NaN, Float.NaN, false);
    }

    @Override
    public void onTouchKey(String key, String alternative, float x, float y, boolean landscape) {
        if ("@voice".equals(key)) {
            if (assistanceAllowed) {
                prepareToolbarAction();
                VoiceInput.switchToVoice(this);
            }
            return;
        }
        if ("@pasteimage".equals(key)) {
            Uri recent = clipboardChipUri;
            if (assistanceAllowed && recent != null) {
                prepareToolbarAction();
                if (!imageClipboard.paste(recent)) Toast.makeText(this,
                        R.string.tt_image_paste_unavailable, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if ("@settings".equals(key)) {
            corrections.clear();
            openSettings();
            return;
        }
        if ("@ime".equals(key)) {
            corrections.clear();
            showPicker();
            return;
        }
        processingKey = true;
        try {
            boolean redraw = assistanceAllowed
                    ? corrections.dispatch(key, alternative, x, y, landscape, adapter, getCurrentInputConnection())
                    : adapter.onKey(key);
            if (redraw) refresh();
            if (panel != null) {
                String intended = corrections.takeConfirmedNeighbor();
                if (intended != null) panel.confirmSuggestedTouch(intended);
                panel.setSuggestion(assistanceAllowed ? corrections.label() : null);
            }
        } finally {
            processingKey = false;
        }
    }

    private void configureCorrections() {
        corrections.configure(this, assistanceAllowed && TypingOptions.suggestions(this),
                assistanceAllowed && TypingOptions.autoCorrect(this),
                assistanceAllowed ? TypingOptions.rules(this) : java.util.Collections.emptyMap());
    }

    private void refresh() {
        if (panel != null) {
            panel.setPrivateField(!assistanceAllowed);
            panel.setFieldPolicy(adapter.basePage(), adapter.asciiOnly(), adapter.numericPin());
            panel.setSourceTextPage(adapter.textPage());
            panel.show(adapter.page(), adapter.shifted(), adapter.capsLocked(), actionLabel, adapter.secondSymbols());
            panel.setSuggestion(assistanceAllowed ? corrections.label() : null);
            refreshClipboardChip();
        }
    }

    @Override public View createImageClipboardPanel(Runnable close) {
        if (!assistanceAllowed) return null;
        prepareToolbarAction();
        return imageClipboard.createPanel(close);
    }

    private void prepareToolbarAction() {
        adapter.flush();
        corrections.clear();
        if (panel != null) {
            panel.clearTouchContext();
            panel.setSuggestion(null);
        }
    }

    private void refreshClipboardChip() {
        if (panel == null) return;
        Uri latest = assistanceAllowed ? imageClipboard.latest() : null;
        clipboardChipUri = latest != null && imageClipboard.canPaste(latest) ? latest : null;
        panel.setRecentClipboardImage(clipboardChipUri == null ? null : imageClipboard.latestThumbnail());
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
