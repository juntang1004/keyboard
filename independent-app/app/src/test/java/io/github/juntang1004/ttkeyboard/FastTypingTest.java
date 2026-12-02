package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Touchscreen events enter the panel at measured key coordinates. Assertions read the host EditText. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w360dp-h740dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FastTypingTest {
    private ActivityController<Activity> activity;
    private ServiceController<KeyboardService> service;
    private KeyboardPanel panel;
    private EditText editor;
    private final List<Integer> ids = new ArrayList<>();
    private final List<PointF> points = new ArrayList<>();
    private long gestureStart;
    private int eventInterval = 5;

    @Before public void bindRealEditor() {
        activity = Robolectric.buildActivity(Activity.class).setup();
        LinearLayout host = new LinearLayout(activity.get());
        host.setOrientation(LinearLayout.VERTICAL);
        editor = new EditText(activity.get());
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        host.addView(editor, new LinearLayout.LayoutParams(-1, 0, 1));
        activity.get().setContentView(host);
        assertTrue(editor.requestFocus());
        EditorInfo info = new EditorInfo();
        InputConnection connection = editor.onCreateInputConnection(info);
        assertNotNull(connection);
        service = Robolectric.buildService(KeyboardService.class).create();
        service.get().onCreateInputMethodInterface().startInput(connection, info);
        panel = (KeyboardPanel) service.get().onCreateInputView();
        host.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        measureHost();
        assertTrue(panel.isAttachedToWindow());
    }

    @After public void finish() {
        if (service != null) {
            service.get().onFinishInput();
            service.destroy();
        }
        if (activity != null) activity.pause().stop().destroy();
    }

    @Test public void sequentialFiveToTwentyMillisecondEventsPreserveEveryLetter() {
        tap("영어로 전환");
        String sequence = "qazwsxedcrfvtgbyhnujmikolp";
        StringBuilder expected = new StringBuilder();
        for (int interval : new int[] {5, 10, 15, 20, 5}) {
            eventInterval = interval;
            for (char letter : sequence.toCharArray()) {
                tap(String.valueOf(letter));
                expected.append(letter);
            }
        }
        assertOutput(expected.toString());
    }

    @Test public void threePointersReleasedInReverseKeepPressOrder() {
        tap("영어로 전환");
        StringBuilder expected = new StringBuilder();
        for (int pass = 0; pass < 20; pass++) {
            triple("q", "w", "e");
            expected.append("qwe");
        }
        assertOutput(expected.toString());
    }

    @Test public void twoPointersOnOneKeyProduceTwoCharactersPerPair() {
        tap("영어로 전환");
        StringBuilder expected = new StringBuilder();
        for (int pass = 0; pass < 25; pass++) {
            PointF a = center("a");
            down(7, a);
            down(13, a);
            up(13);
            up(7);
            expected.append("aa");
        }
        assertOutput(expected.toString());
    }

    @Test public void slidingFirstFingerAwayReleasesAnAlreadyCompletedTap() {
        tap("영어로 전환");
        down(9, center("q"));
        down(4, center("w"));
        up(4);
        points.set(ids.indexOf(9), center("d"));
        send(MotionEvent.ACTION_MOVE, 0);
        assertOutput("w");
        send(MotionEvent.ACTION_CANCEL, 0);
        ids.clear();
        points.clear();
        assertOutput("w");
    }

    @Test public void pageSwitchKeepsOriginalOverlappingLetterAndSpace() {
        tap("영어로 전환");
        triple("숫자와 기호", "q", "공백");
        assertOutput("q ");
        measureHost();
        tap("문자 자판으로");
        triple("이모지 자판", "w", "공백");
        assertOutput("q w ");
    }

    @Test public void rapidTwoSetSyllablesAndEnglishReachTheSameEditor() {
        StringBuilder expected = new StringBuilder();
        for (int pass = 0; pass < 10; pass++) {
            triple("ㅎ", "ㅏ", "ㄴ");
            triple("ㄱ", "ㅡ", "ㄹ");
            tap("공백");
            expected.append("한글 ");
        }
        tap("영어로 전환");
        triple("t", "t", "k");
        expected.append("ttk");
        tap("한국어로 전환");
        triple("ㅎ", "ㅏ", "ㄴ");
        assertOutput(expected.append("한").toString());
    }

    @Test public void oneShotShiftRedrawKeepsTheOverlappingFollowingLetters() {
        tap("영어로 전환");
        PointF shift = center("대문자 전환, 꺼짐");
        PointF a = center("a");
        PointF s = center("s");
        PointF d = center("d");
        down(9, shift);
        down(4, a);
        down(12, s);
        up(12);
        up(9);
        up(4);
        // The next touch can arrive before the redrawn key Views get a new layout pass.
        down(2, d);
        up(2);
        assertOutput("Asd");
    }

    private void assertOutput(String expected) {
        advance(100);
        String actual = editor.getText().toString();
        assertEquals("complete editor text including order and each repeated character", expected, actual);
        assertEquals(expected.length(), editor.getSelectionStart());
        assertEquals(expected.length(), editor.getSelectionEnd());
    }

    @Test public void swipingAcrossAKeyMovesCaretAndSuppressesTheTappedLetter() {
        editor.setText("0123456789");
        editor.setSelection(8);
        service.get().onUpdateSelection(0, 0, 8, 8, -1, -1);
        PointF start = center("ㅓ");
        down(7, start);
        points.set(0, new PointF(start.x - panel.getWidth() * .26f, start.y));
        send(MotionEvent.ACTION_MOVE, 0);
        up(7);
        advance(100);
        assertEquals("0123456789", editor.getText().toString());
        assertEquals(7, editor.getSelectionStart());
    }

    @Test public void holdingDeleteReachesTheOriginalWordAndDeleteAllStages() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 400; i++) text.append("단어 ");
        editor.setText(text);
        editor.setSelection(text.length());
        service.get().onUpdateSelection(0, 0, text.length(), text.length(), -1, -1);
        down(3, center("지우기"));
        advance(5000);
        int remaining = editor.length();
        assertTrue("intermediate deletion keeps part of the field", remaining > 0 && remaining < text.length());
        advance(3600);
        up(3);
        assertOutput("");
    }

    private void tap(String name) {
        down(2, center(name));
        up(2);
        // Framework Buttons may post performClick. Finish that event-loop turn before looking up
        // coordinates on a page rebuilt by the click (language switch, symbols, and Shift).
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        measureHost();
    }

    private void triple(String first, String second, String third) {
        PointF a = center(first), b = center(second), c = center(third);
        down(9, a);
        down(4, b);
        down(12, c);
        up(12);
        up(4);
        up(9);
    }

    private void down(int id, PointF point) {
        advance(eventInterval);
        if (ids.isEmpty()) gestureStart = SystemClock.uptimeMillis();
        assertFalse(ids.contains(id));
        ids.add(id);
        points.add(point);
        send(ids.size() == 1 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_POINTER_DOWN, ids.size() - 1);
    }

    private void up(int id) {
        advance(eventInterval);
        int index = ids.indexOf(id);
        assertTrue("pointer was down", index >= 0);
        send(ids.size() == 1 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_POINTER_UP, index);
        ids.remove(index);
        points.remove(index);
    }

    private void send(int action, int index) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[ids.size()];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = ids.get(i);
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = points.get(i).x;
            coords[i].y = points.get(i).y;
            coords[i].pressure = 1;
            coords[i].size = 1;
        }
        int indexedAction = action | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
        MotionEvent event = MotionEvent.obtain(gestureStart, SystemClock.uptimeMillis(), indexedAction,
                ids.size(), props, coords, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            assertTrue("keyboard root accepted touch", panel.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }

    private PointF center(String description) {
        View key = find(panel, description);
        assertNotNull("visible key " + description, key);
        Rect bounds = new Rect(0, 0, key.getWidth(), key.getHeight());
        panel.offsetDescendantRectToMyCoords(key, bounds);
        assertFalse("laid-out key " + description, bounds.isEmpty());
        return new PointF(bounds.exactCenterX(), bounds.exactCenterY());
    }

    private static View find(View root, String name) {
        if (name.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void measureHost() {
        View window = activity.get().findViewById(android.R.id.content);
        window.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY));
        window.layout(0, 0, 360, 740);
    }

    private static void advance(int millis) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS);
    }
}
