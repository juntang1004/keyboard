package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.os.SystemClock;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, qualifiers="ko-rKR-w360dp-h740dp-port-mdpi")
public class TouchLearningTest {
    private ActivityController<Activity> host;
    private Activity activity;
    private KeyboardPanel panel;
    private final List<String> keys = new ArrayList<>();
    private final List<String> neighbours = new ArrayList<>();
    private static final EditorPolicy.Page EN = EditorPolicy.Page.ENGLISH, KO = EditorPolicy.Page.KOREAN;

    @Before public void setup() {
        host = Robolectric.buildActivity(Activity.class).setup();
        activity = host.get();
        TouchLearning.reset(activity);
        TouchLearning.setEnabled(activity, false);
        panel = new KeyboardPanel(activity, new KeyboardPanel.Listener() {
            @Override public void onKey(String key) { keys.add(key); }
            @Override public void onKeyWithNeighbor(String key, String alternative) {
                keys.add(key); neighbours.add(alternative);
            }
        });
        activity.setContentView(panel);
        panel.setPrivateField(false);
    }

    @After public void close() { host.pause().stop().destroy(); }

    @Test public void trainingRequiresOptInStoresBoundedStatisticsSeparatelyAndRejectsDistantTouches() {
        assertFalse(TouchLearning.record(activity, EN, false, 10, .4f, .1f));
        TouchLearning.setEnabled(activity, true);
        assertFalse(TouchLearning.record(activity, EN, false, 10, .8f, .1f));
        assertFalse(TouchLearning.record(activity, EN, false, 10, Float.NaN, 0));
        for (int i=0; i<100; i++) assertTrue(TouchLearning.record(activity, EN, false, 10, .4f, .1f));
        assertEquals(100, TouchLearning.sampleCount(activity));
        assertEquals(1, TouchLearning.readyKeys(activity, EN, false));
        assertEquals(0, TouchLearning.readyKeys(activity, KO, false));
        assertEquals(0, TouchLearning.readyKeys(activity, EN, true));
        TouchLearning.reset(activity);
        assertTrue(TouchLearning.enabled(activity));
        assertEquals(0, TouchLearning.sampleCount(activity));
    }

    @Test public void knownTargetsTrainRealQwertyEdgesButNotCentersOtherLanguagesPrivateOrDisabledFields() {
        TouchLearning.setEnabled(activity, true);
        show(EN, false);
        List<Boolean> recorded = new ArrayList<>();
        panel.setPractice("a", recorded::add);
        TouchPointers.Cell s = cell("s");
        for (int i = 0; i < 5; i++) tap(s.bounds.left + 1, s.bounds.exactCenterY());
        tapCenter("k");
        tapCenter("공백");
        assertEquals(Arrays.asList(true,true,true,true,true,false,false), recorded);
        assertEquals(5, TouchLearning.sampleCount(activity));
        panel.setPrivateField(true);
        tapCenter("a");
        assertEquals(5, TouchLearning.sampleCount(activity));
        panel.setPrivateField(false);
        panel.setPractice(null, null);
        assertTrue(TouchHistory.applyKey(activity, EN, false, 10));
        tap(s.bounds.left + 1, s.bounds.exactCenterY());     // Near the trained a/s boundary.
        tapCenter("s");                                     // Physical key center is protected.
        show(EN, true);
        s = cell("S");
        tap(s.bounds.left + 1, s.bounds.exactCenterY());     // Physical letter reused with Shift.
        show(KO, false);
        TouchPointers.Cell koreanS = cell("ㄴ");
        tap(koreanS.bounds.left + 1, koreanS.bounds.exactCenterY());
        show(EN, false);
        s = cell("s");
        panel.setPrivateField(true);
        tap(s.bounds.left + 1, s.bounds.exactCenterY());
        panel.setPrivateField(false);
        TouchLearning.setEnabled(activity,false);
        tap(s.bounds.left + 1, s.bounds.exactCenterY());
        assertEquals(Arrays.asList("a","s","A","ㄴ","s","s"), keys);
        assertEquals(5, TouchLearning.sampleCount(activity));
    }

