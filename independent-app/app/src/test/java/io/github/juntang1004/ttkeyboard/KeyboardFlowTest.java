package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.LinearLayout;

import org.junit.Assume;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w360dp-h740dp-port-mdpi")
public class KeyboardFlowTest {
    @Test public void settingsLaunchesSystemSetupAndSavesAppearanceThroughControls() {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        TextView setup = settings.findViewById(R.id.tt_setup_action);
        assertEquals(settings.getString(R.string.tt_enable), setup.getText());
        setup.performClick();
        Intent launch = Shadows.shadowOf(settings).getNextStartedActivity();
        assertNotNull(launch);
        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, launch.getAction());
        InputMethodInfo registered = new InputMethodInfo(settings.getPackageName(),
                KeyboardService.class.getName(), settings.getString(R.string.app_name),
                SettingsActivity.class.getName());
        Shadows.shadowOf(settings.getSystemService(InputMethodManager.class))
                .setEnabledInputMethodInfoList(Collections.singletonList(registered));
        settings.onWindowFocusChanged(true);
        assertEquals(settings.getString(R.string.tt_pick), setup.getText());
        Settings.Secure.putString(settings.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD, registered.getId());
        settings.onWindowFocusChanged(true);
        assertEquals(settings.getString(R.string.tt_change), setup.getText());

        Switch numbers = settings.findViewById(R.id.tt_number_switch);
        numbers.performClick();
        assertTrue(KeyboardOptions.numberRow(settings));
        SeekBar height = settings.findViewById(R.id.tt_height_slider);
        int previous = height.getProgress();
        int right = KeyEvent.KEYCODE_DPAD_RIGHT;
        assertTrue(height.onKeyDown(right, new KeyEvent(KeyEvent.ACTION_DOWN, right)));
        assertEquals(previous + 1, KeyboardOptions.heightPercent(settings));

        settings.findViewById(R.id.tt_theme_button).performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getListView().performItemClick(null, 2, 2);
        assertEquals(KeyboardOptions.DARK, KeyboardOptions.theme(settings));
        assertTrue(KeyboardOptions.isDark(settings));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void numberHeightPickerOnlyShrinksDigitsAndKeepsFoldEdgesAligned() throws IOException {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        Switch numbers = settings.findViewById(R.id.tt_number_switch);
        Switch height = settings.findViewById(R.id.tt_number_height_switch);
        View picker = (View) height.getParent();
        View low = settings.findViewById(R.id.tt_number_height_low);
        View high = settings.findViewById(R.id.tt_number_height_high);
        assertEquals(View.GONE, picker.getVisibility());
        numbers.performClick();
        assertEquals(View.VISIBLE, picker.getVisibility());
        assertTrue(high.isSelected());
        assertSame(numbers.getParent(), picker.getParent());
        assertSame(((View) numbers.getParent()).getParent(),
                ((View) settings.findViewById(R.id.tt_sound_switch).getParent()).getParent());
        measureExactly(settings.findViewById(android.R.id.content), 360, 740);
        assertEquals(numbers.getTop() + numbers.getHeight() / 2,
                picker.getTop() + height.getTop() + height.getHeight() / 2);
        assertTrue(low.getWidth() > 0 && high.getWidth() > 0);
        assertTrue(low.getRight() <= height.getLeft() && height.getRight() <= high.getLeft());
        KeyboardPanel folded = new KeyboardPanel(settings, key -> {});
        folded.show(EditorPolicy.Page.KOREAN, false, false, "엔터", false);
        measurePanel(folded, 360, 740);
        int digits = visibleKey(folded, "1").getHeight();
        int letters = visibleKey(folded, "ㅂ").getHeight();
        int left = visibleKey(folded, "1").getLeft();
        int right = folded.getWidth() - visibleKey(folded, "0").getRight();
        assertTrue(low.performClick());
        assertTrue(low.isSelected());
        assertFalse(KeyboardOptions.tallNumberRow(settings));
        folded.show(EditorPolicy.Page.KOREAN, false, false, "엔터", false);
        measurePanel(folded, 360, 740);
        assertTrue(visibleKey(folded, "1").getHeight() < digits);
        assertEquals(letters, visibleKey(folded, "ㅂ").getHeight());
        String export = System.getenv("TT_KEYBOARD_PREVIEW_DIR");
        if (export != null && !export.isEmpty()) {
            Path previews = Files.createDirectories(Paths.get(export));
            View page = settings.findViewById(android.R.id.content);
            measureExactly(page, 360, 740);
            numbers.jumpDrawablesToCurrentState();
            height.jumpDrawablesToCurrentState();
            writeSettingsSection(previews, "settings-number-row-height.png", page, height);
            writePng(previews, "keyboard-folded-low-numbers.png", folded);
        }
        numbers.performClick();
        assertEquals(View.GONE, picker.getVisibility());
        numbers.performClick();
        assertTrue(low.isSelected());
        height.performClick();
        assertTrue(high.isSelected());

        Configuration large = new Configuration(settings.getResources().getConfiguration());
        large.screenWidthDp = 720;
        Context unfoldedContext = settings.createConfigurationContext(large);
        KeyboardPanel unfolded = new KeyboardPanel(unfoldedContext, key -> {});
        unfolded.show(EditorPolicy.Page.KOREAN, false, false, "엔터", false);
        measurePanel(unfolded, 720, 740);
        assertTrue(unfolded.splitKeyLayout());
        View first = visibleKey(unfolded, "1");
        View last = visibleKey(unfolded, "0");
        View digitRow = (View) first.getParent();
        assertEquals(0, digitRow.getPaddingLeft());
        assertEquals(0, digitRow.getPaddingRight());
        assertEquals(left, first.getLeft());
        // Fractional key weights can leave the last key one display pixel short.
        assertTrue("right edge at " + last.getRight(),
                Math.abs(right - (unfolded.getWidth() - last.getRight())) <= 1);
        assertTrue(visibleKey(unfolded, "6").getLeft() > visibleKey(unfolded, "5").getRight());
        if (export != null && !export.isEmpty()) writePng(Paths.get(export), "keyboard-unfolded-high-numbers.png", unfolded);
    }

