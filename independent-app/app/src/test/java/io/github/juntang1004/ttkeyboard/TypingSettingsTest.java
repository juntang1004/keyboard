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

    private CorrectionSettingsActivity home() {
        SettingsActivity setup = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        assertTrue(setup.findViewById(R.id.tt_correction_entry).performClick());
        Intent intent = shadowOf(setup).getNextStartedActivity();
        assertEquals(CorrectionSettingsActivity.class.getName(), intent.getComponent().getClassName());
        return Robolectric.buildActivity(CorrectionSettingsActivity.class, intent).setup().get();
    }

    @Test public void overviewSwitchesPersistAndPagesReturnToOverview() {
        CorrectionSettingsActivity page = home();
        for (String label : new String[]{"오타 제안", "ㅊ·ㅍ·ㅠ·ㅜ 오타 자동 교정", "자동 학습", "맞춤법 제안", "맞춤법 자동 교정"}) {
            SettingsTestViews.click(page, label);
        }
        assertFalse(TypingOptions.suggestions(context));
        assertFalse(TypingOptions.autoCorrect(context));
        assertFalse(LearnedTypos.enabled(context));
        assertFalse(SpellBook.active(context));
        assertFalse(SpellBook.automatic(context));
        SettingsTestViews.click(page, "자동 교정");
        SettingsTestViews.click(page, "나의 목록");
        SettingsTestViews.click(page, "나의 규칙 자동 적용");
        assertFalse(TypingOptions.personalRulesEnabled(context));
        page.onBackPressed();
        assertEquals("오타 제안 · 자동 교정", page.getTitle());
        page.onBackPressed();
        assertTrue(page.isFinishing());
    }

    @Test public void ruleEntryUsesOriginalValidationAndSupportsReplacingAndDeleting() {
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "자동 교정");
        SettingsTestViews.click(page, "나의 목록");
        EditText from = SettingsTestViews.field(page, "오타");
        EditText to = SettingsTestViews.field(page, "바꿀 말");
        from.setText("ㅎ"); to.setText("하");
        SettingsTestViews.click(page, "등록");
        assertEquals(0, TypingOptions.ruleCount(context));
        from.setText("고ㅓ"); to.setText("과");
        SettingsTestViews.click(page, "등록");
        assertEquals("과", TypingOptions.rules(context).get("고ㅓ"));
        from.setText("고ㅓ"); to.setText("곽");
        SettingsTestViews.click(page, "등록");
        assertEquals("곽", TypingOptions.rules(context).get("고ㅓ"));
        SettingsTestViews.click(page, "삭제");
        assertEquals(0, TypingOptions.ruleCount(context));
    }

    @Test public void recommendationsAreEnabledByDefaultAndToggledWithoutChangingPersonalRules() {
        java.util.Set<String> sources = new java.util.HashSet<>();
        for (RecommendedCorrections.Group group : RecommendedCorrections.GROUPS) {
            for (RecommendedCorrections.Pair pair : group.pairs) {
                assertTrue(pair.from, SettingsUi.hasLoneJamo(pair.from));
                assertFalse(pair.to, SettingsUi.hasLoneJamo(pair.to));
                assertTrue(pair.from, sources.add(pair.from));
            }
        }
        assertEquals(212, sources.size());
        assertFalse(sources.contains("교저우이것도"));
        assertFalse(sources.contains("아지구하지마"));
        assertFalse(sources.contains("목ㄱ"));
        assertFalse(sources.contains("개추드림"));
        assertTrue(TypingOptions.addRule(context, "보ㅓ", "봐").ok());
        assertTrue(TypingOptions.addRule(context, "고ㅓ", "곽").ok());
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "자동 교정");
        View personal = SettingsTestViews.find(page, "나의 목록");
        assertTrue(personal.isSelected());
        assertSame(personal, ((LinearLayout) personal.getParent()).getChildAt(0));
        SettingsTestViews.click(page, "추천 목록");
        assertTrue(SettingsTestViews.find(page, "추천 목록").isSelected());
        assertFalse(SettingsTestViews.find(page, "나의 목록").isSelected());
        assertEquals(2, TypingOptions.ruleCount(context));
        SettingsTestViews.click(page, "ㅏ 대신 ㅓ 펼치기");
        View expanded = SettingsTestViews.find(page, "호ㅓ  →  화 제외");
        assertNotNull(expanded);
        assertNotNull(((View) expanded.getParent().getParent()).getBackground());
        assertNotNull(SettingsTestViews.find(page, "고ㅓ  →  과 제외"));
        SettingsTestViews.click(page, "보ㅓ  →  봐 제외");
        assertTrue(TypingOptions.excludedRecommendations(context).contains("보ㅓ"));
        assertNotNull(SettingsTestViews.find(page, "보ㅓ  →  봐 등록"));
        SettingsTestViews.field(page, "검색").setText("후ㅐ");
        SettingsTestViews.click(page, "후ㅐ  →  훼 제외");
        assertTrue(TypingOptions.excludedRecommendations(context).contains("후ㅐ"));
        SettingsTestViews.click(page, "후ㅐ  →  훼 등록");
        assertFalse(TypingOptions.excludedRecommendations(context).contains("후ㅐ"));
        assertEquals(2, TypingOptions.ruleCount(context));
        assertEquals("봐", TypingOptions.rules(context).get("보ㅓ"));
        assertEquals("곽", TypingOptions.rules(context).get("고ㅓ"));
        assertNotNull(SettingsTestViews.find(page, "후ㅐ  →  훼 제외"));
        SettingsTestViews.click(page, "나의 목록");
        assertTrue(SettingsTestViews.find(page, "나의 목록").isSelected());
        assertEquals("", SettingsTestViews.field(page, "검색").getText().toString());
        assertNull(SettingsTestViews.find(page, "후ㅐ  →  훼"));
        SettingsTestViews.click(page, "추천 목록");
        assertEquals("후ㅐ", SettingsTestViews.field(page, "검색").getText().toString());
    }

    @Test public void learnedListSearchPromoteIgnoreRestoreAndBulkDeleteUseStoredPairs() {
        LearnedTypos.observe(context, "계석", "계속");
        LearnedTypos.observe(context, "가록", "기록");
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "자동 학습한 오타");
        assertNotNull(SettingsTestViews.find(page, "한 번 고친 오타 보기 (2개)"));
        assertNull(SettingsTestViews.find(page, "가록  →  기록"));
        SettingsTestViews.field(page, "검색").setText("계속");
        SettingsTestViews.click(page, "등록");
        assertEquals("계속", TypingOptions.rules(context).get("계석"));
        SettingsTestViews.field(page, "검색").setText("기록");
        SettingsTestViews.click(page, "가록  →  기록 관리");
        selectLearnedMenu(1);
        assertFalse(LearnedTypos.observe(context, "가록", "기록"));
        SettingsTestViews.click(page, "학습 목록 관리");
        selectLearnedMenu(0);
        assertNotNull(SettingsTestViews.find(page, "가록  →  기록"));
        SettingsTestViews.click(page, "무시 목록에서 빼기");
        assertTrue(LearnedTypos.observe(context, "가록", "기록"));
        page.onBackPressed();
        SettingsTestViews.click(page, "자동 학습한 오타");
        SettingsTestViews.click(page, "학습 목록 관리");
        selectLearnedMenu(1);
        SettingsTestViews.approve();
        assertEquals(0, LearnedTypos.count(context));
        assertEquals(1, TypingOptions.ruleCount(context));
    }

    private static void selectLearnedMenu(int position) {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        android.widget.ListView items = dialog.getListView();
        assertTrue(items.performItemClick(null, position, items.getAdapter().getItemId(position)));
    }

    @Test public void oppositeLearnedPairsAppearAsSeparateDirectedRows() {
        assertTrue(LearnedTypos.observe(context, "것듀", "것도"));
        assertTrue(LearnedTypos.observe(context, "것도", "것듀"));
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "자동 학습한 오타");
        SettingsTestViews.click(page, "한 번 고친 오타 보기 (2개)");
        assertNotNull(SettingsTestViews.find(page, "것듀  →  것도"));
        assertNotNull(SettingsTestViews.find(page, "것도  →  것듀"));
        assertNull(SettingsTestViews.find(page, "방향 확인"));
    }

    @Test public void spellingSearchIncludesAllFormsAndSupportsFiltersAndUndoingAnOptOut() {
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "맞춤법 목록");
        assertEquals(363, SpellBook.items(context).size());
        assertNull(SettingsTestViews.find(page, "맞춤법 자동 교정"));
        View root = ((FrameLayout) page.findViewById(android.R.id.content)).getChildAt(0);
        View scroll = (View) root.getTag();
        View clear = SettingsTestViews.find(page, "맞춤법 기록 지우기");
        LinearLayout body = (LinearLayout) scroll.getParent();
        assertTrue(body.indexOfChild((View) clear.getParent()) < body.indexOfChild(scroll));
        SettingsTestViews.field(page, "검색 (예: 되요, 베개)").setText("되버렸");
        SettingsTestViews.click(page, "끄기");
        assertEquals(1, SpellBook.summary(context).disabled);
        SettingsTestViews.click(page, "꺼진 것만");
        assertNotNull(SettingsTestViews.find(page, "켜기"));
        SettingsTestViews.click(page, "꺼진 항목 모두 다시 켜기 (1개)");
        assertEquals(0, SpellBook.summary(context).disabled);
        assertNull(SettingsTestViews.find(page, "꺼진 항목 모두 다시 켜기 (1개)"));
        SettingsTestViews.click(page, "ㅔ·ㅐ");
        SettingsTestViews.click(page, "가나다 ▲");
        SettingsTestViews.click(page, "가나다 ▲");
        assertNotNull(SettingsTestViews.find(page, "가나다 ▼"));
    }

    @Test public void clearingUsagePreservesRulesAndDisabledSpellings() {
        TypingOptions.addRule(context, "고ㅓ", "과");
        LearnedTypos.recordAutoCorrection(context, "고ㅓ");
        SpellBook.Match match = SpellBook.suggest(context, "되요");
        SpellBook.accepted(context, match);
        SpellBook.setEnabled(context, match.ruleIds.get(0), false);
        CorrectionSettingsActivity page = home();
        SettingsTestViews.click(page, "자동 교정");
        SettingsTestViews.click(page, "나의 목록");
        SettingsTestViews.click(page, "자동 교정 기록 지우기");
        SettingsTestViews.approve();
        assertEquals(1, TypingOptions.ruleCount(context));
        assertEquals(0, LearnedTypos.ruleUsage(context, "고ㅓ", System.currentTimeMillis()).total);
        page.onBackPressed();
        SettingsTestViews.click(page, "맞춤법 목록");
        SettingsTestViews.click(page, "맞춤법 기록 지우기");
        SettingsTestViews.approve();
        assertEquals(0, SpellBook.summary(context).accepted);
        assertEquals(1, SpellBook.summary(context).disabled);
    }

    @Test public void draftSurvivesFilteringAndRotationOnlyInProcessMemory() {
        Intent intent = SettingsUi.intent(context, "typo_rules");
        org.robolectric.android.controller.ActivityController<CorrectionSettingsActivity> controller =
                Robolectric.buildActivity(CorrectionSettingsActivity.class, intent).setup();
        CorrectionSettingsActivity page = controller.get();
        SettingsTestViews.click(page, "나의 목록");
        SettingsTestViews.field(page, "오타").setText("교졍");
        SettingsTestViews.field(page, "바꿀 말").setText("교정");
        SettingsTestViews.field(page, "검색").setText("다른");
        SettingsTestViews.click(page, "전체 ▼");
        controller.recreate();
        page = controller.get();
        assertFalse(SettingsTestViews.field(page, "오타").isSaveEnabled());
        assertEquals("교졍", SettingsTestViews.field(page, "오타").getText().toString());
        assertEquals("교정", SettingsTestViews.field(page, "바꿀 말").getText().toString());
        assertTrue(TypingOptions.rules(context).isEmpty());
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
        LearnedTypos.observe(context, "계석", "계속");
        LearnedTypos.observe(context, "계석", "계속");
        LearnedTypos.observe(context, "가록", "기록");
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
        SettingsTestViews.click(overview, "자동 학습한 오타");
        render(overview, "correction-learned.png", false);
        overview.onBackPressed();
        SettingsTestViews.click(overview, "자동 교정");
        CorrectionSettingsActivity rules = overview;
        SettingsTestViews.click(rules, "추천 목록");
        render(rules, "correction-recommendations.png", false);
        SettingsTestViews.click(rules, "ㅏ 대신 ㅓ 펼치기");
        SettingsTestViews.click(rules, "보ㅓ  →  봐 제외");
        render(rules, "correction-recommendations-expanded.png", false);
        SettingsTestViews.click(rules, "나의 목록");
        render(rules, "correction-rules.png", false);
        render(rules, "correction-rules-bottom.png", true);
        overview.onBackPressed();
        SettingsTestViews.click(overview, "맞춤법 목록");
        render(overview, "correction-spelling.png", false);
    }

    private static void render(Activity activity, String name, boolean bottom) throws IOException {
        View page = ((FrameLayout) activity.findViewById(android.R.id.content)).getChildAt(0);
        int width = Math.round(411 * activity.getResources().getDisplayMetrics().density);
        int height = Math.round(820 * activity.getResources().getDisplayMetrics().density);
        page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, width, height);
        if (bottom) {
            android.widget.ScrollView scroll = (android.widget.ScrollView) page.getTag();
            scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
            assertTrue("Lower rules must be visible", scroll.getScrollY() > 0);
        }
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(image);
            android.os.Looper main = android.os.Looper.getMainLooper();
            org.robolectric.Shadows.shadowOf(main).idleFor(java.time.Duration.ofMillis(300));
            ((android.view.ViewGroup) page).getChildAt(0).animate().cancel();
            ((android.view.ViewGroup) page).getChildAt(0).setAlpha(1);
            page.draw(canvas);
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
