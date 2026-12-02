package io.github.juntang1004.ttkeyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import java.util.function.Predicate;
import static org.junit.Assert.*;

final class SettingsTestViews {
    private SettingsTestViews() {}

    static View find(View v, Predicate<View> predicate) {
        if (predicate.test(v)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View hit = find(group.getChildAt(i), predicate);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    static View find(Activity a, String label) { return find(a, label, false); }

    static View find(Activity a, String label, boolean clickable) {
        return find(a.findViewById(android.R.id.content), v ->
                (!clickable || v.hasOnClickListeners()) && (label.equals(v.getContentDescription())
                || v instanceof TextView && label.contentEquals(((TextView) v).getText())));
    }

    static void click(Activity a, String label) {
        View target = find(a, label, true);
        if (target == null) target = find(a, label);
        assertNotNull(label, target);
        while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
        assertTrue(label, target.performClick());
    }

    static EditText field(Activity a, String hint) {
        View hit = find(a.findViewById(android.R.id.content), v ->
                v instanceof EditText && hint.contentEquals(((EditText) v).getHint()));
        assertNotNull(hint, hit);
        return (EditText) hit;
    }

    static void approve() {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
}
