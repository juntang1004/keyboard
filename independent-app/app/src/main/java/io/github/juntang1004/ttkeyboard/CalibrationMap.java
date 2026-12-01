package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/** Keyboard-coordinate view. The adjacent key chooser exposes the same selection to accessibility. */
final class CalibrationMap extends View {
    interface Listener {
        void select(int key);
        void draw(float[] vertices);
    }
    private static final int[] COLORS = {0xffe2d9ff, 0xffd3e7fa, 0xffc9ebe4, 0xfff6dfcc, 0xfff5d8e3};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Float> stroke = new ArrayList<>();
    private final EditorPolicy.Page language;
    private final TouchHistory.Snapshot data;
    private final boolean fields, drawing;
    private final int selected;
    private final Listener listener;
    private final RectF cell = new RectF();
    private final Path path = new Path();
    private final Bitmap fieldImage;

    CalibrationMap(Context context, EditorPolicy.Page page, TouchHistory.Snapshot data, boolean fields,
                   int selected, boolean drawing, Listener listener) {
        super(context);
        this.language = page;
        this.data = data;
        this.fields = fields;
        this.selected = selected;
        this.drawing = drawing;
        this.listener = listener;
        setContentDescription(drawing ? "선택한 키 범위 그리기" : fields ? "터치 인식 영역 지도" : "키별 터치 히트맵");
        setClickable(true);
        fieldImage = fields ? makeFieldImage() : null;
    }

    private Bitmap makeFieldImage() {
        int w = 160, h = 64;
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int target = data.pick(TouchHistory.Mode.CURRENT, (x + .5f) * 10 / w, (y + .5f) * 4 / h);
            pixels[y * w + x] = target < 0 ? 0xfff0edf4 : COLORS[Math.floorMod(target, COLORS.length)];
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth() / 10f, h = getHeight() / 4f;
        paint.setStyle(Paint.Style.FILL);
        if (fields) canvas.drawBitmap(fieldImage, null, new Rect(0, 0, getWidth(), getHeight()), null);
        else canvas.drawColor(0xfff1eef5);
        float density = getResources().getDisplayMetrics().density;
        for (int i = 0; i < TouchGeometry.COUNT; i++) {
            RectF box = TouchGeometry.bounds(i);
            cell.set(box.left * w + density, box.top * h + density, box.right * w - density, box.bottom * h - density);
            paint.setColor(fields ? 0x60756685 : 0xfffcfbff);
            paint.setStyle(fields ? Paint.Style.STROKE : Paint.Style.FILL);
            paint.setStrokeWidth(density);
            canvas.drawRoundRect(cell, 3 * density, 3 * density, paint);
            if (selected == i) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f * density);
                paint.setColor(0xff4c389d);
                canvas.drawRoundRect(cell, 3 * density, 3 * density, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff282135);
            paint.setTextSize(Math.min(w * .43f, 15 * density));
            paint.setTextAlign(Paint.Align.CENTER);
            String label = TouchGeometry.label(language, i);
            if (label.length() > 2) paint.setTextSize(Math.min(paint.getTextSize(), cell.width() / (label.length() + .3f)));
            canvas.drawText(label, cell.centerX(), cell.centerY() - (paint.ascent() + paint.descent()) / 2, paint);
        }
        if (!fields || selected >= 0) {
            for (TouchHistory.Point point : data.points) {
                boolean incoming = fields && point.actual == selected && point.intended != selected;
                if (selected >= 0 && point.intended != selected && !incoming) continue;
                paint.setStyle(incoming ? Paint.Style.STROKE : Paint.Style.FILL);
                paint.setStrokeWidth(density);
                paint.setColor(incoming ? 0xff2e58b5 : point.intended == point.actual ? 0xaa217b72 : 0xddbb254d);
                canvas.drawCircle(point.x * w, point.y * h, 2.8f * density, paint);
            }
        }
        if (drawing && !stroke.isEmpty()) {
            path.reset();
            path.moveTo(stroke.get(0) * w, stroke.get(1) * h);
            for (int i = 2; i < stroke.size(); i += 2) path.lineTo(stroke.get(i) * w, stroke.get(i + 1) * h);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * density);
            paint.setColor(0xff5a389c);
            canvas.drawPath(path, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = Math.max(0, Math.min(9.999f, event.getX() * 10 / getWidth()));
        float y = Math.max(0, Math.min(3.999f, event.getY() * 4 / getHeight()));
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                stroke.clear();
                if (drawing) append(x, y);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drawing) { append(x, y); invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                performClick();
                if (drawing) {
                    append(x, y);
                    if (stroke.size() >= 6) {
                        float[] vertices = new float[stroke.size()];
                        for (int i = 0; i < vertices.length; i++) vertices[i] = stroke.get(i);
                        listener.draw(vertices);
                    }
                    stroke.clear();
                    invalidate();
                } else {
                    for (int i = 0; i < TouchGeometry.COUNT; i++) {
                        if (TouchGeometry.bounds(i).contains(x, y)) { listener.select(i); break; }
                    }
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                stroke.clear();
                invalidate();
                return true;
            default: return true;
        }
    }

    private void append(float x, float y) {
        int end = stroke.size();
        if (end > 0 && Math.hypot(x - stroke.get(end - 2), y - stroke.get(end - 1)) < .025) return;
        // Thin long curves uniformly instead of dropping the closing part of the outline.
        if (end >= 96) {
            for (int i = end - 4; i >= 2; i -= 4) { stroke.remove(i + 1); stroke.remove(i); }
        }
        stroke.add(x);
        stroke.add(y);
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
