package com.jarvis.autonomous.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 1.28.5 (NS-6) — ChainFailureSurfacer day math. Pure JVM: the
 * notification + chat post need Android and are covered by the
 * phone checks (NS-6 in APP_NOTES.md), not here. What matters
 * here is the once-per-day gate: same local day → no second
 * notice, next local day → notice again.
 */
class ChainFailureSurfacerTest {

    private fun localTime(year: Int, month: Int, day: Int, hour: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun sameLocalDayHasSameKey() {
        val morning = localTime(2026, Calendar.DECEMBER, 5, 9)
        val night = localTime(2026, Calendar.DECEMBER, 5, 23)
        assertEquals(
            ChainFailureSurfacer.dayKey(morning),
            ChainFailureSurfacer.dayKey(night)
        )
    }

    @Test
    fun nextLocalDayHasDifferentKey() {
        val today = localTime(2026, Calendar.DECEMBER, 5, 9)
        val tomorrow = localTime(2026, Calendar.DECEMBER, 6, 9)
        assertNotEquals(
            ChainFailureSurfacer.dayKey(today),
            ChainFailureSurfacer.dayKey(tomorrow)
        )
    }

    @Test
    fun yearBoundaryHasDifferentKey() {
        val dec31 = localTime(2026, Calendar.DECEMBER, 31, 23)
        val jan1 = localTime(2027, Calendar.JANUARY, 1, 1)
        assertNotEquals(
            ChainFailureSurfacer.dayKey(dec31),
            ChainFailureSurfacer.dayKey(jan1)
        )
    }

    @Test
    fun shouldNotifyOnlyWhenDayDiffers() {
        val today = ChainFailureSurfacer.dayKey(localTime(2026, Calendar.DECEMBER, 5, 12))
        // Never notified yet → notify.
        assertTrue(ChainFailureSurfacer.shouldNotify(-1L, today))
        // Already notified today → silent.
        assertFalse(ChainFailureSurfacer.shouldNotify(today, today))
        // Notified yesterday → notify again.
        val yesterday = ChainFailureSurfacer.dayKey(localTime(2026, Calendar.DECEMBER, 4, 12))
        assertTrue(ChainFailureSurfacer.shouldNotify(yesterday, today))
    }
}
