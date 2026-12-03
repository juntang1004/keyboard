package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.LongSupplier;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SpellBookTest {
    private Context context;
    private final LongSupplier realClock = SpellBook.clock;
    private long now;

    @Before
    public void setup() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("spell_book", Context.MODE_PRIVATE).edit().clear().commit();
        now = at(2026, 12, 2);
        SpellBook.clock = () -> now;
    }

    @After
    public void restoreClock() {
        SpellBook.clock = realClock;
    }

    private static long at(int year, int month, int day) {
        return LocalDateTime.of(year, month, day, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    @Test
    public void listsBundledCatalog() {
        List<SpellBook.Item> items = SpellBook.items(context);
        assertEquals(429, items.size());
        SpellBook.Item first = items.get(0);
        assertEquals("됬", first.id);
        assertEquals("됬다 → 됐다", first.display);
        assertEquals("일반", first.category);
        assertEquals('s', first.mode);
        assertEquals("됬", first.wrong);
        assertEquals("됐", first.right);
        assertEquals("됬 → 됐", first.example);
        SpellBook.Summary summary = SpellBook.summary(context);
        assertEquals(429, summary.total);
        assertEquals(429, summary.enabled);
        assertEquals(0, summary.disabled);
    }

    @Test
    public void movingShipWordsPreservesAnExistingOptOutAndAllowsIndividualChanges() {
        String legacy = "{리더|파트너|멤버|스폰서|인턴|챔피언}쉽";
        SpellBook.setEnabled(context, legacy, false);
        SpellBook.useCatalog(null);
        SpellBook.items(context);
        assertNull(SpellBook.suggest(context, "리더쉽"));
        assertNull(SpellBook.suggest(context, "파트너쉽"));
        assertNull(SpellBook.suggest(context, "멤버쉽"));
        SpellBook.setEnabled(context, "파트너쉽", true);
        assertEquals("파트너십", SpellBook.suggest(context, "파트너쉽").replacement);
        assertNull(SpellBook.suggest(context, "멤버쉽"));
    }

    @Test
    public void suggestsAndRespectsSwitches() {
        SpellBook.Match m = SpellBook.suggest(context, "안됬다");
        assertNotNull(m);
        assertEquals("안됬다", m.original);
        assertEquals("안됐다", m.replacement);
        assertEquals(List.of("됬"), m.ruleIds);
        assertNull(SpellBook.suggest(context, "안녕하세요"));

        SpellBook.setActive(context, false);
        assertFalse(SpellBook.active(context));
        assertNull(SpellBook.suggest(context, "안됬다"));
        SpellBook.setActive(context, true);

        SpellBook.setEnabled(context, "됬", false);
        assertFalse(SpellBook.enabled(context, "됬"));
        assertNull(SpellBook.suggest(context, "안됬다"));
        assertEquals(1, SpellBook.summary(context).disabled);
        SpellBook.setEnabled(context, "됬", true);
        assertNotNull(SpellBook.suggest(context, "안됬다"));
    }

    @Test
    public void acceptedCountsPerRuleAndMonth() {
        SpellBook.Match m = SpellBook.suggest(context, "안됬다");
        for (int i = 0; i < 4; i++) SpellBook.countedWord(context);
        SpellBook.accepted(context, m);
        SpellBook.Stats stats = SpellBook.stats(context, "됬");
        assertEquals(1, stats.accepted);
        assertEquals(now, stats.lastAcceptedMillis);
        assertTrue(stats.enabled);
        SpellBook.Month month = SpellBook.month(context);
        assertEquals("2026-12", month.yearMonth);
        assertEquals(1, month.accepted);
        assertEquals(4, month.words);
        assertEquals(250.0, month.perThousand, 1e-9);
        assertEquals(1, SpellBook.summary(context).accepted);

        now = at(2027, 1, 5);
        SpellBook.countedWord(context);
        List<SpellBook.Month> months = SpellBook.months(context);
        assertEquals(2, months.size());
        assertEquals("2027-01", months.get(0).yearMonth);
        assertEquals(0, months.get(0).accepted);
        assertEquals(1, months.get(0).words);
        assertEquals("2026-12", months.get(1).yearMonth);

        SpellBook.clearStats(context);
        assertEquals(0, SpellBook.stats(context, "됬").accepted);
        assertEquals(0, SpellBook.stats(context, "됬").last30);
        assertEquals(0, SpellBook.stats(context, "됬").lastAcceptedMillis);
        // Word denominators survive; accepted numerators are cleared.
        months = SpellBook.months(context);
        assertEquals(2, months.size());
        assertEquals(1, months.get(0).words);
        assertEquals(4, months.get(1).words);
        assertEquals(0, months.get(1).accepted);
        assertEquals(0.0, months.get(1).perThousand, 0);
    }

    @Test
    public void lastThirtyDaysHistory() {
        SpellBook.Match m = SpellBook.suggest(context, "안됬다");
        SpellBook.accepted(context, m);
        now = at(2026, 12, 3);
        SpellBook.accepted(context, m);
        SpellBook.accepted(context, m);
        SpellBook.Stats stats = SpellBook.stats(context, "됬");
        assertEquals(3, stats.accepted);
        assertEquals(3, stats.last30);
        assertEquals(2, stats.daily[0]);
        assertEquals(1, stats.daily[1]);
        assertEquals(SpellBook.HISTORY_DAYS, stats.daily.length);
        assertEquals(3, SpellBook.summary(context).last30);

        now = at(2027, 1, 1); // 29 days after 12-03: still inside, 12-02 is 30 days old and drops out
        stats = SpellBook.stats(context, "됬");
        assertEquals(2, stats.last30);
        assertEquals(2, stats.daily[29]);
        now = at(2027, 1, 2);
        assertEquals(0, SpellBook.stats(context, "됬").last30);
        assertEquals(3, SpellBook.stats(context, "됬").accepted);
    }

    @Test
    public void undoCountsWithoutChangingExplicitOrLegacySwitches() {
        SpellBook.Match m = SpellBook.suggest(context, "안됬다");
        SpellBook.accepted(context, m);
        SpellBook.undone(context, m);
        SpellBook.Stats stats = SpellBook.stats(context, "됬");
        assertEquals(1, stats.undone);
        assertEquals(1, stats.accepted);
        assertTrue(stats.enabled);
        assertFalse(stats.autoDisabled);
        assertNotNull(SpellBook.suggest(context, "안됬다"));
        assertEquals(0, SpellBook.summary(context).autoDisabled);
        SpellBook.setEnabled(context, "되요", false);
        context.getSharedPreferences("spell_book", Context.MODE_PRIVATE).edit()
                .putBoolean("off.됬", true).putBoolean("auto.됬", true).commit();
        SpellBook.undone(context, m);
        assertEquals(2, SpellBook.stats(context, "됬").undone);
        assertTrue(SpellBook.autoDisabled(context, "됬"));
        assertFalse(SpellBook.enabled(context, "되요"));
        assertNull(SpellBook.suggest(context, "안됬다"));
        SpellBook.clearStats(context);
        assertFalse(SpellBook.enabled(context, "됬"));
        assertFalse(SpellBook.enabled(context, "되요"));
        SpellBook.enableAll(context);
        assertTrue(SpellBook.enabled(context, "됬"));
        assertTrue(SpellBook.enabled(context, "되요"));
        assertFalse(SpellBook.autoDisabled(context, "됬"));
        assertNotNull(SpellBook.suggest(context, "안됬다"));
    }

    @Test
    public void nullMatchesAreIgnored() {
        SpellBook.accepted(context, null);
        SpellBook.undone(context, null);
        assertNull(SpellBook.suggest(context, null));
        assertNull(SpellBook.suggest(context, ""));
        assertEquals(0, SpellBook.summary(context).accepted);
    }
}
