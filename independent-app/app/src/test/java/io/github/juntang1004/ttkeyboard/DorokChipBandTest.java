package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.graphics.Rect;
import android.graphics.RectF;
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
 * DOROK 4.3.1 space/bottom-row swaps whose score lies between T_SUGGEST and T_AUTO_UU.
 * The original only shows those on the toolbar chip, so 구규가 (chip 국 가) stayed after space.
 * Real MotionEvents go into the laid-out KeyboardPanel, the real KeyboardService and an EditText.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DorokChipBandTest {
    private static final String USER_RAW = "ㄱㅜㄱㅠㄱㅏ";
    private static final int WIDTH = 1080, HEIGHT = 720;
    /**
     * Lower-middle of a bottom-row key (fraction of its height). With DOROK's touch model this is
     * where 국 가 scores between T_SUGGEST and T_AUTO_UU; at .80 and below the bottom edge the
     * original already auto-corrects, and above about .71 it drops the candidate (llr < -9).
     */
    private static final float BAND = .76f;
    private static final float[] BAND_ROWS = {.74f, .76f, .78f};

    private ActivityController<SettingsActivity> activity;
    private ServiceController<KeyboardService> controller;
    private KeyboardService service;
    private KeyboardPanel panel;
    private EditText field;
    private int reads, lastStart, lastEnd;
    private int selectRequests, deletes;
    private boolean noSuffix, staleSuffix, unknownInitialSelection, selectionUnsupported, rejectChange;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        controller = Robolectric.buildService(KeyboardService.class).create();
        service = controller.get();
        field = activity.get().findViewById(R.id.tt_test_field);
        field.requestFocus();
        TypingOptions.setSuggestions(service, true);
        TypingOptions.setAutoCorrect(service, true);
    }

    @After public void finish() {
        controller.destroy();
        activity.pause().stop().destroy();
    }

    private void open(int inputType, int options) throws Exception {
        field.setText("");
        field.setInputType(inputType);
        EditorInfo info = new EditorInfo();
        InputConnection original = field.onCreateInputConnection(info);
        assertNotNull(original);
        info.imeOptions = options;
        info.initialSelStart = unknownInitialSelection ? -1 : field.getSelectionStart();
        info.initialSelEnd = unknownInitialSelection ? -1 : field.getSelectionEnd();
        InputConnection connection = new InputConnectionWrapper(original, false) {
            @Override public CharSequence getTextBeforeCursor(int max, int flags) {
                reads++;
                if (staleSuffix) return "";
                return noSuffix ? null : super.getTextBeforeCursor(max, flags);
            }
            @Override public CharSequence getSelectedText(int flags) {
                reads++;
                return selectionUnsupported ? null : super.getSelectedText(flags);
            }
            @Override public boolean setSelection(int from, int to) {
                selectRequests++;
                return !selectionUnsupported && super.setSelection(from, to);
            }
            @Override public boolean deleteSurroundingText(int before, int after) {
                deletes++;
                return super.deleteSurroundingText(before, after);
            }
            @Override public boolean commitText(CharSequence value, int pos) {
                return !(rejectChange && "국 가".contentEquals(value)) && super.commitText(value, pos);
            }
        };
        service.onCreateInputMethodInterface().startInput(connection, info);
        panel = (KeyboardPanel) service.onCreateInputView();
        panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
        reads = 0;
        lastStart = field.getSelectionStart();
        lastEnd = field.getSelectionEnd();
        awaitModels();
    }

    private void openPlain() throws Exception {
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_NONE);
    }

    @Test public void exactLoanwordSpellingPersistsAndCorrectsBeforeSearch() throws Exception {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_FILTER | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                EditorInfo.IME_ACTION_SEARCH);
        View toolbar = org.robolectric.util.ReflectionHelpers.getField(panel, "toolbar");
        View clipboard = org.robolectric.util.ReflectionHelpers.getField(panel, "tbClip");
        assertEquals(View.VISIBLE, toolbar.getVisibility());
        assertEquals(View.VISIBLE, clipboard.getVisibility());
        java.util.concurrent.atomic.AtomicReference<String> submitted = new java.util.concurrent.atomic.AtomicReference<>();
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            submitted.set(v.getText().toString());
            return true;
        });

        type("ㅇㅠㅌㅡㅂㅜ", 5, null);
        assertEquals("유트부", field.getText().toString());
        assertEquals("유튜브", chipText());
        staleSuffix = true;
        boundary("enter");
        assertEquals("유튜브", submitted.get());
    }

    @Test public void searchWithoutPersonalizedLearningOffersOtherCatalogSpelling() throws Exception {
        SpellBook.setAutomatic(service, true);
        open(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        View phrases = org.robolectric.util.ReflectionHelpers.getField(panel, "tbMsg");
        View clipboard = org.robolectric.util.ReflectionHelpers.getField(panel, "tbClip");
        assertEquals(View.VISIBLE, phrases.getVisibility());
        assertEquals(View.GONE, clipboard.getVisibility());
        type("ㅎㅐㅅㅣㅌㅔㄱㅡ", -1, null);
        assertEquals("해시태그", chipText());
        boundary("space");
        assertEquals("해시태그 ", field.getText().toString());
        assertEquals(0, SpellBook.stats(service, "외래어.해시태그").accepted);
    }

    /** Both bundled assets load on one background thread: the DOROK model first, then the word list. */
    private static void awaitModels() throws Exception {
        long deadline = System.nanoTime() + 8_000_000_000L;
        while (!(KoreanLexicon.attested("국") && DorokTypo.score("국 가") > DorokTypo.score("구규가"))
                && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue("bundled models never loaded", KoreanLexicon.attested("국"));
    }

    private Rect bounds(String key) {
        for (int y = 0; y < panel.getHeight(); y += 3)
            for (int x = 0; x < panel.getWidth(); x += 3) {
                TouchPointers.Cell cell = panel.cellAt(x, y);
                if (cell != null && key.equals(cell.key)) return new Rect(cell.bounds);
            }
        return null;
    }

    private void touch(int action, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try { panel.dispatchTouchEvent(event); } finally { event.recycle(); }
    }

    private void tapAt(float x, float y) {
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        int start = field.getSelectionStart(), end = field.getSelectionEnd();
        service.onUpdateSelection(lastStart, lastEnd, start, end, -1, -1);
        lastStart = start;
        lastEnd = end;
    }

    private void tap(String key, float fx, float fy) {
        Rect r = bounds(key);
        assertNotNull("no key " + key, r);
        tapAt(r.left + r.width() * fx, r.top + r.height() * fy);
    }

    private void tap(String key) { tap(key, .5f, .5f); }

    /** Top edge of the space bar under the centre of {@code letter}'s column. */
    private void tapSpaceUnder(String letter) {
        Rect key = bounds(letter), space = bounds("@space");
        assertTrue(letter + " column must be over the space bar", key.centerX() > space.left && key.centerX() < space.right);
        tapAt(key.exactCenterX(), space.top + space.height() * (1 - BAND));
    }

    /** Letters are centre taps; the letter at {@code edge} is hit on its lower edge; '_' is a space-bar top-edge tap. */
    private void type(String raw, int edge, String column) {
        for (int i = 0; i < raw.length(); i++) {
            String key = String.valueOf(raw.charAt(i));
            if ("_".equals(key)) tapSpaceUnder(column);
            else if (i == edge) tap(key, .5f, BAND);
            else tap(key);
        }
    }

    private void typeUser(float fy) {
        for (int i = 0; i < USER_RAW.length(); i++) {
            String key = String.valueOf(USER_RAW.charAt(i));
            if (i == 3) tap(key, .5f, fy); else tap(key);
        }
    }

    private void boundary(String how) {
        if ("space".equals(how)) tap("@space");
        else if ("enter".equals(how)) tap("@enter");
        else if (bounds(how) != null) tap(how);
        else service.onKey(how);
    }

    private static String suffix(String how) { return "space".equals(how) ? " " : "enter".equals(how) ? "\n" : how; }

    private static View chip(View view) {
        CharSequence label = view.getContentDescription();
        if (label != null && "교정 제안 적용".contentEquals(label)) return view;
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                View found = chip(((ViewGroup) view).getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }

    private String chipText() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(110, java.util.concurrent.TimeUnit.MILLISECONDS);
        View c = chip(panel);
        return c == null || c.getVisibility() != View.VISIBLE ? null : ((TextView) c).getText().toString();
    }

    private void layoutKeyboard() {
        panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
    }

    private void typeBrokenChange(float hit) {
        type("ㅂㅏ", -1, "");
        tap("@shift");
        layoutKeyboard();
        tap("ㄲ");
        layoutKeyboard();
        tap("ㅜ");
        tap("ㅏ", hit, .5f);
    }

    @Test public void brokenCompoundUsesTheTapDirectionAndCanBeUndone() throws Exception {
        for (float hit : new float[]{.18f, .82f}) {
            openPlain();
            typeBrokenChange(hit);
            String expected = hit < .5f ? "바꿔" : "바뀌";
            assertEquals("바꾸ㅏ", text());
            assertEquals(expected, chipText());
            boundary("space");
            assertEquals(expected + " ", text());
            boundary("space");
            assertEquals("바꾸ㅏ ", text());
        }
    }

    @Test public void brokenCompoundLooksAtTheFollowingSyllableBeforeApplying() throws Exception {
        openPlain();
        typeBrokenChange(.5f);
        assertNotNull(chipText());
        boundary("space");
        assertEquals("바꾸ㅏ ", text());

        openPlain();
        typeBrokenChange(.18f);
        type("ㅇㅓ", -1, "");
        assertEquals("바뀌어", chipText());
        boundary("space");
        assertEquals("바뀌어 ", text());
    }

    @Test public void brokenCrossTypeRuleHasItsOwnToggleAndPreservesCompleteWords() throws Exception {
        TypingOptions.setAutoCorrect(service, false);
        openPlain();
        type("ㄷㅏ", -1, "");
        tap("ㅛ", .18f, .5f);
        tap("ㅣ");
        assertEquals("다시", chipText());
        boundary("space");
        assertEquals("다시 ", text());

        openPlain();
        type("ㅎㅏ", -1, "");
        tap("ㅛ", .18f, .5f);
        tap("ㅠ");
        assertEquals("하ㅛㅠ", text());
        assertEquals("하슈", chipText());
        boundary("space");
        assertEquals("하슈 ", text());

        BuiltInCorrectionRule.BROKEN_WORD.setEnabled(service, false);
        openPlain();
        type("ㄷㅏ", -1, "");
        tap("ㅛ", .18f, .5f);
        tap("ㅣ");
        assertNull(chipText());
        boundary("space");
        assertEquals("다ㅛㅣ ", text());

        BuiltInCorrectionRule.BROKEN_WORD.setEnabled(service, true);
        openPlain();
        type("ㄱㅜㄹ", -1, "");
        assertNull(chipText());
        boundary("space");
        type("ㅋㅌ", -1, "");
        assertNull(chipText());
        boundary("space");
        assertEquals("굴 ㅋㅌ ", text());
    }

    @Test public void brokenCompoundComparesTheAdjustedNeighborCenters() throws Exception {
        openPlain();
        Calib.resetParams(service);
        TouchLearning.setEnabled(service, true);
        String keys = "ㅂㅏㄲㅜㅏ";
        float x = TouchGeometry.bounds(TouchGeometry.index(EditorPolicy.Page.KOREAN, "ㅏ")).centerX();
        float[] taps = {Float.NaN, Float.NaN, Float.NaN, Float.NaN, x};
        try {
            for (float shift : new float[]{.35f, -.35f}) {
                Calib.setParam(service, "ㅓ", shift, 0, 1);
                Calib.setParam(service, "ㅣ", shift, 0, 1);
                BrokenWordCorrection.Result result = BrokenWordCorrection.find(keys, "바꾸ㅏ", taps,
                        new boolean[keys.length()], service, false, false);
                assertNotNull(result);
                assertEquals(shift > 0 ? "바꿔" : "바뀌", result.text());
                assertTrue(result.automatic());
            }
        } finally { Calib.resetParams(service); }
    }

    private String text() { return field.getText().toString(); }

    @Test public void horizontalVowelsRepairEitherSideAndRespectTheShiftFace() throws Exception {
        for (String[] pair : new String[][]{
                {"ㅇㅡㅏ", "의"}, {"ㄱㅗㅑ", "괘"}, {"ㄱㅓㅏ", "과"}, {"ㄱㅜㅐ", "궤"}}) {
            openPlain();
            type(pair[0], -1, "");
            assertEquals(pair[1], chipText());
            boundary("space");
            assertEquals(pair[1] + " ", text());
        }
        openPlain();
        type("ㄱㅗ", -1, "");
        tap("@shift");
        layoutKeyboard();
        tap("ㅑ");
        boundary("space");
        assertEquals("고ㅑ ", text());
    }

    @Test public void repeatedKeysAndParticlesAreSeparateBuiltInRules() throws Exception {
        openPlain();
        type("ㄱㅏㅂㅂㄴㅣㄷㅏ", -1, "");
        assertEquals("갑니다", chipText());
        boundary("space");
        assertEquals("갑니다 ", text());
        type("ㅊㅣㄴㄱㅜㅇㅡㄴ", -1, "");
        assertEquals("친구는", chipText());
        boundary("space");
        assertEquals("갑니다 친구는 ", text());

        BuiltInCorrectionRule.REPEATED_KEY.setEnabled(service, false);
        BuiltInCorrectionRule.PARTICLE.setEnabled(service, false);
        openPlain();
        type("ㄱㅏㅂㅂㄴㅣㄷㅏ", -1, "");
        boundary("space");
        type("ㅊㅣㄴㄱㅜㅇㅡㄴ", -1, "");
        boundary("space");
        assertEquals("갑ㅂ니다 친구은 ", text());
    }

    @Test public void registeredRuleWorksOnFirstFocusAndRepeatedEntryWithUnknownInitialSelection() throws Exception {
        assertTrue(TypingOptions.addRule(service, "고ㅓ", "과").ok());
        unknownInitialSelection = true;
        openPlain();
        for (int i = 0; i < 3; i++) {
            type("ㄱㅗㅓㅎㅏㄱ", -1, null);
            assertEquals("과학", chipText());
            boundary("space");
            assertEquals("과학 ", text());
            field.selectAll();
            service.onUpdateSelection(lastStart, lastEnd, 0, field.length(), -1, -1);
            tap("@backspace");
            assertEquals("", text());
        }
    }

    @Test public void excludingRecommendationsUpdatesTheOpenImeAndRetainsPersonalRules() throws Exception {
        assertTrue(TypingOptions.addRule(service, "규ㅏ", "과").ok());
        openPlain();
        type("ㄷㅗㅓ", -1, null);
        assertEquals("돠", chipText());
        boundary("space");
        assertEquals("돠 ", text());
        TypingOptions.setRecommendationEnabled(service, "규ㅏ", false);
        type("ㄱㅠㅏ", -1, null);
        assertNull(chipText());
        boundary("space");
        assertEquals("돠 규ㅏ ", text());
        assertEquals("과", TypingOptions.rules(service).get("규ㅏ"));
        TypingOptions.setRecommendationEnabled(service, "규ㅏ", true);
        type("ㄱㅠㅏ", -1, null);
        boundary("space");
        assertEquals("돠 규ㅏ 과 ", text());
    }

    @Test public void reportedEmbeddedVowelHasDifferentResultsWithOnlyItsTouchHeightChanged() throws Exception {
        String raw = "ㄱㅛㅈㅓㅇㅜㅇㅣㄱㅓㅅㄷㅗ";
        openPlain();
        type("ㄷㅐㅎㅗㅏ", -1, null);
        boundary("space");
        type(raw, -1, null);
        assertEquals("대화 교저우이것도", text());
        assertNull(chipText());
        boundary("space");
        assertEquals("대화 교저우이것도 ", text());

        openPlain();
        type("ㄷㅐㅎㅗㅏ", -1, null);
        boundary("space");
        type(raw, 5, null);
        assertEquals("대화 교저우이것도", text());
        assertEquals("교정 이것도", chipText());
        tap("@backspace");
        tap("ㅗ");
        assertEquals("대화 교저우이것도", text());
        assertEquals("교정 이것도", chipText());
        boundary("space");
        assertEquals("대화 교정 이것도 ", text());
    }

    @Test public void multipleCorrectionsShowTheWholePhraseAndApplyAsOneEdit() throws Exception {
        for (String separator : new String[]{"space", "enter", "chip"}) {
            openPlain();
            type("ㅇㅜㄹㅣㄱㅏㅜㅇㅏㄹㅇㅏㅅㅓㅜㄱㅏㅇㅑ", -1, null);
            assertEquals("우리가ㅜ알아서ㅜ가야", text());
            assertEquals("우리가 알아서 가야", chipText());
            TextView suggestion = (TextView) chip(panel);
            assertEquals(2, suggestion.getMaxLines());
            int narrow = Math.round(360 * panel.getResources().getDisplayMetrics().density);
            panel.measure(View.MeasureSpec.makeMeasureSpec(narrow, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, narrow, panel.getMeasuredHeight());
            android.text.Layout preview = suggestion.getLayout();
            for (int i = 0; i < preview.getLineCount(); i++) assertEquals(0, preview.getEllipsisCount(i));
            if ("chip".equals(separator)) assertTrue(suggestion.performClick());
            else boundary(separator);
            String trailing = "chip".equals(separator) ? "" : suffix(separator);
            assertEquals("우리가 알아서 가야" + trailing, text());
            tap("@backspace");
            assertEquals("우리가ㅜ알아서ㅜ가야" + trailing, text());
        }
    }

    @Test public void isolatedSpaceTypoPreviewsFromFirstSyllableAtDifferentTouchHeights() throws Exception {
        String raw = "ㄱㅣㄴㅡㅇㅇㅣㅜㅅㅐㅇ";
        for (float height : new float[]{.28f, .5f, .78f}) {
            openPlain();
            for (int i = 0; i < raw.length(); i++) {
                String key = raw.substring(i, i + 1);
                if ("ㅜ".equals(key)) tap(key, .5f, height);
                else tap(key);
            }
            assertEquals("기능이ㅜ생", text());
            assertEquals("기능이 생", ((TextView) chip(panel)).getText().toString());
            assertEquals("기능이 생", chipText());
            tap("ㄱ");
            assertEquals("기능이 생ㄱ", chipText());
            tap("ㅕ");
            assertEquals("기능이 생겨", chipText());
            boundary("space");
            assertEquals("기능이 생겨 ", text());
            boundary("space");
            assertEquals("기능이ㅜ생겨 ", text());
        }
    }

    @Test public void pendingCorrectionCanBeUndoneByASpaceBeforeThePreviewDelay() throws Exception {
        openPlain();
        typeUser(.78f);
        noSuffix = true;
        boundary("space");
        assertEquals("구규가 ", text());
        boundary("space");
        assertEquals("구규가 ", text());
        assertEquals(2, deletes); // apply and undo, with one trailing space throughout
    }

    @Test public void twoBackspacesAndRetypingLearnTheFullWordWithoutASpace() throws Exception {
        openPlain();
        type("ㅈㅗㄱㅡㅁㅁ", -1, null);
        tap("ㅣ", .04f, .5f);
        tap("ㄴ");
        assertEquals("조금민", text());
        tap("@backspace");
        tap("@backspace");
        type("ㅏㄴ", -1, null);
        assertEquals("조금만", text());
        service.onFinishInputView(false);
        assertTrue(LearnedTypos.pending(service).stream()
                .anyMatch(pair -> pair.from.equals("조금민") && pair.to.equals("조금만")));
    }

    @Test public void aSpaceAfterAParticleCanBeRestoredEvenFromACenterTap() throws Exception {
        String raw = "ㅁㅜㄴㅈㅏㅇㅇㅡㄴㅜㅈㅣㅇㅜㅓ";
        for (boolean automatic : new boolean[]{true, false}) {
            TypingOptions.setAutoCorrect(service, automatic);
            openPlain();
            type(raw, -1, null);
            assertEquals("문장으누지워", text());
            boundary("space");
            assertEquals(automatic ? "문장은 지워 " : "문장으누지워 ", text());
        }
    }

    @Test public void retypingDoesNotLearnATypoFromTheMiddleOfTheWrongKey() throws Exception {
        TouchLearning.reset(service);
        TouchLearning.setEnabled(service, true);
        Calib.loadHistory(service);
        openPlain();
        type("ㅈㅗㄱㅡㅁㅁㅣㄴ", -1, null);
        assertEquals("조금민", text());
        tap("@backspace");
        tap("@backspace");
        type("ㅏㄴ", -1, null);
        assertEquals("조금만", text());
        assertFalse(LearnedTypos.pending(service).stream().anyMatch(pair -> pair.from.equals("조금민")));
        assertEquals(0, Calib.countSrc('F'));
    }

    @Test public void retypeDiscardsIntermediateWordThatIsDeletedAgain() throws Exception {
        LearnedTypos.clear(service);
        LearnedTypos.setEnabled(service, true);
        openPlain();
        type("ㅈㅣㄱㅡㅁㄱㅓ", -1, null);
        assertEquals("지금거", text());
        tap("@backspace");
        tap("@backspace");
        assertEquals("지금", text());
        tap("@shift");
        panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
        tap("ㄲ");
        panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
        tap("ㅓ");
        assertEquals("지금꺼", text());
        assertTrue(LearnedTypos.pending(service).isEmpty());
        tap("@backspace");
        type("ㅏㅈㅣ", -1, null);
        assertEquals("지금까지", text());
        boundary("space");
        assertFalse(LearnedTypos.pending(service).stream()
                .anyMatch(c -> c.from.equals("지금거") && c.to.equals("지금꺼")));
    }

    @Test public void automaticCorrectionsLearnOnlyTouchesNearTheIntendedKey() throws Exception {
        TypingOptions.addRule(service, "오카", "오타");
        TouchLearning.setEnabled(service, true);
        for (boolean near : new boolean[]{true, false}) {
            for (String[] example : new String[][]{
                    {"ㅇㅡ", "ㅏ", "", "으ㅏ", "의", "ㅣ"},
                    {"ㅇㅗ", "ㅋ", "ㅏ", "오카", "오타", "ㅌ"}}) {
                openPlain();
                TouchHistory.clearPoints(service, null);
                type(example[0], -1, null);
                tap(example[1], near ? .95f : .5f, .5f);
                type(example[2], -1, null);
                assertEquals(example[3], text());
                boundary("space");
                assertEquals(example[4] + " ", text());
                Calib.loadHistory(service);
                long errors = Calib.samples.stream()
                        .filter(sample -> sample.src == 'F' && sample.p.equals(example[1]) && sample.t.equals(example[5]))
                        .count();
                assertEquals(example[3] + " near=" + near, near ? 1 : 0, errors);
            }
        }
    }

    @Test public void retypeLearnsSpaceNeighborOnlyWhenTheExistingRuleDoesNotCoverIt() throws Exception {
        String[][] examples = {{"지그무학습", "지금 학습"}, {"관련되누하위", "관련된 하위"},
                {"인시구안된", "인식 안된"}, {"빨가우파랑", "빨강 파랑"}, {"눌리누터치", "눌린 터치"}};
        for (String[] pair : examples) {
            openPlain();
            for (char key : FixLearn.keys(pair[0])) {
                if (key == 'ㅃ') {
                    tap("@shift");
                    panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
                    panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
                }
                if (key == 'ㅜ') tap("ㅜ", .5f, .96f);
                else tap(String.valueOf(key));
            }
            assertEquals(pair[0], text());
            for (char ignored : FixLearn.keys(pair[0])) tap("@backspace");
            assertEquals("", text());
            for (char key : FixLearn.keys(pair[1])) {
                if (key == 'ㅃ') {
                    tap("@shift");
                    panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
                    panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
                }
                tap(key == ' ' ? "@space" : String.valueOf(key));
            }
            assertEquals(pair[1], text());
            boundary("space");
            assertEquals(pair[0] + ": " + FixLearn.lastSkip, !DorokTypo.spaceRuleCovers(pair[0], pair[1]),
                    LearnedTypos.pending(service).stream()
                    .anyMatch(c -> c.from.equals(pair[0]) && c.to.equals(pair[1])));
        }
    }

    @Test public void aSupportedSpaceRuleCorrectsDesignAgainAndManualRetypeKeepsTheContext() throws Exception {
        String wrong = "디자이누다시", right = "디자인 다시";
        openPlain();
        for (char key : FixLearn.keys(wrong)) {
            if (key == 'ㅜ') tap("ㅜ", .5f, .96f);
            else tap(String.valueOf(key));
        }
        assertEquals(wrong, text());
        boundary("space");
        assertEquals(right + " ", text());

        FixLearn.Result retyped = new FixLearn.Result();
        retyped.typo = wrong;
        retyped.right = right;
        retyped.touches.add(new FixLearn.Learned(Calib.SP, "ㅜ", 1.45f, -.52f, true));
        LearnedTypos.recordRetype(service, retyped);
        assertTrue(LearnedTypos.pending(service).stream().anyMatch(c -> c.from.equals(wrong) && c.to.equals(right)));
    }

    @Test public void retypingAfterPartialDeleteKeepsBothSpacesAndJoinsAnEnding() throws Exception {
        for (boolean learn : new boolean[]{true, false}) {
            LearnedTypos.setEnabled(service, learn);
            openPlain();
            type("ㅇㅜㄹㅣㄱㅏㅜㅇㅏㄹㅇㅏㅅㅓㅜㄱㅏㅇㅑㅜㄱㅔ", -1, null);
            tap("@shift");
            panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
            tap("ㅆ");
            panel.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, WIDTH, panel.getMeasuredHeight());
            assertEquals("우리가 알아서 가야겠", chipText());
            type("ㄴㅔ", -1, null);
            assertEquals("우리가 알아서 가야겠네", chipText());
            tap("@backspace");
            tap("@backspace");
            assertEquals("우리가ㅜ알아서ㅜ가야ㅜ겠", text());
            type("ㄴㅔ", -1, null);
            assertEquals("우리가 알아서 가야겠네", chipText());
            boundary("space");
            assertEquals("우리가 알아서 가야겠네 ", text());
            tap("@backspace");
            assertEquals("우리가ㅜ알아서ㅜ가야ㅜ겠네 ", text());
        }
    }

    @Test public void completeBatchAlsoIncludesAnEmbeddedVowelWithTouchEvidence() throws Exception {
        openPlain();
        type("ㄱㅛㅈㅓㅇㅜㅇㅣㄱㅓㅅㄷㅗㅜㅇㅏㄹㅇㅏㅅㅓㅜㄱㅏㅇㅑ", 5, null);
        assertEquals("교저우이것도ㅜ알아서ㅜ가야", text());
        assertEquals("교정 이것도 알아서 가야", chipText());
        boundary("enter");
        assertEquals("교정 이것도 알아서 가야\n", text());
    }

    @Test public void deletingTheFirstSyllableAllowsTheRetypedWordToBeCorrected() throws Exception {
        openPlain();
        tap("ㅎ");
        tap("@backspace");
        assertEquals("", text());
        type("ㅎㅏㄱㅠㄱㅛ", -1, null);
        assertEquals("학교", chipText());
        boundary("space");
        assertEquals("학교 ", text());
    }

    @Test public void staleBoundaryReadPreservesValidatedStrokesUntilEditorCatchesUp() throws Exception {
        openPlain();
        typeUser(BAND);
        assertEquals("국 가", chipText());
        staleSuffix = true;
        boundary("space");
        staleSuffix = false;
        chipText();
        assertEquals("국 가 ", text());
    }

    @Test public void sameFieldRestartDuringCompositionKeepsRegisteredRule() throws Exception {
        assertTrue(TypingOptions.addRule(service, "고ㅓ", "과").ok());
        openPlain();
        type("ㄱㅗㅓ", -1, null);
        service.onStartInput(service.getCurrentInputEditorInfo(), true);
        type("ㅎㅏㄱ", -1, null);
        assertEquals("과학", chipText());
        boundary("space");
        assertEquals("과학 ", text());
    }

    @Test public void nextLetterFinishesDeferredCorrectionBeforeStartingAnotherWord() throws Exception {
        openPlain();
        typeUser(BAND);
        staleSuffix = true;
        boundary("space");
        staleSuffix = false;
        type("ㅎㅏㄱㄱㅛ", -1, null);
        boundary("space");
        assertEquals("국 가 학교 ", text());
    }

    @Test public void lateCaretAfterCorrectionDoesNotDisarmTheNextWord() throws Exception {
        assertTrue(TypingOptions.addRule(service, "고ㅓ", "과").ok());
        openPlain();
        type("ㄱㅗㅓㅎㅏㄱ", -1, null);
        boundary("space");
        assertEquals("과학 ", text());
        // Echos of the intermediate deletion and replacement arrive after the space.
        // The live field has already advanced to the end of "과학 ".
        service.onUpdateSelection(3, 3, 0, 0, -1, -1);
        service.onUpdateSelection(0, 0, 2, 2, -1, -1);
        type("ㅎㅏㄱㅠㄱㅛ", -1, null);
        boundary("space");
        assertEquals("과학 학교 ", text());
    }

    @Test public void delayedComposingEchoesKeepTheObservedStrokeSequence() throws Exception {
        openPlain();
        for (int i = 0; i < USER_RAW.length(); i++) {
            Rect r = bounds(USER_RAW.substring(i, i + 1));
            float y = r.top + r.height() * (i == 3 ? .74f : .5f);
            touch(MotionEvent.ACTION_DOWN, r.exactCenterX(), y);
            touch(MotionEvent.ACTION_UP, r.exactCenterX(), y);
        }
        assertEquals("구규가", text());
        assertEquals("no synchronous read while the finger is entering letters", 0, reads);
        service.onUpdateSelection(0, 0, 1, 1, 0, 1);
        service.onUpdateSelection(1, 1, 2, 2, 1, 2);
        service.onUpdateSelection(2, 2, 3, 3, 2, 3);
        assertEquals("국 가", chipText());
        boundary("space");
        assertEquals("국 가 ", text());
    }

    // ---- engine-level proof that the user case is in the chip band --------------------------------

    @Test public void editorWithoutSelectionCommandsCanCorrectAndUndo() throws Exception {
        openPlain();
        typeUser(.78f);
        assertEquals("국 가", chipText());
        selectionUnsupported = true;
        int previousSelects = selectRequests, previousDeletes = deletes;
        boundary("space");
        assertEquals("국 가 ", text());
        tap("@backspace");
        assertEquals("구규가 ", text());
        assertEquals(previousSelects, selectRequests);
        assertEquals(previousDeletes + 2, deletes);
    }

    @Test public void rejectedCommitRestoresTheOriginalSuffix() throws Exception {
        openPlain();
        typeUser(.78f);
        assertEquals("국 가", chipText());
        rejectChange = true;
        boundary("space");
        assertEquals("구규가 ", text());
    }

    @Test public void temporaryBoundaryReadFailureCorrectsAfterEditorReceivesSpace() throws Exception {
        openPlain();
        typeUser(.78f);
        assertEquals("국 가", chipText());
        noSuffix = true;
        boundary("space");
        assertEquals("구규가 ", text());
        // EditText supplies one extracted snapshot including the collapsed selection and separator.
        assertNull(chipText());
        assertEquals("국 가 ", text());
        noSuffix = false;
        tap("@backspace");
        assertEquals("구규가 ", text());
    }

    @Test public void rapidBoundaryWithoutPreviewVerifiesTheOriginalBeforeApplying() throws Exception {
        openPlain();
        typeUser(.78f);
        noSuffix = true;
        boundary("space");
        assertEquals("구규가 ", text());
        chipText();
        assertEquals("국 가 ", text());
    }

    @Test public void movedSelectionOrReplacedSuffixCannotReceiveTheDelayedChange() throws Exception {
        for (boolean move : new boolean[]{true, false}) {
            openPlain();
            typeUser(.78f);
            noSuffix = true;
            boundary("space");
            if (move) field.setSelection(0, 1);
            else {
                field.setText("학교로 ");
                field.setSelection(4);
            }
            chipText();
            assertEquals(move ? "구규가 " : "학교로 ", text());
            noSuffix = false;
        }
    }

    @Test public void userCaseScoresInTheOriginalChipOnlyBandAndTheWordListConfirmsIt() throws Exception {
        KoreanLexicon.preload(service);
        awaitModels();
        DorokTypo typo = new DorokTypo();
        RectF yu = TouchGeometry.bounds(TouchGeometry.index(EditorPolicy.Page.KOREAN, "ㅠ"));
        for (float fy : BAND_ROWS) {
            typo.log.clear();
            for (int i = 0; i < USER_RAW.length(); i++) {
                char c = USER_RAW.charAt(i);
                if (i == 3) typo.push(c, yu.centerX(), yu.top + yu.height() * fy, service, false);
                else typo.push(c, Float.NaN, Float.NaN, service, false);
            }
            DorokTypo.Fix fix = typo.findInText(typo.log, "구규가", DorokTypo.windowStart(typo.log));
            assertNotNull("fy " + fy, fix);
            assertEquals("국 가", fix.label);
            assertEquals("구규가", fix.blockKey);
            assertTrue("fy " + fy + " delta " + fix.delta + " is a chip in 4.3.1",
                    fix.delta > DorokTypo.T_SUGGEST && fix.delta <= DorokTypo.T_AUTO_UU);
            assertTrue(DorokTypo.lexicallyConfirmed(fix));
            assertTrue(DorokTypo.automatic(fix));
        }
    }

    // ---- the recorded device path: chip appears, then the boundary --------------------------------

    @Test public void chipOnlyWhenAutomaticCorrectionIsOff() throws Exception {
        TypingOptions.setAutoCorrect(service, false);
        openPlain();
        typeUser(BAND);
        assertEquals("구규가", text());
        assertEquals("국 가", chipText());
        boundary("space");
        assertEquals("automatic off keeps the typed text", "구규가 ", text());
        assertEquals("the chip survives the boundary", "국 가", chipText());
        assertTrue(chip(panel).performClick());
        assertEquals("국 가 ", text());
    }

    @Test public void userCaseIsSplitAutomaticallyAtEveryBoundaryAndUndoneByOneBackspace() throws Exception {
        for (String how : new String[]{"space", "enter", "."}) {
            for (float fy : new float[]{.74f, BAND, .78f, .9f, .97f}) {
                openPlain();
                typeUser(fy);
                assertEquals("구규가", text());
                assertEquals("chip while typing (fy " + fy + ")", "국 가", chipText());
                boundary(how);
                assertEquals(how + " fy " + fy, "국 가" + suffix(how), text());
                assertNull("no stale chip after the automatic fix", chipText());
                tap("@backspace");
                assertEquals("undo " + how, "구규가" + suffix(how), text());
            }
        }
    }

    @Test public void centreTapOfTheUserCaseIsLeftAsTyped() throws Exception {
        // A centre ㅠ is decisive touch evidence for ㅠ in 4.3.1; the lexical rule for centre taps needs gain >= 15.
        openPlain();
        typeUser(.5f);
        boundary("space");
        assertEquals("구규가 ", text());
    }

    // ---- generalisation: each bottom-row key -----------------------------------------------------

    @Test public void chipBandSpaceSwapsGeneraliseToAllFourKeys() throws Exception {
        String[][] cases = {
                {"ㄷㅓㅊㅇㅗㄴㅡㄴ", "2", "더 오는"},                       // ㅊ
                {"ㅇㅐㄷㅡㄹㅇㅣㅍㅂㅗㄹㅓ", "7", "애들이 보러"},              // ㅍ
                {"ㅊㅜㅅㅓㄱㅠㄱㅏㄴㅡㅇㅎㅏㄴ", "5", "추석 가능한"},            // ㅠ
                {"ㄷㅗㄴㅜㅁㅏㄹㅣㄱㅏ", "3", "돈 마리가"}};                 // ㅜ
        for (String[] c : cases) {
            openPlain();
            type(c[0], Integer.parseInt(c[1]), null);
            boundary("space");
            assertEquals(c[0], c[2] + " ", text());
            tap("@backspace");
            assertFalse("undo " + c[0], text().startsWith(c[2]));
        }
    }

    @Test public void chipBandKeepsEnteredSpacesEvenWhenTheModelPrefersABottomLetter() throws Exception {
        String[][] cases = {{"ㅊ", "ㅁㅕ_ㅁㅕㅇㅇㅣ", "며 명이"}, {"ㅍ", "ㅎㅏㄱㅗㅅㅣ_ㅇㅓ", "하고시 어"},
                {"ㅠ", "ㅇㅣㅇ_ㄹㅗ", "잉 로"}, {"ㅜ", "ㅊㅐㅇ_ㄱㅗ", "챙 고"}, {"ㅜ", "ㄱ_ㄹㅗㄱㅏ", "ㄱ 로가"}};
        for (String[] c : cases) {
            openPlain();
            type(c[1], -1, c[0]);
            assertNull(chipText());
            boundary("space");
            assertEquals("space bar under " + c[0], c[2] + " ", text());
        }
    }

    @Test public void knownWordsWithAnEdgeTapAreNeverSplit() throws Exception {
        String[][] words = {{"ㅇㅑㄱㅜㅈㅏㅇㅇㅡㄹ", "3", "야구장을"}, {"ㅅㅔㅅㅜㅎㅏㄱㅗ", "3", "세수하고"},
                {"ㅎㅏㄹㅜㅇㅏㅊㅣㅁㅇㅔ", "3", "하루아침에"}, {"ㄴㅠㅅㅡ", "1", "뉴스"}, {"ㄱㅜㄹㅡㅁ", "1", "구름"}};
        for (String[] w : words) {
            openPlain();
            type(w[0], Integer.parseInt(w[1]), null);
            boundary("space");
            assertEquals(w[2], w[2] + " ", text());
        }
    }

    @Test public void repeatedCryingFacesAreKept() throws Exception {
        for (String face : new String[]{"ㅠ", "ㅜ"}) {
            openPlain();
            tap("ㄴ"); tap("ㅠ"); tap("ㅅ"); tap("ㅡ");
            tap(face, .5f, BAND); tap(face, .5f, BAND);
            boundary("space");
            assertEquals("뉴스" + face + face + " ", text());
            openPlain();
            tap(face, .5f, BAND); tap(face, .5f, BAND); tap(face, .5f, BAND);
            boundary("space");
            assertEquals(face + face + face + " ", text());
        }
    }

    @Test public void privateFieldsAreNotReadOrCorrected() throws Exception {
        open(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        typeUser(BAND);
        assertNull(chipText());
        boundary("space");
        assertEquals("구규가 ", text());
        assertEquals(0, reads);
    }
}
