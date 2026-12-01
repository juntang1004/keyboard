package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.graphics.RectF;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** DOROK 4.3.1 Typo.java. The IME supplies its actual key bounds and the owned editor suffix. */
final class DorokTypo {
    private static final String OVER = "ㅊㅍㅠㅜ";
    static final double T_SUGGEST = 1.0, T_AUTO_UU = 3.0;
    private static final double SX = .22, SY = .20;
    final ArrayList<Stroke> log = new ArrayList<>();
    private static volatile boolean lmReady;
    private static short[] tokIdx;
    private static float[] uni;
    private static int[] biKey;
    private static byte[] biVal;
    private static int nTok, spaceTok, otherTok;
    private static double total;

    static void readLm(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(new java.io.BufferedInputStream(in, 1 << 16));
        byte[] magic = new byte[4];
        d.readFully(magic);
        if (!java.util.Arrays.equals(magic, new byte[] {84, 76, 77, 49})) throw new IOException("Invalid TLM1 header");
        int n = d.readInt();
        short[] ti = new short[0x10000];
        java.util.Arrays.fill(ti, (short) -1);
        byte[] buf = new byte[n * 2];
        d.readFully(buf);
        ByteBuffer bb = ByteBuffer.wrap(buf);
        for (int i = 0; i < n; i++) ti[bb.getChar()] = (short) i;
        buf = new byte[n * 4];
        d.readFully(buf);
        bb = ByteBuffer.wrap(buf);
        float[] u = new float[n];
        double tot = 0;
        for (int i = 0; i < n; i++) { u[i] = bb.getFloat(); tot += u[i]; }
        int m = d.readInt();
        buf = new byte[m * 4];
        d.readFully(buf);
        bb = ByteBuffer.wrap(buf);
        int[] k = new int[m];
        for (int i = 0; i < m; i++) k[i] = bb.getInt();
        byte[] v = new byte[m];
        d.readFully(v);
        tokIdx = ti; uni = u; biKey = k; biVal = v; nTok = n; total = tot;
        spaceTok = ti[' ']; otherTok = ti['#'];
        lmReady = true;
    }

    private static int tok(char c) {
        if ((c >= 0xAC00 && c <= 0xD7A3) || (c >= 0x3131 && c <= 0x3163)) return tokIdx[c];
        return c == ' ' ? spaceTok : otherTok;
    }

    private static double lp(char a, char b) {
        int ia = tok(a), ib = tok(b);
        double pu = (ib >= 0 ? uni[ib] : 0.5) / total;
        if (ia < 0) return Math.log(pu);
        double cnt = 0;
        if (ib >= 0) {
            int i = java.util.Arrays.binarySearch(biKey, ia * nTok + ib);
            if (i >= 0) cnt = Math.pow(2, (biVal[i] & 0xFF) / 8.0);
        }
        return Math.log((cnt + 8.0 * pu) / (uni[ia] + 8.0));
    }

    /** 글이 얼마나 자연스러운가 (클수록 자연스러움). 앞은 띄어쓰기라고 본다. */
    static double score(String text) {
        double s = 0;
        char prev = ' ';
        for (int i = 0; i < text.length(); i++) { char c = text.charAt(i); s += lp(prev, c); prev = c; }
        return s;
    }

    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private static final String[] VCOMB = {"ㅗㅏㅘ", "ㅗㅐㅙ", "ㅗㅣㅚ", "ㅜㅓㅝ", "ㅜㅔㅞ", "ㅜㅣㅟ", "ㅡㅣㅢ"};
    private static final String[] JCOMB = {"ㄱㅅㄳ", "ㄴㅈㄵ", "ㄴㅎㄶ", "ㄹㄱㄺ", "ㄹㅁㄻ", "ㄹㅂㄼ", "ㄹㅅㄽ", "ㄹㅌㄾ", "ㄹㅍㄿ", "ㄹㅎㅀ", "ㅂㅅㅄ"};

    private static char comb(String[] table, char a, char b) {
        for (String t : table) if (t.charAt(0) == a && t.charAt(1) == b) return t.charAt(2);
        return 0;
    }

    static String compose(char[] keys, int from, int to) {
        StringBuilder out = new StringBuilder();
        char cho = 0, v1 = 0, v2 = 0, j1 = 0, j2 = 0;
        for (int k = from; k < to; k++) {
            char c = keys[k];
            if (JUNG.indexOf(c) >= 0 && c != ' ') {
                if (j1 != 0) {
                    char last = j2 != 0 ? j2 : j1;
                    if (j2 != 0) j2 = 0; else j1 = 0;
                    flush(out, cho, v1, v2, j1, j2);
                    cho = last; v1 = c; v2 = 0; j1 = 0; j2 = 0;
                } else if (v1 != 0) {
                    if (v2 == 0 && comb(VCOMB, v1, c) != 0) v2 = c;
                    else { flush(out, cho, v1, v2, j1, j2); cho = 0; v1 = c; v2 = 0; }
                } else v1 = c;
            } else if (CHO.indexOf(c) >= 0) {
                if (cho != 0 && v1 != 0) {
                    if (j1 == 0 && JONG.indexOf(c) > 0) j1 = c;
                    else if (j1 != 0 && j2 == 0 && comb(JCOMB, j1, c) != 0) j2 = c;
                    else { flush(out, cho, v1, v2, j1, j2); cho = c; v1 = 0; v2 = 0; j1 = 0; j2 = 0; }
                } else {
                    if (cho != 0 || v1 != 0) flush(out, cho, v1, v2, j1, j2);
                    cho = c; v1 = 0; v2 = 0; j1 = 0; j2 = 0;
                }
            } else {
                flush(out, cho, v1, v2, j1, j2);
                cho = 0; v1 = 0; v2 = 0; j1 = 0; j2 = 0;
                out.append(c);
            }
        }
        flush(out, cho, v1, v2, j1, j2);
        return out.toString();
    }

