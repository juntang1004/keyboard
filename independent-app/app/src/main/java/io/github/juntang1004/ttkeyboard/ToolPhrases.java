package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ToolPhrases {
    static final String FILE = "tool_phrases";
    static final int PAGES = 4, SLOTS_PER_PAGE = 9;
    private static final String SLOTS = "slots";
    private static final List<String> EXAMPLES = Arrays.asList(
            "포항항ꉂꉂ(ᵔᗜᵔ*)ㅋㅋㅋㅋ🛳🌊포항항항🚢🌊포핳핳항🛳🌊🚢🌊⚓️⛴포항항ꉂꉂ(ᵔᗜᵔ*)ㅋㅋㅋㅋ🛳🌊포항항항🚢🌊포항항ꉂꉂ(ᵔᗜᵔ*)⛴🛳🌊⚓️🚢🌊⛴포항항항항⛴🌊",
            "123456789 하나은행",
            "ttkeyboard@gmail.com",
            "工으후루꾸十卞丁下丁卞十꾸루후으工으후루꾸十卞丁下丁卞十꾸루후으工으후루꾸十卞丁下丁卞十꾸루후으工으후루꾸十卞丁下丁卞十꾸루후으");

    private ToolPhrases() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static List<String> load(Context context) {
        SharedPreferences stored = prefs(context);
        boolean fixedSlots = stored.contains(SLOTS);
        ArrayList<String> phrases = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(stored.getString(fixedSlots ? SLOTS : "list", "[]"));
            for (int i = 0; i < array.length(); i++) phrases.add(array.optString(i, ""));
        } catch (JSONException ignored) {
            // A malformed stored list is treated as empty.
        }
        if (!fixedSlots && phrases.isEmpty()) phrases.addAll(EXAMPLES);
        return phrases;
    }

    static void savePage(Context context, int page, List<String> values) {
        List<String> phrases = load(context);
        int first = page * SLOTS_PER_PAGE;
        while (phrases.size() < first + values.size()) phrases.add("");
        for (int i = 0; i < values.size(); i++) phrases.set(first + i, values.get(i));
        prefs(context).edit().putString(SLOTS, new JSONArray(phrases).toString()).apply();
    }

    static int lastPage(Context context) { return validPage(prefs(context).getInt("page", 0)); }

    static void setLastPage(Context context, int page) {
        prefs(context).edit().putInt("page", validPage(page)).apply();
    }

    static int validPage(int page) { return Math.max(0, Math.min(PAGES - 1, page)); }
}
