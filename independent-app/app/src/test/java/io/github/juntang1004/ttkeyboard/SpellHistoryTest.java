package io.github.juntang1004.ttkeyboard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** JVM tests of the per-rule 30-day history encoding. */
public class SpellHistoryTest {
    @Test
    public void addsAndPrunesDays() {
        long today = 20000;
        String h = SpellBook.addDay("", today);
        assertEquals("20000:1", h);
        h = SpellBook.addDay(h, today);
        h = SpellBook.addDay(h, today + 1);
        assertEquals("20001:1;20000:2", h);
        int[] days = SpellBook.daily(h, today + 1);
        assertEquals(1, days[0]);
        assertEquals(2, days[1]);
        // Entries 30 or more days old are dropped on the next write.
        assertEquals("20030:1;20001:1", SpellBook.addDay(h, today + 30));
        assertEquals("20031:1", SpellBook.addDay(h, today + 31));
        assertEquals(2, SpellBook.daily(h, today + 29)[29]);
    }

    @Test
    public void toleratesCorruptOrFutureEntries() {
        int[] days = SpellBook.daily("x;5;20000:abc;20005:3;19999:-2;20000:4", 20000);
        int[] expected = new int[SpellBook.HISTORY_DAYS];
        expected[0] = 4;
        assertArrayEquals(expected, days);
        assertArrayEquals(new int[SpellBook.HISTORY_DAYS], SpellBook.daily(null, 1));
    }
}
