package io.github.juntang1004.ttkeyboard;

import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Runs the app's standard editing/composition adapter against a local Android text editor. */
final class CalibrationPractice {
    private final TouchCalibrationActivity host;
    private final int index;
    private final String sentence, targetKeys;
    private final EditText field;
    private final TextView feedback;
    private final KeyboardPanel panel;
    private final EditorAdapter adapter;
    private boolean active = true;
    private String wanted = "";

    CalibrationPractice(TouchCalibrationActivity host, int index) {
        this.host = host;
        this.index = index;
        sentence = TouchCalibrationActivity.PROMPTS[index];
        targetKeys = strokes(sentence);
        host.line(host.body, "문장 " + (index + 1) + " / " + TouchCalibrationActivity.PROMPTS.length
                + "  ·  " + (index < 7 ? "한국어" : "영어"), 16, true);
        ProgressBar progress = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(TouchCalibrationActivity.PROMPTS.length);
        progress.setProgress(index + 1);
        progress.setContentDescription("전체 문장 진행도");
        host.body.addView(progress);
        LinearLayout card = host.card();
        host.line(card, sentence, 22, true);
        field = new EditText(host);
        field.setHint("이곳에 예문을 입력하세요");
        field.setContentDescription("따라쓰기 입력");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setShowSoftInputOnFocus(false);
        field.setMinLines(2);
        field.setTextSize(20);
        field.setTextColor(host.ink);
        field.setHintTextColor(host.muted);
        card.addView(field);
        feedback = host.line(card, "", 14, false);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout actions = host.row(host.body);
        host.button(actions, "건너뛰기", false, this::next);
        host.button(actions, "끝내고 결과 보기", true, host::endPractice);
        field.requestFocus();
        InputConnection connection = field.onCreateInputConnection(new EditorInfo());
        adapter = new EditorAdapter(new PracticeEditor(field, connection), SystemClock::uptimeMillis);
        adapter.startInput(field.getInputType(), field.getImeOptions(), 0, false, 0, 0, false);
        if (index >= 7) adapter.onKey("@language");
        panel = new KeyboardPanel(host, this::inputKey);
        panel.setPrivateField(false);
        host.outer.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable e) { if (active) evaluate(e); }
        });
        String restored = host.restoredDraft;
        host.restoredDraft = null;
        if (restored != null && !restored.isEmpty()) {
            field.setText(restored);
            field.setSelection(field.length());
        } else evaluate(field.getText());
        showPanel();
    }

    String draft() { return field.getText().toString(); }

    void stop() {
        active = false;
        panel.setTrainingTarget(null);
        adapter.finishInput();
    }

    private void showPanel() {
        panel.setFieldPolicy(adapter.textPage(), false);
        panel.show(adapter.page(), adapter.shifted(), adapter.capsLocked(), "완료", adapter.secondSymbols());
        panel.setTrainingTarget(wanted);
    }

    private void inputKey(String key) {
        if (!active) return;
        if (key.equals("@settings")) { host.endPractice(); return; }
        Editable e = field.getText();
        adapter.selectionChanged(field.getSelectionStart(), field.getSelectionEnd(),
                BaseInputConnection.getComposingSpanStart(e), BaseInputConnection.getComposingSpanEnd(e));
        adapter.onKey(key);
        if (active) {
            evaluate(field.getText());
            showPanel();
        }
    }

    private void next() {
        if (!active) return;
        if (index + 1 == TouchCalibrationActivity.PROMPTS.length) host.endPractice();
        else { host.prompt = index + 1; host.render(); }
    }

    private static final class WrongText extends ForegroundColorSpan { WrongText(int color) { super(color); } }
    private static final class WrongSpace extends BackgroundColorSpan { WrongSpace() { super(0x44dd365a); } }

    private void evaluate(Editable typed) {
        String actual = typed.toString();
        for (WrongText span : typed.getSpans(0, typed.length(), WrongText.class)) typed.removeSpan(span);
        for (WrongSpace span : typed.getSpans(0, typed.length(), WrongSpace.class)) typed.removeSpan(span);
        String actualKeys = strokes(actual);
        int offset = 0, errors = 0;
        for (int i = 0; i < actual.length();) {
            int end = actual.offsetByCodePoints(i, 1);
            String piece = strokes(actual.substring(i, end));
            if (!targetKeys.startsWith(piece, offset)) {
                typed.setSpan(new WrongText(host.error), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (Character.isWhitespace(actual.charAt(i))) typed.setSpan(new WrongSpace(), i, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                errors++;
            }
            offset += piece.length();
            i = end;
        }
        if (actual.equals(sentence)) {
            wanted = "";
            feedback.setText("문장을 완성했습니다.");
            field.post(() -> { if (active && field.getText().toString().equals(sentence)) next(); });
        } else if (errors > 0 || !targetKeys.startsWith(actualKeys) || actualKeys.length() == targetKeys.length()) {
            wanted = "@backspace";
            feedback.setText("오답 " + Math.max(1, errors) + "자 · 지우기로 고쳐 주세요.");
            feedback.setTextColor(host.error);
        } else {
            String next = targetKeys.substring(actualKeys.length(), actualKeys.length() + 1);
            wanted = " ".equals(next) ? "@space" : next;
            feedback.setText("다음 키  " + ("@space".equals(wanted) ? "공백" : next));
            feedback.setTextColor(host.muted);
        }
        panel.setTrainingTarget(wanted);
    }

    static String strokes(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '가' && c <= '힣') out.append(TouchCalibrationActivity.targets(String.valueOf(c)));
            else out.append(c);
        }
        return out.toString();
    }

    private static final class PracticeEditor implements EditorAdapter.Editor {
        private final EditText field;
        private final InputConnection connection;
        PracticeEditor(EditText field, InputConnection connection) { this.field = field; this.connection = connection; }
        public void beginBatch() { connection.beginBatchEdit(); }
        public void endBatch() { connection.endBatchEdit(); }
        public boolean setComposing(String text) { return connection.setComposingText(text, 1); }
        public boolean commit(String text) { return connection.commitText(text, 1); }
        public boolean replaceOwned(int start, int end, String text) {
            return connection.setSelection(start, end) && connection.commitText(text, 1);
        }
        public void finishComposing() { connection.finishComposingText(); }
        public void deleteBackward() { hardware(KeyEvent.KEYCODE_DEL); }
        public void moveCursor(boolean left) { hardware(left ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT); }
        public boolean sendKeyChar(char c) { return connection.commitText(String.valueOf(c), 1); }
        public void sendEnter() { hardware(KeyEvent.KEYCODE_ENTER); }
        public boolean performAction(int action) { return false; }
        private void hardware(int code) {
            field.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
            field.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        }
    }
}
