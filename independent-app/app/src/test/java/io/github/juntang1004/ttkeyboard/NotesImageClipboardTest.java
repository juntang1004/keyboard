package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.ClipData;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Process;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotesImageClipboardTest {
    private static final String NOTES = "com.samsung.android.app.notes";
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void packagedManifestDeclaresTheDorokNotesPackageQuery() throws Exception {
        // The provider is named by the copied HTML, so the APK needs visibility of its owner.
        try (XmlResourceParser manifest = app.getAssets().openXmlResourceParser("AndroidManifest.xml")) {
            boolean inQueries = false;
            for (int next = manifest.next(); next != XmlPullParser.END_DOCUMENT; next = manifest.next()) {
                if (next == XmlPullParser.START_TAG) {
                    if ("queries".equals(manifest.getName())) inQueries = true;
                    if (inQueries && "package".equals(manifest.getName()) && NOTES.equals(
                            manifest.getAttributeValue("http://schemas.android.com/apk/res/android", "name"))) return;
                } else if (next == XmlPullParser.END_TAG && "queries".equals(manifest.getName())) {
                    inQueries = false;
                }
            }
        }
        fail("The packaged manifest is missing the DOROK Samsung Notes package query");
    }

    @Test public void plainTextMimeWithEmbeddedImageRetainsTheImage() throws Exception {
        ClipData html = ImageClipboardTest.note(0xff175491);
        ClipData plain = ClipData.newPlainText("note", html.getItemAt(0).getHtmlText());
        ImageClipboardSettings.setEnabled(app, true);
        try {
            MixedClips.clear(app);
            MixedClips.observe(app, plain);
            ImageClipboardTest.drain(MixedClips.class, "copies");
            List<MixedClips.Item> history = MixedClips.items(app);
            assertEquals(1, history.size());
            assertTrue(history.get(0).image);
            assertTrue(ClipImages.exists(app, history.get(0).uri()));
        } finally {
            ImageClipboardSettings.setEnabled(app, false);
            MixedClips.clear(app);
            ShadowLooper.idleMainLooper();
        }
    }

    @Test public void copiedHtmlWithEmbeddedPublicImageIsStoredWithoutAGalleryPermission() throws Exception {
        // A synthetic public provider owned by Notes. Its authority is deliberately arbitrary.
        ApplicationInfo owner = new ApplicationInfo();
        owner.packageName = NOTES;
        owner.uid = Process.myUid() + 100;
        PackageInfo pkg = new PackageInfo();
        pkg.packageName = NOTES;
        pkg.applicationInfo = owner;
        ProviderInfo provider = new ProviderInfo();
        provider.packageName = NOTES;
        provider.applicationInfo = owner;
        provider.name = NOTES + ".TestImages";
        provider.authority = "synthetic.note.images";
        provider.exported = true;
        pkg.providers = new ProviderInfo[]{provider};
        Shadows.shadowOf(app.getPackageManager()).installPackage(pkg);
        Uri source = Uri.parse("content://" + provider.authority + "/copied/42");
        assertEquals(NOTES, app.getPackageManager().resolveContentProvider(source.getAuthority(), 0).packageName);
        AtomicInteger embeddedUriChecks = new AtomicInteger();
        Context noUriGrants = new ContextWrapper(app) {
            @Override public Context getApplicationContext() { return this; }
            @Override public int checkUriPermission(Uri uri, int pid, int uid, int flags) {
                if (source.equals(uri) && flags == Intent.FLAG_GRANT_READ_URI_PERMISSION) {
                    embeddedUriChecks.incrementAndGet();
                }
                return PackageManager.PERMISSION_DENIED;
            }
        };
        assertFalse(AutoScreenshots.hasPhotoAccess(app));
        Bitmap bitmap = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(0xff417987);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, png));
        bitmap.recycle();
        byte[] bytes = png.toByteArray();
        Shadows.shadowOf(app.getContentResolver()).registerInputStreamSupplier(source, () -> new ByteArrayInputStream(bytes));
        ImageClipboardSettings.setEnabled(app, true);
        try {
            MixedClips.clear(app);
            ClipData note = new ClipData("synthetic note", new String[]{"text/html"},
                    new ClipData.Item("<p><img src='" + source + "'></p>"));
            assertNull(note.getItemAt(0).getUri());
            assertNull(note.getItemAt(0).getHtmlText());
            MixedClips.observe(noUriGrants, note);
            ImageClipboardTest.drain(MixedClips.class, "copies");
            assertTrue("the clipboard worker checked the source through the no-grant context", embeddedUriChecks.get() > 0);
            List<MixedClips.Item> history = MixedClips.items(app);
            assertEquals(1, history.size());
            assertTrue(history.get(0).image);
            assertFalse(history.get(0).screenshot);
            assertEquals(ClipImages.AUTHORITY, history.get(0).uri().getAuthority());
            try (InputStream stored = app.getContentResolver().openInputStream(history.get(0).uri())) {
                assertArrayEquals(bytes, stored.readAllBytes());
            }
        } finally {
            ImageClipboardSettings.setEnabled(app, false);
            MixedClips.clear(app);
            ShadowLooper.idleMainLooper();
        }
    }
}
