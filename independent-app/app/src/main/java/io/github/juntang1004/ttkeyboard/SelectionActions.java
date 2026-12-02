package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

/** Editor actions anchored above the keys when the editor cannot open its own floating menu. */
final class SelectionActions {
    static PopupWindow show(View keyboard, InputConnection connection, boolean selected, Runnable dismiss) {
        Context context = keyboard.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        boolean dark = KeyboardOptions.isDark(context), contrast = KeyboardOptions.highContrast(context);
        int height = Math.round(48 * density), width = Math.min(keyboard.getWidth(), Math.round(340 * density));
        if (width <= 0) return null;
        LinearLayout row = new LinearLayout(context);
        GradientDrawable background = new GradientDrawable();
        background.setColor(contrast ? Color.BLACK : dark ? 0xff312c3c : 0xfff4f1fa);
        background.setCornerRadius(height / 2f);
        if (contrast) background.setStroke(1, Color.WHITE);
        row.setBackground(background);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int ink = contrast || dark ? Color.WHITE : 0xff262035;
        add(row, android.R.string.cut, android.R.id.cut, ink, selected, connection, dismiss);
        add(row, android.R.string.copy, android.R.id.copy, ink, selected, connection, dismiss);
        add(row, android.R.string.paste, android.R.id.paste, ink, true, connection, dismiss);
        add(row, android.R.string.selectAll, android.R.id.selectAll, ink, true, connection, dismiss);
        PopupWindow popup = new PopupWindow(row, width, height, false);
        popup.setBackgroundDrawable(background);
        popup.setOutsideTouchable(true);
        popup.setElevation(6 * density);
        popup.showAsDropDown(keyboard, (keyboard.getWidth() - width) / 2,
                -keyboard.getHeight() - height - Math.round(6 * density), Gravity.LEFT);
        return popup;
    }

    private static void add(LinearLayout row, int label, int action, int ink, boolean enabled,
                            InputConnection connection, Runnable dismiss) {
        TextView button = new TextView(row.getContext());
        button.setText(label);
        button.setTextColor(ink);
        button.setTextSize(14);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(view -> {
            dismiss.run();
            connection.performContextMenuAction(action);
        });
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : .42f);
        row.addView(button, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
    }

    private SelectionActions() {}
}
