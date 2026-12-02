package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KoreanLexiconTest {
    private static InputStream asset(String name) throws IOException {
        return RuntimeEnvironment.getApplication().getAssets().open(name);
    }

    private static String wordTable() throws IOException {
        try (InputStream input = asset("korean_words.tsv")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test public void fastLookupFindsEveryBundledEntryExactly() throws IOException {
        String table = wordTable();
        String[] rows = table.split("\n");
        assertEquals(20_502, rows.length);
        String previous = "";
        for (String row : rows) {
            String word = row.substring(0, row.indexOf('\t'));
            assertTrue("table is sorted at " + word, previous.compareTo(word) < 0);
            assertTrue(word, KoreanLexicon.inBundledTable(table, word));
            previous = word;
        }
        for (String missing : new String[]{"", "ㄱ", "학교학교학교", "힘이다다", "힣"}) {
            assertFalse(missing, KoreanLexicon.inBundledTable(table, missing));
        }
    }

    @Test public void exactLookupHandlesFirstLastAndMissingFinalNewline() {
        for (String table : new String[]{"가\t2\n가나\t10\n하\t3", "가\t2\n가나\t10\n하\t3\n"}) {
            assertTrue(KoreanLexicon.inBundledTable(table, "가"));
            assertTrue(KoreanLexicon.inBundledTable(table, "가나"));
            assertTrue(KoreanLexicon.inBundledTable(table, "하"));
            assertFalse(KoreanLexicon.inBundledTable(table, "가나다"));
            assertFalse(KoreanLexicon.inBundledTable(table, "나"));
            assertFalse(KoreanLexicon.inBundledTable(table, "힣"));
        }
    }

    @Test public void bothCorrectionsHaveDictionaryEvidenceWithoutBuildingWeightedLexicon() throws IOException {
        String table = wordTable();
        assertTrue(KoreanLexicon.inBundledTable(table, "국"));
        assertTrue(KoreanLexicon.inBundledTable(table, "가"));
        assertTrue(KoreanLexicon.inBundledTable(table, "학교"));
        assertFalse(KoreanLexicon.inBundledTable(table, "구규가"));
        assertFalse(KoreanLexicon.inBundledTable(table, "하규교"));
    }

    @Test public void bundledLanguageModelRetainsDorokScoresForBothCorrections() throws IOException {
        try (InputStream input = asset("typo_lm.bin")) {
            DorokTypo.readLm(input);
        }
        // Reference values from the bundled TLM1 counts and the DOROK 4.3.1 bigram formula.
        assertEquals(-22.6838736449779, DorokTypo.score("구규가"), 1e-8);
        assertEquals(-12.368682694469019, DorokTypo.score("국 가"), 1e-8);
        assertEquals(-25.128261402372473, DorokTypo.score("하규교"), 1e-8);
        assertEquals(-8.351304735203344, DorokTypo.score("학교"), 1e-8);
    }
}
