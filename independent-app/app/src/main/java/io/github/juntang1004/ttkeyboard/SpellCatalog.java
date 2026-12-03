package io.github.juntang1004.ttkeyboard;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Immutable spelling-rule catalog parsed from {@code id<TAB>display<TAB>mode<TAB>wrong=right|...<TAB>category}.
 * Context free so it can be tested on the JVM; {@link SpellBook} adds storage on top.
 *
 * <p>Modes: {@code x} exact whole word, {@code w} whole word optionally followed by Korean particles,
 * {@code p} word prefix (start), {@code e} word ending (suffix), {@code s} substring anywhere inside the word,
 * {@code q} exact text at a sentence boundary.
 */
final class SpellCatalog {
    static final SpellCatalog EMPTY = new SpellCatalog(Collections.emptyList());
    static final String MODES = "xwpesq";
    private static final int MAX_PARTICLES = 3;

    /** Particles that attach regardless of the preceding sound. */
    private static final String[] PLAIN_PARTICLES = {"의", "에", "에서", "에게", "에게서", "께", "께서", "한테", "한테서",
            "도", "만", "까지", "부터", "보다", "처럼", "만큼", "마다", "조차", "마저", "밖에", "하고", "들", "요", "뿐",
            "대로", "입니다", "이었다", "였다", "이지만", "이라서", "라서", "에는", "에도", "에서는", "에서도"};
    /** {after a final consonant, after a vowel}; after ㄹ the vowel form of 으로-type particles is used. */
    private static final String[][] PAIRED_PARTICLES = {{"이", "가"}, {"은", "는"}, {"을", "를"}, {"과", "와"},
            {"으로", "로"}, {"으로서", "로서"}, {"으로써", "로써"}, {"으로는", "로는"}, {"으로도", "로도"}, {"이에요", "예요"},
            {"이야", "야"}, {"이랑", "랑"}, {"이나", "나"}, {"이라도", "라도"}, {"이며", "며"}, {"이라고", "라고"},
            {"이든", "든"}, {"이고", "고"}, {"이다", "다"}, {"이네", "네"}};
    private static final Set<String> PARTICLES = new HashSet<>();
    private static final Map<String, String[]> PAIR_OF = new HashMap<>();

    static {
        Collections.addAll(PARTICLES, PLAIN_PARTICLES);
        for (String[] pair : PAIRED_PARTICLES) {
            for (String form : pair) {
                PARTICLES.add(form);
                PAIR_OF.put(form, pair);
            }
        }
    }

    /** One catalog row. */
    static final class Rule {
        final String id, display, category;
        final char mode;
        final List<String> wrongs, rights;

        Rule(String id, String display, char mode, List<String> wrongs, List<String> rights, String category) {
            this.id = id;
            this.display = display;
            this.mode = mode;
            this.wrongs = Collections.unmodifiableList(wrongs);
            this.rights = Collections.unmodifiableList(rights);
            this.category = category;
        }
    }

    /** Result of {@link #match}: full replacement word plus the rules used, in order. */
    static final class Result {
        final String original, replacement;
        final List<String> ruleIds;

        Result(String original, String replacement, List<String> ruleIds) {
            this.original = original;
            this.replacement = replacement;
            this.ruleIds = Collections.unmodifiableList(ruleIds);
        }
    }

    private static final class Pair {
        final Rule rule;
        final String wrong, right;

        Pair(Rule rule, String wrong, String right) {
            this.rule = rule;
            this.wrong = wrong;
            this.right = right;
        }
    }

    private final List<Rule> rules;
    private final Map<Character, List<Pair>> byFirst = new HashMap<>();
    private final List<Pair> sentenceEndings = new ArrayList<>();

    private SpellCatalog(List<Rule> rules) {
        this.rules = Collections.unmodifiableList(rules);
        for (Rule rule : rules) {
            for (int i = 0; i < rule.wrongs.size(); i++) {
                Pair pair = new Pair(rule, rule.wrongs.get(i), rule.rights.get(i));
                if (rule.mode == 'q') sentenceEndings.add(pair);
                else byFirst.computeIfAbsent(pair.wrong.charAt(0), c -> new ArrayList<>()).add(pair);
            }
        }
    }