    private static void flush(StringBuilder out, char cho, char v1, char v2, char j1, char j2) {
        if (cho == 0 && v1 == 0) return;
        char v = v1 == 0 ? 0 : v2 != 0 ? comb(VCOMB, v1, v2) : v1;
        if (cho != 0 && v != 0) {
            char j = j1 == 0 ? ' ' : j2 != 0 ? comb(JCOMB, j1, j2) : j1;
            out.append((char) (0xAC00 + (CHO.indexOf(cho) * 21 + JUNG.indexOf(v)) * 28 + Math.max(0, JONG.indexOf(j))));
        } else out.append(cho != 0 ? cho : v);
    }


    private static RectF keyBounds(String id) {
        return TouchGeometry.bounds(TouchGeometry.index(EditorPolicy.Page.KOREAN, id));
    }

    private static double ll(String id, float x, float y, float[] bias) {
        RectF r = keyBounds(id);
        double cy = r.centerY() + bias[1];
        double ly = -0.5 * Math.pow((y - cy) / SY, 2) - Math.log(SY * 2.5066);
        if (" ".equals(id)) {
            if (x < r.left - .3 || x > r.right + .3) return -99;
            return ly - Math.log(r.width());
        }
        double cx = r.centerX() + bias[0];
        return ly - 0.5 * Math.pow((x - cx) / SX, 2) - Math.log(SX * 2.5066);
    }

    static char above(float x) {
        for (int k = 0; k < OVER.length(); k++) {
            RectF r = keyBounds(OVER.substring(k, k + 1));
            if (x >= r.left && x < r.right) return OVER.charAt(k);
        }
        return 0;
    }

    static final class Stroke {
        final char c, alternate;
        final double llr;
        float x, y;
        boolean landscape;
        int revision = -1;
        long time;
        Stroke(char c, char alternate, double llr) {
            this.c = c;
            this.alternate = alternate;
            this.llr = llr;
        }
    }

    void push(char c, float x, float y, Context context, boolean landscape) {
        if (log.size() > 200) log.subList(0, 100).clear();
        char alt = 0;
        if (Float.isFinite(x) && Float.isFinite(y)) {
            if (OVER.indexOf(c) >= 0) alt = ' ';
            else if (c == ' ') alt = above(x);
        }
        double llr = 0;
        if (alt != 0) {
            String pressed = String.valueOf(c), wanted = String.valueOf(alt);
            llr = ll(wanted, x, y, bias(context, landscape, wanted))
                    - ll(pressed, x, y, bias(context, landscape, pressed));
        }
        Stroke stroke = new Stroke(c, alt, llr);
        if (alt != 0 && TouchLearning.enabled(context)) {
            stroke.x = x;
            stroke.y = y;
            stroke.landscape = landscape;
            stroke.revision = TouchLearning.revision(context);
            stroke.time = android.os.SystemClock.uptimeMillis();
        }
        log.add(stroke);
    }

    private static final float[] CENTER = {0, 0};
    private static float[] bias(Context context, boolean landscape, String key) {
        return TouchLearning.enabled(context)
                ? TouchHistory.keyOffset(context, landscape, TouchGeometry.index(EditorPolicy.Page.KOREAN, key))
                : CENTER;
    }

    static final class Fix {
        String oldTail, newTail, label;
        double delta;
        int strokeIndex;
        char replacement;
    }

    boolean hasAlternatives() {
        if (!lmReady) return false;
        int spaces = 0;
        for (int i = log.size() - 1; i >= 0 && log.size() - i <= 48; i--) {
            Stroke stroke = log.get(i);
            if (stroke.c == ' ' && ++spaces >= 3) break;
            if (stroke.alternate != 0) return true;
        }
        return false;
    }

