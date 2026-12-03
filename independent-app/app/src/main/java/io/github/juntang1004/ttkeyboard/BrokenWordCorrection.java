package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import io.github.juntang1004.ttkeyboard.engine.HangulComposer;
import io.github.juntang1004.ttkeyboard.engine.TypoEngine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Re-composes a broken token after a single horizontal key substitution. */
final class BrokenWordCorrection {
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final double TOUCH_LEAD = .30;
    private static final double MIN_LANGUAGE_GAIN = 6;
    private static final double AUTO_LANGUAGE_GAIN = 10;
    private static final double LANGUAGE_LEAD = 5;

    record Result(String text, boolean automatic) {}
    private record Change(String text, int index, char intended, boolean vowel) {}
    private record Ranked(String text, double touch, boolean intendedSide, double language) {}

    static boolean covers(String typed) {
        return !changesForStoredWord(typed).isEmpty();
    }

    static boolean coversPair(String typed, String corrected) {
        return changesForStoredWord(typed).stream().anyMatch(change -> change.text.equals(corrected));
    }

    private static List<Change> changesForStoredWord(String typed) {
        if (!strayJamo(typed)) return Collections.emptyList();
        StringBuilder trace = new StringBuilder();
        for (char key : FixLearn.keys(typed)) trace.append(key);
        String keys = trace.toString();
        if (!TypoEngine.compose(keys).equals(typed)) return Collections.emptyList();
        return changes(keys, false, null);
    }

    static Result find(String keys, String typed, float[] touches, boolean[] shifted, Context context,
                       boolean landscape, boolean splitKeyboard) {
        if (!strayJamo(typed) || KoreanLexicon.attested(typed)) return null;
        List<Change> options = changes(keys, splitKeyboard, shifted);
        if (options.isEmpty()) return null;
        Map<String, Ranked> ranked = new LinkedHashMap<>();
        if (options.stream().allMatch(change -> change.text.equals(options.get(0).text))
                && options.stream().anyMatch(Change::vowel)) {
            return new Result(options.get(0).text, true);
        }

        boolean languageReady = DorokTypo.languageModelReady();
        double originalScore = languageReady ? DorokTypo.score(typed) : 0;
        for (Change change : options) {
            float x = touches[change.index];
            double touch = Double.NEGATIVE_INFINITY;
            boolean intendedSide = false;
            if (Float.isFinite(x)) {
                float from = center(keys.charAt(change.index), context, landscape, splitKeyboard);
                float to = center(change.intended, context, landscape, splitKeyboard);
                touch = (Math.abs(x - from) - Math.abs(x - to)) / TouchGeometry.geo().uw;
                intendedSide = (x - from) * (to - from) > 0;
            }
            double language = languageReady ? DorokTypo.score(change.text) - originalScore : 0;
            Ranked candidate = new Ranked(change.text, touch, intendedSide, language);
            Ranked prior = ranked.get(change.text);
            if (prior == null || candidate.touch > prior.touch) ranked.put(change.text, candidate);
        }
        List<Ranked> ordered = new ArrayList<>(ranked.values());
        ordered.sort(Comparator.comparingDouble(Ranked::language).reversed().thenComparing(Ranked::text));
        Ranked best = ordered.get(0);
        boolean clearLanguage = ordered.size() > 1
                && best.language - ordered.get(1).language >= LANGUAGE_LEAD;
        boolean hasFollowingSyllable = options.stream().allMatch(change -> change.index + 2 < keys.length());
        if (clearLanguage && hasFollowingSyllable && best.language >= AUTO_LANGUAGE_GAIN) {
            return new Result(best.text, true);
        }
        ordered.sort(Comparator.comparingDouble(Ranked::touch).reversed());
        Ranked closest = ordered.get(0);
        if (ordered.size() > 1 ? closest.touch - ordered.get(1).touch >= TOUCH_LEAD
                : closest.intendedSide && closest.language >= AUTO_LANGUAGE_GAIN) return new Result(closest.text, true);
        if (best.language < MIN_LANGUAGE_GAIN) return null;
        return new Result(best.text, best.language >= AUTO_LANGUAGE_GAIN && clearLanguage);
    }

    private static List<Change> changes(String keys, boolean split, boolean[] shifted) {
        char[] work = keys.toCharArray();
        List<Change> changes = new ArrayList<>();
        for (int i = 0; i < work.length; i++) {
            char pressed = work[i];
            boolean vowelPair = isVowel(pressed)
                    && (i > 0 && isVowel(work[i - 1]) || i + 1 < work.length && isVowel(work[i + 1]));
            if (i > 0 && work[i - 1] == pressed || i + 1 < work.length && work[i + 1] == pressed) continue;
            String candidates = alternatives(pressed, vowelPair, split, shifted != null && shifted[i]);
            for (int j = 0; j < candidates.length(); j++) {
                char intended = candidates.charAt(j);
                work[i] = intended;
                String result = TypoEngine.compose(new String(work));
                if (result.chars().allMatch(c -> c >= '가' && c <= '힣')) {
                    changes.add(new Change(result, i, intended, vowelPair && isVowel(intended)));
                }
            }
            work[i] = pressed;
        }
        return changes;
    }

    private static String alternatives(char key, boolean vowelPair, boolean split, boolean shifted) {
        String vowels = vowelPair ? KeyboardPanel.horizontalVowels(key, shifted) : "";
        if (split) return vowels;
        return vowels + switch (key) {
            case 'ㅅ' -> "ㅛ";
            case 'ㅛ' -> "ㅅ";
            case 'ㅎ' -> "ㅗ";
            case 'ㅗ' -> "ㅎ";
            case 'ㅍ' -> "ㅠ";
            case 'ㅠ' -> "ㅍ";
            default -> "";
        };
    }

    static boolean isVowel(char key) { return VOWELS.indexOf(key) >= 0; }

    private static float center(char key, Context context, boolean landscape, boolean split) {
        int index = TouchGeometry.index(EditorPolicy.Page.KOREAN, String.valueOf(key));
        float x = TouchGeometry.bounds(index).centerX();
        if (!split && TouchLearning.enabled(context))
            x += TouchHistory.keyOffset(context, landscape, index)[0] * TouchGeometry.geo().uw;
        return x;
    }

    static boolean strayJamo(String word) {
        if (word == null) return false;
        boolean syllable = false, jamo = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c >= '가' && c <= '힣') syllable = true;
            else if (HangulComposer.isJamo(c)) jamo = true;
            else return false;
        }
        return syllable && jamo;
    }

    private BrokenWordCorrection() {}
}
