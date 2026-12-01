package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TypingSettingsTest {
    private Context context;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        TypingOptions.rulePrefs(context).edit().clear().commit();
        TypingOptions.prefs(context).edit().clear().commit();
    }

    @Test public void optionsDefaultOnAndPersistSeparately() {
        assertTrue(TypingOptions.suggestions(context));
        assertTrue(TypingOptions.autoCorrect(context));
        TypingOptions.setAutoCorrect(context, false);
        assertTrue(TypingOptions.suggestions(context));
        assertFalse(TypingOptions.autoCorrect(context));
    }

    @Test public void validRulesAreStoredUniqueAndReturnedAsImmutableCopy() {
        assertEquals(TypingOptions.Result.ADDED, TypingOptions.addRule(context, " 고ㅓ ", "과"));
        assertEquals(TypingOptions.Result.UPDATED, TypingOptions.addRule(context, "고ㅓ", "곽"));
        Map<String, String> rules = TypingOptions.rules(context);
        assertEquals(1, rules.size());
        assertEquals("곽", rules.get("고ㅓ"));
        try {
            rules.put("a", "b");
            fail("rules must not be modifiable");
        } catch (UnsupportedOperationException expected) {
            // ok
        }
        assertEquals(1, TypingOptions.rules(context).size());
    }

    @Test public void invalidRulesAreRejectedWithoutChange() {
        assertEquals(TypingOptions.Result.EMPTY, TypingOptions.addRule(context, "", "a"));
        assertEquals(TypingOptions.Result.EMPTY, TypingOptions.addRule(context, "됬", "  "));
        assertEquals(TypingOptions.Result.SAME, TypingOptions.addRule(context, "됐", "됐"));
        assertEquals(TypingOptions.Result.JAMO_ONLY, TypingOptions.addRule(context, "ㅎㅏ", "하"));
        assertEquals(TypingOptions.Result.JAMO_ONLY, TypingOptions.addRule(context, "하", "ㅎ"));
        assertEquals(TypingOptions.Result.SPACE, TypingOptions.addRule(context, "안 되", "안돼"));
        assertEquals(TypingOptions.Result.CONTROL, TypingOptions.addRule(context, "a\u0007", "b"));
        StringBuilder long25 = new StringBuilder();
        for (int i = 0; i <= TypingOptions.MAX_LENGTH; i++) long25.append('가');
        assertEquals(TypingOptions.Result.TOO_LONG, TypingOptions.addRule(context, long25.toString(), "가"));
        assertTrue(TypingOptions.rules(context).isEmpty());
    }

    @Test public void ruleCountIsBounded() {
        for (int i = 0; i < TypingOptions.MAX_RULES; i++) {
            assertTrue(TypingOptions.addRule(context, "x" + i, "y" + i).ok());
        }
        assertEquals(TypingOptions.Result.TOO_MANY, TypingOptions.addRule(context, "extra", "z"));
        assertEquals(TypingOptions.Result.UPDATED, TypingOptions.addRule(context, "x0", "w"));
        assertEquals(TypingOptions.MAX_RULES, TypingOptions.rules(context).size());
    }

    @Test public void editRenamesAtomicallyAndRemoveDeletes() {
        TypingOptions.addRule(context, "됬", "됐");
        assertEquals(TypingOptions.Result.UPDATED, TypingOptions.editRule(context, "됬", "웬지", "왠지"));
        assertEquals(1, TypingOptions.rules(context).size());
        assertEquals("왠지", TypingOptions.rules(context).get("웬지"));
        assertEquals(TypingOptions.Result.JAMO_ONLY, TypingOptions.editRule(context, "웬지", "ㅇ", "왠지"));
        assertEquals("왠지", TypingOptions.rules(context).get("웬지"));
        assertEquals(TypingOptions.Result.NOT_FOUND, TypingOptions.editRule(context, "없음", "가", "나"));
        assertEquals(TypingOptions.Result.REMOVED, TypingOptions.removeRule(context, "웬지"));
        assertEquals(TypingOptions.Result.NOT_FOUND, TypingOptions.removeRule(context, "웬지"));
        assertTrue(TypingOptions.rules(context).isEmpty());
    }

    @Test public void tamperedStoredRulesAreIgnored() {
        TypingOptions.rulePrefs(context).edit().putString("ㅎ", "하").putString("ok", "good").commit();
        Map<String, String> rules = TypingOptions.rules(context);
        assertEquals(1, rules.size());
        assertEquals("good", rules.get("ok"));
    }

    @Test public void settingsSectionShowsAndSavesOptions() {
        TypingOptions.addRule(context, "고ㅓ", "과");
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        activity.setTheme(android.R.style.Theme_Material);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(page);
        new TypingSettings(activity).addTo(page);
        Switch suggestions = page.findViewById(R.id.tt_suggestions_switch);
        Switch auto = page.findViewById(R.id.tt_autocorrect_switch);
        assertTrue(suggestions.isChecked());
        suggestions.performClick();
        assertFalse(TypingOptions.suggestions(context));
        assertTrue(auto.isChecked());
        LinearLayout list = page.findViewById(R.id.tt_rule_list);
        assertEquals(1, list.getChildCount());
    }

    @Test public void addDialogRejectsJamoOnlyAndSavesValidRule() {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        activity.setTheme(android.R.style.Theme_Material);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        activity.setContentView(page);
        new TypingSettings(activity).addTo(page);
        page.findViewById(R.id.tt_rule_add_button).performClick();
        AlertDialog dialog = (AlertDialog) ShadowAlertDialog.getLatestDialog();
        EditText from = dialog.findViewById(R.id.tt_rule_from_field);
        EditText to = dialog.findViewById(R.id.tt_rule_to_field);
        from.setText("ㅎ");
        to.setText("하");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(dialog.isShowing());
        assertNotNull(from.getError());
        assertTrue(TypingOptions.rules(context).isEmpty());
        from.setText("고ㅓ");
        to.setText("과");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals("과", TypingOptions.rules(context).get("고ㅓ"));
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
        assertEquals(1, ((LinearLayout) page.findViewById(R.id.tt_rule_list)).getChildCount());
    }
}
