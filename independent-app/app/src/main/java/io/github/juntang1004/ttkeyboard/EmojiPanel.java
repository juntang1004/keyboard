package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Pages follow DOROK's emoji.tsv categories and order. Each grid scrolls independently. */
final class EmojiPanel extends LinearLayout {
    private static final String[] NAMES = {"최근 사용", "스마일", "사람", "동물·자연", "음식",
            "여행·장소", "활동", "사물", "기호", "깃발"};
    private static final String[] ICONS = {"😀", "👋", "🐻", "🍔", "🚗", "⚽", "💡", "🔣", "🏳️"};
    private static final int MAX_RECENT = 64;
    private static List<List<String>> catalog;

    private final SharedPreferences prefs;
    private final List<List<String>> pages;
    private final ArrayList<String> recent = new ArrayList<>();
    private final View[] tabs = new View[NAMES.length];
    private final HorizontalScrollView strip;
    private final GridView grid;
    private final TextView heading, empty;
    private final BooleanSupplier remember;
    private final int ink, selectedSurface, ripple;
    private final int slop;
    private int category = -1;

    EmojiPanel(Context context, int ink, int surface, int selectedSurface, int ripple,
               BooleanSupplier remember, BiConsumer<View, String> input) {
        super(context);
        this.ink = ink;
        this.selectedSurface = selectedSurface;
        this.ripple = ripple;
        this.remember = remember;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        pages = load(context);
        prefs = context.getSharedPreferences("tt_emoji", Context.MODE_PRIVATE);
        if (remember.getAsBoolean()) {
            for (String glyph : prefs.getString("recent", "").split("\n")) {
                if (!glyph.isEmpty()) recent.add(glyph);
                if (recent.size() == MAX_RECENT) break;
            }
        }
        setOrientation(VERTICAL);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setBackgroundColor(selectedSurface);

        LinearLayout header = new LinearLayout(context);
        header.setBackgroundColor(Color.WHITE);
        ImageButton close = icon(R.drawable.ic_keyboard, "이모지 닫기");
        close.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        close.setBackground(face(0xff5342be, dp(8)));
        close.setTag("@emoji");
        close.setOnClickListener(v -> input.accept(v, "@emoji"));
        header.addView(close, new LayoutParams(dp(40), -1));
        strip = new HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setFillViewport(true);
        LinearLayout tabRow = new LinearLayout(context);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            View tab;
            if (i == 0) {
                tab = icon(R.drawable.ic_emoji_recent, NAMES[i]);
            } else {
                TextView glyph = text(19);
                glyph.setText(ICONS[i - 1]);
                tab = glyph;
            }
            tab.setContentDescription(NAMES[i]);
            tab.setSoundEffectsEnabled(false);
            tab.setOnClickListener(v -> showCategory(index));
            tabs[i] = tab;
            tabRow.addView(tab, new LayoutParams(dp(34), -1, 1));
        }
        strip.addView(tabRow, new HorizontalScrollView.LayoutParams(-2, -1));
        header.addView(strip, new LayoutParams(0, -1, 1));
        addView(header, new LayoutParams(-1, dp(33)));

        heading = text(11);
        heading.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        heading.setPadding(dp(8), 0, 0, 0);
        addView(heading, new LayoutParams(-1, dp(19)));

