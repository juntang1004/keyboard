package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.provider.MediaStore.Images.Media;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import org.json.JSONArray;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPopupMenu;
import org.robolectric.shadows.ShadowToast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Unified DOROK 4.3.1 clipboard (text, images, screenshots, sketches) with synthetic data only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ImageClipboardTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private SQLiteDatabase photoDatabase;

    @Before public void emptyHistory() throws Exception {
        resetProcessCache();
        MixedClips.clear(app);
        ShadowLooper.idleMainLooper();
    }

    private static void resetProcessCache() throws Exception {
        // Robolectric can reuse a sandbox/classloader between methods of the same API level,
        // while SharedPreferences are new: reload MixedClips like a fresh process.
        Field loaded = MixedClips.class.getDeclaredField("loaded");
        loaded.setAccessible(true);
        loaded.setBoolean(null, false);
        Field history = MixedClips.class.getDeclaredField("history");
        history.setAccessible(true);
        ((List<?>) history.get(null)).clear();
    }

    @After public void stopObservers() throws Exception {
        ImageClipboardSettings.setEnabled(app, false);
        try {
            // A callback queued before teardown can otherwise query the next test's provider.
            advanceScreenshotScanner(200);
        } finally {
            if (photoDatabase != null && photoDatabase.isOpen()) photoDatabase.close();
        }
    }

    // ------------------------------------------------------------------ unified list

    @Test public void imageCardEditsOriginalInFullScreenAndSavesSeparatePng() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        assertTrue(MixedClips.importScreenshot(app, syntheticCard("일정", "샘플", 0xffdcebf3),
                3_000, () -> true));
        MixedClips.Item original = MixedClips.items(app).get(0);
        EditorInfo textField = editor();
        textField.contentMimeTypes = null;
        Session session = new Session(textField);
        try {
            ClipPanel cards = (ClipPanel) session.controller.createPanel(() -> session.closed++);
            View edit = accessible(cards, "이미지 편집");
            assertNotNull("editing is available even when the field rejects images", edit);
            edit.performClick();
            assertEquals(1, session.closed);
            Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
            assertEquals(SketchPhotoActivity.class.getName(), intent.getComponent().getClassName());
            assertEquals(original.uri(), intent.getData());
            ActivityController<SketchPhotoActivity> host = Robolectric.buildActivity(SketchPhotoActivity.class, intent).setup();
            try {
                View panel = photoPanel(host.get());
                View canvas = accessible(panel, "스케치 캔버스");
                accessible(panel, "빨강").performClick();
                float x = canvas.getWidth() / 2f, y = canvas.getHeight() / 2f;
                drawDot(canvas, x, y);
                drawDot(canvas, x + canvas.getWidth() / 4f, y);
                accessible(panel, "지우개").performClick();
                drawDot(canvas, x, y);
                accessible(panel, "되돌리기").performClick();
                accessible(panel, "다시 실행").performClick();
                saveRender((View) panel.getParent(), "sketch-photo-editor.png");
                text(panel, "완료").performClick();
                drain(ImageClipboardController.class, "sketchExports");
                assertTrue(host.get().isFinishing());
                assertTrue("full-screen export stays in clipboard for explicit paste", session.committed.isEmpty());
                List<MixedClips.Item> items = MixedClips.items(app);
                assertEquals(2, items.size());
                assertEquals(original.uri(), items.get(1).uri());
                Uri edited = items.get(0).uri();
                assertEquals(edited, clipboard().getPrimaryClip().getItemAt(0).getUri());
                assertNotEquals(original.uri(), edited);
                byte[] bytes = read(edited);
                Bitmap png = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                try {
                    assertEquals(440, png.getWidth());
                    assertEquals(330, png.getHeight());
                    assertEquals("eraser restores the photo", 0xffdcebf3, png.getPixel(220, 165));
                    assertEquals(0xffe13b43, png.getPixel(330, 165));
                } finally {
                    png.recycle();
                }
                session.restart(editor());
                assertTrue(session.controller.pasteChip());
                assertEquals(Arrays.asList(edited), session.committed);
            } finally {
                host.get().finish();
                host.pause().stop().destroy();
            }
            ClipPanel afterSave = (ClipPanel) session.controller.createPanel(() -> fail("delete must stay on the panel"));
            all(afterSave, "클립보드에서 삭제").get(1).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(1, MixedClips.items(app).size());
            assertFalse(ClipImages.exists(app, original.uri()));
        } finally {
            session.close();
        }
    }

    @Test public void sketchCameraWritesToTemporaryUriAndOpensEditor() throws Exception {
        Session session = new Session(editor());
        try {
            Intent intent = openPhotoSource(session, "카메라");
            ActivityController<SketchPhotoActivity> host = Robolectric.buildActivity(SketchPhotoActivity.class, intent).setup();
            Uri capture;
            try {
                org.robolectric.shadows.ShadowActivity.IntentForResult request =
                        Shadows.shadowOf(host.get()).getNextStartedActivityForResult();
                assertEquals(MediaStore.ACTION_IMAGE_CAPTURE, request.intent.getAction());
                capture = request.intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
                assertNotNull(capture);
                assertEquals(capture, request.intent.getClipData().getItemAt(0).getUri());
                assertTrue((request.intent.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0);
                Bitmap sample = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888);
                try (java.io.OutputStream stream = app.getContentResolver().openOutputStream(capture, "w")) {
                    sample.eraseColor(0xff327899);
                    assertTrue(sample.compress(Bitmap.CompressFormat.JPEG, 100, stream));
                } finally {
                    sample.recycle();
                }
                host.get().onActivityResult(request.requestCode, Activity.RESULT_OK, null);
                View editor = photoPanel(host.get());
                ViewGroup root = host.get().findViewById(android.R.id.content);
                assertNotNull(root.findViewWithTag("@tool:sketch"));
                assertNotNull(accessible(editor, "카메라"));
                assertNotNull(accessible(editor, "갤러리"));
                int fullHeight = editor.getHeight();
                accessible(editor, "기본 크기로 축소").performClick();
                measurePhotoHost(root);
                assertTrue(editor.getHeight() < fullHeight);
                accessible(editor, "그림판 확대").performClick();
                measurePhotoHost(root);
                assertEquals(fullHeight, editor.getHeight());
                accessible(editor, "갤러리").performClick();
                org.robolectric.shadows.ShadowActivity.IntentForResult pick =
                        Shadows.shadowOf(host.get()).getNextStartedActivityForResult();
                assertNotNull(pick);
                host.get().onActivityResult(pick.requestCode, Activity.RESULT_CANCELED, null);
                assertSame(editor, photoPanel(host.get()));
                assertNotNull(app.getContentResolver().getType(capture));
            } finally {
                host.get().finish();
                host.pause().stop().destroy();
            }
            assertNull(app.getContentResolver().getType(capture));
            assertTrue(MixedClips.items(app).isEmpty());
        } finally {
            session.close();
        }
    }

    @Test @Config(sdk = {28, 35})
    public void galleryLoadsSelectedImageAndCancelDiscardsEdits() throws Exception {
        Session session = new Session(editor());
        try {
            Intent intent = openPhotoSource(session, "갤러리");
            ActivityController<SketchPhotoActivity> host = Robolectric.buildActivity(SketchPhotoActivity.class, intent).setup();
            try {
                org.robolectric.shadows.ShadowActivity.IntentForResult request =
                        Shadows.shadowOf(host.get()).getNextStartedActivityForResult();
                assertEquals(android.os.Build.VERSION.SDK_INT >= 33
                        ? MediaStore.ACTION_PICK_IMAGES : Intent.ACTION_OPEN_DOCUMENT, request.intent.getAction());
                assertEquals("image/*", request.intent.getType());
                PhotoProvider pickerFiles = new PhotoProvider();
                ProviderInfo provider = new ProviderInfo();
                provider.authority = "synthetic.picker";
                pickerFiles.attachInfo(app, provider);
                ShadowContentResolver.registerProviderInternal(provider.authority, pickerFiles);
                photoDatabase = pickerFiles.db;
                Uri selected = Uri.parse("content://synthetic.picker/images/27");
                host.get().onActivityResult(request.requestCode, Activity.RESULT_OK, new Intent().setData(selected));
                View panel = photoPanel(host.get());
                accessible(panel, "취소").performClick();
                assertTrue(host.get().isFinishing());
                assertNull(clipboard().getPrimaryClip());
                assertTrue(MixedClips.items(app).isEmpty());
            } finally {
                host.pause().stop().destroy();
            }
        } finally {
            session.close();
        }
    }

    private Intent openPhotoSource(Session session, String button) {
        accessible(session.open(), button).performClick();
        assertEquals(1, session.closed);
        Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(SketchPhotoActivity.class.getName(), intent.getComponent().getClassName());
        return intent;
    }

    private View photoPanel(SketchPhotoActivity activity) throws Exception {
        drain(SketchPhotoActivity.class, "decoder");
        ViewGroup content = activity.findViewById(android.R.id.content);
        View canvas = accessible(content, "스케치 캔버스");
        View panel = canvas == null ? null : (View) canvas.getParent().getParent();
        assertTrue("photo editor opened; error shown: " + ShadowToast.getTextOfLatestToast(),
                panel instanceof SketchPanel);
        measurePhotoHost(content);
        return panel;
    }

    private static void measurePhotoHost(ViewGroup content) {
        content.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(760, View.MeasureSpec.EXACTLY));
        content.layout(0, 0, 400, 760);
    }

    private static void drawDot(View canvas, float x, float y) {
        long time = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
            try { assertTrue(canvas.dispatchTouchEvent(event)); }
            finally { event.recycle(); }
        }
    }

    @Test @Config(sdk = 28, qualifiers = "ko-rKR-w411dp-port-420dpi")
    public void textNoteHiddenScreenshotAndSketchShareOneChronologicalList() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        Session s = new Session(editor());
        try {
            copy(ClipData.newPlainText("memo", "회의 준비물 목록"), 1_000);
            copy(note(0xff3366aa), 2_000);
            s.controller.setActive(false);                       // keyboard hidden
            copy(ClipData.newPlainText("memo", "숨긴 상태 복사"), 2_500);
            assertTrue(MixedClips.importScreenshot(app, syntheticCard("일정", "오늘 할 일", 0xffdcebf3),
                    3_000, () -> true));
            s.controller.setActive(true);
            ShadowLooper.idleMainLooper();
            drain(MixedClips.class, "copies");

            Uri sketch = s.drawAndSave();
            assertEquals("sketch committed to the same editor", sketch, s.committed.get(s.committed.size() - 1));
            ClipData primary = clipboard().getPrimaryClip();
            assertEquals(MixedClips.SKETCH_LABEL, primary.getDescription().getLabel());
            assertEquals("image/png", primary.getDescription().getMimeType(0));
            assertEquals(sketch, primary.getItemAt(0).getUri());

            List<MixedClips.Item> items = MixedClips.items(app);
            assertEquals(5, items.size());
            assertEquals(sketch.toString(), items.get(0).value);
            assertTrue(items.get(0).image);
            assertTrue(items.get(1).image && items.get(1).screenshot);
            assertEquals("숨긴 상태 복사", items.get(2).value);
            assertTrue(items.get(3).image && !items.get(3).screenshot);
            assertEquals("회의 준비물 목록", items.get(4).value);
            for (int i = 1; i < items.size(); i++) assertTrue(items.get(i - 1).time >= items.get(i).time);
            assertArrayEquals(png(0xff3366aa), read(items.get(3).uri()));

            // Re-reading the same primary clip on every keyboard show does not duplicate it.
            s.controller.setActive(false);
            s.controller.setActive(true);
            drain(MixedClips.class, "copies");
            assertEquals(5, MixedClips.items(app).size());

            // One-tap paste from the panel: text and image tiles, then the panel closes.
            int[] closed = {0};
            ClipPanel panel = (ClipPanel) s.controller.createPanel(() -> closed[0]++);
            assertNotNull(panel);
            accessible(panel, "숨긴 상태 복사").performClick();
            assertEquals(Arrays.asList("숨긴 상태 복사"), s.typed);
            assertEquals(1, closed[0]);
            List<View> images = all(panel, "이미지");
            assertEquals(3, images.size());
            images.get(1).performClick();
            assertEquals(items.get(1).uri(), s.committed.get(s.committed.size() - 1));
            assertEquals(2, closed[0]);
            saveRender(panel, "clipboard-unified.png");

            // Long-press 삭제 removes one entry and its private copy.
            Uri screenshot = items.get(1).uri();
            images.get(1).performLongClick();
            PopupMenu menu = ShadowPopupMenu.getLatestPopupMenu();
            assertEquals("삭제", menu.getMenu().getItem(0).getTitle().toString());
            menu.getMenu().performIdentifierAction(menu.getMenu().getItem(0).getItemId(), 0);
            ShadowLooper.idleMainLooper();
            assertEquals(4, MixedClips.items(app).size());
            assertFalse(ClipImages.exists(app, screenshot));

            // Clearing (settings button) empties history but the sketch still on the clipboard stays readable.
            AutoScreenshots.reset(app);
            MixedClips.clear(app);
            ShadowLooper.idleMainLooper();
            assertTrue(MixedClips.items(app).isEmpty());
            assertFalse(ClipImages.exists(app, items.get(3).uri()));
            assertTrue(ClipImages.exists(app, sketch));
            assertEquals("image/png", app.getContentResolver().getType(sketch));
        } finally { s.close(); }
    }

    @Test public void nonImageFieldPastesTextButHatchesImagesAndChipFollowsLatestCopy() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        EditorInfo plain = editor();
        plain.contentMimeTypes = null;
        Session s = new Session(plain);
        try {
            copy(note(0xff884422), 1_000);
            assertNull("image chip needs an editor that accepts the MIME", s.controller.chip());
            copy(ClipData.newPlainText("memo", "줄\n바꿈 있는 긴 메모입니다"), 2_000);
            ImageClipboardController.Chip chip = s.controller.chip();
            assertNotNull(chip);
            assertFalse(chip.image);
            assertEquals("줄 바꿈 ", chip.label);
            assertTrue(s.controller.pasteChip());
            assertEquals("줄\n바꿈 있는 긴 메모입니다", s.typed.get(0));

            ClipPanel panel = (ClipPanel) s.controller.createPanel(() -> {});
            View image = accessible(panel, "이 입력칸에서 사용할 수 없는 이미지");
            assertNotNull(image);
            assertFalse(image.hasOnClickListeners());
            assertFalse(s.controller.paste(MixedClips.items(app).get(1)));
            assertTrue(s.committed.isEmpty());

            // Image chip in an image editor: newest image whose time is not older than the primary clip.
            s.restart(editor());
            copy(note(0xff112233), 3_000);
            chip = s.controller.chip();
            assertTrue(chip.image);
            assertEquals("붙여넣기", chip.label);
            drain(MixedClips.class, "previews");
            assertNotNull(s.controller.chip().thumbnail);
            assertTrue(s.controller.pasteChip());
            assertEquals(MixedClips.items(app).get(0).uri(), s.committed.get(0));

            ClipData secret = ClipData.newPlainText("pw", "fixture-secret");
            PersistableBundle extra = new PersistableBundle();
            extra.putBoolean("android.content.extra.IS_SENSITIVE", true);
            secret.getDescription().setExtras(extra);
            copy(secret, 4_000);
            assertEquals("•••••", s.controller.chip().label);
            assertEquals(3, MixedClips.items(app).size());
        } finally { s.close(); }
    }

    @Test public void noteImageSelectionCanPublishWithoutGalleryPermission() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        assertFalse(AutoScreenshots.hasPhotoAccess(app));
        EditorInfo text = editor();
        text.packageName = "synthetic.notes";
        Session session = new Session(text);
        try {
            EditorInfo selection = new EditorInfo();
            selection.packageName = text.packageName;
            selection.inputType = InputType.TYPE_NULL;
            selection.initialSelStart = selection.initialSelEnd = -1;
            session.restart(selection);
            session.controller.setActive(false);
            copy(note(0xff445566), 2_000);
            assertEquals(1, MixedClips.items(app).size());
            assertTrue(MixedClips.items(app).get(0).image);
            assertArrayEquals(png(0xff445566), read(MixedClips.items(app).get(0).uri()));
            copy(ClipData.newPlainText("raw", "synthetic private text"), 2_500);
            assertEquals(1, MixedClips.items(app).size());

            session.restart(text);
            EditorInfo privateSelection = new EditorInfo();
            privateSelection.packageName = text.packageName;
            privateSelection.inputType = InputType.TYPE_NULL;
            privateSelection.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            privateSelection.initialSelStart = privateSelection.initialSelEnd = -1;
            session.restart(privateSelection);
            copy(note(0xff778899), 3_000);
            session.restart(text);
            assertEquals(1, MixedClips.items(app).size());
        } finally { session.close(); }
    }

    @Test public void selectedAppTextReplacesThePreviousImageChipWithoutLeavingSelection() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        EditorInfo text = editor();
        text.packageName = "synthetic.notes";
        Session session = new Session(text);
        try {
            copy(note(0xff112233), 1_000);
            assertTrue(session.controller.toolbarChip().image);
            EditorInfo selection = new EditorInfo();
            selection.packageName = text.packageName;
            selection.inputType = InputType.TYPE_NULL;
            selection.initialSelStart = selection.initialSelEnd = -1;
            session.restart(selection);
            session.controller.setActive(false);
            assertTrue(session.controller.toolbarChip().image);
            copy(ClipData.newPlainText("본문", "새로 복사한 글"), 2_000);
            assertFalse(session.controller.toolbarChip().image);
            assertEquals("새로 복사", session.controller.toolbarChip().label);
            assertNull(session.controller.chip());
        } finally { session.close(); }
    }

    @Test public void samsungNotesObjectEditorWithViewIdCanCollectImagesButNotText() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        assertFalse(AutoScreenshots.hasPhotoAccess(app));
        EditorInfo objectEditor = new EditorInfo();
        objectEditor.packageName = "com.samsung.android.app.notes";
        objectEditor.fieldId = 101;
        objectEditor.inputType = InputType.TYPE_NULL;
        objectEditor.initialSelStart = objectEditor.initialSelEnd = -1;
        Session session = new Session(objectEditor);
        try {
            copy(note(0xff736412), 1_000);
            assertEquals(1, MixedClips.items(app).size());
            assertArrayEquals(png(0xff736412), read(MixedClips.items(app).get(0).uri()));
            objectEditor.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            session.restart(objectEditor);
            copy(note(0xff123456), 2_000);
            assertEquals(2, MixedClips.items(app).size());
            copy(ClipData.newPlainText("object editor", "synthetic hidden text"), 3_000);
            assertEquals(2, MixedClips.items(app).size());
            objectEditor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            session.restart(objectEditor);
            copy(note(0xff123479), 4_000);
            assertEquals(2, MixedClips.items(app).size());
        } finally { session.close(); }
    }

    @Test public void privateEditorsNeverCollectShowOrBackfill() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        EditorInfo password = editor();
        password.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        Session s = new Session(password);
        try {
            assertTrue(ImageClipboardSettings.editorBlocked(app));
            copy(ClipData.newPlainText("memo", "비공개 중 복사"), 1_000);
            assertNull(s.controller.chip());
            assertNull(s.controller.createPanel(() -> {}));
            assertNull(s.controller.createSketchPanel(() -> {}, 600));
            s.controller.finishEditor();
            assertFalse(ImageClipboardSettings.editorBlocked(app));
            s.restart(editor());
            drain(MixedClips.class, "copies");
            assertTrue("copy made in a private editor is not backfilled", MixedClips.items(app).isEmpty());
            assertNull("private copy is not shown on the next toolbar", s.controller.chip());
            copy(ClipData.newPlainText("memo", "일반 복사"), 2_000);
            assertEquals(1, MixedClips.items(app).size());

            ImageClipboardSettings.setEnabled(app, false);
            copy(ClipData.newPlainText("memo", "끈 상태 복사"), 3_000);
            assertEquals(1, MixedClips.items(app).size());
        } finally { s.close(); }
    }

    @Test public void nonEditingWindowResumesNewCopiesAndScreenshotsAfterPrivateField() throws Exception {
        PhotoProvider media = installPhotoProvider();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_EXTERNAL_STORAGE");
        ImageClipboardSettings.setEnabled(app, true);
        EditorInfo password = editor();
        password.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        Session s = new Session(password);
        try {
            s.controller.setActive(false);
            assertTrue("hiding a private editor keeps collection blocked", ImageClipboardSettings.editorBlocked(app));
            copy(ClipData.newPlainText("memo", "private"), 1_000);

            EditorInfo raw = new EditorInfo();
            raw.inputType = InputType.TYPE_NULL;
            raw.initialSelStart = raw.initialSelEnd = -1;
            InputConnection fallback = new BaseInputConnection(new View(app), false);
            android.view.inputmethod.InputMethod ime = s.service.onCreateInputMethodInterface();
            ime.bindInput(new android.view.inputmethod.InputBinding(fallback, new android.os.Binder(), 10001, 1001));
            s.restart(raw); // A real custom raw editor has an actual field connection.
            assertNotSame(fallback, s.service.getCurrentInputConnection());
            assertTrue(ImageClipboardSettings.editorBlocked(app));

            s.controller.setActive(false);
            raw.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            ime.startInput(null, raw);
            assertSame(fallback, s.service.getCurrentInputConnection());
            s.controller.setEditor(raw);
            assertTrue("explicit opt-out also applies to a fallback connection", ImageClipboardSettings.editorBlocked(app));

            raw.imeOptions = 0;
            ime.startInput(null, raw);
            s.controller.setEditor(raw);
            assertFalse(ImageClipboardSettings.editorBlocked(app));
            assertNull(s.controller.createPanel(() -> {}));
            long since = app.getSharedPreferences("auto_screenshots", 0).getLong("since", -1);
            assertTrue(since > 0);
            media.add(41, since / 1000 - 2, since - 2_000, "Screenshots", "Screenshot_old.png", 0, 0);
            media.add(42, since / 1000 + 1, since + 1_000, "Screenshots", "Screenshot_new.png", 0, 0);
            copy(ClipData.newPlainText("memo", "public"), 2_000);
            AutoScreenshots.scan(app);
            List<MixedClips.Item> entries = MixedClips.items(app);
            assertEquals(2, entries.size());
            assertTrue(entries.get(0).screenshot);
            assertEquals("public", entries.get(1).value);
            assertFalse(media.readIds.contains(41L));
        } finally { s.close(); }
    }

    @Test public void newPublicImageIsRecoveredAfterPrivateCopyWhenNotificationIsWithheld() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        EditorInfo password = editor();
        password.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
        Session s = new Session(password);
        try {
            copy(ClipData.newPlainText("private", "비공개 복사"), 1_000);
            s.restart(editor());
            assertNull(s.controller.chip());
            assertTrue(MixedClips.items(app).isEmpty());

            s.controller.setActive(false);
            Field listener = ImageClipboardController.class.getDeclaredField("clipListener");
            listener.setAccessible(true);
            clipboard().removePrimaryClipChangedListener(
                    (ClipboardManager.OnPrimaryClipChangedListener) listener.get(s.controller));
            // The system changes its clipboard normally. The hidden IME receives no callback.
            copy(note(0xff926621), 2_000);
            assertTrue(MixedClips.items(app).isEmpty());
            s.controller.setActive(true);
            drain(MixedClips.class, "copies");
            List<MixedClips.Item> history = MixedClips.items(app);
            assertEquals(1, history.size());
            assertTrue(history.get(0).image);
            assertTrue(s.controller.chip().image);
            assertTrue(s.controller.pasteChip());
            assertEquals(Arrays.asList(history.get(0).uri()), s.committed);
        } finally { s.close(); }
    }

    @Test public void sketchCancelEditorChangeAndDisabledHistory() throws Exception {
        Session s = new Session(editor());
        try {
            // History off: the sketch is still exported to clipboard and editor, but not recorded.
            Uri first = s.drawAndSave();
            assertNotNull(first);
            assertTrue(MixedClips.items(app).isEmpty());
            assertTrue(ClipImages.exists(app, first));
            assertEquals(1, s.closed);

            ImageClipboardSettings.setEnabled(app, true);
            View panel = s.open();
            assertTrue(s.controller.sketchOpen());
            text(panel, "완료").performClick();               // nothing drawn: done is disabled
            assertTrue(s.controller.sketchOpen());
            s.restart(editor());                                // editor changed: Ext.invalidateSketchEditor
            assertFalse(s.controller.sketchOpen());
            assertEquals(2, s.closed);

            Uri second = s.drawAndSave();
            assertEquals(1, MixedClips.items(app).size());
            assertTrue("previous published sketch released", first.equals(second) || !ClipImages.exists(app, first));
            EditorInfo noImages = editor();
            noImages.contentMimeTypes = null;
            s.restart(noImages);
            int before = s.committed.size();
            s.drawAndSave(0xff22965e);
            assertEquals("non-image field gets the clipboard copy only", before, s.committed.size());
            assertEquals(2, MixedClips.items(app).size());
        } finally { s.close(); }
    }

    // ------------------------------------------------------------------ 0.4 migration and opt-in

    @Test @Config(sdk = 35) public void v04ImagesAndSwitchCarryOverWithExplicitScreenshotOptOut() throws Exception {
        Uri kept = ClipImages.storeStream(app, new ByteArrayInputStream(png(0xff0a0b0c)));
        Uri shot = ClipImages.storeStream(app, new ByteArrayInputStream(png(0xff0d0e0f)));
        app.getSharedPreferences("image_clipboard_index", 0).edit().putString("history",
                new JSONArray().put(new JSONArray().put(shot.toString()).put(5_000L).put(true))
                        .put(new JSONArray().put(kept.toString()).put(4_000L).put(false))
                        .put(new JSONArray().put("content://elsewhere/img/x.png").put(1L).put(false)).toString()).apply();
        app.getSharedPreferences("image_clipboard_settings", 0).edit()
                .putBoolean("enabled", true).putBoolean("screenshots", false).apply();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        app.getSharedPreferences("mixed_clips", 0).edit().clear().commit();
        resetProcessCache();
        List<MixedClips.Item> items = MixedClips.items(app);
        assertEquals(2, items.size());
        assertEquals(shot.toString(), items.get(0).value);
        assertTrue(items.get(0).image && items.get(0).screenshot);
        assertEquals(kept.toString(), items.get(1).value);
        assertTrue(ImageClipboardSettings.enabled(app));
        assertTrue("explicit 0.4 opt-out is honoured", AutoScreenshots.previouslyDisabled(app));
        AutoScreenshots.refresh(app);
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        AutoScreenshots.includeNewScreenshots(app);
        AutoScreenshots.refresh(app);
        assertFalse(AutoScreenshots.previouslyDisabled(app));
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
    }

    @Test @Config(sdk = 35) public void v04UndecidedScreenshotsStartWithCombinedSwitchAndPermission() {
        app.getSharedPreferences("image_clipboard_settings", 0).edit().putBoolean("enabled", true).apply();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        assertFalse(AutoScreenshots.previouslyDisabled(app));
        AutoScreenshots.refresh(app);
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
        assertTrue(app.getSharedPreferences("auto_screenshots", 0).getLong("since", 0) > 0);
    }

    @Test @Config(sdk = 35) public void combinedSwitchRequestsPhotoAccessOnceThroughPermissionActivity() {
        android.app.Activity settings = Robolectric.buildActivity(android.app.Activity.class).create().get();
        ImageClipboardSettings.setCombined(settings, true);
        assertTrue(ImageClipboardSettings.enabled(app));
        Intent started = Shadows.shadowOf(settings).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(AutoScreenshots.PermissionActivity.class.getName(), started.getComponent().getClassName());

        AutoScreenshots.PermissionActivity request =
                Robolectric.buildActivity(AutoScreenshots.PermissionActivity.class, started).create().get();
        assertArrayEquals(new String[]{"android.permission.READ_MEDIA_IMAGES",
                        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"},
                Shadows.shadowOf(request).getLastRequestedPermission().requestedPermissions);
        Intent systemRequest = Shadows.shadowOf(request).getNextStartedActivity();
        assertNotNull(systemRequest);
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", systemRequest.getAction());
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        request.onRequestPermissionsResult(1, new String[]{"android.permission.READ_MEDIA_IMAGES"}, new int[]{0});
        assertTrue(request.isFinishing());
        assertEquals("새 스크린샷을 클립보드에도 저장해요", ShadowToast.getTextOfLatestToast());
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());

        ImageClipboardSettings.setCombined(settings, false);
        ImageClipboardSettings.setCombined(settings, true);
        assertNull("already granted: no second request", Shadows.shadowOf(settings).getNextStartedActivity());
    }

    @Test @Config(sdk = 35) public void oldFolderGrantDoesNotBlockGalleryScreenshotCollection() {
        Uri old = android.provider.DocumentsContract.buildTreeDocumentUri("synthetic.documents", "Screenshots");
        app.getContentResolver().takePersistableUriPermission(old, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        app.getSharedPreferences("screenshot_folder", 0).edit().putString("tree", old.toString()).apply();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.setEnabled(app, true);
        assertFalse(app.getSharedPreferences("screenshot_folder", 0).contains("tree"));
        assertTrue(app.getContentResolver().getPersistedUriPermissions().isEmpty());
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
    }

    @Test @Config(sdk = 35) public void partialPhotoAccessNeverArmsObserverOrJob() {
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
        ImageClipboardSettings.setEnabled(app, true);
        assertFalse(AutoScreenshots.hasPhotoAccess(app));
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertFalse(app.getSharedPreferences("auto_screenshots", 0).contains("since"));
    }

    @Test @Config(sdk = 35) public void screenshotWhileKeyboardHiddenIsImportedFromMediaStore() throws Exception {
        // The screenshot job can be the first component started in a fresh process.
        resetProcessCache();
        PhotoProvider media = installPhotoProvider();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.setEnabled(app, true);       // combined switch only
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
        long floor = app.getSharedPreferences("auto_screenshots", 0).getLong("since", -1);
        assertTrue(floor > 0);
        long second = floor / 1000;
        media.add(1, second, floor - 10, "Screenshots", "old.png", 0, 0);
        media.add(2, second + 1, floor + 500, "Camera", "photo.png", 0, 0);
        media.add(3, second + 1, floor + 500, "Screenshots", "pending.png", 1, 0);
        media.add(4, second + 1, floor + 500, "Screenshots", "trash.png", 0, 1);
        media.add(5, second, floor + 5, "스크린샷", "new.png", 0, 0);
        media.add(6, second + 1, floor + 500, "Pictures", "Screenshot_second.png", 0, 0);
        media.add(7, second + 1, floor + 1000, "Custom", "saved.png", 0, 0);
        media.db.execSQL("UPDATE image SET relative_path='DCIM/Screenshots/',"
                + " volume_name='external_primary', _size=0 WHERE _id=7");
        // No IME window or service: the job/observer path calls scan with the application context.
        AutoScreenshots.scan(app);
        AutoScreenshots.scan(app);
        assertEquals(Arrays.asList(5L, 6L, 7L), media.readIds);
        List<MixedClips.Item> items = MixedClips.items(app);
        assertEquals(3, items.size());
        assertTrue(items.get(0).screenshot && items.get(1).screenshot);
        assertTrue(ClipImages.exists(app, items.get(0).uri()));
        assertTrue(ClipImages.exists(app, items.get(1).uri()));
        assertEquals(floor + 1000, items.get(0).time);
        Shadows.shadowOf(app).denyPermissions("android.permission.READ_MEDIA_IMAGES");
        AutoScreenshots.refresh(app);
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertFalse(app.getSharedPreferences("auto_screenshots", 0).contains("since"));
        assertFalse(AutoScreenshots.newSince(floor, second, 0));
        assertFalse(AutoScreenshots.newSince(floor, second + 2, floor - 1));
    }

    @Test @Config(sdk = 35) public void publishedScreenshotUpdatesTheOpenPanelAndChipWithoutANotification() throws Exception {
        PhotoProvider media = installPhotoProvider();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.setEnabled(app, true);
        long floor = app.getSharedPreferences("auto_screenshots", 0).getLong("since", -1);
        Session s = new Session(editor());
        ActivityController<Activity> window = Robolectric.buildActivity(Activity.class).setup();
        try {
            copy(ClipData.newPlainText("memo", "학교학과"), floor + 1);
            View panel = s.controller.createPanel(() -> {});
            window.get().setContentView(panel);
            advanceScreenshotScanner(200); // Opening the panel has already performed its initial scan.
            assertTrue(panel.isAttachedToWindow());
            assertNotNull(accessible(panel, "학교학과"));
            assertNull(accessible(panel, "이미지"));
            assertEquals("학교학과", s.controller.chip().label);

            long taken = floor + 1000;
            media.add(51, taken / 1000, taken, "Screenshots", "Screenshot_new.png", 1, 0);
            advanceScreenshotScanner(3200);
            assertTrue(media.readIds.isEmpty());
            assertEquals(1, MixedClips.items(app).size());
            // Samsung's capture can be published without an Images notification to this IME.
            media.publish(51);
            advanceScreenshotScanner(3200);

            List<MixedClips.Item> items = MixedClips.items(app);
            assertEquals(Arrays.asList(51L), media.readIds);
            assertEquals(2, items.size());
            assertTrue(items.get(0).screenshot);
            assertEquals("학교학과", items.get(1).value);
            assertEquals(1, all(panel, "이미지").size());
            assertNotNull(accessible(panel, "학교학과"));
            assertTrue(s.controller.chip().image);
            assertEquals("붙여넣기", s.controller.chip().label);
            assertTrue(s.controller.pasteChip());
            assertEquals(Arrays.asList(items.get(0).uri()), s.committed);
        } finally {
            s.close();
            window.pause().stop().destroy();
        }
    }

    @Test @Config(sdk = 35) public void concreteMediaNotificationsImportNewScreenshotsWithoutAnImeWindow() throws Exception {
        PhotoProvider media = installPhotoProvider();
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.setEnabled(app, true);
        List<JobInfo> jobs = app.getSystemService(JobScheduler.class).getAllPendingJobs();
        assertEquals(1, jobs.size());
        JobInfo.TriggerContentUri[] triggers = jobs.get(0).getTriggerContentUris();
        assertNotNull(triggers);
        assertEquals(1, triggers.length);
        assertEquals(Uri.parse("content://media"), triggers[0].getUri());
        int descendants = JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS;
        assertEquals(descendants, triggers[0].getFlags() & descendants);
        advanceScreenshotScanner(200);
        long floor = app.getSharedPreferences("auto_screenshots", 0).getLong("since", -1);
        long taken = floor + 1000;
        media.add(61, taken / 1000, taken, "Screenshots", "first.png", 0, 0);
        media.add(62, taken / 1000, taken + 1, "카메라", "camera.png", 0, 0);
        int queries = media.queries.get();
        Uri files = Uri.parse("content://media/external_primary/file");
        app.getContentResolver().notifyChange(files, null);
        app.getContentResolver().notifyChange(Uri.withAppendedPath(files, "61"), null);
        advanceScreenshotScanner(200);
        assertEquals("one scan for a burst of file notifications", queries + 1, media.queries.get());
        assertEquals(Arrays.asList(61L), media.readIds);
        media.add(63, taken / 1000, taken + 2, "Pictures", "Screenshot_second.png", 0, 0);
        app.getContentResolver().notifyChange(Uri.parse("content://media/external_primary/images/media/63"), null);
        advanceScreenshotScanner(200);
        assertEquals(Arrays.asList(61L, 63L), media.readIds);
        assertEquals(2, MixedClips.items(app).size());
    }

    @Test @Config(sdk = 35) public void foregroundChecksRespectPhotoAccessHistorySwitchAndPrivateEditor() throws Exception {
        PhotoProvider media = installPhotoProvider();
        ImageClipboardSettings.setEnabled(app, true);
        Session s = new Session(editor());
        try {
            long taken = System.currentTimeMillis() + 1000;
            media.add(71, taken / 1000, taken, "Screenshots", "Screenshot_private.png", 0, 0);
            assertNoScreenshotScan(media); // no photo permission
            ImageClipboardSettings.setEnabled(app, false);
            Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
            s.restart(editor());
            assertNoScreenshotScan(media); // history switched off
            EditorInfo password = editor();
            password.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
            s.restart(password);
            ImageClipboardSettings.setEnabled(app, true);
            assertNoScreenshotScan(media); // password editor, with permission and history enabled
        } finally { s.close(); }
    }

    private void assertNoScreenshotScan(PhotoProvider media) throws Exception {
        assertFalse(AutoScreenshots.checkRecent(app));
        int before = media.queries.get();
        app.getContentResolver().notifyChange(Uri.parse("content://media/external_primary/file/71"), null);
        advanceScreenshotScanner(3400);
        assertEquals(before, media.queries.get());
        assertTrue(media.readIds.isEmpty());
        assertTrue(MixedClips.items(app).isEmpty());
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
    }

    private PhotoProvider installPhotoProvider() {
        PhotoProvider media = new PhotoProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = "media";
        media.attachInfo(app, info);
        photoDatabase = media.db;
        ShadowContentResolver.registerProviderInternal("media", media);
        return media;
    }

    private static void advanceScreenshotScanner(long millis) throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS);
        drain(AutoScreenshots.class, "worker");
    }

    // ------------------------------------------------------------------ provider and storage

    @Test public void providerIsPrivateReadOnlyAndRejectsInvalidSources() throws Exception {
        ProviderInfo info = app.getPackageManager().resolveContentProvider(ClipImages.AUTHORITY, 0);
        assertNotNull(info);
        assertFalse(info.exported);
        assertTrue(info.grantUriPermissions);
        Uri uri = ClipImages.storeStream(app, new ByteArrayInputStream(png(0xff4466ff)));
        assertNotNull(uri);
        assertEquals(app.getPackageName() + ".clipimages", uri.getAuthority());
        assertNull(ClipImages.storeStream(app, new ByteArrayInputStream(new byte[]{0, 1, 2})));
        assertNull(ClipImages.importImage(app, Uri.parse("file:///outside.png")));
        assertNull(ClipImages.mime(Uri.parse(uri + "?path=other")));
        assertNull(ClipImages.mime(Uri.parse(uri.toString().replace("/img/", "/img/%2e%2e/"))));
        Bitmap scrolling = Bitmap.createBitmap(24, 3072, Bitmap.Config.ARGB_8888);
        scrolling.eraseColor(0xff899399);
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setColor(0xffde511f);
        new android.graphics.Canvas(scrolling).drawRect(0, 1500, 24, 1572, paint);
        ByteArrayOutputStream scrollingPng = new ByteArrayOutputStream();
        assertTrue(scrolling.compress(Bitmap.CompressFormat.PNG, 100, scrollingPng));
        scrolling.recycle();
        Uri tall = ClipImages.storeStream(app, new ByteArrayInputStream(scrollingPng.toByteArray()));
        Bitmap crop = ClipImages.cardPreview(app, tall, 80, 60);
        assertNotNull(crop);
        assertEquals("Center crop of 128:1 screenshot", 0xffde511f,
                crop.getPixel(crop.getWidth() / 2, crop.getHeight() / 2));
        try {
            app.getContentResolver().openFileDescriptor(uri, "rw");
            fail("provider accepted a write");
        } catch (FileNotFoundException expected) { /* read-only */ }
        ClipData.Item embedded = new ClipData.Item("<img src='content://media/external/images/media/123'>"
                + "<img src='https://example.invalid/remote.jpg'>");
        Context denied = new android.content.ContextWrapper(app) {
            @Override public int checkUriPermission(Uri u, int pid, int uid, int flags) {
                return android.content.pm.PackageManager.PERMISSION_DENIED;
            }
        };
        assertTrue(ClipItemImages.sources(denied, embedded, true).isEmpty());

        EditorInfo editor = editor();
        final InputContentInfo[] commit = new InputContentInfo[1];
        InputConnection conn = new BaseInputConnection(new View(app), true) {
            @Override public boolean commitContent(InputContentInfo content, int flags, Bundle options) {
                assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags);
                commit[0] = content;
                return true;
            }
        };
        assertTrue(ClipImages.paste(app, uri, editor, conn));
        assertEquals(uri, commit[0].getContentUri());
        editor.contentMimeTypes = new String[]{"image/jpeg"};
        assertFalse(ClipImages.paste(app, uri, editor, conn));
        editor.contentMimeTypes = new String[]{"*/*"};
        editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        assertFalse(ClipImages.paste(app, uri, editor, conn));
    }

    @Test public void disabledSensitiveDuplicateAndObjectReplacementClipsAreNotIndexed() throws Exception {
        MixedClips.observe(app, note(0xff010203));
        drain(MixedClips.class, "copies");
        assertTrue(MixedClips.items(app).isEmpty());
        ImageClipboardSettings.setEnabled(app, true);
        ClipData sensitive = note(0xff010203);
        PersistableBundle extra = new PersistableBundle();
        extra.putBoolean("android.content.extra.IS_SENSITIVE", true);
        sensitive.getDescription().setExtras(extra);
        MixedClips.observe(app, sensitive);
        MixedClips.observe(app, note(0xff445566), () -> false);
        MixedClips.observe(app, ClipData.newPlainText("note", "￼"));
        drain(MixedClips.class, "copies");
        assertTrue(MixedClips.items(app).isEmpty());
        ClipData same = note(0xff778899);
        stamp(same, 9_000);
        MixedClips.observe(app, same);
        drain(MixedClips.class, "copies");
        MixedClips.observe(app, same);
        drain(MixedClips.class, "copies");
        assertEquals(1, MixedClips.items(app).size());
    }

    @Test public void limitEvictsOldestFileAndClearDeletesAllRemainingImages() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        Uri first = null;
        for (int i = 0; i <= MixedClips.LIMIT; i++) {
            String data = note(i | 0xff002200).getItemAt(0).getHtmlText();
            Uri uri = ClipItemImages.sources(app, new ClipData.Item(data), true).iterator().next();
            assertTrue(MixedClips.importScreenshot(app, uri, 1000L + i, () -> true));
            if (i == 0) first = MixedClips.items(app).get(0).uri();
        }
        assertEquals(MixedClips.LIMIT, MixedClips.items(app).size());
        assertFalse(ClipImages.exists(app, first));
        List<MixedClips.Item> previous = MixedClips.items(app);
        MixedClips.clear(app);
        assertTrue(MixedClips.items(app).isEmpty());
        for (MixedClips.Item item : previous) assertFalse(ClipImages.exists(app, item.uri()));
    }

    // ------------------------------------------------------------------ fixtures

    /** A started IME with a synthetic editor, a text sink and a sketch host like KeyboardPanel's stack. */
    private final class Session {
        final InputMethodService service = Robolectric.buildService(InputMethodService.class).create().get();
        final ImageClipboardController controller = new ImageClipboardController(service);
        final List<String> typed = new ArrayList<>();
        final List<Uri> committed = new ArrayList<>();
        final FrameLayout stack = new FrameLayout(service);
        int closed;

        Session(EditorInfo info) {
            controller.setTextSink(text -> typed.add(text));
            restart(info);
        }

        void restart(EditorInfo info) {
            controller.setActive(false);
            InputConnection conn = new BaseInputConnection(new View(app), true) {
                @Override public boolean commitContent(InputContentInfo content, int flags, Bundle extras) {
                    committed.add(content.getContentUri());
                    return true;
                }
            };
            service.onCreateInputMethodInterface().startInput(conn, info);
            controller.setEditor(info);
            controller.setActive(true);
            ShadowLooper.idleMainLooper();
        }

        View open() {
            View panel = controller.createSketchPanel(() -> { closed++; stack.removeAllViews(); }, 700);
            assertNotNull(panel);
            stack.addView(panel);
            assertEquals(700, panel.getLayoutParams().height);
            stack.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.AT_MOST));
            stack.layout(0, 0, 1080, stack.getMeasuredHeight());
            return panel;
        }

        Uri drawAndSave() throws Exception { return drawAndSave(-1); }

        Uri drawAndSave(int ink) throws Exception {
            View panel = open();
            if (ink != -1) accessible(panel, "초록").performClick();
            View paper = accessible(panel, "스케치 캔버스");
            assertTrue(paper.getWidth() > 0 && paper.getHeight() > 0);
            long t = SystemClock.uptimeMillis();
            paper.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 40, 40, 0));
            paper.dispatchTouchEvent(MotionEvent.obtain(t, t + 10, MotionEvent.ACTION_MOVE, 160, 120, 0));
            paper.dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_UP, 260, 90, 0));
            saveRender(panel, "sketch-panel.png");
            int before = closed;
            text(panel, "완료").performClick();
            drain(ImageClipboardController.class, "sketchExports");
            drain(MixedClips.class, "copies");
            assertEquals(before + 1, closed);
            Uri uri = clipboard().getPrimaryClip().getItemAt(0).getUri();
            Bitmap png = android.graphics.BitmapFactory.decodeStream(app.getContentResolver().openInputStream(uri));
            assertEquals(0xffffffff, png.getPixel(2, 2));
            return uri;
        }

        void close() { controller.destroy(); }
    }

    private ClipboardManager clipboard() { return app.getSystemService(ClipboardManager.class); }

    /** Sets the timestamp Android's clipboard service adds, then publishes and lets the IME read it. */
    private void copy(ClipData clip, long time) throws Exception {
        clipboard().setPrimaryClip(clip);
        // ShadowClipboardManager stamps the shared ClipData with uptime during setPrimaryClip.
        // Give the posted IME callback the timestamp of this synthetic, chronological copy.
        stamp(clip, time);
        ShadowLooper.idleMainLooper();
        drain(MixedClips.class, "copies");
    }

    static void stamp(ClipData clip, long time) throws Exception {
        android.content.ClipDescription.class.getMethod("setTimestamp", long.class).invoke(clip.getDescription(), time);
    }

    private static View accessible(View root, String label) {
        List<View> found = all(root, label);
        return found.isEmpty() ? null : found.get(0);
    }

    private static List<View> all(View root, String label) {
        List<View> out = new ArrayList<>();
        if (label.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) out.add(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) out.addAll(all(group.getChildAt(i), label));
        }
        return out;
    }

    private static View text(View root, String label) {
        if (root instanceof TextView && label.contentEquals(((TextView) root).getText())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = text(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void saveRender(View view, String name) throws Exception {
        String dest = System.getenv("TT_KEYBOARD_PREVIEW_DIR");
        if (dest == null || dest.isEmpty()) return;
        int width = 1080, height = view.getHeight() > 0 ? view.getHeight() : 700;
        if (view.getWidth() <= 0) {
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, width, height);
        }
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        File folder = new File(dest);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    private static Uri syntheticCard(String title, String subtitle, int color) {
        Bitmap b = Bitmap.createBitmap(440, 330, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(b);
        canvas.drawColor(color);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff324652);
        paint.setTextSize(24);
        canvas.drawText(title, 32, 78, paint);
        paint.setTextSize(42);
        canvas.drawText(subtitle, 32, 132, paint);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, png));
        b.recycle();
        return Uri.parse("data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
    }

    /** Synthetic MediaStore backed by SQLite; real selection, status, order and file opens. */
    private static final class PhotoProvider extends ContentProvider {
        final ArrayList<Long> readIds = new ArrayList<>();
        final AtomicInteger queries = new AtomicInteger();
        SQLiteDatabase db;
        @Override public boolean onCreate() {
            db = SQLiteDatabase.create(null);
            db.execSQL("CREATE TABLE image(_id INTEGER, date_added INTEGER, datetaken INTEGER,"
                    + " bucket_display_name TEXT,_display_name TEXT,is_pending INTEGER,is_trashed INTEGER,_size INTEGER, relative_path TEXT, volume_name TEXT)");
            return true;
        }
        void add(int id, long added, long taken, String bucket, String name, int pending, int trashed) {
            db.execSQL("INSERT INTO image VALUES(?,?,?,?,?,?,?,?,?,?)",
                    new Object[]{id, added, taken, bucket, name, pending, trashed, 100, null, null});
        }
        void publish(int id) {
            db.execSQL("UPDATE image SET is_pending=0 WHERE _id=?", new Object[]{id});
        }
        @Override public Cursor query(Uri uri, String[] cols, String sel, String[] args, String order) {
            assertEquals(Media.EXTERNAL_CONTENT_URI, uri);
            queries.incrementAndGet();
            return db.query("image", cols, sel, args, null, null, order);
        }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            long id = Long.parseLong(uri.getLastPathSegment());
            readIds.add(id);
            File f = new File(getContext().getCacheDir(), "synthetic" + id + ".png");
            try (FileOutputStream out = new FileOutputStream(f)) { out.write(png((int) id | 0xff123400)); }
            catch (java.io.IOException e) { throw new FileNotFoundException(); }
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public String getType(Uri uri) { return "image/png"; }
        @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    }

    private static EditorInfo editor() {
        EditorInfo result = new EditorInfo();
        result.inputType = InputType.TYPE_CLASS_TEXT;
        result.contentMimeTypes = new String[]{"image/*"};
        return result;
    }

    static ClipData note(int color) {
        String data = "data:image/png;base64," + Base64.encodeToString(png(color), Base64.NO_WRAP);
        return ClipData.newHtmlText("synthetic", "image note", "<img src='" + data + "'>");
    }

    private static byte[] png(int color) {
        Bitmap b = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
        b.recycle();
        return out.toByteArray();
    }

    private byte[] read(Uri uri) throws Exception {
        try (java.io.InputStream in = app.getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            for (int count; (count = in.read(buffer)) != -1;) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }

    static void drain(Class<?> owner, String name) throws Exception {
        Field worker = owner.getDeclaredField(name);
        worker.setAccessible(true);
        ((ExecutorService) worker.get(null)).submit(() -> {}).get(12, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
    }
}
