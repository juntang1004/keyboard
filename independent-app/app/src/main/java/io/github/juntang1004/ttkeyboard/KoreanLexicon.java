package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.util.Log;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import io.github.juntang1004.ttkeyboard.engine.Lexicon;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

/** One immutable public dictionary per IME process. Key dispatch never waits for disk I/O. */
final class KoreanLexicon {
    private static volatile TypoEngine engine = new TypoEngine(Lexicon.EMPTY);
    private static volatile Lexicon counts = Lexicon.EMPTY;
    private static volatile String loadingTable;
    private static boolean started;

    static boolean attested(String word) {
        String table = loadingTable;
        Lexicon available = counts;
        if (available != Lexicon.EMPTY || table == null) return available.count(word) > 0;
        return inBundledTable(table, word);
    }

    /** The shipped TSV is sorted by headword. Use its rows directly while the frequency
     * model computes character counts; both paths answer the same membership question. */
    static boolean inBundledTable(String table, String word) {
        int low = 0, high = table.length();
        while (low < high) {
            int middle = low + (high - low) / 2;
            int start = table.lastIndexOf('\n', middle - 1) + 1;
            int tab = table.indexOf('\t', start);
            if (tab < 0) return false;
            int order = word.compareTo(table.substring(start, tab));
            if (order == 0) return true;
            if (order < 0) {
                high = start;
            } else {
                int next = table.indexOf('\n', tab);
                if (next < 0) return false;
                low = next + 1;
            }
        }
        return false;
    }

    static TypoEngine current() { return engine; }

    static synchronized void preload(Context context) {
        if (started) return;
        started = true;
        Context app = context.getApplicationContext();
        Thread loader = new Thread(() -> {
            try (InputStream stream = app.getAssets().open("typo_lm.bin")) {
                DorokTypo.readLm(stream);
            } catch (IOException ex) {
                Log.w("TTkeyboard", "DOROK correction model could not be loaded", ex);
            }
            try (InputStreamReader reader = new InputStreamReader(app.getAssets().open("korean_words.tsv"),
                    StandardCharsets.UTF_8)) {
                StringBuilder content = new StringBuilder(128 * 1024);
                char[] chunk = new char[8192];
                int length;
                while ((length = reader.read(chunk)) != -1) content.append(chunk, 0, length);
                String table = content.toString();
                loadingTable = table;
                counts = Lexicon.read(new StringReader(table));
                engine = new TypoEngine(counts);
                loadingTable = null;
            } catch (IOException ex) {
                Log.w("TTkeyboard", "Built-in Korean word counts could not be loaded");
            }
        }, "tt-keyboard-word-counts");
        loader.setDaemon(true);
        loader.start();
    }

    private KoreanLexicon() {}
}
