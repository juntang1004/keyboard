package io.github.juntang1004.ttkeyboard;

import io.github.juntang1004.ttkeyboard.engine.HangulComposer;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;

/** Corrections whose source and replacement can be verified using the offline word table. */
final class SimpleKoreanCorrection {
    private static final String[][] PARTICLES = {{"은", "는"}, {"이", "가"}, {"을", "를"}};

    static String particle(String typed) {
        if (typed.length() < 2 || !syllables(typed)) return null;
        int last = typed.length() - 1;
        String noun = typed.substring(0, last);
        if (!KoreanLexicon.attested(noun) || KoreanLexicon.attested(typed)) return null;
        String written = typed.substring(last);
        boolean hasBatchim = (noun.charAt(last - 1) - '가') % 28 != 0;
        for (String[] pair : PARTICLES) {
            int correct = hasBatchim ? 0 : 1;
            if (written.equals(pair[1 - correct])) {
                String replacement = noun + pair[correct];
                return KoreanLexicon.attested(replacement) ? replacement : null;
            }
        }
        return null;
    }

    static String repeatedKey(String keys, String typed) {
        if (!BrokenWordCorrection.strayJamo(typed) || KoreanLexicon.attested(typed)) return null;
        String best = null;
        for (int i = 1; i < keys.length(); i++) {
            char key = keys.charAt(i);
            if (!HangulComposer.isJamo(key) || keys.charAt(i - 1) != key) continue;
            String candidate = TypoEngine.compose(keys.substring(0, i) + keys.substring(i + 1));
            if (!syllables(candidate) || !KoreanLexicon.attested(candidate)) continue;
            if (best != null && !best.equals(candidate)) return null;
            best = candidate;
        }
        return best;
    }

    static boolean coversRepeatedKey(String typed, String corrected) {
        if (!BrokenWordCorrection.strayJamo(typed)) return false;
        StringBuilder keys = new StringBuilder();
        for (char key : FixLearn.keys(typed)) keys.append(key);
        return corrected.equals(repeatedKey(keys.toString(), typed));
    }

    private static boolean syllables(String value) {
        return !value.isEmpty() && value.chars().allMatch(c -> c >= '가' && c <= '힣');
    }

    private SimpleKoreanCorrection() {}
}
