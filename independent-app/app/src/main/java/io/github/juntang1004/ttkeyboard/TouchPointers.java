package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayDeque;

/**
 * Pointer ids may lift out of order or share a key. Deliver completed taps in down order.
 *
 * <p>Key-surface gestures are DOROK 4.3.1 Ext.attachKey: a press may become a cursor drag
 * (CursorDrag.move2D, Ext.cursorStep) and a held backspace deletes in FastDelete stages.
 * A finger that landed alone on the key rows follows Ext: it is not cancelled by sliding off
 * its key, it types on release unless something already fired, and moving more than 12dp cancels
 * its long press. When another finger lands, Ext.releaseAll ends earlier fingers' gestures
 * (drag, delete repeat); their taps keep this class's in-order delivery and slop cancellation.
 */
final class TouchPointers {
    static final class Cell {
        final View view;
        final String key;
        final EditorPolicy.Page page;
        final int letter;
        final Rect bounds;

        Cell(View view, String key, EditorPolicy.Page page, int letter, Rect bounds) {
            this.view = view;
            this.key = key;
            this.page = page;
            this.letter = letter;
            this.bounds = bounds;
        }

        float x(float px) {
            float withinKey = Math.max(bounds.left, Math.min(px, bounds.right));
            return (withinKey - bounds.exactCenterX()) / bounds.width();
        }
        float y(float py) { return (py - bounds.exactCenterY()) / bounds.height(); }
    }

    /** Ext: backspaceHold delay when key_cursor is on, and first repeat delay when it is off. */
    static final long BACKSPACE_HOLD_MS = 250, BACKSPACE_REPEAT_START_MS = 400;
    /** Ext.repeat[0] delay when fast_delete is off. */
    static final long SLOW_DELETE_MS = 120;

    static long popupHoldDelayMillis() {
        return ViewConfiguration.getLongPressTimeout() / 2L;
    }

    private final class Press implements Runnable {
        final Cell cell;
        final float x, y;
        boolean released, cancelled, consumed, choosingAlternate;
        // Ext.attachKey state
        final CursorDrag drag = new CursorDrag();
        boolean gesture;          // Ext key-surface handling: alone at touch-down, key_cursor on, key rows
        boolean keyCursor;        // Ext keyCursor[0]: dragging the cursor
        boolean deleting;         // Ext repeat[0] is scheduled
        long deleteStarted;       // Ext deleteStarted[0]
        boolean deleteAllDone;    // Ext deleteAllDone[0]
        final Runnable repeat = this::deleteRepeat;

        Press(Cell target, float x, float y) { cell = target; this.x = x; this.y = y; }

        /** Long press: alternatives, arrow repeat, Ext.backspaceHold, or !#1 clipboard. */
        @Override public void run() {
            if (released || cancelled || order.peekFirst() != this || active.size() != 1
                    || !panel.isAttachedToWindow() || !panel.isShown() || panel.training()) return;
            if (!consumed && "@shift".equals(cell.key) && panel.canSelectByDrag()) {
                selectionShift = selectionFinger = this;
                selectionChanged = false;
                consumed = gesture = true;
                drag.activate();
                panel.showSelectionHint(cell.view);
                panel.gestureCommand(KeyGestures.SELECT_START);
                KeyFeedback.vibrate(context());
                return;
            }
            Cell target = panel.holdTarget(cell, x, y);
            String key = target.key;
            if ("@backspace".equals(key)) {
                if (consumed) return;
                // Ext.backspaceHold: backspaceOnce, then repeat[0].
                consumed = true;
                panel.holdAction(cell, target, x, y, key, true);
                if (!released && !cancelled) {
                    deleting = true;
                    panel.postDelayed(repeat, KeyGestureOptions.fastDelete(context()) ? FastDelete.delayMillis(0) : SLOW_DELETE_MS);
                }
                return;
            }
            if ("@symbols".equals(key) && EditorPolicy.isTextPage(cell.page)) {
                if (consumed) return;
                // DOROK: holding !#1 opens the clipboard (base CLIP layer -> Ext.onToolClip).
                // Opening cancels every press; a refused open leaves the tap for release.
                if (panel.openClipboardFromKey()) consumed = true;
                return;
            }
            boolean keypadArrow = "@left".equals(key) || "@right".equals(key);
            if (!keypadArrow) {
                if (!consumed) choosingAlternate = panel.openAlternates(cell.view, x);
                return;
            }
            boolean first = !consumed;
            consumed = true;
            panel.holdAction(cell, target, x, y, key, first);
            if (!released && !cancelled) panel.postDelayed(this, 90);
        }

