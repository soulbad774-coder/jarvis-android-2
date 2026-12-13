package app.jarvis.android.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchRulesTest {
    @Test
    fun extractsTheFencedCodeAndTheNote() {
        val reply = "Here you go.\n```python\nprint('hi')\n```\nRun it with python."
        val code = ResearchRules.extractCode(reply)
        assertEquals("python", code.language)
        assertEquals("print('hi')", code.code)
        assertTrue(code.note.contains("Run it with python"))
    }

    @Test
    fun noFenceMeansTheWholeReplyIsCode() {
        assertEquals("echo hi", ResearchRules.extractCode("echo hi").code)
    }

    @Test
    fun fileNamesAreSafe() {
        assertEquals("passwd", ResearchRules.fileName("../../etc/passwd", "x", "").substringBefore('.'))
        assertEquals("todo-app.py", ResearchRules.fileName("", "Todo app!", "python"))
        assertEquals("code.txt", ResearchRules.fileName("", "???", "weird"))
        assertFalse(ResearchRules.fileName("a/b\\c.kt", "x", "kotlin").contains('/'))
        assertEquals("c.kt", ResearchRules.fileName("a/b\\c.kt", "x", "kotlin"))
    }

    @Test
    fun researchIsTrimmedForSpeechAndNamesItsSources() {
        val long = "First fact. ".repeat(200)
        val out = ResearchRules.research(long, listOf("Page one" to "https://www.example.com/a", "Two" to "https://news.site/b"))
        assertTrue(out.length < 1700)
        assertTrue(out.contains("Sources: Page one (example.com); Two (news.site)"))
        assertTrue(ResearchRules.research("Short answer.", emptyList()).contains("No web pages were cited"))
        assertFalse(ResearchRules.research("**Bold** answer", emptyList()).contains("**"))
    }
}
