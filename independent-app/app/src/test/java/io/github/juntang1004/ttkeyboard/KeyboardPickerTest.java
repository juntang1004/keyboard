package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.inputmethod.InputMethod;
import android.view.inputmethod.InputMethodInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeyboardPickerTest {
    @Test @Config(qualifiers = "ko-rKR")
    public void packageExposesOneNamedImeWithoutSubtypesAndResolvesItsSettingsActivity() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        PackageManager packages = context.getPackageManager();
        Intent query = new Intent(InputMethod.SERVICE_INTERFACE).setPackage(context.getPackageName());
        List<ResolveInfo> services = packages.queryIntentServices(query, PackageManager.GET_META_DATA);
        assertEquals(1, services.size());
        InputMethodInfo ime = new InputMethodInfo(context, services.get(0));
        assertEquals(new ComponentName(context, KeyboardService.class), ime.getComponent());
        assertEquals("ㅜㅜ키보드", ime.loadLabel(packages).toString());
        assertEquals(0, ime.getSubtypeCount());
        assertEquals(SettingsActivity.class.getName(), ime.getSettingsActivity());
        ComponentName settings = new ComponentName(ime.getPackageName(), ime.getSettingsActivity());
        assertTrue(packages.getActivityInfo(settings, 0).exported);
    }

    @Test @Config(qualifiers = "en-rUS")
    public void englishAppNameIsTTKeyboard() {
        assertEquals("TT Keyboard", RuntimeEnvironment.getApplication().getString(R.string.app_name));
    }
}
