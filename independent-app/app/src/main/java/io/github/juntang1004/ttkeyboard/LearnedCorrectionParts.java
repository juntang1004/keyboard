package io.github.juntang1004.ttkeyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Finds the independent changed spans in a deletion/retype episode. */
final class LearnedCorrectionParts {
    private LearnedCorrectionParts() {}

    static List<String[]> candidates(String from, String to) {
        int start = 0, oldEnd = from.length(), newEnd = to.length();
        while (start < oldEnd && start < newEnd && sharedJamo(from.charAt(start), to.charAt(start))) start++;
        while (oldEnd > start && newEnd > start && sharedJamo(from.charAt(oldEnd - 1), to.charAt(newEnd - 1))) {
            oldEnd--;
            newEnd--;
        }
        from = from.substring(start, oldEnd);
        to = to.substring(start, newEnd);
        if (to.indexOf(' ') >= 0 && bottomKeyCorrection(from, to))
            return Collections.singletonList(new String[]{from, to});
        List<String[]> parts = split(from, to);
        if (parts.size() == 1 && from.length() <= 3 && to.length() <= 3 && to.indexOf(' ') < 0)
            return Collections.singletonList(new String[]{from, to});
        return parts;
    }

    private static boolean sharedJamo(char from, char to) {
        return from == to && from >= 'ㄱ' && from <= 'ㅣ';
    }

    static List<String[]> split(String from, String to) {
        if (from.equals(to)) return Collections.emptyList();
        int n = from.length(), m = to.length();
        int[][] shared = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                shared[i][j] = from.charAt(i) == to.charAt(j)
                        ? 1 + shared[i + 1][j + 1] : Math.max(shared[i + 1][j], shared[i][j + 1]);
            }
        }
        List<int[]> spans = new ArrayList<>();
        int i = 0, j = 0, oldStart = 0, newStart = 0;
        while (i < n && j < m) {
            if (from.charAt(i) == to.charAt(j)) {
                append(spans, oldStart, i, newStart, j);
                oldStart = ++i;
                newStart = ++j;
            } else if (shared[i + 1][j] > shared[i][j + 1]) i++;
            else j++;
        }
        append(spans, oldStart, n, newStart, m);
        List<String[]> pairs = new ArrayList<>();
        for (int k = 0; k < spans.size(); k++) {
            int[] span = spans.get(k);
            int left = k == 0 ? 0 : spans.get(k - 1)[1];
            int right = k + 1 == spans.size() ? n : spans.get(k + 1)[0];
            int a = span[0], b = span[1], c = span[2], d = span[3];
            // Prefer the following syllable for a single changed onset or vowel.
            while ((b - a < 2 || d == c || TypingOptions.jamoOnly(from.substring(a, b)))
                    && (a > left || b < right)) {
                if (b < right) { b++; d++; }
                else { a--; c--; }
            }
            pairs.add(new String[]{from.substring(a, b), to.substring(c, d)});
        }
        return pairs;
    }

    private static void append(List<int[]> spans, int a, int b, int c, int d) {
        if (a < b || c < d) spans.add(new int[]{a, b, c, d});
    }

    static boolean bottomKeyCorrection(String from, String to) {
        if (from.length() < 2) return false;
        List<Character> raw = FixLearn.keys(from);
        for (int i = 1; i < raw.size(); i++) {
            char key = raw.get(i);
            if ("ㅊㅍㅠㅜ".indexOf(key) < 0 || raw.get(i - 1) == key
                    || (i + 1 < raw.size() && raw.get(i + 1) == key)) continue;
            List<Character> changed = new ArrayList<>(raw);
            changed.set(i, ' ');
            // Check the normalized local span; the unchanged next syllable may lie outside it.
            if (TypingOptions.normalize(FixLearn.compose(changed)).equals(to)) return true;
            if (key == 'ㅜ' || key == 'ㅠ') {
                changed.remove(i);
                if (FixLearn.compose(changed).equals(to)) return true;
            }
        }
        return false;
    }
}
