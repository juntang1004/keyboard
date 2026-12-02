package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertArrayEquals;
import org.junit.Test;

public class CursorDragTest {
    @Test public void horizontalDragHasADeliberateFirstStepAndALongerSecondStep() {
        for (int direction : new int[]{-1, 1}) {
            CursorDrag drag = new CursorDrag();
            drag.start(500, 0, 0);
            assertArrayEquals(new int[]{0, 0}, move(drag, 500 + direction * 214, 0, 100));
            assertArrayEquals(new int[]{direction, 0}, move(drag, 500 + direction * 216, 0, 110));
            assertArrayEquals(new int[]{0, 0}, move(drag, 500 + direction * 307, 0, 125));
            assertArrayEquals(new int[]{direction, 0}, move(drag, 500 + direction * 312, 0, 140));
            assertArrayEquals(new int[]{direction, 0}, move(drag, 500 + direction * 357, 0, 155));
        }
    }

    @Test public void heldHorizontalDragAndVerticalMovementUseTheOriginalDistances() {
        CursorDrag drag = new CursorDrag();
        drag.start(0, 0, 0);
        assertArrayEquals(new int[]{0, 0}, move(drag, 99, 0, 750));
        assertArrayEquals(new int[]{1, 0}, move(drag, 101, 0, 760));
        drag.start(0, 0, 0);
        assertArrayEquals(new int[]{0, 1}, move(drag, 0, 109, 120));
        assertArrayEquals(new int[]{0, 0}, move(drag, 0, 130, 125));
        assertArrayEquals(new int[]{0, 1}, move(drag, 0, 137, 130));
    }

    private static int[] move(CursorDrag drag, float x, float y, long time) {
        return drag.move2D(x, y, time, 1000, 500, 28, 1f);
    }
}
