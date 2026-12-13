package app.jarvis.android.memory

import app.jarvis.android.memory.MemoryRules.Kind
import app.jarvis.android.memory.MemoryRules.Pick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartMemoryTest {
    private val day = 86_400_000L
    private val notes = listOf(
        Note("Parked on level 2, pillar B7", 1_000L),
        Note("Shoe size is 9 UK", 2_000L),
        Note("Anita's birthday is 12 March", 3_000L),
        Note("Spare keys are in the blue drawer", 4_000L),
        Note("Passport is in the locker", 5_000L),
    )

    @Test
    fun understandsSynonymsAndHinglish() {
        assertEquals("Parked on level 2, pillar B7", MemoryRules.find("where is my car", notes).first().text)
        assertEquals("Parked on level 2, pillar B7", MemoryRules.find("gaadi kahan khadi hai", notes).first().text)
        assertEquals("Spare keys are in the blue drawer", MemoryRules.find("meri chabi kahan hai", notes).first().text)
        assertEquals("Anita's birthday is 12 March", MemoryRules.find("when is Anita's bday", notes).first().text)
        assertEquals("Shoe size is 9 UK", MemoryRules.find("joota size", notes).first().text)
    }

    @Test
    fun toleratesSpellingSlipsButNotNonsense() {
        assertEquals("Passport is in the locker", MemoryRules.find("pasport", notes).first().text)
        assertEquals("Passport is in the locker", MemoryRules.find("passprot", notes).first().text)
        assertTrue(MemoryRules.find("helicopter", notes).isEmpty())
        assertTrue(MemoryRules.find("xyz", notes).isEmpty())
    }

    @Test
    fun rareWordsOutweighCommonOnes() {
        val list = listOf(Note("Wifi router is in the hall", 1L), Note("Hall light switch is broken", 2L))
        assertEquals("Wifi router is in the hall", MemoryRules.find("wifi hall", list).first().text)
    }

    @Test
    fun aNewFactReplacesTheOldOne() {
        val first = MemoryRules.merge(notes, Note("Parked on level 3", 10_000L))
        assertEquals(1, first.replaced.size)
        assertTrue(first.notes.none { it.text.contains("level 2") })
        assertTrue(first.notes.any { it.text == "Parked on level 3" })

        val size = MemoryRules.merge(notes, Note("Shoe size is 10 UK", 10_000L))
        assertEquals(listOf("Shoe size is 9 UK"), size.replaced.map { it.text })

        val unrelated = MemoryRules.merge(notes, Note("Anita's phone is in the cupboard", 10_000L))
        assertTrue(unrelated.replaced.isEmpty())
        assertEquals(notes.size + 1, unrelated.notes.size)
    }

    @Test
    fun sayingItTwiceKeepsOneNote() {
        val again = MemoryRules.merge(notes, Note("Shoe size is 9 UK.", 10_000L))
        assertTrue(again.duplicate)
        assertEquals(notes, again.notes)
    }

    @Test
    fun forgetAsksWhenUnsure() {
        val two = listOf(Note("Anita's birthday is 12 March", 1L), Note("Anita's phone is 98xxxx", 2L))
        assertTrue(MemoryRules.pickForForget("Anita", two) is Pick.Several)
        assertTrue(MemoryRules.pickForForget("Anita birthday", two) is Pick.One)
        assertTrue(MemoryRules.pickForForget("helicopter", two) is Pick.None)
    }

    @Test
    fun whereItIsFactsGoStale() {
        val parked = Note("Parked on level 2", 0L)
        assertFalse(MemoryRules.possiblyStale(parked, 2 * day))
        assertTrue(MemoryRules.possiblyStale(parked, 5 * day))
        assertFalse(MemoryRules.possiblyStale(Note("Anita's birthday is 12 March", 0L), 400 * day))
        assertEquals(Kind.State, MemoryRules.kindOf("Parked on level 2"))
        assertEquals(Kind.Date, MemoryRules.kindOf("Anita's birthday is 12 March"))
        assertTrue(MemoryRules.describe(parked, 5 * day).contains("may be out of date"))
    }

    @Test
    fun agesAreSpokenNaturally() {
        assertEquals("today", MemoryRules.age(0, 1000))
        assertEquals("yesterday", MemoryRules.age(0, day + 5))
        assertEquals("3 days ago", MemoryRules.age(0, 3 * day))
        assertEquals("3 weeks ago", MemoryRules.age(0, 21 * day))
        assertEquals("4 months ago", MemoryRules.age(0, 125 * day))
    }
}
