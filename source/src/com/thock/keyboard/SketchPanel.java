package com.thock.keyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The tools are separate views so their touches and pixels stay out of the drawing. */
final class SketchPanel extends LinearLayout {
    private static final int[] DIAMETERS = {20, 14, 10, 7, 4, 2};
    private static final int[] INKS = {0xff202124, 0xffe13b43, 0xfff5a623, 0xff22965e, 0xff2673e5, 0xff8046ce};
    private static final String[] INK_NAMES = {"검정", "빨강", "주황", "초록", "파랑", "보라"};
    private static final int DEFAULT_WIDTH = 3;

    private final float density;
    private final Paper paper;
    private final LinearLayout palette;
    private final TextView colorButton;
    private final GradientDrawable swatch = new GradientDrawable();
    private final TextView done;
    private final View cancel;
    private final Choice[] widths = new Choice[DIAMETERS.length];
    private final Choice[] colors = new Choice[INKS.length];
    private int widthIndex, colorIndex;
    private boolean saving;

    SketchPanel(Context context, int bg, int key, int text, int selected, TextView colorButton, View cancel, TextView done) {
        super(context);
        this.colorButton = colorButton;
        this.cancel = cancel;
        this.done = done;
        density = getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setBackgroundColor(bg);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setClickable(true);

        LinearLayout rail = new LinearLayout(context);
        rail.setOrientation(VERTICAL);
        addView(rail, new LayoutParams(dp(40), -1));
        for (int i = 0; i < widths.length; i++) {
            final int index = i;
            Choice choice = new Choice(context, DIAMETERS[i] * density, text, true);
            choice.setBackground(rounded(selected));
            choice.setContentDescription("선 굵기 " + DIAMETERS[i] + "dp");
            choice.setOnClickListener(v -> selectWidth(index));
            widths[i] = choice;
            LayoutParams lp = new LayoutParams(-1, 0, 1);
            lp.setMargins(dp(2), 0, dp(3), 0);
            rail.addView(choice, lp);
        }

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        addView(body, new LayoutParams(0, -1, 1));
        FrameLayout frame = new FrameLayout(context);
        frame.setBackground(rounded(Color.WHITE));
        frame.setClipToOutline(true);
        body.addView(frame, new LayoutParams(-1, 0, 1));
        paper = new Paper(context);
        paper.setContentDescription("스케치 캔버스");
        frame.addView(paper, new FrameLayout.LayoutParams(-1, -1));

        palette = new LinearLayout(context);
        palette.setBackground(rounded(key));
        palette.setElevation(dp(2));
        palette.setPadding(dp(2), 0, dp(2), 0);
        palette.setClickable(true);
        FrameLayout.LayoutParams paletteLp = new FrameLayout.LayoutParams(-2, dp(36), Gravity.BOTTOM | Gravity.LEFT);
        paletteLp.setMargins(dp(4), 0, dp(4), dp(4));
        frame.addView(palette, paletteLp);
        for (int i = 0; i < colors.length; i++) {
            final int index = i;
            Choice choice = new Choice(context, dp(18), INKS[i], false);
            choice.setContentDescription(INK_NAMES[i]);
            choice.setOnClickListener(v -> selectColor(index));
            colors[i] = choice;
            palette.addView(choice, new LayoutParams(dp(32), -1, 1));
        }

        LinearLayout actions = new LinearLayout(context);
        LayoutParams row = new LayoutParams(-1, dp(36));
        row.topMargin = dp(3);
        body.addView(actions, row);
        swatch.setShape(GradientDrawable.OVAL);
        swatch.setStroke(dp(1), text);
        swatch.setBounds(0, 0, dp(14), dp(14));
        colorButton.setCompoundDrawables(swatch, null, null, null);
        colorButton.setCompoundDrawablePadding(dp(4));
        colorButton.setPadding(dp(7), 0, dp(4), 0);
        LayoutParams colorLp = new LayoutParams(0, -1, 1.3f);
        colorLp.rightMargin = dp(4);
        actions.addView(colorButton, colorLp);
        LayoutParams cancelLp = new LayoutParams(0, -1, 1);
        cancelLp.rightMargin = dp(4);
        actions.addView(cancel, cancelLp);
        actions.addView(done, new LayoutParams(0, -1, 1));
        reset();
    }

    private int dp(int value) { return Math.round(value * density); }

