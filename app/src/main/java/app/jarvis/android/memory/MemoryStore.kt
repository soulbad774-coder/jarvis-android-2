package app.jarvis.android.memory

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Notes and routines in JARVIS's private storage on this phone. Never backed up or moved to
 * another device (see data_extraction_rules.xml); a note reaches Gemini only when recalled.
 */
class MemoryStore(context: Context) {
    private val prefs = context.getSharedPreferences("memory", Context.MODE_PRIVATE)

    fun notes(): List<Note> = array(NOTES).let { a ->
        (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Note(it.optString("t"), it.optLong("at"), it.optString("tier", "normal")) } }
            .filterNot { it.expired(System.currentTimeMillis()) }
    }

    /** Saves the note; a repeat is kept once and a changed fact replaces the old one ([MemoryRules.merge]). */
    /** A null [tier] keeps the replaced note's tier; new notes are normal. Saying a new tier moves a repeat. */
    fun addNote(text: String, tier: String? = null): MemoryRules.Merge {
        val old = notes()
        val added = Note(text, System.currentTimeMillis(), tier ?: "normal")
        val merge = MemoryRules.merge(old, added)
        val kept = tier ?: merge.replaced.firstOrNull()?.tier ?: "normal"
        if (!merge.duplicate) {
            saveNotes(merge.notes.map { if (it == added) it.copy(tier = kept) else it })
        } else if (tier != null) {
            saveNotes(old.map { if (it.text.equals(text, ignoreCase = true)) it.copy(tier = tier, atMillis = added.atMillis) else it })
        }
        return merge
    }

    /** Removes the note [query] clearly means (all of them for "all"); returns how many. */
    fun forget(query: String): Int {
        val all = notes()
        val gone = if (query.trim().equals("all", ignoreCase = true)) {
            all.filter { it.tier != "permanent" } // permanent notes must be forgotten by name
        } else {
            (MemoryRules.pickForForget(query, all) as? MemoryRules.Pick.One)?.let { listOf(it.note) }.orEmpty()
        }
        if (gone.isNotEmpty()) saveNotes(all - gone.toSet())
        return gone.size
    }

    /** What a "forget" could mean when it was too vague to delete anything. */
    fun forgetCandidates(query: String): List<Note> =
        (MemoryRules.pickForForget(query, notes()) as? MemoryRules.Pick.Several)?.notes.orEmpty()

    fun routines(): List<Routine> {
        val a = array(ROUTINES)
        val saved = (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let { o ->
                val steps = o.optJSONArray("steps") ?: JSONArray()
                Routine(o.optString("name"), (0 until steps.length()).map { steps.optString(it) })
            }
        }
        val builtIn = MemoryRules.GOOD_MORNING.takeUnless { gm -> saved.any { MemoryRules.key(it.name) == MemoryRules.key(gm.name) } }
        return listOfNotNull(builtIn) + saved
    }

    /** Saves or replaces the routine with the same name. */
    fun saveRoutine(routine: Routine) {
        val others = savedRoutines().filter { MemoryRules.key(it.name) != MemoryRules.key(routine.name) }
        writeRoutines((others + routine).takeLast(MemoryRules.MAX_ROUTINES))
    }

    fun deleteRoutine(name: String) = writeRoutines(savedRoutines().filter { MemoryRules.key(it.name) != MemoryRules.key(name) })

    fun clearNotes() = saveNotes(emptyList())

    private fun savedRoutines() = routines().filter { it !== MemoryRules.GOOD_MORNING }

    private fun saveNotes(notes: List<Note>) = prefs.edit().putString(
        NOTES,
        JSONArray(notes.map { JSONObject().put("t", it.text).put("at", it.atMillis).put("tier", it.tier) }).toString(),
    ).apply()

    private fun writeRoutines(routines: List<Routine>) = prefs.edit().putString(
        ROUTINES,
        JSONArray(routines.map { JSONObject().put("name", it.name).put("steps", JSONArray(it.steps)) }).toString(),
    ).apply()

    private fun array(key: String) = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrDefault(JSONArray())

    private companion object {
        const val NOTES = "notes"
        const val ROUTINES = "routines"
    }
}