    @Test public void emojiKeepsTheKeyboardHeightWithEveryNumberRowMode() {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        for (int[] display : new int[][]{{360, 740}, {690, 820}, {740, 360}}) {
            Configuration config = new Configuration(settings.getResources().getConfiguration());
            config.screenWidthDp = display[0];
            config.screenHeightDp = display[1];
            config.orientation = display[0] > display[1]
                    ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
            var context = settings.createConfigurationContext(config);
            KeyboardPanel panel = new KeyboardPanel(context, key -> {});
            for (int mode = 0; mode < 3; mode++) {
                KeyboardOptions.setNumberRow(context, mode != 0);
                KeyboardOptions.setTallNumberRow(context, mode == 2);
                panel.show(EditorPolicy.Page.KOREAN, false, false, "엔터", false);
                measurePanel(panel, display[0], display[1]);
                int textHeight = panel.getMeasuredHeight();
                assertTrue(textHeight > 0);
                panel.show(EditorPolicy.Page.EMOJI, false, false, "엔터", false);
                measurePanel(panel, display[0], display[1]);
                assertEquals(textHeight, panel.getMeasuredHeight());
                panel.show(EditorPolicy.Page.KOREAN, false, false, "엔터", false);
                measurePanel(panel, display[0], display[1]);
                assertEquals(textHeight, panel.getMeasuredHeight());
            }
        }
    }

