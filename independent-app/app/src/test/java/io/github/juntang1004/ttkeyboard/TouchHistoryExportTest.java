package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TouchHistoryExportTest {
    @Test public void bottomButtonSavesConfirmedPendingAndPersistedTouchRecords() throws Exception {
        var app = RuntimeEnvironment.getApplication();
        Calib.reloadForTest();
        TouchLearning.reset(app);
        Calib.setKeyPixels(app, 40, 50);
        Calib.addSample(app, new Calib.Sample("ㅗ", "ㅠ", 0.2f, 0.5f, 'F'));
        Calib.saveSamples(app);
        Calib.addSample(app, new Calib.Sample("ㅂ", "ㅂ", -0.1f, 0.25f, 'N'));
        Calib.noteKey(app, "ㅔ", 0.3f, 0.2f); // Still awaiting confirmation.

        ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup();
        File output = File.createTempFile("touch-export-", ".csv", app.getCacheDir());
        try {
            SettingsActivity settings = controller.get();
            View export = settings.findViewById(R.id.tt_export_touch_history_button);
            ViewGroup parent = (ViewGroup) export.getParent();
            assertSame(export, parent.getChildAt(parent.getChildCount() - 1));
            assertTrue(export.performClick());
            ShadowActivity.IntentForResult request = Shadows.shadowOf(settings).getNextStartedActivityForResult();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.getAction());
            assertEquals("text/csv", request.intent.getType());
            assertTrue(request.intent.hasCategory(Intent.CATEGORY_OPENABLE));
            assertTrue(request.intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false));
            assertEquals("tt-keyboard-touch-history.csv", request.intent.getStringExtra(Intent.EXTRA_TITLE));

            Intent result = new Intent().setData(Uri.fromFile(output));
            settings.onActivityResult(request.requestCode, Activity.RESULT_CANCELED, result);
            assertEquals(0L, Files.size(output.toPath()));
            settings.onActivityResult(request.requestCode, Activity.RESULT_OK, result);

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (Files.size(output.toPath()) == 0 && System.nanoTime() < deadline) Thread.sleep(10);
            String text = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
            assertEquals("\ufeffintended_key,pressed_key,intended_row,pressed_row,dx_key_widths,dy_key_heights,source\n"
                    + "ㅂ,ㅂ,1,1,-0.1,0.25,normal\nㅗ,ㅠ,2,3,0.2,0.5,correction\n", text);
        } finally {
            controller.pause().stop().destroy();
            Files.deleteIfExists(output.toPath());
        }
    }

    @Test public void keepsExactlyTheLatestHundredThousandSamples() throws Exception {
        ArrayDeque<Calib.Sample> samples = new ArrayDeque<>();
        samples.add(new Calib.Sample("ㅂ", "ㅂ", 0, 0, 'N'));
        var kept = new Calib.Sample("ㅗ", "ㅠ", 0.125f, 0.625f, 'T');
        for (int i = 0; i < 100_000; i++) samples.add(kept);
        StringWriter file = new StringWriter();
        assertEquals(100_000, TouchHistoryExport.write(file, samples));
        String csv = file.toString();
        assertEquals(100_001L, csv.chars().filter(c -> c == '\n').count());
        assertFalse(csv.contains("ㅂ"));
        assertTrue(csv.endsWith("ㅗ,ㅠ,2,3,0.125,0.625,practice\n"));
        assertEquals(100_001, samples.size());
    }
}
