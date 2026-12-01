package com.thock.keyboard;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.SuggestionSpan;
import android.view.View;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

import java.lang.reflect.Field;

/** Instrument the installed IME with an EditText in dev.keyboard.imageprobe (separate UID). */
public class CorrectionMarksDeviceTest extends Instrumentation {
    private interface Check { void run() throws Exception; }
    private Throwable failure;
    private Context context;
    private Typo.Host host;
    private InputConnection ic;
    private boolean web;

    @Override public void onCreate(Bundle args) { super.onCreate(args); web = args != null && "true".equals(args.getString("web")); start(); }

    private void ui(Check check) throws Exception {
        runOnMainSync(() -> { try { check.run(); } catch (Throwable e) { failure = e; } });
        if (failure != null) throw new Exception(failure);
    }

    private static Object field(String name) throws Exception {
        Field f = Ext.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void require(boolean value, String msg) {
        if (!value) throw new AssertionError(msg);
    }

    private void checkMark(String text, String alternate, boolean red) {
        ExtractedTextRequest req = new ExtractedTextRequest();
        req.flags = InputConnection.GET_TEXT_WITH_STYLES;
        ExtractedText e = ic.getExtractedText(req, 0);
        require(e != null && e.text != null && e.text.toString().contains(text), "missing editor text: " + text);
        if (web && !(e.text instanceof Spanned)) {
            Bundle stage = new Bundle();
            stage.putString("plain_web_editor", "Editor returned plain text; underline color unavailable");
            sendStatus(1, stage);
            return;
        }
        require(e.text instanceof Spanned, "editor returned no styled text");
        Spanned s = (Spanned) e.text;
        int i = s.toString().lastIndexOf(text);
        require(i >= 0, "missing word: " + text + " in " + s);
        for (SuggestionSpan span : s.getSpans(i, i + text.length(), SuggestionSpan.class)) {
            if (span.getSuggestions().length == 0 || !alternate.equals(span.getSuggestions()[0])) continue;
            require(((span.getFlags() & SuggestionSpan.FLAG_MISSPELLED) != 0) == red, "wrong mark kind");
            require(!red || android.os.Build.VERSION.SDK_INT < 31 || (span.getFlags() & SuggestionSpan.FLAG_EASY_CORRECT) == 0, "interactive editor correction mode");
            TextPaint paint = new TextPaint();
            span.updateDrawState(paint);
            int rgb = paint.underlineColor;
            int r = android.graphics.Color.red(rgb), g = android.graphics.Color.green(rgb);
            require(rgb != 0 && (red ? r > g : r == g), "unexpected underline color " + Integer.toHexString(rgb));
            return;
        }
        throw new AssertionError("missing mark for " + text + " in " + s);
    }

    private void waitChip(String expected) throws Exception {
        for (int i = 0; i < 50; i++) {
            boolean[] shown = {false};
            ui(() -> {
                android.widget.TextView chip = (android.widget.TextView) field("tbFix");
                shown[0] = chip.isShown() && chip.getText().toString().endsWith(" → " + expected);
                if (shown[0]) chip.performClick();
            });
            if (shown[0]) return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("missing toolbar candidate " + expected);
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        try {
            context = getTargetContext();
            Intent intent = new Intent().setClassName("dev.keyboard.imageprobe", "dev.keyboard.imageprobe.EditorActivity")
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            String editorPackage = web ? "org.chromium.webview_shell" : "dev.keyboard.imageprobe";
            // For the WebView case, the driver opens the HTML field and focuses it first.
            if (!web) context.startActivity(intent);
            for (int i = 0; i < 500 && ic == null; i++) {
                ui(() -> {
                    InputMethodService ime = (InputMethodService) field("svc");
                    if (ime != null && ime.getCurrentInputEditorInfo() != null &&
                            editorPackage.equals(ime.getCurrentInputEditorInfo().packageName)) {
                        host = (Typo.Host) field("typoHost");
                        ic = host.ic();
                    }
                });
                SystemClock.sleep(100);
            }
            require(ic != null, "no external editor input connection");
            ui(() -> {
                ic.performContextMenuAction(android.R.id.selectAll);
                ic.commitText("하규", 1);
                String old = Typo.rules.put("하규", "학교");
                try { Typo.beforeBoundary(host, context, false); }
                finally { if (old == null) Typo.rules.remove("하규"); else Typo.rules.put("하규", old); }
                ic.commitText(" ", 1);
                checkMark("학교", "하규", false);
                ic.commitText("됬다 ", 1);
                Typo.Host spelling = (Typo.Host) field("spellHost");
                InputConnection guarded = new android.view.inputmethod.InputConnectionWrapper(ic, false) {
                    @Override public boolean setSelection(int start, int end) {
                        require(start == end, "IME requested a word selection during spelling registration");
                        return super.setSelection(start, end);
                    }
                };
                Spell.afterBoundary(new Typo.Host() {
                    public InputConnection ic() { return guarded; }
                    public android.view.inputmethod.EditorInfo editor() { return spelling.editor(); }
                    public void finishComposing() { spelling.finishComposing(); }
                    public void show(String label) { spelling.show(label); }
                }, context, false);
                checkMark("됬다", "됐다", true);
                ExtractedText caret = ic.getExtractedText(new ExtractedTextRequest(), 0);
                require(caret != null && caret.selectionStart == 6 && caret.selectionEnd == 6,
                        "spelling mark selected text or moved caret");
                ic.commitText("다음", 1);
                require(ic.setSelection(1, 1), "setSelection failed");
            });
            waitChip("하규");
            ui(() -> { checkMark("하규", "학교", false); ic.setSelection(0, 0); });
            waitChip("학교");
            ui(() -> { checkMark("학교", "하규", false); ic.setSelection(4, 4); });
            waitChip("됐다");
            ui(() -> {
                ExtractedText e = ic.getExtractedText(new ExtractedTextRequest(), 0);
                require(e != null && "학교 됐다 다음".contentEquals(e.text), "wrong final document");
            });
            output.putString("result", web ? "PASS: WebView cursor alternatives, both toggles and spelling acceptance" :
                    "PASS: remote EditText, gray/red rendering, both gray toggles, red acceptance");
            finish(-1, output);
        } catch (Throwable e) {
            output.putString("failure", android.util.Log.getStackTraceString(e));
            finish(0, output);
        }
    }
}
