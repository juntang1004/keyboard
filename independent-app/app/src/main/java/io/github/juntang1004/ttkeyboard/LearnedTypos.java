package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * On-device store of short typo to fix pairs learned when a user deletes a word and retypes it,
 * plus personal automatic-correction counters. Only vetted word pairs are kept; sentences and
 * surrounding text are never stored. Nothing here uses the network.
 */
final class LearnedTypos {
    static final int MAX_CANDIDATES = 300;
    static final int MAX_EXCLUDED = 200;
    static final int MAX_WORD = 12;      // code points per side
    static final int MAX_MONTHS = 24;

    enum Order { COUNT, RECENT, ALPHABET }

    /** One learned pair. Immutable snapshot. */
    static final class Candidate {
        final String from, to;
        final int count;
        final long firstSeen, lastSeen;
        Candidate(String from, String to, int count, long firstSeen, long lastSeen) {
            this.from = from; this.to = to; this.count = count;
            this.firstSeen = firstSeen; this.lastSeen = lastSeen;
        }
    }

    private static final String FILE = "learned_typos";
    private static final String ENABLED = "enabled";
    private static final String NOTICE = "notice_seen";
    private static final String ITEMS = "items";
    private static final String PARTS_FORMAT = "learned_parts_v1";
    private static final String EXCLUDED = "excluded";
    private static final String IGNORED_PAIRS = "typo_ignored";
    private static final String AUTO_TOTAL = "auto_total";
    private static final String AUTO_MONTHS = "auto_months";
    private static final String WORD_MONTHS = "word_months";
    private static final String WORD_TOTAL = "word_total";
    private static final String USAGE = "rule_usage";
    private static final long DAY = 86400000L;
    static final int MAX_USAGE_RULES = 200;
    private static final Object LOCK = new Object();

    private LearnedTypos() {}

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ---- toggle ------------------------------------------------------------------------------

    static boolean enabled(Context context) {
        return prefs(context).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(ENABLED, enabled).apply();
    }

    /** True until the user has been shown the learning opt-out notice and it was acknowledged. */
    static boolean noticePending(Context context) {
        return !prefs(context).getBoolean(NOTICE, false);
    }

    static void markNoticeShown(Context context) {
        prefs(context).edit().putBoolean(NOTICE, true).apply();
    }

    // ---- candidates --------------------------------------------------------------------------

    /** Learns a pair now. Returns true when stored; false when invalid, excluded or disabled. */
    static boolean observe(Context context, String from, String to) {
        return observe(context, from, to, System.currentTimeMillis());
    }

    static boolean observe(Context context, String from, String to, long now) {
        if (!enabled(context)) return false;
        String[] pair = vet(from, to);
        if (pair == null) return false;
        synchronized (LOCK) {
            if (readExcluded(context, EXCLUDED).contains(pair[0])
                    || readExcluded(context, IGNORED_PAIRS).contains(pair[0] + "\t" + pair[1])) return false;
            List<Candidate> items = read(context);
            boolean found = false;
            for (int i = 0; i < items.size(); i++) {
                Candidate c = items.get(i);
                if (c.from.equals(pair[0]) && c.to.equals(pair[1])) {
                    items.set(i, new Candidate(c.from, c.to, c.count + 1, c.firstSeen, now));
                    found = true;
                    break;
                }
            }
            if (!found) {
                if (items.size() >= MAX_CANDIDATES) items.remove(weakest(items));
                items.add(new Candidate(pair[0], pair[1], 1, now, now));
            }
            write(context, items);
        }
        return true;
    }