        /** Ext repeat[0]: characters, then whole words from stage 3, then everything at stage 6. */
        void deleteRepeat() {
            if (released || cancelled || !deleting || !panel.isAttachedToWindow() || !panel.isShown()
                    || panel.training()) return;
            long held = SystemClock.uptimeMillis() - deleteStarted;
            boolean fast = KeyGestureOptions.fastDelete(context());
            int stage = fast ? FastDelete.stage(held) : 0;
            if (stage >= 3) {
                if (stage == 6) {
                    if (!deleteAllDone) {
                        deleteAllDone = true;
                        panel.gestureCommand(KeyGestures.DELETE_ALL);
                    }
                    return;
                }
                panel.gestureCommand(KeyGestures.DELETE_WORD);
                long next = (stage + 1L) * FastDelete.STAGE_MS - held;
                schedule(Math.min(FastDelete.delayMillis(stage), Math.max(1L, next)));
            } else {
                panel.gestureCommand(KeyGestures.DELETE_REPEAT);
                long next = (stage + 1L) * FastDelete.STAGE_MS - held;
                long delay = fast ? FastDelete.delayMillis(stage) : SLOW_DELETE_MS;
                schedule(fast ? Math.min(delay, Math.max(1L, next)) : delay);
            }
        }

        private void schedule(long delay) {
            if (!released && !cancelled && deleting) panel.postDelayed(repeat, delay);
        }

        /** Ext.releaseAll for an earlier finger: no more drag steps or delete repeats. */
        void endGesture() {
            gesture = false;
            deleting = false;
            panel.removeCallbacks(repeat);
            if (choosingAlternate) consumed |= panel.alternatesReady();
            dismissAlternate();
        }

        void dismissAlternate() {
            if (choosingAlternate) {
                choosingAlternate = false;
                panel.closeAlternates(false);
            }
        }

        void stop() {
            deleting = false;
            panel.removeCallbacks(this);
            panel.removeCallbacks(repeat);
        }
    }

    private final KeyboardPanel panel;
    private final int slop;
    private final SparseArray<Press> active = new SparseArray<>();
    private final ArrayDeque<Press> order = new ArrayDeque<>();
    private Press selectionShift, selectionFinger;
    private boolean selectionChanged;

    void selectionMoved() { if (selectionShift != null) selectionChanged = true; }

    TouchPointers(KeyboardPanel panel) {
        this.panel = panel;
        slop = ViewConfiguration.get(panel.getContext()).getScaledTouchSlop();
    }

    private Context context() { return panel.getContext(); }

