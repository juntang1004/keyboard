package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.RectF;
import android.os.SystemClock;

import java.util.ArrayDeque;
import java.util.Random;

/** Holds at most six recent physical touches while checking whether the user deletes one. */
final class TouchSession {
    private static final class Tap {
        final int typed, physical;
        final float x, y;
        Tap(int typed, int physical, float x, float y) {
            this.typed = typed; this.physical = physical; this.x = x; this.y = y;
        }
    }

    private final ArrayDeque<Tap> pending = new ArrayDeque<>();
    private final Random random;
    private Tap deleted;
    private long deletedAt;
    private int revision = -1;
    private EditorPolicy.Page page;
    private boolean landscape;

    TouchSession() { this(new Random()); }
    TouchSession(Random random) { this.random = random; }

    void clear() { pending.clear(); deleted = null; }

    void finish(Context c) {
        if (page != null && TouchLearning.enabled(c) && revision == TouchLearning.revision(c))
            settleWord(c);
        clear();
    }

    private void settleWord(Context c) {
        while (!pending.isEmpty()) settleOne(c);
    }

    private void settleOne(Context c) {
        Tap settled = pending.removeFirst();
        int physical = settled.physical;
        if (random.nextFloat() < (physical == TouchGeometry.SPACE ? .34f : .25f)) {
            // The mapped key may differ from the physical key. A normal tap cannot establish intent.
            TouchHistory.record(c, page, landscape, physical, physical, settled.x, settled.y, TouchHistory.Source.NORMAL);
        }
    }

    void touch(Context c, EditorPolicy.Page p, boolean land, int chosen, int actual, float x, float y) {
        touch(c, p, land, chosen, actual, x, y, true);
    }

    void touch(Context c, EditorPolicy.Page p, boolean land, int chosen, int actual, float x, float y,
               boolean confirmedSeparator) {
        int epoch = TouchLearning.revision(c);
        if (revision != epoch || p != page || land != landscape) clear();
        revision = epoch; page = p; landscape = land;
        if (!TouchLearning.enabled(c)) { clear(); return; }
        if (chosen == TouchGeometry.DELETE) {
            // Multiple deletions do not reliably match one physical key, especially in Hangul.
            boolean repeated = deleted != null;
            deleted = pending.pollLast();
            if (repeated) clear();
            deletedAt = SystemClock.uptimeMillis();
            if (random.nextFloat() < .25f)
                TouchHistory.record(c, p, land, actual, actual, x, y, TouchHistory.Source.NORMAL);
            return;
        }
        if (chosen == TouchGeometry.ENTER) { finish(c); return; }
        if (chosen >= 26 && chosen != TouchGeometry.SPACE && chosen != TouchGeometry.DOT) { clear(); return; }
        if (deleted != null && deleted.typed != chosen && SystemClock.uptimeMillis() - deletedAt <= 3500) {
            RectF target = TouchGeometry.bounds(chosen);
            RectF old = TouchGeometry.bounds(deleted.typed);
            // Only trust an adjacent-key rewrite when the original tap fell at their shared edge.
            float gx = Math.max(Math.max(target.left - old.right, old.left - target.right), 0);
            float gy = Math.max(Math.max(target.top - old.bottom, old.top - target.bottom), 0);
            if (gx < .02f && gy < .02f && (target.contains(deleted.x, deleted.y)
                    || (deleted.x >= target.left - .26f && deleted.x <= target.right + .26f
                    && deleted.y >= target.top - .26f && deleted.y <= target.bottom + .26f)))
                TouchHistory.record(c, p, land, chosen, deleted.typed, deleted.x, deleted.y, TouchHistory.Source.CORRECTION);
        }
        deleted = null;
        // A confirmed separator closes the preceding word. Retain the separator itself for Backspace.
        if (confirmedSeparator && (chosen == TouchGeometry.SPACE || chosen == TouchGeometry.DOT)) settleWord(c);
        pending.addLast(new Tap(chosen, actual, x, y));
        if (pending.size() > 6) settleOne(c);
    }
}
