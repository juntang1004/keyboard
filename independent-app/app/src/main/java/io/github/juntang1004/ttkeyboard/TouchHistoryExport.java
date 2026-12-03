package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class TouchHistoryExport {
    private static final Executor worker = Executors.newSingleThreadExecutor();
    private static final String HEADER =
            "intended_key,pressed_key,intended_row,pressed_row,dx_key_widths,dy_key_heights,source";
    private static final Comparator<Calib.Sample> BY_TOUCH = Comparator
            .comparing((Calib.Sample sample) -> sample.t)
            .thenComparing(sample -> sample.p)
            .thenComparingInt(sample -> sample.src)
            .thenComparingDouble(sample -> sample.dx)
            .thenComparingDouble(sample -> sample.dy);

    private TouchHistoryExport() {}

    static void save(Context app, Uri destination) {
        final Future<ArrayDeque<Calib.Sample>> snapshot;
        try {
            snapshot = Calib.exportSamples(app);
        } catch (RuntimeException failure) {
            failed(app, failure);
            return;
        }
        worker.execute(() -> {
            try {
                int rows = saveDocument(app, destination, snapshot.get());
                String message = rows == 0 ? app.getString(R.string.tt_export_touch_history_empty)
                        : app.getString(R.string.tt_export_touch_history_saved, rows);
                show(app, message);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                failed(app, failure);
            } catch (IOException | ExecutionException | RuntimeException failure) {
                failed(app, failure);
            }
        });
    }

    private static int saveDocument(Context app, Uri destination, ArrayDeque<Calib.Sample> samples)
            throws IOException {
        OutputStream stream = app.getContentResolver().openOutputStream(destination, "wt");
        if (stream == null) throw new IOException("Document provider returned no output stream");
        try (Writer out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
            return write(out, samples);
        }
    }

    /** Keep the most recent samples, then remove the order in which the keys were typed. */
    static int write(Writer out, ArrayDeque<Calib.Sample> samples) throws IOException {
        List<Calib.Sample> recent = new ArrayList<>(Math.min(samples.size(), TouchHistory.LIMIT));
        var newest = samples.descendingIterator();
        while (newest.hasNext() && recent.size() < TouchHistory.LIMIT) recent.add(newest.next());
        recent.sort(BY_TOUCH);
        out.write('\ufeff');
        out.write(HEADER);
        out.write('\n');
        for (Calib.Sample sample : recent) {
            // IDs only contain Hangul key labels, letters from named function keys, or # and digits.
            out.write(sample.t + "," + sample.p + "," + row(sample.t) + "," + row(sample.p) + ","
                    + sample.dx + "," + sample.dy + "," + source(sample.src) + "\n");
        }
        return recent.size();
    }

    private static String row(String key) {
        int index = TouchGeometry.fromCalibId(key);
        if (TouchGeometry.valid(index)) return Integer.toString(TouchGeometry.row(index));
        return key.startsWith("#") ? "0" : "";
    }

    private static String source(char code) {
        return switch (code) {
            case 'T' -> "practice";
            case 'N' -> "normal";
            case 'F' -> "correction";
            default -> "legacy";
        };
    }

    private static void failed(Context app, Exception failure) {
        Log.w("TTCalib", "Could not export touch records", failure);
        show(app, app.getString(R.string.tt_export_touch_history_failed));
    }

    private static void show(Context app, String message) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
    }
}
