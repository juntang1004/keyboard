package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Bundled offline Korean spelling catalog ({@code assets/spell.tsv}) with per-rule switches and local usage counts.
 * Everything stays in the private {@code spell_book} preferences; nothing leaves the device.
 */
public final class SpellBook {
    static final String ASSET = "spell.tsv";
    private static final String FILE = "spell_book";
    private static final String ACTIVE = "active";
    private static final String OFF = "off.", AUTO = "auto.", ACCEPTED = "acc.", UNDONE = "undo.", LAST = "last.";
    private static final String MONTH = "m.", DAYS = "day.";
    private static final Pattern DOE_MEASURE = Pattern.compile(
            "(?:^|\\s)(?:\\d+(?:[.,]\\d+)?|한|두|세|네|서|너|석|넉|몇|반|열|스무|다섯|여섯|일곱|여덟|아홉)\\s+되$");
    /** Length of the per-rule daily history. */
    public static final int HISTORY_DAYS = 30;

    private static volatile SpellCatalog catalog;
    private static volatile List<Item> items;
    static LongSupplier clock = System::currentTimeMillis;

    private SpellBook() {
    }

    /** One catalog rule for the settings list. */
    public static final class Item {
        public final String id, display, category;
        /** x exact, w whole word with particles, p prefix, e ending, s substring anywhere in the word. */
        public final char mode;
        /** First wrong/right pair, and "wrong → right" for display. */
        public final String wrong, right, example;
        public final List<String> wrongs, rights;

        Item(SpellCatalog.Rule rule) {
            id = rule.id;
            display = rule.display;
            category = rule.category;
            mode = rule.mode;
            wrongs = rule.wrongs;
            rights = rule.rights;
            wrong = wrongs.get(0);
            right = rights.get(0);
            example = wrong + " → " + right;
        }
    }

    /** A suggested correction for one word. */
    public static final class Match {
        public final String original, replacement;
        public final List<String> ruleIds;

        Match(String original, String replacement, List<String> ruleIds) {
            this.original = original;
            this.replacement = replacement;
            this.ruleIds = ruleIds;
        }
    }

    public static final class Stats {
        public final int accepted, undone;
        /** Accepted within the last 30 calendar days, today included (sum of {@link #daily}). */
        public final int last30;
        /** Accepted per calendar day in the device time zone: index 0 is today, 29 is 29 days ago. */
        public final int[] daily;
        /** 0 when never accepted. */
        public final long lastAcceptedMillis;
        public final boolean enabled, autoDisabled;

        Stats(int accepted, int undone, int[] daily, long lastAcceptedMillis, boolean enabled, boolean autoDisabled) {
            this.accepted = accepted;
            this.undone = undone;
            this.daily = daily;
            int sum = 0;
            for (int d : daily) sum += d;
            this.last30 = sum;
            this.lastAcceptedMillis = lastAcceptedMillis;
            this.enabled = enabled;
            this.autoDisabled = autoDisabled;
        }
    }

    public static final class Summary {
        public final int total, enabled, disabled, autoDisabled, accepted;
        /** Accepted over all rules within the last 30 days. */
        public final int last30;

        Summary(int total, int enabled, int disabled, int autoDisabled, int accepted, int last30) {
            this.last30 = last30;
            this.total = total;
            this.enabled = enabled;
            this.disabled = disabled;
            this.autoDisabled = autoDisabled;
            this.accepted = accepted;
        }
    }

    public static final class Month {
        /** "yyyy-MM" in the device time zone. */
        public final String yearMonth;
        public final int accepted, words;
        /** Accepted corrections per 1000 counted words; 0 when no words were counted. */
        public final double perThousand;

        Month(String yearMonth, int accepted, int words) {
            this.yearMonth = yearMonth;
            this.accepted = accepted;
            this.words = words;
            this.perThousand = words == 0 ? 0 : accepted * 1000.0 / words;
        }
    }

    // --- catalog -----------------------------------------------------------------------------------------------

    static SpellCatalog catalog(Context context) {
        SpellCatalog c = catalog;
        if (c != null) return c;
        synchronized (SpellBook.class) {
            if (catalog == null) {
                SpellCatalog loaded;
                try (InputStream in = context.getAssets().open(ASSET)) {
                    loaded = SpellCatalog.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    loaded = SpellCatalog.EMPTY;
                }
                migrateShipGroup(context);
                useCatalog(loaded);
            }
            return catalog;
        }
    }

