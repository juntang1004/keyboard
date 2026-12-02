package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.MotionEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;
import java.time.Duration;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="ko-rKR-w411dp-h820dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class CalibrationScreensTest {
    private ActivityController<TouchCalibrationActivity> host;
    private TouchCalibrationActivity a;

    @Before public void setup() {
        Calib.reloadForTest();
        host = Robolectric.buildActivity(TouchCalibrationActivity.class).setup();
        a = host.get();
    }
    @After public void close() { host.close(); }
    private void click(String title) { SettingsTestViews.click(a, title); }

    @Test public void practiceUsesTheImeAndRecordsOnlyKnownPhysicalLocations() {
        click("따라 쓰기로 학습");
        assertNotNull(SettingsTestViews.find(a, Calib.SENTENCES[0]));
        EditorInfo info = new EditorInfo();
        info.packageName = a.getPackageName();
        info.privateImeOptions = Calib.TRAINING_EDITOR;
        assertTrue(Calib.trainingFor(a, info));
        info.packageName = "com.example.other";
        assertFalse(Calib.trainingFor(a, info));
        android.graphics.RectF bounds = TouchGeometry.bounds(TouchGeometry.index(EditorPolicy.Page.KOREAN, "ㅇ"));
        assertTrue(Calib.trainKey(EditorPolicy.Page.KOREAN, "ㄴ", bounds.centerX(), bounds.centerY()));
        assertTrue(Calib.trainer.badAt(0));
        assertEquals(1, Calib.samples.size());
        Calib.Sample miss = Calib.samples.get(0);
        assertEquals('T', miss.src);
        assertEquals("ㅇ", miss.t);
        assertEquals("ㄴ", miss.p);
        Calib.trainKey(EditorPolicy.Page.KOREAN, "@backspace", Float.NaN, Float.NaN);
        Calib.trainKey(EditorPolicy.Page.KOREAN, "ㅇ", Float.NaN, Float.NaN);
        assertFalse(Calib.trainer.badAt(0));
        assertEquals(1, Calib.samples.size());
        click("끝내고 결과 보기");
        assertFalse(Calib.training);
        assertNotNull(SettingsTestViews.find(a, "기록된 터치 1번 · 오타 1번 (100%)"));
    }

    @Test public void originalFourteenPromptsSkipAdvanceAndReturnToHome() {
        click("학습 결과 보기");
        click("따라 쓰기 시작");
        for (String key : Calib.decompose(Calib.SENTENCES[0]))
            Calib.trainer.onKey(key, Float.NaN, Float.NaN, TouchGeometry.geo());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(480));
        assertNotNull(SettingsTestViews.find(a, "2 / 14 문장"));
        for (int i = 1; i < Calib.SENTENCES.length; i++) {
            assertNotNull(SettingsTestViews.find(a, Calib.SENTENCES[i]));
            click("이 문장 건너뛰기");
        }
        assertEquals("학습 결과", a.getTitle());
        a.onBackPressed();
        assertEquals("터치 범위 자동 학습 · 수동 보정", a.getTitle());
    }

    @Test public void recommendedAreasCompareTheSamePointsAndResetClearsOnlyHistory() {
        TouchLearning.setEnabled(a, true);
        for (int i=0; i<6; i++)
            Calib.addSample(a, new Calib.Sample("ㅂ", i==0 ? "ㅈ" : "ㅂ", .2f, .1f, i<3 ? 'T' : 'F'));
        click("학습 결과 보기");
        assertNotNull(SettingsTestViews.find(a, "기록된 터치 6번 · 오타 1번 (17%)"));
        assertNotNull(SettingsTestViews.find(a, "따라 쓰기 3 · 평소 타자 0 · 오타 교정 3"));
        assertNotNull(SettingsTestViews.find(a, "지금 설정"));
        click("모든 키에 추천 범위 적용");
        assertTrue(Calib.param("ㅂ")[0] > 0);
        click("기록 모두 지우기");
        assertTrue(Calib.samples.isEmpty());
        assertTrue(Calib.param("ㅂ")[0] > 0);
    }

    @Test public void selectingAndPaintingAKeyChangesTheSharedRecognitionGrid() {
        click("터치 범위 상세 설정");
        Calib.MapView map = measureMap();
        touch(map, MotionEvent.ACTION_DOWN, .05f, .20f);
        touch(map, MotionEvent.ACTION_UP, .05f, .20f);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        click("직접 그리기");
        map = measureMap();
        touch(map, MotionEvent.ACTION_DOWN, .13f, .22f);
        touch(map, MotionEvent.ACTION_MOVE, .15f, .24f);
        touch(map, MotionEvent.ACTION_UP, .15f, .24f);
        assertTrue(Calib.painted > 0);
        click("되돌리기");
        assertEquals(0, Calib.painted);
        click("완료");
        click("모든 키 기본값으로");
        assertEquals(0, Calib.painted);
    }

    @Test public void bothMapsShowAllThreeColoredLegendRowsEvenWithZeroIncomingTouches() {
        Calib.addSample(a, new Calib.Sample("ㅂ", "ㅂ", 0, 0, 'N'));
        click("학습 결과 보기");
        selectFirstKey((Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도"));
        assertLegendColors();
        a.onBackPressed();
        click("터치 범위 상세 설정");
        selectFirstKey(measureMap());
        assertLegendColors();
    }

    @Test public void standardRecognitionMapSeparatesEverySharedEdgeWithFourColors() {
        int[] owners = Calib.baseOwners(java.util.Collections.emptyMap(), -1);
        int[] colors = TouchRegionColors.assign(owners, Calib.GW, Calib.standard().ids.size());
        for (int color : colors) assertTrue(color >= 0 && color < 4);
        for (int cell = 0; cell < owners.length; cell++) {
            if ((cell + 1) % Calib.GW != 0 && owners[cell] != owners[cell + 1])
                assertNotEquals(colors[owners[cell]], colors[owners[cell + 1]]);
            if (cell + Calib.GW < owners.length && owners[cell] != owners[cell + Calib.GW])
                assertNotEquals(colors[owners[cell]], colors[owners[cell + Calib.GW]]);
        }
    }

    private void selectFirstKey(Calib.MapView map) {
        assertNotNull(map);
        map.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), 0);
        map.layout(0, 0, map.getMeasuredWidth(), map.getMeasuredHeight());
        touch(map, MotionEvent.ACTION_DOWN, .05f, .20f);
        touch(map, MotionEvent.ACTION_UP, .05f, .20f);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void assertLegendColors() {
        assertDot("초록: ㅂ 키를 제대로 누른 터치 1번", Calib.MapView.HIT_DOT);
        assertDot("빨강: ㅂ 키를 누르려다 다른 키가 눌린 터치 0번", Calib.MapView.MISS_DOT);
        assertDot("파랑: 다른 키를 누르려다 ㅂ 키로 눌린 터치 0번", Calib.MapView.incomingDot(false));
    }

    private void assertDot(String text, int color) {
        TextView legend = (TextView) SettingsTestViews.find(a, text);
        assertNotNull(text, legend);
        GradientDrawable marker = (GradientDrawable) legend.getCompoundDrawablesRelative()[0];
        assertEquals(color, marker.getColor().getDefaultColor());
    }

    private Calib.MapView measureMap() {
        View page = a.findViewById(android.R.id.content);
        page.measure(View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(820, View.MeasureSpec.EXACTLY));
        page.layout(0,0,411,820);
        return (Calib.MapView) SettingsTestViews.find(a, "키 인식 범위 지도");
    }

    private static void touch(View view, int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(t,t,action,x*view.getWidth(),y*view.getHeight(),0);
        try { assertTrue(view.dispatchTouchEvent(event)); } finally { event.recycle(); }
    }
}