    static SpellCatalog parse(Reader reader) throws IOException {
        BufferedReader lines = reader instanceof BufferedReader ? (BufferedReader) reader : new BufferedReader(reader);
        List<Rule> rules = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        String line;
        while ((line = lines.readLine()) != null) {
            if (!line.isEmpty() && line.charAt(0) == 0xFEFF) line = line.substring(1);
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] cols = line.split("\t", -1);
            if (cols.length < 4) continue;
            String id = cols[0].trim();
            String mode = cols[2].trim();
            if (id.isEmpty() || mode.length() != 1 || MODES.indexOf(mode.charAt(0)) < 0 || !ids.add(id)) continue;
            List<String> wrongs = new ArrayList<>(), rights = new ArrayList<>();
            for (String part : cols[3].split("\\|")) {
                int eq = part.indexOf('=');
                if (eq <= 0) continue;
                String wrong = part.substring(0, eq).trim(), right = part.substring(eq + 1).trim();
                if (wrong.isEmpty() || wrong.equals(right)) continue;
                wrongs.add(wrong);
                rights.add(right);
            }
            if (wrongs.isEmpty()) {
                ids.remove(id);
                continue;
            }
            String display = cols[1].trim().isEmpty() ? wrongs.get(0) + " → " + rights.get(0) : cols[1].trim();
            String category = cols.length > 4 ? cols[4].trim() : "";
            rules.add(new Rule(id, display, mode.charAt(0), wrongs, rights, category));
        }
        return new SpellCatalog(rules);
    }

    List<Rule> rules() {
        return rules;
    }

    /** Returns the longest enabled ending that starts at a word boundary. */
    Result matchSentenceEnd(String text, Predicate<String> enabled) {
        Pair best = null;
        for (Pair pair : sentenceEndings) {
            int start = text.length() - pair.wrong.length();
            if (start < 0 || !text.endsWith(pair.wrong)
                    || (start > 0 && Character.isLetterOrDigit(text.codePointBefore(start)))
                    || !enabled.test(pair.rule.id)) continue;
            if (best == null || pair.wrong.length() > best.wrong.length()) best = pair;
        }
        return best == null ? null : new Result(best.wrong, best.right, Collections.singletonList(best.rule.id));
    }

    /**
     * Applies enabled rules to one word. Leading and trailing punctuation is kept. At each position the longest
     * applicable wrong form wins (ties: x, w, p, e, s); matches never overlap and replacements are not rescanned.
     *
     * @return null when nothing changes
     */
    Result match(String word, Predicate<String> enabled) {
        if (word == null || word.isEmpty()) return null;
        int from = 0, to = word.length();
        while (from < to && !Character.isLetterOrDigit(word.charAt(from))) from++;
        while (to > from && !Character.isLetterOrDigit(word.charAt(to - 1))) to--;
        if (from == to) return null;
        String core = word.substring(from, to);
        StringBuilder out = new StringBuilder(core.length() + 4);
        List<String> ids = new ArrayList<>();
        int i = 0;
        while (i < core.length()) {
            Pair best = null;
            String bestTail = null;
            List<Pair> candidates = byFirst.get(core.charAt(i));
            if (candidates != null) {
                for (Pair p : candidates) {
                    if (!core.startsWith(p.wrong, i)) continue;
                    String tail = applies(p, core, i);
                    if (tail == null || !enabled.test(p.rule.id)) continue;
                    if (best == null || p.wrong.length() > best.wrong.length()
                            || (p.wrong.length() == best.wrong.length() && rank(p.rule.mode) < rank(best.rule.mode))) {
                        best = p;
                        bestTail = tail;
                    }
                }
            }
            if (best == null) {
                out.append(core.charAt(i++));
                continue;
            }
            out.append(best.right);
            if (best.rule.mode == 'w' && !bestTail.isEmpty()) {
                out.append(attach(best.right, bestTail));
                i = core.length();
            } else {
                i += best.wrong.length();
            }
            if (!ids.contains(best.rule.id)) ids.add(best.rule.id);
        }
        String replaced = word.substring(0, from) + out + word.substring(to);
        return replaced.equals(word) ? null : new Result(word, replaced, ids);
    }

    /** Remaining particle text consumed by a w-rule ("" when none), "" for other modes, or null if not applicable. */
    private static String applies(Pair p, String core, int at) {
        int end = at + p.wrong.length();
        switch (p.rule.mode) {
            case 'x':
                return at == 0 && end == core.length() ? "" : null;
            case 'w':
                if (at != 0) return null;
                String tail = core.substring(end);
                return particles(tail, MAX_PARTICLES) ? tail : null;
            case 'p':
                return at == 0 ? "" : null;
            case 'e':
                return end == core.length() ? "" : null;
            default:
                return "";
        }
    }

    private static int rank(char mode) {
        return MODES.indexOf(mode);
    }

    /** True when text is a chain of at most {@code max} particles (the empty chain included). */
    static boolean particles(String text, int max) {
        if (text.isEmpty()) return true;
        if (max == 0) return false;
        for (int len = Math.min(text.length(), 4); len >= 1; len--) {
            if (PARTICLES.contains(text.substring(0, len)) && particles(text.substring(len), max - 1)) return true;
        }
        return false;
    }

    /** Re-selects the first particle's allomorph to suit the replacement stem. */
    static String attach(String stem, String tail) {
        for (int len = Math.min(tail.length(), 4); len >= 1; len--) {
            String first = tail.substring(0, len);
            if (!PARTICLES.contains(first) || !particles(tail.substring(len), MAX_PARTICLES - 1)) continue;
            String[] pair = PAIR_OF.get(first);
            if (pair == null) return tail;
            return pairFor(stem, pair) + tail.substring(len);
        }
        return tail;
    }

    private static String pairFor(String stem, String[] pair) {
        char last = stem.charAt(stem.length() - 1);
        if (last < 0xAC00 || last > 0xD7A3) return pair[0];
        int jong = (last - 0xAC00) % 28;
        if (jong == 0) return pair[1];
        if (jong == 8 && pair[0].startsWith("으로")) return pair[1];
        return pair[0];
    }
}
