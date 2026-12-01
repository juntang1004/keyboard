package io.github.juntang1004.ttkeyboard;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** Image-only adaptation of keyboard/source MixedClips (ef84a7c). Never indexes clipboard text. */
final class MixedClips {
    static final int LIMIT = 30;
    static final class Item {
        final Uri uri;
        final long time;
        final boolean screenshot;
        Item(Uri uri, long time, boolean screenshot) {
            this.uri = uri;
            this.time = time;
            this.screenshot = screenshot;
        }
    }
    private static final ExecutorService copies = Executors.newSingleThreadExecutor();
    private static final ExecutorService previews = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Object incoming = new Object();
    private static final ArrayList<Item> history = new ArrayList<>();
    private static final HashSet<Runnable> listeners = new HashSet<>();
    private static final LruCache<Uri, Bitmap> thumbs = new LruCache<Uri, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(Uri key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private static final HashSet<Uri> pending = new HashSet<>();
    private static boolean loaded;
    private static volatile long epoch;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("image_clipboard_index", Context.MODE_PRIVATE);
    }

    static synchronized List<Item> items(Context c) {
        if (!loaded) {
            HashSet<Uri> indexed = new HashSet<>();
            try {
                JSONArray rows = new JSONArray(prefs(c).getString("history", "[]"));
                for (int i = 0; i < rows.length() && history.size() < LIMIT; i++) {
                    JSONArray row = rows.optJSONArray(i);
                    if (row == null) continue;
                    Uri uri = Uri.parse(row.optString(0));
                    if (ClipImages.exists(c, uri) && indexed.add(uri)) {
                        history.add(new Item(uri, row.optLong(1), row.optBoolean(2)));
                    }
                }
            } catch (JSONException ignored) { /* Recover the index without exposing old data. */ }
            ClipImages.prune(c, indexed);
            loaded = true;
        }
        return new ArrayList<>(history);
    }

    private static void save(Context c) {
        JSONArray rows = new JSONArray();
        for (Item item : history) {
            rows.put(new JSONArray().put(item.uri.toString()).put(item.time).put(item.screenshot));
        }
        prefs(c).edit().putString("history", rows.toString()).apply();
    }

    static synchronized void listen(Runnable listener) { listeners.add(listener); }
    static synchronized void unlisten(Runnable listener) { listeners.remove(listener); }

    private static void changed() {
        main.post(() -> {
            List<Runnable> snapshot;
            synchronized (MixedClips.class) { snapshot = new ArrayList<>(listeners); }
            for (Runnable listener : snapshot) listener.run();
        });
    }

    static boolean sensitive(ClipDescription desc) {
        return desc == null || desc.getExtras() != null
                && desc.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false);
    }

    static void observe(Context context, ClipData clip, BooleanSupplier current) {
        observe(context, clip, current, null);
    }

    static void observe(Context context, ClipData clip, BooleanSupplier current,
                        java.util.function.Consumer<Boolean> result) {
        if (clip == null || sensitive(clip.getDescription()) || !current.getAsBoolean()) return;
        Context c = context.getApplicationContext();
        long token = epoch;
        long timestamp = clip.getDescription().getTimestamp();
        long copiedAt = timestamp > 0 ? timestamp : System.currentTimeMillis();
        copies.execute(() -> {
            if (!valid(c, token, current)) return;
            try {
                int count = 0;
                boolean complete = true;
                boolean recorded = false;
                for (int i = 0; i < Math.min(clip.getItemCount(), LIMIT) && count < LIMIT; i++) {
                    if (!valid(c, token, current)) return;
                    for (Uri uri : ClipItemImages.sources(c, clip.getItemAt(i),
                            clip.getDescription().hasMimeType("text/html"))) {
                        if (count++ >= LIMIT) break;
                        if (importImage(c, uri, copiedAt, false, token, current)) recorded = true;
                        else complete = false;
                    }
                }
                if (valid(c, token, current)) {
                    if (complete) {
                        ImageClipboardSettings.observed(c, timestamp);
                        ImageClipboardSettings.primaryImage(c, recorded ? timestamp : 0);
                    }
                    boolean copied = recorded;
                    if (result != null) main.post(() -> result.accept(copied));
                }
            } catch (RuntimeException ignored) { /* Malformed or no longer accessible clipboard. */ }
        });
    }

    private static boolean valid(Context c, long token, BooleanSupplier current) {
        return token == epoch && current.getAsBoolean() && ImageClipboardSettings.enabled(c)
                && !ImageClipboardSettings.editorBlocked(c);
    }

    static boolean importScreenshot(Context c, Uri source, long time, BooleanSupplier current) {
        return importImage(c, source, time, true, epoch, current);
    }

    private static boolean importImage(Context c, Uri source, long time, boolean screenshot,
                                       long token, BooleanSupplier current) {
        // Serialize worker imports so cancellation cannot remove a second import's identical file.
        synchronized (incoming) {
            if (!valid(c, token, current)) return false;
            items(c);
            final Uri uri;
            try { uri = ClipItemImages.copy(c, source); }
            catch (IOException | RuntimeException unavailable) { return false; }
            if (uri == null) return false;
            synchronized (MixedClips.class) {
                int previous = indexOf(uri);
                if (!valid(c, token, current)) {
                    if (previous < 0) ClipImages.remove(c, uri);
                    return false;
                }
                if (previous >= 0) {
                    if (history.get(previous).time > time) return true;
                    history.remove(previous);
                }
                history.add(0, new Item(uri, time, screenshot));
                Collections.sort(history, (a, b) -> Long.compare(b.time, a.time));
                if (history.size() > LIMIT) {
                    Item expired = history.remove(history.size() - 1);
                    thumbs.remove(expired.uri);
                    ClipImages.remove(c, expired.uri);
                }
                save(c);
                changed();
                return true;
            }
        }
    }

    private static int indexOf(Uri uri) {
        for (int i = 0; i < history.size(); i++) if (history.get(i).uri.equals(uri)) return i;
        return -1;
    }

    static synchronized boolean contains(Context c, Uri uri) {
        items(c);
        return uri != null && indexOf(uri) >= 0;
    }

    static synchronized void remove(Context c, Uri uri) {
        items(c);
        int index = indexOf(uri);
        if (index < 0) return;
        epoch++;
        history.remove(index);
        ImageClipboardSettings.observed(c, System.currentTimeMillis());
        save(c);
        thumbs.remove(uri);
        ClipImages.remove(c, uri);
        changed();
    }

    static synchronized void clear(Context c) {
        List<Item> old = items(c);
        epoch++;
        history.clear();
        ImageClipboardSettings.observed(c, System.currentTimeMillis());
        save(c);
        thumbs.evictAll();
        for (Item item : old) ClipImages.remove(c, item.uri);
        changed();
    }

    /** Immediate cache hit or an asynchronous decode with one main-thread change notification. */
    static synchronized Bitmap thumbnail(Context c, Uri uri) {
        if (uri == null || !contains(c, uri)) return null;
        Bitmap hit = thumbs.get(uri);
        if (hit != null || !pending.add(uri)) return hit;
        Context app = c.getApplicationContext();
        previews.execute(() -> {
            Bitmap bitmap;
            try { bitmap = ClipImages.cardPreview(app, uri, 160, 120); }
            catch (RuntimeException unavailable) { bitmap = null; }
            synchronized (MixedClips.class) {
                pending.remove(uri);
                if (bitmap != null && contains(app, uri)) {
                    thumbs.put(uri, bitmap);
                    changed();
                }
            }
        });
        return null;
    }

    private MixedClips() {}
}