    /** Replaces the cached catalog (tests). */
    static synchronized void useCatalog(SpellCatalog c) {
        List<Item> list = new ArrayList<>();
        if (c != null) for (SpellCatalog.Rule rule : c.rules()) list.add(new Item(rule));
        items = Collections.unmodifiableList(list);
        catalog = c;
    }

    public static List<Item> items(Context context) {
        catalog(context);
        return items;
    }

    // --- switches ----------------------------------------------------------------------------------------------

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static void migrateShipGroup(Context context) {
        SharedPreferences p = prefs(context);
        String marker = "split_ship_group";
        if (p.getBoolean(marker, false)) return;

        // The original family ID stays with 리더십. Carry its switch over to the new items once.
        String legacy = "{리더|파트너|멤버|스폰서|인턴|챔피언}쉽";
        SharedPreferences.Editor edit = p.edit().putBoolean(marker, true);
        if (p.getBoolean(OFF + legacy, false)) {
            boolean autoDisabled = p.getBoolean(AUTO + legacy, false);
            for (String id : new String[]{"파트너쉽", "멤버쉽", "스폰서쉽", "인턴쉽", "챔피언쉽"}) {
                edit.putBoolean(OFF + id, true);
                if (autoDisabled) edit.putBoolean(AUTO + id, true);
            }
        }
        edit.apply();
    }

    public static boolean active(Context context) {
        return prefs(context).getBoolean(ACTIVE, true);
    }

    public static void setActive(Context context, boolean active) {
        prefs(context).edit().putBoolean(ACTIVE, active).apply();
    }

    public static boolean automatic(Context context) {
        return prefs(context).getBoolean("automatic", true);
    }

    public static void setAutomatic(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("automatic", enabled).apply();
    }

    public static boolean enabled(Context context, String id) {
        return !prefs(context).getBoolean(OFF + id, false);
    }

    public static boolean autoDisabled(Context context, String id) {
        return prefs(context).getBoolean(AUTO + id, false);
    }

    /** Turning a rule on also clears its automatic-disable mark. */
    public static void setEnabled(Context context, String id, boolean enabled) {
        setEnabled(context, Collections.singletonList(id), enabled);
    }

    static void setEnabled(Context context, List<String> ids, boolean enabled) {
        SharedPreferences.Editor edit = prefs(context).edit();
        for (String id : ids) {
            if (enabled) edit.remove(OFF + id).remove(AUTO + id);
            else edit.putBoolean(OFF + id, true);
        }
        edit.apply();
    }

    public static void enableAll(Context context) {
        SharedPreferences.Editor edit = prefs(context).edit();
        for (String key : prefs(context).getAll().keySet()) {
            if (key.startsWith(OFF) || key.startsWith(AUTO)) edit.remove(key);
        }
        edit.apply();
    }

    /**
     * Clears per-rule counts, 30-day histories and monthly accepted totals. Switches and the monthly word
     * denominators are kept.
     */
    public static void clearStats(Context context) {
        SharedPreferences.Editor edit = prefs(context).edit();
        for (String key : prefs(context).getAll().keySet()) {
            if (key.startsWith(ACCEPTED) || key.startsWith(UNDONE) || key.startsWith(LAST) || key.startsWith(DAYS)
                    || (key.startsWith(MONTH) && key.endsWith(".a"))) {
                edit.remove(key);
            }
        }
        edit.apply();
    }

    // --- statistics --------------------------------------------------------------------------------------------

    public static Stats stats(Context context, String id) {
        SharedPreferences p = prefs(context);
        return new Stats(p.getInt(ACCEPTED + id, 0), p.getInt(UNDONE + id, 0),
                daily(p.getString(DAYS + id, ""), today()), p.getLong(LAST + id, 0),
                !p.getBoolean(OFF + id, false), p.getBoolean(AUTO + id, false));
    }

    public static Summary summary(Context context) {
        SharedPreferences p = prefs(context);
        int total = 0, disabled = 0, auto = 0, accepted = 0, last30 = 0;
        long today = today();
        for (Item item : items(context)) {
            for (int d : daily(p.getString(DAYS + item.id, ""), today)) last30 += d;
            total++;
            if (p.getBoolean(OFF + item.id, false)) disabled++;
            if (p.getBoolean(AUTO + item.id, false)) auto++;
            accepted += p.getInt(ACCEPTED + item.id, 0);
        }
        return new Summary(total, total - disabled, disabled, auto, accepted, last30);
    }

