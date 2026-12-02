package io.github.juntang1004.ttkeyboard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.Base64;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CalibMigrationTest {
    @Test public void importsWrappedSamplesOffsetsAndDrawnRangesOnce() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("tt_touch_calibration", 0).edit().putInt("schema", 3)
                .putBoolean("enabled", true).commit();
        SharedPreferences points = app.getSharedPreferences("tt_touch_points", 0);
        long centre = (2048L << 32) | (2048L << 18);
        points.edit().putLong("p3999", centre).putLong("p0", centre | (1 << 6) | (2 << 12))
                .putInt("count", 2).putInt("next", 1).commit();
        app.getSharedPreferences("tt_touch_geometry", 0).edit()
                .putString("0.0", "0.1,0.05,1.2,0,0,1,0,1,1,0,1")
                .putString("3.1", "0.25,-0.2,1").commit();
        SharedPreferences target = app.getSharedPreferences(Calib.FILE, 0);
        CalibMigration.run(app, target);
        assertTrue(target.getBoolean("calib_on", false));
        assertEquals("ㅂ|ㅂ|0.0|0.0|T;ㅂ|ㅈ|0.0|0.0|F", target.getString("calib_samples", ""));
        JSONObject map = new JSONObject(target.getString("calib_map", "{}"));
        assertEquals(.1, map.getJSONArray("ㅂ").getDouble(0), .0001);
        assertEquals(.25, map.getJSONArray("ㅈ").getDouble(0), .0001);
        byte[] painted = Base64.getDecoder().decode(target.getString("calib_paint", ""));
        assertEquals(Calib.standard().indexOf("ㅂ"), painted[Calib.cell(.5f, .5f)]);
        assertEquals(-1, painted[Calib.cell(1.5f, .5f)]);
        target.edit().remove("calib_samples").commit();
        CalibMigration.run(app, target);
        assertFalse(target.contains("calib_samples"));
    }

    @Test public void oldAggregateOffsetsDoNotEnablePointRecording() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("tt_touch_calibration", 0).edit().putBoolean("enabled", true)
                .putInt("ko.port.0.n", 5).putFloat("ko.port.0.x", .12f).commit();
        SharedPreferences target = app.getSharedPreferences(Calib.FILE, 0);
        CalibMigration.run(app, target);
        assertFalse(target.getBoolean("calib_on", true));
        assertFalse(target.contains("calib_samples"));
        JSONArray params = new JSONObject(target.getString("calib_map", "{}")).getJSONArray("ㅂ");
        assertEquals(.12, params.getDouble(0), .0001);
    }
}
