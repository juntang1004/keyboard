package io.github.juntang1004.ttkeyboard;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "ko-rKR-w360dp-h640dp-port-mdpi")
public class IconGalleryTest {
    @Test public void namedIconsScrollAndFollowTheThreeThemePalettes() {
        Context context = RuntimeEnvironment.getApplication();
        String[] themes = {KeyboardOptions.LIGHT, KeyboardOptions.DARK, KeyboardOptions.CONTRAST};
        int[] accents = {0xff5342be, 0xffc4b8ff, 0xffffe184};
        for (int i = 0; i < themes.length; i++) {
            KeyboardOptions.setTheme(context, themes[i]);
            ActivityController<SettingsActivity> controller = Robolectric.buildActivity(SettingsActivity.class).setup();
            SettingsActivity activity = controller.get();
            activity.findViewById(R.id.tt_gallery_button).performClick();
            AlertDialog dialog = (AlertDialog) ShadowAlertDialog.getLatestDialog();
            ScrollView scroll = dialog.findViewById(R.id.tt_gallery_viewport);
            int exact = View.MeasureSpec.EXACTLY;
            scroll.measure(View.MeasureSpec.makeMeasureSpec(320, exact), View.MeasureSpec.makeMeasureSpec(450, exact));
            scroll.layout(0, 0, 320, 450);
            assertTrue(scroll.canScrollVertically(1));
            List<String> labels = labels(dialog.findViewById(R.id.tt_gallery_feature_grid), accents[i]);
            assertEquals(25, labels.size());
            assertEquals("자판", labels.get(0));
            assertEquals("숫자줄", labels.get(2));
            assertEquals("설정", labels.get(6));
            assertEquals("커서 제스처", labels.get(10));
            assertEquals("맞춤법", labels.get(17));
            assertEquals("최근 사용한 이모지", labels.get(23));
            assertEquals("개인정보 보호", labels.get(24));
            List<String> keys = labels(dialog.findViewById(R.id.tt_gallery_key_grid), accents[i]);
            assertEquals(6, keys.size());
            assertEquals("엔터", keys.get(5));
            labels.addAll(keys);
            assertEquals(31, new HashSet<>(labels).size());
            scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
            assertFalse(scroll.canScrollVertically(1));
            dialog.dismiss();
            controller.pause().stop().destroy();
        }
    }

    private static List<String> labels(LinearLayout grid, int tint) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < grid.getChildCount(); i++) {
            LinearLayout row = (LinearLayout) grid.getChildAt(i);
            for (int j = 0; j < row.getChildCount(); j++) {
                if (!(row.getChildAt(j) instanceof LinearLayout)) continue;
                LinearLayout card = (LinearLayout) row.getChildAt(j);
                ImageView icon = (ImageView) card.getChildAt(0);
                assertNotNull(icon.getDrawable());
                assertEquals(24, icon.getWidth());
                assertEquals(tint, icon.getImageTintList().getDefaultColor());
                result.add(((TextView) card.getChildAt(1)).getText().toString());
            }
        }
        return result;
    }
}