    public static Month month(Context context) {
        String ym = yearMonth();
        SharedPreferences p = prefs(context);
        return new Month(ym, p.getInt(MONTH + ym + ".a", 0), p.getInt(MONTH + ym + ".w", 0));
    }

    /** Every month with recorded activity, newest first. */
    public static List<Month> months(Context context) {
        SharedPreferences p = prefs(context);
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(MONTH) || key.length() < MONTH.length() + 9) continue;
            String ym = key.substring(MONTH.length(), MONTH.length() + 7);
            if (!keys.contains(ym)) keys.add(ym);
        }
        Collections.sort(keys, Collections.reverseOrder());
        List<Month> months = new ArrayList<>();
        for (String ym : keys) months.add(new Month(ym, p.getInt(MONTH + ym + ".a", 0), p.getInt(MONTH + ym + ".w", 0)));
        return months;
    }

    // --- editor ------------------------------------------------------------------------------------------------

    /** Correction for a finished word, or null when the book is off or no enabled rule applies. */
    public static Match suggest(Context context, String word) {
        if (word == null || word.isEmpty() || !active(context)) return null;
        SharedPreferences p = prefs(context);
        SpellCatalog.Result r = catalog(context).match(word, id -> !p.getBoolean(OFF + id, false));
        return r == null ? null : new Match(r.original, r.replacement, r.ruleIds);
    }

    static Match suggestSentenceEnd(Context context, String text) {
        if (!active(context)) return null;
        SharedPreferences p = prefs(context);
        SpellCatalog.Result result = catalog(context).matchSentenceEnd(text, id -> !p.getBoolean(OFF + id, false));
        if (result == null || ("되".equals(result.original) && DOE_MEASURE.matcher(text).find())) return null;
        return new Match(result.original, result.replacement, result.ruleIds);
    }

    public static void accepted(Context context, Match match) {
        if (match == null) return;
        SharedPreferences p = prefs(context);
        long now = clock.getAsLong();
        String monthKey = MONTH + yearMonth() + ".a";
        SharedPreferences.Editor edit = p.edit();
        long today = today();
        for (String id : match.ruleIds) {
            edit.putInt(ACCEPTED + id, p.getInt(ACCEPTED + id, 0) + 1).putLong(LAST + id, now)
                    .putString(DAYS + id, addDay(p.getString(DAYS + id, ""), today));
        }
        edit.putInt(monthKey, p.getInt(monthKey, 0) + 1).apply();
    }

    /** Dorok Spell.undo reverts this edit. The user's switches and older disable marks survive it. */
    public static void undone(Context context, Match match) {
        if (match == null) return;
        SharedPreferences p = prefs(context);
        SharedPreferences.Editor edit = p.edit();
        for (String id : match.ruleIds) {
            edit.putInt(UNDONE + id, p.getInt(UNDONE + id, 0) + 1);
        }
        edit.apply();
    }

    /** Adds one finished word to this month's denominator. */
    public static void countedWord(Context context) {
        SharedPreferences p = prefs(context);
        String key = MONTH + yearMonth() + ".w";
        p.edit().putInt(key, p.getInt(key, 0) + 1).apply();
    }

    private static long today() {
        return Instant.ofEpochMilli(clock.getAsLong()).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay();
    }

    /** History format: "epochDay:count" entries joined by ';', only the last 30 days kept. */
    static int[] daily(String history, long today) {
        int[] days = new int[HISTORY_DAYS];
        if (history == null || history.isEmpty()) return days;
        for (String entry : history.split(";")) {
            int colon = entry.indexOf(':');
            if (colon <= 0) continue;
            try {
                long age = today - Long.parseLong(entry.substring(0, colon));
                int count = Integer.parseInt(entry.substring(colon + 1));
                if (age >= 0 && age < HISTORY_DAYS && count > 0) days[(int) age] += count;
            } catch (NumberFormatException ignored) {
                // skip a corrupt entry
            }
        }
        return days;
    }

    static String addDay(String history, long today) {
        int[] days = daily(history, today);
        days[0]++;
        StringBuilder out = new StringBuilder();
        for (int age = 0; age < HISTORY_DAYS; age++) {
            if (days[age] == 0) continue;
            if (out.length() > 0) out.append(';');
            out.append(today - age).append(':').append(days[age]);
        }
        return out.toString();
    }

    private static String yearMonth() {
        return YearMonth.from(Instant.ofEpochMilli(clock.getAsLong()).atZone(ZoneId.systemDefault())).toString();
    }
}
