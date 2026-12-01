package com.thock.keyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** The tools are separate views so their touches and pixels stay out of the drawing. */
final class SketchPanel extends LinearLayout {
    private static final int[] DIAMETERS = {20, 14, 10, 7, 4, 2};
    private static final int[] INKS = {
        0xff202124, 0xff73777c, 0xffe13b43, 0xfff5a623, 0xffedcc32,
        0xff22965e, 0xff20adbb, 0xff2673e5, 0xff8046ce, 0xffe95c9c
    };
    private static final String[] INK_NAMES = {"검정", "회색", "빨강", "주황", "노랑", "초록", "청록", "파랑", "보라", "분홍"};
    private static final int DEFAULT_WIDTH = 3;
    private final float density;
    private final int foreground;
    private final Paper paper;
    private final Icon resize, cancel, undo, redo, eraser;
    private final TextView done;
    private final Choice[] widths = new Choice[DIAMETERS.length];
    private final Choice[] colors = new Choice[INKS.length];
    private int widthIndex, colorIndex, compactHeight;
    private boolean saving, expanded;

    SketchPanel(Context context, int bg, int key, int text, int selected, Runnable close, TextView done) {
        super(context);
        this.done = done;
        foreground = text;
        density = getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setBackgroundColor(bg);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setClickable(true);

        LinearLayout workspace = new LinearLayout(context);
        addView(workspace, new LayoutParams(-1, 0, 1));
        LinearLayout rail = new LinearLayout(context);
        rail.setOrientation(VERTICAL);
        workspace.addView(rail, new LayoutParams(dp(40), -1));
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
        paper = new Paper(context);
        paper.setBackground(rounded(Color.WHITE));
        paper.setClipToOutline(true);
        paper.setContentDescription("스케치 캔버스");
        workspace.addView(paper, new LayoutParams(0, -1, 1));

        LinearLayout palette = new LinearLayout(context);
        palette.setBackground(rounded(key));
        LayoutParams paletteRow = new LayoutParams(-1, dp(32));
        paletteRow.topMargin = dp(3);
        addView(palette, paletteRow);
        for (int i = 0; i < colors.length; i++) {
            final int index = i;
            Choice choice = new Choice(context, dp(17), INKS[i], false);
            choice.setContentDescription(INK_NAMES[i]);
            choice.setOnClickListener(v -> selectColor(index));
            colors[i] = choice;
            palette.addView(choice, new LayoutParams(0, -1, 1));
        }
        eraser = new Icon(Symbol.ERASE, "지우개", () -> selectColor(-1));
        eraser.setBackground(rounded(selected));
        palette.addView(eraser, new LayoutParams(0, -1, 1));

        LinearLayout actions = new LinearLayout(context);
        LayoutParams row = new LayoutParams(-1, dp(36));
        row.topMargin = dp(3);
        addView(actions, row);
        resize = new Icon(Symbol.SIZE, "그림판 확대", () -> setExpanded(!expanded));
        cancel = new Icon(Symbol.CANCEL, "취소", close);
        undo = new Icon(Symbol.UNDO, "되돌리기", () -> paper.step(-1));
        redo = new Icon(Symbol.REDO, "다시 실행", () -> paper.step(1));
        for (Icon icon : new Icon[]{resize, cancel, undo, redo}) {
            icon.setBackground(rounded(key));
            LayoutParams lp = icon == resize ? new LayoutParams(dp(36), -1) : new LayoutParams(0, -1, 1);
            lp.rightMargin = dp(4);
            actions.addView(icon, lp);
        }
        actions.addView(done, new LayoutParams(0, -1, 1.3f));
        reset();
    }

    void openAtHeight(int keyboardHeight) {
        compactHeight = keyboardHeight;
        setExpanded(false);
    }

