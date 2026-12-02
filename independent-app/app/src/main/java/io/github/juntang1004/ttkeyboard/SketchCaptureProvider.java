package io.github.juntang1004.ttkeyboard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.regex.Pattern;

/** Grants the camera access to one temporary output file. */
public final class SketchCaptureProvider extends ContentProvider {
    private static final Pattern NAME = Pattern.compile("capture-[0-9]+\\.jpg");

    static Uri create(Context context) throws IOException {
        File directory = new File(context.getCacheDir(), "sketch-captures");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Missing capture directory");
        File photo = File.createTempFile("capture-", ".jpg", directory);
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".sketchcapture")
                .appendPath(photo.getName()).build();
    }

    static void discard(Context context, Uri uri) {
        File photo = file(context, uri);
        if (photo == null) return;
        context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        photo.delete();
    }

    private static File file(Context context, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())
                || !(context.getPackageName() + ".sketchcapture").equals(uri.getAuthority())
                || uri.getQuery() != null || uri.getFragment() != null || uri.getPathSegments().size() != 1) return null;
        String name = uri.getLastPathSegment();
        if (!NAME.matcher(name).matches() || !("/" + name).equals(uri.getEncodedPath())) return null;
        return new File(new File(context.getCacheDir(), "sketch-captures"), name);
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) {
        File photo = file(getContext(), uri);
        return photo != null && photo.isFile() ? "image/jpeg" : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File photo = file(getContext(), uri);
        if (photo == null || !photo.isFile()) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(photo, ParcelFileDescriptor.parseMode(mode));
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File photo = file(getContext(), uri);
        if (photo == null || !photo.isFile()) return null;
        String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(photo.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(photo.length());
            else row.add(null);
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
