package io.github.juntang1004.ttkeyboard;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.Random;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TouchHistoryTest {
    private static final EditorPolicy.Page EN = EditorPolicy.Page.ENGLISH, KO = EditorPolicy.Page.KOREAN;
    private static final TouchHistory.Mode CURRENT = TouchHistory.Mode.CURRENT;
    private static final TouchHistory.Mode WITH = TouchHistory.Mode.RECOMMENDED_WITH_DRAWING;
    private static final TouchHistory.Mode CLEAN = TouchHistory.Mode.RECOMMENDED_ONLY;
    private Application app;

    @Before public void setup() {
        app = RuntimeEnvironment.getApplication();
        TouchLearning.reset(app);
        TouchLearning.setEnabled(app,true);
    }

    @Test public void migratedConsentDoesNotExposeOrSynthesizeIndividualPoints() {
        SharedPreferences p = app.getSharedPreferences("tt_touch_calibration", Context.MODE_PRIVATE);
        p.edit().clear().putBoolean("enabled", true).putInt("ko.land.3.n", 12)
                .putFloat("ko.land.3.x", .17f).putFloat("ko.land.3.y", -.21f).commit();
        assertFalse(TouchLearning.enabled(app));
        assertEquals(0, TouchHistory.size(app));
        assertArrayEquals(new float[]{.17f, -.21f, 1}, TouchHistory.snapshot(app,KO,true).params(CURRENT,3), .0001f);
        assertFalse(TouchHistory.record(app, KO,true,3,3,3.6f,.29f,TouchHistory.Source.NORMAL));
    }

    @Test public void recentWeightedCentersNeedFiveAndKeepManualScale() {
        TouchHistory.setParams(app,EN,false,0,0,0,1.3f);
        for (int i=0;i<4;i++) add(0,0,.3f,.5f,TouchHistory.Source.PRACTICE);
        assertFalse(TouchHistory.snapshot(app,EN,false).ready(0));
        assertFalse(TouchHistory.applyKey(app,EN,false,0));
        for (int i=0;i<20;i++) add(0,0,.9f,.5f,TouchHistory.Source.PRACTICE);
        TouchHistory.Snapshot snap = TouchHistory.snapshot(app,EN,false);
        float[] recommendation = snap.params(CLEAN,0);
        assertTrue(snap.ready(0));
        assertTrue(recommendation[0] > .24f && recommendation[0] <= .4f);
        assertEquals(1.3f,recommendation[2],.0001f);
        assertEquals(0,snap.params(CURRENT,0)[0],.0001f);
        assertTrue(TouchHistory.applyKey(app,EN,false,0));
        assertArrayEquals(recommendation,TouchHistory.snapshot(app,EN,false).params(CURRENT,0),.0001f);
    }

    @Test public void polygonSurvivesRecommendationOrCanBeDiscardedAndCoreIsProtected() {
        float[] poly = {.86f,.15f, 1.54f,.15f, 1.54f,.82f, .86f,.82f};
        TouchHistory.setPolygon(app,EN,false,2,poly);
        assertEquals(2,TouchHistory.pickCurrent(app,EN,false,1.1f,.5f));
        TouchHistory.setPolygon(app,EN,false,0,poly);
        add(0,1,1.1f,.5f,TouchHistory.Source.PRACTICE);
        TouchHistory.Snapshot snap = TouchHistory.snapshot(app,EN,false);
        assertEquals(0,snap.pick(CURRENT,1.1f,.5f));
        assertEquals(0,snap.pick(WITH,1.1f,.5f));
        assertEquals(1,snap.pick(CLEAN,1.1f,.5f));
        assertEquals(1,snap.pick(CURRENT,1.50f,.50f));
        assertEquals(0,snap.errors(WITH));
        assertEquals(1,snap.errors(CLEAN));
        assertArrayEquals(poly,snap.polygon(0),0);
        TouchHistory.apply(app,EN,false,WITH);
        assertEquals(0,TouchHistory.pickCurrent(app,EN,false,1.1f,.5f));
        assertEquals(1,TouchHistory.pickCurrent(app,KO,false,1.1f,.5f));
        assertEquals(1,TouchHistory.pickCurrent(app,EN,true,1.1f,.5f));
        TouchHistory.apply(app,EN,false,CLEAN);
        assertEquals(1,TouchHistory.pickCurrent(app,EN,false,1.1f,.5f));
    }

    @Test public void ringEvictsTheOldestAndSelectiveDeletionPreservesOrderAcrossLayouts() {
        // Seed the old tail through a single preference transaction, then use real public writes at wrap.
        SharedPreferences p = app.getSharedPreferences("tt_touch_points",Context.MODE_PRIVATE);
        add(0,0,.25f,.5f,TouchHistory.Source.NORMAL);
        long first = p.getLong("p0",-1);
        SharedPreferences.Editor e = p.edit();
        for (int i=1;i<TouchHistory.LIMIT-1;i++) e.putLong("p"+i,first);
        e.putInt("count",TouchHistory.LIMIT-1).putInt("next",TouchHistory.LIMIT-1).commit();
        add(1,2,2.01f,.41f,TouchHistory.Source.PRACTICE);
        assertTrue(TouchHistory.record(app,KO,true,10,11,1.49f,1.46f,TouchHistory.Source.CORRECTION));
        assertEquals(4000,TouchHistory.size(app));
        List<TouchHistory.Point> english = TouchHistory.snapshot(app,EN,false).points;
        assertEquals(3999,english.size());
        assertEquals(1,english.get(english.size()-1).intended);
        TouchHistory.clearPoints(app,TouchHistory.Source.NORMAL);
        assertEquals(2,TouchHistory.size(app));
        TouchHistory.Point latest=TouchHistory.snapshot(app,KO,true).points.get(0);
        assertEquals(10,latest.intended); assertEquals(11,latest.actual);
        assertEquals(1.49f,latest.x,.001f); assertEquals(1.46f,latest.y,.001f);
        TouchHistory.clearPoints(app,null);
        assertEquals(0,TouchHistory.size(app));
    }

    @Test public void delayedSamplingAndNearbySingleKeyRewriteUseDistinctSourcesAndOptOutDropsPending() {
        TouchSession session = new TouchSession(new Random(17) {
            @Override public float nextFloat() { return 0; }
        });
        for (int i=0;i<6;i++) session.touch(app,EN,false,0,0,.5f,.5f);
        assertEquals(0,TouchHistory.size(app));
        session.touch(app,EN,false,1,1,1.04f,.52f);
        assertEquals(TouchHistory.Source.NORMAL,TouchHistory.snapshot(app,EN,false).points.get(0).source);
        session.touch(app,EN,false,TouchGeometry.DELETE,TouchGeometry.DELETE,9,2.5f);
        session.touch(app,EN,false,0,0,.4f,.5f);
        List<TouchHistory.Point> observed=TouchHistory.snapshot(app,EN,false).points;
        TouchHistory.Point corrected=observed.get(observed.size()-1);
        assertEquals(TouchHistory.Source.CORRECTION,corrected.source);
        assertEquals(0,corrected.intended); assertEquals(1,corrected.actual);
        TouchLearning.setEnabled(app,false);
        TouchLearning.setEnabled(app,true);
        int before=TouchHistory.size(app);
        session.touch(app,EN,false,0,0,.4f,.5f);
        assertEquals(before,TouchHistory.size(app));
    }

    @Test public void mapMatchesAllPhysicalRowsAndControls() {
        for (int k=0;k<TouchGeometry.COUNT;k++) {
            RectF r=TouchGeometry.bounds(k);
            assertEquals(k,TouchGeometry.nominal(r.centerX(),r.centerY()));
            assertEquals(k,TouchHistory.pickCurrent(app,KO,false,r.centerX(),r.centerY()));
        }
        assertEquals(TouchGeometry.SPACE,TouchGeometry.index(KO,"@space"));
        assertEquals(0,TouchGeometry.index(EN,"Q"));
        assertEquals(0,TouchGeometry.index(KO,"ㅃ"));
        assertEquals(-1,TouchGeometry.index(EditorPolicy.Page.EMOJI,"a"));
    }

    @Test public void mappedNormalKeyIsNotAnInferredErrorAndShortWordsSettleExactlyOnce() {
        TouchSession session = new TouchSession(new Random() {
            @Override public float nextFloat() { return 0; }
        });
        session.touch(app, EN, false, 0, 1, 1.07f, .53f);
        assertEquals(0,TouchHistory.size(app));
        session.touch(app, EN, false, TouchGeometry.SPACE, TouchGeometry.SPACE, 5, 3.5f);
        List<TouchHistory.Point> word = TouchHistory.snapshot(app,EN,false).points;
        assertEquals(1,word.size());
        assertEquals(1,word.get(0).intended);
        assertEquals(1,word.get(0).actual);
        assertEquals(TouchHistory.Source.NORMAL,word.get(0).source);
        session.touch(app,EN,false,3,3,3.5f,.5f);
        session.finish(app);
        assertEquals(3,TouchHistory.size(app));
        session.finish(app);
        assertEquals(3,TouchHistory.size(app));
        session.touch(app,EN,false,3,3,3.5f,.5f);
        TouchHistory.clearPoints(app,null);
        session.finish(app);
        assertEquals(0,TouchHistory.size(app));
        session.touch(app,EN,false,3,3,3.5f,.5f);
        TouchLearning.setEnabled(app,false);
        session.finish(app);
        assertEquals(0,TouchHistory.size(app));
    }

    @Test public void correctingARemappedLetterExplainsWhichOutputTheUserDeleted() {
        TouchSession session = new TouchSession();
        session.touch(app, EN, false, 0, 1, 1.05f, .5f); // Physical w produced q after calibration.
        session.touch(app, EN, false, TouchGeometry.DELETE, TouchGeometry.DELETE, 9.2f, 2.5f);
        session.touch(app, EN, false, 1, 1, 1.5f, .5f); // Retyped w.
        List<TouchHistory.Point> points = TouchHistory.snapshot(app, EN, false).points;
        TouchHistory.Point last = points.get(points.size()-1);
        assertEquals(TouchHistory.Source.CORRECTION, last.source);
        assertEquals(1,last.intended);
        assertEquals(0,last.actual);
    }

    @Test public void equallyFrequentConfirmedCorrectionsOutweighNormalTapsLikeGuidedTraining() {
        for (int i=0;i<20;i++) {
            add(0,0,.15f,.5f,TouchHistory.Source.NORMAL);
            add(0,1,.85f,.5f,TouchHistory.Source.CORRECTION);
        }
        float fromCorrections = TouchHistory.snapshot(app,EN,false).params(CLEAN,0)[0];
        assertTrue(fromCorrections > .15f);
        TouchHistory.clearPoints(app,null);
        for (int i=0;i<20;i++) {
            add(0,0,.15f,.5f,TouchHistory.Source.NORMAL);
            add(0,1,.85f,.5f,TouchHistory.Source.PRACTICE);
        }
        assertEquals(fromCorrections, TouchHistory.snapshot(app,EN,false).params(CLEAN,0)[0],.0001f);
    }
    private void add(int intended,int actual,float x,float y,TouchHistory.Source source) {
        assertTrue(TouchHistory.record(app,EN,false,intended,actual,x,y,source));
    }
}
