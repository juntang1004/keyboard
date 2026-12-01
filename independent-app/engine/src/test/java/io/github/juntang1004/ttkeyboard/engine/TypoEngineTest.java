package io.github.juntang1004.ttkeyboard.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.Test;

public class TypoEngineTest {
    /** A small corpus-like list: frequent function words, common stems and inflected forms. */
    private static final String TSV = "word\tcount\n"
            + "나는\t52000\n학교에\t9000\n학교\t21000\n갔다\t15000\n앞으로\t12000\n오늘\t30000\n"
            + "안됐어\t1500\n친구\t18000\n친구가\t7000\n좋아\t16000\nㅠㅠ\t9000\nㅋㅋ\t20000\n"
            + "우리\t40000\n집에\t11000\n가요\t8000\n사람\t26000\n사람이\t14000\n많이\t19000\n먹었다\t5000\n"
            + "밥을\t6000\n그리고\t33000\n하지만\t21000\n정말\t28000\n그냥\t25000\n이제\t24000\n같이\t13000\n"
            + "추천\t6000\n해줘\t4000\n주세요\t12000\n어디\t9000\n있어\t17000\n없어\t12000\n그래서\t20000\n"
            + "아\t3000\n수\t30000\n있다\t27000\n것\t60000\n이\t80000\n가\t50000\n를\t3000\n에\t4000\n"
            + "공부\t8000\n공부를\t5000\n했다\t16000\n내일\t14000\n만나\t3000\n만나요\t2500\n시간\t22000\n";