    private GradientDrawable rounded(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(7));
        return shape;
    }

    private void selectWidth(int index) {
        widthIndex = index;
        for (int i = 0; i < widths.length; i++) {
            widths[i].setSelected(i == index);
            widths[i].getBackground().setAlpha(i == index ? 255 : 0);
        }
    }

    private void selectColor(int index) {
        colorIndex = index;
        for (int i = 0; i < colors.length; i++) colors[i].setSelected(i == index);
        swatch.setColor(INKS[index]);
        colorButton.setContentDescription("색선택 · " + INK_NAMES[index]);
        setPaletteOpen(false);
    }

    void togglePalette() {
        if (!saving) setPaletteOpen(palette.getVisibility() != View.VISIBLE);
    }

    private void setPaletteOpen(boolean open) {
        palette.setVisibility(open ? View.VISIBLE : View.GONE);
        colorButton.setSelected(open);
    }

    private void updateDone() {
        boolean ready = !saving && !paper.strokes.isEmpty();
        done.setEnabled(ready);
        done.setAlpha(ready ? 1f : 0.45f);
    }

    void reset() {
        setSaving(false);
        paper.strokes.clear();
        paper.active = null;
        paper.invalidate();
        selectWidth(DEFAULT_WIDTH);
        selectColor(0);
        updateDone();
    }

    void resumeAfterFailure() {
        setSaving(false);
        updateDone();
    }

    private void setSaving(boolean saving) {
        this.saving = saving;
        colorButton.setEnabled(!saving);
        cancel.setEnabled(!saving);
        for (Choice choice : widths) choice.setEnabled(!saving);
        if (saving) setPaletteOpen(false);
    }

    Drawing takeDrawing() {
        if (saving || paper.strokes.isEmpty() || paper.getWidth() <= 0 || paper.getHeight() <= 0) return null;
        setSaving(true);
        paper.active = null;
        paper.invalidate();
        updateDone();
        // Completed strokes are immutable and may be read by the export worker.
        return new Drawing(paper.getWidth(), paper.getHeight(), new ArrayList<>(paper.strokes));
    }

    static final class Drawing {
        private final int width, height;
        private final List<Stroke> strokes;

        Drawing(int width, int height, List<Stroke> strokes) {
            this.width = width;
            this.height = height;
            this.strokes = strokes;
        }

        Bitmap render() {
            float scale = Math.min(1f, 2048f / Math.max(width, height));
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            canvas.scale(scale, scale);
            Paint paint = strokePaint();
            for (Stroke stroke : strokes) stroke.draw(canvas, paint);
            return bitmap;
        }
    }

    private static Paint strokePaint() {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        return paint;
    }

    private static final class Stroke {
        private final Path path = new Path();
        private final int color;
        private final float diameter;
        private float x, y;
        private boolean moved;

        Stroke(float x, float y, int color, float diameter) {
            this.x = x;
            this.y = y;
            this.color = color;
            this.diameter = diameter;
            path.moveTo(x, y);
        }

        void add(float nextX, float nextY) {
            if (nextX == x && nextY == y) return;
            path.lineTo(nextX, nextY);
            x = nextX;
            y = nextY;
            moved = true;
        }

        void draw(Canvas canvas, Paint paint) {
            paint.setColor(color);
            paint.setStyle(moved ? Paint.Style.STROKE : Paint.Style.FILL);
            if (moved) {
                paint.setStrokeWidth(diameter);
                canvas.drawPath(path, paint);
            } else {
                canvas.drawCircle(x, y, diameter / 2, paint);
            }
        }
    }

    private final class Paper extends View {
        private final ArrayList<Stroke> strokes = new ArrayList<>();
        private final Paint paint = strokePaint();
        private Stroke active;
        private int pointer;

        Paper(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            for (Stroke stroke : strokes) stroke.draw(canvas, paint);
            if (active != null) active.draw(canvas, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (saving) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pointer = event.getPointerId(0);
                active = new Stroke(event.getX(), event.getY(), INKS[colorIndex], DIAMETERS[widthIndex] * density);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                active = null;
            } else if (active != null && action == MotionEvent.ACTION_MOVE) {
                int index = event.findPointerIndex(pointer);
                if (index >= 0) {
                    for (int i = 0; i < event.getHistorySize(); i++)
                        active.add(event.getHistoricalX(index, i), event.getHistoricalY(index, i));
                    active.add(event.getX(index), event.getY(index));
                }
            } else if (active != null && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)) {
                int index = event.getActionIndex();
                if (event.getPointerId(index) == pointer) {
                    active.add(event.getX(index), event.getY(index));
                    strokes.add(active);
                    active = null;
                    updateDone();
                }
            }
            invalidate();
            return true;
        }
    }

    private final class Choice extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float diameter;
        private final int color;
        private final boolean hollow;

        Choice(Context context, float diameter, int color, boolean hollow) {
            super(context);
            this.diameter = diameter;
            this.color = color;
            this.hollow = hollow;
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f;
            float y = getHeight() / 2f;
            float radius = diameter / 2;
            paint.setColor(color);
            if (hollow) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(density);
                canvas.drawCircle(x, y, radius - density / 2, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(x, y, radius, paint);
                if (isSelected()) {
                    paint.setColor(Color.WHITE);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(density);
                    canvas.drawCircle(x, y, radius + 2 * density, paint);
                }
            }
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }
    }
}