    @Test public void spaceNeighbourIsOnlySuggestedAtTheSharedEdgeAndLearnsOnlyAfterExplicitConfirmation() {
        TouchLearning.setEnabled(activity, true);
        show(KO, false);
        TouchPointers.Cell letter = cell("ㅍ"), space = cell("공백");
        float x = letter.bounds.exactCenterX(), y = space.bounds.top + 1;
        tapCenter("공백");
        assertTrue(neighbours.isEmpty());
        tap(x,y);
        assertEquals(Arrays.asList("ㅍ"), neighbours);
        assertEquals(0, TouchLearning.sampleCount(activity));
        panel.confirmSuggestedTouch("ㅍ");
        assertEquals(1, TouchLearning.sampleCount(activity));
        panel.confirmSuggestedTouch("ㅍ");
        assertEquals(1, TouchLearning.sampleCount(activity));
        tap(x,y);
        panel.setPrivateField(true);
        panel.confirmSuggestedTouch("ㅍ");
        tap(x,y);
        assertEquals(Arrays.asList("ㅍ","ㅍ"), neighbours);
        assertEquals(1, TouchLearning.sampleCount(activity));
    }

    @Test public void allFourteenOriginalPracticePhrasesMapToVisiblePhysicalLetters() {
        assertEquals(14, TouchCalibrationActivity.PROMPTS.length);
        for (int i=0; i<14; i++) {
            String targets = TouchCalibrationActivity.targets(TouchCalibrationActivity.PROMPTS[i]);
            assertTrue(targets.length() > 10);
            for (int j=0; j<targets.length(); j++) {
                assertTrue(KeyboardPanel.letterIndex(i<7 ? KO : EN, targets.substring(j,j+1)) >= 0);
            }
        }
        assertEquals("ㄱㅗㅏㄴㅊㅏㄹ", TouchCalibrationActivity.targets("관찰"));
    }

