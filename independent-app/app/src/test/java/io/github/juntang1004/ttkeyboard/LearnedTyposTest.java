package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LearnedTyposTest {
    private Context context;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        LearnedTypos.prefs(context).edit().clear().commit();
        TypingOptions.rulePrefs(context).edit().clear().commit();
    }

    @Test public void learnsNearNeighborPairsAndCountsRepeats() {
        assertTrue(LearnedTypos.observe(context, "됬", "됐", 10));
        assertTrue(LearnedTypos.observe(context, "됬", "됐", 20));
        assertTrue(LearnedTypos.observe(context, "웬지", "왠지", 30));
        assertTrue(LearnedTypos.observe(context, "고ㅓ", "과", 40));
        List<LearnedTypos.Candidate> byCount = LearnedTypos.list(context, LearnedTypos.Order.COUNT);
        assertEquals(3, byCount.size());
        assertEquals("됬", byCount.get(0).from);
        assertEquals(2, byCount.get(0).count);
        assertEquals(10, byCount.get(0).firstSeen);
        assertEquals(20, byCount.get(0).lastSeen);
        assertEquals("고ㅓ", LearnedTypos.list(context, LearnedTypos.Order.RECENT).get(0).from);
        assertEquals("고ㅓ", LearnedTypos.list(context, LearnedTypos.Order.ALPHABET).get(0).from);
    }

    @Test public void rejectsUnsafePairs() {
        assertFalse(LearnedTypos.observe(context, "ㅠㅠ", "ㅜㅜ"));
        assertFalse(LearnedTypos.observe(context, "아ㅠㅠ", "아ㅜㅜ"));
        assertFalse(LearnedTypos.observe(context, "됐", "됐"));
        assertFalse(LearnedTypos.observe(context, "안녕하세요", "사랑해요"));
        assertFalse(LearnedTypos.observe(context, "hello", "hallo"));
        assertFalse(LearnedTypos.observe(context, "가나다라마바사아자차카타파하", "가나다라마바사아자차카타파핫"));
        assertFalse(LearnedTypos.observe(context, "안 녕", "안녕"));
        assertEquals(0, LearnedTypos.count(context));
    }

    @Test public void toggleOffStopsLearning() {
        assertTrue(LearnedTypos.enabled(context));
        LearnedTypos.setEnabled(context, false);
        assertFalse(LearnedTypos.observe(context, "됬", "됐"));
        assertEquals(0, LearnedTypos.count(context));
    }

    @Test public void deleteBulkDeleteAndExclude() {
        LearnedTypos.observe(context, "됬", "됐");
        LearnedTypos.observe(context, "웬지", "왠지");
        LearnedTypos.observe(context, "몇일", "며칠");
        assertTrue(LearnedTypos.delete(context, "됬", "됐"));
        assertFalse(LearnedTypos.delete(context, "됬", "됐"));
        assertEquals(1, LearnedTypos.deleteMany(context, java.util.Collections.singletonList(new String[]{"웬지", "왠지"})));
        assertTrue(LearnedTypos.exclude(context, "몇일"));
        assertEquals(0, LearnedTypos.count(context));
        assertFalse(LearnedTypos.observe(context, "몇일", "며칠"));
        assertEquals(Arrays.asList("몇일"), LearnedTypos.excluded(context));
        assertTrue(LearnedTypos.include(context, "몇일"));
        assertTrue(LearnedTypos.observe(context, "몇일", "며칠"));
    }

    @Test public void registerAndPromoteUseTypingRules() {
        LearnedTypos.observe(context, "됬", "됐");
        assertTrue(LearnedTypos.register(context, "됬", "됐").ok());
        assertEquals("됐", TypingOptions.rules(context).get("됬"));
        assertEquals(0, LearnedTypos.count(context));
        for (int i = 0; i < 3; i++) LearnedTypos.observe(context, "웬지", "왠지");
        LearnedTypos.observe(context, "몇일", "며칠");
        assertEquals(1, LearnedTypos.promote(context, 3));
        assertEquals("왠지", TypingOptions.rules(context).get("웬지"));
        assertFalse(TypingOptions.rules(context).containsKey("몇일"));
        assertEquals(1, LearnedTypos.count(context));
    }

    @Test public void candidateStoreIsBounded() {
        for (int i = 0; i < 350; i++) {
            String from = String.valueOf((char) (0xac00 + 28 * i));
            String to = String.valueOf((char) (0xac00 + 28 * i + 1));
            assertTrue(LearnedTypos.observe(context, from, to, i));
        }
        assertEquals(LearnedTypos.MAX_CANDIDATES, LearnedTypos.count(context));
    }

    @Test public void trackerLearnsOnlyOwnTypedDeleteRetype() {
        LearnedTypos.Tracker t = new LearnedTypos.Tracker();
        assertNull(t.onWordEnd(context, "됐"));
        t.onDelete("됬", true);
        t.onDelete("되", true);
        String[] pair = t.onWordEnd(context, "됐");
        assertArrayEquals(new String[]{"됬", "됐"}, pair);
        assertEquals(1, LearnedTypos.count(context));
        assertNull(t.onWordEnd(context, "됐"));

        t.onDelete("웬지", false);
        assertNull(t.onWordEnd(context, "왠지"));

        t.onDelete("사과", true);
        t.onCursorJump();
        assertNull(t.onWordEnd(context, "사고"));

        t.setEligible(false);
        t.onDelete("몇일", true);
        t.setEligible(true);
        assertNull(t.onWordEnd(context, "며칠"));

        t.onDelete("안녕하세요", true);
        assertNull(t.onWordEnd(context, "사랑합니다"));
        t.onDelete("됬", true);
        assertNull(t.onWordEnd(context, "됬"));
        assertEquals(1, LearnedTypos.count(context));
    }

    @Test public void autoCorrectionStatsArePerMonth() {
        long dec = 1796000000000L; // Dec 2026 UTC
        long jan = dec + 40L * 86400000L;
        LearnedTypos.recordAutoCorrection(context, dec);
        LearnedTypos.recordAutoCorrection(context, dec + 1000);
        LearnedTypos.recordAutoCorrection(context, jan);
        assertEquals(3, LearnedTypos.autoCorrectionTotal(context));
        assertEquals(2, LearnedTypos.autoCorrectionsInMonth(context, dec));
        assertEquals(1, LearnedTypos.autoCorrectionsInMonth(context, jan));
        Map<String, Integer> months = LearnedTypos.monthlyStats(context);
        assertEquals(2, months.size());
        LearnedTypos.resetStats(context);
        assertEquals(0, LearnedTypos.autoCorrectionTotal(context));
    }

    @Test public void ignoredListAndUnignore() {
        assertTrue(LearnedTypos.ignore(context, "몇일"));
        assertEquals(Arrays.asList("몇일"), LearnedTypos.ignored(context));
        assertTrue(LearnedTypos.unignore(context, "몇일"));
        assertTrue(LearnedTypos.ignored(context).isEmpty());
    }

    @Test public void ruleUsageTracksTotalLast30AndLastDate() {
        long day = 86400000L;
        long t0 = 1796000000000L;
        LearnedTypos.recordAutoCorrection(context, "됬", t0);
        LearnedTypos.recordAutoCorrection(context, "됬", t0 + 2 * day);
        LearnedTypos.recordAutoCorrection(context, "웬지", t0 + 2 * day);
        long now = t0 + 40 * day;
        LearnedTypos.RuleUsage u = LearnedTypos.ruleUsage(context, "됬", now);
        assertEquals(2, u.total);
        assertEquals(0, u.last30);
        assertEquals(t0 + 2 * day, u.lastUsed);
        assertEquals(1, LearnedTypos.ruleUsage(context, "됬", t0 + 20 * day).last30 == 2 ? 1 : 0);
        assertEquals(0, LearnedTypos.ruleUsage(context, "없음", now).total);
        assertEquals("됬", LearnedTypos.ruleUsages(context, now).get(0).from);
        assertEquals(3, LearnedTypos.autoCorrectionTotal(context));
        LearnedTypos.forgetRuleUsage(context, "됬");
        assertEquals(0, LearnedTypos.ruleUsage(context, "됬", now).total);
    }

    @Test public void monthComparisonPerThousandWords() {
        long day = 86400000L;
        long dec = 1796000000000L + 5 * day;
        long nov = dec - 30 * day;
        for (int i = 0; i < 500; i++) LearnedTypos.recordCompletedWord(context, nov);
        for (int i = 0; i < 5; i++) LearnedTypos.recordAutoCorrection(context, "됬", nov);
        for (int i = 0; i < 250; i++) LearnedTypos.recordCompletedWord(context, dec);
        for (int i = 0; i < 1; i++) LearnedTypos.recordAutoCorrection(context, "됬", dec);
        LearnedTypos.MonthRate[] r = LearnedTypos.monthComparison(context, dec);
        assertEquals("2026-12", r[0].month);
        assertEquals("2026-11", r[1].month);
        assertEquals(4.0, r[0].per1000, 0.001);
        assertEquals(10.0, r[1].per1000, 0.001);
        assertEquals(500, r[1].words);
        assertEquals(750, LearnedTypos.completedWordsTotal(context));
    }

    private String[] track(String original, String fixed) {
        LearnedTypos.Tracker t = new LearnedTypos.Tracker();
        t.onDelete(original, true);
        return t.onWordEnd(context, fixed);
    }

    @Test public void trackerLearnsOnlyAdjacentKeySlips() {
        assertArrayEquals(new String[]{"자아", "자어"}, track("자아", "자어"));
        assertArrayEquals(new String[]{"다짐", "가짐"}, track("다짐", "가짐"));
        assertArrayEquals(new String[]{"고ㅓ", "과"}, track("고ㅓ", "과"));
        assertNotNull(track("됬", "됐"));
        assertNull(track("자이", "자오"));       // ㅣ and ㅗ are far apart
        assertNull(track("웬지", "왠지"));       // two keys changed: spelling rewrite
        assertNull(track("몇일", "며칠"));
        assertNull(track("사과", "사랑"));
        assertNull(track("자아", "자"));          // length change is not a slip
        assertEquals(4, LearnedTypos.count(context));
    }

    @Test public void curatedObserveStillAcceptsSpellingPairs() {
        assertTrue(LearnedTypos.observe(context, "자이", "자오"));
        assertNull(LearnedTypos.vetTouch("자이", "자오"));
        assertNotNull(LearnedTypos.vetTouch("자아", "자어"));
    }

    @Test public void optOutNoticeShownOnce() {
        assertTrue(LearnedTypos.noticePending(context));
        LearnedTypos.markNoticeShown(context);
        assertFalse(LearnedTypos.noticePending(context));
    }
}
