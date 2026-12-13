package app.jarvis.android.learn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgesTest {
    private fun uses(vararg at: Pair<Int, Int>) = IntArray(24).also { a -> at.forEach { (h, n) -> a[h] += n } }

    @Test
    fun fitsWhenMostUseIsNearThisHour() {
        val all = mapOf("app:youtube" to uses(21 to 4, 22 to 1), "torch:on" to uses(7 to 3, 22 to 1))
        assertEquals(listOf("app:youtube"), Nudges.fitting(all, emptyMap(), 21, weekend = false))
        // At 22 the YouTube uses (21-22) and the torch's single late use are both within the hour.
        assertEquals(listOf("app:youtube"), Nudges.fitting(all, emptyMap(), 22, weekend = false))
    }

    @Test
    fun midnightWrapsAround() {
        assertEquals(3, Nudges.nearHour(uses(23 to 1, 0 to 1, 1 to 1), 0))
        assertEquals(2, Nudges.nearHour(uses(23 to 1, 0 to 1), 23))
    }

    @Test
    fun weekendHabitsDontShowOnWeekdays() {
        val all = mapOf("app:netflix" to uses(11 to 4))
        val weekend = mapOf("app:netflix" to uses(11 to 4))
        assertEquals(listOf("app:netflix"), Nudges.fitting(all, weekend, 11, weekend = true))
        // All of its use was on weekends: nothing to suggest on a weekday.
        assertTrue(Nudges.fitting(all, weekend, 11, weekend = false).isEmpty())
    }

    @Test
    fun rarelyUsedOrScatteredIsIgnored() {
        assertTrue(Nudges.fitting(mapOf("battery" to uses(9 to 1)), emptyMap(), 9, false).isEmpty())
        assertTrue(Nudges.fitting(mapOf("time" to uses(1 to 2, 8 to 2, 15 to 2, 20 to 2)), emptyMap(), 8, false).isEmpty())
    }

    @Test
    fun suggestionsAreOfferedOnceInAWhile() {
        val line = Nudges.suggestion(listOf("a", "b"), { "do $it" }, { it == "a" })
        assertEquals("Around now you usually do b. Want me to?", line)
        assertNull(Nudges.suggestion(listOf("a"), { it }, { true }))
    }
}
