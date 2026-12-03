package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
import android.widget.GridView;
import android.widget.PopupWindow;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowVibrator;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w360dp-h740dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class KeyboardFieldLayoutTest {
    private static final String[][] SYMBOL_ROWS = {
            {"%=&·*_+-<>", "!@#:;^/()", "'\"~♡.,?"},
            {"≠₩÷×$¥|\\{}", "○●□■※☆★[]", "←↑↓→↔≪≫"}
    };
    private static final int[] BOTTOM_PER_THOUSAND = {128, 104, 104, 408, 104, 152};
    private final List<String> requests = new ArrayList<>();
    private ActivityController<Activity> activity;
    private KeyboardPanel panel;
    private boolean secondSymbols;

    @Before public void attachPanel() {
        activity = Robolectric.buildActivity(Activity.class).setup();
        panel = new KeyboardPanel(activity.get(), key -> {
            requests.add(key);
            if ("@more".equals(key)) {
                secondSymbols = !secondSymbols;
                panel.show(EditorPolicy.Page.SYMBOLS, false, false, "완료", secondSymbols);
            }
        });
        activity.get().setContentView(panel);
    }

    @After public void closeActivity() {
        activity.pause().stop().destroy();
    }

    @Test public void numericPhoneAndDateKeypadsOfferLettersAndReturnFromLettersOrSymbols() {
        EditorPolicy.Page[] fields = {EditorPolicy.Page.NUMBER, EditorPolicy.Page.PHONE, EditorPolicy.Page.DATE};
        String[] labels = {"숫자", "전화", "날짜"};
        for (int i = 0; i < fields.length; i++) {
            EditorPolicy.Page base = fields[i];
            String back = "원래 " + labels[i] + " 자판으로";
            requests.clear();
            panel.setFieldPolicy(base, false);
            show(base);
            assertNull(find(panel, back));
            press("문자 자판으로");
            show(EditorPolicy.Page.ENGLISH);
            press(back);
            show(base);
            assertNotNull(find(panel, "0"));
            press("문자 자판으로");
            show(EditorPolicy.Page.ENGLISH);
            press("숫자와 기호");
            show(EditorPolicy.Page.SYMBOLS);
            press(back);
            show(base);
            assertNull(find(panel, back));
            assertEquals(Arrays.asList("@language", "@keypad", "@language", "@symbols", "@keypad"), requests);
        }
    }

    @Test public void pinOnlyOffersDigitsAndEditingWhileOrdinaryNumericFieldsKeepPunctuation() {
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, false, false);
        show(EditorPolicy.Page.NUMBER);
        assertNotNull(find(panel, "문자 자판으로"));
        for (String symbol : Arrays.asList("+", "-", ".", ",", "공백")) press(symbol);
        assertEquals(Arrays.asList("+", "-", ".", ",", "@space"), requests);
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, true, false);
        show(EditorPolicy.Page.NUMBER);
        View oldSpace = find(panel, "공백");
        assertNotNull(oldSpace);
        assertNotNull(find(panel, "."));

        requests.clear();
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, true, true);
        show(EditorPolicy.Page.NUMBER);
        for (String missing : Arrays.asList("+", "-", ".", ",", "공백", "문자 자판으로")) {
            assertNull(missing, find(panel, missing));
        }
        oldSpace.performClick();
        assertTrue("old space control must not dispatch to the PIN field", requests.isEmpty());
        show(EditorPolicy.Page.ENGLISH);
        assertNull(find(panel, "q"));
        assertNull(find(panel, "문자 자판으로"));
        assertNull(find(panel, "이모지 자판"));
        show(EditorPolicy.Page.EMOJI);
        assertNull(find(panel, "😀"));
        for (int i = 0; i < 10; i++) press(String.valueOf(i));
        press("지우기");
        press("엔터, 완료");
        assertEquals(Arrays.asList("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "@backspace", "@enter"),
                requests);
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, false, true);
        show(EditorPolicy.Page.NUMBER);
        assertNull(find(panel, "공백"));
        assertNull(find(panel, "."));
        panel.setFieldPolicy(EditorPolicy.Page.NUMBER, false, false);
        show(EditorPolicy.Page.NUMBER);
        assertNotNull(find(panel, "공백"));
        assertNotNull(find(panel, "."));
    }

    @Test public void forcedAsciiProvidesAtSignAndOnlyAsciiLiteralsOnBothSymbolPages() {
        panel.setFieldPolicy(EditorPolicy.Page.ENGLISH, true);
        show(EditorPolicy.Page.ENGLISH);
        assertNull(find(panel, "한국어로 전환"));
        assertNull(find(panel, "이모지 자판"));
        press("@");
        press("/");
        press("숫자와 기호");
        assertEquals(Arrays.asList("@", "/", "@symbols"), requests);
        show(EditorPolicy.Page.SYMBOLS);
        assertNull(find(panel, "이모지 자판"));
        assertAllSymbolButtonsEmitAscii();
        press("기호 페이지 전환");
        assertNotNull(find(panel, "0"));
        assertAllSymbolButtonsEmitAscii();
        press("기호 페이지 전환");
        requests.clear();
        press("문자 자판으로");
        assertEquals(Collections.singletonList("@symbols"), requests);
    }

    @Test public void toolbarOffersOneCenteredSuggestionAndHidesItForPrivateFields() {
        show(EditorPolicy.Page.KOREAN);
        assertNull(find(panel, "한국어 · 두벌식, 입력기 선택"));
        assertNull(find(panel, "입력기 선택"));
        assertNull(find(panel, "커서 왼쪽"));
        assertNull(find(panel, "커서 오른쪽"));
        assertNotNull(find(panel, "키보드 설정"));
        panel.setPrivateField(false);
        panel.setSuggestion("되게");
        press("교정 제안 적용");
        assertNull(find(panel, "교정 제안 닫기"));
        assertEquals(Collections.singletonList("@accept"), requests);
        panel.setPrivateField(true);
        panel.setSuggestion("되게");
        for (String name : Arrays.asList("교정 제안 적용", "교정 제안 닫기")) {
            View action = find(panel, name);
            assertTrue(name, action == null || !action.isShown());
        }
    }

    @Test public void toolbarUsesUpdatedToolOrderAndSwitchesTheMiddleChipOnTap() {
        panel.setPrivateField(false);
        show(EditorPolicy.Page.KOREAN);
        ViewGroup bar = (ViewGroup) panel.getChildAt(0);
        List<String> commands = new ArrayList<>();
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            commands.add(child.getTag() == null ? "chips" : (String) child.getTag());
        }
        assertEquals(Arrays.asList("@tool:phrases", "@clipboard", "@tool:sketch", "chips",
                "@voice", "@undo", "@settings"), commands);
        panel.setClipboardChip(new ImageClipboardController.Chip("붙여넣기", null, true));
        measure(360, 740);
        View copy = bar.findViewWithTag("@pasteclip"), fix = bar.findViewWithTag("@accept");
        assertEquals(View.VISIBLE, copy.getVisibility());
        panel.setSuggestion("국 가");
        measure(360, 740);
        assertEquals(View.GONE, copy.getVisibility());
        assertEquals(copy.getParent(), fix.getParent());
        assertEquals("국 가", ((TextView) fix).getText().toString());
        Rect bounds = new Rect();
        fix.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(fix, bounds);
        tapRootAt(bounds.exactCenterX(), bounds.exactCenterY());
        assertEquals(Collections.singletonList("@accept"), requests);
        panel.setSuggestion(null);
        measure(360, 740);
        copy.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(copy, bounds);
        tapRootAt(bounds.exactCenterX(), bounds.exactCenterY());
        assertEquals(Arrays.asList("@accept", "@pasteclip"), requests);
    }

    @Test public void adjacentKoreanAndEnglishKeysKeepTheirOwnSideOfTheHitBoundary() {
        panel.setPrivateField(false);
        for (boolean korean : new boolean[] {true, false}) {
            show(korean ? EditorPolicy.Page.KOREAN : EditorPolicy.Page.ENGLISH);
            String first = korean ? "ㅂ" : "q";
            String second = korean ? "ㅈ" : "w";
            Rect a = keyBounds(first);
            Rect b = keyBounds(second);
            assertEquals(a.right, b.left);
            requests.clear();
            tapRootAt(a.right - 1, a.exactCenterY());
            tapRootAt(b.left, b.exactCenterY());
            assertEquals(Arrays.asList(first, second), requests);
        }
    }

    private Rect keyBounds(String name) {
        View key = find(panel, name);
        assertNotNull(name, key);
        Rect bounds = new Rect(0, 0, key.getWidth(), key.getHeight());
        panel.offsetDescendantRectToMyCoords(key, bounds);
        return bounds;
    }

    private void tapRootAt(float x, float y) {
        long start = SystemClock.uptimeMillis();
        for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0);
            try {
                assertTrue(panel.dispatchTouchEvent(event));
            } finally {
                event.recycle();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.MILLISECONDS);
        }
    }

    private void assertAllSymbolButtonsEmitAscii() {
        requests.clear();
        // The final three typing rows precede the fixed utility row, with optional digits above.
        int bottom = panel.getChildCount() - 1;
        for (int r = bottom - 3; r < bottom; r++) {
            ViewGroup row = (ViewGroup) panel.getChildAt(r);
            int first = r == bottom - 1 ? 1 : 0;
            int last = row.getChildCount() - (r == bottom - 1 ? 1 : 0);
            for (int k = first; k < last; k++) {
                TextView key = (TextView) row.getChildAt(k);
                String label = key.getText().toString();
                assertEquals("single-character label", 1, label.length());
                assertTrue("non-ASCII key " + label, label.charAt(0) >= 32 && label.charAt(0) < 127);
                int before = requests.size();
                assertTrue(key.performClick());
                assertEquals(before + 1, requests.size());
                assertEquals(label, requests.get(before));
            }
        }
        assertEquals(27, requests.size());
        press(".");
        assertEquals(".", requests.get(27));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void portraitPagesKeepTheirRowsAtTheSamePixelPositions() {
        checkPageGeometry(360, 740);
    }

    @Test @Config(qualifiers = "ko-rKR-w640dp-h320dp-land-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void rotatedPagesKeepTheirRowsAtTheSamePixelPositions() {
        checkPageGeometry(640, 320);
    }

    private void checkPageGeometry(int width, int height) {
        for (boolean digits : new boolean[] {false, true}) {
            int minimum = 0;
            for (int percent : new int[] {80, 100, 150}) {
                KeyboardOptions.setHeightPercent(activity.get(), percent);
                KeyboardOptions.setNumberRow(activity.get(), digits);
                panel.setFieldPolicy(EditorPolicy.Page.KOREAN, false);
                showAt(EditorPolicy.Page.KOREAN, width, height);
                int[] reference = rowEdges();
                if (width < height && percent <= 100) {
                    assertEquals(36, panel.getChildAt(0).getHeight());
                    assertEquals("reference typing row pitch (mdpi)",
                            54.5 * percent / 100.0, panel.getChildAt(1).getHeight(), 1.0);
                }
                if (percent == 80) minimum = panel.getHeight();
                else if (width < height) assertTrue("height setting takes effect", panel.getHeight() > minimum);
                else assertTrue("landscape height remains bounded", panel.getHeight() >= minimum);
                assertEquals(digits ? 6 : 5, panel.getChildCount());
                assertTrue("editor remains visible", panel.getHeight() < height * .65);
                for (EditorPolicy.Page page : new EditorPolicy.Page[] {
                        EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH,
                        EditorPolicy.Page.SYMBOLS, EditorPolicy.Page.EMOJI}) {
                    showAt(page, width, height);
                    if (page == EditorPolicy.Page.EMOJI) {
                        assertEquals(reference[0], panel.getHeight());
                        assertNotNull(find(panel, "이모지 닫기"));
                        continue;
                    }
                    assertArrayEquals(page.name(), reference, rowEdges());
                    assertGridAndBottom();
                    if (digits) assertEquals("1234567890", printableRow(1));
                    if (page == EditorPolicy.Page.SYMBOLS) {
                        for (int side = 0; side < 2; side++) {
                            assertArrayEquals(reference, rowEdges());
                            assertEquals((side + 1) + "/2", ((TextView) find(panel, "기호 페이지 전환")).getText());
                            for (int i = 0; i < 3; i++) {
                                assertEquals("symbol page " + (side + 1) + ", row " + (i + 1),
                                        SYMBOL_ROWS[side][i], symbolRow(i));
                            }
                            press("기호 페이지 전환");
                            measure(width, height);
                        }
                    }
                }
            }
        }
    }

    private int[] rowEdges() {
        int[] positions = new int[1 + panel.getChildCount() * 2];
        positions[0] = panel.getHeight();
        for (int n = 0; n < panel.getChildCount(); n++) {
            View row = panel.getChildAt(n);
            positions[1 + 2 * n] = row.getTop();
            positions[2 + 2 * n] = row.getBottom();
            assertTrue("positive row height", row.getHeight() > 0);
            if (n > 0) assertTrue("row overlap", row.getTop() >= panel.getChildAt(n - 1).getBottom());
        }
        return positions;
    }

    private void assertGridAndBottom() {
        int first = panel.getChildCount() - 4;
        ViewGroup top = (ViewGroup) panel.getChildAt(first);
        assertEquals(10, top.getChildCount());
        for (int i = 0; i < 10; i++) {
            assertEquals(top.getWidth() * i / 10.0, top.getChildAt(i).getLeft(), 2.0);
        }
        ViewGroup middle = (ViewGroup) panel.getChildAt(first + 1);
        assertEquals(11, middle.getChildCount());
        assertFalse(middle.getChildAt(0).isClickable());
        assertEquals(middle.getWidth() * .44 / 9.88, middle.getChildAt(1).getLeft(), 2.0);
        assertEquals(middle.getWidth() * 9.44 / 9.88, middle.getChildAt(9).getRight(), 2.0);
        ViewGroup third = (ViewGroup) panel.getChildAt(first + 2);
        assertEquals(9, third.getChildCount());
        assertEquals(third.getWidth() * 1.44 / 9.88, third.getChildAt(0).getWidth(), 2.0);
        assertEquals(third.getWidth() * 1.44 / 9.88, third.getChildAt(8).getWidth(), 2.0);
        assertEquals("지우기", third.getChildAt(8).getContentDescription());
        ViewGroup bottom = (ViewGroup) panel.getChildAt(panel.getChildCount() - 1);
        assertEquals(BOTTOM_PER_THOUSAND.length, bottom.getChildCount());
        int right = 0;
        int accumulated = 0;
        for (int i = 0; i < BOTTOM_PER_THOUSAND.length; i++) {
            View key = bottom.getChildAt(i);
            assertEquals(right, key.getLeft());
            assertTrue(key.isClickable());
            assertNotNull(key.getContentDescription());
            accumulated += BOTTOM_PER_THOUSAND[i];
            right = key.getRight();
            assertEquals("cumulative boundary at slot " + i,
                    bottom.getWidth() * accumulated / 1000.0, right, 3.0);
        }
        assertEquals(bottom.getWidth(), right);
        assertEquals("이모지 자판", bottom.getChildAt(2).getContentDescription());
        assertEquals("공백", bottom.getChildAt(3).getContentDescription());
        assertEquals(".", bottom.getChildAt(4).getContentDescription());
        assertEquals("엔터, 완료", bottom.getChildAt(5).getContentDescription());
        assertTrue(bottom.getChildAt(2) instanceof ImageButton);
    }

    private String printableRow(int rowNumber) {
        ViewGroup row = (ViewGroup) panel.getChildAt(rowNumber);
        StringBuilder labels = new StringBuilder();
        for (int n = 0; n < row.getChildCount(); n++) {
            labels.append(((TextView) row.getChildAt(n)).getText());
        }
        return labels.toString();
    }

    private String symbolRow(int index) {
        ViewGroup row = (ViewGroup) panel.getChildAt(panel.getChildCount() - 4 + index);
        int first = index == 0 ? 0 : 1;
        int last = row.getChildCount() - (index == 0 ? 0 : 1);
        StringBuilder labels = new StringBuilder();
        for (int i = first; i < last; i++) {
            View key = row.getChildAt(i);
            CharSequence glyph = ((TextView) key).getText();
            assertEquals(glyph, key.getContentDescription());
            labels.append(glyph);
        }
        return labels.toString();
    }

    @Test public void accessibilityLongPressEntersEveryDigitWhenNumberRowIsHidden() {
        for (EditorPolicy.Page page : new EditorPolicy.Page[] {EditorPolicy.Page.KOREAN,
                EditorPolicy.Page.ENGLISH, EditorPolicy.Page.SYMBOLS}) {
            for (boolean numbers : new boolean[] {false, true}) {
                KeyboardOptions.setNumberRow(activity.get(), numbers);
                show(page);
                checkDigitShortcuts(numbers);
                if (page == EditorPolicy.Page.SYMBOLS) {
                    press("기호 페이지 전환");
                    checkDigitShortcuts(numbers);
                    press("기호 페이지 전환");
                }
            }
        }
    }

    private void checkDigitShortcuts(boolean numbers) {
        ViewGroup first = (ViewGroup) panel.getChildAt(panel.getChildCount() - 4);
        assertEquals(10, first.getChildCount());
        for (int i = 0; i < 10; i++) {
            View key = first.getChildAt(i);
            String digit = Integer.toString((i + 1) % 10);
            AccessibilityNodeInfo node = key.createAccessibilityNodeInfo();
            int digitAction = 0;
            for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
                if (("숫자 " + digit + " 입력").equals(action.getLabel())) digitAction = action.getId();
            }
            node.recycle();
            assertEquals("accessible digit " + digit, !numbers, digitAction != 0);
            if (numbers) continue;
            requests.clear();
            assertTrue(key.performAccessibilityAction(digitAction, null));
            assertEquals(Collections.singletonList(digit), requests);
        }
    }

    @Test public void heldKeysCommitOnlyOnReleaseAndSlideChoosesNextAlternative() {
        KeyboardOptions.setNumberRow(activity.get(), true);
        showAt(EditorPolicy.Page.KOREAN, 360, 740);
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        Rect key = new Rect();
        for (String glyph : new String[]{"ㅁ", "ㅊ", "ㅌ"}) {
            View view = find(panel, glyph);
            assertNotNull(view);
            view.getDrawingRect(key);
            panel.offsetDescendantRectToMyCoords(view, key);
            float x = key.exactCenterX(), y = key.exactCenterY();
            long down = SystemClock.uptimeMillis();
            requests.clear();
            sendMotion(panel, down, MotionEvent.ACTION_DOWN, x, y);
            clock.idleFor(TouchPointers.popupHoldDelayMillis(), TimeUnit.MILLISECONDS);
            drawAlternatePopup();
            assertTrue(requests.isEmpty());
            if ("ㅊ".equals(glyph)) {
                x += 39;
                sendMotion(panel, down, MotionEvent.ACTION_MOVE, x, y);
            }
            sendMotion(panel, down, "ㅌ".equals(glyph) ? MotionEvent.ACTION_CANCEL : MotionEvent.ACTION_UP, x, y);
            assertEquals("ㅌ".equals(glyph) ? Collections.emptyList()
                    : Collections.singletonList("ㅊ".equals(glyph) ? "`" : "!"), requests);
        }
    }

    @Test public void hangulAlternatesDefaultToShiftedLettersAndSlideRightForSymbols() {
        KeyboardOptions.setNumberRow(activity.get(), true);
        showAt(EditorPolicy.Page.KOREAN, 360, 740);
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        String keys = "ㅂㅈㄷㄱㅅㅐㅔ", preferred = "ㅃㅉㄸㄲㅆㅒㅖ", symbols = "%=&·*<>";
        for (int i = 0; i < keys.length(); i++) {
            for (boolean swipeRight : new boolean[]{false, true}) {
                clock.idle();
                measure(360, 740);
                String glyph = keys.substring(i, i + 1);
                View view = find(panel, glyph);
                Rect bounds = new Rect();
                view.getDrawingRect(bounds);
                panel.offsetDescendantRectToMyCoords(view, bounds);
                float x = bounds.exactCenterX(), y = bounds.exactCenterY();
                assertEquals(glyph, panel.cellAt(x, y).key);
                requests.clear();
                long down = SystemClock.uptimeMillis();
                sendMotion(panel, down, MotionEvent.ACTION_DOWN, x, y);
                clock.idleFor(TouchPointers.popupHoldDelayMillis(), TimeUnit.MILLISECONDS);
                assertNotNull(glyph + ", swipe=" + swipeRight, alternatePopup());
                drawAlternatePopup();
                ViewGroup choices = (ViewGroup) alternatePopup().getContentView();
                assertEquals(preferred.substring(i, i + 1), ((TextView) choices.getChildAt(0)).getText().toString());
                assertEquals(symbols.substring(i, i + 1), ((TextView) choices.getChildAt(1)).getText().toString());
                assertTrue(requests.isEmpty());
                float end = swipeRight ? Math.min(x + 34, panel.getWidth() - 1) : x;
                if (swipeRight) sendMotion(panel, down, MotionEvent.ACTION_MOVE, end, y);
                sendMotion(panel, down, MotionEvent.ACTION_UP, end, y);
                String expected = (swipeRight ? symbols : preferred).substring(i, i + 1);
                assertEquals(Collections.singletonList(expected), requests);
            }
        }
    }

    @Test public void popupFirstFrameEnablesAlternativeAndStartsVibration() {
        KeyboardOptions.setNumberRow(activity.get(), true);
        KeyboardOptions.setVibrationStrength(activity.get(), 50);
        Settings.System.putInt(activity.get().getContentResolver(), Settings.System.HAPTIC_FEEDBACK_ENABLED, 1);
        ShadowVibrator motor = Shadows.shadowOf(activity.get().getSystemService(Vibrator.class));
        motor.setHasVibrator(true);
        showAt(EditorPolicy.Page.ENGLISH, 360, 740);
        View key = find(panel, "s");
        Rect bounds = new Rect();
        key.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(key, bounds);
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        long delay = android.view.ViewConfiguration.getLongPressTimeout() / 2L;

        long down = SystemClock.uptimeMillis();
        sendMotion(panel, down, MotionEvent.ACTION_DOWN, x, y);
        panel.postDelayed(() -> {
            assertNotNull(alternatePopup());
            assertFalse(panel.alternatesReady());
            assertFalse(motor.isVibrating());
            sendMotion(panel, down, MotionEvent.ACTION_UP, x, y);
        }, delay);
        clock.idleFor(delay, TimeUnit.MILLISECONDS);
        assertEquals(Collections.singletonList("s"), requests);
        assertNull(alternatePopup());

        requests.clear();
        clock.idleFor(50, TimeUnit.MILLISECONDS);
        measure(360, 740);
        long nextDown = SystemClock.uptimeMillis();
        sendMotion(panel, nextDown, MotionEvent.ACTION_DOWN, x, y);
        clock.idleFor(delay - 1, TimeUnit.MILLISECONDS);
        assertNull(alternatePopup());
        clock.idleFor(1, TimeUnit.MILLISECONDS);
        assertFalse(panel.alternatesReady());
        assertFalse(motor.isVibrating());
        drawAlternatePopup();
        assertTrue(panel.alternatesReady());
        assertTrue(motor.isVibrating());
        assertTrue(requests.isEmpty());
        clock.idleFor(50, TimeUnit.MILLISECONDS);
        assertFalse(motor.isVibrating());
        sendMotion(panel, nextDown, MotionEvent.ACTION_UP, x, y);
        assertEquals(Collections.singletonList("@"), requests);
        assertFalse(motor.isVibrating());
    }

    @Test public void numberRowMatchesLetterSizeAndAlternatesFollowNewSymbolPositions() {
        KeyboardOptions.setNumberRow(activity.get(), true);
        for (EditorPolicy.Page page : new EditorPolicy.Page[]{EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH}) {
            showAt(page, 360, 740);
            boolean korean = page == EditorPolicy.Page.KOREAN;
            String middle = korean ? "ㅁㄴㅇㄹㅎㅗ" : "asdfgh";
            String bottom = korean ? "ㅍㅠㅜ" : "vbn";
            TextView digit = (TextView) find(panel, "1");
            TextView letter = (TextView) find(panel, korean ? "ㅂ" : "q");
            assertEquals(letter.getTextSize(), digit.getTextSize(), 0f);
            requests.clear();
            String top = korean ? "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ" : "qwertyuiop";
            for (char glyph : (top + middle + bottom).toCharArray()) {
                View key = find(panel, String.valueOf(glyph));
                assertTrue(key.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null));
            }
            List<String> defaults = new ArrayList<>(Arrays.asList("%", "=", "&", "·", "*", "_", "+", "-", "<", ">",
                    "!", "@", "#", ":", ";", "^", "♡", ".", ","));
            if (korean) {
                for (int i = 0; i < 10; i++) defaults.set(i, "ㅃㅉㄸㄲㅆ_+-ㅒㅖ".substring(i, i + 1));
            }
            assertEquals(defaults, requests);
        }
    }

    @Test public void firstTapAfterReturningToHangulAcceptsTheLeftEdgeOfMieum() {
        showAt(EditorPolicy.Page.SYMBOLS, 360, 740);
        panel.setVisibility(View.GONE);
        panel.cancelKeyRepeats();
        panel.setVisibility(View.VISIBLE);
        showAt(EditorPolicy.Page.KOREAN, 360, 740);
        View key = find(panel, "ㅁ");
        Rect bounds = new Rect();
        key.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(key, bounds);

        long down = SystemClock.uptimeMillis();
        sendMotion(panel, down, MotionEvent.ACTION_DOWN, bounds.left - 3, bounds.exactCenterY());
        sendMotion(panel, down, MotionEvent.ACTION_UP, bounds.left - 3, bounds.exactCenterY());
        assertEquals(Collections.singletonList("ㅁ"), requests);
    }

    @Test public void emojiTabsJoinTheToolbarColoredBodyAndInactiveTabsAreWhite() {
        KeyboardOptions.setTheme(activity.get(), KeyboardOptions.LIGHT);
        showAt(EditorPolicy.Page.EMOJI, 360, 740);
        View keyboard = find(panel, "이모지 닫기");
        assertTrue(keyboard instanceof ImageButton);
        View recent = find(panel, "최근 사용");
        assertTrue(recent instanceof ImageButton);
        assertTrue(recent.performClick());
        assertTrue(recent.isSelected());
        RippleDrawable emojiFace = (RippleDrawable) recent.getBackground();
        View stripBackground = (View) ((View) recent.getParent().getParent()).getParent();
        int categoryColor = ((android.graphics.drawable.ColorDrawable) stripBackground.getBackground()).getColor();
        assertEquals(android.graphics.Color.WHITE, categoryColor);
        int bodyColor = ((android.graphics.drawable.ColorDrawable) panel.getBackground()).getColor();
        View content = (View) stripBackground.getParent();
        int connectedColor = ((android.graphics.drawable.ColorDrawable) content.getBackground()).getColor();
        assertEquals(bodyColor, connectedColor);
        assertEquals(bodyColor, ((GradientDrawable) emojiFace.getDrawable(0)).getColor().getDefaultColor());
        View animals = find(panel, "동물·자연");
        assertTrue(animals.performClick());
        assertTrue(animals.isSelected());
        assertFalse(recent.isSelected());
        assertEquals(android.graphics.Color.BLACK, ((ImageButton) recent).getImageTintList().getDefaultColor());
        RippleDrawable animalFace = (RippleDrawable) animals.getBackground();
        GradientDrawable fill = (GradientDrawable) animalFace.getDrawable(0);
        assertEquals(connectedColor, fill.getColor().getDefaultColor());
        assertEquals(0f, fill.getCornerRadii()[4], 0f);
        assertEquals(0f, fill.getCornerRadii()[6], 0f);
        assertTrue(keyboard.performClick());
        assertEquals(Collections.singletonList("@emoji"), requests);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void recentEmojiKeepsSixtyFourDistinctSelectionsAcrossOpeningThePanel() {
        var prefs = activity.get().getSharedPreferences("tt_emoji", android.content.Context.MODE_PRIVATE);
        prefs.edit().remove("recent").apply();
        panel.setPrivateField(false);
        showAt(EditorPolicy.Page.EMOJI, 360, 740);
        GridView grid = findGrid(panel);
        assertTrue(grid.getCount() > 64);
        Object first = grid.getItemAtPosition(0);
        Object newest = grid.getItemAtPosition(64);
        View cell = grid.getChildAt(0);
        assertNotNull(cell);
        for (int i = 0; i <= 64; i++) assertTrue(grid.performItemClick(cell, i, i));
        assertEquals(64, prefs.getString("recent", "").split("\n").length);
        showAt(EditorPolicy.Page.KOREAN, 360, 740);
        showAt(EditorPolicy.Page.EMOJI, 360, 740);
        GridView recent = findGrid(panel);
        assertEquals(64, recent.getCount());
        assertEquals(newest, recent.getItemAtPosition(0));
        for (int i = 0; i < recent.getCount(); i++) assertNotEquals(first, recent.getItemAtPosition(i));
    }

    private PopupWindow alternatePopup() {
        AlternateKeys alternates = ReflectionHelpers.getField(panel, "alternateKeys");
        return ReflectionHelpers.getField(alternates, "popup");
    }

    private void drawAlternatePopup() {
        PopupWindow popup = alternatePopup();
        assertNotNull(popup);
        View content = popup.getContentView();
        int width = popup.getWidth(), height = popup.getHeight();
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, width, height);
        Bitmap frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        content.draw(new Canvas(frame));
        frame.recycle();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void emojiGridPagesHorizontallyAndVerticalScrollStaysInCategory() {
        panel.setPrivateField(false);
        showAt(EditorPolicy.Page.EMOJI, 360, 740);
        View smileys = find(panel, "스마일"), people = find(panel, "사람");
        GridView grid = findGrid(panel);
        assertNotNull(grid);
        assertTrue(smileys.isSelected());
        assertEquals("😀", grid.getItemAtPosition(0));
        assertTrue(grid.getCount() > 25);
        grid.setSelection(grid.getCount() - 1);
        measure(360, 740);
        swipe(grid, 155, 100, 155, 38);
        assertTrue(smileys.isSelected());
        swipe(grid, 160, 75, 60, 75);
        assertTrue(people.isSelected());
        measure(360, 740);
        View cell = grid.getChildAt(0);
        assertNotNull(cell);
        Object emoji = grid.getItemAtPosition(0);
        grid.performItemClick(cell, 0, 0);
        assertEquals(Collections.singletonList(emoji), requests);
        swipe(grid, 60, 75, 160, 75);
        assertTrue(smileys.isSelected());
        press("깃발");
        swipe(grid, 160, 75, 60, 75);
        assertTrue(find(panel, "깃발").isSelected());
    }

    private GridView findGrid(View view) {
        if (view instanceof GridView) return (GridView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                GridView child = findGrid(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    private void swipe(View view, float x, float y, float endX, float endY) {
        long down = SystemClock.uptimeMillis();
        sendMotion(view, down, MotionEvent.ACTION_DOWN, x, y);
        sendMotion(view, down, MotionEvent.ACTION_MOVE, endX, endY);
        sendMotion(view, down, MotionEvent.ACTION_UP, endX, endY);
    }

    private void sendMotion(View view, long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        try { view.dispatchTouchEvent(event); }
        finally { event.recycle(); }
    }

    private void showAt(EditorPolicy.Page page, int width, int height) {
        secondSymbols = false;
        panel.show(page, false, false, "완료", secondSymbols);
        measure(width, height);
    }

    private void measure(int width, int height) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
    }

    private void show(EditorPolicy.Page page) {
        secondSymbols = false;
        panel.show(page, false, false, "완료", secondSymbols);
        View content = activity.get().findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());
    }

    @Test public void undoToolbarButtonFollowsItsSetting() {
        panel.setPrivateField(false);
        show(EditorPolicy.Page.KOREAN);
        View undo = panel.findViewWithTag("@undo");
        assertEquals(View.VISIBLE, undo.getVisibility());
        assertTrue(undo.performClick());
        assertEquals(Collections.singletonList("@undo"), requests);
        ToolbarOptions.set(activity.get(), ToolbarOptions.UNDO, false);
        show(EditorPolicy.Page.KOREAN);
        assertEquals(View.GONE, panel.findViewWithTag("@undo").getVisibility());
    }

    @Test @Config(qualifiers = "ko-rKR-w673dp-h840dp-port-mdpi")
    public void unfoldedKeyboardSeparatesTheRowsAndBothSpacebarsWork() {
        panel.setPrivateField(false);
        KeyboardOptions.setNumberRow(activity.get(), true);
        for (EditorPolicy.Page page : new EditorPolicy.Page[]{EditorPolicy.Page.KOREAN,
                EditorPolicy.Page.ENGLISH, EditorPolicy.Page.SYMBOLS}) {
            showAt(page, 673, 840);
            for (int rowIndex = 1; rowIndex <= 5; rowIndex++) {
                View row = panel.getChildAt(rowIndex);
                assertNull(panel.cellAt(673 / 2f, row.getTop() + row.getHeight() / 2f));
            }
            ViewGroup bottom = (ViewGroup) panel.getChildAt(5);
            int spaces = 0;
            for (int i = 0; i < bottom.getChildCount(); i++) {
                View key = bottom.getChildAt(i);
                if (!"@space".equals(key.getTag())) continue;
                spaces++;
                Rect bounds = new Rect();
                key.getDrawingRect(bounds);
                panel.offsetDescendantRectToMyCoords(key, bounds);
                long time = SystemClock.uptimeMillis();
                sendMotion(panel, time, MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY());
                sendMotion(panel, time, MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY());
            }
            assertEquals(2, spaces);
            assertEquals(Collections.nCopies(2, "@space"), requests);
            requests.clear();
        }
    }

    private void press(String description) {
        View key = find(panel, description);
        assertNotNull(description, key);
        assertTrue(description, key.performClick());
    }

    private static View find(View view, String description) {
        if (description.equals(view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void touch(View view, int action, long down) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                view.getWidth() / 2f, view.getHeight() / 2f, 0);
        try {
            assertTrue(view.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }
}
