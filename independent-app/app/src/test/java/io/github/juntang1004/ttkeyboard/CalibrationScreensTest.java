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
        assertTrue(Calib.trainKey(EditorPolicy.Page.KOREAN, "ㄴ", bounds.left - .035f, bounds.centerY()));
        assertTrue(Calib.trainer.badAt(0));
        assertEquals(1, Calib.samples.size());
        Calib.Sample miss = Calib.samples.getFirst();
        assertEquals('T', miss.src);
        assertEquals("ㅇ", miss.t);
        assertEquals("ㄴ", miss.p);
        Calib.trainKey(EditorPolicy.Page.KOREAN, "@backspace", Float.NaN, Float.NaN);
        Calib.trainKey(EditorPolicy.Page.KOREAN, "ㅇ", Float.NaN, Float.NaN);
        assertFalse(Calib.trainer.badAt(0));
        assertEquals(1, Calib.samples.size());
        click("끝내고 결과 보기");
        assertFalse(Calib.training);
        assertNotNull(SettingsTestViews.find(a, "터치 1회 · 기록 당시 오타 1회 (100%)"));
    }

    @Test public void originalFourteenPromptsSkipAdvanceAndReturnToHome() {
        click(a.getString(R.string.tt_home_touch_results));
        click("따라 쓰기 시작");
        for (String key : Calib.decompose(Calib.SENTENCES[0]))
            Calib.trainer.onKey(key, Float.NaN, Float.NaN, TouchGeometry.geo());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(480));
        assertNotNull(SettingsTestViews.find(a, "2 / 14 문장"));
        for (int i = 1; i < Calib.SENTENCES.length; i++) {
            assertNotNull(SettingsTestViews.find(a, Calib.SENTENCES[i]));
            click("이 문장 건너뛰기");
        }
        assertEquals("터치 학습 · 인식범위", a.getTitle());
        a.onBackPressed();
        assertEquals("터치 범위 자동 학습 · 수동 보정", a.getTitle());
    }

    @Test public void recommendedAreasCompareTheSamePointsAndResetClearsOnlyHistory() {
        TouchLearning.setEnabled(a, true);
        for (int i=0; i<6; i++)
            Calib.addSample(a, new Calib.Sample("ㅂ", i==0 ? "ㅈ" : "ㅂ", .2f, .1f, i<3 ? 'T' : 'F'));
        click(a.getString(R.string.tt_home_touch_results));
        assertNotNull(SettingsTestViews.find(a, "터치 6회 · 기록 당시 오타 1회 (17%)"));
        assertNotNull(SettingsTestViews.find(a, "따라 쓰기 3 · 평소 타자 0 · 오타 교정 3"));
        View current = SettingsTestViews.find(a, "현재 인식 범위");
        assertNotNull(current);
        assertNotNull(SettingsTestViews.find((View) current.getParent(), v -> v instanceof TextView
                && "0건".contentEquals(((TextView) v).getText())));
        assertNotNull(SettingsTestViews.find(a, "터치 6건을 다시 인식했을 때 예상 오타"));
        selectFirstKey((Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도"));
        click("ㅂ 키 추천 범위 미리보기");
        android.app.AlertDialog preview = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        View decor = preview.getWindow().getDecorView();
        Calib.MapView map = (Calib.MapView) SettingsTestViews.find(decor,
                v -> "추천 범위 미리보기".equals(v.getContentDescription()));
        assertNotNull(map);
        assertFalse(map.hideDots);
        assertEquals(3f, (float) org.robolectric.util.ReflectionHelpers.getField(map, "zoom"), .001f);
        float pan = org.robolectric.util.ReflectionHelpers.getField(map, "panFx");
        assertEquals(.05f * 3 - .5f, pan, .001f);
        View after = SettingsTestViews.find(decor, v -> v instanceof android.widget.TextView
                && "적용 후".contentEquals(((android.widget.TextView) v).getText()));
        assertNotNull(after);
        assertTrue(after.performClick());
        assertEquals(pan, (float) org.robolectric.util.ReflectionHelpers.getField(map, "panFx"), .001f);
        assertEquals(0f, Calib.param("ㅂ")[0], .0001f);
        preview.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        assertEquals(0f, Calib.param("ㅂ")[0], .0001f);
        click("ㅂ 키 추천 범위 미리보기");
        SettingsTestViews.approve();
        assertEquals("터치 학습 · 인식범위", a.getTitle());
        assertTrue(Calib.param("ㅂ")[0] > 0);
        click("기록 모두 지우기");
        assertTrue(Calib.samples.isEmpty());
        assertTrue(Calib.param("ㅂ")[0] > 0);
    }

    @Test public void turningOffCalibrationShowsDefaultBoundariesWithoutErasingSavedRanges() {
        TouchLearning.setEnabled(a, true);
        int cell = Calib.cell(1.12f, .5f);
        Calib.paint[cell] = 0;
        Calib.savePaint(a);
        Calib.setParam(a, "ㄹ", .2f, .15f, 1);
        click(a.getString(R.string.tt_home_touch_results));
        assertEquals(0, renderedOwners()[cell]);
        click("터치 보정 사용");
        assertFalse(Calib.isOn(a));
        assertArrayEquals(Calib.baseOwners(null, -1), renderedOwners());
        assertNull(SettingsTestViews.find(a, "터치 보정이 꺼져 있어 기본 범위로 인식해요."));
        click("터치 보정 사용");
        assertTrue(Calib.isOn(a));
        assertEquals(0, renderedOwners()[cell]);
        assertEquals(.2f, Calib.param("ㄹ")[0], .001f);
    }

    private int[] renderedOwners() {
        Calib.MapView map = measureMap();
        map.draw(new android.graphics.Canvas());
        return org.robolectric.util.ReflectionHelpers.getField(map, "owners");
    }

    @Test public void selectingAndPaintingAKeyChangesTheSharedRecognitionGrid() {
        click(a.getString(R.string.tt_home_touch_results));
        selectFirstKey((Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도"));
        Calib.MapView selected = measureMap();
        click("ㅂ 키 범위 직접 그리기");
        Calib.MapView map = measureMap();
        assertSame(selected, map);
        assertTrue(map.editing);
        assertEquals("터치 학습 · 인식범위", a.getTitle());
        assertNull(SettingsTestViews.find(a.findViewById(android.R.id.content),
                view -> view instanceof android.widget.SeekBar));
        touch(map, MotionEvent.ACTION_DOWN, .13f, .22f);
        touch(map, MotionEvent.ACTION_MOVE, .15f, .24f);
        touch(map, MotionEvent.ACTION_UP, .15f, .24f);
        assertTrue(Calib.painted > 0);
        // A tap already inside the region must not take up an undo step.
        touch(map, MotionEvent.ACTION_DOWN, .05f, .20f);
        touch(map, MotionEvent.ACTION_UP, .05f, .20f);
        click("되돌리기");
        assertEquals(0, Calib.painted);
        click("완료");
        assertFalse(measureMap().editing);
        click("ㅂ 키 범위 직접 그리기");
        a.onBackPressed();
        assertFalse(measureMap().editing);
        click("모든 키 기본값으로");
        assertEquals(0, Calib.painted);
    }

    @Test public void mergedMapAddsReverseErrorsOnlyAfterSelectingAKey() {
        Calib.addSample(a, new Calib.Sample("ㅂ", "ㅂ", 0, 0, 'N'));
        Calib.Sample pressedB = new Calib.Sample("ㅈ", "ㅂ", 0, 0, 'F');
        Calib.Sample wantedB = new Calib.Sample("ㅂ", "ㅈ", 0, 0, 'F');
        Calib.addSample(a, pressedB);
        Calib.addSample(a, wantedB);
        click(a.getString(R.string.tt_home_touch_results));
        Calib.MapView overview = (Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도");
        assertNull(overview.sel);
        assertEquals(1, overview.dotLayer(wantedB));
        assertNull(SettingsTestViews.find(a, "ㅂ 키 범위 직접 그리기"));
        selectFirstKey((Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도"));
        Calib.MapView selected = (Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도");
        assertEquals(1, selected.dotLayer(pressedB));
        assertEquals(2, selected.dotLayer(wantedB));
        assertLegendColors();
        click("ㅂ 키 범위 직접 그리기");
        assertLegendColors();
    }

    @Test public void selectedLegendUsesOtherKeyWhenErrorsInvolveDifferentKeys() {
        Calib.addSample(a, new Calib.Sample("ㅈ", "ㅂ", 0, 0, 'F'));
        Calib.addSample(a, new Calib.Sample("ㄷ", "ㅂ", 0, 0, 'F'));
        click(a.getString(R.string.tt_home_touch_results));
        selectFirstKey(measureMap());
        assertDot("빨강: 다른 키를 누르려다 ㅂ 키가 눌린 터치 (2번)", Calib.MapView.MISS_DOT);
        assertDot("파랑: ㅂ 키를 누르려다 다른 키가 눌린 터치 (0번)", Calib.MapView.incomingDot(false));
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
        assertDot("초록: 제대로 눌린 터치 (1번)", Calib.MapView.HIT_DOT);
        assertDot("빨강: ㅈ 키를 누르려다 ㅂ 키가 눌린 터치 (1번)", Calib.MapView.MISS_DOT);
        assertDot("파랑: ㅂ 키를 누르려다 ㅈ 키가 눌린 터치 (1번)", Calib.MapView.incomingDot(false));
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
        return (Calib.MapView) SettingsTestViews.find(a, "터치 기록 지도");
    }

    private static void touch(View view, int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(t,t,action,x*view.getWidth(),y*view.getHeight(),0);
        try { assertTrue(view.dispatchTouchEvent(event)); } finally { event.recycle(); }
    }
}
