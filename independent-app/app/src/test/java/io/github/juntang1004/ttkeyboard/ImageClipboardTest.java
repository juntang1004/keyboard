package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.job.JobScheduler;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.PersistableBundle;
import android.provider.MediaStore.Images.Media;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;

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
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowLooper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ImageClipboardTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private SQLiteDatabase photoDatabase;

    @Before public void emptyImageHistory() {
        // Robolectric can reuse a sandbox/classloader between methods of the same API level.
        MixedClips.clear(app);
    }

    @After public void stopObservers() {
        ImageClipboardSettings.setEnabled(app, false);
        if (photoDatabase != null) photoDatabase.close();
    }

    @Test public void copiedNoteIsDeduplicatedAndDeliveredWithTemporaryReadGrant() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        ClipData note = note(0xff221133);
        MixedClips.observe(app, note, () -> true);
        MixedClips.observe(app, note, () -> true);
        drain("copies");
        List<MixedClips.Item> items = MixedClips.items(app);
        assertEquals(1, items.size());
        Uri uri = items.get(0).uri;
        assertEquals(app.getPackageName() + ".clipimages", uri.getAuthority());
        assertEquals("image/png", app.getContentResolver().getType(uri));
        assertArrayEquals(png(0xff221133), read(uri));

        EditorInfo editor = editor();
        final InputContentInfo[] commit = new InputContentInfo[1];
        InputConnection conn = new BaseInputConnection(new View(app), true) {
            @Override public boolean commitContent(InputContentInfo info, int flags, Bundle options) {
                assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, flags);
                commit[0] = info;
                return true;
            }
        };
        assertTrue(ClipImages.paste(app, uri, editor, conn));
        assertEquals(uri, commit[0].getContentUri());
        assertEquals("image/png", commit[0].getDescription().getMimeType(0));
        editor.contentMimeTypes = new String[]{"image/jpeg"};
        assertFalse(ClipImages.paste(app, uri, editor, conn));
        editor.contentMimeTypes = new String[]{"*/*"};
        editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        assertFalse(ClipImages.paste(app, uri, editor, conn));
        MixedClips.remove(app, uri);
        assertTrue(MixedClips.items(app).isEmpty());
        assertNull(app.getContentResolver().getType(uri));
        assertFalse(ClipImages.exists(app, uri));
    }

    @Test @Config(sdk = 28, qualifiers = "ko-rKR-w411dp-port-420dpi")
    public void galleryPreviewPastesFromTileAndConfirmsWholeHistoryRemoval() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        InputMethodService service = Robolectric.buildService(InputMethodService.class).create().get();
        ImageClipboardController controller = new ImageClipboardController(service);
        try {
            EditorInfo info = editor();
            final Uri[] delivered = new Uri[1];
            InputConnection conn = new BaseInputConnection(new View(app), true) {
                @Override public boolean commitContent(InputContentInfo content, int flags, Bundle extras) {
                    delivered[0] = content.getContentUri();
                    return true;
                }
            };
            service.onCreateInputMethodInterface().startInput(conn, info);
            controller.setEditor(info);
            controller.setActive(true);
            Uri memo = syntheticCard("메모", "회의 준비물", 0xffe7ede0);
            Uri screen = syntheticCard("일정", "오늘 할 일", 0xffdcebf3);
            long time = System.currentTimeMillis();
            MixedClips.observe(app, ClipData.newPlainText("test", memo.toString()), () -> true);
            drain("copies");
            assertTrue(MixedClips.importScreenshot(app, screen, time + 1000, () -> true));
            int[] closed = {0};
            ImageClipboardPanel view = (ImageClipboardPanel) controller.createPanel(() -> closed[0]++);
            drain("previews");
            view.refresh();
            View paste = accessible(view, "스크린샷 1 붙여넣기");
            assertNotNull(paste);
            assertNotNull(((android.widget.ImageView) paste).getDrawable());
            Bitmap thumb = MixedClips.thumbnail(app, controller.latest());
            assertNotNull(thumb);
            assertEquals("Decoded screenshot colors", 0xffdcebf3, thumb.getPixel(4, 4));
            assertNotNull(accessible(view, "복사한 이미지 2 삭제"));
            String dest = System.getenv("TT_KEYBOARD_PREVIEW_DIR");
            if (dest != null && !dest.isEmpty()) {
                float density = app.getResources().getDisplayMetrics().density;
                int width = Math.round(411 * density), height = Math.round(258 * density);
                view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                view.layout(0, 0, width, height);
                Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                view.draw(new android.graphics.Canvas(bitmap));
                android.graphics.Rect position = new android.graphics.Rect();
                paste.getDrawingRect(position);
                view.offsetDescendantRectToMyCoords(paste, position);
                assertEquals("Rendered screenshot colors", 0xffdcebf3,
                        bitmap.getPixel(position.left + 8, position.top + 8));
                File folder = new File(dest);
                assertTrue(folder.isDirectory() || folder.mkdirs());
                try (FileOutputStream out = new FileOutputStream(new File(folder, "clipboard-images.png"))) {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
                }
            }
            paste.performClick();
            assertEquals(1, closed[0]);
            assertEquals(controller.latest(), delivered[0]);
            accessible(view, "복사한 이미지 2 삭제").performClick();
            assertEquals(1, MixedClips.items(app).size());
            accessible(view, "저장한 이미지 전체 삭제").performClick();
            assertEquals(1, MixedClips.items(app).size());
            accessible(view, "자판으로 돌아가기").performClick();
            assertNull(accessible(view, "전체 삭제 확인"));
            accessible(view, "저장한 이미지 전체 삭제").performClick();
            accessible(view, "전체 삭제 확인").performClick();
            assertTrue(MixedClips.items(app).isEmpty());
        } finally { controller.destroy(); }
    }

    private static View accessible(View root, String label) {
        if (label.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = accessible(group.getChildAt(i), label);
                if (found != null) return found;
            }
        }
        return null;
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
        paint.setColor(0xff81919a);
        canvas.drawRect(32, 162, 365, 167, paint);
        canvas.drawRect(32, 191, 280, 196, paint);
        canvas.drawRect(32, 220, 320, 225, paint);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, png));
        b.recycle();
        return Uri.parse("data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
    }

    @Test public void providerIsPrivateReadOnlyAndRejectsInvalidSources() throws Exception {
        ProviderInfo info = app.getPackageManager().resolveContentProvider(ClipImages.AUTHORITY, 0);
        assertNotNull(info);
        assertFalse(info.exported);
        assertTrue(info.grantUriPermissions);
        Uri uri = ClipImages.storeStream(app, new ByteArrayInputStream(png(0xff4466ff)));
        assertNotNull(uri);
        assertNull(ClipImages.storeStream(app, new ByteArrayInputStream(new byte[]{0,1,2})));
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
                crop.getPixel(crop.getWidth()/2, crop.getHeight()/2));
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
    }

    @Test public void disabledSensitiveAndCancelledClipsAreNeverIndexed() throws Exception {
        ClipData candidate = note(0xff010203);
        MixedClips.observe(app, candidate, () -> true);
        drain("copies");
        assertTrue(MixedClips.items(app).isEmpty());
        ImageClipboardSettings.setEnabled(app, true);
        PersistableBundle sensitive = new PersistableBundle();
        sensitive.putBoolean("android.content.extra.IS_SENSITIVE", true);
        candidate.getDescription().setExtras(sensitive);
        MixedClips.observe(app, candidate, () -> true);
        MixedClips.observe(app, note(0xff445566), () -> false);
        MixedClips.observe(app, ClipData.newPlainText("note","ordinary text"), () -> true);
        drain("copies");
        assertTrue(MixedClips.items(app).isEmpty());
    }

    @Test public void hiddenKeyboardCollectsSeparateCopiesAndPrivateTransitionNeverBackfills() throws Exception {
        InputMethodService service = Robolectric.buildService(InputMethodService.class).create().get();
        ImageClipboardController controller = new ImageClipboardController(service);
        try {
            ClipboardManager clipboard = app.getSystemService(ClipboardManager.class);
            EditorInfo info = editor();
            InputConnection conn = new BaseInputConnection(new View(app), true);
            service.onCreateInputMethodInterface().startInput(conn, info);
            controller.setEditor(info);
            controller.setActive(true);
            clipboard.setPrimaryClip(note(0xffaabbcc));
            ImageClipboardSettings.setEnabled(app, true);
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertTrue(MixedClips.items(app).isEmpty());
            controller.setActive(false);
            clipboard.setPrimaryClip(note(0xff000011));
            ShadowLooper.idleMainLooper();
            clipboard.setPrimaryClip(note(0xff000022));
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertEquals(2, MixedClips.items(app).size());
            assertNull(controller.latest());
            controller.setActive(true);
            assertNotNull(controller.latest());
            controller.latestThumbnail();
            drain("previews");
            assertNotNull(controller.latestThumbnail());
            info.contentMimeTypes = new String[]{"text/plain"};
            assertNull(controller.latest());
            info.contentMimeTypes = new String[]{"image/*"};
            EditorInfo password = editor();
            password.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
            controller.setEditor(password);
            clipboard.setPrimaryClip(note(0xff000033));
            ShadowLooper.idleMainLooper();
            controller.setEditor(info);
            drain("copies");
            assertEquals(2, MixedClips.items(app).size());
            ImageClipboardSettings.setEnabled(app, false);
            ShadowLooper.idleMainLooper();
            clipboard.setPrimaryClip(note(0xff000044));
            ImageClipboardSettings.setEnabled(app, true);
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertEquals(2, MixedClips.items(app).size());
        } finally { controller.destroy(); }
    }

    @Test public void restartingImeRecoversOnlyNewerClipsAndSkipsNonTypingFields() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        ClipboardManager clipboard = app.getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(note(0xff0000cc));
        long floor = ImageClipboardSettings.recoveryFloor(app);
        // Supply the timestamp normally added by Android's clipboard system service.
        android.content.ClipDescription description = clipboard.getPrimaryClipDescription();
        android.content.ClipDescription.class.getMethod("setTimestamp", long.class).invoke(description, floor + 1);
        InputMethodService service = Robolectric.buildService(InputMethodService.class).create().get();
        ImageClipboardController controller = new ImageClipboardController(service);
        try {
            EditorInfo info = editor();
            service.onCreateInputMethodInterface().startInput(new BaseInputConnection(new View(app), true), info);
            controller.setEditor(info);
            controller.setActive(true);
            drain("copies");
            assertNotNull(controller.latest());
            Uri recovered = controller.latest();
            MixedClips.remove(app, recovered);
            controller.destroy();
            controller = new ImageClipboardController(service);
            controller.setEditor(info);
            controller.setActive(true);
            drain("copies");
            assertNull(controller.latest());
            int[] excluded = {InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                    InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS};
            for (int type : excluded) {
                info.inputType = type;
                controller.setEditor(info);
                assertTrue(ImageClipboardSettings.editorBlocked(app));
            }
        } finally { controller.destroy(); }
    }

    @Test public void latestChipTracksTextSensitiveAndScreenshotChronologyAndEndOfPrivateSession() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        InputMethodService service = Robolectric.buildService(InputMethodService.class).create().get();
        ImageClipboardController controller = new ImageClipboardController(service);
        try {
            EditorInfo info = editor();
            service.onCreateInputMethodInterface().startInput(new BaseInputConnection(new View(app), true), info);
            controller.setEditor(info);
            controller.setActive(true);
            ClipboardManager clipboard = app.getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(note(0xff888800));
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertNotNull(controller.latest());
            clipboard.setPrimaryClip(ClipData.newPlainText("test","일반 메모"));
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertNull(controller.latest());
            assertEquals(1, MixedClips.items(app).size());
            Uri screenshot = syntheticCard("일정", "검증용", 0xffcfe2ea);
            assertTrue(MixedClips.importScreenshot(app, screenshot, System.currentTimeMillis() + 100, () -> true));
            assertNotNull(controller.latest());
            ClipData sensitive = ClipData.newPlainText("test", "protected fixture");
            PersistableBundle extra = new PersistableBundle();
            extra.putBoolean("android.content.extra.IS_SENSITIVE", true);
            sensitive.getDescription().setExtras(extra);
            clipboard.setPrimaryClip(sensitive);
            ShadowLooper.idleMainLooper();
            assertNull(controller.latest());
            assertEquals(2, MixedClips.items(app).size());
            info.inputType |= InputType.TYPE_TEXT_VARIATION_PASSWORD;
            controller.setEditor(info);
            controller.setActive(false);
            assertTrue(ImageClipboardSettings.editorBlocked(app));
            clipboard.setPrimaryClip(note(0xffc0ffee));
            ShadowLooper.idleMainLooper();
            controller.finishEditor();
            assertFalse(ImageClipboardSettings.editorBlocked(app));
            drain("copies");
            assertEquals(2, MixedClips.items(app).size());
            clipboard.setPrimaryClip(note(0xff909090));
            ShadowLooper.idleMainLooper();
            drain("copies");
            assertEquals(3, MixedClips.items(app).size());
        } finally { controller.destroy(); }
    }

    @Test public void limitEvictsOldestFileAndClearDeletesAllRemainingImages() throws Exception {
        ImageClipboardSettings.setEnabled(app, true);
        Uri first = null;
        for (int i = 0; i <= MixedClips.LIMIT; i++) {
            String data = note(i | 0xff002200).getItemAt(0).getHtmlText();
            Uri uri = ClipItemImages.sources(app, new ClipData.Item(data), true).iterator().next();
            assertTrue(MixedClips.importScreenshot(app, uri, 1000L + i, () -> true));
            if (i == 0) first = MixedClips.items(app).get(0).uri;
        }
        assertEquals(MixedClips.LIMIT, MixedClips.items(app).size());
        assertFalse(ClipImages.exists(app, first));
        List<MixedClips.Item> previous = MixedClips.items(app);
        MixedClips.clear(app);
        assertTrue(MixedClips.items(app).isEmpty());
        for (MixedClips.Item item : previous) assertFalse(ClipImages.exists(app, item.uri));
    }

    @Test @Config(sdk = 35) public void partialPhotoAccessNeverArmsObserverOrJob() {
        assertArrayEquals(new String[]{"android.permission.READ_MEDIA_IMAGES",
                        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"}, ImageClipboardSettings.photoPermissions());
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
        ImageClipboardSettings.setEnabled(app, true);
        ImageClipboardSettings.setScreenshotsEnabled(app, true);
        assertFalse(ImageClipboardSettings.hasFullPhotoAccess(app));
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertFalse(app.getSharedPreferences("auto_screenshots", 0).contains("since"));
    }

    @Test @Config(sdk = 35) public void screenshotMediaQueryKeepsOnlyNewPublishedScreenshotsAndResetsOnRevocation() throws Exception {
        PhotoProvider media = new PhotoProvider();
        ProviderInfo mediaInfo = new ProviderInfo();
        mediaInfo.authority = "media";
        media.attachInfo(app, mediaInfo);
        photoDatabase = media.db;
        ShadowContentResolver.registerProviderInternal("media", media);
        Shadows.shadowOf(app).grantPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.setEnabled(app, true);
        ImageClipboardSettings.setScreenshotsEnabled(app, true);
        assertEquals(1, app.getSystemService(JobScheduler.class).getAllPendingJobs().size());
        long floor = app.getSharedPreferences("auto_screenshots", 0).getLong("since", -1);
        assertTrue(floor > 0);
        long second = floor / 1000;
        media.add(1, second, floor - 10, "Screenshots","old.png", 0, 0);
        media.add(2, second + 1, floor + 500, "Camera","photo.png", 0, 0);
        media.add(3, second + 1, floor + 500, "Screenshots","pending.png", 1, 0);
        media.add(4, second + 1, floor + 500, "Screenshots","trash.png", 0, 1);
        media.add(5, second, floor + 5, "스크린샷","new.png", 0, 0);
        media.add(6, second + 1, floor + 500, "Pictures","Screenshot_second.png", 0, 0);
        AutoScreenshots.scan(app);
        AutoScreenshots.scan(app);
        assertEquals(Arrays.asList(5L,6L), media.readIds);
        assertEquals(2, MixedClips.items(app).size());
        assertTrue(MixedClips.items(app).get(0).screenshot);
        Shadows.shadowOf(app).denyPermissions("android.permission.READ_MEDIA_IMAGES");
        ImageClipboardSettings.refresh(app);
        assertTrue(app.getSystemService(JobScheduler.class).getAllPendingJobs().isEmpty());
        assertFalse(app.getSharedPreferences("auto_screenshots", 0).contains("since"));
        assertFalse(AutoScreenshots.newSince(floor,second,0));
        assertFalse(AutoScreenshots.newSince(floor,second + 2,floor - 1));
    }

    /** Synthetic MediaStore backed by SQLite; real selection, status, order and file opens. */
    private static final class PhotoProvider extends ContentProvider {
        final java.util.ArrayList<Long> readIds = new java.util.ArrayList<>();
        SQLiteDatabase db;
        @Override public boolean onCreate() {
            db = SQLiteDatabase.create(null);
            db.execSQL("CREATE TABLE image(_id INTEGER, date_added INTEGER, datetaken INTEGER,"
                    + " bucket_display_name TEXT,_display_name TEXT,is_pending INTEGER,is_trashed INTEGER,_size INTEGER)");
            return true;
        }
        void add(int id, long added, long taken, String bucket, String name, int pending, int trashed) {
            db.execSQL("INSERT INTO image VALUES(?,?,?,?,?,?,?,?)",
                    new Object[]{id,added,taken,bucket,name,pending,trashed,100});
        }
        @Override public Cursor query(Uri uri, String[] cols, String sel, String[] args, String order) {
            assertEquals(Media.EXTERNAL_CONTENT_URI, uri);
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
        @Override public int update(Uri u, ContentValues v,String s,String[] a) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri u,String s,String[] a) { throw new UnsupportedOperationException(); }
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

    private static void drain(String name) throws Exception {
        Field worker = MixedClips.class.getDeclaredField(name);
        worker.setAccessible(true);
        ((ExecutorService) worker.get(null)).submit(() -> {}).get(12, TimeUnit.SECONDS);
        ShadowLooper.idleMainLooper();
    }
}
