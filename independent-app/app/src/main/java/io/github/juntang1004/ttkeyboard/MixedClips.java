package io.github.juntang1004.ttkeyboard;

// Ported verbatim from the user-authored DOROK 4.3.1 keyboard/source MixedClips.java (a08f1aa).
// Adapters only: Prefs.getClipboard() -> ImageClipboardSettings.collecting(), Ext.clipHistoryChanged ->
// listeners, base-app ClipHistory text migration -> 0.4 image index migration, crash-left file prune,
// and the 0.4 private-editor gate (BooleanSupplier current).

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** The clipboard index contains text or private image handles, ordered by copy time. */
final class MixedClips {
    static final String SKETCH_LABEL = "스케치";
    static final class Item {
        final String value;
        final boolean image;
        final long time;
        final boolean screenshot;
        Item(String value, boolean image, long time) {
            this(value, image, time, false);
        }
        Item(String value, boolean image, long time, boolean screenshot) {
            this.screenshot = screenshot;
            this.value = value;
            this.image = image;
            this.time = time;
        }
        Uri uri() { return Uri.parse(value); }
    }

    static final int LIMIT = 30;
    private static final ExecutorService copies = Executors.newSingleThreadExecutor();
    private static final ExecutorService previews = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private static final ArrayList<Item> history = new ArrayList<>();
    private static final HashMap<String, List<Preview>> requests = new HashMap<>();
    private static final java.util.HashSet<Long> inFlight = new java.util.HashSet<>();
    private static final HashSet<Runnable> listeners = new HashSet<>();
    private static boolean loaded;
    private static long observed, epoch;
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("mixed_clips", Context.MODE_PRIVATE);
    }

    static synchronized List<Item> items(Context c) {
        if (!loaded) {
            SharedPreferences p = prefs(c);
            String index = p.getString("history", null);
            if (index == null) {
                // 0.4 kept images only: [uri, time, screenshot]. Stored copies keep their files.
                String legacy = c.getSharedPreferences("image_clipboard_index", Context.MODE_PRIVATE)
                        .getString("history", null);
                if (legacy != null) {
                    try {
                        JSONArray rows = new JSONArray(legacy);
                        for (int i = 0; i < rows.length() && history.size() < LIMIT; i++) {
                            JSONArray r = rows.optJSONArray(i);
                            if (r == null) continue;
                            Uri uri = Uri.parse(r.optString(0));
                            if (ClipImages.exists(c, uri) && !containsValue(uri.toString()))
                                history.add(new Item(uri.toString(), true, r.optLong(1), r.optBoolean(2)));
                        }
                    } catch (org.json.JSONException e) { android.util.Log.w("TTClip", "Invalid 0.4 image index"); }
                    Collections.sort(history, (a, b) -> Long.compare(b.time, a.time));
                }
                p.edit().putLong("observed", ImageClipboardSettings.legacyObserved(c)).apply();
                save(c);
            } else {
                try {
                    JSONArray rows = new JSONArray(index);
                    for (int i = 0; i < rows.length() && history.size() < LIMIT; i++) {
                        JSONArray r = rows.getJSONArray(i);
                        history.add(new Item(r.getString(0), r.getBoolean(1), r.getLong(2), r.optBoolean(3)));
                    }
                } catch (org.json.JSONException e) { android.util.Log.w("TTClip", "Invalid clipboard index"); }
            }
            observed = p.getLong("observed", 0);
            HashSet<Uri> indexed = new HashSet<>();
            for (Item e : history) if (e.image) indexed.add(e.uri());
            // A process may die after writing a copy but before saving the index.
            ClipImages.prune(c, indexed);
            loaded = true;
        }
        return new ArrayList<>(history);
    }

    private static boolean containsValue(String value) {
        for (Item e : history) if (e.value.equals(value)) return true;
        return false;
    }

    private static void save(Context c) {
        JSONArray rows = new JSONArray();
        for (Item e : history) rows.put(new JSONArray().put(e.value).put(e.image).put(e.time).put(e.screenshot));
        prefs(c).edit().putString("history", rows.toString()).apply();
    }

    static synchronized void listen(Runnable listener) { listeners.add(listener); }
    static synchronized void unlisten(Runnable listener) { listeners.remove(listener); }

    /** Replaces Ext.clipHistoryChanged in the original single-service build. */
    private static void clipHistoryChanged() {
        List<Runnable> snapshot;
        synchronized (MixedClips.class) { snapshot = new ArrayList<>(listeners); }
        for (Runnable listener : snapshot) listener.run();
    }

    private static synchronized void remember(Context c, Item next) {
        items(c);
        for (int i = history.size() - 1; i >= 0; i--) {
            Item old = history.get(i);
            if (old.image == next.image && old.value.equals(next.value)) {
                if (old.time >= next.time) return;
                history.remove(i);
            }
        }
        history.add(next);
        Collections.sort(history, (a, b) -> Long.compare(b.time, a.time));
        while (history.size() > LIMIT) {
            Item expired = history.remove(history.size() - 1);
            if (expired.image) ClipImages.remove(c, expired.uri());
        }
        save(c);
        main.post(MixedClips::clipHistoryChanged);
    }

    static synchronized void observe(Context context, ClipData data) {
        observe(context, data, () -> true);
    }

    /** current: false once the editor became private (0.4 sensitive-field rule). */
    static synchronized void observe(Context context, ClipData data, BooleanSupplier current) {
        observe(context, data, current, true);
    }

    static synchronized void observe(Context context, ClipData data, BooleanSupplier current, boolean allowText) {
        if (data == null || data.getItemCount() == 0) return;
        Context c = context.getApplicationContext();
        items(c);
        ClipDescription d = data.getDescription();
        // The export records its own history, even when focus changes before this listener runs.
        if (data.getItemCount() == 1 && SKETCH_LABEL.equals(d.getLabel())
                && ClipImages.isPublishedSketch(c, data.getItemAt(0).getUri())) return;
        long t = d.getTimestamp();
        if (d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
        if (!ImageClipboardSettings.collecting(c) || !current.getAsBoolean()
                || (t > 0 && (t == observed || !inFlight.add(t)))) return;
        long time = t > 0 ? t : System.currentTimeMillis();
        long token = epoch;
        copies.execute(() -> {
            boolean done = true;
            boolean recorded = false;
            try {
                for (int i = 0; i < data.getItemCount(); i++) {
                    ClipData.Item item = data.getItemAt(i);
                    java.util.Set<Uri> sources = ClipItemImages.sources(c, item, d.hasMimeType("text/html"));
                    boolean copied = false;
                    for (Uri source : sources) {
                        if (importImage(c, source, time, token, false, current)) {
                            copied = true;
                            recorded = true;
                        } else {
                            done = false;
                        }
                    }
                    CharSequence text = allowText ? item.getText() : null;
                    if (!copied && text != null && text.length() > 0 && text.length() <= 100000) {
                        String plain = text.toString();
                        if (!plain.equals("￼")) synchronized (MixedClips.class) {
                            if (token == epoch && ImageClipboardSettings.collecting(c) && current.getAsBoolean()) {
                                remember(c, new Item(plain, false, time));
                                recorded = true;
                            }
                        }
                    }
                }
            } catch (RuntimeException ex) {
                done = false;
                android.util.Log.w("TTClip", "Unsupported clipboard item");
            } finally {
                synchronized (MixedClips.class) {
                    inFlight.remove(t);
                    if (t > 0 && done && recorded && token == epoch) {
                        observed = t;
                        prefs(c).edit().putLong("observed", t).apply();
                    }
                }
            }
        });
    }

    static synchronized long beginSketch(Context c) {
        items(c); // Load and prune old files before the export writes its new image.
        return ImageClipboardSettings.collecting(c) ? epoch : -1;
    }

    static synchronized void finishSketch(Context c, Uri uri, boolean published, long token) {
        if (token == epoch && ImageClipboardSettings.collecting(c))
            remember(c, new Item(uri.toString(), true, System.currentTimeMillis()));
        Uri previous = ClipImages.finishSketch(c, uri, published);
        if (previous != null && !contains(c, previous)) ClipImages.remove(c, previous);
    }

    /** Imports an image from the shared screenshot index. */
    static boolean importScreenshot(Context context, Uri source, long timestamp,
                                    java.util.function.BooleanSupplier current) {
        long token;
        synchronized (MixedClips.class) {
            items(context); // This may be the first operation after the screenshot job starts the process.
            token = epoch;
        }
        return importImage(context.getApplicationContext(), source, timestamp, token, true, current);
    }

    private static boolean importImage(Context c, Uri source, long time, long token, boolean screenshot,
                                       java.util.function.BooleanSupplier current) {
        if (!ImageClipboardSettings.collecting(c)) return false;
        try {
            Uri uri = ClipItemImages.copy(c, source);
            if (uri == null) return false;
            synchronized (MixedClips.class) {
                if (token == epoch && current.getAsBoolean() && ImageClipboardSettings.collecting(c)) {
                    remember(c, new Item(uri.toString(), true, time, screenshot));
                    return true;
                }
                if (!contains(c, uri)) ClipImages.remove(c, uri);
            }
        } catch (SecurityException denied) {
            android.util.Log.w("TTClip", "Android denied clipboard image read");
        } catch (Exception unavailable) {
            android.util.Log.w("TTClip", "Clipboard image stream unavailable");
        }
        return false;
    }

    static synchronized boolean contains(Context c, Uri uri) {
        for (Item e : items(c)) if (e.image && e.value.equals(uri.toString())) return true;
        return false;
    }

    static synchronized void remove(Context c, Item item) {
        if (!history.remove(item)) return;
        save(c);
        if (item.image) {
            for (String key : thumbs.snapshot().keySet()) if (key.startsWith(item.value + "/")) thumbs.remove(key);
            ClipImages.remove(c, item.uri());
        }
        main.post(MixedClips::clipHistoryChanged);
    }

    static synchronized void clear(Context c) {
        items(c);
        epoch++;
        history.clear();
        save(c);
        thumbs.evictAll();
        ClipImages.clear(c);
        main.post(MixedClips::clipHistoryChanged);
    }

    interface Preview { void ready(Bitmap bitmap); }
    static void preview(Context context, Item item, int width, int height, Preview callback) {
        if (width <= 0 || height <= 0) return;
        String key = item.value + "/" + width + "x" + height;
        Bitmap hit = thumbs.get(key);
        if (hit != null) { callback.ready(hit); return; }
        List<Preview> pending = requests.get(key);
        if (pending != null) { pending.add(callback); return; }
        ArrayList<Preview> first = new ArrayList<>();
        first.add(callback);
        requests.put(key, first);
        Context c = context.getApplicationContext();
        previews.execute(() -> {
            Bitmap decoded = null;
            try { decoded = ClipImages.cardPreview(c, item.uri(), width, height); }
            catch (Exception e) { android.util.Log.w("TTClip", "Thumbnail unavailable"); }
            final Bitmap bitmap = decoded;
            main.post(() -> {
                List<Preview> waiting = requests.remove(key);
                if (bitmap != null && contains(c, item.uri())) thumbs.put(key, bitmap);
                if (waiting != null) for (Preview p : waiting) p.ready(bitmap);
            });
        });
    }

    private MixedClips() {}
}
