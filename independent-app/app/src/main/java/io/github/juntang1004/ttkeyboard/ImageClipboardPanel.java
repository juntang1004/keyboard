package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Private image gallery within the keyboard. All interaction stays in the IME window. */
final class ImageClipboardPanel extends LinearLayout {
    private final ImageClipboardController controller;
    private final Runnable close;
    private final int ink;
    private final LinearLayout contents;
    private final TextView status;
    private final Button clear;
    private final List<Uri> visible = new ArrayList<>();
    private final List<ImageView> previews = new ArrayList<>();
    private boolean confirming;

    ImageClipboardPanel(Context c, ImageClipboardController controller, Runnable close) {
        super(c);
        this.controller = controller;
        this.close = close;
        boolean dark = KeyboardOptions.isDark(c);
        ink = dark ? Color.WHITE : Color.rgb(36,39,44);
        setOrientation(VERTICAL);
        setBackgroundColor(dark ? Color.rgb(38,41,47) : Color.rgb(246,247,249));
        setPadding(dp(5), 0, dp(5), dp(2));
        LinearLayout bar = row();
        addView(bar);
        Button back = button("뒤로", "자판으로 돌아가기", () -> {
            if (confirming) { confirming = false; refresh(); } else close.run();
        });
        bar.addView(back, new LayoutParams(-2, dp(46)));
        TextView title = text("이미지 클립보드", 16);
        bar.addView(title, new LayoutParams(0, -2, 1));
        clear = button("전체 삭제", "저장한 이미지 전체 삭제", () -> {
            if (confirming) {
                AutoScreenshots.resetAfterClear(c);
                MixedClips.clear(c);
            }
            confirming = !confirming;
            refresh();
        });
        bar.addView(clear, new LayoutParams(-2, dp(46)));
        status = text("", 13);
        addView(status);
        ScrollView scroll = new ScrollView(c);
        addView(scroll, new LayoutParams(-1, 0, 1));
        contents = new LinearLayout(c);
        contents.setOrientation(VERTICAL);
        scroll.addView(contents);
        refresh();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refresh();
    }

    void refresh() {
        Context c = getContext();
        boolean allowed = controller.showHistory();
        List<MixedClips.Item> items = allowed ? MixedClips.items(c) : java.util.Collections.emptyList();
        clear.setVisibility(items.isEmpty() ? GONE : VISIBLE);
        if (items.isEmpty()) confirming = false;
        clear.setText(confirming ? "삭제 확인" : "전체 삭제");
        clear.setContentDescription(confirming ? "전체 삭제 확인" : "저장한 이미지 전체 삭제");
        String message = "";
        if (!allowed) message = "설정에서 이미지 기록을 켠 뒤 일반 입력칸에서 열어 주세요.";
        else if (items.isEmpty()) message = "저장된 이미지가 없습니다.";
        else if (confirming) message = "저장한 이미지를 모두 삭제할까요? 뒤로를 누르면 취소합니다.";
        else if (!controller.canPaste(items.get(0).uri)) message = "이 입력칸이 지원하는 형식의 이미지만 붙여넣을 수 있습니다.";
        status.setText(message);
        status.setVisibility(message.isEmpty() ? GONE : VISIBLE);

        List<Uri> next = new ArrayList<>();
        for (MixedClips.Item item : items) next.add(item.uri);
        if (!visible.equals(next)) {
            visible.clear();
            visible.addAll(next);
            previews.clear();
            contents.removeAllViews();
            LinearLayout line = null;
            for (int i = 0; i < items.size(); i++) {
                if (i % 3 == 0) { line = row(); contents.addView(line); }
                MixedClips.Item item = items.get(i);
                String label = (item.screenshot ? "스크린샷 " : "복사한 이미지 ") + (i + 1);
                LinearLayout tile = new LinearLayout(c);
                tile.setOrientation(VERTICAL);
                int gap = dp(2);
                tile.setPadding(gap, gap, gap, gap);
                line.addView(tile, new LayoutParams(0, -2, 1));
                ImageView image = new ImageView(c);
                image.setContentDescription(label + " 붙여넣기");
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(KeyboardOptions.isDark(c) ? 0xff3a3d43 : 0xffe3e7ea);
                image.setFocusable(true);
                image.setOnClickListener(v -> {
                    if (controller.paste(item.uri)) close.run();
                    else { status.setText("이 입력칸에 이미지를 붙여넣을 수 없습니다."); status.setVisibility(VISIBLE); }
                });
                tile.addView(image, new LayoutParams(-1, dp(72)));
                previews.add(image);
                tile.addView(button("삭제", label + " 삭제", () -> {
                    if (controller.showHistory()) { MixedClips.remove(c, item.uri); refresh(); }
                }), new LayoutParams(-1, dp(48)));
            }
            if (line != null) while (line.getChildCount() < 3) line.addView(new View(c), new LayoutParams(0, 1, 1));
        }
        for (int i = 0; i < items.size(); i++) {
            Uri uri = items.get(i).uri;
            ImageView image = previews.get(i);
            Bitmap bitmap = MixedClips.thumbnail(c, uri);
            if (bitmap != null) image.setImageBitmap(bitmap);
            image.setEnabled(!confirming && controller.canPaste(uri));
            image.setAlpha(image.isEnabled() ? 1f : .65f);
        }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout row() {
        LinearLayout result = new LinearLayout(getContext());
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }
    private TextView text(String value, int size) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(ink);
        view.setPadding(dp(6), dp(3), dp(6), dp(3));
        return view;
    }
    private Button button(String value, String label, Runnable click) {
        Button b = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        b.setText(value);
        b.setTextSize(13);
        b.setTextColor(ink);
        b.setContentDescription(label);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setPadding(dp(7), 0, dp(7), 0);
        b.setOnClickListener(v -> click.run());
        return b;
    }
}
