package io.github.juntang1004.ttkeyboard;

import android.graphics.Rect;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayDeque;

/** Pointer ids may lift out of order or share a key. Deliver completed taps in down order. */
final class TouchPointers {
    static final class Cell {
        final View view;
        final String key;
        final EditorPolicy.Page page;
        final int letter;
        final String digit;
        final Rect bounds;

        Cell(View view, String key, EditorPolicy.Page page, int letter, String digit, Rect bounds) {
            this.view = view;
            this.key = key;
            this.page = page;
            this.letter = letter;
            this.digit = digit;
            this.bounds = bounds;
        }

        float x(float px) { return (px - bounds.exactCenterX()) / bounds.width(); }
        float y(float py) { return (py - bounds.exactCenterY()) / bounds.height(); }
    }

    private final class Press implements Runnable {
        final Cell cell;
        final float x, y;
        boolean released, cancelled, consumed;

        Press(Cell target, float x, float y) { cell = target; this.x = x; this.y = y; }

        @Override public void run() {
            if (released || cancelled || order.peekFirst() != this || active.size() != 1
                    || !panel.isAttachedToWindow() || !panel.isShown() || panel.training()) return;
            Cell target = panel.holdTarget(cell, x, y);
            String key = target.key;
            boolean repeat = "@backspace".equals(key) || "@left".equals(key) || "@right".equals(key);
            if (!repeat && target.digit == null) return;
            boolean first = !consumed;
            consumed = true;
            panel.holdAction(cell, target, x, y, repeat ? key : target.digit, first);
            if (repeat && !released && !cancelled) panel.postDelayed(this, 90);
        }
    }

    private final KeyboardPanel panel;
    private final int slop;
    private final SparseArray<Press> active = new SparseArray<>();
    private final ArrayDeque<Press> order = new ArrayDeque<>();

    TouchPointers(KeyboardPanel panel) {
        this.panel = panel;
        slop = ViewConfiguration.get(panel.getContext()).getScaledTouchSlop();
    }

    boolean dispatch(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (action == MotionEvent.ACTION_DOWN) cancel();
            float x = event.getX(index), y = event.getY(index);
            Cell cell = panel.cellAt(x, y);
            if (cell != null) {
                Press press = new Press(cell, x, y);
                active.put(event.getPointerId(index), press);
                order.addLast(press);
                cell.view.setPressed(true);
                panel.postDelayed(press, ViewConfiguration.getLongPressTimeout());
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int n = 0; n < event.getPointerCount(); n++) {
                int id = event.getPointerId(n);
                Press p = active.get(id);
                if (p != null && outside(p, event.getX(n), event.getY(n))) release(id, p, true);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int id = event.getPointerId(index);
            Press p = active.get(id);
            if (p != null) release(id, p, outside(p, event.getX(index), event.getY(index)));
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE) {
            for (int n = 0; n < active.size(); n++) {
                Press p = active.valueAt(n);
                abandon(p);
                p.released = true;
            }
            active.clear();
            drain();
        }
        return true;
    }

    private void release(int id, Press p, boolean cancelled) {
        active.remove(id);
        p.cancelled = cancelled;
        p.released = true;
        p.cell.view.setPressed(false);
        panel.removeCallbacks(p);
        drain();
    }

    private void drain() {
        while (!order.isEmpty() && order.peekFirst().released) {
            Press ready = order.removeFirst();
            if (!ready.cancelled && !ready.consumed) panel.touchTap(ready.cell, ready.x, ready.y);
        }
    }

    private boolean outside(Press p, float x, float y) {
        Rect b = p.cell.bounds;
        return x < b.left - slop || x >= b.right + slop || y < b.top - slop || y >= b.bottom + slop;
    }

    private void abandon(Press p) {
        p.cancelled = true;
        p.cell.view.setPressed(false);
        panel.removeCallbacks(p);
    }

    void cancel() {
        for (Press p : order) abandon(p);
        active.clear();
        order.clear();
    }
}
