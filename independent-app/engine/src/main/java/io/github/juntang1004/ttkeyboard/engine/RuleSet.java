package io.github.juntang1004.ttkeyboard.engine;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiled user replacement rules. One left-to-right pass picks the longest rule at each position and never
 * rescans its own output (non-cascading), so several rules can apply in one text. Rules only act on completed
 * text (up to and including the last whitespace). A rule edge that is a Latin letter or digit must sit on a word
 * boundary; Hangul edges may match inside a word. Rules whose key is only jamo are ignored.
 */
final class RuleSet {
    static final RuleSet EMPTY = new RuleSet(new HashMap<>());

    private final Map<Character, String[]> byFirst;
    private final Map<String, String> replacements = new HashMap<>();

    private RuleSet(Map<Character, String[]> byFirst) {
        this.byFirst = byFirst;
    }

    static RuleSet compile(Map<String, String> rules) {
        Map<Character, List<String>> grouped = new HashMap<>();
        Map<String, String> accepted = new HashMap<>();
        for (Map.Entry<String, String> e : rules.entrySet()) {
            String key = e.getKey(), value = e.getValue();
            if (key == null || key.isEmpty() || value == null || key.equals(value)) continue;
            if (TypoEngine.jamoOnly(key)) continue;
            if (Character.isWhitespace(key.charAt(0)) || Character.isWhitespace(key.charAt(key.length() - 1))) continue;
            accepted.put(key, value);
            grouped.computeIfAbsent(key.charAt(0), c -> new ArrayList<>()).add(key);
        }
        Map<Character, String[]> byFirst = new HashMap<>();
        for (Map.Entry<Character, List<String>> e : grouped.entrySet()) {
            List<String> keys = e.getValue();
            keys.sort((a, b) -> a.length() != b.length() ? b.length() - a.length() : a.compareTo(b));
            byFirst.put(e.getKey(), keys.toArray(new String[0]));
        }
        RuleSet set = new RuleSet(byFirst);
        set.replacements.putAll(accepted);
        return set;
    }

    boolean isEmpty() {
        return replacements.isEmpty();
    }

    static final class Applied {
        final String text;
        final boolean changed;
        private final BitSet produced;
        final List<String> matched;

        Applied(String text, boolean changed, BitSet produced, List<String> matched) {
            this.text = text;
            this.changed = changed;
            this.produced = produced;
            this.matched = Collections.unmodifiableList(matched);
        }

        /** True when any character in [from, to) of {@link #text} was produced by a rule. */
        boolean touches(int from, int to) {
            int next = produced.nextSetBit(from);
            return next >= 0 && next < to;
        }
    }

    Applied apply(String text) {
        if (replacements.isEmpty()) return new Applied(text, false, new BitSet(), Collections.emptyList());
        int limit = text.length();
        while (limit > 0 && !Character.isWhitespace(text.charAt(limit - 1))) limit--;
        StringBuilder out = null;
        BitSet produced = new BitSet();
        List<String> matched = new ArrayList<>();
        int i = 0;
        while (i < limit) {
            String match = match(text, i, limit);
            if (match == null) {
                if (out != null) out.append(text.charAt(i));
                i++;
                continue;
            }
            if (out == null) out = new StringBuilder(text.length() + 8).append(text, 0, i);
            String value = replacements.get(match);
            matched.add(match);
            produced.set(out.length(), out.length() + value.length());
            out.append(value);
            i += match.length();
        }
        if (out == null) return new Applied(text, false, produced, matched);
        out.append(text, limit, text.length());
        String result = out.toString();
        return new Applied(result, !result.equals(text), produced, matched);
    }

    private String match(String text, int at, int limit) {
        String[] keys = byFirst.get(text.charAt(at));
        if (keys == null) return null;
        for (String key : keys) {
            int end = at + key.length();
            if (end > limit || !text.startsWith(key, at)) continue;
            if (isWordChar(key.charAt(0)) && at > 0 && isWordChar(text.charAt(at - 1))) continue;
            if (isWordChar(key.charAt(key.length() - 1)) && end < text.length() && isWordChar(text.charAt(end))) continue;
            return key;
        }
        return null;
    }

    /** Latin-like letters and digits; Hangul is excluded so Korean rules may match inside words. */
    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) && !Lexicon.isSyllable(c) && !Lexicon.isJamo(c);
    }
}
