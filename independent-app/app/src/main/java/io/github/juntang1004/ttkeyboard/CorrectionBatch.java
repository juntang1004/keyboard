package io.github.juntang1004.ttkeyboard;

import java.util.ArrayList;
import java.util.Map;

/** Applies each rule at most once per original span, left to right. */
public final class CorrectionBatch {
    public static final class Result {
        public final String text;
        public final ArrayList<String> hits;
        Result(String text, ArrayList<String> hits) { this.text = text; this.hits = hits; }
    }
    private static boolean boundary(char c) {
        return c == ' ' || c == '\n' || c == '.' || c == ',' || c == '?' || c == '!';
    }
    private static boolean loneJamo(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) >= 0x3131 && s.charAt(i) <= 0x3163) return true;
        return false;
    }
    private static boolean validKey(String s) {
        if (s == null || s.length() < 2 || s.indexOf(' ') >= 0) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 0x3131 || s.charAt(i) > 0x3163) return true;
        return false;
    }
    public static Result apply(String source, Map<String, String> rules) {
        StringBuilder out = new StringBuilder();
        ArrayList<String> hits = new ArrayList<>();
        boolean previousInWord = false;
        for (int i = 0; i < source.length();) {
            if (boundary(source.charAt(i))) { out.append(source.charAt(i++)); previousInWord = false; continue; }
            boolean atStart = i == 0 || boundary(source.charAt(i - 1));
            String best = null;
            for (Map.Entry<String, String> entry : rules.entrySet()) {
                String k = entry.getKey(), value = entry.getValue();
                if (!validKey(k) || value == null || value.equals(k) || !source.startsWith(k, i)) continue;
                if (!atStart && !previousInWord && !loneJamo(k)) continue;
                if (best == null || k.length() > best.length() || (k.length() == best.length() && k.compareTo(best) < 0)) best = k;
            }
            if (best == null) out.append(source.charAt(i++));
            else { out.append(rules.get(best)); hits.add(best); i += best.length(); previousInWord = true; }
        }
        return new Result(out.toString(), hits);
    }
}
