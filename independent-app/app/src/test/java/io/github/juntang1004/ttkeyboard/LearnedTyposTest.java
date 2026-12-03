package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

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
        assertTrue(LearnedTypos.observe(context, "가록", "기록", 10));
        assertTrue(LearnedTypos.observe(context, "가록", "기록", 20));
        assertTrue(LearnedTypos.observe(context, "계석", "계속", 30));
        assertTrue(LearnedTypos.observe(context, "자아", "자어", 40));
        List<LearnedTypos.Candidate> byCount = LearnedTypos.list(context, LearnedTypos.Order.COUNT);
        assertEquals(3, byCount.size());
        assertEquals("가록", byCount.get(0).from);
        assertEquals(2, byCount.get(0).count);
        assertEquals(10, byCount.get(0).firstSeen);
        assertEquals(20, byCount.get(0).lastSeen);
        assertEquals("자아", LearnedTypos.list(context, LearnedTypos.Order.RECENT).get(0).from);
        assertEquals("가록", LearnedTypos.list(context, LearnedTypos.Order.ALPHABET).get(0).from);
    }

    @Test public void learnsSeparateChangesAndSkipsRegisteredAndAutomaticParts() {
        FixLearn.Result result = new FixLearn.Result();
        result.typo = "가록엔계석";
        result.right = "기록엔계속";
        LearnedTypos.recordRetype(context, result);
        assertEquals(2, LearnedTypos.pending(context).size());
        assertTrue(LearnedTypos.pending(context).stream().anyMatch(c -> c.from.equals("가록") && c.to.equals("기록")));
        assertTrue(LearnedTypos.pending(context).stream().anyMatch(c -> c.from.equals("계석") && c.to.equals("계속")));
        TypingOptions.addRule(context, "계석", "계속");
        result.typo = "교저우이것듀";
        result.right = "교정 이것도";
        LearnedTypos.recordRetype(context, result);
        assertEquals(2, LearnedTypos.pending(context).size());
        assertTrue(LearnedTypos.pending(context).stream().anyMatch(c -> c.from.equals("것듀") && c.to.equals("것도")));
        for (String[] pair : new String[][]{{"되요", "돼요"}, {"고ㅑ", "괘"}, {"계석", "계속"}}) {
            result.typo = pair[0];
            result.right = pair[1];
            LearnedTypos.recordRetype(context, result);
        }
        assertEquals(2, LearnedTypos.list(context, LearnedTypos.Order.COUNT).size());
        assertFalse(LearnedTypos.observe(context, "되요", "돼요"));
        assertEquals(2, LearnedTypos.pending(context).size());
        SpellBook.setActive(context, false);
        result.typo = "되요";
        result.right = "돼요";
        LearnedTypos.recordRetype(context, result);
        assertEquals(2, LearnedTypos.pending(context).size());
    }

    @Test public void upgradesOldWholeWordRecordsAndKeepsOnlyUncoveredChunks() throws Exception {
        org.json.JSONArray legacy = new org.json.JSONArray();
        for (String right : new String[]{"교정이것도", "교저우이것도"}) {
            legacy.put(new org.json.JSONObject().put("f", "교저우이것듀").put("t", right).put("n", 2));
        }
        LearnedTypos.prefs(context).edit().putString("items", legacy.toString()).commit();
        List<LearnedTypos.Candidate> pending = LearnedTypos.pending(context);
        assertEquals(1, pending.size());
        assertEquals("것듀", pending.get(0).from);
        assertEquals("것도", pending.get(0).to);
        assertEquals(2, pending.get(0).count);
        assertTrue(TypingOptions.addRule(context, "교저우이것듀", "교정이것도").ok());
        assertTrue(LearnedTypos.pending(context).isEmpty());
    }

    @Test public void retypingStoresTheLocalPairWithoutUnchangedWordsOrDanglingJamo() {
        FixLearn.Result result = new FixLearn.Result();
        result.typo = "맞춤버부자동고정";
        result.right = "맞춤버부자동교정";
        LearnedTypos.recordRetype(context, result);
        result.typo = "고정ㅇ";
        result.right = "교정ㅇ";
        LearnedTypos.recordRetype(context, result);
        List<LearnedTypos.Candidate> pairs = LearnedTypos.pending(context);
        assertEquals(1, pairs.size());
        assertEquals("고정", pairs.get(0).from);
        assertEquals("교정", pairs.get(0).to);
        assertEquals(2, pairs.get(0).count);
    }

    @Test public void oldLongAndUnfinishedCandidatesMergeWithoutInflatingTheirCounts() throws Exception {
        org.json.JSONArray old = new org.json.JSONArray();
        old.put(new org.json.JSONObject().put("f", "고정ㅇ").put("t", "교정ㅇ").put("n", 1).put("a", 10).put("b", 20));
        old.put(new org.json.JSONObject().put("f", "맞춤버부자동고정").put("t", "맞춤버부자동교정")
                .put("n", 2).put("a", 15).put("b", 30));
        LearnedTypos.prefs(context).edit().putString("items", old.toString())
                .putBoolean("learned_parts_v1", true).commit();
        List<LearnedTypos.Candidate> pairs = LearnedTypos.pending(context);
        assertEquals(1, pairs.size());
        assertEquals("고정", pairs.get(0).from);
        assertEquals("교정", pairs.get(0).to);
        assertEquals(2, pairs.get(0).count);
        assertEquals(10, pairs.get(0).firstSeen);
        assertEquals(30, pairs.get(0).lastSeen);
        assertEquals(2, LearnedTypos.pending(context).get(0).count);
    }

    @Test public void aSpacingCandidateKeepsBothWordsForRegistration() {
        FixLearn.Result result = new FixLearn.Result();
        result.typo = "디자이누다시";
        result.right = "디자인 다시";
        LearnedTypos.recordRetype(context, result);
        List<LearnedTypos.Candidate> pairs = LearnedTypos.pending(context);
        assertEquals(1, pairs.size());
        assertEquals(result.typo, pairs.get(0).from);
        assertEquals(result.right, pairs.get(0).to);
        assertTrue(LearnedTypos.register(context, pairs.get(0).from, pairs.get(0).to).ok());
        assertEquals(result.right, CorrectionBatch.apply(result.typo, TypingOptions.rules(context)).text);
        assertEquals("이누다", CorrectionBatch.apply("이누다", TypingOptions.rules(context)).text);
    }

    @Test public void catalogAndBuiltInDuplicatesCannotBeCollectedOrRegistered() throws Exception {
        TypingOptions.addRule(context, "계석", "계속");
        for (String[] pair : new String[][]{
                {"우ㅏ", "위"}, {"우ㅏ", "워"}, {"고ㅑ", "괘"},
                {"할수있다", "할 수 있다"}, {"되요", "돼요"},
                {"규ㅏ", "과"}, {"계석", "계속"}}) {
            assertFalse(pair[0], LearnedTypos.observe(context, pair[0], pair[1]));
            assertEquals(pair[0], TypingOptions.Result.COVERED, LearnedTypos.register(context, pair[0], pair[1]));
        }
        org.json.JSONArray legacy = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("f", "우ㅏ").put("t", "위").put("n", 1));
        LearnedTypos.prefs(context).edit().putString("items", legacy.toString()).commit();
        assertTrue(LearnedTypos.pending(context).isEmpty());
        assertEquals(0, LearnedTypos.count(context));
        assertEquals(1, TypingOptions.ruleCount(context));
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
        assertFalse(LearnedTypos.observe(context, "가록", "기록"));
        assertEquals(0, LearnedTypos.count(context));
    }

    @Test public void deleteAndBulkDeleteAllowFutureCollection() {
        LearnedTypos.observe(context, "가록", "기록");
        LearnedTypos.observe(context, "계석", "계속");
        LearnedTypos.observe(context, "자아", "자어");
        assertTrue(LearnedTypos.delete(context, "가록", "기록"));
        assertFalse(LearnedTypos.delete(context, "가록", "기록"));
        assertEquals(1, LearnedTypos.deleteMany(context, java.util.Collections.singletonList(new String[]{"계석", "계속"})));
        assertTrue(LearnedTypos.delete(context, "자아", "자어"));
        assertEquals(0, LearnedTypos.count(context));
        assertTrue(LearnedTypos.observe(context, "자아", "자어"));
    }

    @Test public void registerAndPromoteUseTypingRules() {
        LearnedTypos.observe(context, "가록", "기록");
        assertTrue(LearnedTypos.register(context, "가록", "기록").ok());
        assertEquals("기록", TypingOptions.rules(context).get("가록"));
        assertEquals(0, LearnedTypos.count(context));
        for (int i = 0; i < 3; i++) LearnedTypos.observe(context, "계석", "계속");
        LearnedTypos.observe(context, "자아", "자어");
        assertEquals(1, LearnedTypos.promote(context, 3));
        assertEquals("계속", TypingOptions.rules(context).get("계석"));
        assertFalse(TypingOptions.rules(context).containsKey("자아"));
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
        assertNull(t.onWordEnd(context, "자어"));
        t.onDelete("자아", true);
        t.onDelete("자", true);
        String[] pair = t.onWordEnd(context, "자어");
        assertArrayEquals(new String[]{"자아", "자어"}, pair);
        assertEquals(1, LearnedTypos.count(context));
        assertNull(t.onWordEnd(context, "자어"));

        t.onDelete("가록", false);
        assertNull(t.onWordEnd(context, "기록"));

        t.onDelete("사과", true);
        t.onCursorJump();
        assertNull(t.onWordEnd(context, "사고"));

        t.setEligible(false);
        t.onDelete("계석", true);
        t.setEligible(true);
        assertNull(t.onWordEnd(context, "계속"));

        t.onDelete("안녕하세요", true);
        assertNull(t.onWordEnd(context, "사랑합니다"));
        t.onDelete("자아", true);
        assertNull(t.onWordEnd(context, "자아"));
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

    @Test public void oldIgnorePreferencesDoNotBlockNewCollection() {
        LearnedTypos.prefs(context).edit()
                .putString("excluded", "[\"가록\"]")
                .putString("typo_ignored", "[\"자아\\t자어\"]").apply();
        assertEquals(0, LearnedTypos.count(context));
        assertTrue(LearnedTypos.observe(context, "가록", "기록"));
        assertTrue(LearnedTypos.observe(context, "자아", "자어"));
        assertEquals(2, LearnedTypos.count(context));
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
        assertNull(track("고ㅓ", "과"));
        assertNull(track("됬", "됐"));
        assertNull(track("자이", "자오"));       // ㅣ and ㅗ are far apart
        assertNull(track("웬지", "왠지"));       // two keys changed: spelling rewrite
        assertNull(track("몇일", "며칠"));
        assertNull(track("사과", "사랑"));
        assertNull(track("자아", "자"));          // length change is not a slip
        assertEquals(2, LearnedTypos.count(context));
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
