package app.jarvis.android.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopGuardTest {
    private val guard = LoopGuard()

    @Test
    fun differentStepsAreFine() {
        assertNull(guard.observe("ui_click", "{n:1}", 1, false))
        assertNull(guard.observe("ui_click", "{n:2}", 2, false))
        assertNull(guard.observe("ui_scroll", "{down}", 3, false))
    }

    @Test
    fun repeatingTheSameStepWithNoChangeGetsHintThenStop() {
        guard.observe("ui_click", "{n:5}", 9, false)
        guard.observe("ui_click", "{n:5}", 9, false)
        assertTrue(guard.observe("ui_click", "{n:5}", 9, false)!!.contains("3 times"))
        guard.observe("ui_click", "{n:5}", 9, false)
        assertEquals(LoopGuard.STOP, guard.observe("ui_click", "{n:5}", 9, false))
    }

    @Test
    fun theScreenChangingMeansProgress() {
        repeat(6) { assertNull(guard.observe("ui_scroll", "{down}", it, false)) }
    }

    @Test
    fun repeatedFailuresAreCalledOut() {
        guard.observe("whatsapp_send", "{a}", 1, true)
        assertNotNull(guard.observe("whatsapp_send", "{b}", 2, true))
    }

    @Test
    fun goingBackAndForthIsCaught() {
        var advice: String? = null
        repeat(3) {
            guard.observe("ui_click", "{n:1}", 7, false)
            advice = guard.observe("ui_key", "{back}", 8, false)
        }
        assertTrue(advice!!.contains("two"))
    }

    @Test
    fun longRunsGetACheckIn() {
        var advice: String? = null
        repeat(20) { advice = guard.observe("ui_click", "{n:$it}", it, false) }
        assertTrue(advice!!.contains("20 screen steps"))
    }

    @Test
    fun aNewRequestStartsFresh() {
        repeat(3) { guard.observe("ui_click", "{n:5}", 9, false) }
        guard.reset()
        assertNull(guard.observe("ui_click", "{n:5}", 9, false))
    }

    @Test
    fun failuresHaveRecoveryHints() {
        assertNotNull(Recovery.hint("tap_failed"))
        assertNull(Recovery.hint("secret"))
    }
}
