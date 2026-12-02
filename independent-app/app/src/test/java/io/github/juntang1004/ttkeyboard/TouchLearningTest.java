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

    @Test public void touchRecordingRequiresOptInAndFiniteCoordinates() {
        assertFalse(TouchHistory.record(activity, EN, false, 10, 10, 1.2f, 1.6f, TouchHistory.Source.PRACTICE));
        TouchLearning.setEnabled(activity, true);
        assertFalse(TouchHistory.record(activity, EN, false, 10, 10, Float.NaN, 0, TouchHistory.Source.PRACTICE));
        for (int i=0; i<100; i++)
            assertTrue(TouchHistory.record(activity, EN, false, 10, 10, 1.2f, 1.6f, TouchHistory.Source.PRACTICE));
        assertEquals(100, TouchLearning.sampleCount(activity));
        assertTrue(Calib.applyRecommendedKey(activity,TouchGeometry.calibId(10)));
        assertArrayEquals(TouchHistory.keyOffset(activity,false,10),TouchHistory.keyOffset(activity,true,10),0);
        TouchLearning.reset(activity);
        assertEquals(0, TouchLearning.sampleCount(activity));
    }

    @Test public void spaceNeighbourIsOnlySuggestedAtTheSharedEdgeAndLearnsOnlyAfterExplicitConfirmation() {
        TouchLearning.setEnabled(activity, true);
        show(KO, false);
        TouchPointers.Cell letter = cell("ㅍ"), space = cell("공백");
        float x = letter.bounds.exactCenterX(), y = letter.bounds.bottom - 1;
        tapCenter("공백");
        tap(x, space.bounds.top + 1);
        assertTrue(neighbours.isEmpty());
        tap(x,y);
        assertEquals(Arrays.asList("@space"), neighbours);
        assertEquals(0, TouchLearning.sampleCount(activity));
        panel.confirmSuggestedTouch("@space");
        assertEquals(1, TouchLearning.sampleCount(activity));
        panel.confirmSuggestedTouch("@space");
        assertEquals(1, TouchLearning.sampleCount(activity));
        tap(x,y);
        panel.setPrivateField(true);
        panel.confirmSuggestedTouch("@space");
        tap(x,y);
        assertEquals(Arrays.asList("@space","@space"), neighbours);
        assertEquals(1, TouchLearning.sampleCount(activity));
    }

    @Test public void allFourteenOriginalPracticePhrasesMapToVisiblePhysicalLetters() {
        assertEquals(14, Calib.SENTENCES.length);
        for (String sentence : Calib.SENTENCES) {
            java.util.List<String> targets = Calib.decompose(sentence);
            assertNotNull(targets);
            assertTrue(targets.size() > 10);
            for (String key : targets) {
                assertTrue(key.equals(Calib.SP) || KeyboardPanel.letterIndex(KO, key) >= 0);
            }
        }
        assertEquals("ㄱㅗㅏㄴㅊㅏㄹ", android.text.TextUtils.join("", Calib.decompose("관찰")));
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
        assertFalse(keys.contains("a"));
        keys.clear();
        tapCenter("a");
        assertEquals(Arrays.asList("a"), keys);
    }

    @Test public void drawnHitAreaControlsRealInputAndIgnoresPrivateFieldsAndNonAlphabetPages() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        for (int i=0; i<Calib.paint.length; i++)
            if (Calib.cellX(i) >= 1f && Calib.cellX(i) < 1.25f && Calib.cellY(i) > .14f && Calib.cellY(i) < .86f)
                Calib.paint[i] = 0;
        Calib.savePaint(activity);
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
        tapCenter("%");
        assertEquals(Arrays.asList("q","w","w","w","%"),keys);
    }

    @Test public void pendingTouchesInHeldDeleteCannotBecomeConfirmedCorrectionSamples() {
        TouchLearning.setEnabled(activity,true);
        show(EN,false);
        tapCenter("w");
        holdDelete(2);
        tapCenter("q");
        assertEquals(0,Calib.countSrc('F'));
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
                250L + (deliveries-1)*90L + 5, TimeUnit.MILLISECONDS);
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
