package io.github.juntang1004.ttkeyboard;

import android.app.Application;
import android.graphics.RectF;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TouchHistoryTest {
    private static final EditorPolicy.Page EN = EditorPolicy.Page.ENGLISH, KO = EditorPolicy.Page.KOREAN;
    private Application app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        Calib.reloadForTest();
        TouchLearning.reset(app);
        TouchLearning.setEnabled(app,true);
        Calib.loadHistory(app);
    }

    @Test public void fiveObservationsEnableRecentWeightedRecommendationsAndPreserveManualScale() {
        Calib.setParam(app,"ㅂ",0,0,1.3f);
        for (int i=0;i<4;i++) add(0,0,.3f,.5f,TouchHistory.Source.PRACTICE);
        assertFalse(Calib.applyRecommendedKey(app,"ㅂ"));
        for (int i=0;i<20;i++) add(0,0,.9f,.5f,TouchHistory.Source.PRACTICE);
        float[] recommendation = Calib.recommend().get("ㅂ");
        assertTrue(recommendation[0] > .2f && recommendation[0] <= .4f);
        assertEquals(1.3f,recommendation[2],.0001f);
        assertEquals(0,Calib.param("ㅂ")[0],.0001f);
        assertTrue(Calib.applyRecommendedKey(app,"ㅂ"));
        assertArrayEquals(recommendation,Calib.param("ㅂ"),.0001f);
        assertArrayEquals(new float[]{recommendation[0],recommendation[1]}, TouchHistory.keyOffset(app,true,0), .0001f);
    }

    @Test public void recommendationCanKeepOrClearThePaintGridAndProtectsKeyCores() {
        int cell = Calib.cell(1.12f,.5f);
        int otherCore = Calib.cell(1.5f,.5f);
        assertTrue(Calib.coreOfOther(otherCore,0));
        assertFalse(Calib.coreOfOther(cell,0));
        Calib.paint[cell] = 0;
        Calib.savePaint(app);
        for (int i=0;i<8;i++) add(0,1,1.12f,.5f,TouchHistory.Source.PRACTICE);
        assertEquals(0, Calib.errorsWith(Calib.params(),true));
        assertTrue(Calib.errorsWith(Calib.params(),false)>0);
        Calib.applyRecommended(app);
        assertEquals(0,Calib.paintAt(1.12f,.5f));
        Calib.applyRecommendedClean(app);
        assertEquals(-1,Calib.paintAt(1.12f,.5f));
    }

    @Test public void persistedRingAndSelectiveDeletionTrackOnlyTheIntendedSource() {
        for (int i=0;i<TouchHistory.LIMIT+40;i++) {
            String id = i < 40 ? "ㅂ" : "ㅈ";
            Calib.addSample(app, new Calib.Sample(id,id,0,0,'N'));
        }
        Calib.saveSamples(app);
        Calib.reloadForTest();
        long start = System.nanoTime();
        assertEquals(TouchHistory.LIMIT,TouchHistory.size(app));
        long drainMillis = (System.nanoTime() - start) / 1_000_000;
        Calib.reloadForTest();
        start = System.nanoTime();
        assertEquals(TouchHistory.LIMIT, TouchHistory.size(app));
        long readMillis = (System.nanoTime() - start) / 1_000_000;
        start = System.nanoTime();
        assertFalse(Calib.stats().containsKey("ㅂ"));
        assertEquals(0, Calib.errorsWith(Calib.recommend()));
        long compareMillis = (System.nanoTime() - start) / 1_000_000;
        long storedBytes = app.getDatabasePath(TouchSampleStore.FILE).length();
        assertTrue(storedBytes > 0 && storedBytes < 4_000_000);
        System.out.println("100,000 touch samples: " + storedBytes + " bytes, batch drain + read " + drainMillis
                + " ms, read alone " + readMillis
                + " ms, stats and one range comparison " + compareMillis + " ms");
        add(10,11,1.49f,1.46f,TouchHistory.Source.CORRECTION);
        TouchHistory.clearPoints(app,TouchHistory.Source.NORMAL);
        assertEquals(1,TouchHistory.size(app));
        Calib.Sample latest=Calib.samples.getFirst();
        assertEquals('F',latest.src);
        assertEquals(TouchGeometry.calibId(10), latest.t);
        assertEquals(TouchGeometry.calibId(11), latest.p);
        TouchHistory.clearPoints(app,null);
        assertEquals(0,TouchHistory.size(app));
    }

    @Test public void migratesOldTouchPreferencesExactlyOnceAndPreservesTheirSource() {
        Calib.reloadForTest();
        app.getSharedPreferences(Calib.FILE, 0).edit()
                .putString("calib_samples", "ㅂ|ㅈ|0.125|-0.25|F;ㅈ|ㅈ|0|0|N;ㅂ|ㅅ|4|0|F").commit();
        assertEquals(2, TouchHistory.size(app));
        assertEquals(1, Calib.countSrc('F'));
        assertEquals(-.25f, Calib.samples.getFirst().dy, .0001f);
        Calib.reloadForTest();
        assertEquals(2, TouchHistory.size(app));
    }

    @Test public void distantSlipsAreIgnoredUnlessTheActivePaintBringsTheBoundaryClose() {
        Calib.setKeyPixels(app, 100, 150);
        assertTrue(Calib.nearError("ㅂ", .65f, 0f));
        assertFalse(Calib.nearError("ㅂ", .66f, 0f));
        assertTrue(Calib.nearError("ㅂ", 0f, -1.15f));
        assertFalse(Calib.nearError("ㅂ", 0f, -1.16f));
        assertFalse(TouchHistory.record(app, EN, false, 0, 1, 1.38f, .5f, TouchHistory.Source.CORRECTION));
        assertEquals(0, TouchHistory.size(app));
        Calib.paint[Calib.cell(1.32f, .5f)] = 0;
        Calib.savePaint(app);
        add(0, 1, 1.38f, .5f, TouchHistory.Source.CORRECTION);
        assertEquals(1, Calib.countSrc('F'));
        Calib.clearKeyPaint(app, "ㅂ");
        assertFalse(TouchHistory.record(app, EN, false, 0, 1, 1.38f, .5f, TouchHistory.Source.CORRECTION));
        assertEquals(1, TouchHistory.size(app));
    }

    @Test public void unconfirmedTouchesSettleAfterSixSubsequentPressesAndExplicitCorrectionIsRetained() {
        TouchSession session = new TouchSession();
        for (int i=0;i<6;i++) session.touch(app,EN,false,0,0,.5f,.5f);
        assertEquals(0,TouchHistory.size(app));
        session.clear();
        session.finish(app);
        assertEquals(0,TouchHistory.size(app));
        add(0,1,1.04f,.52f,TouchHistory.Source.CORRECTION);
        assertEquals(1,Calib.countSrc('F'));
        TouchLearning.setEnabled(app,false);
        assertFalse(TouchHistory.record(app,EN,false,1,1,1.4f,.5f,TouchHistory.Source.NORMAL));
        assertTrue(TouchHistory.size(app)==1);
    }

    @Test public void sharedPhysicalKeysMapForBothLanguagesAndSpecialKeys() {
        Calib.setParam(app,"ㅂ",.1f,.1f,1);
        for (int k=0;k<TouchGeometry.COUNT;k++) {
            RectF r=TouchGeometry.bounds(k);
            assertEquals(k,TouchGeometry.nominal(r.centerX(),r.centerY()));
            assertEquals(k,TouchHistory.pickCurrent(app,KO,false,r.centerX(),r.centerY()));
            assertEquals(k,TouchHistory.pickCurrent(app,EN,true,r.centerX(),r.centerY()));
        }
        assertEquals(TouchGeometry.SPACE,TouchGeometry.index(KO,"@space"));
        assertEquals(0,TouchGeometry.index(EN,"Q"));
        assertEquals(0,TouchGeometry.index(KO,"ㅃ"));
        assertEquals(-1,TouchGeometry.index(EditorPolicy.Page.EMOJI,"a"));
    }

    private void add(int id,int pressed,float x,float y,TouchHistory.Source source) {
        assertTrue(TouchHistory.record(app,EN,false,id,pressed,x,y,source));
    }
}
