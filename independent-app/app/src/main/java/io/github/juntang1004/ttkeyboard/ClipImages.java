package io.github.juntang1004.ttkeyboard;

// Ported from the user-authored DOROK 4.3.1 keyboard/source ClipImages.java (a08f1aa; unchanged since ef84a7c).
// Target additions kept from 0.4: exists/prune, URI-grant revoke, private-editor paste guard, preview fallback.

import android.content.ClipDescription;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.HashMap;
import java.util.regex.Pattern;

/**
 * Private store + read-only provider for clipboard images.
 * Files live in noBackupFilesDir/clipimages/&lt;sha256&gt;.&lt;ext&gt; and are served as
 * content://io.github.juntang1004.ttkeyboard.clipimages/img/&lt;sha256&gt;.&lt;ext&gt;.
 * The provider is not exported. Android grants read access through the clipboard or commitContent.
 */
public class ClipImages extends ContentProvider {
    public static final String AUTHORITY = "io.github.juntang1004.ttkeyboard.clipimages";
    private static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final String DIR = "clipimages";
    private static final String SEG = "img";
    private static final Pattern NAME = Pattern.compile("^[0-9a-f]{64}\\.(png|jpg|gif|webp|heif|avif|bmp)$");
    private static final Object LOCK = new Object();
    private static final HashMap<String, Integer> pendingSketches = new HashMap<>();