    @Test public void dragAwayOrFrameworkCancelDiscardsThePendingTap() {
        show(EN, false);
        TouchPointers.Cell a = cell("a"), k = cell("k");
        long t = SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN, t, a.bounds.exactCenterX(), a.bounds.exactCenterY());
        send(MotionEvent.ACTION_MOVE, t, k.bounds.exactCenterX(), k.bounds.exactCenterY());
        send(MotionEvent.ACTION_UP, t, k.bounds.exactCenterX(), k.bounds.exactCenterY());
        send(MotionEvent.ACTION_DOWN, t, a.bounds.exactCenterX(), a.bounds.exactCenterY());
        send(MotionEvent.ACTION_CANCEL, t, a.bounds.exactCenterX(), a.bounds.exactCenterY());
        assertTrue(keys.isEmpty());
        tapCenter("a");
        assertEquals(Arrays.asList("a"), keys);
    }

    @Test public void drawnHitAreaControlsRealInputAndIgnoresPrivateFieldsAndNonAlphabetPages() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        TouchHistory.setPolygon(activity, EN, false, 0, new float[]{1,.15f,1.25f,.15f,1.25f,.85f,1,.85f});
        TouchPointers.Cell w = cell("w");
        float x = w.bounds.left + .12f * w.bounds.width(), y = w.bounds.exactCenterY();
        tap(x,y);
        tapCenter("w");
        panel.setPrivateField(true);
        tap(x,y);
        panel.setPrivateField(false);
        TouchLearning.setEnabled(activity,false);
        tap(x,y);
        show(EditorPolicy.Page.SYMBOLS,false);
        tapCenter("×");
        assertEquals(Arrays.asList("q","w","w","w","×"),keys);
    }

    @Test public void practiceEditorStoresIntendedAndPressedPhysicalKeysButAccessibilityOnlyTypes() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        panel.setTrainingTarget("q");
        tapCenter("w");
        find(panel,"q").performClick();
        tapCenter("k"); // Too far to infer an intended q. The practice editor still receives k.
        assertEquals(Arrays.asList("w","q","k"),keys);
        List<TouchHistory.Point> samples = TouchHistory.snapshot(activity,EN,false).points;
        assertEquals(1,samples.size());
        assertEquals(0,samples.get(0).intended);
        assertEquals(1,samples.get(0).actual);
        assertEquals(TouchHistory.Source.PRACTICE,samples.get(0).source);
    }

    @Test public void singleHeldDeleteKeepsCorrectionButASecondRepeatCannotCreateAPair() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        TouchPointers.Cell w = cell("w");
        float x = w.bounds.left + .06f*w.bounds.width(), y = w.bounds.exactCenterY();
        tap(x,y);
        holdDelete(1);
        tapCenter("q");
        List<TouchHistory.Point> corrections = new ArrayList<>();
        for (TouchHistory.Point p : TouchHistory.snapshot(activity,EN,false).points)
            if (p.source == TouchHistory.Source.CORRECTION) corrections.add(p);
        assertEquals(1,corrections.size());
        assertEquals(0,corrections.get(0).intended);
        assertEquals(1,corrections.get(0).actual);
        panel.clearTouchContext();
        tap(x,y); tap(x,y);
        holdDelete(2);
        tapCenter("q");
        int count = 0;
        for (TouchHistory.Point p : TouchHistory.snapshot(activity,EN,false).points)
            if (p.source == TouchHistory.Source.CORRECTION) count++;
        assertEquals(1,count);
        assertEquals(3,java.util.Collections.frequency(keys,"@backspace"));
    }

    @Test public void privateFieldTransitionDiscardsUnconfirmedTypingBeforeFinish() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        tapCenter("q"); tapCenter("w");
        panel.setPrivateField(true);
        panel.finishTouchInput();
        assertEquals(0,TouchHistory.size(activity));
    }

    private void holdDelete(int deliveries) {
        TouchPointers.Cell key = cell("지우기");
        float x = key.bounds.exactCenterX(), y = key.bounds.exactCenterY();
        long start = SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN,start,x,y);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(
                ViewConfiguration.getLongPressTimeout() + (deliveries-1)*90L + 5, TimeUnit.MILLISECONDS);
        send(MotionEvent.ACTION_UP,start,x,y);
    }

    private void show(EditorPolicy.Page page, boolean shifted) {
        panel.setFieldPolicy(page,false);
        panel.show(page,shifted,false,"완료",false);
        panel.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(740,View.MeasureSpec.AT_MOST));
        panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
    }

    private TouchPointers.Cell cell(String description) {
        View view = find(panel, description);
        assertNotNull(description, view);
        android.graphics.Rect r = new android.graphics.Rect(0,0,view.getWidth(),view.getHeight());
        panel.offsetDescendantRectToMyCoords(view,r);
        TouchPointers.Cell target = panel.cellAt(r.exactCenterX(), r.exactCenterY());
        assertNotNull(target);
        return target;
    }

    private static View find(View view,String desc) {
        if (desc.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View hit=find(group.getChildAt(i),desc);
                if (hit!=null) return hit;
            }
        }
        return null;
    }

    private void tapCenter(String name) {
        TouchPointers.Cell c=cell(name);
        tap(c.bounds.exactCenterX(),c.bounds.exactCenterY());
    }

    private void tap(float x,float y) {
        long t=SystemClock.uptimeMillis();
        send(MotionEvent.ACTION_DOWN, t, x, y);
        send(MotionEvent.ACTION_UP, t, x, y);
    }

    private void send(int action, long time, float x, float y) {
        MotionEvent event = MotionEvent.obtain(time,time,action,x,y,0);
        try { assertTrue(panel.dispatchTouchEvent(event)); } finally { event.recycle(); }
    }
}