    boolean dispatch(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (action == MotionEvent.ACTION_DOWN) cancel();
            // Ext.releaseAll: a new finger ends the gestures of the fingers already down.
            if (selectionShift == null) {
                for (int n = 0; n < active.size(); n++) active.valueAt(n).endGesture();
            }
            float x = event.getX(index), y = event.getY(index);
            Cell cell = panel.cellAt(x, y);
            if (cell != null) down(event, index, cell, x, y);
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int n = 0; n < event.getPointerCount(); n++) {
                int id = event.getPointerId(n);
                Press p = active.get(id);
                if (p == null) continue;
                float x = event.getX(n), y = event.getY(n);
                if (p.choosingAlternate) panel.moveAlternates(x);
                else if (p.gesture) move(p, x, y, event.getEventTime());
                else if (outside(p, x, y)) release(id, p, true);
                if (active.size() == 0 && order.isEmpty()) break; // a callback cancelled the gesture
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int id = event.getPointerId(index);
            Press p = active.get(id);
            if (p != null) {
                if (!panel.alternatesReady()) p.dismissAlternate();
                if (p.choosingAlternate) panel.moveAlternates(event.getX(index));
                if (p == selectionFinger) move(p, event.getX(index), event.getY(index), event.getEventTime());
                release(id, p, !p.choosingAlternate && !p.gesture && outside(p, event.getX(index), event.getY(index)));
            }
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_OUTSIDE) {
            cancelSelection();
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

    /** Ext.attachKey ACTION_DOWN. */
    private void down(MotionEvent event, int index, Cell cell, float x, float y) {
        boolean alone = active.size() == 0 && order.isEmpty();
        boolean keyCursor = KeyGestureOptions.keyCursor(context());
        Press press = new Press(cell, x, y);
        if (selectionShift != null) {
            if (!keyRow(cell) || (selectionFinger != null && selectionFinger != selectionShift)) return;
            selectionShift.gesture = false;
            selectionFinger = press;
            press.consumed = press.gesture = true;
            press.drag.start(x, y, event.getEventTime());
            press.drag.activate();
            active.put(event.getPointerId(index), press);
            return;
        }
        press.gesture = alone && keyCursor && keyRow(cell) && !panel.training();
        press.drag.start(x, y, event.getEventTime());
        active.put(event.getPointerId(index), press);
        order.addLast(press);
        cell.view.setPressed(true);
        if ("@backspace".equals(cell.key) && !panel.training()) {
            press.deleteStarted = SystemClock.uptimeMillis();
            press.deleteAllDone = false;
            if (keyCursor || !alone) {
                // Ext: with key cursor on, a tap deletes on release, a hold after 250 ms.
                panel.postDelayed(press, keyCursor ? BACKSPACE_HOLD_MS : BACKSPACE_REPEAT_START_MS);
            } else {
                // Ext: with key cursor off, delete at touch-down and repeat after 400 ms.
                press.consumed = true;
                panel.touchTap(cell, x, y);
                if (!press.cancelled && !press.released) {
                    press.deleting = true;
                    panel.postDelayed(press.repeat, BACKSPACE_REPEAT_START_MS);
                }
            }
        } else {
            boolean opensPopup = ("@shift".equals(cell.key) && panel.canSelectByDrag())
                    || AlternateKeys.hasChoices(cell.view);
            long delay = opensPopup ? popupHoldDelayMillis() : ViewConfiguration.getLongPressTimeout();
            panel.postDelayed(press, delay);
        }
    }

    /** Ext.attachKey ACTION_MOVE with keyCursorOn(). */
    private void move(Press p, float x, float y, long time) {
        boolean selecting = p == selectionFinger;
        if (p.consumed && !p.keyCursor && !selecting) return;
        float density = panel.getResources().getDisplayMetrics().density;
        float ax = Math.abs(x - p.drag.origin()), ay = Math.abs(y - p.y);
        if (!p.keyCursor && Math.max(ax, ay) > 12 * density) panel.removeCallbacks(p);
        int[] steps = p.drag.move2D(x, y, time, keyboardWidth(), keyAreaHeight(), 28 * density,
                KeyGestureOptions.cursorSpeed(context()));
        if (selecting && (steps[0] != 0 || steps[1] != 0)) selectionChanged = true;
        if (!p.keyCursor && p.drag.active()) {
            p.keyCursor = true;
            p.consumed = true;
            p.stop();
            if (!selecting) {
                p.cell.view.setPressed(false);
                panel.gestureCommand(KeyGestures.CURSOR_START);
                KeyFeedback.vibrate(context());
            }
        }
        if (!p.gesture || p.cancelled) return;
        for (int n = steps[0]; n > 0; n--) cursorStep(selecting ? KeyGestures.SELECT_RIGHT : KeyGestures.CURSOR_RIGHT);
        for (int n = steps[0]; n < 0; n++) cursorStep(selecting ? KeyGestures.SELECT_LEFT : KeyGestures.CURSOR_LEFT);
        for (int n = steps[1]; n > 0; n--) cursorStep(selecting ? KeyGestures.SELECT_DOWN : KeyGestures.CURSOR_DOWN);
        for (int n = steps[1]; n < 0; n++) cursorStep(selecting ? KeyGestures.SELECT_UP : KeyGestures.CURSOR_UP);
    }

    /** Ext.cursorStep: one move plus a short vibration. */
    private void cursorStep(String command) {
        panel.gestureCommand(command);
        KeyFeedback.vibrate(context());
    }

    /** Ext.kbW(): the display width is the drag distance reference. */
    private float keyboardWidth() {
        return Math.max(1, panel.getResources().getDisplayMetrics().widthPixels);
    }

    /** Ext.kbH(): height of the key area under the toolbar. */
    private float keyAreaHeight() {
        int top = toolbarBottom();
        int h = panel.getHeight() - top;
        return h > 0 ? h : 220 * panel.getResources().getDisplayMetrics().density;
    }

    private int toolbarBottom() {
        View bar = panel.getChildCount() > 0 ? panel.getChildAt(0) : null;
        return bar == null ? 0 : bar.getBottom();
    }

    /** Ext attaches gestures to keyboard keys only: not the toolbar, not the emoji panel. */
    private boolean keyRow(Cell cell) {
        return cell.page != EditorPolicy.Page.EMOJI && cell.bounds.top >= toolbarBottom();
    }

    private void release(int id, Press p, boolean cancelled) {
        Press other = p == selectionShift ? selectionFinger : p == selectionFinger ? p : null;
        if (!cancelled && !selectionChanged && other != null && other != selectionShift
                && other.cell.letter >= 0 && !other.cancelled) {
            // A Shift + letter chord is typing, even if the selection hint already appeared.
            Press shift = selectionShift;
            cancelSelection();
            shift.consumed = panel.shiftAlreadyOn();
            shift.endGesture();
            other.consumed = false;
            other.endGesture();
            order.addLast(other);
        }
        boolean finishSelection = p == selectionShift;
        if (finishSelection) {
            if (selectionFinger != null) selectionFinger.endGesture();
            selectionShift = selectionFinger = null;
            panel.hideSelectionHint();
        } else if (p == selectionFinger) {
            selectionFinger = null;
        }
        active.remove(id);
        p.cancelled = cancelled;
        p.released = true;
        p.cell.view.setPressed(false);
        p.stop();
        drain();
        if (finishSelection) panel.gestureCommand(KeyGestures.SELECT_FINISH);
    }

    private void drain() {
        while (!order.isEmpty() && order.peekFirst().released) {
            Press ready = order.removeFirst();
            if (ready.choosingAlternate) panel.closeAlternates(!ready.cancelled);
            else if (!ready.cancelled && !ready.consumed) panel.touchTap(ready.cell, ready.x, ready.y);
        }
    }

    private boolean outside(Press p, float x, float y) {
        Rect b = p.cell.bounds;
        return x < b.left - slop || x >= b.right + slop || y < b.top - slop || y >= b.bottom + slop;
    }

    private void abandon(Press p) {
        p.cancelled = true;
        p.endGesture();
        p.cell.view.setPressed(false);
        p.stop();
    }

    void cancel() {
        cancelSelection();
        for (Press p : order) abandon(p);
        for (int n = 0; n < active.size(); n++) abandon(active.valueAt(n));
        active.clear();
        order.clear();
    }

    private void cancelSelection() {
        if (selectionShift == null) return;
        selectionShift = selectionFinger = null;
        panel.hideSelectionHint();
        panel.gestureCommand(KeyGestures.SELECT_CANCEL);
    }
}
