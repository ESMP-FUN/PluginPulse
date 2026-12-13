package io.github.darkstarworks.pluginpulse.engine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CheckScheduleTest {

    private static final long HOUR = 3_600_000L;

    @Test
    void successWaitsOneInterval() {
        CheckSchedule s = new CheckSchedule(6 * HOUR, 0L);
        assertTrue(s.due(0L));
        s.succeeded(1_000L);
        assertFalse(s.due(1_000L + 6 * HOUR - 1));
        assertTrue(s.due(1_000L + 6 * HOUR));
    }

    @Test
    void failuresDoubleTheWaitUpToADay() {
        CheckSchedule s = new CheckSchedule(6 * HOUR, 0L);
        assertTrue(s.failed(0L, 0L));
        assertEquals(6 * HOUR, s.nextDueMs());
        assertFalse(s.failed(0L, 0L));
        assertEquals(12 * HOUR, s.nextDueMs());
        s.failed(0L, 0L);
        assertEquals(24 * HOUR, s.nextDueMs());
        for (int i = 0; i < 100; i++) s.failed(0L, 0L);
        assertEquals(24 * HOUR, s.nextDueMs());
        s.succeeded(0L);
        assertEquals(0, s.failures());
        assertTrue(s.failed(0L, 0L));
    }

    @Test
    void aLongIntervalIsItsOwnCap() {
        CheckSchedule s = new CheckSchedule(48 * HOUR, 0L);
        s.failed(0L, 0L);
        s.failed(0L, 0L);
        assertEquals(48 * HOUR, s.nextDueMs());
    }

    @Test
    void theSitesOwnWaitIsKept() {
        CheckSchedule s = new CheckSchedule(HOUR / 4, 0L);
        s.failed(0L, 5 * HOUR);
        assertEquals(5 * HOUR, s.nextDueMs());
    }

    @Test
    void aSiteThatIsAlwaysDownIsAskedRarely() {
        CheckSchedule s = new CheckSchedule(HOUR / 4, 0L);
        int asked = 0;
        for (long now = 0; now < 7 * 24 * HOUR; now += 60_000L) {
            if (s.due(now)) {
                asked++;
                s.failed(now, 0L);
            }
        }
        // 15 minutes, 30, 1 hour, 2, 4, 8, 16, then once a day: 14 in a week instead of 672.
        assertTrue(asked <= 14, "asked " + asked);
    }

    @Test
    void waitTextReadsNaturally() {
        assertEquals("15 minutes", UpdateEngine.waitText(15 * 60_000L));
        assertEquals("1 minute", UpdateEngine.waitText(10_000L));
        assertEquals("6 hours", UpdateEngine.waitText(6 * HOUR));
    }
}
