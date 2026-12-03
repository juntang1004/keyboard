package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Persists batches on one writer. Positions and key codes fit in one integer per sample. */
final class TouchSampleStore extends SQLiteOpenHelper {
    static final String FILE = "touch-samples.db";
    private static final String SOURCES = "?TNF";
    private static final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final SharedPreferences legacy;
    private final List<String> keys = new ArrayList<>(Calib.standard().ids);
    private int count = -1;

    TouchSampleStore(Context context, SharedPreferences legacy) {
        super(context.getApplicationContext(), FILE, null, 1);
        this.legacy = legacy;
        for (int digit = 0; digit < 10; digit++) keys.add("#" + digit);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE touch (id INTEGER PRIMARY KEY, data INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE imported (done INTEGER PRIMARY KEY)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {}

    private SQLiteDatabase open() {
        SQLiteDatabase db = getWritableDatabase();
        if (count >= 0) return db;
        String old = legacy.getString("calib_samples", "");
        if (!old.isEmpty()) {
            db.beginTransaction();
            try (Cursor imported = db.rawQuery("SELECT done FROM imported", null);
                 SQLiteStatement insert = db.compileStatement("INSERT INTO touch(data) VALUES (?)")) {
                if (!imported.moveToFirst()) {
                    for (String record : old.split(";")) {
                        String[] parts = record.split("\\|");
                        if (parts.length < 4) continue;
                        try {
                            char source = parts.length > 4 && parts[4].length() == 1 ? parts[4].charAt(0) : '?';
                            insert(insert, new Calib.Sample(parts[0], parts[1], Float.parseFloat(parts[2]),
                                    Float.parseFloat(parts[3]), source));
                        } catch (NumberFormatException ignored) {
                            // A damaged legacy record does not discard its neighbors.
                        }
                    }
                    db.execSQL("INSERT INTO imported VALUES (1)");
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            legacy.edit().remove("calib_samples").apply();
        }
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM touch", null)) {
            c.moveToFirst();
            count = c.getInt(0);
        }
        return db;
    }

    void append(List<Calib.Sample> batch) {
        writer.execute(() -> {
            int added = 0, removed = 0;
            try {
                SQLiteDatabase db = open();
                db.beginTransaction();
                try (SQLiteStatement insert = db.compileStatement("INSERT INTO touch(data) VALUES (?)")) {
                    for (Calib.Sample sample : batch) if (insert(insert, sample)) added++;
                    int excess = count + added - TouchHistory.LIMIT;
                    if (excess > 0) {
                        removed = db.delete("touch",
                                "id IN (SELECT id FROM touch ORDER BY id LIMIT ?)",
                                new String[]{Integer.toString(excess)});
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
                count += added - removed;
            } catch (RuntimeException failure) {
                count = -1;
                Log.w("TTCalib", "Could not save touch samples", failure);
            }
        });
    }

    void clear(Character source) {
        writer.execute(() -> {
            try {
                SQLiteDatabase db = open();
                count -= db.delete("touch", source == null ? null : "(data & 3) = ?",
                        source == null ? null : new String[]{Integer.toString(sourceCode(source))});
            } catch (RuntimeException failure) {
                count = -1;
                Log.w("TTCalib", "Could not delete touch samples", failure);
            }
        });
    }

    ArrayDeque<Calib.Sample> read() {
        try {
            return readAsync(Collections.emptyList()).get();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            Log.w("TTCalib", "Touch history read interrupted", failure);
        } catch (ExecutionException failure) {
            Log.w("TTCalib", "Could not read touch history", failure.getCause());
        }
        return null;
    }

    Future<ArrayDeque<Calib.Sample>> readAsync(List<Calib.Sample> unsaved) {
        return writer.submit(() -> {
            ArrayDeque<Calib.Sample> result = new ArrayDeque<>();
            try (Cursor cursor = open().rawQuery("SELECT data FROM touch ORDER BY id", null)) {
                while (cursor.moveToNext()) {
                    long data = cursor.getLong(0);
                    result.add(new Calib.Sample(keys.get((int) (data >>> 2 & 63)), keys.get((int) (data >>> 8 & 63)),
                            (short) (data >>> 14) / 1000f, (short) (data >>> 30) / 1000f,
                            SOURCES.charAt((int) (data & 3))));
                }
            }
            result.addAll(unsaved);
            return result;
        });
    }

    private boolean insert(SQLiteStatement insert, Calib.Sample sample) {
        int intended = keys.indexOf(sample.t), pressed = keys.indexOf(sample.p);
        if (intended < 0 || pressed < 0 || !Float.isFinite(sample.dx) || !Float.isFinite(sample.dy)) return false;
        long x = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample.dx * 1000))) & 0xffffL;
        long y = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(sample.dy * 1000))) & 0xffffL;
        insert.bindLong(1, (y << 30) | (x << 14) | (pressed << 8) | (intended << 2) | sourceCode(sample.src));
        insert.executeInsert();
        return true;
    }

    private static int sourceCode(char source) { return Math.max(0, SOURCES.indexOf(source)); }
}
