package app.jarvis.android.task

import app.jarvis.android.task.PowerGuard.Action
import app.jarvis.android.task.PowerGuard.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerGuardTest {
    private var now = 0L
    private val guard = PowerGuard { now }

    @Test
    fun restartNeedsAllThreeSteps() {
        assertTrue(guard.request(Action.Restart) is Step.SayIt)
        assertEquals(Step.TapAllow(Action.Restart), guard.heard("yes, restart"))
        assertEquals(Step.Go(Action.Restart), guard.tapped(true))
    }

    @Test
    fun hindiYesWorks() {
        guard.request(Action.PowerOff)
        assertEquals(Step.TapAllow(Action.PowerOff), guard.heard("haan power off"))
    }

    @Test
    fun anythingElseCancels() {
        guard.request(Action.Restart)
        assertTrue(guard.heard("what's the weather") is Step.Refused)
        assertTrue(guard.tapped(true) is Step.Refused) // nothing pending any more

        guard.request(Action.Restart)
        assertTrue(guard.heard("yes, power off") is Step.Refused) // wrong action named
    }

    @Test
    fun cannotSkipTheSpokenStep() {
        guard.request(Action.PowerOff)
        assertTrue(guard.tapped(true) is Step.Refused)
        assertTrue(guard.heard("yes power off") is Step.Refused) // the skipped attempt cancelled it
    }

    @Test
    fun deniedOrLateTapCancels() {
        guard.request(Action.Restart); guard.heard("yes restart")
        assertTrue(guard.tapped(false) is Step.Refused)

        guard.request(Action.Restart); guard.heard("yes restart")
        now += PowerGuard.WINDOW_MS + 1
        assertTrue(guard.tapped(true) is Step.Refused)
    }

    @Test
    fun slowAnswerExpires() {
        guard.request(Action.Restart)
        now += PowerGuard.WINDOW_MS + 1
        assertTrue(guard.heard("yes restart") is Step.Refused)
    }

    @Test
    fun screenOffIsOneStep() {
        assertEquals(Step.Go(Action.ScreenOff), guard.request(Action.ScreenOff))
    }
}
