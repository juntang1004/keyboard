package com.thock.keyboard;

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
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The clipboard index contains text or private image handles, ordered by copy time. */
final class MixedClips {
    static final class Item {
        final String value;
        final boolean image;
        final long time;
        final boolean fromFolder;
        Item(String value, boolean image, long time) {
            this(value, image, time, false);
        }
        Item(String value, boolean image, long time, boolean fromFolder) {
            this.fromFolder = fromFolder;
            this.value = value;
            this.image = image;
            this.time = time;
        }
        Uri uri() { return Uri.parse(value); }
    }

    private static final int LIMIT = 30;
    private static final ExecutorService copies = Executors.newSingleThreadExecutor();
    private static final ExecutorService previews = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private static final ArrayList<Item> history = new ArrayList<>();
    private static final HashMap<String, List<Preview>> requests = new HashMap<>();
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
                for (String s : new ClipHistory(c).all()) {
                    if (s != null && !s.isEmpty() && !s.startsWith("content://") && history.size() < LIMIT)
                        history.add(new Item(s, false, 0));
                }
                save(c);
            } else {
                try {
                    JSONArray rows = new JSONArray(index);
                    for (int i = 0; i < rows.length() && history.size() < LIMIT; i++) {
                        JSONArray r = rows.getJSONArray(i);
                        history.add(new Item(r.getString(0), r.getBoolean(1), r.getLong(2), r.optBoolean(3)));
                    }
                } catch (org.json.JSONException e) { android.util.Log.w("ThockClip", "Invalid clipboard index"); }
            }
            observed = p.getLong("observed", 0);
            loaded = true;
        }
        return new ArrayList<>(history);
    }

    private static void save(Context c) {
        JSONArray rows = new JSONArray();
        for (Item e : history) rows.put(new JSONArray().put(e.value).put(e.image).put(e.time).put(e.fromFolder));
        prefs(c).edit().putString("history", rows.toString()).apply();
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
        main.post(Ext::clipHistoryChanged);
    }

    static synchronized void observe(Context context, ClipData data) {
        if (data == null || data.getItemCount() == 0) return;
        Context c = context.getApplicationContext();
        items(c);
        ClipDescription d = data.getDescription();
        long t = d.getTimestamp();
        if (t > 0 && t == observed) return;
        if (t > 0) {
            observed = t;
            prefs(c).edit().putLong("observed", t).apply();
        }
        if (d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
        if (!new Prefs(c).getClipboard()) return;
        long timestamp = t > 0 ? t : System.currentTimeMillis();
        for (int i = 0; i < data.getItemCount(); i++) {
            ClipData.Item item = data.getItemAt(i);
            Uri uri = item.getUri();
            if (uri != null && "content".equals(uri.getScheme())) {
                captureScreenshot(c, uri, timestamp);
            } else if (item.getText() != null && item.getText().length() > 0 && item.getText().length() <= 100000) {
                remember(c, new Item(item.getText().toString(), false, timestamp));
            }
        }
    }

    static synchronized void captureScreenshot(Context context, Uri source, long timestamp) {
        Context c = context.getApplicationContext();
        long token = epoch;
        copies.execute(() -> importImage(c, source, timestamp, token, false, () -> true));
    }

    /** Called on the folder scanner's worker; success means the private copy is indexed. */
    static boolean importScreenshot(Context context, Uri source, long timestamp) {
        return importScreenshot(context, source, timestamp, () -> true);
    }

    static boolean importScreenshot(Context context, Uri source, long timestamp,
                                    java.util.function.BooleanSupplier current) {
        long token;
        synchronized (MixedClips.class) { token = epoch; }
        return importImage(context.getApplicationContext(), source, timestamp, token, true, current);
    }

    private static boolean importImage(Context c, Uri source, long time, long token, boolean folder,
                                       java.util.function.BooleanSupplier current) {
        if (!new Prefs(c).getClipboard()) return false;
        try {
            Uri uri = ClipImages.importImage(c, source);
            if (uri == null) return false;
            synchronized (MixedClips.class) {
                if (token == epoch && current.getAsBoolean() && new Prefs(c).getClipboard()) {
                    remember(c, new Item(uri.toString(), true, time, folder));
                    return true;
                }
                if (!contains(c, uri)) ClipImages.remove(c, uri);
            }
        } catch (Exception e) { android.util.Log.w("ThockClip", "Image copy unavailable"); }
        return false;
    }

    private static boolean contains(Context c, Uri uri) {
        for (Item e : items(c)) if (e.image && e.value.equals(uri.toString())) return true;
        return false;
    }

    static synchronized void remove(Context c, Item item) {
        if (!history.remove(item)) return;
        save(c);
        if (!item.image) {
            ClipHistory legacy = new ClipHistory(c);
            int index = legacy.all().indexOf(item.value);
            if (index >= 0) legacy.remove(index);
        } else {
            thumbs.remove(item.value);
            ClipImages.remove(c, item.uri());
        }
        main.post(Ext::clipHistoryChanged);
    }

    static synchronized void clear(Context c) {
        items(c);
        epoch++;
        history.clear();
        save(c);
        thumbs.evictAll();
        new ClipHistory(c).clear();
        ClipImages.clear(c);
        main.post(Ext::clipHistoryChanged);
    }

    interface Preview { void ready(Bitmap bitmap); }
    static void preview(Context context, Item item, Preview callback) {
        Bitmap hit = thumbs.get(item.value);
        if (hit != null) { callback.ready(hit); return; }
        List<Preview> pending = requests.get(item.value);
        if (pending != null) { pending.add(callback); return; }
        ArrayList<Preview> first = new ArrayList<>();
        first.add(callback);
        requests.put(item.value, first);
        Context c = context.getApplicationContext();
        previews.execute(() -> {
            Bitmap decoded = null;
            try { decoded = ClipImages.thumbnail(c, item.uri(), 192); }
            catch (Exception e) { android.util.Log.w("ThockClip", "Thumbnail unavailable"); }
            final Bitmap bitmap = decoded;
            main.post(() -> {
                List<Preview> waiting = requests.remove(item.value);
                if (bitmap != null && contains(c, item.uri())) thumbs.put(item.value, bitmap);
                if (waiting != null) for (Preview p : waiting) p.ready(bitmap);
            });
        });
    }
}