    /** DOROK Ext.fixAfterKey and Typo.addPair, backed by this app's private candidate store. */
    static void recordRetype(Context context, FixLearn.Result result) {
        if (!result.touches.isEmpty() && Calib.isOn(context)) {
            List<Calib.Learned> samples = new ArrayList<>(result.touches.size());
            for (FixLearn.Learned l : result.touches)
                samples.add(new Calib.Learned(l.want, l.pressed, l.dx, l.dy, l.error));
            Calib.addLearned(context, samples);
        }
        if (result.typo == null) return;
        String original = TypingOptions.normalize(result.typo);
        String corrected = TypingOptions.normalize(result.right);
        synchronized (LOCK) {
            if (readExcluded(context, EXCLUDED).contains(original)
                    || readExcluded(context, IGNORED_PAIRS).contains(original + "\t" + corrected)) return;
        }
        Coverage coverage = new Coverage(context);
        List<String[]> parts = LearnedCorrectionParts.split(original, corrected);
        if (parts.size() == 1 && coverage.handles(original, corrected)) return;
        for (String[] part : parts) {
            String from = TypingOptions.normalize(part[0]), to = TypingOptions.normalize(part[1]);
            if (from.length() >= 2 && !coverage.handles(from, to)) observe(context, from, to);
        }
    }

    private static final class Coverage {
        private final Map<String, String> personal, recommended;
        private final Set<String> registeredParts = new HashSet<>();
        private final boolean bottom;
        private final SpellCatalog spelling;

        Coverage(Context context) {
            personal = TypingOptions.rules(context);
            recommended = RecommendedCorrections.activePatterns(TypingOptions.excludedRecommendations(context));
            bottom = TypingOptions.autoCorrect(context);
            spelling = SpellBook.catalog(context);
            personal.forEach(this::rememberParts);
            for (SpellCatalog.Rule rule : spelling.rules()) {
                for (int i = 0; i < rule.wrongs.size(); i++)
                    rememberParts(rule.wrongs.get(i), rule.rights.get(i));
            }
        }

        private void rememberParts(String from, String to) {
            if (from.equals(to)) return;
            for (String[] part : LearnedCorrectionParts.split(from, to))
                registeredParts.add(TypingOptions.normalize(part[0]) + "\t" + TypingOptions.normalize(part[1]));
        }

        boolean handles(String from, String to) {
            if (personal.containsKey(from) || registeredParts.contains(from + "\t" + to)
                    || CorrectionBatch.apply(from, personal).text.equals(to)
                    || CorrectionBatch.apply(from, recommended).text.equals(to)
                    || (bottom && LearnedCorrectionParts.bottomKeyCorrection(from, to))) return true;
            SpellCatalog.Result match = spelling.match(from, id -> true);
            return match != null && match.replacement.equals(to);
        }
    }

    static List<Candidate> pending(Context context) {
        Coverage coverage = new Coverage(context);
        List<Candidate> candidates = new ArrayList<>(list(context, Order.COUNT));
        candidates.removeIf(c -> coverage.handles(c.from, c.to));
        return candidates;
    }

    /** Snapshot copy, sorted. COUNT: most frequent first; RECENT: newest first; ALPHABET: by source. */
    static List<Candidate> list(Context context, Order order) {
        List<Candidate> items;
        synchronized (LOCK) { items = read(context); }
        Comparator<Candidate> byAlpha = (a, b) -> {
            int c = a.from.compareTo(b.from);
            return c != 0 ? c : a.to.compareTo(b.to);
        };
        Comparator<Candidate> cmp;
        switch (order) {
            case RECENT:
                cmp = (a, b) -> a.lastSeen != b.lastSeen ? Long.compare(b.lastSeen, a.lastSeen) : byAlpha.compare(a, b);
                break;
            case ALPHABET:
                cmp = byAlpha;
                break;
            default:
                cmp = (a, b) -> a.count != b.count ? Integer.compare(b.count, a.count)
                        : a.lastSeen != b.lastSeen ? Long.compare(b.lastSeen, a.lastSeen) : byAlpha.compare(a, b);
        }
        Collections.sort(items, cmp);
        return Collections.unmodifiableList(items);
    }

    static int count(Context context) {
        synchronized (LOCK) { return read(context).size(); }
    }

    /** Deletes one pair; true if it existed. */
    static boolean delete(Context context, String from, String to) {
        List<String[]> one = new ArrayList<>();
        one.add(new String[]{from, to});
        return deleteMany(context, one) > 0;
    }

