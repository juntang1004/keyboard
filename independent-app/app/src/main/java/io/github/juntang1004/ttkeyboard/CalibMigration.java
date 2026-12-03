package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Region;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

/** Imports TT's stored calibration into the shared physical-key map used by DOROK. */
final class CalibMigration {
    private CalibMigration() {}

    static void run(Context context, SharedPreferences target) throws JSONException {
        SharedPreferences points = context.getSharedPreferences("tt_touch_points", Context.MODE_PRIVATE);
        if (target.getBoolean("tt_imported", false)) {
            if (points.contains("count")) points.edit().clear().apply();
            return;
        }
        SharedPreferences.Editor edit = target.edit();
        SharedPreferences old = context.getSharedPreferences("tt_touch_calibration", Context.MODE_PRIVATE);
        if (!target.contains("calib_on"))
            edit.putBoolean("calib_on", old.getInt("schema", 0) >= 3 && old.getBoolean("enabled", false));
        if (!target.contains("calib_samples")) {
            String samples = samples(points.getAll());
            if (!samples.isEmpty()) edit.putString("calib_samples", samples);
        }
        SharedPreferences geometry = context.getSharedPreferences("tt_touch_geometry", Context.MODE_PRIVATE);
        JSONObject offsets = new JSONObject();
        byte[] paint = new byte[Calib.GW * Calib.GH];
        Arrays.fill(paint, (byte) -1);
        long[] newest = new long[paint.length];
        for (int key = 0; key < TouchGeometry.COUNT; key++) {
            // DOROK has one physical layout. Prefer portrait Korean, then another saved layout.
            boolean found = false;
            for (int profile = 0; profile < 4 && !found; profile++) {
                String name = profile + "." + key;
                String value = geometry.getString(name, "");
                if (value.isEmpty()) continue;
                try {
                    String[] parts = value.split(",");
                    if (parts.length < 3) continue;
                    float[] values = new float[parts.length];
                    for (int i = 0; i < values.length; i++) {
                        values[i] = Float.parseFloat(parts[i]);
                        if (!Float.isFinite(values[i])) throw new NumberFormatException();
                    }
                    offsets.put(TouchGeometry.calibId(key), triple(values[0], values[1], values[2]));
                    if (values.length >= 9 && values.length % 2 == 1) {
                        paint(key, values, geometry.getLong("draw." + name, 0), paint, newest);
                    }
                    found = true;
                } catch (NumberFormatException ignored) {
                    // Try the next saved layout if this row is incomplete.
                }
            }
            if (!found && old.getInt("schema", 0) < 3 && key < 26) {
                for (String profile : new String[]{"ko.port.", "ko.land.", "en.port.", "en.land."}) {
                    String name = profile + key;
                    if (old.getInt(name + ".n", 0) < 3) continue;
                    float x = old.getFloat(name + ".x", 0), y = old.getFloat(name + ".y", 0);
                    if (!Float.isFinite(x) || !Float.isFinite(y)) continue;
                    offsets.put(TouchGeometry.calibId(key), triple(clamp(x) * TouchGeometry.bounds(key).width(), clamp(y), 1));
                    break;
                }
            }
        }
        if (!target.contains("calib_map") && offsets.length() > 0) edit.putString("calib_map", offsets.toString());
        if (!target.contains("calib_paint")) {
            for (byte cell : paint) if (cell >= 0) {
                edit.putString("calib_paint", Base64.getEncoder().encodeToString(paint));
                break;
            }
        }
        // Remove the old copy only after its replacement is durably saved. Deleting
        // training history in the settings must also remove pre-upgrade samples.
        if (edit.putBoolean("tt_imported", true).commit() && points.contains("count")) {
            points.edit().clear().apply();
        }
    }

    private static float clamp(float value) { return Math.max(-.28f, Math.min(.28f, value)); }

    private static JSONArray triple(float x, float y, float scale) throws JSONException {
        return new JSONArray().put(x).put(y).put(scale);
    }

    private static String samples(Map<String, ?> history) {
        int limit = 4000; // The old SharedPreferences ring used 4,000 slots.
        int count = history.get("count") instanceof Integer ? (Integer) history.get("count") : 0;
        int next = history.get("next") instanceof Integer ? (Integer) history.get("next") : 0;
        count = Math.max(0, Math.min(count, limit));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < count; i++) {
            Object item = history.get("p" + Math.floorMod(next - count + i, limit));
            if (!(item instanceof Long)) continue;
            long packed = (Long) item;
            int want = (int) (packed & 63), actual = (int) ((packed >>> 6) & 63);
            int source = (int) ((packed >>> 12) & 3);
            if (!TouchGeometry.valid(want) || !TouchGeometry.valid(actual) || source > 2) continue;
            RectF key = TouchGeometry.bounds(want);
            float dx = ((packed >>> 32) & 65535) / 4096f - key.centerX();
            float dy = ((packed >>> 18) & 16383) / 4096f - key.centerY();
            if (out.length() > 0) out.append(';');
            out.append(TouchGeometry.calibId(want)).append('|').append(TouchGeometry.calibId(actual))
                    .append('|').append(dx).append('|').append(dy).append('|').append("TNF".charAt(source));
        }
        return out.toString();
    }

    private static void paint(int key, float[] values, long drawnAt, byte[] paint, long[] newest) {
        Path path = new Path();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.moveTo(values[3] * Calib.GR, (values[4] - Calib.GY0) * Calib.GR);
        for (int i = 5; i + 1 < values.length; i += 2)
            path.lineTo(values[i] * Calib.GR, (values[i + 1] - Calib.GY0) * Calib.GR);
        path.close();
        Region region = new Region();
        region.setPath(path, new Region(0, 0, Calib.GW, Calib.GH));
        int owner = Calib.standard().indexOf(TouchGeometry.calibId(key));
        for (int cell = 0; cell < paint.length; cell++) {
            if (drawnAt < newest[cell] || !region.contains(cell % Calib.GW, cell / Calib.GW)) continue;
            paint[cell] = (byte) owner;
            newest[cell] = drawnAt;
        }
    }
}