    private void setExpanded(boolean value) {
        expanded = value;
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        // MATCH_PARENT in the wrap-content IME stack uses its available screen height.
        lp.height = expanded || compactHeight <= 0 ? LayoutParams.MATCH_PARENT : compactHeight;
        setLayoutParams(lp);
        resize.setContentDescription(expanded ? "기본 크기로 축소" : "그림판 확대");
        resize.invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (expanded && MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) {
            heightSpec = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightSpec), MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthSpec, heightSpec);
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
        eraser.setSelected(index < 0);
        eraser.getBackground().setAlpha(index < 0 ? 255 : 0);
    }

    private void updateActions() {
        enable(done, !saving && paper.cursor > 0);
        enable(undo, !saving && paper.cursor > 0);
        enable(redo, !saving && paper.cursor < paper.strokes.size());
    }

    private void enable(View control, boolean enabled) {
        control.setEnabled(enabled);
        control.setAlpha(enabled ? 1f : 0.4f);
    }

    void reset() {
        setSaving(false);
        paper.strokes.clear();
        paper.cursor = 0;
        paper.scale = 1f;
        paper.active = null;
        paper.invalidate();
        selectWidth(DEFAULT_WIDTH);
        selectColor(0);
        updateActions();
    }

    void resumeAfterFailure() {
        setSaving(false);
        updateActions();
    }

    private void setSaving(boolean saving) {
        this.saving = saving;
        resize.setEnabled(!saving);
        eraser.setEnabled(!saving);
        for (Choice choice : colors) choice.setEnabled(!saving);
        cancel.setEnabled(!saving);
        for (Choice choice : widths) choice.setEnabled(!saving);
    }

    Drawing takeDrawing() {
        if (saving || paper.cursor == 0 || paper.getWidth() <= 0 || paper.getHeight() <= 0) return null;
        setSaving(true);
        paper.active = null;
        paper.invalidate();
        updateActions();
        // Completed strokes are immutable and may be read by the export worker.
        return new Drawing(paper.getWidth(), paper.getHeight(), paper.scale, new ArrayList<>(paper.strokes.subList(0, paper.cursor)));
    }

    static final class Drawing {
        private final int width, height;
        private final List<Stroke> strokes;
        private final float viewScale;

        Drawing(int width, int height, float viewScale, List<Stroke> strokes) {
            this.width = width;
            this.height = height;
            this.strokes = strokes;
            this.viewScale = viewScale;
        }

        Bitmap render() {
            float scale = Math.min(1f, 2048f / Math.max(width, height));
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.WHITE);
            canvas.scale(scale * viewScale, scale * viewScale);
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
        private float x, y, right, bottom;
        private boolean moved;

        Stroke(float x, float y, int color, float diameter) {
            this.x = x;
            this.y = y;
            this.color = color;
            this.diameter = diameter;
            right = x + diameter / 2;
            bottom = y + diameter / 2;
            path.moveTo(x, y);
        }

        void add(float nextX, float nextY) {
            if (nextX == x && nextY == y) return;
            right = Math.max(right, nextX + diameter / 2);
            bottom = Math.max(bottom, nextY + diameter / 2);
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
        private int pointer, cursor;
        private float scale = 1f;

        void step(int delta) {
            cursor = Math.max(0, Math.min(strokes.size(), cursor + delta));
            active = null;
            updateActions();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (w <= 0 || h <= 0) return;
            float right = w, bottom = h;
            // Keep completed and redoable marks inside both canvas sizes.
            for (Stroke stroke : strokes) {
                right = Math.max(right, stroke.right);
                bottom = Math.max(bottom, stroke.bottom);
            }
            scale = Math.min(w / right, h / bottom);
            active = null;
        }

        Paper(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.scale(scale, scale);
            for (int i = 0; i < cursor; i++) strokes.get(i).draw(canvas, paint);
            if (active != null) active.draw(canvas, paint);
            canvas.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (saving) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pointer = event.getPointerId(0);
                if (colorIndex < 0 && cursor == 0) return true;
                int color = colorIndex < 0 ? Color.WHITE : INKS[colorIndex];
                active = new Stroke(event.getX() / scale, event.getY() / scale, color, DIAMETERS[widthIndex] * density / scale);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                active = null;
            } else if (active != null && action == MotionEvent.ACTION_MOVE) {
                int index = event.findPointerIndex(pointer);
                if (index >= 0) {
                    for (int i = 0; i < event.getHistorySize(); i++)
                        active.add(event.getHistoricalX(index, i) / scale, event.getHistoricalY(index, i) / scale);
                    active.add(event.getX(index) / scale, event.getY(index) / scale);
                }
            } else if (active != null && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)) {
                int index = event.getActionIndex();
                if (event.getPointerId(index) == pointer) {
                    active.add(event.getX(index) / scale, event.getY(index) / scale);
                    strokes.subList(cursor, strokes.size()).clear();
                    strokes.add(active);
                    cursor++;
                    active = null;
                    updateActions();
                }
            }
            invalidate();
            return true;
        }
    }

    private enum Symbol { SIZE, CANCEL, UNDO, REDO, ERASE }

    private final class Icon extends View {
        private final Paint ink = strokePaint();
        private final Path path = new Path();
        private final Symbol symbol;

        Icon(Symbol symbol, String label, Runnable click) {
            super(SketchPanel.this.getContext());
            this.symbol = symbol;
            setContentDescription(label);
            setOnClickListener(v -> click.run());
            ink.setStyle(Paint.Style.STROKE);
            ink.setColor(foreground);
            ink.setStrokeWidth(1.8f);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            float size = Math.min(dp(22), Math.min(getWidth(), getHeight()));
            c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            c.scale(size / 24f, size / 24f);
            path.reset();
            switch (symbol) {
                case SIZE:
                    for (int i = 0; i < 2; i++) {
                        c.drawLine(4, 20, 10, 14, ink);
                        int x = expanded ? 10 : 4, y = expanded ? 14 : 20;
                        int d = expanded ? -5 : 5;
                        c.drawLine(x, y, x + d, y, ink);
                        c.drawLine(x, y, x, y - d, ink);
                        c.rotate(180, 12, 12);
                    }
                    break;
                case CANCEL:
                    c.drawLine(5, 5, 19, 19, ink);
                    c.drawLine(5, 19, 19, 5, ink);
                    break;
                case REDO:
                case UNDO:
                    if (symbol == Symbol.REDO) c.scale(-1, 1, 12, 12);
                    path.moveTo(9, 4); path.lineTo(3, 10); path.lineTo(9, 16);
                    path.moveTo(3, 10); path.lineTo(12, 10);
                    path.quadTo(21, 10, 21, 20);
                    c.drawPath(path, ink);
                    break;
                case ERASE:
                    path.moveTo(3, 14); path.lineTo(14, 3); path.lineTo(21, 10);
                    path.lineTo(11, 20); path.lineTo(9, 20); path.close();
                    path.moveTo(7, 10); path.lineTo(14, 17);
                    path.moveTo(11, 20); path.lineTo(21, 20);
                    c.drawPath(path, ink);
                    break;
            }
            c.restore();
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
            float radius = Math.min(diameter / 2, Math.min(x, y) - density);
            if (radius <= 0) return;
            paint.setColor(color);
            if (hollow) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(density);
                canvas.drawCircle(x, y, radius - density / 2, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(x, y, radius, paint);
                if (isSelected()) {
                    paint.setColor(foreground);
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