    /** Bulk delete of {from, to} pairs. Returns how many were removed. */
    static int deleteMany(Context context, Collection<String[]> pairs) {
        synchronized (LOCK) {
            List<Candidate> items = read(context);
            int removed = 0;
            for (String[] p : pairs) {
                if (p == null || p.length < 2) continue;
                for (Iterator<Candidate> it = items.iterator(); it.hasNext(); ) {
                    Candidate c = it.next();
                    if (c.from.equals(p[0]) && c.to.equals(p[1])) { it.remove(); removed++; break; }
                }
            }
            if (removed > 0) write(context, items);
            return removed;
        }
    }

    /** Bulk delete of candidate snapshots from {@link #list}. */
    static int deleteCandidates(Context context, Collection<Candidate> candidates) {
        List<String[]> pairs = new ArrayList<>();
        for (Candidate c : candidates) pairs.add(new String[]{c.from, c.to});
        return deleteMany(context, pairs);
    }

    static void clear(Context context) {
        synchronized (LOCK) { prefs(context).edit().remove(ITEMS).commit(); }
    }

    // ---- exclusions --------------------------------------------------------------------------

    /** Never learn this source word again and drop its current candidates. */
    static boolean exclude(Context context, String from) {
        String word = TypingOptions.normalize(from);
        if (word.isEmpty() || word.indexOf(' ') >= 0 || word.codePointCount(0, word.length()) > MAX_WORD) return false;
        synchronized (LOCK) {
            List<String> excluded = readExcluded(context, EXCLUDED);
            if (!excluded.contains(word)) {
                if (excluded.size() >= MAX_EXCLUDED) excluded.remove(0);
                excluded.add(word);
                writeExcluded(context, EXCLUDED, excluded);
            }
            List<Candidate> items = read(context);
            boolean changed = false;
            for (Iterator<Candidate> it = items.iterator(); it.hasNext(); ) {
                if (it.next().from.equals(word)) { it.remove(); changed = true; }
            }
            if (changed) write(context, items);
        }
        return true;
    }

    static boolean include(Context context, String from) {
        return removeExclusion(context, EXCLUDED, TypingOptions.normalize(from));
    }

    private static boolean removeExclusion(Context context, String pref, String key) {
        synchronized (LOCK) {
            List<String> excluded = readExcluded(context, pref);
            boolean removed = excluded.remove(key);
            if (removed) writeExcluded(context, pref, excluded);
            return removed;
        }
    }

    /** Excluded source words, sorted. */
    static List<String> excluded(Context context) {
        List<String> list;
        synchronized (LOCK) { list = readExcluded(context, EXCLUDED); }
        Collections.sort(list);
        return Collections.unmodifiableList(list);
    }

    // ---- registering as rules ----------------------------------------------------------------

    /** Registers a candidate as a user rule (single click). On success the candidate is removed. */
    static TypingOptions.Result register(Context context, String from, String to) {
        TypingOptions.Result result = TypingOptions.addRule(context, from, to);
        if (result.ok()) delete(context, from, to);
        return result;
    }

    /**
     * Registers every candidate seen at least {@code minCount} times. When one source has several
     * fixes, the most frequent wins. Sources that already have a rule are skipped.
     * Returns the number of rules added.
     */
    static int promote(Context context, int minCount) {
        Map<String, String> existing = TypingOptions.rules(context);
        List<Candidate> sorted = list(context, Order.COUNT);
        List<String> done = new ArrayList<>();
        int added = 0;
        for (Candidate c : sorted) {
            if (c.count < Math.max(1, minCount) || done.contains(c.from) || existing.containsKey(c.from)) continue;
            done.add(c.from);
            if (TypingOptions.addRule(context, c.from, c.to) == TypingOptions.Result.ADDED) {
                added++;
                delete(context, c.from, c.to);
            } else if (TypingOptions.rules(context).size() >= TypingOptions.MAX_RULES) {
                break;
            }
        }
        return added;
    }

    // ---- automatic correction statistics -----------------------------------------------------

    static void recordAutoCorrection(Context context) {
        recordAutoCorrection(context, System.currentTimeMillis());
    }

