package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.Normalizer;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Correction options and user-defined correction rules.
 *
 * Options and rule data live in two separate preference files. Rule data holds only what the user
 * typed into the rule editor; no typed text is ever logged or stored here.
 */
final class TypingOptions {
    static final int MAX_RULES = 200;
    static final int MAX_LENGTH = 24;

    /** Outcome of a rule change. Only {@link #ADDED} and {@link #UPDATED} change stored data. */
    enum Result {
        ADDED, UPDATED, REMOVED, EMPTY, SAME, TOO_LONG, SPACE, JAMO_ONLY, CONTROL, COVERED, TOO_MANY, NOT_FOUND, SAVE_FAILED;

        boolean ok() { return this == ADDED || this == UPDATED || this == REMOVED; }
    }

    private static final String OPTIONS_FILE = "typing_options";
    private static final String RULES_FILE = "typing_rules";
    private static final String SUGGESTIONS = "suggestions";
    private static final String AUTO_CORRECT = "auto_correct";
    private static final String PERSONAL_AUTO = "personal_rule_auto";
    private static final String EXCLUDED_RECOMMENDATIONS = "excluded_recommendations";
    private static final Object LOCK = new Object();

    private TypingOptions() {}

    /** Correction option preferences; usable for change listeners. */
    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(OPTIONS_FILE, Context.MODE_PRIVATE);
    }

    /** Rule data preferences. */
    static SharedPreferences rulePrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(RULES_FILE, Context.MODE_PRIVATE);
    }

    static boolean suggestions(Context context) {
        return prefs(context).getBoolean(SUGGESTIONS, true);
    }

    static void setSuggestions(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(SUGGESTIONS, enabled).apply();
    }

    static boolean autoCorrect(Context context) {
        return prefs(context).getBoolean(AUTO_CORRECT, true);
    }

    static void setAutoCorrect(Context context, boolean enabled) {
        SharedPreferences options = prefs(context);
        SharedPreferences.Editor edit = options.edit();
        if (!options.contains(PERSONAL_AUTO)) edit.putBoolean(PERSONAL_AUTO, autoCorrect(context));
        edit.putBoolean(AUTO_CORRECT, enabled).apply();
    }

    static boolean personalRulesEnabled(Context context) {
        return prefs(context).getBoolean(PERSONAL_AUTO, autoCorrect(context));
    }

    static void setPersonalRulesEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(PERSONAL_AUTO, enabled).apply();
    }

    static Set<String> excludedRecommendations(Context context) {
        return new HashSet<>(prefs(context).getStringSet(EXCLUDED_RECOMMENDATIONS, Collections.emptySet()));
    }

    static void setRecommendationEnabled(Context context, String from, boolean enabled) {
        synchronized (LOCK) {
            Set<String> excluded = excludedRecommendations(context);
            if (enabled) excluded.remove(from);
            else excluded.add(from);
            prefs(context).edit().putStringSet(EXCLUDED_RECOMMENDATIONS, excluded).apply();
        }
    }

    /** Snapshot copy of valid rules sorted by source text; never null, never live. */
    static Map<String, String> rules(Context context) {
        Map<String, String> sorted = new TreeMap<>();
        synchronized (LOCK) {
            for (Map.Entry<String, ?> entry : rulePrefs(context).getAll().entrySet()) {
                if (!(entry.getValue() instanceof String)) continue;
                String from = entry.getKey();
                String to = (String) entry.getValue();
                if (validate(from, to) == null && from.equals(normalize(from)) && to.equals(normalize(to))) {
                    sorted.put(from, to);
                }
                if (sorted.size() >= MAX_RULES) break;
            }
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
    }

    static int ruleCount(Context context) {
        return rules(context).size();
    }

    /** Adds a rule, or replaces the target of an existing rule with the same source. */
    static Result addRule(Context context, String from, String to) {
        return save(context, null, from, to);
    }

    /** Atomically replaces {@code oldFrom} with a new pair; fails without change if invalid. */
    static Result editRule(Context context, String oldFrom, String from, String to) {
        return save(context, oldFrom, from, to);
    }

    static Result removeRule(Context context, String from) {
        synchronized (LOCK) {
            SharedPreferences prefs = rulePrefs(context);
            if (from == null || !prefs.contains(from)) return Result.NOT_FOUND;
            if (!prefs.edit().remove(from).commit()) return Result.SAVE_FAILED;
            LearnedTypos.forgetRuleUsage(context, from);
            return Result.REMOVED;
        }
    }

    static void clearRules(Context context) {
        synchronized (LOCK) {
            SharedPreferences prefs = rulePrefs(context);
            Map<String, ?> removed = prefs.getAll();
            if (prefs.edit().clear().commit()) {
                for (String from : removed.keySet()) LearnedTypos.forgetRuleUsage(context, from);
            }
        }
    }

    private static Result save(Context context, String oldFrom, String rawFrom, String rawTo) {
        if (hasControl(rawFrom) || hasControl(rawTo)) return Result.CONTROL;
        String from = normalize(rawFrom);
        String to = normalize(rawTo);
        Result invalid = validate(from, to);
        if (invalid != null) return invalid;
        synchronized (LOCK) {
            SharedPreferences prefs = rulePrefs(context);
            boolean replacing = oldFrom != null && prefs.contains(oldFrom);
            if (oldFrom != null && !replacing) return Result.NOT_FOUND;
            boolean exists = prefs.contains(from);
            int count = rules(context).size();
            // An edit that renames onto another rule merges into it, freeing one slot.
            int after = count + (exists ? 0 : 1) - (replacing && !oldFrom.equals(from) ? 1 : 0);
            if (after > MAX_RULES) return Result.TOO_MANY;
            SharedPreferences.Editor editor = prefs.edit();
            if (replacing && !oldFrom.equals(from)) editor.remove(oldFrom);
            editor.putString(from, to);
            if (!editor.commit()) return Result.SAVE_FAILED;
            if (replacing && !oldFrom.equals(from)) LearnedTypos.forgetRuleUsage(context, oldFrom);
            // A source recreated after an interrupted removal starts with a clean usage history.
            if (!exists) LearnedTypos.forgetRuleUsage(context, from);
            return replacing || exists ? Result.UPDATED : Result.ADDED;
        }
    }

    /** Trims, applies NFC and collapses internal whitespace runs to one space. */
    static String normalize(String text) {
        if (text == null) return "";
        return Normalizer.normalize(text, Normalizer.Form.NFC).trim().replaceAll("\\s+", " ");
    }

    /** Returns null when the pair is valid, otherwise the reason. Expects normalized text. */
    static Result validate(String from, String to) {
        if (from == null || to == null || from.isEmpty() || to.isEmpty()) return Result.EMPTY;
        if (from.codePointCount(0, from.length()) > MAX_LENGTH
                || to.codePointCount(0, to.length()) > MAX_LENGTH) return Result.TOO_LONG;
        if (from.indexOf(' ') >= 0) return Result.SPACE;
        if (hasControl(from) || hasControl(to)) return Result.CONTROL;
        if (from.equals(to)) return Result.SAME;
        if (jamoOnly(from) || jamoOnly(to)) return Result.JAMO_ONLY;
        return null;
    }

    /** Non-whitespace control or invisible characters; checked on raw input because trim() drops them. */
    private static boolean hasControl(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((Character.isISOControl(c) && !Character.isWhitespace(c)) || c == '​' || c == ' ' || c == ' ') return true;
        }
        return false;
    }

    /** True when every character is a Hangul jamo (so a lone consonant or vowel). */
    static boolean jamoOnly(String text) {
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') continue;
            if (!isJamo(c)) return false;
            any = true;
        }
        return any;
    }

    private static boolean isJamo(char c) {
        return (c >= 0x1100 && c <= 0x11ff) || (c >= 0x3130 && c <= 0x318f)
                || (c >= 0xa960 && c <= 0xa97f) || (c >= 0xd7b0 && c <= 0xd7ff);
    }
}
