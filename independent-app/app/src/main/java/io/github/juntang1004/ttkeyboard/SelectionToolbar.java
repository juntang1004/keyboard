package io.github.juntang1004.ttkeyboard;

import android.annotation.TargetApi;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.text.Layout;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.HandwritingGesture;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SelectRangeGesture;
import android.view.inputmethod.TextBoundsInfo;

import java.util.function.BooleanSupplier;

/** Requests the host's floating selection actions using the current range, without changing text. */
@TargetApi(34)
final class SelectionToolbar {
    private record Range(int start, int end) {}

    static void show(InputMethodService service, View keyboard, InputConnection connection, BooleanSupplier current) {
        show(service, keyboard, connection, current, () -> {});
    }

    static void show(InputMethodService service, View keyboard, InputConnection connection,
                     BooleanSupplier current, Runnable fallback) {
        EditorInfo info = service.getCurrentInputEditorInfo();
        if (connection == null || keyboard == null || info == null
                || !info.getSupportedHandwritingGestures().contains(SelectRangeGesture.class)) {
            if (current.getAsBoolean()) fallback.run();
            return;
        }
        WindowManager windows = keyboard.getContext().getSystemService(WindowManager.class);
        if (windows == null) {
            if (current.getAsBoolean()) fallback.run();
            return;
        }
        RectF visible = new RectF(windows.getMaximumWindowMetrics().getBounds());
        int[] keyboardPosition = new int[2];
        keyboard.getLocationOnScreen(keyboardPosition);
        if (keyboardPosition[1] > visible.top) visible.bottom = Math.min(visible.bottom, keyboardPosition[1]);
        boolean[] completed = {false};
        Runnable unavailable = () -> {
            if (completed[0] || !current.getAsBoolean()) return;
            completed[0] = true;
            fallback.run();
        };
        try {
            Range selection = readSelection(connection);
            if (selection == null) {
                unavailable.run();
                return;
            }
            keyboard.postDelayed(unavailable, 320);
            connection.requestTextBoundsInfo(visible, service.getMainExecutor(), result -> {
                TextBoundsInfo bounds = result.getTextBoundsInfo();
                if (completed[0] || !current.getAsBoolean()) return;
                try {
                    if (!selection.equals(readSelection(connection))) return;
                    SelectRangeGesture gesture = bounds == null ? null : gestureFor(bounds, selection);
                    if (gesture == null) unavailable.run();
                    else connection.performHandwritingGesture(gesture, service.getMainExecutor(), status -> {
                        if (status == InputConnection.HANDWRITING_GESTURE_RESULT_SUCCESS) {
                            completed[0] = true;
                            keyboard.removeCallbacks(unavailable);
                        } else unavailable.run();
                    });
                } catch (RuntimeException ignored) {
                    unavailable.run();
                }
            });
        } catch (RuntimeException ignored) {
            unavailable.run();
        }
    }

    private static Range readSelection(InputConnection connection) {
        ExtractedText text = connection.getExtractedText(new ExtractedTextRequest(), 0);
        if (text == null || text.startOffset < 0 || text.selectionStart < 0 || text.selectionEnd < 0
                || text.selectionStart == text.selectionEnd) return null;
        return new Range(text.startOffset + Math.min(text.selectionStart, text.selectionEnd),
                text.startOffset + Math.max(text.selectionStart, text.selectionEnd));
    }

    private static SelectRangeGesture gestureFor(TextBoundsInfo bounds, Range selection) {
        if (selection.start < bounds.getStartIndex() || selection.end > bounds.getEndIndex()) return null;
        RectF start = target(bounds, selection.start, true);
        RectF end = target(bounds, selection.end - 1, false);
        if (start == null || end == null) return null;
        Matrix toScreen = new Matrix();
        bounds.getMatrix(toScreen);
        toScreen.mapRect(start);
        toScreen.mapRect(end);
        return new SelectRangeGesture.Builder().setGranularity(HandwritingGesture.GRANULARITY_CHARACTER)
                .setSelectionStartArea(start).setSelectionEndArea(end).build();
    }

    private static RectF target(TextBoundsInfo bounds, int index, boolean start) {
        var graphemes = bounds.getGraphemeSegmentFinder();
        int first = graphemes.previousStartBoundary(index + 1);
        int last = graphemes.nextEndBoundary(index);
        if (first < bounds.getStartIndex() || last <= first || last > bounds.getEndIndex()) return null;
        RectF area = new RectF(), character = new RectF();
        for (int i = first; i < last; i++) {
            bounds.getCharacterBounds(i, character);
            area.union(character);
        }
        if (area.isEmpty()) return null;
        area.inset(area.width() * 0.3f, area.height() * 0.3f);
        int[] hit = bounds.getRangeForRect(area, graphemes, Layout.INCLUSION_STRATEGY_CONTAINS_CENTER);
        return hit != null && (start ? hit[0] == index : hit[1] == index + 1) ? area : null;
    }

    private SelectionToolbar() {}
}
