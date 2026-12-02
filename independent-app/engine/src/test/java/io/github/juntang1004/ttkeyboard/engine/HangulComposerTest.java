package io.github.juntang1004.ttkeyboard.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HangulComposerTest {
    private static final String INITIALS = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String VOWELS = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String FINALS = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";
    /** Keystrokes for each vowel and final, written independently of the composer tables. */
    private static final String[] VOWEL_KEYS = {"ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ",
            "ㅗㅐ", "ㅗㅣ", "ㅛ", "ㅜ", "ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ"};
    private static final String[] FINAL_KEYS = {"", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ",
            "ㄹㄱ", "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ", "ㄹㅍ", "ㄹㅎ", "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ",
            "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"};

    /** Types every key and returns committed text followed by the composing text. */
    private static String run(HangulComposer composer, String keys) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < keys.length(); i++) out.append(composer.type(keys.charAt(i)));
        return out.append(composer.pending()).toString();
    }

    private static String run(String keys) {
        return run(new HangulComposer(), keys);
    }

    @Test
    public void reopensCommittedInitialsAndSyllablesWithTheirCompoundParts() {
        HangulComposer composer = new HangulComposer();
        assertFalse(composer.reopen('ㅏ'));
        assertFalse(composer.reopen('ㄳ'));
        assertFalse(composer.reopen(' '));
        assertTrue(composer.reopen('ㄱ'));
        assertFalse(composer.reopen('다'));
        composer.type('ㅏ');
        assertEquals("가", composer.pending());
        for (int code = 0xAC00; code <= 0xD7A3; code++) {
            composer.reset();
            assertTrue(composer.reopen((char) code));
            assertEquals(String.valueOf((char) code), composer.pending());
        }
        composer.reset();
        assertTrue(composer.reopen('닭'));
        assertEquals("달", composer.type('ㅏ'));
        assertEquals("가", composer.pending());
    }

    @Test
    public void composesEverySyllableFromItsKeystrokes() {
        assertEquals(21, VOWEL_KEYS.length);
        assertEquals(28, FINAL_KEYS.length);
        HangulComposer composer = new HangulComposer();
        for (int code = 0xAC00; code <= 0xD7A3; code++) {
            int index = code - 0xAC00;
            String keys = INITIALS.charAt(index / 588) + VOWEL_KEYS[(index % 588) / 28] + FINAL_KEYS[index % 28];
            composer.reset();
            StringBuilder committed = new StringBuilder();
            for (int i = 0; i < keys.length(); i++) committed.append(composer.type(keys.charAt(i)));
            assertEquals("no early commit for " + keys, "", committed.toString());
            assertEquals(keys, String.valueOf((char) code), composer.pending());
        }
    }

    @Test
    public void tablesStayInUnicodeOrder() {
        assertEquals(19, INITIALS.length());
        assertEquals(21, VOWELS.length());
        assertEquals(28, FINALS.length());
        for (int i = 1; i < FINAL_KEYS.length; i++) {
            String keys = "ㄱㅏ" + FINAL_KEYS[i];
            assertEquals(String.valueOf((char) (0xAC00 + i)), run(keys));
        }
    }

    @Test
    public void writesWords() {
        assertEquals("안녕하세요", run("ㅇㅏㄴㄴㅕㅇㅎㅏㅅㅔㅇㅛ"));
        assertEquals("값이", run("ㄱㅏㅂㅅㅇㅣ"));
        assertEquals("있어", run("ㅇㅣㅆㅇㅓ"));
        assertEquals("괜찮아", run("ㄱㅗㅐㄴㅊㅏㄴㅎㅇㅏ"));
        assertEquals("의사", run("ㅇㅡㅣㅅㅏ"));
    }

    @Test
    public void movesFinalConsonantToNextSyllable() {
        assertEquals("가가", run("ㄱㅏㄱㅏ"));
        assertEquals("갑시", run("ㄱㅏㅂㅅㅣ"));
        assertEquals("달가", run("ㄷㅏㄹㄱㅏ"));
        assertEquals("안하", run("ㅇㅏㄴㅎㅏ"));
        assertEquals("까까", run("ㄲㅏㄲㅏ"));
    }

    @Test
    public void movingFinalCommitsOnlyTheFinishedSyllable() {
        HangulComposer composer = new HangulComposer();
        assertEquals("", composer.type('ㄷ'));
        assertEquals("", composer.type('ㅏ'));
        assertEquals("", composer.type('ㄹ'));
        assertEquals("", composer.type('ㄱ'));
        assertEquals("닭", composer.pending());
        assertEquals("달", composer.type('ㅏ'));
        assertEquals("가", composer.pending());
    }

    @Test
    public void doubleConsonantsThatCannotEndASyllableStartANewOne() {
        assertEquals("다ㄸ", run("ㄷㅏㄸ"));
        assertEquals("다ㅃ", run("ㄷㅏㅃ"));
        assertEquals("다ㅉ", run("ㄷㅏㅉ"));
        assertEquals("닭ㅅ", run("ㄷㅏㄹㄱㅅ"));
    }

    @Test
    public void looseJamoCommitSeparately() {
        assertEquals("ㄱㄴ", run("ㄱㄴ"));
        assertEquals("ㅏㅏ", run("ㅏㅏ"));
        assertEquals("ㅘ", run("ㅗㅏ"));
        assertEquals("ㅏ가", run("ㅏㄱㅏ"));
        assertEquals("ㅗ", run("ㅗ"));
    }

    @Test
    public void vowelsThatDoNotCombineStartANewSyllable() {
        assertEquals("고ㅓ", run("ㄱㅗㅓ"));
        assertEquals("과ㅏ", run("ㄱㅗㅏㅏ"));
    }

    @Test
    public void backspaceRemovesOneJamoAtATime() {
        HangulComposer composer = new HangulComposer();
        run(composer, "ㄱㅗㅏㄹㄱ");
        assertEquals("괅", composer.pending());
        String[] expected = {"괄", "과", "고", "ㄱ", ""};
        for (String step : expected) {
            assertTrue(composer.backspace());
            assertEquals(step, composer.pending());
        }
        assertTrue(composer.isEmpty());
        assertFalse(composer.backspace());
    }

    @Test
    public void backspaceOnLooseCompoundVowel() {
        HangulComposer composer = new HangulComposer();
        run(composer, "ㅜㅣ");
        assertEquals("ㅟ", composer.pending());
        assertTrue(composer.backspace());
        assertEquals("ㅜ", composer.pending());
        assertTrue(composer.backspace());
        assertTrue(composer.isEmpty());
    }

    @Test
    public void typingAfterBackspaceRecombines() {
        HangulComposer composer = new HangulComposer();
        run(composer, "ㄷㅏㄹㄱ");
        composer.backspace();
        assertEquals("달", composer.pending());
        assertEquals("", composer.type('ㅁ'));
        assertEquals("닮", composer.pending());
    }

    @Test
    public void resetClearsState() {
        HangulComposer composer = new HangulComposer();
        run(composer, "ㅎㅏㄴ");
        assertFalse(composer.isEmpty());
        composer.reset();
        assertTrue(composer.isEmpty());
        assertEquals("", composer.pending());
        assertEquals("", composer.type('ㄱ'));
        assertEquals("ㄱ", composer.pending());
    }

    @Test
    public void recognisesOnlyCompatibilityJamo() {
        for (int i = 0; i < INITIALS.length(); i++) assertTrue(HangulComposer.isJamo(INITIALS.charAt(i)));
        for (int i = 0; i < VOWELS.length(); i++) assertTrue(HangulComposer.isJamo(VOWELS.charAt(i)));
        for (char c : new char[] {'a', 'A', '1', ' ', '가', 'ㄳ', 'ㅀ', 'ᄀ', '\u0000'}) {
            assertFalse(String.valueOf((int) c), HangulComposer.isJamo(c));
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNonJamo() {
        new HangulComposer().type('a');
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsCompoundFinalAsKey() {
        new HangulComposer().type('ㄳ');
    }
}
