package io.github.juntang1004.ttkeyboard;

/** Converts a drag into discrete cursor steps. Distances are fractions of the relevant keyboard axis. */
public final class CursorDrag {
    private static final float START_FAST = 0.215f, START_SLOW = 0.10f;
    private static final float SECOND_HORIZONTAL = 0.095f;
    private static final float STEP = 0.044f, REVERSE = 0.08f;
    public static final long SLOW_MS = 700;

    private float origin, originY, anchor, anchorY;
    private long t0;
    private int dir;            // 마지막으로 움직인 방향 (-1, 0, 1)
    private int dirY;
    private int horizontalMoves;
    private boolean active;

    /** 손가락이 닿은 곳과 시각(ms) */
    public void start(float x, float y, long t) {
        origin = anchor = x; originY = anchorY = y; t0 = t; dir = dirY = horizontalMoves = 0; active = false;
    }

    public boolean active() { return active; }
    public float origin() { return origin; }

    /** Holding Shift already confirms the gesture, so the first move uses a regular step. */
    void activate() { active = true; }

    /** Any key: {horizontal, vertical} steps; holding still never produces steps. */
    public int[] move2D(float x, float y, long t, float w, float h, float verticalStep, float speed) {
        w = Math.max(1, w); h = Math.max(1, h); speed = Math.max(0.1f, speed);
        if (!active) {
            float dx = (x - origin) / w, dy = (y - originY) / h;
            boolean horizontal = Math.abs(dx) >= Math.abs(dy);
            boolean slow = t - t0 >= SLOW_MS;
            float start = slow ? START_SLOW : START_FAST;
            if (Math.abs(horizontal ? dx : dy) < start) return new int[]{0, 0};
            active = true; anchor = x; anchorY = y; dir = dirY = 0;
            if (horizontal) {
                horizontalMoves = 1;
                dir = dx > 0 ? 1 : -1;
                return new int[]{dir, 0};
            }
            dirY = dy > 0 ? 1 : -1;
            return new int[]{0, dirY};
        }
        return new int[]{horizontalSteps(x, w, speed),
                verticalSteps(y, Math.max(1, verticalStep / speed), h * REVERSE)};
    }

    private int verticalSteps(float y, float step, float reverse) {
        int n = 0;
        if (dirY == 0) {
            if (Math.abs(y - anchorY) < step) return 0;
            dirY = y > anchorY ? 1 : -1;
        } else if ((anchorY - y) * dirY >= reverse + step) {
            dirY = -dirY; anchorY += dirY * (reverse + step); n += dirY;
        }
        while ((y - anchorY) * dirY >= step) { anchorY += dirY * step; n += dirY; }
        return n;
    }

    private float horizontalDistance(float width, float speed) {
        float distance = horizontalMoves == 1 ? SECOND_HORIZONTAL : STEP;
        return width * distance / speed;
    }

    private int horizontalSteps(float x, float width, float speed) {
        float step = horizontalDistance(width, speed);
        float reverse = width * REVERSE;
        int n = 0;
        if (dir == 0) {
            if (Math.abs(x - anchor) < step) return 0;
            dir = x > anchor ? 1 : -1;
        } else if ((anchor - x) * dir >= reverse + step) {
            // 방향 바꿈: 여유 거리 + 한 칸
            dir = -dir;
            anchor += dir * (reverse + step);
            n += dir;
            horizontalMoves++;
            step = horizontalDistance(width, speed);
        }
        while ((x - anchor) * dir >= step) {
            anchor += dir * step;
            n += dir;
            horizontalMoves++;
            step = horizontalDistance(width, speed);
        }
        return n;
    }
}
