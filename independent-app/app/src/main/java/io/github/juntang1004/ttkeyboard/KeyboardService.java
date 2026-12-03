package io.github.juntang1004.ttkeyboard;

import android.content.Intent;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;
import android.widget.PopupWindow;
import io.github.juntang1004.ttkeyboard.engine.HangulComposer;
import java.util.ArrayDeque;

/**
 * IME entry point. CorrectionSession keeps a bounded, transient keystroke window for
 * eligible text fields. Private fields bypass suggestion and touch learning.
 */
public final class KeyboardService extends InputMethodService implements KeyboardPanel.Listener {
    private record PastedText(int end, String text, String previous) {}
    private static final int MAX_PASTE_UNDO = 16;
    private static final int MAX_UNDO_TEXT = 8192;
    private final EditorAdapter adapter = new EditorAdapter(new ConnectionEditor(), SystemClock::uptimeMillis);
    private final ArrayDeque<PastedText> pastedText = new ArrayDeque<>();
    private KeyboardPanel panel;
    private ImageClipboardController imageClipboard;
    private final CorrectionSession corrections = new CorrectionSession();
    private boolean assistanceAllowed, searchTools, searchClipboard;
    private EditorInfo boundEditor;
    private InputConnection boundConnection;
    private android.os.IBinder boundToken;
    private boolean processingKey;
    private long selectionRequest;
    private int shiftSelectionAnchor = -1;
    private PopupWindow selectionActions;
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
        corrections.setOnPreview(this::refreshCorrectionChip);
        appearance = KeyboardOptions.prefs(this);
        appearance.registerOnSharedPreferenceChangeListener(appearanceChanged);
        ToolbarOptions.prefs(this).registerOnSharedPreferenceChangeListener(appearanceChanged);
        TypingOptions.prefs(this).registerOnSharedPreferenceChangeListener(typingChanged);
        TypingOptions.rulePrefs(this).registerOnSharedPreferenceChangeListener(typingChanged);
        KeyFeedback.acquire(this);
        KoreanLexicon.preload(this);
        imageClipboard = new ImageClipboardController(this);
        imageClipboard.setTextSink(this::pasteText);
        imageClipboard.setOnChangedListener(this::refreshClipboardChip);
    }

    @Override
    public View onCreateInputView() {
        // Called again after configuration changes (rotation, theme, density); a fresh panel
        // measures for the new window. Close composition so the old view cannot leave stale state.
        adapter.flush();
        if (getWindow() != null && getWindow().getWindow() != null)
            getWindow().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SPLIT_TOUCH);
        if (panel != null) closeTools();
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
        cancelShiftSelection();
        InputConnection current = getCurrentInputConnection();
        android.view.inputmethod.InputBinding binding = getCurrentInputBinding();
        android.os.IBinder token = binding == null ? null : binding.getConnectionToken();
        boolean allowed = info != null && EditorPolicy.allowsTypingAssistance(info.inputType, info.imeOptions);
        boolean nextSearchTools = EditorPolicy.allowsSearchTools(info);
        boolean same = restarting && (assistanceAllowed || searchTools) && (allowed || nextSearchTools) && current != null
                && (boundConnection == current || (token != null && token.equals(boundToken)))
                && boundEditor != null && java.util.Objects.equals(boundEditor.packageName, info.packageName)
                && boundEditor.fieldId == info.fieldId && boundEditor.inputType == info.inputType
                && boundEditor.imeOptions == info.imeOptions && boundEditor.actionId == info.actionId
                && android.text.TextUtils.equals(boundEditor.actionLabel, info.actionLabel);
        boundEditor = info;
        boundConnection = current;
        boundToken = token;
        if (!same) pastedText.clear();
        if (same && corrections.ownsCurrentSelection(adapter, current)
                && (!adapter.composing() || (adapter.composingStart() >= 0
                    && current.setComposingRegion(adapter.composingStart(), adapter.caretPosition())))) return;
        imageClipboard.setActive(false);
        imageClipboard.setEditor(info);
        closeTools();
        assistanceAllowed = allowed;
        searchTools = nextSearchTools;
        searchClipboard = EditorPolicy.allowsSearchClipboard(info);
        configureCorrections();
        updatePanelAccess();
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
        imageClipboard.setActive(mediaToolsAllowed());
        refresh();
    }

    @Override
    public void onFinishInputView(boolean finishingInput) {
        cancelShiftSelection();
        imageClipboard.setActive(false);
        closeTools();
        if (panel != null && assistanceAllowed) panel.finishTouchInput();
        corrections.finishRetype();
        corrections.clear();
        if (panel != null) panel.cancelKeyRepeats();
        adapter.flush();
        super.onFinishInputView(finishingInput);
    }

    @Override
    public void onFinishInput() {
        cancelShiftSelection();
        boundEditor = null;
        boundConnection = null;
        boundToken = null;
        imageClipboard.finishEditor();
        closeTools();
        if (panel != null && assistanceAllowed) panel.finishTouchInput();
        assistanceAllowed = false;
        searchTools = searchClipboard = false;
        if (panel != null) panel.setPrivateField(true);
        pastedText.clear();
        corrections.finishRetype();
        corrections.clear();
        adapter.finishInput();
        super.onFinishInput();
    }

    @Override
    public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                  int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (selectionActions != null && (oldSelStart != newSelStart || oldSelEnd != newSelEnd))
            dismissSelectionActions();
        if (!processingKey && shiftSelectionAnchor >= 0 && newSelStart >= 0 && newSelStart == newSelEnd
                && newSelEnd != shiftSelectionAnchor) {
            InputConnection connection = getCurrentInputConnection();
            if (collapsedCaret(connection) == newSelEnd && connection.setSelection(shiftSelectionAnchor, newSelEnd)) {
                if (panel != null) panel.notifySelectionMoved();
                adapter.selectionChanged(shiftSelectionAnchor, newSelEnd, -1, -1);
                return;
            }
        }
        if (adapter.consumeEarlierComposingSelection(newSelStart, newSelEnd, candidatesStart, candidatesEnd)) return;
        if (correctionAllowed() && adapter.caretPosition() < 0 && newSelStart == newSelEnd
                && corrections.anchorReportedComposition(getCurrentInputConnection(), newSelEnd, candidatesStart, candidatesEnd)) {
            adapter.selectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd);
            return;
        }
        if (correctionAllowed() && !processingKey && newSelStart == newSelEnd
                && newSelEnd != adapter.caretPosition() && corrections.ownsCurrentSelection(adapter, getCurrentInputConnection())) return;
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
        cancelShiftSelection();
        closeTools();
        imageClipboard.destroy();
        if (appearance != null) appearance.unregisterOnSharedPreferenceChangeListener(appearanceChanged);
        ToolbarOptions.prefs(this).unregisterOnSharedPreferenceChangeListener(appearanceChanged);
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
        handleTouchKey(key, alternative, x, y, x, landscape);
    }

    @Override
    public void onRemappedTouchKey(String key, float rawX, boolean landscape) {
        handleTouchKey(key, null, Float.NaN, Float.NaN, rawX, landscape);
    }

    private void handleTouchKey(String key, String alternative, float x, float y, float directionalX, boolean landscape) {
        long request = ++selectionRequest;
        dismissSelectionActions();
        if (KeyGestures.SELECT_CANCEL.equals(key)) {
            shiftSelectionAnchor = -1;
            return;
        }
        if (KeyGestures.SELECT_FINISH.equals(key)) {
            finishShiftSelection(request);
            return;
        }
        if ("@undo".equals(key)) {
            undoToolbarAction();
            return;
        }
        if ("@voice".equals(key)) {
            if (toolsAllowed()) {
                prepareToolbarAction();
                VoiceInput.switchToVoice(this);
            }
            return;
        }
        if ("@pasteclip".equals(key)) {
            if (mediaToolsAllowed() && imageClipboard.chip() != null) {
                prepareToolbarAction();
                if (!imageClipboard.pasteChip()) Toast.makeText(this,
                        R.string.tt_clip_paste_unavailable, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if ("@settings".equals(key)) {
            corrections.finishRetype();
            corrections.clear();
            openSettings();
            return;
        }
        if ("@ime".equals(key)) {
            corrections.finishRetype();
            corrections.clear();
            showPicker();
            return;
        }
        if (trainingEditor() && Calib.trainKey(EditorPolicy.Page.KOREAN, key, x, y)) return;
        if (KeyGestures.handles(key)) {
            corrections.clear();
            if (panel != null) {
                panel.clearTouchContext();
                panel.setSuggestion(null);
            }
            processingKey = true;
            try {
                KeyGestures.apply(this, adapter, key);
                if (KeyGestures.SELECT_START.equals(key) && assistanceAllowed && KeyGestureOptions.shiftSelection(this)) {
                    int position = collapsedCaret(getCurrentInputConnection());
                    shiftSelectionAnchor = position >= 0 ? position : adapter.caretPosition();
                }
            } finally {
                processingKey = false;
            }
            return;
        }
        if (!"@shift".equals(key)) pastedText.clear();
        processingKey = true;
        try {
            boolean redraw = correctionAllowed()
                    ? corrections.dispatch(key, alternative, x, y, directionalX, landscape,
                            panel != null && panel.splitKeyLayout(), adapter, getCurrentInputConnection())
                    : adapter.onKey(key);
            if (redraw) refresh();
            if (panel != null) {
                String intended = corrections.takeConfirmedNeighbor();
                if (intended != null) panel.confirmSuggestedTouch(intended);
                refreshCorrectionChip();
            }
        } finally {
            processingKey = false;
        }
    }

    private void refreshCorrectionChip() {
        if (panel == null) return;
        String suggestion = correctionAllowed() ? corrections.label() : null;
        String applied = correctionAllowed() && suggestion == null ? corrections.appliedLabel() : null;
        boolean hold = correctionAllowed() && applied == null && suggestion == null
                && corrections.holdsCorrectionSlot();
        String label = applied != null ? applied : hold ? corrections.pendingLabel() : suggestion;
        panel.setCorrection(label, applied != null, hold, applied == null && corrections.combinedPreview());
    }

    private void configureCorrections() {
        corrections.configure(this, assistanceAllowed && TypingOptions.suggestions(this),
                assistanceAllowed && TypingOptions.autoCorrect(this),
                assistanceAllowed ? TypingOptions.rules(this) : java.util.Collections.emptyMap(),
                searchTools && !assistanceAllowed);
    }

    @Override public boolean trainingEditor() {
        return Calib.trainingFor(this, getCurrentInputEditorInfo());
    }

    private boolean correctionAllowed() { return assistanceAllowed || searchTools; }

    private boolean toolsAllowed() { return correctionAllowed() || trainingEditor(); }

    private boolean mediaToolsAllowed() { return assistanceAllowed || searchClipboard || trainingEditor(); }

    private void updatePanelAccess() {
        if (panel != null)
            panel.setEditorAccess(!assistanceAllowed, imageClipboard.selectionToolbar(), searchTools, searchClipboard);
    }

    private void refresh() {
        if (panel != null) {
            updatePanelAccess();
            boolean training = trainingEditor();
            EditorPolicy.Page page = training ? EditorPolicy.Page.KOREAN : adapter.page();
            panel.setFieldPolicy(training ? page : adapter.basePage(), !training && adapter.asciiOnly(), !training && adapter.numericPin());
            panel.setSourceTextPage(training ? page : adapter.textPage());
            panel.show(page, !training && adapter.shifted(), !training && adapter.capsLocked(), actionLabel,
                    !training && adapter.secondSymbols());
            refreshCorrectionChip();
            refreshClipboardChip();
        }
    }

    @Override public View createClipboardPanel(Runnable close) {
        if (mediaToolsAllowed()) prepareToolbarAction();
        else if (!imageClipboard.selectionToolbar()) return null;
        return imageClipboard.createPanel(close);
    }

    @Override public View createSketchPanel(Runnable close, int keyboardHeight) {
        if (!mediaToolsAllowed()) return null;
        prepareToolbarAction();
        return imageClipboard.createSketchPanel(close, keyboardHeight);
    }

    @Override public InputConnection toolConnection() {
        if (!toolsAllowed()) return null;
        prepareToolbarAction();
        return getCurrentInputConnection();
    }

    private void closeTools() {
        imageClipboard.invalidateSketch();
        if (panel != null) panel.closeTools();
    }

    private void prepareToolbarAction() {
        cancelShiftSelection();
        adapter.flush();
        corrections.finishRetype();
        corrections.clear();
        if (panel != null) {
            panel.clearTouchContext();
            panel.setSuggestion(null);
        }
    }

    private boolean pasteText(String text) {
        if (!toolsAllowed()) return false;
        prepareToolbarAction();
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return false;
        int start = adapter.caretPosition();
        CharSequence selected = connection.getSelectedText(0);
        boolean knownSelection = selected != null || !adapter.hasSelection();
        String previous = selected == null ? "" : selected.toString();
        if (start < 0 && previous.isEmpty() && knownSelection) start = collapsedCaret(connection);
        if (!connection.commitText(text, 1)) return false;
        int end = start < 0 ? -1 : start + text.length();
        adapter.replacementCommitted(end);
        if (end < 0 || text.isEmpty() || !knownSelection
                || text.length() > MAX_UNDO_TEXT || previous.length() > MAX_UNDO_TEXT) {
            pastedText.clear();
        } else {
            if (pastedText.size() == MAX_PASTE_UNDO) pastedText.removeFirst();
            pastedText.addLast(new PastedText(end, text, previous));
        }
        return true;
    }

    private void undoToolbarAction() {
        if (!toolsAllowed()) return;
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        corrections.discardRetype();
        processingKey = true;
        try {
            if (corrections.undo(adapter, connection) || undoPaste(connection)) {
                if (panel != null) panel.clearTouchContext();
                refreshCorrectionChip();
            } else {
                prepareToolbarAction();
                if (!connection.performContextMenuAction(android.R.id.undo)) {
                    long now = SystemClock.uptimeMillis();
                    connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                            KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON));
                    connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP,
                            KeyEvent.KEYCODE_Z, 0, KeyEvent.META_CTRL_ON));
                }
            }
        } finally {
            processingKey = false;
        }
    }

    private boolean undoPaste(InputConnection connection) {
        PastedText last = pastedText.peekLast();
        if (last == null) return false;
        int live = collapsedCaret(connection);
        CharSequence tail = connection.getTextBeforeCursor(last.text.length(), 0);
        if ((live >= 0 && live != last.end) || adapter.hasSelection()
                || tail == null || !last.text.contentEquals(tail)) {
            pastedText.clear();
            return false;
        }
        if (live == last.end) adapter.replacementCommitted(live);
        if (adapter.caretPosition() != last.end
                || !CorrectionSession.replace(adapter, connection, last.text, last.previous, tail.toString())) {
            pastedText.clear();
            return false;
        }
        pastedText.removeLast();
        cancelShiftSelection();
        corrections.clear();
        return true;
    }

    private static int collapsedCaret(InputConnection connection) {
        if (connection == null) return -1;
        ExtractedText text = connection.getExtractedText(new ExtractedTextRequest(), 0);
        return text != null && text.startOffset >= 0 && text.selectionStart >= 0 && text.selectionStart == text.selectionEnd
                ? text.startOffset + text.selectionEnd : -1;
    }

    private void finishShiftSelection(long request) {
        int anchor = shiftSelectionAnchor;
        shiftSelectionAnchor = -1;
        InputConnection connection = getCurrentInputConnection();
        KeyboardPanel keyboard = panel;
        if (!assistanceAllowed || connection == null || keyboard == null || !keyboard.isAttachedToWindow()) return;
        keyboard.postDelayed(() -> {
            if (request != selectionRequest || connection != getCurrentInputConnection()) return;
            int caret = collapsedCaret(connection);
            if (anchor >= 0 && caret >= 0 && caret != anchor) connection.setSelection(anchor, caret);
            boolean selected = hasSelectedText(connection);
            Runnable fallback = () -> {
                if (request == selectionRequest && connection == getCurrentInputConnection()
                        && keyboard.isShown() && keyboard.isAttachedToWindow()) {
                    selectionActions = SelectionActions.show(keyboard, connection, hasSelectedText(connection),
                            this::dismissSelectionActions);
                }
            };
            if (!selected || android.os.Build.VERSION.SDK_INT < 34) fallback.run();
            else SelectionToolbar.show(this, keyboard, connection,
                    () -> request == selectionRequest && connection == getCurrentInputConnection(), fallback);
        }, 45);
    }

    private static boolean hasSelectedText(InputConnection connection) {
        return !android.text.TextUtils.isEmpty(connection.getSelectedText(0));
    }

    private void cancelShiftSelection() {
        selectionRequest++;
        shiftSelectionAnchor = -1;
        dismissSelectionActions();
    }

    private void dismissSelectionActions() {
        if (selectionActions != null) {
            selectionActions.dismiss();
            selectionActions = null;
        }
    }

    private void refreshClipboardChip() {
        if (panel == null) return;
        panel.setClipboardChip(imageClipboard.toolbarChip());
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

        /** DOROK Ext.reopenPrevious, using this IME's composer instead of reflection. */
        @Override public int reopenPrevious(HangulComposer composer, int expectedCaret, boolean deleting) {
            if (!assistanceAllowed) return -1;
            boolean enabled = deleting ? KeyboardOptions.deleteCommittedJamo(KeyboardService.this)
                    : KeyboardOptions.resumeHangul(KeyboardService.this);
            if (!enabled) return -1;
            InputConnection ic = connection();
            if (ic == null) return -1;
            ExtractedTextRequest request = new ExtractedTextRequest();
            request.hintMaxChars = 1;
            request.hintMaxLines = 1;
            try {
                ExtractedText et = ic.getExtractedText(request, 0);
                if (et == null || et.startOffset < 0 || et.selectionStart < 0
                        || et.selectionStart != et.selectionEnd) return -1;
                int cursor = et.startOffset + et.selectionStart;
                if (cursor < 1 || (expectedCaret >= 0 && cursor != expectedCaret)) return -1;
                CharSequence previous = ic.getTextBeforeCursor(1, 0);
                if (previous == null || previous.length() != 1 || !composer.reopen(previous.charAt(0))) return -1;
                if (ic.setComposingRegion(cursor - 1, cursor)) return cursor - 1;
            } catch (RuntimeException ignored) {
                // Some editors reject reopening; the new key still starts its own composition.
            }
            composer.reset();
            return -1;
        }

        @Override public boolean commit(String text) {
            InputConnection ic = connection();
            return ic != null && ic.commitText(text, 1);
        }

        @Override public int reopenSplit(String expected, int expectedCaret) {
            InputConnection ic = connection();
            if (ic == null) return -1;
            try {
                int end = expectedCaret;
                ExtractedTextRequest request = new ExtractedTextRequest();
                request.hintMaxChars = expected.length();
                request.hintMaxLines = 1;
                ExtractedText text = ic.getExtractedText(request, 0);
                if (text != null && text.startOffset >= 0 && text.selectionStart >= 0) {
                    if (text.selectionStart != text.selectionEnd) return -1;
                    end = text.startOffset + text.selectionEnd;
                    if (expectedCaret >= 0 && end != expectedCaret) return -1;
                }
                int start = end - expected.length();
                if (start >= 0 && android.text.TextUtils.equals(expected, ic.getTextBeforeCursor(expected.length(), 0))
                        && ic.setComposingRegion(start, end)) return start;
            } catch (RuntimeException ignored) {
                // Unsupported editors can still delete the last jamo in the current syllable.
            }
            return -1;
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
