package io.github.juntang1004.ttkeyboard;

import io.github.juntang1004.ttkeyboard.engine.HangulComposer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Candidate rules based on the key substitutions observed in the supplied learning screen. */
final class RecommendedCorrections {
    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    static final List<Group> GROUPS = Collections.unmodifiableList(Arrays.asList(
            new Group("ㅣ 대신 ㅏ", 7, "으ㅏ → 의 · 구ㅏ → 귀",
                    vowelRules("ㅡㅏ", "ㅡㅣ"), pair("ㄱㅜㅏ", "ㄱㅜㅣ")),
            new Group("ㅐ 대신 ㅑ", 4, "고ㅑ → 괘",
                    vowelRules("ㅗㅑ", "ㅗㅐ")),
            new Group("ㅗ 대신 ㅓ", 4, "거ㅏ → 과 · 거ㅐ → 괘 · 거ㅣ → 괴",
                    vowelRules("ㅓㅏ", "ㅗㅏ", "ㅓㅐ", "ㅗㅐ", "ㅓㅣ", "ㅗㅣ")),
            new Group("ㅏ 대신 ㅓ", 3, "고ㅓ → 과 · 보ㅓ → 봐 · 호ㅓ → 화",
                    vowelRules("ㅗㅓ", "ㅗㅏ")),
            new Group("ㅗ 대신 ㅠ", 3, "규ㅏ → 과 · 규ㅐ → 괘 · 규ㅣ → 괴",
                    vowelRules("ㅠㅏ", "ㅗㅏ", "ㅠㅐ", "ㅗㅐ", "ㅠㅣ", "ㅗㅣ")),
            new Group("ㅓ 대신 ㅗ", 2, "구ㅗ → 궈",
                    vowelRules("ㅜㅗ", "ㅜㅓ")),
            new Group("ㅔ 대신 ㅐ", 1, "후ㅐ → 훼",
                    vowelRules("ㅜㅐ", "ㅜㅔ")),
            new Group("ㅎ 대신 ㅗ", 1, "ㅘ루 → 하루 · 빨가ㅗ다 → 빨갛다",
                    Arrays.asList(pair("ㅗㅏㄹㅜ", "ㅎㅏㄹㅜ"), pair("ㅃㅏㄹㄱㅏㅗㄷㅏ", "ㅃㅏㄹㄱㅏㅎㄷㅏ"))))
            .stream().filter(group -> !group.pairs.isEmpty()).collect(java.util.stream.Collectors.toList()));
    private static final Map<String, String> PATTERNS = new HashMap<>();

    static {
        for (Group group : GROUPS) {
            for (Pair pair : group.pairs) PATTERNS.put(pair.from, pair.to);
        }
    }

    private RecommendedCorrections() {}

    static Map<String, String> activePatterns(Set<String> excluded) {
        Map<String, String> result = new HashMap<>(PATTERNS);
        result.keySet().removeAll(excluded);
        return result;
    }

    static Map<String, String> patterns() {
        return Collections.unmodifiableMap(PATTERNS);
    }

    static boolean excludedPair(Set<String> excluded, String from, String to) {
        return excluded.contains(from) && to.equals(PATTERNS.get(from));
    }

    static final class Group {
        final String keys;
        final int misses;
        final String examples;
        final List<Pair> pairs;

        Group(String keys, int misses, String examples, List<Pair> patternPairs, Pair... examplesToAdd) {
            this.keys = keys;
            this.misses = misses;
            this.examples = examples;
            List<Pair> all = new ArrayList<>(patternPairs);
            Collections.addAll(all, examplesToAdd);
            all.removeIf(pair -> BrokenWordCorrection.coversPair(pair.from, pair.to));
            this.pairs = Collections.unmodifiableList(all);
        }
    }

    static final class Pair {
        final String from, to;

        Pair(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    private static List<Pair> vowelRules(String... keyPairs) {
        List<Pair> rules = new ArrayList<>();
        for (int i = 0; i < keyPairs.length; i += 2) {
            for (int onset = 0; onset < INITIALS.length(); onset++) {
                char key = INITIALS.charAt(onset);
                rules.add(pair(key + keyPairs[i], key + keyPairs[i + 1]));
            }
        }
        return rules;
    }

    private static Pair pair(String wrongKeys, String rightKeys) {
        return new Pair(compose(wrongKeys), compose(rightKeys));
    }

    private static String compose(String keys) {
        HangulComposer composer = new HangulComposer();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < keys.length(); i++) text.append(composer.type(keys.charAt(i)));
        return text.append(composer.pending()).toString();
    }
}