    // ---------------- provider ----------------

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return exists(getContext(), uri) ? mime(uri) : null; }

    @Override public String[] getStreamTypes(Uri uri, String filter) {
        String m = getType(uri);
        if (m == null) return null;
        return (filter == null || ClipDescription.compareMimeTypes(m, filter)) ? new String[]{m} : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode == null || !"r".equals(mode)) throw new FileNotFoundException("read-only");
        File f = fileFor(getContext(), uri);
        if (f == null || !f.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String sel, String[] selArgs, String sort) {
        File f = fileFor(getContext(), uri);
        if (f == null || !f.isFile()) return null;
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        int n = 0;
        for (String c : cols) if (OpenableColumns.DISPLAY_NAME.equals(c) || OpenableColumns.SIZE.equals(c)) n++;
        String[] outCols = new String[n];
        Object[] row = new Object[n];
        int i = 0;
        for (String c : cols) {
            if (OpenableColumns.DISPLAY_NAME.equals(c)) { outCols[i] = c; row[i++] = f.getName(); }
            else if (OpenableColumns.SIZE.equals(c)) { outCols[i] = c; row[i++] = f.length(); }
        }
        MatrixCursor mc = new MatrixCursor(outCols, 1);
        mc.addRow(row);
        return mc;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }

    // ---------------- static API ----------------

    /**
     * Copies an image into private storage. Returns our content URI, or null if the source is
     * invalid / not a supported image / larger than 16MB. Thread-safe; identical content dedups.
     */
    public static Uri importImage(Context ctx, Uri src) throws IOException {
        if (ctx == null || src == null) return null;
        if (!ContentResolver.SCHEME_CONTENT.equals(src.getScheme())) return null;
        String auth = src.getAuthority();
        if (auth == null) return null;
        if (AUTHORITY.equals(auth)) {
            File f = fileFor(ctx, src);
            return (f != null && f.isFile()) ? canonical(f.getName()) : null;
        }
        String provider = ClipItemImages.providerName(src);
        if (provider == null || isOwnPackageAuthority(ctx, provider)) return null;
        ContentResolver resolver = ctx.getContentResolver();
        try (InputStream in = resolver.openInputStream(src)) {
            Uri result = storeStream(ctx, in);
            if (result != null) return result;
        } catch (FileNotFoundException | UnsupportedOperationException ignored) {
            // Some note providers expose their image only as a typed stream.
        }
        String[] types = resolver.getStreamTypes(src, "image/*");
        if (types == null || types.length == 0) types = new String[]{"image/*"};
        for (int i = 0; i < Math.min(types.length, 16); i++) {
            String type = types[i];
            if (type == null || !type.startsWith("image/")) continue;
            try (android.content.res.AssetFileDescriptor fd = resolver.openTypedAssetFileDescriptor(src, type, null)) {
                if (fd == null) continue;
                try (InputStream in = fd.createInputStream()) {
                    Uri result = storeStream(ctx, in);
                    if (result != null) return result;
                }
            } catch (FileNotFoundException ignored) {}
        }
        return null;
    }

    static Uri storeStream(Context ctx, InputStream in) throws IOException {
        return storeStream(ctx, in, false);
    }

    static Uri storeSketch(Context ctx, Bitmap bitmap) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)) return null;
        return storeStream(ctx, new ByteArrayInputStream(png.toByteArray()), true);
    }

    private static Uri storeStream(Context ctx, InputStream in, boolean sketch) throws IOException {
        if (in == null) return null;
        File dir = dir(ctx);
        if (dir == null) return null;
        File tmp = File.createTempFile("imp", ".tmp", dir);
        boolean keep = false;
        try {
            MessageDigest md;
            try { md = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException e) { throw new IOException(e); }
            byte[] head = new byte[16];
            int headLen = 0;
            long total = 0;
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int r;
                while ((r = in.read(buf)) != -1) {
                    total += r;
                    if (total > MAX_BYTES) return null;
                    if (headLen < head.length) {
                        int k = Math.min(r, head.length - headLen);
                        System.arraycopy(buf, 0, head, headLen, k);
                        headLen += k;
                    }
                    md.update(buf, 0, r);
                    out.write(buf, 0, r);
                }
                out.getFD().sync();
            }
            if (total == 0) return null;

            String ext = sniff(head, headLen);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.FileInputStream image = new java.io.FileInputStream(tmp)) {
                BitmapFactory.decodeStream(image, null, o);
            }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            if (ext == null) {
                if ("image/heif".equals(o.outMimeType) || "image/heic".equals(o.outMimeType)) ext = "heif";
                else if ("image/avif".equals(o.outMimeType)) ext = "avif";
                else if ("image/bmp".equals(o.outMimeType) || "image/x-ms-bmp".equals(o.outMimeType)) ext = "bmp";
                else return null;
            }

            String name = hex(md.digest()) + "." + ext;
            File dst = new File(dir, name);
            synchronized (LOCK) {
                if (!dst.isFile()) {
                    if (!tmp.renameTo(dst)) return null;           // atomic in same dir
                    keep = true;
                }
                if (sketch) pendingSketches.merge(name, 1, Integer::sum);
            }
            return canonical(name);
        } finally {
            if (!keep) tmp.delete();
        }
    }

    /** Decode the visible portion at card resolution, including for very tall screenshots. */
    static Bitmap cardPreview(Context ctx, Uri uri, int width, int height) {
        File f = fileFor(ctx, uri);
        if (f == null || width <= 0 || height <= 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        // Normal images need only a small sampled decode. Reserve the region decoder
        // for a panorama or a long scrolling screenshot needing a readable center crop.
        if (Math.max(bounds.outWidth, bounds.outHeight) <= 4L * Math.min(bounds.outWidth, bounds.outHeight)) {
            return thumbnail(ctx, uri, 2 * Math.max(width, height));
        }
        android.graphics.BitmapRegionDecoder decoder = null;
        try {
            decoder = android.graphics.BitmapRegionDecoder.newInstance(f.getPath(), false);
            int w = decoder.getWidth(), h = decoder.getHeight();
            int cropW = Math.max(1, (int) Math.min(w, (long) h * width / height));
            int cropH = Math.max(1, (int) Math.min(h, (long) w * height / width));
            int x = (w - cropW) / 2, y = (h - cropH) / 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (cropW / (2 * options.inSampleSize) >= width && cropH / (2 * options.inSampleSize) >= height)
                options.inSampleSize *= 2;
            Bitmap region = decoder.decodeRegion(new android.graphics.Rect(x, y, x + cropW, y + cropH), options);
            if (region != null) {
                Bitmap preview = region;
                if (region.getWidth() > width && region.getHeight() > height) {
                    preview = Bitmap.createScaledBitmap(region, width, height, true);
                    if (preview != region) region.recycle();
                }
                if (hasVisiblePixels(preview)) return preview;
                preview.recycle();
            }
        } catch (IOException | RuntimeException ignored) {
            // Some device decoders support a full image but not region decoding.
        } catch (OutOfMemoryError ignored) { return null; }
        finally { if (decoder != null) decoder.recycle(); }
        // Some decoders report success with an empty region. A bounded full decode can
        // recover its central pixels without allocating a scrolling screenshot at full size.
        BitmapFactory.Options fallback = new BitmapFactory.Options();
        fallback.inSampleSize = 1;
        while ((long) Math.max(1, bounds.outWidth / fallback.inSampleSize)
                * Math.max(1, bounds.outHeight / fallback.inSampleSize) > 1024 * 1024) {
            fallback.inSampleSize *= 2;
        }
        try {
            Bitmap whole = BitmapFactory.decodeFile(f.getPath(), fallback);
            if (whole == null) return null;
            int w = whole.getWidth(), h = whole.getHeight();
            int cropW = Math.max(1, (int) Math.min(w, (long) h * width / height));
            int cropH = Math.max(1, (int) Math.min(h, (long) w * height / width));
            Bitmap cropped = Bitmap.createBitmap(whole, (w - cropW) / 2, (h - cropH) / 2, cropW, cropH);
            if (cropped != whole) whole.recycle();
            if (cropW <= width || cropH <= height) return cropped;
            Bitmap scaled = Bitmap.createScaledBitmap(cropped, width, height, true);
            if (scaled != cropped) cropped.recycle();
            return scaled;
        } catch (RuntimeException | OutOfMemoryError unavailable) { return null; }
    }

    private static boolean hasVisiblePixels(Bitmap bitmap) {
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        if (!bitmap.hasAlpha() || (bitmap.getPixel(w / 2, h / 2) >>> 24) != 0) return true;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1);
            for (int color : row) if ((color >>> 24) != 0) return true;
        }
        return false;
    }

    /** Downsampled thumbnail whose longer side is at most maxPx; null on failure. */
    public static Bitmap thumbnail(Context ctx, Uri uri, int maxPx) {
        if (maxPx <= 0) return null;
        File f = fileFor(ctx, uri);
        if (f == null || !f.isFile()) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) return null;
            int s = 1;
            while (Math.max(w, h) / (s * 2) >= maxPx) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
            if (b == null) return null;
            int bw = b.getWidth(), bh = b.getHeight(), m = Math.max(bw, bh);
            if (m <= maxPx) return b;
            float k = maxPx / (float) m;
            Bitmap sc = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(bw * k)), Math.max(1, Math.round(bh * k)), true);
            if (sc != b) b.recycle();
            return sc;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /** True if the editor declares it accepts content of this MIME type via commitContent. */
    public static boolean accepts(EditorInfo ei, String mime) {
        if (ei == null || mime == null) return false;
        String[] types = ei.contentMimeTypes;
        if (types == null) return false;
        for (String t : types) if (t != null && ClipDescription.compareMimeTypes(mime, t)) return true;
        return false;
    }

    /** MIME from a validated URI of ours (derived from the sniffed extension); null otherwise. */
    public static String mime(Uri uri) {
        String name = nameOf(uri);
        if (name == null) return null;
        String ext = name.substring(name.lastIndexOf('.') + 1);
        switch (ext) {
            case "png": return "image/png";
            case "jpg": return "image/jpeg";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "heif": return "image/heif";
            case "avif": return "image/avif";
            case "bmp": return "image/bmp";
            default: return null;
        }
    }

    /** Sends the image to the current editor with a temporary read grant. */
    public static boolean paste(InputMethodService ims, Uri uri) {
        if (ims == null) return false;
        return paste(ims, uri, ims.getCurrentInputEditorInfo(), ims.getCurrentInputConnection());
    }

    static boolean paste(Context context, Uri uri, EditorInfo editor, InputConnection connection) {
        String m = mime(uri);
        if (!accepts(editor, m) || connection == null || EditorPolicy.privateField(editor.inputType, editor.imeOptions)) return false;
        File f = fileFor(context, uri);
        if (f == null || !f.isFile()) return false;
        InputContentInfo info = new InputContentInfo(canonical(f.getName()),
                new ClipDescription("image", new String[]{m}), null);
        try {
            return connection.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static boolean exists(Context context, Uri uri) {
        File file = fileFor(context, uri);
        return file != null && file.isFile();
    }

    static void remove(Context context, Uri uri) {
        File file = fileFor(context, uri);
        if (file == null) return;
        synchronized (LOCK) {
            if (pendingSketches.containsKey(file.getName()) || isPublishedSketch(context, uri)) return;
            context.revokeUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            file.delete();
        }
    }

    static void clear(Context ctx) {
        File dir = dir(ctx);
        if (dir == null) return;
        synchronized (LOCK) {
            File[] fs = dir.listFiles();
            String published = publishedSketch(ctx);
            if (fs != null) for (File f : fs) {
                String name = f.getName();
                if (NAME.matcher(name).matches() && !pendingSketches.containsKey(name) && !name.equals(published)) {
                    ctx.revokeUriPermission(canonical(name), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    f.delete();
                }
            }
        }
    }

    private static String publishedSketch(Context c) {
        return c.getSharedPreferences("sketch_clipboard", Context.MODE_PRIVATE).getString("image", null);
    }

    static boolean isPublishedSketch(Context c, Uri uri) {
        String name = nameOf(uri);
        return name != null && name.equals(publishedSketch(c));
    }

    /** Keep the clipboard's PNG readable independently of history removal or eviction. */
    static Uri finishSketch(Context c, Uri uri, boolean published) {
        synchronized (LOCK) {
            String name = nameOf(uri);
            pendingSketches.computeIfPresent(name, (key, count) -> count == 1 ? null : count - 1);
            if (!published) return uri;
            String previous = publishedSketch(c);
            c.getSharedPreferences("sketch_clipboard", Context.MODE_PRIVATE)
                    .edit().putString("image", name).apply();
            return previous == null ? null : canonical(previous);
        }
    }

    /** A process may die after creating a file but before publishing its index. */
    static void prune(Context context, java.util.Set<Uri> indexed) {
        File directory = dir(context);
        if (directory == null) return;
        synchronized (LOCK) {
            File[] files = directory.listFiles();
            if (files == null) return;
            for (File file : files) {
                String name = file.getName();
                if (name.endsWith(".tmp")) file.delete();
                else if (NAME.matcher(name).matches() && !indexed.contains(canonical(name))) {
                    remove(context, canonical(name));
                }
            }
        }
    }

    // ---------------- helpers ----------------

    private static Uri canonical(String name) {
        return new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(AUTHORITY)
                .appendPath(SEG).appendPath(name).build();
    }

    /** Valid file name from one of our URIs, or null. */
    private static String nameOf(Uri uri) {
        if (uri == null) return null;
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        if (!AUTHORITY.equals(uri.getAuthority())) return null;
        if (uri.getQuery() != null || uri.getFragment() != null) return null;
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2 || !SEG.equals(segs.get(0))) return null;
        String n = segs.get(1);
        if (n == null || !NAME.matcher(n).matches()) return null;
        // reject encoded tricks: raw path must equal the canonical form
        if (!("/" + SEG + "/" + n).equals(uri.getEncodedPath())) return null;
        return n;
    }

    private static File fileFor(Context ctx, Uri uri) {
        String n = nameOf(uri);
        if (n == null || ctx == null) return null;
        File dir = dir(ctx);
        if (dir == null) return null;
        File f = new File(dir, n);
        try {
            if (!dir.getCanonicalPath().equals(f.getCanonicalFile().getParent())) return null;
        } catch (IOException e) { return null; }
        return f;
    }

    private static File dir(Context ctx) {
        if (ctx == null) return null;
        File d = new File(ctx.getNoBackupFilesDir(), DIR);
        if (!d.isDirectory() && !d.mkdirs() && !d.isDirectory()) return null;
        return d;
    }

    static boolean isOwnPackageAuthority(Context ctx, String auth) {
        try {
            for (String a : auth.split(";")) {
                ProviderInfo pi = ctx.getPackageManager().resolveContentProvider(a, PackageManager.MATCH_DISABLED_COMPONENTS);
                if (pi != null && ctx.getPackageName().equals(pi.packageName)) return true;
            }
        } catch (RuntimeException e) {
            return true; // fail closed
        }
        return false;
    }

    private static String sniff(byte[] h, int n) {
        if (n >= 8 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) return "png";
        if (n >= 3 && (h[0] & 0xff) == 0xFF && (h[1] & 0xff) == 0xD8 && (h[2] & 0xff) == 0xFF) return "jpg";
        if (n >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8'
                && (h[4] == '7' || h[4] == '9') && h[5] == 'a') return "gif";
        if (n >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        return null;
    }

    private static String hex(byte[] b) {
        char[] d = "0123456789abcdef".toCharArray();
        char[] out = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) { out[2 * i] = d[(b[i] >> 4) & 15]; out[2 * i + 1] = d[b[i] & 15]; }
        return new String(out);
    }
}