    /** Counts one applied automatic correction; only totals per month are kept. */
    static void recordAutoCorrection(Context context, long now) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            TreeMap<String, Integer> months = readMonths(context);
            String key = month(now);
            Integer old = months.get(key);
            months.put(key, old == null ? 1 : old + 1);
            while (months.size() > MAX_MONTHS) months.pollFirstEntry();
            JSONObject json = new JSONObject();
            try {
                for (Map.Entry<String, Integer> e : months.entrySet()) json.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) { }
            p.edit().putLong(AUTO_TOTAL, p.getLong(AUTO_TOTAL, 0) + 1)
                    .putString(AUTO_MONTHS, json.toString()).commit();
        }
    }

    static long autoCorrectionTotal(Context context) {
        return prefs(context).getLong(AUTO_TOTAL, 0);
    }

    static int autoCorrectionsInMonth(Context context, long when) {
        Integer n;
        synchronized (LOCK) { n = readMonths(context).get(month(when)); }
        return n == null ? 0 : n;
    }

    /** Month key "yyyy-MM" (UTC) to count, oldest first. */
    static Map<String, Integer> monthlyStats(Context context) {
        synchronized (LOCK) { return Collections.unmodifiableMap(readMonths(context)); }
    }

    static void resetStats(Context context) {
        synchronized (LOCK) { prefs(context).edit().remove(AUTO_TOTAL).remove(AUTO_MONTHS).commit(); }
    }


    // DOROK Typo stores an ignored pair as typo + tab + right. Version 0.4 stored source words.

    static boolean ignore(Context context, String from) { return exclude(context, from); }

    static void ignorePair(Context context, String from, String to) {
        String[] pair = vet(from, to);
        if (pair == null) return;
        synchronized (LOCK) {
            List<String> ignored = readExcluded(context, IGNORED_PAIRS);
            String key = pair[0] + "\t" + pair[1];
            if (!ignored.contains(key)) ignored.add(key);
            List<Candidate> items = read(context);
            items.removeIf(c -> c.from.equals(pair[0]) && c.to.equals(pair[1]));
            prefs(context).edit().putString(IGNORED_PAIRS, new JSONArray(ignored).toString())
                    .putString(ITEMS, encodeItems(items)).apply();
        }
    }

    static boolean unignore(Context context, String key) {
        return key != null && key.indexOf('\t') >= 0
                ? removeExclusion(context, IGNORED_PAIRS, key) : include(context, key);
    }

    static List<String> ignored(Context context) {
        synchronized (LOCK) {
            List<String> keys = readExcluded(context, EXCLUDED);
            keys.addAll(readExcluded(context, IGNORED_PAIRS));
            Collections.sort(keys);
            return Collections.unmodifiableList(keys);
        }
    }

    // ---- rule usage and completed words ------------------------------------------------------

    /** Usage of one rule source. lastUsed is 0 when never used; last30 covers the last 30 days. */
    static final class RuleUsage {
        final String from;
        final int total, last30;
        final long lastUsed;
        RuleUsage(String from, int total, int last30, long lastUsed) {
            this.from = from; this.total = total; this.last30 = last30; this.lastUsed = lastUsed;
        }
    }

    /** Corrections and completed words in one month; per1000 is 0 when no words were counted. */
    static final class MonthRate {
        final String month;
        final int corrections, words;
        final double per1000;
        MonthRate(String month, int corrections, int words) {
            this.month = month; this.corrections = corrections; this.words = words;
            this.per1000 = words > 0 ? corrections * 1000.0 / words : 0;
        }
    }

    /** Applied automatic correction of the rule with this source; also counts toward the stats. */
    static void recordAutoCorrection(Context context, String ruleFrom) {
        recordAutoCorrection(context, ruleFrom, System.currentTimeMillis());
    }

    static void recordAutoCorrection(Context context, String ruleFrom, long now) {
        recordAutoCorrection(context, now);
        if (ruleFrom == null || ruleFrom.isEmpty()) return;
        synchronized (LOCK) {
            JSONObject all = readUsage(context);
            try {
                JSONObject u = all.optJSONObject(ruleFrom);
                if (u == null) {
                    if (all.length() >= MAX_USAGE_RULES) {
                        String drop = null;
                        long oldest = Long.MAX_VALUE;
                        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                            String k = it.next();
                            long l = all.getJSONObject(k).optLong("l", 0);
                            if (l < oldest) { oldest = l; drop = k; }
                        }
                        if (drop != null) all.remove(drop);
                    }
                    u = new JSONObject();
                    all.put(ruleFrom, u);
                }
                u.put("t", u.optInt("t", 0) + 1);
                u.put("l", now);
                JSONObject days = u.optJSONObject("d");
                if (days == null) days = new JSONObject();
                String today = Long.toString(now / DAY);
                days.put(today, days.optInt(today, 0) + 1);
                for (Iterator<String> it = days.keys(); it.hasNext(); ) {
                    if (now / DAY - Long.parseLong(it.next()) > 31) it.remove();
                }
                u.put("d", days);
            } catch (JSONException | NumberFormatException ignored) { return; }
            prefs(context).edit().putString(USAGE, all.toString()).commit();
        }
    }

    static RuleUsage ruleUsage(Context context, String ruleFrom, long now) {
        JSONObject all;
        synchronized (LOCK) { all = readUsage(context); }
        return usageOf(all, ruleFrom, now);
    }

    /** Usage for every rule that was ever applied, most used first. */
    static List<RuleUsage> ruleUsages(Context context, long now) {
        JSONObject all;
        synchronized (LOCK) { all = readUsage(context); }
        List<RuleUsage> out = new ArrayList<>();
        for (Iterator<String> it = all.keys(); it.hasNext(); ) out.add(usageOf(all, it.next(), now));
        Collections.sort(out, (a, b) -> a.total != b.total ? Integer.compare(b.total, a.total)
                : a.from.compareTo(b.from));
        return Collections.unmodifiableList(out);
    }

    /** Forget usage of a rule, e.g. after the rule is deleted. */
    static void forgetRuleUsage(Context context, String ruleFrom) {
        synchronized (LOCK) {
            JSONObject all = readUsage(context);
            if (all.has(ruleFrom)) {
                all.remove(ruleFrom);
                prefs(context).edit().putString(USAGE, all.toString()).commit();
            }
        }
    }

    private static RuleUsage usageOf(JSONObject all, String from, long now) {
        JSONObject u = all.optJSONObject(from);
        if (u == null) return new RuleUsage(from, 0, 0, 0);
        int last30 = 0;
        JSONObject days = u.optJSONObject("d");
        if (days != null) {
            for (Iterator<String> it = days.keys(); it.hasNext(); ) {
                String k = it.next();
                try {
                    long age = now / DAY - Long.parseLong(k);
                    if (age >= 0 && age < 30) last30 += days.optInt(k, 0);
                } catch (NumberFormatException ignored) { }
            }
        }
        return new RuleUsage(from, u.optInt("t", 0), last30, u.optLong("l", 0));
    }

    private static JSONObject readUsage(Context context) {
        String raw = prefs(context).getString(USAGE, null);
        if (raw == null) return new JSONObject();
        try { return new JSONObject(raw); } catch (JSONException e) { return new JSONObject(); }
    }

    /** Count one finished word (space, punctuation, enter). Only a per-month number is kept. */
    static void recordCompletedWord(Context context) {
        recordCompletedWord(context, System.currentTimeMillis());
    }

    static void recordCompletedWord(Context context, long now) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            TreeMap<String, Integer> months = readMonths(context, WORD_MONTHS);
            String key = month(now);
            Integer old = months.get(key);
            months.put(key, old == null ? 1 : old + 1);
            while (months.size() > MAX_MONTHS) months.pollFirstEntry();
            JSONObject json = new JSONObject();
            try {
                for (Map.Entry<String, Integer> e : months.entrySet()) json.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) { }
            p.edit().putLong(WORD_TOTAL, p.getLong(WORD_TOTAL, 0) + 1)
                    .putString(WORD_MONTHS, json.toString()).commit();
        }
    }

    static long completedWordsTotal(Context context) {
        return prefs(context).getLong(WORD_TOTAL, 0);
    }

    /** This month and the previous calendar month (UTC), corrections per 1,000 completed words. */
    static MonthRate[] monthComparison(Context context, long now) {
        int prevDays = 0;
        long earlier = now;
        String current = month(now);
        // step back whole days until the month key changes; at most 31 steps
        while (prevDays++ < 32 && month(earlier).equals(current)) earlier -= DAY;
        String previous = month(earlier);
        TreeMap<String, Integer> fixes, words;
        synchronized (LOCK) {
            fixes = readMonths(context, AUTO_MONTHS);
            words = readMonths(context, WORD_MONTHS);
        }
        return new MonthRate[]{
                new MonthRate(current, nz(fixes.get(current)), nz(words.get(current))),
                new MonthRate(previous, nz(fixes.get(previous)), nz(words.get(previous)))};
    }

    private static int nz(Integer v) { return v == null ? 0 : v; }

    static void resetUsage(Context context) {
        synchronized (LOCK) {
            prefs(context).edit().remove(USAGE).remove(WORD_MONTHS).remove(WORD_TOTAL).commit();
        }
    }

    private static String month(long when) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(when));
    }

    // ---- vetting -----------------------------------------------------------------------------

    /**
     * Returns normalized {from, to} when the pair is a safe near-neighbor typo fix, else null:
     * short Hangul-only words, small jamo-level edit, no emoticon jamo (ㅠㅠ, ㅜㅜ, ㅋㅋ ...),
     * valid as a {@link TypingOptions} rule.
     */
    static String[] vet(String rawFrom, String rawTo) {
        if (rawFrom == null || rawTo == null) return null;
        String from = TypingOptions.normalize(rawFrom);
        String to = TypingOptions.normalize(rawTo);
        if (TypingOptions.validate(from, to) != null) return null;
        if (!plainHangul(from) || !plainHangul(to)) return null;
        int fl = from.codePointCount(0, from.length());
        int tl = to.codePointCount(0, to.length());
        if (fl > MAX_WORD || tl > MAX_WORD || Math.abs(fl - tl) > 1) return null;
        int distance = distance(jamo(from), jamo(to));
        if (distance < 1 || distance > 2) return null;
        return new String[]{from, to};
    }

    /**
     * Stricter than {@link #vet}: the pair must be explainable as one finger slip, i.e. the same
     * key sequence on the 2-set layout except for one key replaced by a physically adjacent key
     * (or its shifted twin). Everything else, such as 자이→자오 or other spelling rewrites, is not
     * learned from ordinary typing. Whole words are stored; the unchanged rest is the anchor.
     */
    static String[] vetTouch(String from, String to) {
        String[] pair = vet(from, to);
        if (pair == null) return null;
        List<Character> a = keys(pair[0]), b = keys(pair[1]);
        if (a.size() != b.size()) return null;
        int diff = -1;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals(b.get(i))) continue;
            if (diff >= 0) return null;
            diff = i;
        }
        if (diff < 0 || !adjacent(a.get(diff), b.get(diff))) return null;
        return pair;
    }

    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String[] JONG = {"", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ",
            "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ", "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ",
            "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"};
    private static final String[][] COMPOUND = {{"ㅘ", "ㅗㅏ"}, {"ㅙ", "ㅗㅐ"}, {"ㅚ", "ㅗㅣ"},
            {"ㅝ", "ㅜㅓ"}, {"ㅞ", "ㅜㅔ"}, {"ㅟ", "ㅜㅣ"}, {"ㅢ", "ㅡㅣ"}};
    private static final String[] ROWS = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final double[] ROW_OFFSET = {0, 0.25, 0.75};
    private static final String SHIFTED = "ㄲㄸㅃㅆㅉㅒㅖ";
    private static final String SHIFT_BASE = "ㄱㄷㅂㅅㅈㅐㅔ";

    /** Key presses on the 2-set layout, as compatibility jamo (shifted forms kept distinct). */
    private static List<Character> keys(String word) {
        List<Character> out = new ArrayList<>();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c >= 0xac00 && c <= 0xd7a3) {
                int s = c - 0xac00;
                out.add(CHO.charAt(s / 588));
                String medial = String.valueOf(JUNG.charAt((s % 588) / 28));
                for (String[] m : COMPOUND) if (m[0].equals(medial)) medial = m[1];
                for (int k = 0; k < medial.length(); k++) out.add(medial.charAt(k));
                String tail = JONG[s % 28];
                for (int k = 0; k < tail.length(); k++) out.add(tail.charAt(k));
            } else {
                out.add(c);
            }
        }
        return out;
    }

    private static double[] position(char jamo) {
        int shift = SHIFTED.indexOf(jamo);
        char base = shift >= 0 ? SHIFT_BASE.charAt(shift) : jamo;
        for (int r = 0; r < ROWS.length; r++) {
            int x = ROWS[r].indexOf(base);
            if (x >= 0) return new double[]{x + ROW_OFFSET[r], r};
        }
        return null;
    }

    private static boolean adjacent(char a, char b) {
        double[] p = position(a), q = position(b);
        if (p == null || q == null) return false;
        return Math.hypot(p[0] - q[0], p[1] - q[1]) <= 1.3;
    }

    private static boolean plainHangul(String text) {
        boolean syllable = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0xac00 && c <= 0xd7a3) {
                syllable = true;
            } else if (c >= 0x3131 && c <= 0x3163) {
                // lone jamo allowed (e.g. 고ㅓ) except emoticon letters
                if (c == 'ㅠ' || c == 'ㅜ' || c == 'ㅋ' || c == 'ㅎ' || c == 'ㅡ') return false;
            } else {
                return false;
            }
        }
        return syllable;
    }

    private static List<Integer> jamo(String text) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0xac00 && c <= 0xd7a3) {
                int s = c - 0xac00;
                out.add(0x1100 + s / 588);
                out.add(0x1161 + (s % 588) / 28);
                int tail = s % 28;
                if (tail != 0) out.add(0x11a7 + tail);
            } else {
                out.add((int) c);
            }
        }
        return out;
    }

    private static int distance(List<Integer> a, List<Integer> b) {
        int[] prev = new int[b.size() + 1];
        for (int j = 0; j <= b.size(); j++) prev[j] = j;
        for (int i = 1; i <= a.size(); i++) {
            int[] cur = new int[b.size() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.size(); j++) {
                int cost = a.get(i - 1).equals(b.get(j - 1)) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            prev = cur;
        }
        return prev[b.size()];
    }

    // ---- transient tracker -------------------------------------------------------------------

    /**
     * Per-field, in-memory observer for the delete-and-retype pattern. Keeps at most one word and
     * is never persisted. Call from the correction session:
     * <pre>
     *   onDelete(wordBeforeDelete, ownTyped)   each time the user deletes inside a word
     *   onWordEnd(context, finalWord)          when the word is finished (space/punctuation)
     *   onCursorJump() / reset()               selection moved, field changed, composition cancelled
     *   setEligible(false)                     password/sensitive/non-plain field
     * </pre>
     */
    static final class Tracker {
        private boolean eligible = true;
        private boolean tainted;
        private String original;

        void setEligible(boolean value) {
            eligible = value;
            if (!value) reset();
        }

        boolean eligible() { return eligible; }

        /**
         * @param wordBeforeDelete the whole current word as it was before this delete
         * @param ownTyped true only if every character was typed by the user (not a paste,
         *                 suggestion, auto-correction or rule output)
         */
        void onDelete(String wordBeforeDelete, boolean ownTyped) {
            if (!eligible || wordBeforeDelete == null || wordBeforeDelete.isEmpty()) return;
            if (!ownTyped) { tainted = true; original = null; return; }
            if (original == null && !tainted) original = wordBeforeDelete;
        }

        void onCursorJump() { reset(); }

        void reset() {
            original = null;
            tainted = false;
        }

        /** Vetted {from, to} for this edit without storing it, or null. Does not reset. */
        String[] peek(String finalWord) {
            if (!eligible || tainted || original == null || finalWord == null) return null;
            return vetTouch(original, finalWord);
        }

        /** Finishes the word: learns the pair if valid, then resets. Returns the pair or null. */
        String[] onWordEnd(Context context, String finalWord) {
            String[] pair = peek(finalWord);
            reset();
            if (pair != null && observe(context, pair[0], pair[1])) return pair;
            return null;
        }
    }

    // ---- storage -----------------------------------------------------------------------------

    private static List<Candidate> read(Context context) {
        List<Candidate> out = new ArrayList<>();
        String raw = prefs(context).getString(ITEMS, null);
        if (raw == null) return out;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length() && out.size() < MAX_CANDIDATES; i++) {
                JSONObject o = array.getJSONObject(i);
                String[] pair = vet(o.getString("f"), o.getString("t"));
                if (pair == null || !pair[0].equals(o.getString("f")) || !pair[1].equals(o.getString("t"))) continue;
                out.add(new Candidate(pair[0], pair[1], Math.max(1, o.optInt("n", 1)),
                        o.optLong("a", 0), o.optLong("b", 0)));
            }
        } catch (JSONException e) {
            out.clear();
        }
        if (!prefs(context).getBoolean(PARTS_FORMAT, false)) {
            Map<String, Candidate> parts = new LinkedHashMap<>();
            for (Candidate c : out) {
                for (String[] part : LearnedCorrectionParts.split(c.from, c.to)) {
                    String[] pair = vet(part[0], part[1]);
                    if (pair == null) continue;
                    String key = pair[0] + "\t" + pair[1];
                    Candidate previous = parts.get(key);
                    if (previous == null && parts.size() >= MAX_CANDIDATES) continue;
                    parts.put(key, new Candidate(pair[0], pair[1],
                            previous == null ? c.count : Math.max(previous.count, c.count),
                            previous == null ? c.firstSeen : Math.min(previous.firstSeen, c.firstSeen),
                            previous == null ? c.lastSeen : Math.max(previous.lastSeen, c.lastSeen)));
                }
            }
            out = new ArrayList<>(parts.values());
            write(context, out);
        }
        return out;
    }

    private static void write(Context context, List<Candidate> items) {
        prefs(context).edit().putString(ITEMS, encodeItems(items)).putBoolean(PARTS_FORMAT, true).commit();
    }

    private static String encodeItems(List<Candidate> items) {
        JSONArray array = new JSONArray();
        try {
            for (Candidate c : items) {
                array.put(new JSONObject().put("f", c.from).put("t", c.to).put("n", c.count)
                        .put("a", c.firstSeen).put("b", c.lastSeen));
            }
        } catch (JSONException ignored) { }
        return array.toString();
    }

    private static int weakest(List<Candidate> items) {
        int index = 0;
        for (int i = 1; i < items.size(); i++) {
            Candidate a = items.get(i), b = items.get(index);
            if (a.count < b.count || (a.count == b.count && a.lastSeen < b.lastSeen)) index = i;
        }
        return index;
    }

    private static List<String> readExcluded(Context context, String pref) {
        List<String> out = new ArrayList<>();
        String raw = prefs(context).getString(pref, null);
        if (raw == null) return out;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) out.add(array.getString(i));
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }

    private static void writeExcluded(Context context, String pref, List<String> excluded) {
        prefs(context).edit().putString(pref, new JSONArray(excluded).toString()).commit();
    }

    private static TreeMap<String, Integer> readMonths(Context context) {
        return readMonths(context, AUTO_MONTHS);
    }

    private static TreeMap<String, Integer> readMonths(Context context, String name) {
        TreeMap<String, Integer> out = new TreeMap<>();
        String raw = prefs(context).getString(name, null);
        if (raw == null) return out;
        try {
            JSONObject json = new JSONObject(raw);
            for (Iterator<String> it = json.keys(); it.hasNext(); ) {
                String key = it.next();
                int value = json.optInt(key, 0);
                if (key.matches("\\d{4}-\\d{2}") && value > 0) out.put(key, value);
            }
        } catch (JSONException e) {
            out.clear();
        }
        return out;
    }
}
