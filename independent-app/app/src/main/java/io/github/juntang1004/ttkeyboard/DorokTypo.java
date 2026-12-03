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
        char[] syllables = new char[n];
        ByteBuffer.wrap(buf).asCharBuffer().get(syllables);
        for (int i = 0; i < n; i++) ti[syllables[i]] = (short) i;
        buf = new byte[n * 4];
        d.readFully(buf);
        float[] u = new float[n];
        ByteBuffer.wrap(buf).asFloatBuffer().get(u);
        double tot = 0;
        for (float frequency : u) tot += frequency;
        int m = d.readInt();
        buf = new byte[m * 4];
        d.readFully(buf);
        int[] k = new int[m];
        ByteBuffer.wrap(buf).asIntBuffer().get(k);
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

    static boolean languageModelReady() { return lmReady; }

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
        char alt = Float.isFinite(x) && Float.isFinite(y) && OVER.indexOf(c) >= 0 ? ' ' : 0;
        double llr = 0;
        if (alt != 0) {
            String pressed = String.valueOf(c), wanted = String.valueOf(alt);
            llr = ll(wanted, x, y, bias(context, landscape, wanted))
                    - ll(pressed, x, y, bias(context, landscape, pressed));
        }
        Stroke stroke = new Stroke(c, alt, llr);
        if (Float.isFinite(x) && Float.isFinite(y) && TouchLearning.enabled(context)) {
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
        String oldTail, newTail, label, blockKey;
        List<VowelEdit> vowelEdits = java.util.Collections.emptyList();
        boolean shortSplit;
        double delta;
        int strokeIndex;
        char replacement;
    }

    private static final class VowelEdit {
        final int keyIndex;
        final char replacement;
        VowelEdit(int keyIndex, char replacement) {
            this.keyIndex = keyIndex;
            this.replacement = replacement;
        }
    }

    static List<Stroke> applyVowelEditsToStrokes(List<Stroke> strokes, Fix fix) {
        List<Character> raw = FixLearn.keys(fix.oldTail);
        int from = strokes.size() - raw.size();
        if (from < 0) return java.util.Collections.emptyList();
        for (int i = 0; i < raw.size(); i++) {
            if (strokes.get(from + i).c != raw.get(i)) return java.util.Collections.emptyList();
        }
        List<Stroke> updated = new ArrayList<>(strokes);
        for (int i = fix.vowelEdits.size() - 1; i >= 0; i--) {
            VowelEdit edit = fix.vowelEdits.get(i);
            int at = from + edit.keyIndex;
            if (edit.replacement == 0) updated.remove(at);
            else updated.set(at, new Stroke(edit.replacement, (char) 0, 0));
        }
        return updated;
    }

    /**
     * Whether a fix may be applied without a tap. DOROK 4.3.1 auto-applies above T_AUTO_UU only, so a
     * fix between T_SUGGEST and T_AUTO_UU stays a toolbar chip (구규가 → chip 국 가, space keeps 구규가).
     * In that chip band we also auto-apply when the bundled word list independently confirms the
     * change: some typed word in the changed run is unknown and every resulting word is known.
     * The DOROK thresholds and scores are unchanged.
     */
    static boolean automatic(Fix fix) {
        return fix != null && (fix.delta > T_AUTO_UU || (fix.delta > T_SUGGEST && lexicallyConfirmed(fix)));
    }

    static boolean lexicallyConfirmed(Fix fix) {
        if (fix == null || fix.blockKey == null || fix.label == null) return false;
        boolean unknown = false;
        for (String word : fix.blockKey.split(" ")) if (!word.isEmpty() && !KoreanLexicon.attested(word)) unknown = true;
        if (!unknown) return false;
        String[] words = fix.label.split(" ");
        if (words.length == 0) return false;
        for (String word : words) if (!attestedToken(word)) return false;
        return true;
    }

    boolean hasAlternatives() {
        if (!lmReady) return false;
        int spaces = 0;
        for (int i = log.size() - 1; i >= 0 && log.size() - i <= 48; i--) {
            Stroke stroke = log.get(i);
            if (stroke.c == ' ' && ++spaces >= 3) break;
            if (stroke.alternate == ' ' && OVER.indexOf(stroke.c) >= 0) return true;
        }
        return false;
    }

    void retainAfterDelete(String before, String remaining, int remainingLength) {
        List<Character> old = FixLearn.keys(before);
        List<Character> kept = FixLearn.keys(remaining);
        int removed = old.size() - kept.size();
        if (remaining.length() != remainingLength || removed <= 0 || removed > log.size()
                || !old.subList(0, kept.size()).equals(kept)) {
            log.clear();
            return;
        }
        int start = log.size() - removed;
        for (int i = 0; i < removed; i++) {
            if (log.get(start + i).c != old.get(kept.size() + i)) {
                log.clear();
                return;
            }
        }
        log.subList(start, log.size()).clear();
    }

    static int windowStart(List<Stroke> strokes) {
        int n = strokes.size(), start = n, runs = 0;
        while (start > 0 && n - start < 48) {
            if (strokes.get(start - 1).c == ' ') { if (++runs >= 3) break; }
            start--;
        }
        if (start > 0 && strokes.get(start - 1).c != ' ') {          // 어절 중간에서 끊기면 다음 어절부터
            while (start < n && strokes.get(start).c != ' ') start++;
            if (start < n) start++;
        }
        return start;
    }

    static boolean spaceRuleCovers(String from, String to) {
        if (!lmReady || !LearnedCorrectionParts.bottomKeyCorrection(from, to)) return false;
        Fix multiple = findMultipleIsolatedVowelSplits(from);
        if (matchesPair(multiple, from, to)) return true;
        Fix isolated = findIsolatedVowelSplit(from);
        if (matchesPair(isolated, from, to)) return true;
        List<Stroke> keys = new ArrayList<>();
        for (char key : FixLearn.keys(from)) {
            // A stored typo has no physical touch evidence. Require language confirmation on its own.
            keys.add(new Stroke(key, OVER.indexOf(key) >= 0 ? ' ' : 0, -10));
        }
        Fix fix = new DorokTypo().findInText(keys, from, 0);
        return matchesPair(fix, from, to) && automatic(fix);
    }

    private static boolean matchesPair(Fix fix, String from, String to) {
        return fix != null && from.equals(fix.oldTail) && to.equals(fix.newTail);
    }

    Fix findInText(List<Stroke> strokes, String before, int start) {
        if (!lmReady || strokes.isEmpty()) return null;
        int n = strokes.size();
        int len = n - start;
        if (len < 3) return null;
        char[] keys = new char[len];
        for (int i = 0; i < len; i++) keys[i] = strokes.get(start + i).c;
        String base = compose(keys, 0, len);
        // Editors can rewrite an earlier token independently of the current composition.
        // Keep the longest complete suffix whose typed keys still match the editor.
        while (!before.endsWith(base)) {
            int next = 0;
            while (next < len && keys[next] != ' ') next++;
            if (len - next <= 3) return null;
            start += next + 1;
            keys = java.util.Arrays.copyOfRange(keys, next + 1, len);
            len = keys.length;
            base = compose(keys, 0, len);
        }

        double baseScore = score(base);
        Fix best = null;
        for (int i = 0; i < len; i++) {
            Stroke s = strokes.get(start + i);
            if (s.alternate != ' ' || OVER.indexOf(s.c) < 0 || i == 0 || i == len - 1) continue;
            // ㅠㅠ ㅜㅜ ㅡㅡ 처럼 일부러 겹쳐 친 것은 건드리지 않는다
            if (keys[i - 1] == s.c || keys[i + 1] == s.c || keys[i - 1] == ' ' || keys[i + 1] == ' ') continue;
            double llr = s.llr;

            // 바뀌는 어절의 시작
            int rs = i;
            while (rs > 0 && keys[rs - 1] != ' ') rs--;
            int re = i + 1;
            while (re < len && keys[re] != ' ') re++;
            String oldRun = compose(keys, rs, re);
            char keep = keys[i];
            keys[i] = ' ';
            String newRun = compose(keys, rs, re);
            // A space inserted in a syllable must not strand its onset or vowel.
            // Evaluate each tap as one substitution; never keep a broken split.
            if (!hasCompleteSplit(newRun)) {
                keys[i] = keep;
                continue;
            }
            String cand = compose(keys, 0, len);
            double gain = score(cand) - baseScore;
            double d = gain + llr;
            if (confirmsEmbeddedVowelSplit(oldRun, newRun, s.c)) {
                // When the wrong vowel took the preceding final consonant, both
                // sides can still be strongly supported by the original language model
                // when evaluated as one word. Keep the intended space in the edit.
                d = Math.max(d, T_AUTO_UU + 0.1);
            } else if (llr < -9) {
                if (gain < 15 || !(confirmedCenterSplit(oldRun, newRun, s.c)
                        || confirmedParticleSplit(oldRun, newRun, s.c))) {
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
                f.label = newRun;
                f.blockKey = oldRun;
                f.strokeIndex = start + i; f.replacement = ' ';
                best = f;
            }
            keys[i] = keep;
        }
        return best;
    }

    private static boolean hasCompleteSplit(String run) {
        int at = run.indexOf(' ');
        if (at < 1 || at + 1 >= run.length()) return false;
        char left = run.charAt(at - 1), right = run.charAt(at + 1);
        return left >= '가' && left <= '힣' && right >= '가' && right <= '힣';
    }

    private static boolean confirmsEmbeddedVowelSplit(String typed, String split, char key) {
        int space = split.indexOf(' ');
        if ((key != 'ㅜ' && key != 'ㅠ') || space < 1 || split.length() - space < 2
                || typed.length() != split.length() || KoreanLexicon.attested(typed)) return false;
        if (!absorbedVowelAt(typed, space, key)) return false;
        String joined = split.substring(0, space) + split.substring(space + 1);
        double typedScore = score(typed), splitScore = score(split), joinedScore = score(joined);
        // A single syllable on the right can be the start of an unfinished word.
        // Keep established words such as 학교 on the original vowel-deletion path.
        if (split.length() - space == 2 && KoreanLexicon.attested(joined)) return false;
        return joinedScore - typedScore >= 8 && joinedScore - splitScore >= 5;
    }

    static Fix findIsolatedVowelSplit(String before) {
        if (!lmReady || before == null) return null;
        int end = before.length();
        // The next syllable may still be a bare onset. Score the complete words
        // and preserve that onset in the candidate.
        if (end > 0 && CHO.indexOf(before.charAt(end - 1)) >= 0) end--;
        int from = end, vowel = -1;
        while (from > 0 && end - from < 64) {
            char c = before.charAt(from - 1);
            if (c == 'ㅜ' || c == 'ㅠ') {
                if (vowel != -1) return null;
                vowel = from - 1;
            } else if (c < '가' || c > '힣') {
                if (Character.isLetterOrDigit(c)) return null;
                break;
            }
            from--;
        }
        if (vowel < from + 2 || end - vowel < 2
                || (from > 0 && Character.isLetterOrDigit(before.charAt(from - 1)))) return null;
        String typed = before.substring(from, end);
        String right = before.substring(vowel + 1, end);
        String split = before.substring(from, vowel) + " " + right;
        double gain = score(split) - score(typed);
        String joined = before.substring(from, vowel) + right;
        boolean join = preferJoined(typed, split, joined, right);
        boolean shortSplit = right.length() == 1;
        if (!join && !(shortSplit
                ? !KoreanLexicon.attested(typed) && gain >= 20 && score(split) - score(joined) >= 3
                : gain >= 15 && confirmedCenterSplit(typed, split, before.charAt(vowel)))) return null;
        Fix fix = new Fix();
        fix.oldTail = fix.blockKey = before.substring(from);
        fix.newTail = fix.label = (join ? joined : split) + before.substring(end);
        fix.shortSplit = shortSplit && !join;
        fix.vowelEdits = java.util.Collections.singletonList(
                new VowelEdit(FixLearn.keys(before.substring(from, vowel)).size(), join ? (char) 0 : ' '));
        fix.delta = gain - 11;
        return fix;
    }

    /** Several standalone vowels can each separate complete syllables in the same run. */
    static Fix findMultipleIsolatedVowelSplits(String before) {
        if (!lmReady || before == null) return null;
        int from = before.length();
        while (from > 0 && before.length() - from < 64) {
            char c = before.charAt(from - 1);
            if ((c < '가' || c > '힣') && c != 'ㅜ' && c != 'ㅠ') break;
            from--;
        }
        if (from > 0 && Character.isLetterOrDigit(before.charAt(from - 1))) return null;
        String typed = before.substring(from);
        List<Integer> vowels = new ArrayList<>();
        for (int i = 0; i < typed.length(); i++) {
            char c = typed.charAt(i);
            if (c == 'ㅜ' || c == 'ㅠ') vowels.add(i);
        }
        if (vowels.size() < 2) return null;
        StringBuilder corrected = new StringBuilder(typed);
        int left = 0;
        List<VowelEdit> edits = new ArrayList<>();
        for (int i = 0; i < vowels.size(); i++) {
            int at = vowels.get(i);
            int right = i + 1 < vowels.size() ? vowels.get(i + 1) : typed.length();
            if (at > left && at + 1 < right) {
                String local = typed.substring(left, right);
                String head = typed.substring(left, at), tail = typed.substring(at + 1, right);
                String split = head + " " + tail;
                int rawIndex = FixLearn.keys(typed.substring(0, at)).size();
                if (preferJoined(local, split, head + tail, tail)) {
                    corrected.deleteCharAt(at - (typed.length() - corrected.length()));
                    edits.add(new VowelEdit(rawIndex, (char) 0));
                } else if (score(split) - score(local) >= 15 && confirmedCenterSplit(local, split, typed.charAt(at))) {
                    corrected.setCharAt(at - (typed.length() - corrected.length()), ' ');
                    edits.add(new VowelEdit(rawIndex, ' '));
                }
            }
            left = at + 1;
        }
        if (edits.size() < 2) return null;
        Fix fix = new Fix();
        fix.oldTail = fix.blockKey = typed;
        fix.newTail = fix.label = corrected.toString();
        fix.vowelEdits = edits;
        return fix;
    }

    private static boolean preferJoined(String typed, String split, String joined, String tail) {
        // A future-tense ending belongs to the preceding predicate. Require the model to
        // independently prefer that attachment over both the raw input and a word break.
        if ("겠었았".indexOf(tail.charAt(0)) < 0 || KoreanLexicon.attested(typed)) return false;
        double score = score(joined);
        return score - score(typed) >= 15 && score - score(split) >= 5;
    }

    private static boolean confirmedCenterSplit(String typed, String split, char key) {
        int at = split.indexOf(' ');
        if (at <= 0 || KoreanLexicon.attested(typed)) return false;
        if (attestedToken(split.substring(0, at)) && attestedToken(split.substring(at + 1))) return true;

        // For unlisted words, require an isolated jamo between two full syllables on
        // either side. Every other character must be identical after the key swap.
        if (typed.length() != split.length() || at < 2 || at + 2 >= typed.length() || typed.charAt(at) != key) return false;
        for (int i = at - 2; i <= at + 2; i++) {
            char c = typed.charAt(i);
            if (i != at && (c < '가' || c > '힣')) return false;
        }
        return typed.regionMatches(0, split, 0, at)
                && typed.regionMatches(at + 1, split, at + 1, typed.length() - at - 1);
    }

    private static boolean confirmedParticleSplit(String typed, String split, char key) {
        int space = split.indexOf(' ');
        if (space < 2 || split.length() - space < 3 || typed.length() != split.length()
                || KoreanLexicon.attested(typed) || !absorbedVowelAt(typed, space, key)
                || "은는을를".indexOf(split.charAt(space - 1)) < 0) return false;
        String noun = split.substring(0, space - 1);
        String right = split.substring(space + 1);
        if (!KoreanLexicon.attested(noun) || !right.chars().allMatch(c -> c >= '가' && c <= '힣'))
            return false;
        String joined = split.substring(0, space) + right;
        return !KoreanLexicon.attested(joined) && score(split) - score(joined) >= 1;
    }

    private static boolean absorbedVowelAt(String typed, int index, char key) {
        int syllable = typed.charAt(index) - '가';
        return (key == 'ㅜ' || key == 'ㅠ') && syllable >= 0 && syllable < 11172
                && syllable / 28 % 21 == (key == 'ㅜ' ? 13 : 17);
    }

    private static boolean attestedToken(String word) {
        if (KoreanLexicon.attested(word)) return true;
        int last = word.length() - 1;
        // The bundled dictionary lists headwords. A productive single-syllable particle
        // can follow a listed noun, as in '맞춤법이 적용'.
        return last >= 2 && "이가은는을를의에도로와과".indexOf(word.charAt(last)) >= 0
                && KoreanLexicon.attested(word.substring(0, last));
    }

    /** keys의 i번째만 원래 글자로 되돌린 복사본 */
    private static char[] keys0(char[] keys, int i, char orig) {
        char[] k = keys.clone();
        k[i] = orig;
        return k;
    }

    static final class ExtraVowelFix {
        final String before, after;
        final String suffix;
        ExtraVowelFix(String before, String after, String suffix) {
            this.before = before;
            this.after = after;
            this.suffix = suffix;
        }

        boolean followedByParticle() {
            switch (suffix) {
                case "에": case "에서": case "에는": case "에도": case "에게":
                case "이": case "가": case "은": case "는": case "을": case "를": case "의":
                case "과": case "와": case "로": case "으로": case "부터": case "까지":
                case "도": case "만": return true;
                default: return false;
            }
        }
    }

    /** Detect a likely extra ㅜ/ㅠ after a final consonant, retaining the consonant. */
    static ArrayList<ExtraVowelFix> extraVowelFixes(String word, Map<String, String> rules) {
        ArrayList<ExtraVowelFix> fixes = new ArrayList<>();
        if (!lmReady) return fixes;
        while (word.length() >= 3) {
            double base = score(word), bestGain = 10.0;
            ExtraVowelFix best = null;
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
                if (gain > bestGain) { bestGain = gain; best = new ExtraVowelFix(word, candidate, suffix); }
            }
            if (best == null) break;
            fixes.add(best);
            word = best.after;
        }
        return fixes;
    }

}
