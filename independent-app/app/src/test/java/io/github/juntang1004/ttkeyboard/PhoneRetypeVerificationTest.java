package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.TextView;
import java.time.Duration;
import java.util.List;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi")
public class PhoneRetypeVerificationTest {
    private ActivityController<SettingsActivity> activity;
    private ServiceController<KeyboardService> controller;
    private KeyboardService service;
    private KeyboardPanel panel;
    private EditText field;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        controller = Robolectric.buildService(KeyboardService.class).create();
        service = controller.get();
        LearnedTypos.prefs(service).edit().clear().commit();
        LearnedTypos.setEnabled(service, true);
        Calib.setOn(service, false);
        field = activity.get().findViewById(R.id.tt_test_field);
        field.requestFocus();
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        EditorInfo info = new EditorInfo();
        service.onCreateInputMethodInterface().startInput(field.onCreateInputConnection(info), info);
        panel = (KeyboardPanel) service.onCreateInputView();
        panel.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.AT_MOST));
        panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @After public void finish() {
        controller.destroy();
        activity.pause().stop().destroy();
    }

    @Test public void nearChieuchRegistersOnceAndIsInitiallyCollapsed() {
        retype(false, 15, 4);
        assertCollected("휴대촌");
        Activity settings = Robolectric.buildActivity(CorrectionSettingsActivity.class).setup().get();
        SettingsTestViews.click(settings, "자동 수집된 오타 목록");
        assertNull(SettingsTestViews.find(settings, "휴대촌  →  휴대폰"));
        SettingsTestViews.click(settings, "한 번 고친 오타 보기 (1개)");
        assertNotNull(SettingsTestViews.find(settings, "휴대촌  →  휴대폰"));
    }

    @Test public void farChieuchDoesNotRegister() {
        retype(false, 16, 4);
        assertTrue(LearnedTypos.pending(service).isEmpty());
    }

    @Test public void twoNearTouchesProduceOneWholePair() {
        retype(true, 4, 4);
        assertCollected("휴개촌");
    }

    @Test public void oneFarTouchDiscardsTheCombinedCorrection() {
        retype(true, 4, 20);
        assertTrue(LearnedTypos.pending(service).isEmpty());
    }

    private void assertCollected(String wrong) {
        List<LearnedTypos.Candidate> result = LearnedTypos.pending(service);
        assertEquals("seen " + FixLearn.lastSkip, 1, result.size());
        assertEquals(wrong, result.get(0).from);
        assertEquals("휴대폰", result.get(0).to);
        assertEquals(1, result.get(0).count);
    }

    private void retype(boolean doubleTypo, float chieuchPx, float giyeokPx) {
        type("ㅎㅠ");
        if (doubleTypo) tapOffset("ㄱ", "ㄷ", giyeokPx);
        else type("ㄷ");
        type("ㅐ");
        tapOffset("ㅊ", "ㅍ", chieuchPx);
        type("ㅗㄴ");
        assertEquals(doubleTypo ? "휴개촌" : "휴대촌", field.getText().toString());

        for (int k = doubleTypo ? 5 : 3; k > 0; k--) tap("지우기");
        assertEquals(doubleTypo ? "휴" : "휴대", field.getText().toString());
        type(doubleTypo ? "ㄷㅐㅍㅗㄴ" : "ㅍㅗㄴ");
        tap("공백");
        assertEquals("휴대폰 ", field.getText().toString());
    }

    private void type(String letters) {
        for (int i = 0; i < letters.length(); i++) tap(letters.substring(i, i + 1));
    }

    private void tap(String label) {
        Rect r = bounds(label);
        at(r.exactCenterX(), r.exactCenterY());
    }

    private void tapOffset(String typed, String intended, float pixels) {
        Rect r = bounds(typed);
        Rect other = bounds(intended);
        Calib.setKeyPixels(service, r.width(), r.height());
        boolean intendedOnRight = other.left > r.left;
        float x = intendedOnRight ? r.right - pixels : r.left + pixels;
        Calib.Geo standard = Calib.standard();
        float[] typedBounds = standard.rects.get(standard.indexOf(typed));
        float[] intendedBounds = standard.rects.get(standard.indexOf(intended));
        float dx = ((typedBounds[0] + typedBounds[2]) - (intendedBounds[0] + intendedBounds[2])) / 2
                + (x - r.exactCenterX()) / r.width();
        assertEquals(typed + " at " + pixels + "px", pixels <= 15, Calib.nearError(intended, dx, 0));
        at(x, r.exactCenterY());
    }

    private Rect bounds(String label) {
        View key = key(panel, label);
        assertNotNull(label, key);
        Rect r = new Rect(0, 0, key.getWidth(), key.getHeight());
        panel.offsetDescendantRectToMyCoords(key, r);
        return r;
    }

    private static View key(View view, String label) {
        if (label.equals(view.getContentDescription())
                || view instanceof TextView && label.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int n = 0; n < group.getChildCount(); n++) {
                View found = key(group.getChildAt(n), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void at(float x, float y) {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action, x, y, 0);
            try {
                assertTrue(panel.dispatchTouchEvent(event));
            } finally {
                event.recycle();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(35));
        }
    }
}
