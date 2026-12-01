package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w360dp-h740dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class KeyboardFieldLayoutTest {
    private final List<String> requests = new ArrayList<>();
    private ActivityController<Activity> activity;
    private KeyboardPanel panel;

    @Before public void attachPanel() {
        activity = Robolectric.buildActivity(Activity.class).setup();
        panel = new KeyboardPanel(activity.get(), requests::add);
        activity.get().setContentView(panel);
    }

    @After public void closeActivity() {
        activity.pause().stop().destroy();
    }

    @Test public void numericPhoneAndDateKeypadsOfferLettersAndReturnFromLettersOrSymbols() {
        EditorPolicy.Page[] fields = {EditorPolicy.Page.NUMBER, EditorPolicy.Page.PHONE, EditorPolicy.Page.DATE};
        String[] labels = {"숫자", "전화", "날짜"};
        for (int i = 0; i < fields.length; i++) {
            EditorPolicy.Page base = fields[i];
            String back = "원래 " + labels[i] + " 자판으로";
            requests.clear();
            panel.setFieldPolicy(base, false);
            show(base);
            assertNull(find(panel, back));
            press("문자 자판으로");
            show(EditorPolicy.Page.ENGLISH);
            press(back);
            show(base);
            assertNotNull(find(panel, "0"));
            press("문자 자판으로");
            show(EditorPolicy.Page.ENGLISH);
            press("숫자와 기호");
            show(EditorPolicy.Page.SYMBOLS);
            press(back);
            show(base);
            assertNull(find(panel, back));
            assertEquals(Arrays.asList("@language", "@keypad", "@language", "@symbols", "@keypad"), requests);
        }
    }

    @Test public void pinHasNoAlphabetSwitchEvenIfThePreviousPanelWasNotRestricted() {
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, false);
        show(EditorPolicy.Page.NUMBER);
        assertNotNull(find(panel, "문자 자판으로"));

        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, true);
        show(EditorPolicy.Page.NUMBER);
        assertNull(find(panel, "문자 자판으로"));
        show(EditorPolicy.Page.ENGLISH);
        assertNull(find(panel, "q"));
        assertNull(find(panel, "문자 자판으로"));
        press("1");
        assertEquals(Collections.singletonList("1"), requests);
    }

    @Test public void forcedAsciiProvidesAtSignAndOnlyAsciiLiteralsOnBothSymbolPages() {
        panel.setFieldPolicy(EditorPolicy.Page.ENGLISH, true);
        show(EditorPolicy.Page.ENGLISH);
        assertNull(find(panel, "한국어로 전환"));
        press("@");
        press("숫자와 기호");
        assertEquals(Arrays.asList("@", "@symbols"), requests);
        show(EditorPolicy.Page.SYMBOLS);
        assertNotNull(find(panel, "0"));
        assertAllSymbolButtonsEmitAscii();
        press("기호 페이지 전환");
        assertNotNull(find(panel, "~"));
        assertNull(find(panel, "0"));
        assertAllSymbolButtonsEmitAscii();
        press("기호 페이지 전환");
        assertNotNull(find(panel, "0"));
        requests.clear();
        press("문자 자판으로");
        assertEquals(Collections.singletonList("@symbols"), requests);
    }

    private void assertAllSymbolButtonsEmitAscii() {
        requests.clear();
        // The first two rows are all printable. The third has page/delete at its ends.
        for (int r = 1; r <= 3; r++) {
            ViewGroup row = (ViewGroup) panel.getChildAt(r);
            int first = r == 3 ? 1 : 0;
            int last = row.getChildCount() - (r == 3 ? 1 : 0);
            for (int k = first; k < last; k++) {
                TextView key = (TextView) row.getChildAt(k);
                String label = key.getText().toString();
                assertEquals("single-character label", 1, label.length());
                assertTrue("non-ASCII key " + label, label.charAt(0) >= 32 && label.charAt(0) < 127);
                int before = requests.size();
                assertTrue(key.performClick());
                assertEquals(before + 1, requests.size());
                assertEquals(label, requests.get(before));
            }
        }
        press(",");
        press(".");
        assertEquals(29, requests.size());
        assertEquals(",", requests.get(27));
        assertEquals(".", requests.get(28));
    }

    @Test public void heldCursorArrowsStopImmediatelyOnFieldChange() {
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        panel.setFieldPolicy(EditorPolicy.Page.KOREAN, false);
        show(EditorPolicy.Page.KOREAN);
        String[] spoken = {"커서 왼쪽", "커서 오른쪽"};
        String[] commands = {"@left", "@right"};
        for (int i = 0; i < spoken.length; i++) {
            requests.clear();
            View arrow = find(panel, spoken[i]);
            assertNotNull(arrow);
            long down = SystemClock.uptimeMillis();
            touch(arrow, MotionEvent.ACTION_DOWN, down);
            clock.idleFor(ViewConfiguration.getLongPressTimeout() + 180L, TimeUnit.MILLISECONDS);
            assertEquals(Collections.nCopies(3, commands[i]), requests);
            panel.cancelKeyRepeats();
            clock.idleFor(450, TimeUnit.MILLISECONDS);
            touch(arrow, MotionEvent.ACTION_UP, down);
            clock.idleFor(180, TimeUnit.MILLISECONDS);
            assertEquals(Collections.nCopies(3, commands[i]), requests);
        }
    }

    private void show(EditorPolicy.Page page) {
        panel.show(page, false, false, "완료");
        View content = activity.get().findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());
    }

    private void press(String description) {
        View key = find(panel, description);
        assertNotNull(description, key);
        assertTrue(description, key.performClick());
    }

    private static View find(View view, String description) {
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void touch(View view, int action, long down) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                view.getWidth() / 2f, view.getHeight() / 2f, 0);
        try {
            assertTrue(view.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }
}
