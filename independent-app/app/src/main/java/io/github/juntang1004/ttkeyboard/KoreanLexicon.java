package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.util.Log;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import io.github.juntang1004.ttkeyboard.engine.Lexicon;
import java.io.IOException;
import java.io.InputStream;

/** One immutable public dictionary per IME process. Key dispatch never waits for disk I/O. */
final class KoreanLexicon {
    private static volatile TypoEngine engine = new TypoEngine(Lexicon.EMPTY);
    private static volatile Lexicon counts = Lexicon.EMPTY;
    private static boolean started;

    static boolean attested(String word) { return counts.count(word) > 0; }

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
            try (InputStream stream = app.getAssets().open("korean_words.tsv")) {
                counts = Lexicon.read(stream);
                engine = new TypoEngine(counts);
            } catch (IOException ex) {
                Log.w("TTkeyboard", "Built-in Korean word counts could not be loaded");
            }
        }, "tt-keyboard-word-counts");
        loader.setDaemon(true);
        loader.start();
    }

    private KoreanLexicon() {}
}
