package io.github.juntang1004.ttkeyboard.engine;

/** Two-set keyboard input. Only the current composing syllable is retained. */
public final class HangulComposer {
    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String FINALS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    private static final String[] VOWEL_PAIRS = {"ㅗㅏㅘ", "ㅗㅐㅙ", "ㅗㅣㅚ", "ㅜㅓㅝ", "ㅜㅔㅞ", "ㅜㅣㅟ", "ㅡㅣㅢ"};
    private static final String[] FINAL_PAIRS = {"ㄱㅅㄳ", "ㄴㅈㄵ", "ㄴㅎㄶ", "ㄹㄱㄺ", "ㄹㅁㄻ",
            "ㄹㅂㄼ", "ㄹㅅㄽ", "ㄹㅌㄾ", "ㄹㅍㄿ", "ㄹㅎㅀ", "ㅂㅅㅄ"};

    private char initial;
    private char vowel;
    private char tail;

    /** True for the compatibility jamo accepted by {@link #type(char)}. */
    public static boolean isJamo(char key) {
        return INITIALS.indexOf(key) >= 0 || VOWELS.indexOf(key) >= 0;
    }

    public boolean isEmpty() {
        return initial == 0 && vowel == 0;
    }

    /** Restore DOROK's previous syllable or single initial before another Korean key. */
    public boolean reopen(char syllable) {
        if (!isEmpty()) return false;
        if (INITIALS.indexOf(syllable) >= 0) {
            initial = syllable;
            return true;
        }
        if (syllable < 0xAC00 || syllable > 0xD7A3) return false;
        int n = syllable - 0xAC00;
        initial = INITIALS.charAt(n / 588);
        vowel = VOWELS.charAt((n / 28) % 21);
        tail = n % 28 == 0 ? 0 : FINALS.charAt(n % 28);
        return true;
    }

    public String pending() {
        if (initial == 0) return vowel == 0 ? "" : String.valueOf(vowel);
        if (vowel == 0) return String.valueOf(initial);
        int syllable = INITIALS.indexOf(initial) * 21 + VOWELS.indexOf(vowel);
        return String.valueOf((char) (0xAC00 + syllable * 28 + (tail == 0 ? 0 : FINALS.indexOf(tail))));
    }

    /** Returns the prefix to commit. The caller then displays pending() as the composing region. */
    public String type(char key) {
        if (VOWELS.indexOf(key) >= 0) return typeVowel(key);
        if (key == 0 || INITIALS.indexOf(key) < 0) throw new IllegalArgumentException("Expected a Korean letter");
        if (initial != 0 && vowel != 0) {
            if (tail == 0 && FINALS.indexOf(key) > 0) {
                tail = key;
                return "";
            }
            char combined = combine(FINAL_PAIRS, tail, key);
            if (combined != 0) {
                tail = combined;
                return "";
            }
        }
        String complete = pending();
        reset();
        initial = key;
        return complete;
    }

    private String typeVowel(char key) {
        if (tail != 0) {
            String split = parts(FINAL_PAIRS, tail);
            char nextInitial = split == null ? tail : split.charAt(1);
            tail = split == null ? 0 : split.charAt(0);
            String complete = pending();
            initial = nextInitial;
            vowel = key;
            tail = 0;
            return complete;
        }
        if (vowel == 0) {
            vowel = key;
            return "";
        }
        char combined = combine(VOWEL_PAIRS, vowel, key);
        if (combined != 0) {
            vowel = combined;
            return "";
        }
        String complete = pending();
        reset();
        vowel = key;
        return complete;
    }

    public boolean backspace() {
        if (tail != 0) tail = firstPart(FINAL_PAIRS, tail);
        else if (vowel != 0) vowel = firstPart(VOWEL_PAIRS, vowel);
        else if (initial != 0) initial = 0;
        else return false;
        return true;
    }

    public void reset() {
        initial = vowel = tail = 0;
    }

    private static char combine(String[] pairs, char left, char right) {
        for (String pair : pairs) {
            if (pair.charAt(0) == left && pair.charAt(1) == right) return pair.charAt(2);
        }
        return 0;
    }

    private static String parts(String[] pairs, char combined) {
        for (String pair : pairs) {
            if (pair.charAt(2) == combined) return pair;
        }
        return null;
    }

    private static char firstPart(String[] pairs, char combined) {
        String pair = parts(pairs, combined);
        return pair == null ? 0 : pair.charAt(0);
    }
}
