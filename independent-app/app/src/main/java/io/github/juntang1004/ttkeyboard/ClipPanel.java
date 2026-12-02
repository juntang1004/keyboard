package io.github.juntang1004.ttkeyboard;

// Ported verbatim from the user-authored DOROK 4.3.1 keyboard/source ClipPanel.java (a08f1aa); package change only

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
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
        void edit(MixedClips.Item item);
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
        Context context = getContext();
        if (ImageClipboardSettings.enabled(context)) {
            boolean access = AutoScreenshots.hasPhotoAccess(context);
            if (!access || AutoScreenshots.previouslyDisabled(context)) {
                TextView settings = text(access ? "새 스크린샷 기록 켜기" : "사진 전체 접근 허용 · 스크린샷 자동 보관", 13);
                settings.setGravity(Gravity.CENTER);
                settings.setOnClickListener(v -> {
                    if (access) {
                        AutoScreenshots.includeNewScreenshots(context);
                        AutoScreenshots.refresh(context);
                        refresh();
                    } else AutoScreenshots.PermissionActivity.request(context);
                });
                rows.addView(settings, -1, dp(44));
            }
        }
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
        boolean enabled = host.accepts(item);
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
        if (item.image) cardAction(tile, R.drawable.ic_tool_edit, "이미지 편집",
                Gravity.TOP, () -> host.edit(item));
        cardAction(tile, R.drawable.ic_clip_trash, "클립보드에서 삭제",
                Gravity.BOTTOM, () -> MixedClips.remove(c, item));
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

    private void cardAction(FrameLayout tile, int icon, String label, int edge, Runnable action) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(foreground));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setContentDescription(label);
        GradientDrawable face = new GradientDrawable();
        face.setColor(card);
        face.setCornerRadius(dp(14));
        android.graphics.drawable.InsetDrawable inset = new android.graphics.drawable.InsetDrawable(face, dp(7));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x33808080), inset, null));
        button.setPadding(dp(8), dp(8), dp(8), dp(8));
        button.setOnClickListener(v -> action.run());
        tile.addView(button, new FrameLayout.LayoutParams(dp(44), dp(44), edge | Gravity.RIGHT));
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
