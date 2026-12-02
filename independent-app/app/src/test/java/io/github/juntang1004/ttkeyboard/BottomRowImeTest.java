package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.graphics.Rect;
import android.os.SystemClock;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.widget.EditText;
import android.widget.TextView;

import java.util.Collections;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

/**
 * Regression for taps on the bottom letter row (ㅊ ㅍ ㅠ ㅜ) that sit directly above the space bar.
 * Everything goes through the shipped path: real MotionEvents into the laid-out KeyboardPanel,
 * the real KeyboardService, a real EditText connection and the shipped Korean lexicon.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BottomRowImeTest {
    private static final String RAW_BABU = "ㅂㅏㅂㅜㅁㅓㄱㅈㅏ";
    private static final int WIDTH = 1080, HEIGHT = 720;

    private ActivityController<SettingsActivity> activity;
    private ServiceController<KeyboardService> controller;
    private KeyboardService service;
    private KeyboardPanel panel;
    private EditText field;
    private InputConnection connection;
    private int reads;
    private int lastStart, lastEnd;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        controller = Robolectric.buildService(KeyboardService.class).create();
        service = controller.get();
        field = activity.get().findViewById(R.id.tt_test_field);
        field.requestFocus();
    }

    @After public void finish() {
        controller.destroy();
        activity.pause().stop().destroy();
    }

    // ---- harness -------------------------------------------------------------------------------

    private void open(int inputType, int options) throws Exception {
        field.setText("");
        field.setInputType(inputType);
        EditorInfo info = new EditorInfo();
        InputConnection original = field.onCreateInputConnection(info);
        assertNotNull(original);
        info.imeOptions = options;
        info.initialSelStart = field.getSelectionStart();
        info.initialSelEnd = field.getSelectionEnd();
        connection = new InputConnectionWrapper(original, false) {
            @Override public CharSequence getTextBeforeCursor(int max, int flags) {
                reads++;
                return super.getTextBeforeCursor(max, flags);
            }
            @Override public CharSequence getSelectedText(int flags) {
                reads++;
                return super.getSelectedText(flags);
            }
        };
        service.onCreateInputMethodInterface().startInput(connection, info);
        panel = (KeyboardPanel) service.onCreateInputView();
        layoutPanel();
        reads = 0;
        lastStart = field.getSelectionStart();
        lastEnd = field.getSelectionEnd();
        awaitLexicon();
    }

    private void openPlain() throws Exception {
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_NONE);
    }

    /** The lexicon loads on a background thread; wait until it can score the sample phrase. */
    private void awaitLexicon() throws Exception {
        long deadline = System.nanoTime() + 8_000_000_000L;
        while (KoreanLexicon.current().analyze(RAW_BABU + " ", Collections.singletonMap(3, " "),
                Collections.emptyMap()).isEmpty() && System.nanoTime() < deadline) Thread.sleep(20);
        assertFalse("shipped lexicon never loaded",
                KoreanLexicon.current().analyze(RAW_BABU + " ", Collections.singletonMap(3, " "),
                        Collections.emptyMap()).isEmpty());
    }

    /** The bounds of the laid-out cell for this key, found through the panel's own hit test. */
    private Rect bounds(String key) {
        for (int y = 0; y < panel.getHeight(); y += 3) {
            for (int x = 0; x < panel.getWidth(); x += 3) {
                TouchPointers.Cell cell = panel.cellAt(x, y);
                if (cell != null && key.equals(cell.key)) return new Rect(cell.bounds);
            }
        }
        return null;
    }

    private void touch(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try {
            panel.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    /** A complete tap at absolute panel coordinates, followed by the editor's selection echo. */
    private void tapAt(float x, float y) {
        tapBeforePreview(x, y);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(110, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void tapBeforePreview(float x, float y) {
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        echo();
    }

    /** Tap a key at fractions (0..1) of its width and height. */
    private void tap(String key, float fx, float fy) {
        Rect r = bounds(key);
        assertNotNull("no key " + key + " on this page", r);
        tapAt(r.left + r.width() * fx, r.top + r.height() * fy);
    }

    private void tap(String key) { tap(key, 0.5f, 0.5f); }

    /** Lower edge of a bottom-row letter inside the space bar's horizontal span. */
    private void tapLetterNearSpace(String key) {
        Rect letter = bounds(key), space = bounds("@space");
        assertNotNull(letter);
        assertNotNull(space);
        int left = Math.max(letter.left, space.left), right = Math.min(letter.right, space.right);
        assertTrue(key + " does not overlap the space bar horizontally", right - left > 4);
        tapAt((left + right) / 2f, letter.top + letter.height() * 0.88f);
    }

    /** What a real editor does after each edit: report the new selection to the service. */
    private void echo() {
        int start = field.getSelectionStart(), end = field.getSelectionEnd();
        service.onUpdateSelection(lastStart, lastEnd, start, end, -1, -1);
        lastStart = start;
        lastEnd = end;
    }

    private void typeBabuMeokja() {
        for (int i = 0; i < RAW_BABU.length(); i++) {
            String key = String.valueOf(RAW_BABU.charAt(i));
            if (i == 3) tapLetterNearSpace(key); else tap(key);
        }
    }

    private static View chip(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        CharSequence label = view.getContentDescription();
        if (label != null && "교정 제안 적용".contentEquals(label)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = chip(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void boundary(String how) {
        switch (how) {
            case "space": tap("@space"); break;
            case "enter": tap("@enter"); break;
            default:
                if (bounds(how) != null) tap(how); else { service.onKey(how); echo(); }
        }
    }

    private String text() { return field.getText().toString(); }

    // ---- tests ---------------------------------------------------------------------------------

    @Test public void spaceBarGeometryIsAboveAndOverlapsTheBottomLetters() throws Exception {
        openPlain();
        Rect space = bounds("@space");
        assertNotNull(space);
        int overlapping = 0;
        for (String key : new String[]{"ㅊ", "ㅍ", "ㅠ", "ㅜ"}) {
            Rect r = bounds(key);
            assertNotNull(key, r);
            assertTrue(key + " must sit directly above the space bar", r.bottom <= space.top + 2);
            if (Math.min(r.right, space.right) - Math.max(r.left, space.left) > 4) overlapping++;
        }
        assertTrue("at least one of ㅊㅍㅠㅜ shares columns with the space bar", overlapping == 4);
    }

    @Test public void lowerEdgeTapOnBottomLetterBecomesSpaceAtEveryBoundary() throws Exception {
        for (String[] boundary : new String[][]{{"space", " "}, {"enter", "\n"}, {".", "."}}) {
            openPlain();
            typeBabuMeokja();
            assertEquals("before the boundary the raw touch stays", "바부먹자", text());
            boundary(boundary[0]);
            assertEquals("boundary " + boundary[0], "밥 먹자" + boundary[1], text());
            // The correction is undone by one backspace and keeps the user's own boundary.
            tap("@backspace");
            assertEquals("undo " + boundary[0], "바부먹자" + boundary[1], text());
        }
    }

    @Test public void centerTapsWithUnambiguousLexicalProofAreCorrectedAtTheBoundary() throws Exception {
        openPlain();
        for (int i = 0; i < RAW_BABU.length(); i++) tap(String.valueOf(RAW_BABU.charAt(i)));
        assertEquals("바부먹자", text());
        tap("@space");
        assertEquals("the lexicon alone proves 밥 먹자, so a clean-centre ㅜ is fixed at the boundary",
                "밥 먹자 ", text());
        tap("@backspace");
        assertEquals("바부먹자 ", text());
    }

    @Test public void centerTapsOfOrdinaryWordsAreNeverRewritten() throws Exception {
        openPlain();
        for (String word : new String[]{"ㅅㅏㄹㅏㅇ", "ㅎㅏㄴㄱㅡㄹ", "ㅂㅏㅂ"}) {
            for (int i = 0; i < word.length(); i++) tap(String.valueOf(word.charAt(i)));
            tap("@space");
        }
        assertEquals("사랑 한글 밥 ", text());
    }

    /** Tap the space bar just below a bottom-row letter. */
    private void tapSpaceNearLetter(String letter) {
        Rect key = bounds(letter), space = bounds("@space");
        assertNotNull(key);
        assertNotNull(space);
        int left = Math.max(key.left, space.left), right = Math.min(key.right, space.right);
        assertTrue(letter + " does not overlap the space bar horizontally", right - left > 4);
        tapAt((left + right) / 2f, space.top + space.height() * 0.08f);
    }

    private boolean overlapsSpace(String letter) {
        Rect key = bounds(letter), space = bounds("@space");
        return key != null && space != null
                && Math.min(key.right, space.right) - Math.max(key.left, space.left) > 4;
    }

    /**
     * Type {@code raw} with real taps. '_' is a space-bar touch near {@code column}; letters listed
     * in {@code edgeAt} are hit on their lower edge toward the space bar; the rest are centre taps.
     */
    private void typeWith(String raw, String column, int... edgeAt) {
        for (int i = 0; i < raw.length(); i++) {
            String key = String.valueOf(raw.charAt(i));
            boolean edge = false;
            for (int e : edgeAt) edge |= e == i;
            if (key.equals("_")) tapSpaceNearLetter(column);
            else if (edge) tapLetterNearSpace(key);
            else tap(key);
        }
    }

    @Test public void everyBottomLetterThatReachesTheSpaceBarFixesAnIntendedSpace() throws Exception {
        openPlain();
        int tested = 0;
        for (String letter : new String[]{"ㅊ", "ㅍ", "ㅠ", "ㅜ"}) {
            if (!overlapsSpace(letter)) continue;
            tested++;
            for (String boundary : new String[]{"space", "enter", "."}) {
                openPlain();
                typeWith("ㅂㅏㅂ" + letter + "ㅁㅓㄱㅈㅏ", null, 3);
                boundary(boundary);
                String end = boundary.equals("space") ? " " : boundary.equals("enter") ? "\n" : ".";
                assertEquals(letter + " then " + boundary, "밥 먹자" + end, text());
            }
        }
        assertEquals("all four bottom letters were exercised", 4, tested);
    }

    @Test public void topEdgeOfSpaceBarNeverBecomesABottomLetter() throws Exception {
        String[][] cases = {{"ㅍ", "ㅇㅏ_ㅡㄷㅏ", "아 ㅡ다"}, {"ㅊ", "ㄱㅣ_ㅏ", "기 ㅏ"},
                {"ㅠ", "ㄴ_ㅅㅡ", "ㄴ 스"}, {"ㅜ", "ㄱ_ㄹㅡㅁ", "ㄱ 름"}};
        int tested = 0;
        for (String[] c : cases) {
            openPlain();
            if (!overlapsSpace(c[0])) continue;
            tested++;
            typeWith(c[1], c[0]);
            assertNull(chip(panel));
            boundary("space");
            assertEquals("space bar over " + c[0] + " should give " + c[2], c[2] + " ", text());
        }
        assertEquals(4, tested);
    }

    @Test public void correctlyTypedKnownWordsWithEdgeTapsAreLeftAlone() throws Exception {
        String[][] words = {{"ㅍ", "ㅇㅏㅍㅡㄷㅏ", "아프다", "2"}, {"ㅊ", "ㄱㅣㅊㅏ", "기차", "2"},
                {"ㅠ", "ㄴㅠㅅㅡ", "뉴스", "1"}, {"ㅜ", "ㄱㅜㄹㅡㅁ", "구름", "1"}};
        for (String[] w : words) {
            openPlain();
            if (!overlapsSpace(w[0])) continue;
            typeWith(w[1], null, Integer.parseInt(w[3]));
            boundary("space");
            assertEquals("valid word with an edge " + w[0], w[2] + " ", text());
        }
    }

    @Test public void userCryingFaceAfterAKnownWordSurvivesEdgeTaps() throws Exception {
        for (String letter : new String[]{"ㅠ", "ㅜ"}) {
            openPlain();
            if (!overlapsSpace(letter)) continue;
            typeWith("ㄴㅠㅅㅡ" + letter + letter, null, 4, 5);
            boundary("space");
            assertEquals("ㅠㅠ/ㅜㅜ the user meant", "뉴스" + letter + letter + " ", text());
        }
    }

    @Test public void tapsOnTheSpaceBarTopEdgeOverALetterColumnStillTypeAspace() throws Exception {
        openPlain();
        tap("ㅂ"); tap("ㅏ"); tap("ㅂ");
        Rect space = bounds("@space");
        Rect letter = bounds("ㅜ");
        int left = Math.max(letter.left, space.left), right = Math.min(letter.right, space.right);
        assertTrue(right > left);
        tapAt((left + right) / 2f, space.top + space.height() * 0.1f);
        tap("ㅁ"); tap("ㅓ"); tap("ㄱ");
        boundary("space");
        assertTrue("a real space-bar touch must stay a space: " + text(), text().startsWith("밥 먹"));
    }

    @Test public void correctDoubleCryingFaceIsKeptAtEveryBoundary() throws Exception {
        for (String boundary : new String[]{"space", "enter", "."}) {
            openPlain();
            tap("ㅠ"); tap("ㅠ");
            boundary(boundary);
            String suffix = boundary.equals("space") ? " " : boundary.equals("enter") ? "\n" : ".";
            assertEquals("center ㅠㅠ at " + boundary, "ㅠㅠ" + suffix, text());
            openPlain();
            tapLetterNearSpace("ㅠ"); tapLetterNearSpace("ㅠ");
            boundary(boundary);
            assertEquals("edge ㅠㅠ at " + boundary, "ㅠㅠ" + suffix, text());
        }
        openPlain();
        tap("ㅜ"); tap("ㅜ");
        boundary("space");
        assertEquals("ㅜㅜ ", text());
    }

    @Test public void automaticAndSuggestionSwitchesAreIndependent() throws Exception {
        // suggestions ON, automatic OFF: chip is offered, text is not rewritten.
        TypingOptions.setSuggestions(service, true);
        TypingOptions.setAutoCorrect(service, false);
        openPlain();
        typeBabuMeokja();
        View chip = chip(panel);
        assertNotNull("suggestion chip", chip);
        assertEquals("밥 먹자", ((TextView) chip).getText().toString());
        boundary("space");
        assertEquals("바부먹자 ", text());
        assertNotNull("chip survives the boundary", chip(panel));
        assertTrue(chip(panel).performClick());
        assertEquals("밥 먹자 ", text());

        // suggestions OFF, automatic ON: no chip while typing, boundary still corrects.
        TypingOptions.setSuggestions(service, false);
        TypingOptions.setAutoCorrect(service, true);
        openPlain();
        typeBabuMeokja();
        assertNull("no chip when suggestions are off", chip(panel));
        assertEquals("바부먹자", text());
        boundary("space");
        assertEquals("밥 먹자 ", text());

        // both OFF: nothing changes and nothing is offered.
        TypingOptions.setAutoCorrect(service, false);
        openPlain();
        typeBabuMeokja();
        assertNull(chip(panel));
        boundary("space");
        assertEquals("바부먹자 ", text());
        assertNull(chip(panel));
    }

    @Test public void privateFieldsGetNoNeighborCorrectionAndNoTextReads() throws Exception {
        // Opt-out of personalised learning is treated as a private editor even though Korean is available.
        open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        typeBabuMeokja();
        assertEquals("바부먹자", text());
        assertNull(chip(panel));
        boundary("space");
        assertEquals("a private editor keeps exactly what was typed", "바부먹자 ", text());
        assertEquals("a private editor is never read", 0, reads);
        // Passwords are ASCII-only: no Korean keys exist to mis-hit.
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 0);
        assertNull(bounds("ㅜ"));
        assertEquals(0, reads);
    }

    @Test public void originalDorokModelRecognizesItsReferenceSentence() throws Exception {
        openPlain();
        typeWith("ㅈㅏㅇㄱㅗㄱ", null);
        tap("ㅠ", .5f, .95f);
        typeWith("ㄱㅏㄱㅣ", null);
        assertEquals("장고규가기", text());
        boundary("space");
        assertEquals("장곡 가기 ", text());
    }

    @Test public void originalModelCorrectsOneAccidentalVowelWithoutPersonalRules() throws Exception {
        openPlain();
        assertTrue(TypingOptions.rules(service).isEmpty());
        typeWith("ㅎㅏㄱㅠㄱㅛ", null);
        assertEquals("하규교", text());
        boundary("space");
        assertEquals("학교 ", text());
        tap("@backspace");
        assertEquals("하규교 ", text());

        openPlain();
        typeWith("ㅎㅏㄱㄱㅛ", null);
        boundary("space");
        assertEquals("학교 ", text());
    }

    @Test public void singleVowelCorrectionAlsoGeneralizesToOtherDictionaryWords() throws Exception {
        openPlain();
        typeWith("ㄱㅣㅁㅠㅊㅣ", null);
        boundary("space");
        assertEquals("김치 ", text());
        typeWith("ㅈㅓㅁㅠㅅㅣㅁ", null);
        boundary("space");
        assertEquals("김치 점심 ", text());
    }

    @Test public void extraVowelBeforeAParticleKeepsTheDictionaryFormTogether() throws Exception {
        for (int[] edge : new int[][]{new int[0], {5}}) {
            openPlain();
            typeWith("ㄱㅛㅅㅣㄹㅜㅇㅔ", null, edge);
            assertEquals("교시루에", text());
            assertNotNull(chip(panel));
            assertEquals("교실에", ((TextView) chip(panel)).getText().toString());
            boundary("space");
            assertEquals("교실에 ", text());
            tap("@backspace");
            assertEquals("교시루에 ", text());
        }
        openPlain();
        typeWith("ㄱㅛㅅㅣㄹㅠㅇㅔㅅㅓ", null);
        boundary("enter");
        assertEquals("교실에서\n", text());
        typeWith("ㅎㅏㄹㅜㅇㅔ", null);
        boundary("space");
        assertEquals("교실에서\n하루에 ", text());
    }

    @Test public void isolatedVowelSpaceSlipsCanBeCorrectedThroughoutOneLine() throws Exception {
        openPlain();
        typeWith("ㅋㅡㄹㄹㅣㅂㅂㅗㄷㅡㅜㅁㅣㄹㅣㅂㅗㄱㅣ", null);
        boundary("space");
        typeWith("ㄷㅏㅅㅣㅜㅎㅏㄴㅂㅓㄴ", null);
        boundary("space");
        typeWith("ㅇㅜㅣㅇㅔㅅㅓㅜㅈㅓㄱㅇㅡㄹ", null);
        tap("@shift");
        // Android relays out the one-shot shifted row, then the normal row after ㄸ.
        layoutPanel();
        tap("ㄸ");
        layoutPanel();
        typeWith("ㅐㄴ", null);
        boundary("enter");
        typeWith("ㄷㅏㅅㅣㅜㅎㅏㄴㅂㅓㄴ", null, 4);
        boundary("space");
        assertEquals("클립보드 미리보기 다시 한번 위에서 적을땐\n다시 한번 ", text());
    }

    @Test public void sameParticleSplitIsCorrectedTwiceWithoutEnter() throws Exception {
        openPlain();
        typeWith("ㅁㅏㅈㅊㅜㅁㅂㅓㅂㅇㅣㅜㅈㅓㄱㅇㅛㅇ", null);
        boundary("space");
        assertEquals("맞춤법이 적용 ", text());
        typeWith("ㅁㅏㅈㅊㅜㅁㅂㅓㅂㅇㅣㅜㅈㅓㄱㅇㅛㅇ", null);
        boundary("space");
        assertEquals("맞춤법이 적용 맞춤법이 적용 ", text());
    }

    @Test public void spaceSuggestionRecoversTheFinalConsonantFromAnAccidentalVowel() throws Exception {
        for (String vowel : new String[]{"ㅜ", "ㅠ"}) {
            openPlain();
            typeWith("ㅁㅏㅈ" + vowel + "ㅊㅜ", null);
            android.view.View preview = panel.findViewWithTag("@accept");
            assertEquals(android.view.View.VISIBLE, preview.getVisibility());
            assertEquals("맞 추", ((android.widget.TextView) preview).getText().toString());
            typeWith("ㅁ", null);
            assertEquals(android.view.View.VISIBLE, preview.getVisibility());
            assertEquals("맞 춤", ((android.widget.TextView) preview).getText().toString());
            typeWith("ㅂㅓㅂ", null);
            assertEquals("ㅜ".equals(vowel) ? "마주춤법" : "마쥬춤법", text());
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(120));
            android.view.View chip = panel.findViewWithTag("@accept");
            assertEquals(android.view.View.VISIBLE, chip.getVisibility());
            assertEquals("맞 춤법", ((android.widget.TextView) chip).getText().toString());
            boundary("space");
            assertEquals("맞 춤법 ", text());
        }
    }

    @Test public void isolatedVowelSplitSurvivesMissingTouchEvidenceWithinTheSameLine() throws Exception {
        openPlain();
        typeWith("ㅇㅏㅍㄱㅡㄹㅈㅏ", null);
        boundary("space");
        String raw = "ㅁㅔㅁㅗㅈㅏㅇㅇㅡㅣㅜㅇㅣㅁㅣㅈㅣ";
        for (int count = 1; count <= 2; count++) {
            for (int i = 0; i < raw.length(); i++) {
                service.onKey(raw.substring(i, i + 1));
                echo();
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(120));
            android.view.View chip = panel.findViewWithTag("@accept");
            assertEquals(android.view.View.VISIBLE, chip.getVisibility());
            assertEquals("메모장의 이미지", ((android.widget.TextView) chip).getText().toString());
            boundary("space");
            assertEquals("앞글자 " + "메모장의 이미지 ".repeat(count), text());
        }
    }

    @Test public void adjacentBottomRowKeysThatFormACompleteSyllableStayTogether() throws Exception {
        for (int[] edge : new int[][]{ {}, {2}, {3}, {2, 3} }) {
            openPlain();
            typeWith("ㄱㅐㅊㅜㄷㅡㄹㅣㅁ", null, edge);
            assertEquals("개추드림", text());
            android.view.View chip = panel.findViewWithTag("@accept");
            assertEquals(android.view.View.GONE, chip.getVisibility());
            boundary("space");
            assertEquals("개추드림 ", text());
        }
    }

    @Test public void pasteChipDoesNotFlashBetweenSuccessiveCorrectionPreviews() throws Exception {
        openPlain();
        panel.setClipboardChip(new ImageClipboardController.Chip("붙여넣기", null, true));
        View paste = panel.findViewWithTag("@pasteclip");
        View correction = panel.findViewWithTag("@accept");
        assertEquals(View.VISIBLE, paste.getVisibility());
        typeWith("ㅁㅏㅈㅜㅊㅜ", null);
        assertEquals("맞 추", ((TextView) correction).getText().toString());
        assertEquals(View.GONE, paste.getVisibility());

        for (String key : new String[]{"ㅁ", "ㅂ", "ㅓ", "ㅂ"}) {
            Rect box = bounds(key);
            assertNotNull(box);
            tapBeforePreview(box.exactCenterX(), box.exactCenterY());
            assertEquals("before preview: " + key, View.GONE, paste.getVisibility());
            if (correction.getVisibility() == View.VISIBLE) assertFalse(correction.isClickable());
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(120));
            assertEquals("after preview: " + key, View.GONE, paste.getVisibility());
        }
        assertEquals("맞 춤법", ((TextView) correction).getText().toString());
        assertTrue(correction.isClickable());
        boundary("space");
        assertEquals("맞 춤법 ", text());
        assertEquals(View.VISIBLE, paste.getVisibility());
    }

    private void layoutPanel() {
        panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
    }

    @Test public void twoIsolatedVowelsInOneRunCanBeUndoneTogether() throws Exception {
        openPlain();
        typeWith("ㄷㅏㅅㅣㅜㅁㅣㄹㅣㅜㅂㅗㄱㅣ", null);
        boundary("space");
        assertEquals("다시 미리 보기 ", text());
        tap("@backspace");
        assertEquals("다시ㅜ미리ㅜ보기 ", text());
    }

    @Test public void repeatedAndTrailingStandaloneVowelsStayIntact() throws Exception {
        openPlain();
        typeWith("ㄷㅏㅅㅣㅜㅜㅁㅣㄹㅣ", null);
        boundary("space");
        typeWith("ㄷㅏㅅㅣㅠㅠㅁㅣㄹㅣ", null);
        boundary("space");
        typeWith("ㄷㅏㅅㅣㅜ", null);
        boundary("space");
        assertEquals("다시ㅜㅜ미리 다시ㅠㅠ미리 다시ㅜ ", text());
    }

    @Test public void pillowNounAndVerbAreDistinguishedAtTheBoundary() throws Exception {
        openPlain();
        typeWith("ㅂㅐㄱㅔ", null);
        boundary("space");
        assertEquals("베개 ", text());
        tap("@backspace");
        assertEquals("배게 ", text());
        openPlain();
        typeWith("ㄴㅐㅁㅅㅐㄱㅏ", null);
        boundary("space");
        typeWith("ㅂㅐㄱㅔ", null);
        boundary("space");
        assertEquals("냄새가 배게 ", text());
        openPlain();
        typeWith("ㅂㅐㄱㅔㄹㅡㄹ", null);
        boundary(".");
        assertEquals("베개를.", text());
    }

    @Test public void registeredRuleAndOriginalExtraVowelCorrectionsAreUndoneTogether() throws Exception {
        TypingOptions.addRule(service, "고ㅓ", "과");
        openPlain();
        typeWith("ㄱㅗㅓㅎㅏㄱㅠㄱㅛㅅㅣㄹㅠ", null);
        assertEquals("고ㅓ하규교시류", text());
        boundary("space");
        assertEquals("과학교실 ", text());
        tap("@backspace");
        assertEquals("고ㅓ하규교시류 ", text());
    }

    @Test public void selectionEchoesAndCaretJumpsAreHandled() throws Exception {
        openPlain();
        typeBabuMeokja();
        // The editor reports each caret move; an own-edit echo must not cancel the pending fix.
        assertEquals(text().length(), field.getSelectionStart());
        boundary("space");
        assertEquals("밥 먹자 ", text());
        assertEquals("caret follows the replacement", text().length(), field.getSelectionStart());
        tap("@backspace");
        assertEquals("바부먹자 ", text());
        assertEquals(text().length(), field.getSelectionStart());

        // A user caret jump in the middle of a word drops the pending correction instead of misapplying it.
        openPlain();
        typeBabuMeokja();
        field.setSelection(0);
        echo();
        assertNull("jump clears the chip", chip(panel));
        boundary("space");
        assertFalse("no stale replacement after a jump: " + text(), text().startsWith("밥 먹"));
    }

    @Test public void manualAcceptOfBottomRowSplitMatchesTheAutomaticResult() throws Exception {
        TypingOptions.setAutoCorrect(service, false);
        openPlain();
        typeBabuMeokja();
        assertTrue(chip(panel).performClick());
        assertEquals("밥 먹자", text());
        assertEquals(text().length(), field.getSelectionStart());
    }
}
