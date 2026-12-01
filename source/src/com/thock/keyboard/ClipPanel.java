package com.thock.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/** Clipboard overlay stays inside the measured keyboard bounds. */
final class ClipPanel extends LinearLayout {
    interface Host {
        boolean accepts(MixedClips.Item item);
        void paste(MixedClips.Item item);
    }
    private final int foreground, card;
    private final Host host;
    private final LinearLayout rows;

    ClipPanel(Context c, int background, int foreground, int card, Host host) {
        super(c);
        this.foreground = foreground;
        this.card = card;
        this.host = host;
        setOrientation(VERTICAL);
        setBackgroundColor(background);
        setClickable(true);
        ScrollView scroll = new ScrollView(c);
        rows = new LinearLayout(c);
        rows.setOrientation(VERTICAL);
        scroll.addView(rows);
        addView(scroll, new LayoutParams(-1, 0, 1));
    }

    void open() { refresh(); }

    void refresh() {
        List<MixedClips.Item> items = MixedClips.items(getContext());
        rows.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = text("복사한 글과 이미지가 여기에 표시돼요", 14);
            empty.setGravity(Gravity.CENTER);
            rows.addView(empty, -1, dp(86));
        }
        for (int i = 0; i < items.size(); i += 3) {
            LinearLayout line = new LinearLayout(getContext());
            for (int j = 0; j < 3; j++) {
                View v = i + j < items.size() ? tile(items.get(i + j)) : new View(getContext());
                LayoutParams lp = new LayoutParams(0, dp(102), 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                line.addView(v, lp);
            }
            rows.addView(line);
        }
    }

    private View tile(MixedClips.Item item) {
        Context c = getContext();
        FrameLayout tile = new FrameLayout(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(9));
        tile.setBackground(bg);
        tile.setClipToOutline(true);
        boolean enabled = !item.image || host.accepts(item);
        if (item.image) {
            ImageView image = new ImageView(c);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(image, -1, -1);
            image.post(() -> {
                if (image.isAttachedToWindow()) MixedClips.preview(c, item, image.getWidth(), image.getHeight(), image::setImageBitmap);
            });
            if (!enabled) tile.addView(new Hatch(c), -1, -1);
        } else {
            TextView label = text(item.value, 14);
            label.setPadding(dp(9), dp(6), dp(9), dp(6));
            label.setMaxLines(3);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(label);
        }
        tile.setContentDescription(item.image ? (enabled ? "이미지" : "이 입력칸에서 사용할 수 없는 이미지") : item.value);
        if (enabled) tile.setOnClickListener(v -> host.paste(item));
        tile.setOnLongClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(c, tile);
            menu.getMenu().add("삭제").setOnMenuItemClickListener(entry -> {
                MixedClips.remove(c, item);
                return true;
            });
            menu.show();
            return true;
        });
        return tile;
    }

    private final class Hatch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Hatch(Context c) { super(c); }
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(0x90909090);
            paint.setColor(0x99ffffff);
            paint.setStrokeWidth(dp(1));
            for (int x = -getHeight(); x < getWidth(); x += dp(19))
                canvas.drawLine(x, getHeight(), x + getHeight(), 0, paint);
        }
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(foreground);
        return t;
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
