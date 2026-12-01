package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.SurroundingText;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class CursorNavigatorTest {
    private static class Editor extends InputConnectionWrapper {
        SurroundingText result;
        int reads;
        int writes;
        int position = -1;
        boolean writable = true;

        Editor(String text, int anchor, int focus, int offset) {
            super(null, false);
            result = new SurroundingText(text, anchor, focus, offset);
        }

        @Override public SurroundingText getSurroundingText(int before, int after, int flags) {
            assertEquals(32, before);
            assertEquals(32, after);
            assertEquals(0, flags);
            reads++;
            return result;
        }

        @Override public boolean setSelection(int start, int end) {
            assertEquals(start, end);
            writes++;
            position = start;
            return writable;
        }
    }

    private static EditorInfo input(int type, int options) {
        EditorInfo info = new EditorInfo();
        info.inputType = type;
        info.imeOptions = options;
        return info;
    }

    private static boolean move(Editor editor, boolean left) {
        return CursorNavigator.move(editor, left, input(InputType.TYPE_CLASS_TEXT, 0));
    }

    @Test public void navigationUsesTheAbsoluteOffsetAndWholeGraphemes() {
        String[] clusters = {"한", "한", "😀", "e\u0301", "👩🏽‍💻", "🇰🇷"};
        for (String cluster : clusters) {
            String text = "A" + cluster + "B";
            int after = 1 + cluster.length();
            Editor next = new Editor(text, 1, 1, 100);
            assertTrue(cluster, move(next, false));
            assertEquals(100 + after, next.position);
            Editor previous = new Editor(text, after, after, 100);
            assertTrue(cluster, move(previous, true));
            assertEquals(101, previous.position);
        }
    }

    @Test public void edgesAreConsumedWithoutWritingOrMovingFocus() {
        for (String text : new String[] {"", "한글"}) {
            Editor first = new Editor(text, 0, 0, 0);
            assertTrue(move(first, true));
            assertEquals(0, first.writes);
            Editor last = new Editor(text, text.length(), text.length(), 0);
            assertTrue(move(last, false));
            assertEquals(0, last.writes);
        }
    }

    @Test public void selectionCollapsesToItsDirectionalEdgeWithoutSteppingOverIt() {
        for (boolean reversed : new boolean[] {false, true}) {
            Editor field = new Editor("A한글B", reversed ? 3 : 1, reversed ? 1 : 3, 20);
            assertTrue(move(field, true));
            assertEquals(21, field.position);
            assertTrue(move(field, false));
            assertEquals(23, field.position);
        }
        Editor splitEmoji = new Editor("a😀b", 1, 2, 0);
        assertTrue(move(splitEmoji, false));
        assertEquals(3, splitEmoji.position);
    }

    @Test public void protectedFieldsAndRawEditorsNeverReadText() {
        Editor field = new Editor("x", 1, 1, 0);
        int text = InputType.TYPE_CLASS_TEXT;
        for (int type : new int[] {text | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                text | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                text | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                InputType.TYPE_NULL, text | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS}) {
            assertFalse(CursorNavigator.move(field, true, input(type, 0)));
        }
        assertFalse(CursorNavigator.move(field, true, input(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)));
        assertEquals(0, field.reads);
        assertEquals(0, field.writes);
    }

    @Test public void unavailableContextAmbiguousDirectionAndRefusedWritesFallBack() {
        Editor field = new Editor("ab", 1, 1, -1);
        assertFalse(move(field, true));
        field.result = null;
        assertFalse(move(field, false));
        for (String text : new String[] {"aעבריתb", "가مرحبا", "가\u2068a\u2069"}) {
            field.result = new SurroundingText(text, 1, 1, 0);
            assertFalse(move(field, true));
        }
        assertEquals(0, field.writes);
        field.result = new SurroundingText("ab", 1, 1, 0);
        field.writable = false;
        assertFalse(move(field, true));
        assertEquals(1, field.writes);
        Editor denied = new Editor("", 0, 0, 0) {
            @Override public SurroundingText getSurroundingText(int before, int after, int flags) {
                throw new UnsupportedOperationException();
            }
        };
        assertFalse(move(denied, false));
    }

    @Test @Config(sdk = 28)
    public void oldEditorsReceiveNoNewApiCalls() {
        InputConnection old = (InputConnection) Proxy.newProxyInstance(
                InputConnection.class.getClassLoader(), new Class<?>[] {InputConnection.class},
                (proxy, method, args) -> { throw new AssertionError(method.getName()); });
        assertFalse(CursorNavigator.move(old, true, input(InputType.TYPE_CLASS_TEXT, 0)));
    }
}
