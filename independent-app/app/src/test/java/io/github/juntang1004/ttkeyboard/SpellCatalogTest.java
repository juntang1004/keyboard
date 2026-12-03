package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.Test;

/** Pure JVM tests of catalog parsing and matching, including the bundled {@code assets/spell.tsv}. */
public class SpellCatalogTest {
    private static final Predicate<String> ALL = id -> true;

    private static SpellCatalog bundled() throws IOException {
        Path path = Paths.get("src", "main", "assets", SpellBook.ASSET);
        if (!Files.isRegularFile(path)) path = Paths.get("app", "src", "main", "assets", SpellBook.ASSET);
        assumeTrue("bundled spell.tsv not found", Files.isRegularFile(path));
        try (InputStream in = Files.newInputStream(path)) {
            return SpellCatalog.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private static SpellCatalog of(String tsv) {
        try {
            return SpellCatalog.parse(new StringReader(tsv));
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String fix(SpellCatalog catalog, String word) {
        SpellCatalog.Result r = catalog.match(word, ALL);
        return r == null ? null : r.replacement;
    }

    // --- bundled catalog ---------------------------------------------------------------------------------------

    @Test
    public void bundledCatalogHasEveryRuleWithUniqueIds() throws IOException {
        SpellCatalog catalog = bundled();
        assertEquals(429, catalog.rules().size());
        Set<String> ids = new HashSet<>();
        for (SpellCatalog.Rule rule : catalog.rules()) {
            assertTrue(rule.id, ids.add(rule.id));
            assertTrue(rule.id, SpellCatalog.MODES.indexOf(rule.mode) >= 0);
            assertEquals(rule.wrongs.size(), rule.rights.size());
            assertTrue(rule.id, !rule.display.isEmpty() && !rule.category.isEmpty());
        }
    }

    @Test
    public void spacingCatalogMatchesCompleteFormsAndLeavesComparativeEndings() throws IOException {
        SpellCatalog catalog = bundled();
        assertEquals("할 수 있다", fix(catalog, "할수있다"));
        assertEquals("먹을 수 없어", fix(catalog, "먹을수없어"));
        assertEquals("갈 때", fix(catalog, "갈때"));
        assertEquals("할 것 같아요", fix(catalog, "할것같아요"));
        assertNull(fix(catalog, "할수록"));
        assertNull(fix(catalog, "먹을수록"));
        assertNull(fix(catalog, "외않된데"));
    }

    @Test
    public void loanwordsUseOneTargetAndPreferKoreanServiceTerms() throws IOException {
        SpellCatalog catalog = bundled();
        Set<String> targets = new HashSet<>();
        for (SpellCatalog.Rule rule : catalog.rules()) {
            if (!"외래어".equals(rule.category)) continue;
            String target = rule.rights.get(0);
            for (String right : rule.rights) assertEquals(target, right);
            targets.add(target);
        }
        assertEquals(123, targets.size());
        assertEquals("#해시태그", fix(catalog, "#헤시테그"));
        assertEquals("데스크탑으로", fix(catalog, "데스크톱으로"));
        assertEquals("랩탑을", fix(catalog, "랩톱을"));
        assertEquals("썸네일로", fix(catalog, "섬네일로"));
        assertEquals("포토샵에서", fix(catalog, "포토숍에서"));
        assertEquals("컨퍼런스에", fix(catalog, "콘퍼런스에"));
        assertNull(fix(catalog, "돈카츠"));
        assertNull(catalog.match("후라이팬", id -> !id.equals("외래어.프라이팬")));
        assertEquals("계란프라이", fix(catalog, "계란후라이"));
    }

    @Test
    public void everyBundledWrongFormIsCorrected() throws IOException {
        SpellCatalog catalog = bundled();
        List<String> failures = new ArrayList<>();
        for (SpellCatalog.Rule rule : catalog.rules()) {
            for (int i = 0; i < rule.wrongs.size(); i++) {
                String wrong = rule.wrongs.get(i), right = rule.rights.get(i);
                SpellCatalog.Result match = rule.mode == 'q' ? catalog.matchSentenceEnd(wrong, ALL) : catalog.match(wrong, ALL);
                if (match == null || !right.equals(match.replacement)) failures.add(rule.id + ": " + wrong);
            }
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    @Test
    public void bundledCorrectFormsAreLeftAlone() throws IOException {
        SpellCatalog catalog = bundled();
        List<String> failures = new ArrayList<>();
        for (SpellCatalog.Rule rule : catalog.rules()) {
            for (String right : rule.rights) {
                for (String word : right.split(" ")) {
                    String changed = fix(catalog, word);
                    if (changed != null) failures.add(rule.id + ": " + word + " -> " + changed);
                }
            }
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    @Test
    public void bundledModesBehaveAsDocumented() throws IOException {
        SpellCatalog catalog = bundled();
        // s: substring anywhere
        assertEquals("안됐다", fix(catalog, "안됬다"));
        assertEquals("인정됨", fix(catalog, "인정됌"));
        assertEquals("되던", fix(catalog, "돼던"));
        // e: word ending only
        assertEquals("안돼요", fix(catalog, "안되요"));
        assertNull(fix(catalog, "되요가"));
        assertEquals("했고요", fix(catalog, "했구요"));
        // p: word start, the rest of the word kept
        assertEquals("역할을", fix(catalog, "역활을"));
        assertNull(fix(catalog, "주역활"));
        // x: exact word only
        assertEquals("굳이", fix(catalog, "구지"));
        assertNull(fix(catalog, "구지는"));
        // w: whole word plus particles, allomorph follows the corrected stem
        assertEquals("만둣국이", fix(catalog, "만두국이"));
        assertEquals("로봇이", fix(catalog, "로보트가"));
        assertEquals("로봇을", fix(catalog, "로보트를"));
        assertEquals("로봇으로", fix(catalog, "로보트로"));
        assertEquals("설렘은", fix(catalog, "설레임은"));
        assertEquals("내 거는", fix(catalog, "내꺼는"));
        assertNull(fix(catalog, "로보트와같은"));
        // punctuation around the word is preserved
        assertEquals("\"됐다!\"", fix(catalog, "\"됬다!\""));
    }

    @Test public void sentenceEndingRulesMatchOnlyTheLongestCompleteEnding() throws IOException {
        SpellCatalog catalog = bundled();
        assertNull(fix(catalog, "안되"));
        assertEquals("하면 안 돼", catalog.matchSentenceEnd("그렇게 하면 안되", ALL).replacement);
        assertEquals("돼", catalog.matchSentenceEnd("이제 해도 되", ALL).replacement);
        assertNull(catalog.matchSentenceEnd("처리되", ALL));
        assertNull(catalog.matchSentenceEnd("안되면", ALL));
        assertNull(catalog.matchSentenceEnd("안되", id -> false));
    }

    @Test
    public void ordinaryWordsAreNotTouched() throws IOException {
        SpellCatalog catalog = bundled();
        for (String word : new String[] {"안녕하세요", "됐다", "돼요", "할게요", "웬일", "학교에", "감사합니다", "역할",
                "로봇", "가게", "메뉴", "되다", "되는", "되었다", "봬요", "금세", "재미있다", "hello", "", "!!"}) {
            assertNull(word, catalog.match(word, ALL));
        }
        assertNull(catalog.match(null, ALL));
    }

    @Test
    public void disabledRulesAreSkipped() throws IOException {
        SpellCatalog catalog = bundled();
        SpellCatalog.Result r = catalog.match("안됬다", ALL);
        assertNotNull(r);
        String id = r.ruleIds.get(0);
        assertNull(catalog.match("안됬다", rule -> !rule.equals(id)));
    }

    // --- matching semantics on a small catalog -----------------------------------------------------------------

    @Test
    public void parsingSkipsMalformedRowsAndDuplicates() {
        SpellCatalog c = of("﻿a\tA\ts\tab=cd\t일반\n"
                + "# comment\n\n"
                + "b\tB\tz\tx=y\t일반\n"          // unknown mode
                + "c\tC\ts\tnoequals\t일반\n"     // no pair
                + "a\tdup\ts\tzz=yy\t일반\n"      // duplicate id
                + "d\t\tx\t같=같|틀=맞\t\n"       // identity pair dropped, empty display/category
                + "short\trow\n");
        assertEquals(2, c.rules().size());
        SpellCatalog.Rule d = c.rules().get(1);
        assertEquals("틀 → 맞", d.display);
        assertEquals("", d.category);
        assertEquals(1, d.wrongs.size());
    }

    @Test
    public void severalLongestNonCascadingMatches() {
        SpellCatalog c = of("r1\t\ts\t가=나\t일반\nr2\t\ts\t나=다\t일반\nr3\t\ts\t가가=라\t일반\nr4\t\te\t요=유\t일반\n");
        SpellCatalog.Result r = c.match("가가나가요", ALL);
        assertEquals("라다나유", r.replacement);
        assertEquals(List.of("r3", "r2", "r1", "r4"), r.ruleIds);
    }

    @Test
    public void particleChainsAndAllomorphs() {
        assertTrue(SpellCatalog.particles("", 3));
        assertTrue(SpellCatalog.particles("에서는", 3));
        assertTrue(SpellCatalog.particles("까지도", 3));
        assertTrue(!SpellCatalog.particles("하다", 3));
        assertEquals("이", SpellCatalog.attach("책", "가"));
        assertEquals("가", SpellCatalog.attach("나무", "이"));
        assertEquals("로", SpellCatalog.attach("길", "으로"));
        assertEquals("으로", SpellCatalog.attach("책", "로"));
        assertEquals("예요", SpellCatalog.attach("나무", "이에요"));
        assertEquals("에서는", SpellCatalog.attach("책", "에서는"));
        assertEquals("은요", SpellCatalog.attach("책", "는요"));
    }
}
