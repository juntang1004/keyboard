package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;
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
import org.robolectric.annotation.GraphicsMode;
import static org.robolectric.Shadows.shadowOf;
import org.robolectric.shadows.ShadowAlertDialog;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TypingSettingsTest {
    private Context context;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        TypingOptions.rulePrefs(context).edit().clear().commit();
        TypingOptions.prefs(context).edit().clear().commit();
        LearnedTypos.prefs(context).edit().clear().commit();
        SpellBook.useCatalog(null);
        context.getSharedPreferences("spell_book", Context.MODE_PRIVATE).edit().clear().commit();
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

    @Test public void deletingAndRenamingDiscardOnlyTheRemovedSourcesUsage() {
        long now = System.currentTimeMillis();
        TypingOptions.addRule(context, "고ㅓ", "과");
        TypingOptions.addRule(context, "웬지", "왠지");
        LearnedTypos.recordAutoCorrection(context, "고ㅓ", now);
        LearnedTypos.recordAutoCorrection(context, "웬지", now);
        assertFalse(TypingOptions.editRule(context, "고ㅓ", "ㅎ", "과").ok());
        assertEquals(1, LearnedTypos.ruleUsage(context, "고ㅓ", now).total);
        assertTrue(TypingOptions.editRule(context, "고ㅓ", "웬지", "왠지").ok());
        assertEquals(0, LearnedTypos.ruleUsage(context, "고ㅓ", now).total);
        assertEquals(1, LearnedTypos.ruleUsage(context, "웬지", now).total);
        assertTrue(TypingOptions.removeRule(context, "웬지").ok());
        assertTrue(TypingOptions.addRule(context, "웬지", "왠지").ok());
        assertEquals(0, LearnedTypos.ruleUsage(context, "웬지", now).total);
        assertEquals(2, LearnedTypos.autoCorrectionTotal(context));
    }

    private CorrectionSettingsActivity open(Activity parent, int entry) {
        assertTrue(parent.findViewById(entry).performClick());
        Intent intent = shadowOf(parent).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(CorrectionSettingsActivity.class.getName(), intent.getComponent().getClassName());
        return Robolectric.buildActivity(CorrectionSettingsActivity.class, intent).setup().get();
    }

    private CorrectionSettingsActivity home() {
        SettingsActivity home = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        return open(home, R.id.tt_correction_entry);
    }

    private static AlertDialog dialog() {
        return (AlertDialog) ShadowAlertDialog.getLatestDialog();
    }

    private static void approve() {
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
    }

    @Test public void homeEntriesLeadToDistinctActivitiesAndOverviewOptionsPersist() {
        SettingsActivity host = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        assertNull(host.findViewById(R.id.tt_suggestions_switch));
        host.findViewById(R.id.tt_touch_calibrate_button).performClick();
        assertEquals(TouchCalibrationActivity.class.getName(),
                shadowOf(host).getNextStartedActivity().getComponent().getClassName());
        CorrectionSettingsActivity detail = open(host, R.id.tt_correction_entry);
        for (int id : new int[]{R.id.tt_suggestions_switch, R.id.tt_autocorrect_switch,
                R.id.tt_retype_switch, R.id.tt_spelling_switch}) {
            Switch toggle = detail.findViewById(id);
            assertTrue(toggle.isChecked());
            toggle.performClick();
            assertFalse(toggle.isChecked());
        }
        assertFalse(TypingOptions.suggestions(context));
        assertFalse(TypingOptions.autoCorrect(context));
        assertFalse(LearnedTypos.enabled(context));
        assertFalse(SpellBook.active(context));
        assertTrue(detail.findViewById(R.id.tt_correct_back).performClick());
        assertTrue(detail.isFinishing());
    }

    @Test public void rulesSupportValidationCreationRenamingDeletionAndIndependentSwitch() {
        CorrectionSettingsActivity detail = open(home(), R.id.tt_rules_entry);
        Switch enabled = detail.findViewById(R.id.tt_personal_switch);
        assertTrue(enabled.isChecked());
        enabled.performClick();
        assertFalse(TypingOptions.personalRulesEnabled(context));
        assertTrue(TypingOptions.autoCorrect(context));
        EditText from = detail.findViewById(R.id.tt_inline_from);
        EditText to = detail.findViewById(R.id.tt_inline_to);
        from.setText("ㅎ");
        to.setText("하");
        detail.findViewById(R.id.tt_rule_add_button).performClick();
        assertNotNull(from.getError());
        assertTrue(TypingOptions.rules(context).isEmpty());
        from.setText("고ㅓ");
        to.setText("과");
        detail.findViewById(R.id.tt_rule_add_button).performClick();
        assertEquals("과", TypingOptions.rules(context).get("고ㅓ"));
        detail.findViewById(R.id.tt_rule_edit_button).performClick();
        ((EditText) dialog().findViewById(R.id.tt_rule_from_field)).setText("웬지");
        ((EditText) dialog().findViewById(R.id.tt_rule_to_field)).setText("왠지");
        approve();
        assertEquals("왠지", TypingOptions.rules(context).get("웬지"));
        assertEquals(1, TypingOptions.ruleCount(context));
        detail.findViewById(R.id.tt_rule_delete_button).performClick();
        approve();
        assertTrue(TypingOptions.rules(context).isEmpty());
    }

    @Test public void learnedListSearchPromoteExcludeIncludeAndBulkDeleteUseStoredData() {
        assertTrue(LearnedTypos.observe(context, "웬지", "왠지"));
        assertTrue(LearnedTypos.observe(context, "고ㅓ", "과"));
        CorrectionSettingsActivity detail = open(home(), R.id.tt_learned_entry);
        EditText search = detail.findViewById(R.id.tt_correct_search);
        LinearLayout list = detail.findViewById(R.id.tt_correct_results);
        search.setText("왠지");
        assertEquals(1, list.getChildCount());
        assertTrue(list.findViewById(R.id.tt_learn_register).performClick());
        assertEquals("왠지", TypingOptions.rules(context).get("웬지"));
        search.setText("과");
        assertTrue(list.findViewById(R.id.tt_learn_ignore).performClick());
        assertEquals(0, LearnedTypos.count(context));
        assertFalse(LearnedTypos.observe(context, "고ㅓ", "과"));
        View excluded = detail.findViewById(R.id.tt_correct_excluded);
        excluded.performClick();
        LinearLayout manage = (LinearLayout) excluded.getParent();
        LinearLayout ignored = (LinearLayout) manage.getChildAt(1);
        assertTrue(ignored.getChildAt(0).performClick());
        assertTrue(LearnedTypos.observe(context, "고ㅓ", "과"));
        detail.findViewById(R.id.tt_clear_singles).performClick();
        approve();
        assertEquals(0, LearnedTypos.count(context));
        assertEquals(1, TypingOptions.ruleCount(context));
    }

    @Test public void catalogSearchesAllFormsFiltersAndRestoresDisabledEntries() {
        SpellBook.Match accepted = SpellBook.suggest(context, "되버렸");
        assertNotNull(accepted);
        SpellBook.accepted(context, accepted);
        SpellBook.undone(context, accepted);
        CorrectionSettingsActivity detail = open(home(), R.id.tt_spelling_entry);
        LinearLayout list = detail.findViewById(R.id.tt_correct_results);
        assertEquals(363, SpellBook.items(context).size());
        assertNotNull(detail.findViewById(R.id.tt_correct_more));
        EditText search = detail.findViewById(R.id.tt_correct_search);
        search.setText("되버렸");
        assertEquals(1, list.getChildCount());
        LinearLayout row = (LinearLayout) list.getChildAt(0);
        assertEquals("끄기", ((android.widget.Button) row.findViewById(R.id.tt_spell_toggle_row)).getText());
        assertEquals(0, SpellBook.summary(context).disabled);
        assertTrue(row.findViewById(R.id.tt_spell_forms).performClick());
        android.widget.TextView variants = dialog().findViewById(android.R.id.message);
        assertTrue(variants.getText().toString().contains("되버렸 → 돼버렸"));
        approve();
        assertTrue(row.findViewById(R.id.tt_spell_toggle_row).performClick());
        assertEquals(1, SpellBook.summary(context).disabled);
        search.setText("");
        detail.findViewById(R.id.tt_correct_off_only).performClick();
        assertEquals(1, list.getChildCount());
        assertEquals("켜기", ((android.widget.Button) list.findViewById(R.id.tt_spell_toggle_row)).getText());
        detail.findViewById(R.id.tt_correct_enable_all).performClick();
        approve();
        assertEquals(0, SpellBook.summary(context).disabled);
        assertFalse(detail.findViewById(R.id.tt_correct_enable_all).isEnabled());
        detail.findViewById(R.id.tt_filter_vowels).performClick();
        assertTrue(detail.findViewById(R.id.tt_filter_vowels).isSelected());
        assertTrue(list.getChildCount() > 0);
        detail.findViewById(R.id.tt_sort_alpha).performClick();
        detail.findViewById(R.id.tt_sort_alpha).performClick();
        assertTrue(((android.widget.Button) detail.findViewById(R.id.tt_sort_alpha))
                .getText().toString().contains("↓"));
    }

    @Test public void usageResetClearsCountsWithoutRemovingRulesOrSpellingChoices() {
        TypingOptions.addRule(context, "고ㅓ", "과");
        LearnedTypos.recordCompletedWord(context);
        LearnedTypos.recordAutoCorrection(context, "고ㅓ");
        SpellBook.Match match = SpellBook.suggest(context, "되요");
        assertNotNull(match);
        SpellBook.accepted(context, match);
        SpellBook.setEnabled(context, match.ruleIds.get(0), false);
        CorrectionSettingsActivity overview = home();
        CorrectionSettingsActivity rules = open(overview, R.id.tt_rules_entry);
        rules.findViewById(R.id.tt_correct_clear_hits).performClick();
        approve();
        assertEquals(1, TypingOptions.ruleCount(context));
        assertEquals(0, LearnedTypos.ruleUsage(context, "고ㅓ", System.currentTimeMillis()).total);
        CorrectionSettingsActivity spelling = open(overview, R.id.tt_spelling_entry);
        spelling.findViewById(R.id.tt_correct_clear_hits).performClick();
        approve();
        assertEquals(0, SpellBook.summary(context).accepted);
        assertEquals(1, SpellBook.summary(context).disabled);
    }

    @Test public void inlineDraftSurvivesFilteringAndRotationWithoutSavingEditorTextInViewState() {
        Intent intent = CorrectionSettingsActivity.intent(context, CorrectionSettingsActivity.Screen.RULES);
        org.robolectric.android.controller.ActivityController<CorrectionSettingsActivity> controller =
                Robolectric.buildActivity(CorrectionSettingsActivity.class, intent).setup();
        CorrectionSettingsActivity page = controller.get();
        EditText source = page.findViewById(R.id.tt_inline_from);
        EditText replacement = page.findViewById(R.id.tt_inline_to);
        source.setText("교졍");
        replacement.setText("교정");
        ((EditText) page.findViewById(R.id.tt_correct_search)).setText("다른");
        page.findViewById(R.id.tt_sort_total).performClick();
        assertFalse(source.isSaveEnabled());
        assertFalse(replacement.isSaveEnabled());
        controller.recreate();
        page = controller.get();
        assertEquals("교졍", ((EditText) page.findViewById(R.id.tt_inline_from)).getText().toString());
        assertEquals("교정", ((EditText) page.findViewById(R.id.tt_inline_to)).getText().toString());
        assertTrue(page.findViewById(R.id.tt_sort_total).isSelected());
        assertTrue(TypingOptions.rules(context).isEmpty());
    }

    @Test public void rulesOrderByStoredCountsAndOnlyDisplayedNumbersAreCapped() {
        assertEquals("999", CorrectionListStats.fmt(999));
        assertEquals("999+", CorrectionListStats.fmt(1000));
        assertEquals("999+", CorrectionListStats.fmt(1580));
        TypingOptions.addRule(context, "고ㅓ", "과");
        TypingOptions.addRule(context, "웬지", "왠지");
        LearnedTypos.recordAutoCorrection(context, "웬지");
        CorrectionSettingsActivity page = open(home(), R.id.tt_rules_entry);
        assertTrue(page.findViewById(R.id.tt_rule_edit_button).getContentDescription().toString().startsWith("웬지"));
        page.findViewById(R.id.tt_sort_recent).performClick();
        assertTrue(page.findViewById(R.id.tt_rule_edit_button).getContentDescription().toString().contains("아직 고친 적 없음"));
    }

    @Test public void originalDorokStatsShowOnlySupportedMonthlyRatesAndBreakRecentTiesByTotal() {
        assertTrue(CorrectionListStats.rateLine("자동 교정", 2, 199, 3, 250).contains("어절 199개 · 2번"));
        assertFalse(CorrectionListStats.rateLine("자동 교정", 2, 200, 3, 199).contains("지난달"));
        assertTrue(CorrectionListStats.rateLine("자동 교정", 2, 200, 3, 200).contains("지난달 15.0번 ↓"));
        long now = System.currentTimeMillis();
        int day = CorrectionListStats.day(now);
        CorrectionListStats.Usage x = new CorrectionListStats.Usage(1, 1001, now);
        CorrectionListStats.Usage y = new CorrectionListStats.Usage(1, 1002, now);
        assertTrue(CorrectionListStats.sortCmp(0, day, x, y, "가", "하") > 0);
        assertTrue(CorrectionListStats.sortCmp(1, day, x, y, "가", "하") < 0);
        assertTrue(x.line(day).contains("전체 999+번 · 오늘"));
    }

    @Test @Config(qualifiers = "ko-rKR-w411dp-h820dp-port-420dpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void renderRealCorrectionScreensAndExportWhenRequested() throws IOException {
        // Synthetic test data only. Real installations start with empty personal and learned lists.
        LearnedTypos.observe(context, "웬지", "왠지");
        LearnedTypos.observe(context, "고ㅓ", "과");
        LearnedTypos.observe(context, "고ㅓ", "과");
        String[][] sampleRules = {{"정돈햇다", "정돈했다"}, {"적엇다", "적었다"}, {"돌아왓다", "돌아왔다"},
                {"작업햇다", "작업했다"}, {"불럿다", "불렀다"}, {"펼쳣다", "펼쳤다"}, {"읽엇다", "읽었다"},
                {"그렷다", "그렸다"}, {"치웟다", "치웠다"}, {"씻엇다", "씻었다"}, {"지웟다", "지웠다"},
                {"돌봣다", "돌봤다"}, {"찾앗다", "찾았다"}};
        for (String[] rule : sampleRules) assertTrue(TypingOptions.addRule(context, rule[0], rule[1]).ok());
        for (int i = 0; i < 3; i++) {
            LearnedTypos.recordCompletedWord(context);
            LearnedTypos.recordAutoCorrection(context, sampleRules[i][0]);
        }
        CorrectionSettingsActivity overview = home();
        render(overview, "correction-overview.png", false);
        render(open(overview, R.id.tt_learned_entry), "correction-learned.png", false);
        CorrectionSettingsActivity rules = open(overview, R.id.tt_rules_entry);
        render(rules, "correction-rules.png", false);
        render(rules, "correction-rules-bottom.png", true);
        render(open(overview, R.id.tt_spelling_entry), "correction-spelling.png", false);
    }

    private static void render(Activity activity, String name, boolean bottom) throws IOException {
        View page = ((FrameLayout) activity.findViewById(android.R.id.content)).getChildAt(0);
        int width = Math.round(411 * activity.getResources().getDisplayMetrics().density);
        int height = Math.round(820 * activity.getResources().getDisplayMetrics().density);
        page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, width, height);
        if (bottom) {
            android.widget.ScrollView scroll = (android.widget.ScrollView) page;
            scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
            assertTrue("Lower rules must be visible", scroll.getScrollY() > 0);
        }
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(image);
            if (bottom) {
                android.widget.ScrollView scroll = (android.widget.ScrollView) page;
                View child = scroll.getChildAt(0);
                // Capturing a root ScrollView directly omits its parent's scroll translation.
                // Composite its real content at the same offset as an on-screen viewport.
                canvas.drawColor(((android.graphics.drawable.ColorDrawable) scroll.getBackground()).getColor());
                canvas.save();
                canvas.clipRect(0, 0, width, height);
                canvas.translate(child.getLeft() - scroll.getScrollX(), child.getTop() - scroll.getScrollY());
                child.draw(canvas);
                canvas.restore();
                android.graphics.Rect footer = locationInViewport(scroll, activity.findViewById(R.id.tt_correct_clear_hits));
                android.graphics.Rect header = locationInViewport(scroll, activity.findViewById(R.id.tt_correct_back));
                assertTrue("Footer is within bottom capture", footer.top >= 0 && footer.bottom <= height);
                assertTrue("Header must be outside bottom capture", header.bottom <= 0);
            } else page.draw(canvas);
            for (int x : new int[]{1, width - 2}) for (int y : new int[]{1, height - 2})
                assertEquals("Opaque viewport at " + x + "," + y, 255, android.graphics.Color.alpha(image.getPixel(x, y)));
            String destination = System.getenv("TT_KEYBOARD_PREVIEW_DIR");
            if (destination == null || destination.isEmpty()) return;
            Path folder = Files.createDirectories(Paths.get(destination));
            try (OutputStream file = Files.newOutputStream(folder.resolve(name))) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, file));
            }
        } finally {
            image.recycle();
        }
    }

    private static android.graphics.Rect locationInViewport(android.widget.ScrollView scroll, View child) {
        android.graphics.Rect bounds = new android.graphics.Rect(0, 0, child.getWidth(), child.getHeight());
        scroll.offsetDescendantRectToMyCoords(child, bounds);
        bounds.offset(-scroll.getScrollX(), -scroll.getScrollY());
        return bounds;
    }
}
