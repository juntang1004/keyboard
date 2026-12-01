package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.Switch;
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
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="ko-rKR-w411dp-h820dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class CalibrationScreensTest {
    private ActivityController<TouchCalibrationActivity> host;
    private TouchCalibrationActivity a;
    private static final EditorPolicy.Page KO = EditorPolicy.Page.KOREAN;

    @Before public void setup() {
        host = Robolectric.buildActivity(TouchCalibrationActivity.class).setup();
        a = host.get(); measure();
    }
    @After public void close() { host.close(); }

    @Test public void physicalPracticeStoresRealMissAndAccessibleKeysComposeAndCorrectWithoutCoordinates() {
        click("따라쓰기 시작");
        measure();
        EditText editor = (EditText)desc("따라쓰기 입력");
        View wrong = desc("ㅊ");
        KeyboardPanel panel = (KeyboardPanel)findType(root(), KeyboardPanel.class);
        Rect r = new Rect(0, 0, wrong.getWidth(), wrong.getHeight());
        panel.offsetDescendantRectToMyCoords(wrong, r);
        motion(panel, MotionEvent.ACTION_DOWN, r.exactCenterX(), r.exactCenterY());
        motion(panel, MotionEvent.ACTION_UP, r.exactCenterX(), r.exactCenterY());
        assertEquals("ㅊ", editor.getText().toString());
        assertTrue(editor.getText().getSpans(0, 1, ForegroundColorSpan.class).length > 0);
        TouchHistory.Snapshot data = TouchHistory.snapshot(a, KO, false);
        assertEquals(1, data.points.size());
        assertEquals(TouchHistory.Source.PRACTICE, data.points.get(0).source);
        assertEquals(TouchGeometry.index(KO, "ㅍ"), data.points.get(0).intended);
        assertEquals(TouchGeometry.index(KO, "ㅊ"), data.points.get(0).actual);
        assertTrue(desc("지우기").performClick());
        assertEquals("", editor.getText().toString());
        for (String key : new String[]{"ㅍ","ㅏ","ㄹ","ㅏ","ㄴ","공백"}) assertTrue(desc(key).performClick());
        assertEquals("파란 ", editor.getText().toString());
        assertEquals(0, editor.getText().getSpans(0, editor.length(), ForegroundColorSpan.class).length);
        assertEquals(1, TouchHistory.snapshot(a, KO, false).points.size());
        click("끝내고 결과 보기");
        assertNotNull(text("기록 1회  ·  오타 1회 (100%)"));
    }

    @Test public void singleSessionAdvancesAcrossBothLanguagesAndSkipsToFourteenThenReturnsHome() {
        click("따라쓰기 시작");
        EditText editor = (EditText)desc("따라쓰기 입력");
        editor.setText(TouchCalibrationActivity.PROMPTS[0]);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, a.prompt);
        for (int i = 1; i < 7; i++) click("건너뛰기");
        assertNotNull(text("문장 8 / 14  ·  영어"));
        assertTrue(desc("o").performClick());
        assertEquals("o", ((EditText)desc("따라쓰기 입력")).getText().toString());
        for (int i = 7; i < 13; i++) click("건너뛰기");
        assertNotNull(text("문장 14 / 14  ·  영어"));
        ((EditText)desc("따라쓰기 입력")).setText(TouchCalibrationActivity.PROMPTS[13]);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(TouchCalibrationActivity.Screen.RESULTS, a.screen);
        click("터치 범위 상세 설정");
        a.onBackPressed();
        assertEquals(TouchCalibrationActivity.Screen.RESULTS, a.screen);
        a.onBackPressed();
        assertEquals(TouchCalibrationActivity.Screen.HOME, a.screen);
    }

    @Test public void rankedKeysSourcesComparisonsAndDeletionMatchOnlyTheConfirmedScope() {
        ((Switch)text("터치 보정 사용")).performClick();
        for (int i=0; i<5; i++)
            assertTrue(TouchHistory.record(a,KO,false,0,1,1.05f,.45f,TouchHistory.Source.PRACTICE));
        assertTrue(TouchHistory.record(a,KO,false,1,1,1.45f,.5f,TouchHistory.Source.NORMAL));
        click("학습 결과 보기");
        assertNotNull(text("기록 6회  ·  오타 5회 (83%)"));
        assertNotNull(text("따라쓰기 5  ·  평소 타자 1  ·  오타 교정 0"));
        click("모든 키 보기");
        assertNotNull(text("상위 오타만 보기"));
        click("키 선택 · 전체"); pick(1);
        assertNotNull(text("대신 눌린 키  ㅈ 5회"));
        click("추천 적용 · 그린 범위 유지");
        assertTrue(TouchHistory.snapshot(a,KO,false).params(TouchHistory.Mode.CURRENT,0)[0] > 0);
        click("터치 기록 삭제"); pick(1);
        answerConfirmation("따라쓰기 기록", AlertDialog.BUTTON_NEGATIVE);
        assertEquals(6, TouchHistory.snapshot(a,KO,false).points.size());
        click("터치 기록 삭제"); pick(1);
        answerConfirmation("따라쓰기 기록", AlertDialog.BUTTON_POSITIVE);
        assertEquals(1, TouchHistory.snapshot(a,KO,false).points.size());
        assertNotNull(text("기록 1회  ·  오타 0회 (0%)"));
    }

    @Test public void mapDrawingMovementAndSizeRespectTheSelectedLanguageAndResetConfirmation() {
        click("터치 범위 상세 설정");
        click("영어");
        click("키 선택 · 전체"); pick(1);
        SeekBar position = (SeekBar)desc("좌우 이동");
        assertTrue(position.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        EditorPolicy.Page en = EditorPolicy.Page.ENGLISH;
        assertTrue(TouchHistory.snapshot(a,en,false).params(TouchHistory.Mode.CURRENT,0)[0] > 0);
        SeekBar size = (SeekBar)desc("범위 크기");
        assertTrue(size.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(TouchHistory.snapshot(a,en,false).params(TouchHistory.Mode.CURRENT,0)[2] > 1);
        click("직접 그리기"); measure();
        View map = desc("선택한 키 범위 그리기");
        float w=map.getWidth()/10f, h=map.getHeight()/4f;
        motion(map, MotionEvent.ACTION_DOWN, w*.7f, h*.2f);
        motion(map, MotionEvent.ACTION_MOVE, w*1.2f, h*.2f);
        motion(map, MotionEvent.ACTION_MOVE, w*1.2f, h*.8f);
        motion(map, MotionEvent.ACTION_UP, w*.7f, h*.8f);
        assertTrue(TouchHistory.snapshot(a,en,false).polygon(0).length >= 6);
        assertArrayEquals(new float[0],TouchHistory.snapshot(a,KO,false).polygon(0),0);
        click("선택한 키 기본값 복원");
        answerConfirmation("키 이동·크기", AlertDialog.BUTTON_POSITIVE);
        assertArrayEquals(new float[]{0,0,1},TouchHistory.snapshot(a,en,false).params(TouchHistory.Mode.CURRENT,0),.0001f);
        assertEquals(0,TouchHistory.snapshot(a,en,false).polygon(0).length);
    }

    private View root() { return a.findViewById(android.R.id.content); }
    private void measure() {
        View view=root();
        view.measure(View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(820, View.MeasureSpec.EXACTLY));
        view.layout(0,0,411,820);
    }
    private static void motion(View v, int action, float x, float y) {
        long t=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(t,t,action,x,y,0);
        try { assertTrue(v.dispatchTouchEvent(e)); } finally { e.recycle(); }
    }
    private static void pick(int index) {
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        dialog.getListView().performItemClick(null,index,index);
    }
    private static void answerConfirmation(String message, int button) {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        TextView prompt = dialog.findViewById(android.R.id.message);
        assertTrue(prompt.getText().toString().contains(message));
        assertTrue(dialog.getButton(button).performClick());
        // AlertController posts button listeners and dismissals to the UI thread.
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void click(String value) { assertTrue(text(value).performClick()); }
    private View desc(String label) {
        View found=find(root(),label,false); assertNotNull(label,found); return found;
    }
    private View text(String label) {
        View found=find(root(),label,true); assertNotNull(label,found); return found;
    }
    private static View find(View view,String label,boolean lookForText) {
        CharSequence value=lookForText && view instanceof TextView ? ((TextView)view).getText() : view.getContentDescription();
        if (value != null && label.contentEquals(value)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++) { View m=find(g.getChildAt(i),label,lookForText); if(m!=null)return m; }
        }
        return null;
    }
    private static View findType(View v,Class<?> type) {
        if(type.isInstance(v)) return v;
        if(v instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++) {View m=findType(g.getChildAt(i),type); if(m!=null)return m;}
        }
        return null;
    }
}
