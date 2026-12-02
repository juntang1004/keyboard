package io.github.juntang1004.ttkeyboard;

// Based on the user-authored DOROK 4.3.1 sketch panel.

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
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
    private static final PorterDuffXfermode ERASE_INK = new PorterDuffXfermode(PorterDuff.Mode.DST_OUT);
    private final float density;
    private final int foreground;
    private final Paper paper;
    private final ImageButton resize, cancel, undo, redo, eraser, camera, gallery;
    private final TextView done;
    private final Choice[] widths = new Choice[DIAMETERS.length];
    private final Choice[] colors = new Choice[INKS.length];
    private int widthIndex, colorIndex, compactHeight;
    private boolean saving, expanded;

    SketchPanel(Context context, int bg, int key, int text, int selected, Runnable close,
                TextView done, Runnable takePhoto, Runnable pickPhoto) {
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
        eraser = actionButton(R.drawable.ic_sketch_eraser, "지우개", selected, () -> selectColor(-1));
        palette.addView(eraser, new LayoutParams(0, -1, 1));

        LinearLayout actions = new LinearLayout(context);
        LayoutParams row = new LayoutParams(-1, dp(36));
        row.topMargin = dp(3);
        addView(actions, row);
        resize = actionButton(R.drawable.ic_sketch_expand, "그림판 확대", key, () -> setExpanded(!expanded));
        cancel = actionButton(R.drawable.ic_sketch_close, "취소", key, close);
        undo = actionButton(R.drawable.ic_sketch_undo, "되돌리기", key, () -> paper.step(-1));
        redo = actionButton(R.drawable.ic_sketch_redo, "다시 실행", key, () -> paper.step(1));
        camera = takePhoto == null ? null : actionButton(R.drawable.ic_sketch_camera, "카메라", key, takePhoto);
        gallery = pickPhoto == null ? null : actionButton(R.drawable.ic_sketch_gallery, "갤러리", key, pickPhoto);
        for (ImageButton icon : new ImageButton[]{resize, cancel, undo, redo}) {
            LayoutParams lp = icon == resize ? new LayoutParams(dp(36), -1) : new LayoutParams(0, -1, 1);
            lp.rightMargin = dp(4);
            actions.addView(icon, lp);
        }
        if (camera != null) actions.addView(camera, 1, sourceLayout());
        if (gallery != null) actions.addView(gallery, 2, sourceLayout());
        actions.addView(done, new LayoutParams(0, -1, 1.3f));
        reset();
    }

    private LayoutParams sourceLayout() {
        LayoutParams lp = new LayoutParams(dp(36), -1);
        lp.rightMargin = dp(4);
        return lp;
    }

    private ImageButton actionButton(int icon, String label, int surface, Runnable click) {
        ImageButton button = new ImageButton(getContext());
        button.setBackground(rounded(surface));
        button.setImageResource(icon);
        button.setPadding(0, 0, 0, 0);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageTintList(ColorStateList.valueOf(foreground));
        button.setContentDescription(label);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    void showPhoto(Bitmap photo, int compactHeight) {
        this.compactHeight = compactHeight;
        paper.photo = photo;
        paper.updatePhotoBounds();
        reset();
        setExpanded(true);
    }

    void setCompactHeight(int height) {
        compactHeight = height;
        if (!expanded) setExpanded(false);
    }

    void openAtHeight(int keyboardHeight) {
        compactHeight = keyboardHeight;
        setExpanded(false);
    }

    private void setExpanded(boolean value) {
        expanded = value;
        android.view.ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp == null) lp = new android.view.ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        // MATCH_PARENT in the wrap-content IME stack uses its available screen height.
        lp.height = expanded || compactHeight <= 0 ? LayoutParams.MATCH_PARENT : compactHeight;
        setLayoutParams(lp);
        resize.setContentDescription(expanded ? "기본 크기로 축소" : "그림판 확대");
        resize.setImageResource(expanded ? R.drawable.ic_sketch_shrink : R.drawable.ic_sketch_expand);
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
        enable(done, !saving && (paper.cursor > 0 || paper.photo != null));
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
        if (camera != null) camera.setEnabled(!saving);
        if (gallery != null) gallery.setEnabled(!saving);
        eraser.setEnabled(!saving);
        for (Choice choice : colors) choice.setEnabled(!saving);
        cancel.setEnabled(!saving);
        for (Choice choice : widths) choice.setEnabled(!saving);
    }

    Drawing takeDrawing() {
        if (saving || (paper.cursor == 0 && paper.photo == null)
                || paper.getWidth() <= 0 || paper.getHeight() <= 0) return null;
        setSaving(true);
        paper.active = null;
        paper.invalidate();
        updateActions();
        // Completed strokes are immutable and may be read by the export worker.
        Bitmap photo = paper.photo;
        return new Drawing(photo == null ? paper.getWidth() : photo.getWidth(),
                photo == null ? paper.getHeight() : photo.getHeight(),
                photo == null ? paper.scale : 1f, new ArrayList<>(paper.strokes.subList(0, paper.cursor)), photo);
    }

    static final class Drawing {
        private final int width, height;
        private final List<Stroke> strokes;
        private final float viewScale;
        private final Bitmap photo;

        Drawing(int width, int height, float viewScale, List<Stroke> strokes, Bitmap photo) {
            this.width = width;
            this.height = height;
            this.strokes = strokes;
            this.viewScale = viewScale;
            this.photo = photo;
        }

        Bitmap render() {
            float scale = Math.min(1f, 2048f / Math.max(width, height));
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                    Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.scale(scale * viewScale, scale * viewScale);
            Paint paint = strokePaint();
            if (photo == null) {
                canvas.drawColor(Color.WHITE);
            } else {
                canvas.drawBitmap(photo, null, new RectF(0, 0, width, height), null);
            }
            drawInk(canvas, paint, photo, strokes, strokes.size(), null);
            return bitmap;
        }
    }

    private static void drawInk(Canvas canvas, Paint paint, Bitmap photo,
                                List<Stroke> strokes, int count, Stroke active) {
        if (count == 0 && active == null) return;
        if (photo != null) canvas.saveLayer(0, 0, photo.getWidth(), photo.getHeight(), null);
        for (int i = 0; i < count; i++) strokes.get(i).draw(canvas, paint);
        if (active != null) active.draw(canvas, paint);
        if (photo != null) canvas.restore();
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
        private final boolean erasePhotoInk;
        private final float diameter;
        private float x, y, right, bottom;
        private boolean moved;

        Stroke(float x, float y, int color, float diameter, boolean erasePhotoInk) {
            this.x = x;
            this.y = y;
            this.color = color;
            this.diameter = diameter;
            this.erasePhotoInk = erasePhotoInk;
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
            paint.setXfermode(erasePhotoInk ? ERASE_INK : null);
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
        private final Paint photograph = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF photoBounds = new RectF();
        private Bitmap photo;
        private Stroke active;
        private int pointer, cursor;
        private float scale = 1f;
        private float photoScale = 1f;

        void step(int delta) {
            cursor = Math.max(0, Math.min(strokes.size(), cursor + delta));
            active = null;
            updateActions();
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (w <= 0 || h <= 0) return;
            active = null;
            if (photo != null) {
                updatePhotoBounds();
                return;
            }
            float right = w, bottom = h;
            // Keep completed and redoable marks inside both canvas sizes.
            for (Stroke stroke : strokes) {
                right = Math.max(right, stroke.right);
                bottom = Math.max(bottom, stroke.bottom);
            }
            scale = Math.min(w / right, h / bottom);
        }

        void updatePhotoBounds() {
            if (photo == null || getWidth() <= 0 || getHeight() <= 0) return;
            photoScale = Math.min(getWidth() / (float) photo.getWidth(), getHeight() / (float) photo.getHeight());
            float width = photo.getWidth() * photoScale, height = photo.getHeight() * photoScale;
            float x = (getWidth() - width) / 2f, y = (getHeight() - height) / 2f;
            photoBounds.set(x, y, x + width, y + height);
        }

        Paper(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            if (photo == null) {
                canvas.scale(scale, scale);
            } else {
                canvas.clipRect(photoBounds);
                canvas.drawBitmap(photo, null, photoBounds, photograph);
                canvas.translate(photoBounds.left, photoBounds.top);
                canvas.scale(photoScale, photoScale);
            }
            drawInk(canvas, paint, photo, strokes, cursor, active);
            canvas.restore();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (saving) return true;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pointer = event.getPointerId(0);
                if (colorIndex < 0 && cursor == 0) return true;
                if (photo != null && !photoBounds.contains(event.getX(), event.getY())) return true;
                int color = colorIndex < 0 ? Color.WHITE : INKS[colorIndex];
                float factor = photo == null ? scale : photoScale;
                active = new Stroke(drawingX(event.getX()), drawingY(event.getY()), color,
                        DIAMETERS[widthIndex] * density / factor, photo != null && colorIndex < 0);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                active = null;
            } else if (active != null && action == MotionEvent.ACTION_MOVE) {
                int index = event.findPointerIndex(pointer);
                if (index >= 0) {
                    for (int i = 0; i < event.getHistorySize(); i++)
                        active.add(drawingX(event.getHistoricalX(index, i)), drawingY(event.getHistoricalY(index, i)));
                    active.add(drawingX(event.getX(index)), drawingY(event.getY(index)));
                }
            } else if (active != null && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)) {
                int index = event.getActionIndex();
                if (event.getPointerId(index) == pointer) {
                    active.add(drawingX(event.getX(index)), drawingY(event.getY(index)));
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

        private float drawingX(float x) { return photo == null ? x / scale : (x - photoBounds.left) / photoScale; }
        private float drawingY(float y) { return photo == null ? y / scale : (y - photoBounds.top) / photoScale; }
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
