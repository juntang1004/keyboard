package com.thock.keyboard;

/**
 * 끌어서 커서 이동: 손가락이 움직인 거리만큼 커서를 한 칸씩 옮긴다 (삼성 키보드 조작감).
 *
 * 수치는 삼성 키보드 화면 녹화(1080px 폭, 42fps)에서 손가락 위치와 커서 위치를 프레임마다 재서 맞췄다
 * (source/test/samsung_drag_trace.txt, CursorDragTest). 키보드 폭 대비 비율:
 *  - 한 칸 = 4.4% (1080px 에서 약 48px)
 *  - 글자 키 위에서 시작: 21.5% (약 232px) 밀면 바로 시작, 또는 0.7초 넘게 누른 채 10% (약 108px, 키 하나) 밀면 시작.
 *    시작하는 순간 한 칸 움직이고, 그 뒤로는 시작한 곳부터 한 칸 거리마다 한 칸.
 *  - 방향을 바꾸면 8% (약 86px) 더 밀어야 반대로 움직이기 시작 (손 떨림으로 왔다갔다 하지 않게)
 * 안드로이드 의존 없음 (JVM 테스트용).
 */
public final class CursorDrag {
    public static final float STEP = 0.044f, START_FAST = 0.215f, START_SLOW = 0.10f, REVERSE = 0.08f;
    public static final long SLOW_MS = 700;

    private float origin, originY, anchor, anchorY;
    private long t0;
    private int dir;            // 마지막으로 움직인 방향 (-1, 0, 1)
    private int dirY;
    private boolean active;

    /** 손가락이 닿은 곳과 시각(ms) */
    public void start(float x, float y, long t) {
        origin = anchor = x; originY = anchorY = y; t0 = t; dir = dirY = 0; active = false;
    }

    public boolean active() { return active; }
    public float origin() { return origin; }

    /** Any key: {horizontal, vertical} steps; holding still never produces steps. */
    public int[] move2D(float x, float y, long t, float w, float h, float verticalStep, float speed) {
        w = Math.max(1, w); h = Math.max(1, h); speed = Math.max(0.1f, speed);
        if (!active) {
            float dx = (x - origin) / w, dy = (y - originY) / h;
            float distance = Math.max(Math.abs(dx), Math.abs(dy));
            if (distance < START_FAST && !(t - t0 >= SLOW_MS && distance >= START_SLOW)) return new int[]{0, 0};
            active = true; anchor = x; anchorY = y; dir = dirY = 0;
            if (Math.abs(dx) >= Math.abs(dy)) { dir = dx > 0 ? 1 : -1; return new int[]{dir, 0}; }
            dirY = dy > 0 ? 1 : -1;
            return new int[]{0, dirY};
        }
        return new int[]{steps(x, w * STEP / speed, w * REVERSE),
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

    private int steps(float x, float step, float reverse) {
        int n = 0;
        if (dir == 0) {
            if (Math.abs(x - anchor) < step) return 0;
            dir = x > anchor ? 1 : -1;
        } else if ((anchor - x) * dir >= reverse + step) {
            // 방향 바꿈: 여유 거리 + 한 칸
            dir = -dir;
            anchor += dir * (reverse + step);
            n += dir;
        }
        while ((x - anchor) * dir >= step) { anchor += dir * step; n += dir; }
        return n;
    }
}
