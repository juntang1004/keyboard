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

    private static final int LIMIT = 30;
    private static final ExecutorService copies = Executors.newSingleThreadExecutor();
    private static final ExecutorService previews = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private static final ArrayList<Item> history = new ArrayList<>();
    private static final HashMap<String, List<Preview>> requests = new HashMap<>();
    private static final java.util.HashSet<Long> inFlight = new java.util.HashSet<>();
    private static boolean loaded;
    private static long observed, epoch;
    private static long checkTime;
    private static String checkResult = "처리 이력 없음";
    static synchronized String resultFor(long time) {
        return checkTime == time ? checkResult : "이번 항목의 처리 이력 없음";
    }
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
        for (Item e : history) rows.put(new JSONArray().put(e.value).put(e.image).put(e.time).put(e.screenshot));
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
        // The export records its own history, even when focus changes before this listener runs.
        if (data.getItemCount() == 1 && SKETCH_LABEL.equals(d.getLabel())
                && ClipImages.isPublishedSketch(c, data.getItemAt(0).getUri())) return;
        long t = d.getTimestamp();
        if (d.getExtras() != null && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
        if (!new Prefs(c).getClipboard() || (t > 0 && (t == observed || !inFlight.add(t)))) return;
        long time = t > 0 ? t : System.currentTimeMillis();
        long token = epoch;
        checkTime = t;
        checkResult = "처리 중";
        copies.execute(() -> {
            boolean done = true;
            int candidates = 0, saved = 0, texts = 0;
            try {
                for (int i = 0; i < data.getItemCount(); i++) {
                    ClipData.Item item = data.getItemAt(i);
                    java.util.Set<Uri> sources = ClipItemImages.sources(c, item, d.hasMimeType("text/html"));
                    candidates += sources.size();
                    boolean copied = false;
                    for (Uri source : sources) {
                        if (importImage(c, source, time, token, false, () -> true)) { copied = true; saved++; }
                        else done = false;
                    }
                    CharSequence text = item.getText();
                    if (!copied && text != null && text.length() > 0 && text.length() <= 100000) {
                        String plain = text.toString();
                        if (!plain.equals("\uFFFC")) synchronized (MixedClips.class) {
                            if (token == epoch && new Prefs(c).getClipboard()) {
                                remember(c, new Item(plain, false, time));
                                texts++;
                            }
                        }
                    }
                }
            } catch (RuntimeException ex) {
                done = false;
                android.util.Log.w("ThockClip", "Unsupported clipboard item");
            } finally {
                synchronized (MixedClips.class) {
                    inFlight.remove(t);
                    if (checkTime == t)
                        checkResult = "이미지 후보 " + candidates + " · 저장 " + saved + " · 글 " + texts
                                + (done ? "" : " · 읽기/저장 실패");
                    if (t > 0 && done && (saved > 0 || texts > 0) && token == epoch) {
                        observed = t;
                        prefs(c).edit().putLong("observed", t).apply();
                    }
                }
            }
        });
    }

    static synchronized long beginSketch(Context c) {
        return new Prefs(c).getClipboard() ? epoch : -1;
    }

    static synchronized void finishSketch(Context c, Uri uri, boolean published, long token) {
        if (token == epoch && new Prefs(c).getClipboard())
            remember(c, new Item(uri.toString(), true, System.currentTimeMillis()));
        Uri previous = ClipImages.finishSketch(c, uri, published);
        if (previous != null && !contains(c, previous)) ClipImages.remove(c, previous);
    }

    /** Imports an image from the shared screenshot index. */
    static boolean importScreenshot(Context context, Uri source, long timestamp,
                                    java.util.function.BooleanSupplier current) {
        long token;
        synchronized (MixedClips.class) { token = epoch; }
        return importImage(context.getApplicationContext(), source, timestamp, token, true, current);
    }

    private static boolean importImage(Context c, Uri source, long time, long token, boolean screenshot,
                                       java.util.function.BooleanSupplier current) {
        if (!new Prefs(c).getClipboard()) return false;
        try {
            Uri uri = ClipItemImages.copy(c, source);
            if (uri == null) return false;
            synchronized (MixedClips.class) {
                if (token == epoch && current.getAsBoolean() && new Prefs(c).getClipboard()) {
                    remember(c, new Item(uri.toString(), true, time, screenshot));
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
            for (String key : thumbs.snapshot().keySet()) if (key.startsWith(item.value + "/")) thumbs.remove(key);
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
            catch (Exception e) { android.util.Log.w("ThockClip", "Thumbnail unavailable"); }
            final Bitmap bitmap = decoded;
            main.post(() -> {
                List<Preview> waiting = requests.remove(key);
                if (bitmap != null && contains(c, item.uri())) thumbs.put(key, bitmap);
                if (waiting != null) for (Preview p : waiting) p.ready(bitmap);
            });
        });
    }
}
