package io.github.juntang1004.ttkeyboard.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Proposes corrections for keystrokes where the touch landed between a key and its neighbour (typically the
 * bottom-row jamo ㅊㅍㅠㅜ and the space bar), combined with deterministic user rules.
 *
 * <p>Each flagged keystroke may be swapped for its alternative (at most {@link Settings#maxEdits} swaps among the
 * {@link Settings#maxFlags} most recent flags inside the last {@link Settings#maxWindow} keystrokes). Every variant
 * is composed with {@link HangulComposer}, user rules are applied, and the result is scored by a unigram word model
 * backed off to a character model (relative to a per-character baseline so merging or splitting unknown words is
 * neutral), plus a well-formedness penalty for jamo stranded inside syllable words. A variant must beat the typed
 * text by a margin that covers the cost of each swap.
 *
 * <p>Safe to call from any thread; concurrent calls with different rule maps only cause the compiled rule cache to
 * be rebuilt. Results never depend on the cache.
 */
public final class TypoEngine {
    public enum Source { RULE, TOUCH, TOUCH_AND_RULE }

    /** A whole-word replacement over {@code compose(keystrokes)}. */
    public static final class Candidate {
        /** Text currently produced by the keystrokes, from {@link #start}. */
        public final String original;
        public final String replacement;
        /** Offset of {@link #original} in {@code TypoEngine.compose(keystrokes)}. */
        public final int start;
        /** True when the controller may apply it without asking. */
        public final boolean automaticEligible;
        /** Evidence margin of the touch edits in nats after edit costs; 0 for rule-only candidates. */
        public final double score;
        public final Source source;
        /** Full keystroke sequence with the touch edits applied (rule edits are not representable here). */
        public final String keystrokes;
        public final List<String> matchedRules;

        Candidate(String original, String replacement, int start, boolean automaticEligible, double score,
                  Source source, String keystrokes, List<String> matchedRules) {
            this.original = original;
            this.replacement = replacement;
            this.start = start;
            this.automaticEligible = automaticEligible;
            this.score = score;
            this.source = source;
            this.keystrokes = keystrokes;
            this.matchedRules = matchedRules;
        }

        @Override
        public String toString() {
            return source + "[" + start + "] '" + original + "' -> '" + replacement + "'"
                    + (automaticEligible ? " auto" : " suggest") + String.format(" %.2f", score);
        }
    }

    /** Thresholds and bounds. Margins are in nats (natural-log probability ratios). */
    public static final class Settings {
        public static final Settings DEFAULT = new Builder().build();

        public final double editCost, suggestMargin, autoMargin, protectedMargin, ambiguityMargin, malformedPenalty;
        public final double unexplainedKeyCost;
        public final double protectMinFrequency;
        public final int maxWindow, maxFlags, maxEdits, maxCandidates;

        private Settings(Builder b) {
            editCost = b.editCost;
            suggestMargin = b.suggestMargin;
            autoMargin = b.autoMargin;
            protectedMargin = b.protectedMargin;
            ambiguityMargin = b.ambiguityMargin;
            malformedPenalty = b.malformedPenalty;
            unexplainedKeyCost = b.unexplainedKeyCost;
            protectMinFrequency = b.protectMinFrequency;
            maxWindow = b.maxWindow;
            maxFlags = b.maxFlags;
            maxEdits = b.maxEdits;
            maxCandidates = b.maxCandidates;
        }

        public static final class Builder {
            private double editCost = 3.0, suggestMargin = 3.0, autoMargin = 8.0, protectedMargin = 10.0;
            private double ambiguityMargin = 3.0, malformedPenalty = 6.0, protectMinFrequency = 1e-6, unexplainedKeyCost = 1.0;
            private int maxWindow = 48, maxFlags = 6, maxEdits = 2, maxCandidates = 3;

            /** Prior cost of replacing one flagged keystroke by its alternative. */
            public Builder editCost(double v) { editCost = v; return this; }
            /** Minimum margin to offer a suggestion. */
            public Builder suggestMargin(double v) { suggestMargin = v; return this; }
            /** Minimum margin for automatic application. */
            public Builder autoMargin(double v) { autoMargin = v; return this; }
            /** Suggestion margin when every original word is a known word (never automatic then). */
            public Builder protectedMargin(double v) { protectedMargin = v; return this; }
            /** Required lead of the best variant over the runner-up for automatic application. */
            public Builder ambiguityMargin(double v) { ambiguityMargin = v; return this; }
            /** Cost per jamo stranded in a word that also has syllables. */
            public Builder malformedPenalty(double v) { malformedPenalty = v; return this; }
            /**
             * Suggestion model only: cost per keystroke (spaces included) not explained by a known lexicon word.
             * Rewards segmentations into known words; automatic eligibility is judged without it.
             */
            public Builder unexplainedKeyCost(double v) { unexplainedKeyCost = Math.max(0, v); return this; }
            /** Relative lexicon frequency (count / total) from which an original word counts as intentional. */
            public Builder protectMinFrequency(double v) { protectMinFrequency = v; return this; }
            public Builder maxWindow(int v) { maxWindow = Math.max(1, v); return this; }
            public Builder maxFlags(int v) { maxFlags = Math.max(0, v); return this; }
            public Builder maxEdits(int v) { maxEdits = Math.max(0, Math.min(2, v)); return this; }
            public Builder maxCandidates(int v) { maxCandidates = Math.max(1, v); return this; }
            public Settings build() { return new Settings(this); }
        }
    }

    private static final double LN_CHAR_MODEL = Math.log(0.05);
    private static final double LN_PREFIX_MODEL = Math.log(0.2);
    private static final int MAX_PREFIX = 12;
    private static final int COMPLETION_SCAN = 64;

    private final Lexicon lexicon;
    private final Settings settings;
    private volatile RuleCache ruleCache = new RuleCache(null, 0, RuleSet.EMPTY);

    public TypoEngine(Lexicon lexicon) {
        this(lexicon, Settings.DEFAULT);
    }

    public TypoEngine(Lexicon lexicon, Settings settings) {
        this.lexicon = lexicon == null ? Lexicon.EMPTY : lexicon;
        this.settings = settings == null ? Settings.DEFAULT : settings;
    }

    /** Word to count (copied once; null keys/values and non-positive counts are skipped). */
    public TypoEngine(Map<String, Integer> frequencies) {
        this(frequencies == null ? Lexicon.EMPTY : Lexicon.of(frequencies), Settings.DEFAULT);
    }

    /**
     * Best single candidate from {@link #analyze}, or null when nothing should change. When non-null and
     * {@link Candidate#automaticEligible} is false it is a suggestion only.
     */
    public Candidate suggest(String keys, Map<Integer, String> neighbors, Map<String, String> rules) {
        List<Candidate> all = analyze(keys, neighbors, rules);
        return all.isEmpty() ? null : all.get(0);
    }

    /** Composes raw keystrokes: compatibility jamo go through {@link HangulComposer}, anything else is literal. */
    public static String compose(String keystrokes) {
        StringBuilder out = new StringBuilder(keystrokes.length());
        HangulComposer composer = new HangulComposer();
        for (int i = 0; i < keystrokes.length(); i++) {
            char c = keystrokes.charAt(i);
            if (HangulComposer.isJamo(c)) {
                out.append(composer.type(c));
            } else {
                out.append(composer.pending());
                composer.reset();
                out.append(c);
            }
        }
        return out.append(composer.pending()).toString();
    }

    /**
     * @param keystrokes   raw sequence of jamo, Latin letters, spaces and other characters
     * @param alternatives keystroke index to the neighbouring key the touch could also have meant (" " for space);
     *                     may be null
     * @param rules        user rules, original to replacement (may be null); pass a new instance when rules change
     * @return mutually exclusive candidates, automatic-eligible first, then by score; empty when nothing applies
     */
    public List<Candidate> analyze(String keystrokes, Map<Integer, String> alternatives, Map<String, String> rules) {
        if (keystrokes == null || keystrokes.isEmpty()) return Collections.emptyList();
        RuleSet ruleSet = rules(rules);
        int windowStart = windowStart(keystrokes);
        String prefixText = compose(keystrokes.substring(0, windowStart));
        String prefixRaw = keystrokes.substring(0, windowStart);
        String regionRaw = keystrokes.substring(windowStart);
        int offset = prefixText.length();

        String origText = compose(regionRaw);
        RuleSet.Applied origRuled = ruleSet.apply(origText);
        Scorer scorer = new Scorer(settings.unexplainedKeyCost);
        Scorer strict = new Scorer(0);
        double base = scorer.score(origRuled.text);
        double strictBase = strict.score(origRuled.text);

        List<Candidate> out = new ArrayList<>();
        if (origRuled.changed) {
            int[] s = span(origText, origRuled.text);
            out.add(new Candidate(origText.substring(s[0], s[1]), origRuled.text.substring(s[0], s[2]), offset + s[0],
                    true, 0, Source.RULE, keystrokes, origRuled.matched));
        }

        int[] flags = flags(keystrokes, alternatives, windowStart);
        Map<String, Variant> variants = new LinkedHashMap<>();
        for (int a = 0; a < flags.length; a++) {
            consider(variants, scorer, strict, ruleSet, regionRaw, alternatives, windowStart, base, strictBase, origText,
                    flags[a]);
            if (settings.maxEdits < 2) continue;
            for (int b = a + 1; b < flags.length; b++) {
                consider(variants, scorer, strict, ruleSet, regionRaw, alternatives, windowStart, base, strictBase,
                        origText, flags[a], flags[b]);
            }
        }
        if (settings.maxEdits == 0) variants.clear();

        List<Variant> ranked = new ArrayList<>(variants.values());
        ranked.sort((x, y) -> Double.compare(y.delta, x.delta));
        for (int i = 0; i < ranked.size() && i < settings.maxCandidates; i++) {
            Variant v = ranked.get(i);
            double runnerUp = Math.max(0, i + 1 < ranked.size() ? ranked.get(i + 1).delta : 0);
            if (i > 0) runnerUp = Math.max(runnerUp, ranked.get(0).delta);
            Candidate c = judge(v, origText, offset, prefixRaw, runnerUp);
            if (c != null) out.add(c);
        }
        out.sort((x, y) -> x.automaticEligible != y.automaticEligible ? (x.automaticEligible ? -1 : 1)
                : Double.compare(y.score, x.score));
        return out.size() > settings.maxCandidates ? new ArrayList<>(out.subList(0, settings.maxCandidates)) : out;
    }

    private static final class Variant {
        final String raw;
        final RuleSet.Applied ruled;
        /** Suggestion-model margin (ranks and gates suggestions). */
        final double delta;
        /** Conservative-model margin (gates automatic application). */
        final double strictDelta;

        Variant(String raw, RuleSet.Applied ruled, double delta, double strictDelta) {
            this.raw = raw;
            this.ruled = ruled;
            this.delta = delta;
            this.strictDelta = strictDelta;
        }
    }

    private void consider(Map<String, Variant> variants, Scorer scorer, Scorer strict, RuleSet ruleSet,
                          String regionRaw, Map<Integer, String> alternatives, int windowStart, double base,
                          double strictBase, String origText, int... indices) {
        StringBuilder raw = new StringBuilder(regionRaw.length() + 2);
        int from = 0;
        for (int index : indices) {
            int local = index - windowStart;
            raw.append(regionRaw, from, local).append(alternatives.get(index));
            from = local + 1;
        }
        raw.append(regionRaw, from, regionRaw.length());
        String rawVariant = raw.toString();
        String text = compose(rawVariant);
        if (text.equals(origText)) return;
        // Turning the last keystroke into or out of a word boundary cannot be judged until the next key arrives.
        if (open(text) != open(origText)) return;
        RuleSet.Applied ruled = ruleSet.apply(text);
        double cost = settings.editCost * indices.length;
        double delta = scorer.score(ruled.text) - base - cost;
        double strictDelta = strict.score(ruled.text) - strictBase - cost;
        Variant old = variants.get(ruled.text);
        if (old == null || old.delta < delta) variants.put(ruled.text, new Variant(rawVariant, ruled, delta, strictDelta));
    }

    private Candidate judge(Variant v, String origText, int offset, String prefixRaw, double runnerUp) {
        String text = v.ruled.text;
        int[] s = span(origText, text);
        String original = origText.substring(s[0], s[1]);
        String replacement = text.substring(s[0], s[2]);
        if (original.equals(replacement)) return null;

        boolean protectedOriginal = true;
        for (String token : original.trim().split("\\s+")) {
            String core = core(token);
            if (core.isEmpty()) continue;
            double c = lexicon.count(core);
            boolean normal = c > 0 && c >= settings.protectMinFrequency * lexicon.total();
            if (!(normal || jamoOnly(core))) protectedOriginal = false;
        }
        double needed = protectedOriginal ? settings.protectedMargin : settings.suggestMargin;
        if (v.delta < needed) return null;

        boolean partial = (open(origText) && s[1] == origText.length()) || (open(text) && s[2] == text.length());
        boolean allKnown = true;
        int pos = s[0];
        for (String token : replacement.split("\\s", -1)) {
            String core = core(token);
            if (!core.isEmpty() && lexicon.count(core) <= 0 && !v.ruled.touches(pos, pos + token.length())) {
                allKnown = false;
            }
            pos += token.length() + 1;
        }
        boolean auto = !protectedOriginal && !partial && allKnown && v.strictDelta >= settings.autoMargin
                && v.delta - runnerUp >= settings.ambiguityMargin;
        Source source = v.ruled.changed ? Source.TOUCH_AND_RULE : Source.TOUCH;
        return new Candidate(original, replacement, offset + s[0], auto, v.delta, source, prefixRaw + v.raw, v.ruled.matched);
    }

    /**
     * Start of the analysed region: the first token start inside the last {@code maxWindow} keystrokes, or the
     * start of the last token when no whitespace occurs there.
     */
    private int windowStart(String keystrokes) {
        int n = keystrokes.length();
        int start = Math.max(0, n - settings.maxWindow);
        if (start == 0) return 0;
        for (int i = start; i < n; i++) {
            if (Character.isWhitespace(keystrokes.charAt(i - 1))) return i;
        }
        int i = start;
        while (i > 0 && !Character.isWhitespace(keystrokes.charAt(i - 1))) i--;
        return i;
    }

    private int[] flags(String keystrokes, Map<Integer, String> alternatives, int windowStart) {
        if (alternatives == null || alternatives.isEmpty() || settings.maxFlags == 0) return new int[0];
        int[] found = new int[settings.maxFlags];
        int n = 0;
        for (Integer index : new TreeMap<>(alternatives).descendingKeySet()) {
            if (n == found.length || index < windowStart) break;
            String alt = alternatives.get(index);
            if (index >= keystrokes.length() || alt == null || alt.isEmpty()) continue;
            if (alt.length() == 1 && alt.charAt(0) == keystrokes.charAt(index)) continue;
            found[n++] = index;
        }
        int[] flags = Arrays.copyOf(found, n);
        Arrays.sort(flags);
        return flags;
    }

    /** Index range of the differing whole words: {start, endInA, endInB}. */
    static int[] span(String a, String b) {
        int max = Math.min(a.length(), b.length());
        int p = 0;
        while (p < max && a.charAt(p) == b.charAt(p)) p++;
        int s = 0;
        while (s < max - p && a.charAt(a.length() - 1 - s) == b.charAt(b.length() - 1 - s)) s++;
        int start = p;
        while (start > 0 && !Character.isWhitespace(a.charAt(start - 1))) start--;
        int endA = a.length() - s, endB = b.length() - s;
        while (endA < a.length() && !Character.isWhitespace(a.charAt(endA))) {
            endA++;
            endB++;
        }
        return new int[] {start, endA, endB};
    }

    private static boolean open(String text) {
        return !text.isEmpty() && !Character.isWhitespace(text.charAt(text.length() - 1));
    }

    /** Strips leading and trailing characters that are not letters. */
    static String core(String token) {
        int from = 0, to = token.length();
        while (from < to && !Character.isLetter(token.charAt(from))) from++;
        while (to > from && !Character.isLetter(token.charAt(to - 1))) to--;
        return token.substring(from, to);
    }

    static boolean jamoOnly(String text) {
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Lexicon.isJamo(c)) any = true;
            else if (!Character.isWhitespace(c)) return false;
        }
        return any;
    }

    private RuleSet rules(Map<String, String> rules) {
        if (rules == null || rules.isEmpty()) return RuleSet.EMPTY;
        RuleCache cache = ruleCache;
        int hash = rules.hashCode();
        if (cache.source != rules || cache.hash != hash) {
            cache = new RuleCache(rules, hash, RuleSet.compile(rules));
            ruleCache = cache;
        }
        return cache.set;
    }

    private static final class RuleCache {
        final Map<String, String> source;
        final int hash;
        final RuleSet set;

        RuleCache(Map<String, String> source, int hash, RuleSet set) {
            this.source = source;
            this.hash = hash;
            this.set = set;
        }
    }

    /** Per-call memoised text scorer. */
    private final class Scorer {
        private final Map<String, Double> memo = new HashMap<>();
        private final double keyCost;

        Scorer(double keyCost) {
            this.keyCost = keyCost;
        }

        double score(String text) {
            double sum = 0;
            int i = 0, n = text.length();
            while (i < n) {
                while (i < n && Character.isWhitespace(text.charAt(i))) {
                    sum -= keyCost;
                    i++;
                }
                int j = i;
                while (j < n && !Character.isWhitespace(text.charAt(j))) j++;
                if (j > i) sum += token(core(text.substring(i, j)), j == n);
                i = j;
            }
            return sum;
        }

        private double token(String w, boolean partial) {
            if (w.isEmpty()) return 0;
            String key = partial ? "\u0001" + w : w;
            Double cached = memo.get(key);
            if (cached != null) return cached;
            double v = compute(w, partial);
            memo.put(key, v);
            return v;
        }

        private double compute(String w, boolean partial) {
            int len = w.length();
            double total = lexicon.total();
            double[] cum = new double[len + 1];
            for (int i = 0; i < len; i++) {
                char ch = w.charAt(i);
                cum[i + 1] = cum[i] + lexicon.charLog(ch) - keyCost * keystrokes(ch);
            }

            double exact = lexicon.count(w);
            double known = exact;
            if (partial) known = Math.max(known, 0.5 * lexicon.completionMass(w, COMPLETION_SCAN));
            double lnKnown = known > 0 && total > 0 ? Math.log(known / total) : Double.NEGATIVE_INFINITY;
            double lnChars = LN_CHAR_MODEL + cum[len];
            double lnPrefix = Double.NEGATIVE_INFINITY;
            if (total > 0) {
                for (int l = Math.min(len - 1, MAX_PREFIX); l >= 1; l--) {
                    double c = lexicon.count(w.substring(0, l));
                    if (c > 0) lnPrefix = Math.max(lnPrefix, LN_PREFIX_MODEL + Math.log(c / total) + cum[len] - cum[l]);
                }
            }
            double s = logSum(lnKnown, lnChars, lnPrefix) - len * lexicon.meanCharLog();
            if (exact <= 0) s -= settings.malformedPenalty * strandedJamo(w, partial);
            return s;
        }
    }

    private static final String TWO_KEY_VOWELS = "ㅘㅙㅚㅝㅞㅟㅢ";
    private static final String TWO_KEY_FINALS = "ㄳㄵㄶㄺㄻㄼㄽㄾㄿㅀㅄ";

    /** Number of keystrokes that typed a character on a two-set layout (1 for anything but Hangul). */
    static int keystrokes(char c) {
        if (Lexicon.isSyllable(c)) {
            int index = c - 0xAC00;
            int keys = 2;
            if (TWO_KEY_VOWELS.indexOf(0x314F + (index % 588) / 28) >= 0) keys++;
            int tail = index % 28;
            if (tail != 0) keys += TWO_KEY_FINALS.indexOf(" ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ".charAt(tail)) >= 0 ? 2 : 1;
            return keys;
        }
        return TWO_KEY_VOWELS.indexOf(c) >= 0 || TWO_KEY_FINALS.indexOf(c) >= 0 ? 2 : 1;
    }

    /** Jamo inside a word that also has syllables, or a lone jamo word; a trailing consonant being typed is exempt. */
    static int strandedJamo(String w, boolean partial) {
        int jamo = 0;
        boolean syllable = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (Lexicon.isSyllable(c)) syllable = true;
            else if (Lexicon.isJamo(c)) jamo++;
        }
        // A lone jamo word is debris of a split syllable; runs such as ㅋㅋ or ㅠㅠ stay legitimate.
        if (!syllable) return w.length() == 1 && !partial ? 1 : 0;
        char last = w.charAt(w.length() - 1);
        if (partial && Lexicon.isJamo(last) && last <= 0x314E) jamo--;
        return jamo;
    }

    private static double logSum(double a, double b, double c) {
        double m = Math.max(a, Math.max(b, c));
        if (m == Double.NEGATIVE_INFINITY) return m;
        return m + Math.log(Math.exp(a - m) + Math.exp(b - m) + Math.exp(c - m));
    }
}