        FrameLayout body = new FrameLayout(context);
        grid = new SwipeGrid(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(43));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, dp(36));
        grid.setVerticalScrollBarEnabled(false);
        grid.setOverScrollMode(OVER_SCROLL_NEVER);
        grid.setSoundEffectsEnabled(false);
        grid.setOnItemClickListener((parent, cell, position, id) -> {
            String glyph = (String) parent.getItemAtPosition(position);
            input.accept(cell, glyph);
            if (remember.getAsBoolean()) saveRecent(glyph);
        });
        body.addView(grid, new FrameLayout.LayoutParams(-1, -1));

        empty = text(13);
        empty.setText("최근에 사용한 이모지가 없어요");
        body.addView(empty, new FrameLayout.LayoutParams(-1, -1));

        ImageButton delete = icon(R.drawable.ic_key_delete, "지우기");
        delete.setTag("@backspace");
        delete.setBackground(face(surface, dp(22)));
        delete.setOnClickListener(v -> input.accept(v, "@backspace"));
        FrameLayout.LayoutParams deleteParams = new FrameLayout.LayoutParams(dp(40), dp(34),
                Gravity.BOTTOM | Gravity.END);
        deleteParams.setMargins(0, 0, dp(5), dp(3));
        body.addView(delete, deleteParams);
        addView(body, new LayoutParams(-1, 0, 1));
        showCategory(recent.isEmpty() ? 1 : 0);
    }

    private static synchronized List<List<String>> load(Context context) {
        if (catalog != null) return catalog;
        ArrayList<List<String>> result = new ArrayList<>(NAMES.length);
        for (String ignored : NAMES) result.add(new ArrayList<>());
        Paint font = new Paint();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("emoji.tsv"), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                int first = line.indexOf('\t'), second = line.indexOf('\t', first + 1);
                if (first != 1 || second < 0) continue;
                int index = line.charAt(0) - '0';
                if (index < 1 || index >= NAMES.length) continue;
                String glyph = line.substring(first + 1, second);
                if (font.hasGlyph(glyph)) result.get(index).add(glyph);
            }
            catalog = result;
        } catch (IOException e) {
            Log.w("TTEmoji", "Cannot read emoji.tsv", e);
        }
        return result;
    }

    private void saveRecent(String glyph) {
        recent.remove(glyph);
        recent.add(0, glyph);
        if (recent.size() > MAX_RECENT) recent.remove(recent.size() - 1);
        prefs.edit().putString("recent", String.join("\n", recent)).apply();
        // Keep a tapped cell in place until the user leaves this category.
    }

    void hideRecent() {
        if (category == 0) showCategory(1);
    }

    private void showCategory(int index) {
        if (category == index) return;
        category = index;
        heading.setText(NAMES[index]);
        List<String> glyphs = index == 0
                ? new ArrayList<>(remember.getAsBoolean() ? recent : java.util.Collections.emptyList())
                : pages.get(index);
        empty.setText(index == 0 ? "최근에 사용한 이모지가 없어요" : "표시할 수 있는 이모지가 없어요");
        empty.setVisibility(glyphs.isEmpty() ? VISIBLE : GONE);
        grid.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return glyphs.size(); }
            @Override public String getItem(int position) { return glyphs.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View convert, ViewGroup parent) {
                TextView tile = convert == null ? text(25) : (TextView) convert;
                tile.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, dp(37)));
                tile.setText(getItem(position));
                return tile;
            }
        });
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == index;
            View tab = tabs[i];
            tab.setSelected(active);
            tab.setBackground(active ? selectedTabFace() : face(Color.TRANSPARENT, dp(9)));
            int tabInk = active ? ink : Color.BLACK;
            if (tab instanceof ImageButton) ((ImageButton) tab).setImageTintList(ColorStateList.valueOf(tabInk));
            if (tab instanceof TextView) ((TextView) tab).setTextColor(tabInk);
        }
        strip.post(() -> {
            View tab = tabs[category];
            int scroll = strip.getScrollX();
            if (tab.getLeft() < scroll) strip.smoothScrollTo(tab.getLeft(), 0);
            else if (tab.getRight() > scroll + strip.getWidth())
                strip.smoothScrollTo(tab.getRight() - strip.getWidth(), 0);
        });
    }

    private final class SwipeGrid extends GridView {
        private float startX, startY;
        private boolean horizontal, vertical, multiTouch;

        SwipeGrid(Context context) { super(context); }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            float dx = event.getX() - startX, dy = event.getY() - startY;
            if (action == MotionEvent.ACTION_DOWN) {
                startX = event.getX();
                startY = event.getY();
                horizontal = vertical = multiTouch = false;
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                multiTouch = true;
            } else if (action == MotionEvent.ACTION_MOVE && !horizontal && !vertical && !multiTouch
                    && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                horizontal = Math.abs(dx) > Math.abs(dy);
                vertical = !horizontal;
                if (horizontal) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                }
            }
            if (!horizontal) return super.dispatchTouchEvent(event) || action == MotionEvent.ACTION_DOWN;
            if (action == MotionEvent.ACTION_UP && !multiTouch && Math.abs(dx) >= dp(30)) {
                int next = category + (dx < 0 ? 1 : -1);
                if (next >= 0 && next < NAMES.length) showCategory(next);
            }
            return true;
        }
    }

    private TextView text(int size) {
        TextView text = new TextView(getContext());
        text.setTextColor(ink);
        text.setTextSize(size);
        text.setGravity(Gravity.CENTER);
        text.setIncludeFontPadding(false);
        return text;
    }

    private ImageButton icon(int resource, String description) {
        ImageButton icon = new ImageButton(getContext());
        icon.setImageResource(resource);
        icon.setImageTintList(ColorStateList.valueOf(ink));
        icon.setContentDescription(description);
        icon.setSoundEffectsEnabled(false);
        icon.setFocusable(false);
        icon.setBackground(face(Color.TRANSPARENT, dp(8)));
        return icon;
    }

    private RippleDrawable face(int color, int radius) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(color);
        fill.setCornerRadius(radius);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(ripple), fill, mask);
    }

    private RippleDrawable selectedTabFace() {
        int radius = dp(9);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(selectedSurface);
        fill.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        return new RippleDrawable(ColorStateList.valueOf(ripple), fill, null);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
