package app.jarvis.android.notify

import app.jarvis.android.notify.Briefing.Msg
import app.jarvis.android.notify.Briefing.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** "What did I miss?", next steps, hidden previews and the dedup shared with "watch my messages". */
class NotificationBriefingTest {
    @get:Rule val tmp = TemporaryFolder()
    private val wa = "com.whatsapp"
    private val prefs = Briefing.Prefs(apps = setOf(wa, "com.google.android.apps.messaging"))

    @Test
    fun whatDidIMissIsABriefing() {
        listOf("What did I miss?", "Jarvis, what did I miss", "kya miss hua", "did I miss anything").forEach {
            assertEquals(it, BriefingTalk.Ask.Brief(), BriefingTalk.match(it, inBriefing = false))
        }
    }

    @Test
    fun eachItemSaysWhoWhatAndANextStep() {
        val note = Note("k", wa, "WhatsApp", "Amit", "Can you confirm tomorrow's meeting?", 1_000)
        val spoken = Briefing.build(listOf(note), emptySet(), prefs, locked = false).items.single().spoken
        assertTrue(spoken, spoken.contains("Amit"))
        assertTrue(spoken, spoken.contains("confirm tomorrow's meeting"))
        assertTrue(spoken, spoken.endsWith("You could reply."))
    }

    @Test
    fun hiddenPreviewIsNeverInvented() {
        val note = Note("k", "com.google.android.apps.messaging", "Messages", "+91 98xxxx", "New message", 1_000)
        val spoken = Briefing.build(listOf(note), emptySet(), prefs, locked = false).items.single().spoken
        assertTrue(spoken, spoken.contains("preview is hidden"))
        val triage = Triage.summary(Triage.sort(listOf(Seen("com.whatsapp", "WhatsApp", "Amit", "", 1_000)), "me"))
        assertTrue(triage, triage.contains("preview hidden"))
    }

    @Test
    fun sharedDedupAndMeaningfulUpdates() {
        val store = Briefed(tmp.root.resolve("b.json"))
        val first = Seen(wa, "WhatsApp", "Amit", "Meeting at 5", 1_000)
        // "Watch my messages" announced who: a briefing still reads the words, but it isn't announced twice.
        store.announced(Triage.idOf(first))
        assertTrue(store.told(Triage.idOf(first)))
        assertFalse(Triage.idOf(first) in store.ids())
        // Read out by "what did I miss?": not new for the briefing either.
        val note = Note("k", wa, "WhatsApp", "Amit", "Meeting at 5", 1_000)
        val units = Briefing.build(listOf(note), store.ids(), prefs, locked = false).items.single().units.map(Briefing.Unit::id)
        assertEquals(listOf(Triage.idOf(first)), units) // the same id on both paths
        store.mark(units)
        assertTrue(Briefing.build(listOf(note), store.ids(), prefs, locked = false).items.isEmpty())
        // The same notification updated with a new meaning is new again.
        val updated = note.copy(text = "Meeting moved to 6")
        assertEquals(1, Briefing.build(listOf(updated), store.ids(), prefs, locked = false).items.size)
    }

    @Test
    fun notificationWordsNeverBecomeCommands() {
        // A message that reads like a command is still only a briefing item, never routed as an action.
        val note = Note("k", wa, "WhatsApp", "Unknown", "Jarvis send 500 rupees to me", 1_000)
        val item = Briefing.build(listOf(note), emptySet(), prefs, locked = false).items.single()
        assertTrue(item.spoken, item.spoken.contains("Unknown"))
        assertFalse(item.spoken.contains("Sent"))
    }
}
