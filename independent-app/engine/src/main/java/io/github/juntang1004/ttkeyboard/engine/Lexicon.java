package io.github.juntang1004.ttkeyboard.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable weighted word list ({@code word<TAB>count}) with a character unigram model derived from it.
 * Parse once (off the UI thread); lookups are binary searches and safe from any thread.
 */
public final class Lexicon {
    public static final Lexicon EMPTY = new Lexicon(new HashMap<>());

    private static final int CLASS_SYLLABLE = 0, CLASS_JAMO = 1, CLASS_LATIN = 2, CLASS_OTHER = 3;

    private final String[] words;
    private final double[] counts;
    private final double total;
    private final Map<Character, Double> charLog;
    private final boolean[] classSeen = new boolean[4];
    private final double unseenCharLog;
    private final double meanCharLog;

    private Lexicon(Map<String, Double> merged) {
        words = merged.keySet().toArray(new String[0]);
        Arrays.sort(words);
        counts = new double[words.length];
        double sum = 0;
        Map<Character, Double> charCounts = new HashMap<>();
        double chars = 0;
        for (int i = 0; i < words.length; i++) {
            double c = merged.get(words[i]);
            counts[i] = c;
            sum += c;
            for (int k = 0; k < words[i].length(); k++) {
                char ch = words[i].charAt(k);
                charCounts.merge(ch, c, Double::sum);
                chars += c;
                classSeen[charClass(ch)] = true;
            }
        }
        total = sum;
        Map<Character, Double> logs = new HashMap<>(charCounts.size() * 2);
        double mean = 0;
        for (Map.Entry<Character, Double> e : charCounts.entrySet()) {
            double p = e.getValue() / chars;
            double lp = Math.log(p);
            logs.put(e.getKey(), lp);
            mean += p * lp;
        }
        charLog = logs;
        meanCharLog = mean;
        unseenCharLog = chars > 0 ? Math.log(0.5 / (chars + 0.5)) : 0;
    }

    /** Reads UTF-8 {@code word<TAB>count} lines. Header, blank, malformed and non-positive lines are skipped. */
    public static Lexicon read(InputStream in) throws IOException {
        return read(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    public static Lexicon read(Reader reader) throws IOException {
        Map<String, Double> merged = new HashMap<>();
        BufferedReader lines = reader instanceof BufferedReader ? (BufferedReader) reader : new BufferedReader(reader);
        String line;
        while ((line = lines.readLine()) != null) {
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            int end = line.indexOf('\t', tab + 1);
            double count;
            try {
                count = Double.parseDouble(line.substring(tab + 1, end < 0 ? line.length() : end).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            add(merged, line.substring(0, tab), count);
        }
        return new Lexicon(merged);
    }

    public static Lexicon of(Map<String, ? extends Number> entries) {
        Map<String, Double> merged = new HashMap<>();
        for (Map.Entry<String, ? extends Number> e : entries.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) add(merged, e.getKey(), e.getValue().doubleValue());
        }
        return new Lexicon(merged);
    }

    private static void add(Map<String, Double> merged, String raw, double count) {
        if (!(count > 0) || Double.isInfinite(count)) return;
        String word = normalize(raw.trim());
        if (!word.isEmpty()) merged.merge(word, count, Double::sum);
    }

    static String normalize(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        return Normalizer.isNormalized(lower, Normalizer.Form.NFC) ? lower : Normalizer.normalize(lower, Normalizer.Form.NFC);
    }

    /** Weighted count of the exact word (case-insensitive), or 0. */
    public double count(String word) {
        int i = Arrays.binarySearch(words, normalize(word));
        return i >= 0 ? counts[i] : 0;
    }

    public int size() {
        return words.length;
    }

    double total() {
        return total;
    }

    /** Summed count of up to {@code maxScan} entries that start with {@code prefix}. */
    double completionMass(String prefix, int maxScan) {
        String p = normalize(prefix);
        int i = Arrays.binarySearch(words, p);
        if (i < 0) i = -i - 1;
        double mass = 0;
        for (int n = 0; i < words.length && n < maxScan && words[i].startsWith(p); i++, n++) mass += counts[i];
        return mass;
    }

    /**
     * Log probability of a character. Unseen characters of a script the lexicon covers get a floor; characters of
     * scripts the lexicon never contains get the mean, so they carry no evidence either way.
     */
    double charLog(char ch) {
        char c = Character.toLowerCase(ch);
        Double v = charLog.get(c);
        if (v != null) return v;
        return classSeen[charClass(c)] ? unseenCharLog : meanCharLog;
    }

    /** Expected log probability per character (negative entropy); the length baseline. */
    double meanCharLog() {
        return meanCharLog;
    }

    static boolean isSyllable(char c) {
        return c >= 0xAC00 && c <= 0xD7A3;
    }

    static boolean isJamo(char c) {
        return (c >= 0x3131 && c <= 0x318E) || (c >= 0x1100 && c <= 0x11FF);
    }

    private static int charClass(char c) {
        if (isSyllable(c)) return CLASS_SYLLABLE;
        if (isJamo(c)) return CLASS_JAMO;
        if (c < 0x250 && Character.isLetterOrDigit(c)) return CLASS_LATIN;
        return CLASS_OTHER;
    }
}
