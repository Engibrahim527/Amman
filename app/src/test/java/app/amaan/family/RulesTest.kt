package app.amaan.family

import app.amaan.family.child.ChildCore
import app.amaan.family.core.LockReason
import app.amaan.family.core.Prefs
import app.amaan.family.core.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    private val night = Rules(bedtimeEnabled = true, bedStart = 21 * 60, bedEnd = 7 * 60)

    @Test fun bedtimeCrossingMidnight() {
        assertTrue(ChildCore.inBedtime(night, 22 * 60))
        assertTrue(ChildCore.inBedtime(night, 0))
        assertTrue(ChildCore.inBedtime(night, 6 * 60 + 59))
        assertFalse(ChildCore.inBedtime(night, 7 * 60))
        assertFalse(ChildCore.inBedtime(night, 12 * 60))
        assertFalse(ChildCore.inBedtime(night, 20 * 60 + 59))
    }

    @Test fun bedtimeSameDayAndDisabled() {
        val nap = Rules(bedtimeEnabled = true, bedStart = 13 * 60, bedEnd = 15 * 60)
        assertTrue(ChildCore.inBedtime(nap, 14 * 60))
        assertFalse(ChildCore.inBedtime(nap, 15 * 60))
        assertFalse(ChildCore.inBedtime(night.copy(bedtimeEnabled = false), 23 * 60))
    }

    @Test fun remainingWithLimitAndBonus() {
        val r = Rules(dailyLimitMin = 120)
        assertEquals(-1, ChildCore.remaining(Rules(), 500))
        assertEquals(20, ChildCore.remaining(r, 100))
        assertEquals(0, ChildCore.remaining(r, 150))
        val withBonus = r.copy(bonusMin = 30, bonusDay = Prefs.today())
        assertEquals(50, ChildCore.remaining(withBonus, 100))
        val oldBonus = r.copy(bonusMin = 30, bonusDay = "2000-01-01") // yesterday's bonus doesn't count
        assertEquals(20, ChildCore.remaining(oldBonus, 100))
    }

    @Test fun evaluatePriorities() {
        val now = System.currentTimeMillis()
        val limitHit = Rules(dailyLimitMin = 60)
        assertEquals(LockReason.LIMIT, ChildCore.evaluate(limitHit, 60, now))
        assertEquals(LockReason.NONE, ChildCore.evaluate(limitHit, 59, now))
        // Parent unlock pauses the limit...
        assertEquals(LockReason.NONE, ChildCore.evaluate(limitHit.copy(overrideUntil = now + 1000), 999, now))
        // ...but a manual lock always wins.
        assertEquals(LockReason.MANUAL,
            ChildCore.evaluate(limitHit.copy(manualLock = true, overrideUntil = now + 1000), 0, now))
        assertEquals(LockReason.NONE, ChildCore.evaluate(Rules(), 10_000, now))
    }
}
