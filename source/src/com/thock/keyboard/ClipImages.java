package com.thock.keyboard;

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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Private store + read-only provider for clipboard images.
 * Files live in noBackupFilesDir/clipimages/&lt;sha256&gt;.&lt;ext&gt; and are served as
 * content://com.thock.keyboard.clipimages/img/&lt;sha256&gt;.&lt;ext&gt;.
 * Provider is not exported; receivers get access only via commitContent URI grants.
 */
public class ClipImages extends ContentProvider {
    public static final String AUTHORITY = "com.thock.keyboard.clipimages";
    static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final String DIR = "clipimages";
    private static final String SEG = "img";
    private static final Pattern NAME = Pattern.compile("^[0-9a-f]{64}\\.(png|jpg|gif|webp)$");
    private static final Object LOCK = new Object();

    // ---------------- provider ----------------

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return fileFor(getContext(), uri) == null ? null : mime(uri); }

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
        if (isOwnPackageAuthority(ctx, auth)) return null;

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
            InputStream in = ctx.getContentResolver().openInputStream(src);
            if (in == null) return null;
            try {
                FileOutputStream out = new FileOutputStream(tmp);
                try {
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
                } finally { out.close(); }
            } finally { try { in.close(); } catch (IOException ignored) {} }
            if (total == 0) return null;

            String ext = sniff(head, headLen);
            if (ext == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;

            String name = hex(md.digest()) + "." + ext;
            File dst = new File(dir, name);
            synchronized (LOCK) {
                if (dst.isFile()) return canonical(name);          // dedup
                if (!tmp.renameTo(dst)) return null;               // atomic in same dir
                keep = true;
            }
            return canonical(name);
        } finally {
            if (!keep) tmp.delete();
        }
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
            default: return null;
        }
    }

    /** Sends the image to the current editor with a temporary read grant. */
    public static boolean paste(InputMethodService ims, Uri uri) {
        if (ims == null) return false;
        File f = fileFor(ims, uri);
        if (f == null || !f.isFile()) return false;
        String m = mime(uri);
        EditorInfo ei = ims.getCurrentInputEditorInfo();
        if (!accepts(ei, m)) return false;
        InputConnection ic = ims.getCurrentInputConnection();
        if (ic == null) return false;
        InputContentInfo info = new InputContentInfo(canonical(f.getName()),
                new ClipDescription("image", new String[]{m}), null);
        try {
            return ic.commitContent(info, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static void remove(Context ctx, Uri uri) {
        File f = fileFor(ctx, uri);
        if (f == null) return;
        synchronized (LOCK) { f.delete(); }
    }

    public static void clear(Context ctx) {
        File dir = dir(ctx);
        if (dir == null) return;
        synchronized (LOCK) {
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) if (f.isFile()) f.delete();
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

    private static boolean isOwnPackageAuthority(Context ctx, String auth) {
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

    static String sniff(byte[] h, int n) {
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
