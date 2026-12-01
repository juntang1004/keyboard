package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.Intent;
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
import android.widget.ImageButton;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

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
        press(panel, "커서 왼쪽");
        assertEquals(3, field.getSelectionStart());
        press(panel, "a");
        assertEquals("한글 ax", field.getText().toString());
        press(panel, "숫자와 기호");
        press(panel, "@");
        assertEquals("한글 a@x", field.getText().toString());
        press(panel, "기호 페이지 전환");
        press(panel, "이모지 자판");
        press(panel, "😀");
        assertEquals("한글 a@😀x", field.getText().toString());
        press(panel, "이모지 닫기");
        assertNotNull(findKey(panel, "€"));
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
            assertNotNull(findKey(first, "€"));
            press(first, "이모지 자판");
            service.onStartInput(info, true);
            KeyboardPanel replacement = (KeyboardPanel) service.onCreateInputView();
            assertNotSame(first, replacement);
            assertNotNull(findKey(replacement, "😀"));
            press(replacement, "이모지 닫기");
            assertNotNull(findKey(replacement, "€"));
            press(replacement, "문자 자판으로");
            press(replacement, "숫자와 기호");
            assertNotNull(findKey(replacement, "×"));
            assertNull(findKey(replacement, "€"));
            press(replacement, "기호 페이지 전환");
            EditorInfo nextField = new EditorInfo();
            nextField.inputType = InputType.TYPE_CLASS_TEXT;
            service.onStartInput(nextField, false);
            KeyboardPanel fresh = (KeyboardPanel) service.onCreateInputView();
            assertNotNull(findKey(fresh, "ㅂ"));
            press(fresh, "숫자와 기호");
            assertNotNull(findKey(fresh, "×"));
            assertNull(findKey(fresh, "€"));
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
        assertNotNull(findKey(panel, "€"));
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
        measureExactly(page, 1080, 2153);
        writeSettingsSection(dir, "settings-feedback.png", page, settings.findViewById(R.id.tt_vibration_strength_slider));
        writeSettingsSection(dir, "settings-correction-entry.png", page, settings.findViewById(R.id.tt_correction_entry));
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void exportTouchCalibrationPracticeWhenRequested() throws IOException {
        Path dir = previewDirectory();
        try (ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup()) {
            assertTrue(settings.get().findViewById(R.id.tt_touch_calibrate_button).performClick());
            Intent launch = Shadows.shadowOf(settings.get()).getNextStartedActivity();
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
                calibrationClick(screen, "따라쓰기 시작");
                measureExactly(screen, 1080, 2153);
                ArrayList<View> matches = new ArrayList<>();
                screen.findViewsWithText(matches, TouchCalibrationActivity.PROMPTS[0], View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1, matches.size());
                assertTrue(matches.get(0).getGlobalVisibleRect(new Rect()));
                String firstKey = TouchCalibrationActivity.targets(TouchCalibrationActivity.PROMPTS[0]).substring(0, 1);
                View key = findKey(screen, firstKey);
                assertNotNull(firstKey, key);
                assertTrue(key.getGlobalVisibleRect(new Rect()));
                // Enter a correct syllable and a deliberate error through the same accessible keys.
                press((ViewGroup) screen, "ㅍ");
                press((ViewGroup) screen, "ㅏ");
                press((ViewGroup) screen, "ㅂ");
                writePng(dir, "touch-calibration-practice.png", screen);
                // Fixed synthetic coordinates make the result screenshots reproducible without personal touches.
                seedCalibrationDemo(training.get());
                calibrationClick(screen, "끝내고 결과 보기");
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-results.png", screen);
                calibrationClick(screen, "터치 범위 상세 설정");
                measureExactly(screen, 1080, 2153);
                calibrationClick(screen, "키 선택 · 전체");
                AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
                picker.getListView().performItemClick(null, 4, 4);
                measureExactly(screen, 1080, 2153);
                writePng(dir, "touch-calibration-detail.png", screen);
            }
        }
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
        KeyboardPanel panel = new KeyboardPanel(settings, key -> {});
        panel.show(EditorPolicy.Page.KOREAN, false, false, "↵", false);
        panel.setPrivateField(false);
        measurePanel(panel, 1080, 2153);
        writePng(dir, "keyboard-light.png", panel);
        panel.setSuggestion("되게");
        measurePanel(panel, 1080, 2153);
        View chip = findKey(panel, "교정 제안 적용");
        assertNotNull(chip);
        Rect area = new Rect();
        chip.getDrawingRect(area);
        panel.offsetDescendantRectToMyCoords(chip, area);
        assertEquals(panel.getWidth() / 2, area.centerX(), 2);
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
