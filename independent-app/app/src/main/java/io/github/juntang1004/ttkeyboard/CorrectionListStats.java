package io.github.juntang1004.ttkeyboard;

/**
 * Presentation rules taken from the user's Dorok FixStats and SettingsUi (20bbfe8).
 * Only the input is adapted: TT stores counts and millisecond timestamps in its own preferences.
 */
final class CorrectionListStats {
    private CorrectionListStats() {}

    /** 화면 표시: 1000 이상은 999+ */
    public static String fmt(int n) { return n > 999 ? "999+" : String.valueOf(n); }

    /** 위 요약: "이번 달 1,000어절당 3.1번 (지난달 5.4번 ↓)" */
    public static String rateLine(String what, int fixesNow, int wordsNow, int fixesPrev, int wordsPrev) {
        if (wordsNow < 200) return what + ": 이번 달 기록이 아직 적어요 (어절 " + wordsNow + "개 · " + fixesNow + "번)";
        double now = fixesNow * 1000.0 / wordsNow;
        String s = what + ": 이번 달 1,000어절당 " + String.format(java.util.Locale.US, "%.1f", now) + "번";
        if (wordsPrev >= 200) {
            double prev = fixesPrev * 1000.0 / wordsPrev;
            s += " (지난달 " + String.format(java.util.Locale.US, "%.1f", prev) + "번 " + (now < prev - 0.05 ? "↓" : now > prev + 0.05 ? "↑" : "→") + ")";
        }
        return s;
    }

    static int day(long millis) {
        return (int) ((millis + java.util.TimeZone.getDefault().getOffset(millis)) / 86400000L);
    }

    static final class Usage {
        final int recent, total, last;
        Usage(int recent, int total, long millis) {
            this.recent = recent;
            this.total = total;
            this.last = millis > 0 ? day(millis) : 0;
        }

        String line(int today) {
            if (total == 0) return "아직 고친 적 없음";
            String when = last == 0 ? "날짜 기록 전" : last >= today ? "오늘" : (today - last) + "일 전";
            return "최근 30일 " + fmt(recent) + "번 · 전체 " + fmt(total) + "번 · " + when;
        }

        int unusedDays(int today) {
            if (total == 0) return Integer.MAX_VALUE;
            if (last == 0) return Integer.MAX_VALUE - 1;
            return today - last;
        }
    }

    static int sortCmp(int state, int today, Usage x, Usage y, String nx, String ny) {
        int c = 0;
        switch (state) {
            case 0:
                c = Integer.compare(y.recent, x.recent);
                if (c == 0) c = Integer.compare(y.total, x.total);
                break;
            case 1:
                c = Integer.compare(x.recent, y.recent);
                if (c == 0) c = Integer.compare(x.total, y.total);
                break;
            case 2: c = Integer.compare(y.total, x.total); break;
            case 3: c = Integer.compare(x.total, y.total); break;
            case 4: c = Integer.compare(y.unusedDays(today), x.unusedDays(today)); break;
        }
        if (c != 0) return c;
        return state == 6 ? ny.compareTo(nx) : nx.compareTo(ny);
    }
}
