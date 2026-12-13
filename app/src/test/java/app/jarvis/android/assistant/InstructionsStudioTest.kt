package app.jarvis.android.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class InstructionsStudioTest {
    private val now = ZonedDateTime.parse("2026-12-13T17:45:00+05:30[Asia/Kolkata]")

    @Test
    fun teachesWebResearchCodeAndPrompts() {
        val text = Instructions.build("auto", now)
        listOf("web_research", "write_code", "write_prompt", "coach").forEach { assertTrue(it, it in text) }
    }

    @Test
    fun playBuildDropsPowerControl() {
        val play = Instructions.forStore(Instructions.build("auto", now), screenControl = false)
        assertFalse("power_control" in play)
        assertTrue("web_research" in play)
    }
}
