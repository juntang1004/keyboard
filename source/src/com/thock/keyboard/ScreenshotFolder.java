package com.thock.keyboard;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.util.Log;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns the read grant and polls direct children of the selected SAF folder. */
public final class ScreenshotFolder extends Activity {
    private static final int PICK_FOLDER = 1;
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final long SCAN_INTERVAL_MS = 2500L;
    private static final long LOOKBACK_MS = 120000L;
    private static final String[] DOCUMENT_COLUMNS = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_SIZE, Document.COLUMN_DISPLAY_NAME
    };
    private static final Executor SCANNER = Executors.newSingleThreadExecutor();
    private static final Object SCAN_STATE = new Object();
    private static final AtomicBoolean SCANNING = new AtomicBoolean();
    private static volatile long nextScan;
    private static long revision;
    private static Runnable selectionChanged;

    static void choose(Activity settings, Runnable refresh) {
        if (selectionChanged != null) return;
        selectionChanged = refresh;
        try {
            settings.startActivity(new Intent(settings, ScreenshotFolder.class));
        } catch (RuntimeException e) {
            selectionChanged = null;
            Toast.makeText(settings, "폴더 선택 화면을 열 수 없어요", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(READ | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        String current = prefs(this).getString("tree", null);
        if (current != null) picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse(current));
        try {
            startActivityForResult(picker, PICK_FOLDER);
        } catch (RuntimeException e) {
            failSelection();
            finish();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_FOLDER) return;
        Runnable refresh = selectionChanged;
        selectionChanged = null;
        boolean changed = false;
        if (resultCode == RESULT_OK) {
            Uri tree = data == null ? null : data.getData();
            if (tree == null || !"content".equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree)
                    || (data.getFlags() & READ) == 0) {
                failSelection();
            } else {
                try {
                    connect(this, tree);
                    changed = true;
                } catch (RuntimeException e) {
                    failSelection();
                }
            }
        }
        finish();
        if (changed && refresh != null) refresh.run();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) selectionChanged = null;
        super.onDestroy();
    }

    private void failSelection() {
        Toast.makeText(this, "폴더 읽기 권한을 저장할 수 없어요", Toast.LENGTH_SHORT).show();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("screenshot_folder", Context.MODE_PRIVATE);
    }

    static String getFolderLabel(Context context) {
        String selected = prefs(context).getString("tree", null);
        if (selected == null) return null;
        String id = DocumentsContract.getTreeDocumentId(Uri.parse(selected));
        String name = id.substring(Math.max(id.lastIndexOf('/'), id.indexOf(':')) + 1);
        return name.isEmpty() ? id : name;
    }

    private static void connect(Context context, Uri tree) {
        ContentResolver resolver = context.getContentResolver();
        resolver.takePersistableUriPermission(tree, READ);
        SharedPreferences settings = prefs(context);
        String previous;
        synchronized (SCAN_STATE) {
            previous = settings.getString("tree", null);
            if (tree.toString().equals(previous)) return;
            resetWindow(settings.edit().putString("tree", tree.toString()));
        }
        release(resolver, previous);
    }

    static void disconnect(Context context) {
        SharedPreferences settings = prefs(context);
        String previous;
        synchronized (SCAN_STATE) {
            previous = settings.getString("tree", null);
            resetWindow(settings.edit().remove("tree"));
        }
        release(context.getContentResolver(), previous);
    }

    private static void release(ContentResolver resolver, String previous) {
        if (previous == null) return;
        try {
            resolver.releasePersistableUriPermission(Uri.parse(previous), READ);
        } catch (SecurityException ignored) {
            // It may already have been revoked in system settings.
        }
    }

    static void resetScanWindow(Context context) {
        SharedPreferences settings = prefs(context);
        synchronized (SCAN_STATE) {
            resetWindow(settings.edit());
        }
    }

    private static void resetWindow(SharedPreferences.Editor editor) {
        editor.putLong("since", System.currentTimeMillis()).remove("scanned").remove("seen").apply();
        revision++;
        nextScan = 0;
    }

    /** Called by the IME while visible. Provider queries and image imports stay off its thread. */
    public static void scan(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (now < nextScan || !SCANNING.compareAndSet(false, true)) return;
        nextScan = now + SCAN_INTERVAL_MS;
        Context app = context.getApplicationContext();
        SCANNER.execute(() -> {
            try {
                scanSelectedFolder(app);
            } catch (RuntimeException e) {
                Log.w("ThockClip", "Screenshot folder unavailable");
            } finally {
                SCANNING.set(false);
            }
        });
    }

    private static void scanSelectedFolder(Context app) {
        if (!new Prefs(app).getClipboard()) return;
        SharedPreferences settings = prefs(app);
        long started = System.currentTimeMillis();
        String selected;
        long since;
        long lowerBound;
        long token;
        Set<String> seen;
        synchronized (SCAN_STATE) {
            selected = settings.getString("tree", null);
            if (selected == null) return;
            since = settings.getLong("since", started);
            long previousScan = settings.getLong("scanned", since);
            lowerBound = Math.max(since, Math.min(previousScan, started) - LOOKBACK_MS);
            token = revision;
            seen = settings.getStringSet("seen", Collections.emptySet());
        }

        Uri tree = Uri.parse(selected);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        ArrayList<Photo> photos = new ArrayList<>();
        try (Cursor c = app.getContentResolver().query(children, DOCUMENT_COLUMNS, null, null, null)) {
            if (c == null) return;
            Bundle extras = c.getExtras();
            if (extras != null && extras.getBoolean(DocumentsContract.EXTRA_LOADING)) return;
            while (c.moveToNext()) {
                long timestamp = c.getLong(2);
                if (timestamp < lowerBound || (!c.isNull(3) && c.getLong(3) == 0)) continue;
                String id = c.getString(0);
                if (id == null || !isImage(c.getString(1), c.getString(4))) continue;
                photos.add(new Photo(id, timestamp));
            }
        }
        photos.sort(Comparator.comparingLong(p -> p.timestamp));

        long retainSince = Math.max(since, started - LOOKBACK_MS);
        Set<String> nextSeen = new HashSet<>();
        for (Photo photo : photos) {
            // A timestamp is not unique, including across consecutive provider queries.
            String key = photo.timestamp + ":" + photo.id;
            if (!seen.contains(key)) {
                synchronized (SCAN_STATE) { if (token != revision) return; }
                if (!new Prefs(app).getClipboard()) return;
                Uri source = DocumentsContract.buildDocumentUriUsingTree(tree, photo.id);
                if (!MixedClips.importScreenshot(app, source, photo.timestamp)) continue;
            }
            if (photo.timestamp >= retainSince) nextSeen.add(key);
        }
        synchronized (SCAN_STATE) {
            if (token != revision) return;
            settings.edit().putLong("scanned", started).putStringSet("seen", nextSeen).apply();
        }
    }

    private static boolean isImage(String mime, String name) {
        if (mime != null && mime.startsWith("image/")) return true;
        if (mime != null && !"application/octet-stream".equals(mime)) return false;
        if (name == null || name.lastIndexOf('.') < 0) return false;
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String inferredMime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return inferredMime != null && inferredMime.startsWith("image/");
    }

    private static final class Photo {
        final String id;
        final long timestamp;

        Photo(String id, long timestamp) {
            this.id = id;
            this.timestamp = timestamp;
        }
    }
}