    Fix findInText(List<Stroke> strokes, String before) {
        if (!lmReady || strokes.isEmpty()) return null;
        int n = strokes.size(), start = n, runs = 0;
        while (start > 0 && n - start < 48) {
            if (strokes.get(start - 1).c == ' ') { if (++runs >= 3) break; }
            start--;
        }
        if (start > 0 && strokes.get(start - 1).c != ' ') {          // 어절 중간에서 끊기면 다음 어절부터
            while (start < n && strokes.get(start).c != ' ') start++;
            if (start < n) start++;
        }
        int len = n - start;
        if (len < 3) return null;
        char[] keys = new char[len];
        for (int i = 0; i < len; i++) keys[i] = strokes.get(start + i).c;
        String base = compose(keys, 0, len);
        if (!before.endsWith(base)) {
            if (strokes == log) log.clear();
            return null;
        }

        double baseScore = score(base);
        Fix best = null;
        for (int i = 0; i < len; i++) {
            Stroke s = strokes.get(start + i);
            char alt = s.alternate;
            if (alt == 0 || (s.c == ' ' && (i == 0 || i + 1 == len))) continue;
            // ㅠㅠ ㅜㅜ ㅡㅡ 처럼 일부러 겹쳐 친 것은 건드리지 않는다
            if (s.c != ' ' && ((i > 0 && keys[i - 1] == s.c) || (i + 1 < len && keys[i + 1] == s.c))) continue;
            if (alt == ' ' && (i == 0 || i == len - 1 || keys[i - 1] == ' ' || keys[i + 1] == ' ')) continue;
            double llr = s.llr;

            // 바뀌는 어절의 시작
            int rs = i;
            if (alt != ' ') rs = i - 1;                          // 스페이스 → 글자: 앞 어절부터 합쳐짐
            while (rs > 0 && keys[rs - 1] != ' ') rs--;
            if (rs < 0) rs = 0;
            int re = i + 1;
            while (re < len && keys[re] != ' ') re++;
            String oldRun = compose(keys, rs, re);
            char keep = keys[i];
            keys[i] = alt;
            String cand = compose(keys, 0, len);
            double gain = score(cand) - baseScore;
            double d = gain + llr;
            if (llr < -9) {
                // In the original a center tap was discarded before scoring. Permit a strong
                // lexical split only when both new words are attested and the original is absent.
                String[] words = compose(keys, rs, re).split(" ");
                if (alt != ' ' || gain < 15 || words.length != 2 || KoreanLexicon.attested(oldRun)
                        || !KoreanLexicon.attested(words[0]) || !KoreanLexicon.attested(words[1])) {
                    keys[i] = keep;
                    continue;
                }
                d = gain - 11;
            }
            if (d > T_SUGGEST && (best == null || d > best.delta)) {
                Fix f = new Fix();
                f.delta = d;
                f.oldTail = base.substring(compose(keys0(keys, i, keep), 0, rs).length());
                f.newTail = cand.substring(compose(keys, 0, rs).length());
                f.label = compose(keys, rs, re);
                f.strokeIndex = start + i; f.replacement = alt;
                best = f;
            }
            keys[i] = keep;
        }
        return best;
    }

    /** keys의 i번째만 원래 글자로 되돌린 복사본 */
    private static char[] keys0(char[] keys, int i, char orig) {
        char[] k = keys.clone();
        k[i] = orig;
        return k;
    }

    static final class ExtraVowelFix {
        final String before, after;
        ExtraVowelFix(String before, String after) { this.before = before; this.after = after; }
    }

    /** Detect a likely extra ㅜ/ㅠ after a final consonant, retaining the consonant. */
    static ArrayList<ExtraVowelFix> extraVowelFixes(String word, Map<String, String> rules) {
        ArrayList<ExtraVowelFix> fixes = new ArrayList<>();
        if (!lmReady) return fixes;
        while (word.length() >= 3) {
            double base = score(word), bestGain = 10.0;
            String best = null;
            for (int i = 0; i + 1 < word.length(); i++) {
                int first = word.charAt(i) - 0xAC00, second = word.charAt(i + 1) - 0xAC00;
                if (first < 0 || first >= 11172 || second < 0 || second >= 11172) continue;
                if (first % 28 != 0 || second % 28 != 0) continue;
                int vowel = (second / 28) % 21;
                if (vowel != 13 && vowel != 17) continue; // ㅜ / ㅠ
                boolean registeredPair = false;
                for (String key : rules.keySet()) {
                    if (key == null || key.length() < 2 || key.indexOf(' ') >= 0) continue;
                    int from = 0, at;
                    while ((at = word.indexOf(key, from)) >= 0) {
                        if (at <= i && at + key.length() >= i + 2) { registeredPair = true; break; }
                        from = at + 1;
                    }
                    if (registeredPair) break;
                }
                if (registeredPair) continue; // Explicit user rules take priority and retain their counters.
                char consonant = CHO.charAt(second / 588);
                int finalIndex = JONG.indexOf(consonant);
                if (finalIndex <= 0) continue;
                String prefix = word.substring(0, i);
                String suffix = word.substring(i + 2);
                char joined = (char) (0xAC00 + first + finalIndex);
                String candidate = prefix + joined + suffix;
                double candidateScore = score(candidate);
                double gain = candidateScore - base;
                // If more text follows, prefer the existing space correction unless
                // omitting the accidental vowel has substantially stronger evidence.
                if (!suffix.isEmpty() && candidateScore - score(prefix + joined + " " + suffix) <= 5.0) continue;
                if (gain > bestGain) { bestGain = gain; best = candidate; }
            }
            if (best == null) break;
            fixes.add(new ExtraVowelFix(word, best));
            word = best;
        }
        return fixes;
    }

}