    private static Lexicon lexicon() {
        try {
            return Lexicon.read(new StringReader(TSV));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private final TypoEngine engine = new TypoEngine(lexicon());

    private static Map<Integer, String> alt(Object... pairs) {
        Map<Integer, String> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((Integer) pairs[i], (String) pairs[i + 1]);
        return map;
    }

    /** Index of the n-th occurrence (0-based) of a key in the keystrokes. */
    private static int at(String keys, char key, int nth) {
        int index = -1;
        for (int i = 0; i <= nth; i++) index = keys.indexOf(key, index + 1);
        assertTrue(index >= 0);
        return index;
    }

    private static TypoEngine.Candidate touch(List<TypoEngine.Candidate> candidates) {
        for (TypoEngine.Candidate c : candidates) if (c.source != TypoEngine.Source.RULE) return c;
        return null;
    }

    // --- touch corrections -------------------------------------------------------------------------------------

    @Test
    public void jamoHitInsteadOfSpaceIsSplitAutomatically() {
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ";
        assertEquals("나는ㅊ학교에 갔다 ", TypoEngine.compose(keys));
        List<TypoEngine.Candidate> result = engine.analyze(keys, alt(at(keys, 'ㅊ', 0), " "), null);
        TypoEngine.Candidate c = result.get(0);
        assertEquals("나는ㅊ학교에", c.original);
        assertEquals("나는 학교에", c.replacement);
        assertEquals(0, c.start);
        assertTrue(c.toString(), c.automaticEligible);
        assertEquals(TypoEngine.Source.TOUCH, c.source);
        assertEquals("나는 학교에 갔다 ", TypoEngine.compose(c.keystrokes));
    }

    @Test
    public void vowelHitInsteadOfSpaceIsSplit() {
        String keys = "ㅊㅣㄴㄱㅜㄱㅏㅠㅈㅓㅇㅁㅏㄹ ㅈㅗㅎㅇㅏ ";
        assertEquals("친구가ㅠ정말 좋아 ", TypoEngine.compose(keys));
        TypoEngine.Candidate c = engine.analyze(keys, alt(at(keys, 'ㅠ', 0), " "), null).get(0);
        assertEquals("친구가 정말", c.replacement);
        assertTrue(c.toString(), c.automaticEligible);
    }

    @Test
    public void spaceHitInsteadOfJamoIsMerged() {
        String keys = "ㅇㅏ ㅇㅡㄹㅗ ㄱㅏㅆㄷㅏ ";
        assertEquals("아 으로 갔다 ", TypoEngine.compose(keys));
        TypoEngine.Candidate c = engine.analyze(keys, alt(2, "ㅍ"), null).get(0);
        assertEquals("아 으로", c.original);
        assertEquals("앞으로", c.replacement);
        assertTrue(c.toString(), c.automaticEligible);
    }

    @Test
    public void twoSwappedBoundariesAreFixedTogether() {
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔㅍㄱㅏㅆㄷㅏ ";
        List<TypoEngine.Candidate> result =
                engine.analyze(keys, alt(at(keys, 'ㅊ', 0), " ", at(keys, 'ㅍ', 0), " "), null);
        TypoEngine.Candidate c = result.get(0);
        assertEquals("나는 학교에 갔다", c.replacement);
        assertTrue(c.toString(), c.automaticEligible);
    }

    @Test
    public void correctTextIsNeverChangedEvenWithEveryKeyFlagged() {
        String[] sentences = {"ㄴㅏㄴㅡㄴ ㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ", "ㅊㅜㅊㅓㄴ ㅎㅐㅈㅜㅓ ", "ㅇㅏㅍㅇㅡㄹㅗ ㅈㅓㅇㅁㅏㄹ ",
                "ㅊㅣㄴㄱㅜㄱㅏ ㅁㅏㄶㅇㅣ ㅁㅓㄱㅇㅓㅆㄷㅏ ", "ㅇㅜㄹㅣ ㅈㅣㅂㅇㅔ ㄱㅏㅇㅛ "};
        for (String keys : sentences) {
            Map<Integer, String> alts = new HashMap<>();
            for (int i = 0; i < keys.length(); i++) {
                char k = keys.charAt(i);
                if (k == ' ') alts.put(i, "ㅠ");
                else if ("ㅊㅍㅠㅜ".indexOf(k) >= 0) alts.put(i, " ");
            }
            List<TypoEngine.Candidate> result = engine.analyze(keys, alts, null);
            assertTrue(keys + " -> " + result, result.isEmpty());
        }
    }

    @Test
    public void knownWordsAreProtectedFromAutomaticChange() {
        // "아" and "가" are both common words, so "아 가" might be intended; at most a suggestion.
        String keys = "ㅇㅏ ㄱㅏ ";
        for (TypoEngine.Candidate c : engine.analyze(keys, alt(2, "ㅍ"), null)) assertFalse(c.toString(), c.automaticEligible);
    }

    @Test
    public void emoticonJamoIsNotAutomaticallyRewritten() {
        String keys = "ㅈㅗㅎㅇㅏ ㅠㅠ ";
        for (TypoEngine.Candidate c : engine.analyze(keys, alt(6, " ", 7, " "), null)) {
            assertFalse(c.toString(), c.automaticEligible);
        }
    }

    @Test
    public void unknownReplacementWordIsOnlySuggested() {
        // The split is clearly better, but "철수" is not in the lexicon: weak support for automatic change.
        String keys = "ㄴㅏㄴㅡㄴㅊㅊㅓㄹㅅㅜ ";
        assertEquals("나는ㅊ철수 ", TypoEngine.compose(keys));
        TypoEngine.Candidate c = touch(engine.analyze(keys, alt(5, " "), null));
        assertNotNull(c);
        assertEquals("나는 철수", c.replacement);
        assertFalse(c.toString(), c.automaticEligible);
    }

    @Test
    public void wordStillBeingTypedIsOnlySuggested() {
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ";
        TypoEngine.Candidate c = touch(engine.analyze(keys, alt(5, " "), null));
        assertNotNull(c);
        assertEquals("나는 학교에", c.replacement);
        assertFalse(c.toString(), c.automaticEligible);
    }

    @Test
    public void thresholdsDecideBetweenSuggestionAndAutomatic() {
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ";
        Map<Integer, String> alts = alt(5, " ");
        TypoEngine.Candidate strong = engine.analyze(keys, alts, null).get(0);
        assertTrue(strong.automaticEligible);

        TypoEngine strict = new TypoEngine(lexicon(),
                new TypoEngine.Settings.Builder().autoMargin(strong.score + 1).build());
        TypoEngine.Candidate suggestion = strict.analyze(keys, alts, null).get(0);
        assertFalse(suggestion.automaticEligible);
        assertEquals(strong.replacement, suggestion.replacement);

        TypoEngine silent = new TypoEngine(lexicon(),
                new TypoEngine.Settings.Builder().suggestMargin(strong.score + 1).build());
        assertTrue(silent.analyze(keys, alts, null).isEmpty());
    }

    @Test
    public void emptyLexiconGivesNoTouchEvidence() {
        TypoEngine bare = new TypoEngine(Lexicon.EMPTY);
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ";
        for (TypoEngine.Candidate c : bare.analyze(keys, alt(5, " "), null)) assertFalse(c.automaticEligible);
    }

    @Test
    public void englishWithoutEnglishLexiconIsLeftAlone() {
        String keys = "i love you and more ";
        Map<Integer, String> alts = new HashMap<>();
        for (int i = 0; i < keys.length(); i++) {
            char k = keys.charAt(i);
            if (k == ' ') alts.put(i, "b");
            else if ("cvbnm".indexOf(k) >= 0) alts.put(i, " ");
        }
        assertTrue(engine.analyze(keys, alts, null).isEmpty());
    }

    @Test
    public void englishLexiconWorksTheSameWay() {
        TypoEngine english = new TypoEngine(Lexicon.of(Map.of("i", 900, "love", 300, "you", 800, "and", 1000,
                "more", 400, "the", 2000, "a", 1500, "to", 1200)));
        String keys = "i lovebyou ";
        TypoEngine.Candidate c = english.analyze(keys, alt(6, " "), null).get(0);
        assertEquals("love you", c.replacement);
        assertTrue(english.analyze("i love you ", alt(6, "b"), null).isEmpty());
    }

    @Test
    public void flagsOutsideTheWindowAreIgnored() {
        TypoEngine small = new TypoEngine(lexicon(), new TypoEngine.Settings.Builder().maxWindow(10).build());
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ㅇㅗㄴㅡㄹ ";
        assertTrue(small.analyze(keys, alt(5, " "), null).isEmpty());
        assertFalse(engine.analyze(keys, alt(5, " "), null).isEmpty());
    }

    @Test
    public void startIsRelativeToTheWholeComposedText() {
        String keys = "ㅇㅗㄴㅡㄹ ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ";
        TypoEngine.Candidate c = engine.analyze(keys, alt(at(keys, 'ㅊ', 0), " "), null).get(0);
        String text = TypoEngine.compose(keys);
        assertEquals(c.original, text.substring(c.start, c.start + c.original.length()));
        assertEquals("오늘 나는 학교에 ", text.substring(0, c.start) + c.replacement
                + text.substring(c.start + c.original.length()));
    }

    @Test
    public void ignoresMalformedAlternatives() {
        String keys = "ㄴㅏㄴㅡㄴ ";
        Map<Integer, String> alts = alt(99, " ", -1, " ", 0, "ㄴ", 1, "");
        alts.put(2, null);
        assertTrue(engine.analyze(keys, alts, null).isEmpty());
        assertTrue(engine.analyze("", alts, null).isEmpty());
        assertTrue(engine.analyze(keys, null, null).isEmpty());
    }

    // --- user rules ----------------------------------------------------------------------------------------------

    private static TreeMap<String, String> rules(String... pairs) {
        TreeMap<String, String> map = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
        return map;
    }

    private String applyRules(String keys, Map<String, String> rules) {
        List<TypoEngine.Candidate> result = engine.analyze(keys, null, rules);
        if (result.isEmpty()) return TypoEngine.compose(keys);
        TypoEngine.Candidate c = result.get(0);
        assertEquals(TypoEngine.Source.RULE, c.source);
        assertTrue(c.automaticEligible);
        String text = TypoEngine.compose(keys);
        return text.substring(0, c.start) + c.replacement + text.substring(c.start + c.original.length());
    }

    @Test
    public void koreanRuleMatchesInsideWord() {
        assertEquals("안됐어 ", applyRules("ㅇㅏㄴㄷㅗㅣㅆㅇㅓ ", rules("됬", "됐")));
    }

    @Test
    public void severalLongestNonCascadingMatches() {
        Map<String, String> r = rules("됬", "됐", "됬다", "됐다", "a", "b", "b", "c", "ㅇㅋ", "오케이");
        assertEquals("됐다 안됐어 b c ", applyRules("ㄷㅗㅣㅆㄷㅏ ㅇㅏㄴㄷㅗㅣㅆㅇㅓ a b ", r));
        // Longest wins: the "됬다" rule would give the same text here, so check with distinct outputs.
        assertEquals("X ", applyRules("ㅎㅏㅅㅔ ", rules("하", "Y", "하세", "X")));
        assertEquals("Y가 ", applyRules("ㅎㅏㄱㅏ ", rules("하", "Y", "하세", "X")));
    }

    @Test
    public void latinRulesNeedWordBoundaries() {
        Map<String, String> r = rules("teh", "the", "ㄱㅅ", "감사");
        assertEquals("the tehran (the) ", applyRules("teh tehran (teh) ", r));
    }

    @Test
    public void jamoOnlyRulesNeverApply() {
        assertEquals("ㄱㅅ ㅋㅋ ", applyRules("ㄱㅅ ㅋㅋ ", rules("ㄱㅅ", "감사", "ㅋㅋ", "ㅎㅎ")));
    }

    @Test
    public void rulesWaitForTheWordBoundary() {
        assertEquals("안됬어", applyRules("ㅇㅏㄴㄷㅗㅣㅆㅇㅓ", rules("됬", "됐")));
        assertEquals("안됐어 오늘", applyRules("ㅇㅏㄴㄷㅗㅣㅆㅇㅓ ㅇㅗㄴㅡㄹ", rules("됬", "됐")));
    }

    @Test
    public void rulesCombineWithTouchCorrection() {
        String keys = "ㅇㅏㄴㄷㅗㅣㅆㅇㅓㅊㅇㅗㄴㅡㄹ ";
        assertEquals("안됬엋오늘 ", TypoEngine.compose(keys));
        TreeMap<String, String> r = rules("됬", "됐");
        List<TypoEngine.Candidate> result = engine.analyze(keys, alt(at(keys, 'ㅊ', 0), " "), r);
        TypoEngine.Candidate c = result.get(0);
        assertEquals(TypoEngine.Source.TOUCH_AND_RULE, c.source);
        assertEquals("안됬엋오늘", c.original);
        assertEquals("안됐어 오늘", c.replacement);
        assertTrue(c.toString(), c.automaticEligible);
    }

    @Test
    public void ruleChangesAreSeenWhenTheSameMapIsMutated() {
        TreeMap<String, String> r = rules("됬", "됐");
        String keys = "ㄷㅗㅣㅆㄷㅏ ";
        assertEquals("됐다 ", applyRules(keys, r));
        r.put("됬", "됏");
        assertEquals("됏다 ", applyRules(keys, r));
        r.clear();
        assertEquals("됬다 ", applyRules(keys, r));
    }

    // --- lexicon ---------------------------------------------------------------------------------------------------

    @Test
    public void lexiconParsingIsTolerant() throws IOException {
        Lexicon lex = Lexicon.read(new StringReader(
                "word\tcount\n\n학교\t10\n학교\t2.5\nbad line\nApple\t3\nzero\t0\nneg\t-4\nnan\tNaN\n 공백 \t7\textra\n"));
        assertEquals(12.5, lex.count("학교"), 1e-9);
        assertEquals(3, lex.count("apple"), 1e-9);
        assertEquals(3, lex.count("APPLE"), 1e-9);
        assertEquals(7, lex.count("공백"), 1e-9);
        assertEquals(0, lex.count("zero"), 0);
        assertEquals(0, lex.count("neg"), 0);
        assertEquals(0, lex.count("nan"), 0);
        assertEquals(3, lex.size());
        assertEquals(0, Lexicon.EMPTY.count("학교"), 0);
        assertEquals(Collections.emptyList(), new TypoEngine((Lexicon) null).analyze("ㄱ", null, null));
    }

    @Test
    public void manyFlagsStayFast() {
        StringBuilder keys = new StringBuilder();
        for (int i = 0; i < 40; i++) keys.append("ㄴㅏㄴㅡㄴ ㅎㅏㄱㄱㅛㅇㅔ ");
        Map<Integer, String> alts = new HashMap<>();
        for (int i = 0; i < keys.length(); i++) alts.put(i, keys.charAt(i) == ' ' ? "ㅊ" : " ");
        long start = System.nanoTime();
        for (int i = 0; i < 200; i++) engine.analyze(keys.toString(), alts, rules("됬", "됐"));
        long perCallMicros = (System.nanoTime() - start) / 200 / 1000;
        assertTrue("per call " + perCallMicros + "us", perCallMicros < 20_000);
    }

    @Test
    public void frequencyMapConstructorAndSuggest() {
        Map<String, Integer> freq = new HashMap<>();
        freq.put("밥", 10);
        freq.put("먹자", 4);
        freq.put("나는", 40);
        freq.put("학교에", 9);
        freq.put("갔다", 12);
        freq.put(null, 3);
        freq.put("bad", null);
        TypoEngine small = new TypoEngine(freq);
        String keys = "ㄴㅏㄴㅡㄴㅊㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ";
        TypoEngine.Candidate c = small.suggest(keys, alt(5, " "), null);
        assertNotNull(c);
        assertEquals("나는 학교에", c.replacement);
        assertTrue(c.toString(), c.automaticEligible);
        assertEquals(null, small.suggest("ㅂㅏㅂ ㅁㅓㄱㅈㅏ ", alt(3, "ㅊ"), null));
        assertEquals(null, new TypoEngine((Map<String, Integer>) null).suggest(keys, null, null));
    }
}
