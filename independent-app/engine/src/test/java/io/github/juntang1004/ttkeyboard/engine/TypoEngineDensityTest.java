package io.github.juntang1004.ttkeyboard.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.Test;

/**
 * Sparse, small-count lexicons (a few tens of thousands of entries, mostly hapaxes) like the bundled sentence-corpus
 * list. Here a single unknown token is not suspicious by itself, so suggestions rest on how much of the input known
 * words explain.
 */
public class TypoEngineDensityTest {
    private static final Path BUNDLED = Paths.get("..", "app", "src", "main", "assets", "korean_words.tsv");
    private static final String BOTTOM = "ㅊㅍㅠㅜ";

    /** Real words with sentence-corpus sized counts plus thousands of hapax fillers built from common syllables. */
    private static Lexicon sparseLexicon() {
        Map<String, Integer> map = new HashMap<>();
        String[] words = {"밥", "먹자", "나는", "학교에", "갔다", "우리", "같이", "먹었어요", "오늘", "내일", "수", "것을",
                "있어요", "좋아요", "친구", "집에", "가요", "물", "주세요", "책을", "읽어요", "그는", "그녀는", "왔다"};
        int[] counts = {10, 4, 120, 15, 30, 60, 20, 6, 45, 25, 80, 12, 70, 40, 35, 22, 9, 18, 50, 14, 7, 150, 110, 28};
        for (int i = 0; i < words.length; i++) map.put(words[i], counts[i]);
        String syllables = "가나다라마바사아자차카타파하고노도로모보소오조호구누두루무부수우주기니디리미비시이지는을를에서요";
        Random random = new Random(11);
        while (map.size() < 6000) {
            int len = 2 + random.nextInt(3);
            StringBuilder w = new StringBuilder();
            for (int k = 0; k < len; k++) w.append(syllables.charAt(random.nextInt(syllables.length())));
            map.putIfAbsent(w.toString(), 1 + (random.nextInt(4) == 0 ? 1 : 0));
        }
        return Lexicon.of(map);
    }

    private static void assertBabMeokja(TypoEngine engine) {
        for (String keys : new String[] {"ㅂㅏㅂㅜㅁㅓㄱㅈㅏ ", "ㅂㅏㅂㅜㅁㅓㄱㅈㅏ"}) {
            List<TypoEngine.Candidate> result = engine.analyze(keys, Map.of(3, " "), Map.of());
            assertEquals(keys, 1, result.size());
            TypoEngine.Candidate c = result.get(0);
            assertEquals("바부먹자", c.original);
            assertEquals("밥 먹자", c.replacement);
            assertTrue(c.toString(), c.score >= TypoEngine.Settings.DEFAULT.suggestMargin);
        }
        // The intended text with the same touch ambiguity is left alone.
        assertTrue(engine.analyze("ㅂㅏㅂ ㅁㅓㄱㅈㅏ ", Map.of(3, "ㅜ"), Map.of()).isEmpty());
        assertTrue(engine.analyze("ㅂㅏㅂ ㅁㅓㄱㅈㅏ ", Map.of(3, "ㅊ"), Map.of()).isEmpty());
    }

    @Test
    public void vowelForSpaceIsSuggestedInSparseLexicon() {
        assertBabMeokja(new TypoEngine(sparseLexicon()));
    }

    @Test
    public void sparseLexiconStillGuardsIntendedText() {
        TypoEngine engine = new TypoEngine(sparseLexicon());
        String[] sentences = {"ㅇㅜㄹㅣ ㄱㅏㅌㅇㅣ ㅁㅓㄱㅇㅓㅆㅇㅓㅇㅛ ", "ㄴㅏㄴㅡㄴ ㅎㅏㄱㄱㅛㅇㅔ ㄱㅏㅆㄷㅏ ",
                "ㅊㅣㄴㄱㅜ ㅈㅣㅂㅇㅔ ㄱㅏㅇㅛ ", "ㅁㅜㄹ ㅈㅜㅅㅔㅇㅛ "};
        for (String keys : sentences) {
            Map<Integer, String> alts = new HashMap<>();
            for (int i = 0; i < keys.length(); i++) {
                char k = keys.charAt(i);
                if (k == ' ') alts.put(i, "ㅜ");
                else if (BOTTOM.indexOf(k) >= 0) alts.put(i, " ");
            }
            List<TypoEngine.Candidate> result = engine.analyze(keys, alts, Map.of());
            assertTrue(keys + " -> " + result, result.isEmpty());
        }
    }

    // --- bundled dictionary (skipped when the app asset is not next to this module) --------------------------

    private static Lexicon bundled() throws IOException {
        assumeTrue("bundled dictionary not found", Files.isRegularFile(BUNDLED));
        try (InputStream in = Files.newInputStream(BUNDLED)) {
            return Lexicon.read(in);
        }
    }

    @Test
    public void bundledDictionarySuggestsBabMeokja() throws IOException {
        assertBabMeokja(new TypoEngine(bundled()));
    }

    @Test
    public void bundledDictionaryRecallAndFalsePositives() throws IOException {
        Lexicon lexicon = bundled();
        TypoEngine engine = new TypoEngine(lexicon);
        List<String> words = new ArrayList<>();
        for (String line : Files.readAllLines(BUNDLED)) {
            String[] parts = line.split("\t");
            if (parts.length == 2 && !parts[0].isEmpty() && parts[0].chars().allMatch(ch -> Lexicon.isSyllable((char) ch))) {
                words.add(parts[0]);
            }
        }
        assumeTrue(words.size() > 1000);
        Random random = new Random(7);
        int trials = 500, fixed = 0, wrongAuto = 0, falsePositives = 0;
        for (int t = 0; t < trials; t++) {
            String w1 = words.get(random.nextInt(words.size())), w2 = words.get(random.nextInt(words.size()));
            String good = keys(w1 + " " + w2 + " ");
            int space = keys(w1).length();
            String bad = good.substring(0, space) + BOTTOM.charAt(random.nextInt(4)) + good.substring(space + 1);
            TypoEngine.Candidate c = engine.suggest(bad, Map.of(space, " "), Map.of());
            if (c != null && c.keystrokes.equals(good)) fixed++;
            else if (c != null && c.automaticEligible) wrongAuto++;

            Map<Integer, String> alts = new HashMap<>();
            for (int i = 0; i < good.length(); i++) {
                char k = good.charAt(i);
                if (k == ' ') alts.put(i, String.valueOf(BOTTOM.charAt(random.nextInt(4))));
                else if (BOTTOM.indexOf(k) >= 0) alts.put(i, " ");
            }
            TypoEngine.Candidate fp = engine.suggest(good, alts, Map.of());
            if (fp != null) falsePositives++;
        }
        assertTrue("fixed " + fixed, fixed >= trials * 95 / 100);
        assertEquals(0, wrongAuto);
        assertTrue("false positives " + falsePositives, falsePositives <= trials / 100);
        assertNotNull(lexicon);
    }

    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String[] VOWELS = {"ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ", "ㅗㅐ", "ㅗㅣ", "ㅛ",
            "ㅜ", "ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ"};
    private static final String[] FINALS = {"", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ", "ㄹㅁ", "ㄹㅂ",
            "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ", "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"};

    /** Two-set keystrokes for composed text. */
    static String keys(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (!Lexicon.isSyllable(c)) {
                out.append(c);
                continue;
            }
            int index = c - 0xAC00;
            out.append(INITIALS.charAt(index / 588)).append(VOWELS[index % 588 / 28]).append(FINALS[index % 28]);
        }
        return out.toString();
    }
}
