package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageButton;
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
            {"+×÷=/_<>[]", "!@#$%^&*()", "-'\":;,?"},
            {"`~\\|{}€£¥₩", "°•○●□■♤♡♢♧", "☆▪¤《》¡¿"}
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
        assertNotNull(find(panel, "커서 왼쪽"));
        assertNotNull(find(panel, "커서 오른쪽"));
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
                    assertEquals(38, panel.getChildAt(0).getHeight());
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
                    assertArrayEquals(page.name(), reference, rowEdges());
                    assertGridAndBottom(page);
                    if (digits) assertEquals("1234567890", printableRow(1));
                    if (page == EditorPolicy.Page.SYMBOLS) {
                        for (int side = 0; side < 2; side++) {
                            assertArrayEquals(reference, rowEdges());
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

    private void assertGridAndBottom(EditorPolicy.Page page) {
        int first = panel.getChildCount() - 4;
        ViewGroup top = (ViewGroup) panel.getChildAt(first);
        assertEquals(10, top.getChildCount());
        for (int i = 0; i < 10; i++) {
            assertEquals(top.getWidth() * i / 10.0, top.getChildAt(i).getLeft(), 2.0);
        }
        ViewGroup middle = (ViewGroup) panel.getChildAt(first + 1);
        if (page == EditorPolicy.Page.SYMBOLS) {
            assertEquals(10, middle.getChildCount());
            assertEquals(0, middle.getChildAt(0).getLeft());
        } else {
            assertEquals(11, middle.getChildCount());
            assertFalse(middle.getChildAt(0).isClickable());
            assertEquals(middle.getWidth() * .44 / 9.88, middle.getChildAt(1).getLeft(), 2.0);
            assertEquals(middle.getWidth() * 9.44 / 9.88, middle.getChildAt(9).getRight(), 2.0);
        }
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
        assertEquals(page == EditorPolicy.Page.EMOJI ? "이모지 닫기" : "이모지 자판",
                bottom.getChildAt(2).getContentDescription());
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
        int first = index == 2 ? 1 : 0;
        int last = row.getChildCount() - (index == 2 ? 1 : 0);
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
                EditorPolicy.Page.ENGLISH, EditorPolicy.Page.SYMBOLS, EditorPolicy.Page.EMOJI}) {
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
            assertEquals(!numbers, key.isLongClickable());
            if (numbers) continue;
            AccessibilityNodeInfo node = key.createAccessibilityNodeInfo();
            boolean namedAction = false;
            for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
                if (action.getId() == AccessibilityNodeInfo.ACTION_LONG_CLICK
                        && ("숫자 " + digit + " 입력").equals(action.getLabel())) namedAction = true;
            }
            node.recycle();
            assertTrue("accessible digit " + digit, namedAction);
            requests.clear();
            assertTrue(key.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null));
            assertEquals(Collections.singletonList(digit), requests);
        }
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

    @Test public void heldCursorArrowsStopImmediatelyOnFieldChange() {
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        panel.setFieldPolicy(EditorPolicy.Page.KOREAN, false);
        show(EditorPolicy.Page.KOREAN);
        String[] spoken = {"커서 왼쪽", "커서 오른쪽"};
        String[] commands = {"@left", "@right"};
        for (int i = 0; i < spoken.length; i++) {
            requests.clear();
            View arrow = find(panel, spoken[i]);
            assertNotNull(arrow);
            long down = SystemClock.uptimeMillis();
            touch(arrow, MotionEvent.ACTION_DOWN, down);
            clock.idleFor(ViewConfiguration.getLongPressTimeout() + 180L, TimeUnit.MILLISECONDS);
            assertEquals(Collections.nCopies(3, commands[i]), requests);
            panel.cancelKeyRepeats();
            clock.idleFor(450, TimeUnit.MILLISECONDS);
            touch(arrow, MotionEvent.ACTION_UP, down);
            clock.idleFor(180, TimeUnit.MILLISECONDS);
            assertEquals(Collections.nCopies(3, commands[i]), requests);
        }
    }

    private void show(EditorPolicy.Page page) {
        secondSymbols = false;
        panel.show(page, false, false, "완료", secondSymbols);
        View content = activity.get().findViewById(android.R.id.content);
        content.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(740, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());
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
