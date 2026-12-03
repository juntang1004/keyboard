package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import java.util.function.BiConsumer;

/** Shows the alternatives above the held key while the keyboard owns the pointer. */
final class AlternateKeys {
    static final class Key extends Button {
        private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String choices = "";
        private String cornerHint = "";
        private boolean preferredHangul;

        Key(Context context) {
            super(context);
            hint.setTextAlign(Paint.Align.RIGHT);
        }

        void setAlternates(String values, char hangul, int color, int cornerHintSp, BiConsumer<View, String> input) {
            preferredHangul = hangul != 0;
            choices = preferredHangul ? hangul + values : values;
            if (choices.isEmpty()) return;
            if (cornerHintSp > 0 && !values.isEmpty()) {
                cornerHint = values.substring(0, 1);
                hint.setColor(color);
                hint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, cornerHintSp,
                        getResources().getDisplayMetrics()));
            }
            setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    for (int i = 0; i < choices.length(); i++) {
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(actionId(i), label(i)));
                    }
                }

                @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                    for (int i = 0; i < choices.length(); i++) {
                        if (action == actionId(i)) {
                            input.accept(host, choices.substring(i, i + 1));
                            return true;
                        }
                    }
                    return super.performAccessibilityAction(host, action, args);
                }
            });
        }

        private int actionId(int index) {
            return index == 0 ? AccessibilityNodeInfo.ACTION_LONG_CLICK : 0x01ff0010 + index;
        }

        private String label(int index) {
            char glyph = choices.charAt(index);
            return (Character.isDigit(glyph) ? "숫자 " : "") + glyph + " 입력";
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (cornerHint.isEmpty()) return;
            float inset = 4 * getResources().getDisplayMetrics().density;
            canvas.drawText(cornerHint, getWidth() - getPaddingRight() - inset,
                    getPaddingTop() + inset - hint.ascent(), hint);
        }
    }

    private final View panel;
    private final BiConsumer<View, String> input;
    private PopupWindow popup;
    private LinearLayout candidates;
    private Key anchor;
    private int selected, left, cellWidth;
    private float gestureStart, gestureStep;
    private boolean reversed, drawn;
    private int hintFill, hintInk, selectedFill, selectedInk;

    AlternateKeys(View panel, BiConsumer<View, String> input) {
        this.panel = panel;
        this.input = input;
    }

    static boolean hasChoices(View view) {
        return view instanceof Key && !((Key) view).choices.isEmpty();
    }

    boolean show(View view, float touchX, int hintFill, int hintInk, int accent, int onAccent) {
        if (!hasChoices(view) || !view.isAttachedToWindow()) return false;
        dismiss();
        anchor = (Key) view;
        this.hintFill = hintFill;
        this.hintInk = hintInk;
        selectedFill = hintFill == accent ? onAccent : accent;
        selectedInk = hintFill == accent ? accent : onAccent;
        int[] origin = new int[2], keyPosition = new int[2];
        panel.getLocationInWindow(origin);
        view.getLocationInWindow(keyPosition);
        int keyLeft = keyPosition[0] - origin[0];
        int count = anchor.choices.length();
        cellWidth = Math.min(Math.max(view.getWidth() + dp(10), dp(48)),
                Math.max(1, panel.getWidth() / count));
        int width = count * cellWidth;
        int first = keyLeft + (view.getWidth() - cellWidth) / 2;
        reversed = !anchor.preferredHangul && first + width > panel.getWidth();
        left = reversed ? first - (count - 1) * cellWidth : first;
        left = Math.max(0, Math.min(left, panel.getWidth() - width));
        gestureStart = touchX;
        // At the right edge the choices still read left to right and fit the remaining drag.
        gestureStep = Math.max(1f, Math.min(cellWidth,
                (panel.getWidth() - touchX) / Math.max(1, count - 1)));

        candidates = new LinearLayout(view.getContext()) {
            @Override protected void dispatchDraw(Canvas canvas) {
                super.dispatchDraw(canvas);
                // The timer can fire before the popup's first frame.
                if (candidates == this && popup != null && popup.isShowing() && !drawn) {
                    drawn = true;
                    KeyFeedback.vibrate(getContext());
                }
            }
        };
        candidates.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        for (int i = 0; i < count; i++) {
            TextView candidate = new TextView(view.getContext());
            int index = indexOf(i);
            candidate.setText(anchor.choices.substring(index, index + 1));
            candidate.setTextSize(25);
            candidate.setGravity(Gravity.CENTER);
            candidates.addView(candidate, new LinearLayout.LayoutParams(cellWidth, -1));
        }
        selected = 0;
        colorCandidates();
        int height = Math.max(view.getHeight() + dp(10), dp(52));
        showPopup(candidates, width, height, origin[0] + left, keyPosition[1], hintFill);
        return true;
    }

    void showHint(View key, int label, int color, int textColor) {
        if (!key.isAttachedToWindow()) return;
        dismiss();
        TextView hint = new TextView(key.getContext());
        hint.setText(label);
        hint.setTextSize(15);
        hint.setTextColor(textColor);
        hint.setGravity(Gravity.CENTER);
        int[] origin = new int[2], position = new int[2];
        panel.getLocationInWindow(origin);
        key.getLocationInWindow(position);
        int width = Math.min(panel.getWidth(), Math.max(key.getWidth(), dp(84)));
        if (width <= 0) return;
        int x = Math.max(origin[0], Math.min(position[0] + (key.getWidth() - width) / 2,
                origin[0] + panel.getWidth() - width));
        showPopup(hint, width, Math.max(key.getHeight(), dp(40)), x, position[1], color);
    }

    private void showPopup(View content, int width, int height, int x, int keyTop, int color) {
        popup = new PopupWindow(content, width, height, false);
        popup.setBackgroundDrawable(face(color));
        popup.setTouchable(false);
        popup.setElevation(dp(5));
        popup.setAnimationStyle(0);
        popup.setEnterTransition(null);
        popup.showAtLocation(panel, Gravity.TOP | Gravity.LEFT, x, Math.max(0, keyTop - height));
    }

    void select(float x) {
        if (anchor == null) return;
        int target = anchor.preferredHangul ? Math.round((x - gestureStart) / gestureStep)
                : (int) ((x - left) / cellWidth);
        int column = Math.max(0, Math.min(target, anchor.choices.length() - 1));
        int next = indexOf(column);
        if (selected == next) return;
        selected = next;
        colorCandidates();
    }

    boolean isReady() {
        return drawn && popup != null && popup.isShowing();
    }

    void commit() {
        if (!isReady()) {
            dismiss();
            return;
        }
        Key key = anchor;
        String glyph = key.choices.substring(selected, selected + 1);
        dismiss();
        input.accept(key, glyph);
    }

    void dismiss() {
        if (popup != null) popup.dismiss();
        popup = null;
        anchor = null;
        candidates = null;
        drawn = false;
    }

    private int indexOf(int column) {
        return reversed ? anchor.choices.length() - 1 - column : column;
    }

    private void colorCandidates() {
        for (int i = 0; i < candidates.getChildCount(); i++) {
            TextView label = (TextView) candidates.getChildAt(i);
            boolean active = indexOf(i) == selected;
            label.setBackground(face(active ? selectedFill : hintFill));
            label.setTextColor(active ? selectedInk : hintInk);
        }
    }

    private GradientDrawable face(int color) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(color);
        fill.setCornerRadius(dp(7));
        return fill;
    }

    private int dp(int value) {
        return Math.round(value * panel.getResources().getDisplayMetrics().density);
    }
}