    @Test public void alternateHintsSettingChangesTheCornerLabelOnBothAlphabets() {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        Switch hints = settings.findViewById(R.id.tt_alternate_hints_switch);
        assertTrue(hints.isChecked());
        assertSame(((View) hints.getParent()).getParent(),
                ((View) settings.findViewById(R.id.tt_number_switch).getParent()).getParent());
        ArrayList<String> commands = new ArrayList<>();
        KeyboardPanel panel = new KeyboardPanel(settings, commands::add);
        panel.setPrivateField(false);
        for (boolean visible : new boolean[]{true, false, true}) {
            if (hints.isChecked() != visible) hints.performClick();
            assertEquals(visible, hints.isChecked());
            assertEquals(visible, KeyboardOptions.alternateHints(settings));
            for (EditorPolicy.Page page : new EditorPolicy.Page[]{EditorPolicy.Page.KOREAN, EditorPolicy.Page.ENGLISH}) {
                panel.show(page, false, false, "엔터", false);
                View key = findKey(panel, page == EditorPolicy.Page.KOREAN ? "ㅂ" : "q");
                View period = findKey(panel, ".");
                assertEquals(visible ? "%" : "", org.robolectric.util.ReflectionHelpers.getField(key, "cornerHint"));
                assertEquals(visible ? "," : "", org.robolectric.util.ReflectionHelpers.getField(period, "cornerHint"));
                if (visible) {
                    android.graphics.Paint paint = org.robolectric.util.ReflectionHelpers.getField(key, "hint");
                    assertEquals(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                            12, settings.getResources().getDisplayMetrics()), paint.getTextSize(), 0.01f);
                }
                assertTrue(key.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null));
                assertEquals(page == EditorPolicy.Page.KOREAN ? "ㅃ" : "%", commands.get(commands.size() - 1));
            }
        }
    }

    private static View visibleKey(KeyboardPanel panel, String tag) {
        View key = panel.findViewWithTag(tag);
        assertNotNull(tag, key);
        return key;
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void panelClicksComposeIntoTheActivitiesRealInputConnection() {
        ActivityController<SettingsActivity> activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        View page = activity.get().findViewById(android.R.id.content);
        measureExactly(page, 360, 740);
        EditText field = activity.get().findViewById(R.id.tt_test_field);
        field.requestFocus();
        EditorInfo info = new EditorInfo();
        InputConnection fieldConnection = field.onCreateInputConnection(info);
        assertNotNull(fieldConnection);
        info.imeOptions = EditorInfo.IME_ACTION_NONE;
        AtomicInteger editorAction = new AtomicInteger(-1);
        // Robolectric has no system IME dispatcher. Route hardware events to the same EditText;
        // all composing spans, commits and selection changes use its platform input connection.
        InputConnection input = new InputConnectionWrapper(fieldConnection, false) {
            @Override public boolean sendKeyEvent(KeyEvent key) { return field.dispatchKeyEvent(key); }
            @Override public boolean performEditorAction(int action) {
                editorAction.set(action);
                return true;
            }
        };
        ServiceController<KeyboardService> controller = Robolectric.buildService(KeyboardService.class).create();
        KeyboardService service = controller.get();
        service.onCreateInputMethodInterface().startInput(input, info);
        KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
        for (String key : new String[]{"ㅎ", "ㅏ", "ㄴ", "ㄱ", "ㅡ", "ㄹ"}) press(panel, key);
        assertEquals("한글", field.getText().toString());
        assertEquals(1, BaseInputConnection.getComposingSpanStart(field.getText()));
        press(panel, "공백");
        assertEquals(-1, BaseInputConnection.getComposingSpanStart(field.getText()));
        press(panel, "영어로 전환");
        press(panel, "x");
        assertEquals("한글 x", field.getText().toString());
        assertEquals(4, field.getSelectionStart());
        assertEquals(4, field.getSelectionEnd());
        field.requestLayout();
        measureExactly(page, 360, 740);
        assertNotNull(field.getLayout());
        assertEquals("The painted EditText has a caret boundary before x",
                3, field.getLayout().getOffsetToLeftOf(4));
        service.onKey(KeyGestures.CURSOR_LEFT);
        assertEquals(3, field.getSelectionStart());
        press(panel, "a");
        assertEquals("한글 ax", field.getText().toString());
        press(panel, "숫자와 기호");
        press(panel, "@");
        assertEquals("한글 a@x", field.getText().toString());
        press(panel, "기호 페이지 전환");
        press(panel, "이모지 자판");
        measurePanel(panel, 360, 740);
        View close = findKey(panel, "이모지 닫기");
        assertNotNull(close);
        android.graphics.drawable.RippleDrawable closeBackground =
                (android.graphics.drawable.RippleDrawable) close.getBackground();
        assertEquals(0xff5342be, ((android.graphics.drawable.GradientDrawable) closeBackground.getDrawable(0))
                .getColor().getDefaultColor());
        GridView emoji = findGrid(panel);
        assertNotNull(emoji);
        assertEquals("😀", emoji.getItemAtPosition(0));
        assertTrue(emoji.performItemClick(emoji.getChildAt(0), 0, 0));
        assertEquals("한글 a@😀x", field.getText().toString());
        press(panel, "이모지 닫기");
        assertNotNull(findKey(panel, "¥"));
        press(panel, "문자 자판으로");
        assertNotNull(findKey(panel, "q"));
        press(panel, "숫자와 기호");
        press(panel, "한국어로 전환");
        assertNotNull(findKey(panel, "ㅂ"));
        press(panel, "엔터 키");
        assertEquals("한글 a@😀\nx", field.getText().toString());
        assertEquals(-1, editorAction.get());
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        service.onCreateInputMethodInterface().startInput(input, info);
        panel = (KeyboardPanel) service.onCreateInputView();
        press(panel, "엔터, 검색");
        assertEquals(EditorInfo.IME_ACTION_SEARCH, editorAction.get());
        assertEquals("한글 a@😀\nx", field.getText().toString());
        service.onFinishInput();
        controller.destroy();
        activity.pause().stop().destroy();
    }

    @Test public void symbolSubpageSurvivesViewRecreationAndRestartsOnlyForTheSameField() {
        ServiceController<KeyboardService> controller = Robolectric.buildService(KeyboardService.class).create();
        KeyboardService service = controller.get();
        EditorInfo info = new EditorInfo();
        info.inputType = InputType.TYPE_CLASS_TEXT;
        try {
            service.onStartInput(info, false);
            KeyboardPanel first = (KeyboardPanel) service.onCreateInputView();
            press(first, "숫자와 기호");
            press(first, "기호 페이지 전환");
            assertNotNull(findKey(first, "¥"));
            press(first, "이모지 자판");
            service.onStartInput(info, true);
            KeyboardPanel replacement = (KeyboardPanel) service.onCreateInputView();
            assertNotSame(first, replacement);
            assertNotNull(findGrid(replacement));
            press(replacement, "이모지 닫기");
            assertNotNull(findKey(replacement, "¥"));
            press(replacement, "문자 자판으로");
            press(replacement, "숫자와 기호");
            assertNotNull(findKey(replacement, "%"));
            assertNull(findKey(replacement, "¥"));
            press(replacement, "기호 페이지 전환");
            EditorInfo nextField = new EditorInfo();
            nextField.inputType = InputType.TYPE_CLASS_TEXT;
            service.onStartInput(nextField, false);
            KeyboardPanel fresh = (KeyboardPanel) service.onCreateInputView();
            assertNotNull(findKey(fresh, "ㅂ"));
            press(fresh, "숫자와 기호");
            assertNotNull(findKey(fresh, "%"));
            assertNull(findKey(fresh, "¥"));
        } finally {
            controller.destroy();
        }
    }

    @Test @LooperMode(LooperMode.Mode.PAUSED)
    public void shiftAndEnterKeysExposeTheirCurrentStateAndEditorAction() {
        ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup();
        ServiceController<KeyboardService> controller = Robolectric.buildService(KeyboardService.class).create();
        KeyboardService service = controller.get();
        EditorInfo info = new EditorInfo();
        info.inputType = InputType.TYPE_CLASS_TEXT;
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        service.onStartInput(info, false);
        KeyboardPanel panel = (KeyboardPanel) service.onCreateInputView();
        host.get().setContentView(panel);
        measureExactly(host.get().findViewById(android.R.id.content), 360, 740);
        assertFunctionKey(panel, "엔터, 검색");
        assertFunctionKey(panel, "쌍자음 전환, 꺼짐");
        press(panel, "쌍자음 전환, 꺼짐");
        assertFunctionKey(panel, "쌍자음 전환, 한 번 켜짐");
        press(panel, "쌍자음 전환, 한 번 켜짐");
        assertFunctionKey(panel, "쌍자음 전환, 잠금");
        press(panel, "쌍자음 전환, 잠금");
        assertFunctionKey(panel, "쌍자음 전환, 꺼짐");
        press(panel, "영어로 전환");
        press(panel, "대문자 전환, 꺼짐");
        assertFunctionKey(panel, "대문자 전환, 한 번 켜짐");
        press(panel, "대문자 전환, 한 번 켜짐");
        press(panel, "A");
        assertFunctionKey(panel, "대문자 전환, 잠금");
        press(panel, "대문자 전환, 잠금");
        assertFunctionKey(panel, "대문자 전환, 꺼짐");
        info.imeOptions = EditorInfo.IME_ACTION_NONE;
        service.onStartInput(info, false);
        panel = (KeyboardPanel) service.onCreateInputView();
        host.get().setContentView(panel);
        measureExactly(host.get().findViewById(android.R.id.content), 360, 740);
        assertFunctionKey(panel, "엔터 키");
        controller.destroy();
        host.pause().stop().destroy();
    }

    private static void assertFunctionKey(KeyboardPanel panel, String spoken) {
        View key = findKey(panel, spoken);
        assertNotNull(spoken, key);
        assertTrue(key.isClickable() && key.isEnabled());
        AccessibilityNodeInfo node = key.createAccessibilityNodeInfo();
        assertEquals(spoken, node.getContentDescription());
        if (key instanceof ImageButton) assertNotNull(((ImageButton) key).getDrawable());
        node.recycle();
    }

    @Test @LooperMode(LooperMode.Mode.PAUSED)
    public void holdingDeleteRepeatsUntilReleaseOrCancelAndNextTapDeletesOnce() {
        ActivityController<SettingsActivity> activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        AtomicInteger deletions = new AtomicInteger();
        KeyboardPanel panel = new KeyboardPanel(activity.get(), key -> {
            assertEquals("@backspace", key);
            deletions.incrementAndGet();
        });
        activity.get().setContentView(panel);
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        measureExactly(activity.get().findViewById(android.R.id.content), 360, 740);
        View delete = findKey(panel, "지우기");
        assertNotNull(delete);
        assertTrue(delete.isAttachedToWindow() && delete.isShown());
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());
        int longPress = ViewConfiguration.getLongPressTimeout();
        for (int end : new int[]{MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL}) {
            int before = deletions.get();
            long down = SystemClock.uptimeMillis();
            touch(delete, MotionEvent.ACTION_DOWN, down);
            clock.idleFor(longPress - 1L, TimeUnit.MILLISECONDS);
            assertEquals(before, deletions.get());
            clock.idleFor(1, TimeUnit.MILLISECONDS);
            assertEquals(before + 1, deletions.get());
            clock.idleFor(89, TimeUnit.MILLISECONDS);
            assertEquals(before + 1, deletions.get());
            clock.idleFor(1, TimeUnit.MILLISECONDS);
            assertEquals(before + 2, deletions.get());
            clock.idleFor(90, TimeUnit.MILLISECONDS);
            assertEquals(before + 3, deletions.get());
            touch(delete, end, down);
            clock.idleFor(450, TimeUnit.MILLISECONDS);
            assertEquals(before + 3, deletions.get());

            long tap = SystemClock.uptimeMillis();
            touch(delete, MotionEvent.ACTION_DOWN, tap);
            clock.idleFor(20, TimeUnit.MILLISECONDS);
            touch(delete, MotionEvent.ACTION_UP, tap);
            clock.idleFor(longPress + 90L, TimeUnit.MILLISECONDS);
            assertEquals(before + 4, deletions.get());
        }
        activity.pause().stop().destroy();
    }

    private static void touch(View target, int action, long downTime) {
        MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                target.getWidth() / 2f, target.getHeight() / 2f, 0);
        try {
            assertTrue(target.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }

    @Test @LooperMode(LooperMode.Mode.PAUSED)
    public void shiftHoldSelectsUntilReleaseWithOneOrTwoFingers() {
        ActivityController<SettingsActivity> activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        ArrayList<String> commands = new ArrayList<>();
        KeyboardPanel panel = new KeyboardPanel(activity.get(), commands::add);
        activity.get().setContentView(panel);
        panel.setPrivateField(false);
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        measureExactly(activity.get().findViewById(android.R.id.content), 360, 740);
        View shift = findKey(panel, "쌍자음 전환, 꺼짐");
        assertNotNull(shift);
        Rect bounds = new Rect();
        shift.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(shift, bounds);
        float x = bounds.exactCenterX(), y = bounds.exactCenterY();
        float distance = panel.getResources().getDisplayMetrics().widthPixels * 0.05f;
        ShadowLooper clock = Shadows.shadowOf(Looper.getMainLooper());

        long time = SystemClock.uptimeMillis();
        swipeEvent(panel, time, MotionEvent.ACTION_DOWN, y, x);
        swipeEvent(panel, time, MotionEvent.ACTION_UP, y, x);
        assertEquals(java.util.List.of("@shift"), commands);
        for (boolean useSecondFinger : new boolean[]{false, true}) {
            commands.clear();
            time = SystemClock.uptimeMillis();
            swipeEvent(panel, time, MotionEvent.ACTION_DOWN, y, x);
            clock.idleFor(ViewConfiguration.getLongPressTimeout() / 2L - 1L, TimeUnit.MILLISECONDS);
            assertTrue(commands.isEmpty());
            clock.idleFor(1, TimeUnit.MILLISECONDS);
            assertEquals(java.util.List.of(KeyGestures.SELECT_START), commands);
            AlternateKeys alternates = org.robolectric.util.ReflectionHelpers.getField(panel, "alternateKeys");
            android.widget.PopupWindow hint = org.robolectric.util.ReflectionHelpers.getField(alternates, "popup");
            assertTrue(hint.isShowing());
            assertEquals("선택모드", ((TextView) hint.getContentView()).getText().toString());
            if (useSecondFinger) {
                int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
                swipeEvent(panel, time, MotionEvent.ACTION_POINTER_DOWN | second, y, x, x + 40);
                swipeEvent(panel, time, MotionEvent.ACTION_MOVE, y, x, x + 40 + distance);
                swipeEvent(panel, time, MotionEvent.ACTION_POINTER_UP | second, y, x, x + 40 + distance);
                assertEquals(java.util.List.of(KeyGestures.SELECT_START, KeyGestures.SELECT_RIGHT), commands);
            }
            swipeEvent(panel, time, MotionEvent.ACTION_UP, y, useSecondFinger ? x : x + distance);
            assertEquals(java.util.List.of(KeyGestures.SELECT_START, KeyGestures.SELECT_RIGHT,
                    KeyGestures.SELECT_FINISH), commands);
            assertFalse(hint.isShowing());
        }
        activity.pause().stop().destroy();
    }

    @Test public void alternateSymbolsShareTheSelectionHintSurfaceAndHaveLargerTargets() {
        ActivityController<SettingsActivity> activity = Robolectric.buildActivity(SettingsActivity.class).setup();
        try {
            KeyboardPanel panel = new KeyboardPanel(activity.get(), key -> {});
            activity.get().setContentView(panel);
            panel.setPrivateField(false);
            panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
            measureExactly(activity.get().findViewById(android.R.id.content), 360, 740);
            AlternateKeys alternates = org.robolectric.util.ReflectionHelpers.getField(panel, "alternateKeys");
            panel.showSelectionHint(findKey(panel, "쌍자음 전환, 꺼짐"));
            android.widget.PopupWindow hint = org.robolectric.util.ReflectionHelpers.getField(alternates, "popup");
            int hintColor = ((android.graphics.drawable.GradientDrawable) hint.getBackground()).getColor().getDefaultColor();
            View letter = findKey(panel, "ㅊ");
            assertTrue(panel.openAlternates(letter, letter.getWidth() / 2f));
            android.widget.PopupWindow popup = org.robolectric.util.ReflectionHelpers.getField(alternates, "popup");
            assertEquals(hint.getElevation(), popup.getElevation(), 0);
            assertTrue(popup.getElevation() > 0);
            assertTrue(popup.getWidth() > 2 * letter.getWidth());
            assertTrue(popup.getHeight() > letter.getHeight());
            LinearLayout options = (LinearLayout) popup.getContentView();
            assertEquals("~", ((TextView) options.getChildAt(0)).getText().toString());
            assertEquals("`", ((TextView) options.getChildAt(1)).getText().toString());
            var inactive = (android.graphics.drawable.GradientDrawable) options.getChildAt(1).getBackground();
            assertEquals(hintColor, inactive.getColor().getDefaultColor());
            panel.closeAlternates(false);
        } finally {
            activity.pause().stop().destroy();
        }
    }

    @Test @LooperMode(LooperMode.Mode.PAUSED)
    public void immediatelyTypingAfterShiftAndStationaryShiftChordsKeepTheLetters() {
        try (ActivityController<SettingsActivity> activity = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            ArrayList<String> typed = new ArrayList<>();
            KeyboardPanel[] holder = new KeyboardPanel[1];
            KeyboardPanel panel = new KeyboardPanel(activity.get(), key -> {
                if ("@shift".equals(key)) holder[0].show(EditorPolicy.Page.KOREAN, true, false, "↵", false);
                else if (!key.startsWith("@")) {
                    typed.add(key);
                    holder[0].show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
                }
            });
            holder[0] = panel;
            activity.get().setContentView(panel);
            panel.setPrivateField(false);
            panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
            measureExactly(activity.get().findViewById(android.R.id.content), 360, 740);
            Rect shift = keyBounds(panel, "쌍자음 전환, 꺼짐");
            Rect b = keyBounds(panel, "ㅂ"), a = keyBounds(panel, "ㅏ");
            long down = SystemClock.uptimeMillis();
            swipeEvent(panel, down, MotionEvent.ACTION_DOWN, shift.exactCenterY(), shift.exactCenterX());
            swipeEvent(panel, down, MotionEvent.ACTION_UP, shift.exactCenterY(), shift.exactCenterX());
            swipeEvent(panel, down, MotionEvent.ACTION_DOWN, b.exactCenterY(), b.exactCenterX());
            swipeEvent(panel, down, MotionEvent.ACTION_UP, b.exactCenterY(), b.exactCenterX());
            swipeEvent(panel, down, MotionEvent.ACTION_DOWN, a.exactCenterY(), a.exactCenterX());
            swipeEvent(panel, down, MotionEvent.ACTION_UP, a.exactCenterY(), a.exactCenterX());
            assertEquals(java.util.List.of("ㅃ", "ㅏ"), typed);

            down = SystemClock.uptimeMillis();
            swipeEvent(panel, down, MotionEvent.ACTION_DOWN, shift.exactCenterY(), shift.exactCenterX());
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(TouchPointers.popupHoldDelayMillis() + 1, TimeUnit.MILLISECONDS);
            int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
            float[] ys = {shift.exactCenterY(), b.exactCenterY()}, xs = {shift.exactCenterX(), b.exactCenterX()};
            touchEvent(panel, down, MotionEvent.ACTION_POINTER_DOWN | second, ys, xs);
            touchEvent(panel, down, MotionEvent.ACTION_POINTER_UP | second, ys, xs);
            swipeEvent(panel, down, MotionEvent.ACTION_UP, shift.exactCenterY(), shift.exactCenterX());
            assertEquals(java.util.List.of("ㅃ", "ㅏ", "ㅃ"), typed);
        }
    }

    private static Rect keyBounds(KeyboardPanel panel, String label) {
        View key = findKey(panel, label);
        assertNotNull(label, key);
        Rect bounds = new Rect();
        key.getDrawingRect(bounds);
        panel.offsetDescendantRectToMyCoords(key, bounds);
        return bounds;
    }

    private static void swipeEvent(View target, long time, int action, float y, float... positions) {
        float[] ys = new float[positions.length];
        java.util.Arrays.fill(ys, y);
        touchEvent(target, time, action, ys, positions);
    }

    private static void touchEvent(View target, long time, int action, float[] ys, float[] positions) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[positions.length];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[positions.length];
        for (int i = 0; i < positions.length; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = positions[i];
            coords[i].y = ys[i];
        }
        MotionEvent event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, positions.length,
                properties, coords, 0, 0, 1, 1, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            assertTrue(target.dispatchTouchEvent(event));
        } finally {
            event.recycle();
        }
    }

    @Test @Config(qualifiers = "ko-rKR-w640dp-h320dp-land-mdpi")
    public void landscapeAtMaximumHeightKeepsEveryKeyInsideItsRow() {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        KeyboardOptions.setHeightPercent(settings, 150);
        KeyboardOptions.setNumberRow(settings, true);
        KeyboardPanel panel = new KeyboardPanel(settings, key -> {});
        panel.show(EditorPolicy.Page.KOREAN, false, false, "완료", false);
        measurePanel(panel, 640, 320);
        assertNotNull(findKey(panel, "1"));
        assertTrue(panel.getHeight() < 320 * 0.65);
        assertKeyBounds(panel);
        panel.show(EditorPolicy.Page.SYMBOLS, false, false, "완료", false);
        measurePanel(panel, 320, 320);
        assertKeyBounds(panel);
        panel.show(EditorPolicy.Page.SYMBOLS, false, false, "완료", true);
        assertNotNull(findKey(panel, "¥"));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void koreanKeysPaintForegroundGlyphsInEveryTheme() {
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        KeyboardPanel panel = new KeyboardPanel(settings, key -> {});
        for (String theme : new String[]{KeyboardOptions.LIGHT, KeyboardOptions.DARK, KeyboardOptions.CONTRAST}) {
            KeyboardOptions.setTheme(settings, theme);
            panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
            measurePanel(panel, 360, 740);
            TextView key = (TextView) findKey(panel, "ㅂ");
            assertNotNull(key);
            Rect area = new Rect();
            key.getDrawingRect(area);
            panel.offsetDescendantRectToMyCoords(key, area);
            // Exclude the rounded edges and gaps, which can have the same color as the label.
            area.inset(area.width() / 5, area.height() / 4);
            Bitmap image = Bitmap.createBitmap(panel.getWidth(), panel.getHeight(), Bitmap.Config.ARGB_8888);
            try {
                panel.draw(new Canvas(image));
                int ink = key.getCurrentTextColor();
                int glyphPixels = 0;
                for (int y = area.top; y < area.bottom; y++) {
                    for (int x = area.left; x < area.right; x++) {
                        int pixel = image.getPixel(x, y);
                        int distance = Math.abs(Color.red(ink) - Color.red(pixel))
                                + Math.abs(Color.green(ink) - Color.green(pixel))
                                + Math.abs(Color.blue(ink) - Color.blue(pixel));
                        if (Color.alpha(pixel) > 220 && distance < 90) glyphPixels++;
                    }
                }
                assertTrue(theme + " key has " + glyphPixels + " visible foreground pixels", glyphPixels >= 5);
            } finally {
                image.recycle();
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportSettingsPreviewWhenRequested() throws IOException {
        Path dir = previewDirectory();
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        View page = settings.findViewById(android.R.id.content);
        measureExactly(page, 360, 740);
        writePng(dir, "settings-light.png", page);
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportTypingFeedbackSettingsPreviewWhenRequested() throws IOException {
        Path dir = previewDirectory();
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        View page = settings.findViewById(android.R.id.content);
        Switch numbers = settings.findViewById(R.id.tt_number_switch);
        Switch sound = settings.findViewById(R.id.tt_sound_switch);
        numbers.setChecked(true);
        sound.setChecked(false);
        numbers.jumpDrawablesToCurrentState();
        sound.jumpDrawablesToCurrentState();
        measureExactly(page, 1080, 2153);
        writeSettingsSection(dir, "settings-appearance.png", page, settings.findViewById(R.id.tt_height_slider));
        writeSettingsSection(dir, "settings-feedback.png", page, settings.findViewById(R.id.tt_vibration_strength_slider));
        writeSettingsSection(dir, "settings-correction-entry.png", page, settings.findViewById(R.id.tt_correction_entry));
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportTouchCalibrationPracticeWhenRequested() throws IOException {
        Path dir = previewDirectory();
        try (ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            Intent launch = SettingsUi.intent(settings.get(), "calib");
            assertNotNull(launch);
            assertEquals(TouchCalibrationActivity.class.getName(), launch.getComponent().getClassName());
            try (ActivityController<TouchCalibrationActivity> training =
                         Robolectric.buildActivity(TouchCalibrationActivity.class, launch).setup()) {
                View screen = training.get().getWindow().getDecorView();
                // The offscreen software canvas does not composite the window surface behind its decor.
                TypedArray theme = training.get().obtainStyledAttributes(new int[]{android.R.attr.windowBackground});
                try {
                    assertTrue(theme.hasValue(0));
                    screen.setBackground(theme.getDrawable(0));
                } finally {
                    theme.recycle();
                }
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-home.png", screen);
                SettingsTestViews.click(training.get(), "따라 쓰기로 학습");
                settleCalibrationPreview(screen);
                measureExactly(screen, 1080, 2153);
                ArrayList<View> matches = new ArrayList<>();
                screen.findViewsWithText(matches, Calib.SENTENCES[0], View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1, matches.size());
                assertTrue(matches.get(0).getGlobalVisibleRect(new Rect()));
                // The original trainer uses a separate IME window. This host preview shows its activity.
                Calib.trainKey(EditorPolicy.Page.KOREAN, "ㅇ", Float.NaN, Float.NaN);
                Calib.trainKey(EditorPolicy.Page.KOREAN, "ㅗ", Float.NaN, Float.NaN);
                writePng(dir, "touch-calibration-practice.png", screen);
                // Fixed synthetic coordinates make the result screenshots reproducible without personal touches.
                seedCalibrationDemo(training.get());
                calibrationClick(screen, "끝내고 결과 보기");
                settleCalibrationPreview(screen);
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-results.png", screen);
                Calib.MapView map = (Calib.MapView) SettingsTestViews.find(training.get(), "터치 기록 지도");
                assertNotNull(map);
                map.pick.on("ㅈ");
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-selected.png", screen);
                SettingsTestViews.click(training.get(), "ㅈ 키 추천 범위 미리보기");
                AlertDialog recommendation = ShadowAlertDialog.getLatestAlertDialog();
                View comparisonMap = SettingsTestViews.find(recommendation.getWindow().getDecorView(),
                        view -> "추천 범위 미리보기".equals(view.getContentDescription()));
                assertNotNull(comparisonMap);
                comparisonMap.measure(View.MeasureSpec.makeMeasureSpec(860, View.MeasureSpec.EXACTLY), 0);
                comparisonMap.layout(0, 0, comparisonMap.getMeasuredWidth(), comparisonMap.getMeasuredHeight());
                writePng(dir, "touch-calibration-recommendation.png", comparisonMap);
                recommendation.dismiss();
                SettingsTestViews.click(training.get(), "ㅈ 키 범위 직접 그리기");
                settleCalibrationPreview(screen);
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-detail.png", screen);
            }
        }
    }

    private static void settleCalibrationPreview(View screen) {
        ViewGroup content = screen.findViewById(android.R.id.content);
        ViewGroup root = (ViewGroup) content.getChildAt(0);
        View page = root.getChildAt(0);
        page.animate().cancel();
        page.setAlpha(1f);
        page.setTranslationX(0f);
    }

    private static void calibrationClick(View screen, String title) {
        ArrayList<View> matches = new ArrayList<>();
        screen.findViewsWithText(matches, title, View.FIND_VIEWS_WITH_TEXT);
        for (View match : matches) {
            if (match instanceof TextView && title.contentEquals(((TextView) match).getText()) && match.isClickable()) {
                assertTrue(match.performClick());
                return;
            }
        }
        fail("Missing calibration action " + title);
    }

    private static void seedCalibrationDemo(Activity activity) {
        TouchLearning.setEnabled(activity, true);
        java.util.Random random = new java.util.Random(15);
        for (int key = 0; key < 26; key++) {
            android.graphics.RectF cell = TouchGeometry.bounds(key);
            for (int sample = 0; sample < 6; sample++) {
                float x = Math.min(9.98f, cell.centerX() + (sample == 0 ? .54f : (sample - 3) * .08f));
                float y = cell.centerY() + ((key + sample) % 5 - 2) * .06f;
                int actual = TouchGeometry.nominal(x, y);
                if (actual < 0) actual = key;
                TouchHistory.Source source = TouchHistory.Source.values()[(key + sample) % 3];
                assertTrue(TouchHistory.record(activity, EditorPolicy.Page.KOREAN, false, key, actual, x, y, source));
            }
            String id = TouchGeometry.calibId(key);
            for (int i = 0; i < 30 + (key * 17) % 49; i++) {
                float x = (float) (((key % 3) - 1) * .12 + .12 * random.nextGaussian());
                float y = (float) (.18 + .14 * random.nextGaussian());
                Calib.addSample(activity, new Calib.Sample(id, id, x, y, 'N'));
            }
        }
        for (int i = 0; i < 420; i++) {
            float x = (float) (1.5 + .21 * random.nextGaussian());
            float y = (float) (-.13 + .15 * random.nextGaussian());
            Calib.addSample(activity, new Calib.Sample(Calib.SP, Calib.SP, x, y, 'N'));
        }
    }

    private static void writeSettingsSection(Path dir, String name, View page, View control) throws IOException {
        assertNotNull(name, control);
        View parent = control;
        while (!(parent instanceof ScrollView) && parent.getParent() instanceof View) {
            parent = (View) parent.getParent();
        }
        assertTrue(parent instanceof ScrollView);
        ScrollView scroll = (ScrollView) parent;
        Rect bounds = new Rect(0, 0, control.getWidth(), control.getHeight());
        scroll.offsetDescendantRectToMyCoords(control, bounds);
        scroll.scrollTo(0, Math.max(0, bounds.centerY() - scroll.getHeight() / 2));
        assertTrue(control.getGlobalVisibleRect(bounds));
        writePng(dir, name, page);
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportPortraitHostPreviewsWhenRequested() throws IOException {
        Path dir = previewDirectory();
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        KeyboardOptions.setNumberRow(settings, true);
        KeyboardPanel panel = new KeyboardPanel(settings, new KeyboardPanel.Listener() {
            public void onKey(String key) {}
            public InputConnection toolConnection() { return new BaseInputConnection(new View(settings), true); }
        });
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        panel.setPrivateField(false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-light.png", panel);
        panel.findViewWithTag("@tool:phrases").performClick();
        assertEquals(KeyboardPanel.Tool.PHRASES, panel.openTool());
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-phrases.png", panel);
        View tile = panel.findViewWithTag("phrase-slot-0");
        android.widget.LinearLayout grid = (android.widget.LinearLayout) ((View) tile.getParent()).getParent();
        android.widget.LinearLayout phrasePanel = (android.widget.LinearLayout) grid.getParent();
        android.widget.LinearLayout footer = (android.widget.LinearLayout) phrasePanel.getChildAt(1);
        android.widget.LinearLayout firstRow = (android.widget.LinearLayout) grid.getChildAt(0);
        for (int i = 0; i < 3; i++) {
            assertEquals(firstRow.getChildAt(i).getLeft(), footer.getChildAt(i).getLeft());
            assertEquals(firstRow.getChildAt(i).getRight(), footer.getChildAt(i).getRight());
        }
        try (ActivityController<PhraseEditActivity> editor = Robolectric.buildActivity(PhraseEditActivity.class).setup()) {
            View editorContent = editor.get().findViewById(android.R.id.content);
            measureExactly(editorContent, 1080, 2153);
            writePng(dir, "phrase-editor.png", editorContent);
        }
        panel.findViewWithTag("@tool:phrases").performClick();
        measurePanel(panel, 1080, 2153);
        panel.setSuggestion("되게");
        measurePanel(panel, 1080, 2153);
        View chip = findKey(panel, "교정 제안 적용");
        assertNotNull(chip);
        Rect area = new Rect();
        chip.getDrawingRect(area);
        panel.offsetDescendantRectToMyCoords(chip, area);
        View paste = panel.findViewWithTag("@pasteclip");
        assertSame(paste.getParent(), chip.getParent());
        View sketch = panel.findViewWithTag("@tool:sketch");
        Rect sketchArea = new Rect();
        sketch.getDrawingRect(sketchArea);
        panel.offsetDescendantRectToMyCoords(sketch, sketchArea);
        assertTrue("DOROK chips start just after the sketch button", area.width() > 0
                && area.left >= sketchArea.right && area.left - sketchArea.right <= 4);
        View mic = findKey(panel, "음성 입력");
        assertNotNull(mic);
        Rect micArea = new Rect();
        mic.getDrawingRect(micArea);
        panel.offsetDescendantRectToMyCoords(mic, micArea);
        assertTrue(mic.getVisibility() == View.VISIBLE && micArea.left >= area.right && micArea.width() > 0);
        assertNull(findKey(panel, "교정 제안 닫기"));
        writePng(dir, "keyboard-suggestion.png", panel);
        panel.setSuggestion(null);
        panel.show(EditorPolicy.Page.ENGLISH, false, false, "↵", false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-english.png", panel);
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        panel.show(EditorPolicy.Page.SYMBOLS, false, false, "↵", false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-symbols-1.png", panel);
        panel.show(EditorPolicy.Page.SYMBOLS, false, false, "↵", true);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-symbols-2.png", panel);
        panel.show(EditorPolicy.Page.EMOJI, false, false, "↵", false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-emoji.png", panel);
        KeyboardOptions.setTheme(settings, KeyboardOptions.DARK);
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-dark.png", panel);
        KeyboardOptions.setTheme(settings, KeyboardOptions.CONTRAST);
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-contrast.png", panel);
    }

    @Test @Config(qualifiers = "ko-rKR-w640dp-h320dp-land-mdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportLandscapeHostPreviewWhenRequested() throws IOException {
        Path dir = previewDirectory();
        SettingsActivity settings = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        KeyboardOptions.setNumberRow(settings, true);
        KeyboardPanel panel = new KeyboardPanel(settings, key -> {});
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        panel.setPrivateField(false);
        measurePanel(panel, 640, 320);
        writePng(dir, "keyboard-landscape.png", panel);
    }

    private static void assertKeyBounds(KeyboardPanel panel) {
        for (int r = 0; r < panel.getChildCount(); r++) {
            ViewGroup row = (ViewGroup) panel.getChildAt(r);
            assertTrue(row.getTop() >= 0 && row.getBottom() <= panel.getHeight());
            int previous = 0;
            for (int k = 0; k < row.getChildCount(); k++) {
                View key = row.getChildAt(k);
                if (key.getVisibility() == View.GONE) continue;
                assertTrue(key.getLeft() >= previous);
                assertTrue(key.getWidth() > 0 && key.getRight() <= row.getWidth());
                if (key.isClickable()) assertNotNull(key.getContentDescription());
                previous = key.getRight();
            }
        }
    }

    private static void press(ViewGroup panel, String description) {
        View button = findKey(panel, description);
        assertNotNull("Missing key " + description, button);
        assertTrue(button.performClick());
    }

    private static GridView findGrid(View view) {
        if (view instanceof GridView) return (GridView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                GridView result = findGrid(group.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }

    private static View findKey(View view, String description) {
        if (description.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = findKey(group.getChildAt(i), description);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void measureExactly(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static void measurePanel(KeyboardPanel panel, int width, int height) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        panel.layout(0, 0, panel.getMeasuredWidth(), panel.getMeasuredHeight());
    }

    private static Path previewDirectory() throws IOException {
        String dest = System.getenv("TT_KEYBOARD_PREVIEW_DIR");
        Assume.assumeTrue("Host preview export was not requested", dest != null && !dest.isEmpty());
        return Files.createDirectories(Paths.get(dest));
    }

    private static void writePng(Path dir, String filename, View view) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        try (OutputStream out = Files.newOutputStream(dir.resolve(filename))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
    }
}
