import com.thock.keyboard.CursorDrag;

public class CursorDrag2DTest {
    static void eq(String label, int[] got, int x, int y) {
        if (got[0] != x || got[1] != y) throw new AssertionError(label + ": " + got[0] + "," + got[1]);
    }
    public static void main(String[] args) {
        CursorDrag d = new CursorDrag();
        d.start(500, 200, 0);
        eq("short movement", d.move2D(520, 210, 100, 1000, 400, 28, 1), 0, 0);
        eq("right start", d.move2D(720, 200, 200, 1000, 400, 28, 1), 1, 0);
        eq("no repeat while held", d.move2D(720, 200, 5000, 1000, 400, 28, 1), 0, 0);
        eq("right steps", d.move2D(810, 200, 5100, 1000, 400, 28, 1), 2, 0);
        d.start(500, 200, 0);
        eq("up start", d.move2D(500, 110, 100, 1000, 400, 28, 1), 0, -1);
        eq("no vertical repeat while held", d.move2D(500, 110, 5000, 1000, 400, 28, 1), 0, 0);
        eq("up steps", d.move2D(500, 50, 5100, 1000, 400, 28, 1), 0, -2);
        d.start(500, 200, 0);
        eq("down slow start", d.move2D(500, 245, 701, 1000, 400, 28, 1), 0, 1);
        d.start(500, 200, 0);
        eq("left slow start", d.move2D(390, 200, 701, 1000, 400, 28, 1), -1, 0);
        eq("horizontal reversal hysteresis", d.move2D(420, 200, 800, 1000, 400, 28, 1), 0, 0);
        System.out.println("PASS");
    }
}
