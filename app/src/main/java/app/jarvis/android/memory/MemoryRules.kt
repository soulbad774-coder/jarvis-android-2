package app.jarvis.android.memory

/** Something the user asked JARVIS to remember. */
data class Note(val text: String, val atMillis: Long, val tier: String = "normal") {
    /** Temporary notes last 24 hours; permanent and normal notes don't expire. */
    fun expired(now: Long) = tier == "temporary" && now - atMillis > 86_400_000L
}

/** A named list of plain-language steps ("Good morning"), run with the normal tools and approvals. */
data class Routine(val name: String, val steps: List<String>)

/**
 * What may be remembered and how notes are found again. Pure, so it is unit-tested.
 * Secrets are never stored: a note that looks like a password, PIN, OTP or card number is
 * refused, because notes are sent to Gemini when recalled.
 */
object MemoryRules {
    private val SECRET_WORDS = Regex(
        """\b(password|passcode|pass word|pin|otp|cvv|upi pin|atm pin|secret|private key|seed phrase|login code)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val CARD = Regex("""\b(?:\d[ -]?){13,19}\b""")
    private val STOP = setOf(
        "the", "a", "an", "my", "i", "is", "was", "where", "what", "did", "do", "to", "of", "in", "on", "at",
        "that", "this", "me", "remember", "about", "kya", "kaha", "kahan", "hai", "tha", "mera", "meri", "ka", "ki", "ke",
        "when", "who", "how", "which", "tell", "please", "my", "are", "am", "it", "for", "and", "with", "from", "have", "has",
        "kab", "kaun", "kaise", "batao", "bata", "mujhe", "mere", "yaad", "se", "ko", "me", "mein", "par", "pe", "wala", "wali",
    )

    const val MAX_NOTES = 200
    const val MAX_LENGTH = 300
    const val MAX_ROUTINES = 20
    const val MAX_STEPS = 10

    fun looksSecret(text: String) = SECRET_WORDS.containsMatchIn(text) || CARD.containsMatchIn(text)

    /**
     * Notes that match [query], best first; all notes (newest first) for an empty query.
     * Understands word forms ("park" / "parked" / "parking"), everyday synonyms and Hinglish
     * ("gaadi" = car, "chabi" = keys), small spelling slips (a recogniser's "pasport"), and
     * weighs rare words more than common ones. Weak matches next to a strong one are dropped.
     */
    fun find(query: String, notes: List<Note>, limit: Int = 5): List<Note> {
        val wanted = words(query)
        if (wanted.isEmpty()) return notes.sortedByDescending { it.atMillis }.take(limit)
        val docs = notes.map { words(it.text) }
        val scored = notes.indices.map { i ->
            val score = wanted.sumOf { q -> weight(q, docs) * similarity(q, docs[i]) }
            notes[i] to score
        }.filter { it.second > 0.0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second >= best * 0.5 }
            .sortedWith(compareByDescending<Pair<Note, Double>> { it.second }.thenByDescending { it.first.atMillis })
            .take(limit)
            .map { it.first }
    }

    /** How a "forget" request resolves: exactly one note, several equally good ones (ask), or none. */
    sealed interface Pick {
        data class One(val note: Note) : Pick
        data class Several(val notes: List<Note>) : Pick
        data object None : Pick
    }

    /**
     * The note a "forget" means. Stricter than [find]: deleting the wrong note can't be undone,
     * so two close candidates are asked about rather than guessed.
     */
    fun pickForForget(query: String, notes: List<Note>): Pick {
        val found = find(query, notes, limit = 3)
        if (found.isEmpty()) return Pick.None
        if (found.size == 1) return Pick.One(found.first())
        val wanted = words(query)
        val docs = notes.map { words(it.text) }
        fun score(n: Note) = wanted.sumOf { q -> weight(q, docs) * similarity(q, words(n.text)) }
        val top = score(found[0])
        val second = score(found[1])
        return if (top >= second * 1.5) Pick.One(found[0]) else Pick.Several(found.filter { score(it) >= top * 0.75 })
    }

    /** What a note is about, for filing and for knowing how long it stays true. */
    enum class Kind { State, Date, Number, Person, Other }

    fun kindOf(text: String): Kind {
        val c = concepts(words(text))
        return when {
            c.any { it in STATE_CONCEPTS } -> Kind.State
            "birthday" in c || "date" in c -> Kind.Date
            "size" in c || "phone" in c || "money" in c -> Kind.Number
            Regex("""\b[A-Z][a-z]+'s\b""").containsMatchIn(text) -> Kind.Person
            else -> Kind.Other
        }
    }

    /** Where-it-is facts ("parked on level 2") go out of date; birthdays and sizes don't. */
    fun possiblyStale(note: Note, now: Long): Boolean =
        kindOf(note.text) == Kind.State && now - note.atMillis > STATE_TTL_MS

    /** "today", "yesterday", "3 days ago", "2 weeks ago", "5 months ago". */
    fun age(atMillis: Long, now: Long): String {
        val days = ((now - atMillis) / DAY_MS).toInt().coerceAtLeast(0)
        return when {
            days == 0 -> "today"
            days == 1 -> "yesterday"
            days < 14 -> "$days days ago"
            days < 60 -> "${days / 7} weeks ago"
            else -> "${days / 30} months ago"
        }
    }

    /** One recall line: the note, when it was saved, and a warning if it may no longer be true. */
    fun describe(note: Note, now: Long): String =
        "- ${note.text} (saved ${age(note.atMillis, now)}${if (possiblyStale(note, now)) "; may be out of date, say so" else ""})"

    /** The note list after adding [added]: near-copies and replaced facts are removed. */
    data class Merge(val notes: List<Note>, val replaced: List<Note>, val duplicate: Boolean)

    /**
     * Saving "parked on level 3" replaces "parked on level 2"; "shoe size is 10" replaces
     * "shoe size is 9"; saying the same thing twice keeps one note. Anything else is added.
     */
    fun merge(existing: List<Note>, added: Note): Merge {
        val newWords = words(added.text).map(::stem).toSet()
        val newConcepts = concepts(words(added.text))
        val newKind = kindOf(added.text)
        val replaced = mutableListOf<Note>()
        for (old in existing) {
            val oldWords = words(old.text).map(::stem).toSet()
            val jaccard = if (newWords.isEmpty() && oldWords.isEmpty()) 1.0
            else newWords.intersect(oldWords).size.toDouble() / newWords.union(oldWords).size
            if (jaccard >= 0.85) {
                // Same words again: nothing new, keep the original note.
                return Merge(existing, emptyList(), duplicate = true)
            }
            val sameTopic = newKind == Kind.State && kindOf(old.text) == Kind.State &&
                newConcepts.intersect(STATE_CONCEPTS).intersect(concepts(words(old.text))).isNotEmpty()
            val updatedFact = newWords.intersect(oldWords).size >= 2 && jaccard >= 0.5 && newWords != oldWords
            if (sameTopic || updatedFact) replaced += old
        }
        return Merge((existing - replaced.toSet() + added).takeLast(MAX_NOTES), replaced, duplicate = false)
    }

    /** "Good Morning!" and "good morning" are the same routine. */
    fun key(name: String) = name.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** The routine called [name], or the one whose name contains it. */
    fun routine(name: String, all: List<Routine>): Routine? {
        val k = key(name)
        if (k.isEmpty()) return null
        return all.firstOrNull { key(it.name) == k } ?: all.firstOrNull { key(it.name).contains(k) || k.contains(key(it.name)) }
    }

    /** Built in until the user saves their own with the same name. */
    val GOOD_MORNING = Routine(
        "Good morning",
        listOf("Say the date and time", "Today's weather", "What I missed (messages, calls, emails)", "Today's calendar"),
    )

    private const val DAY_MS = 86_400_000L
    private const val STATE_TTL_MS = 3 * DAY_MS

    private val STATE_CONCEPTS = setOf("park", "keys", "left")

    /** Words that mean the same thing for finding notes: each group shares one concept. */
    private val SYNONYMS: Map<String, String> = buildMap {
        fun group(concept: String, vararg ws: String) = ws.forEach { put(it, concept) }
        group("park", "park", "parked", "parking", "gaadi", "gadi", "car", "bike", "scooter", "vehicle", "garage", "khadi")
        group("birthday", "birthday", "bday", "janamdin", "born", "anniversary", "janmdin")
        group("keys", "key", "keys", "chabi", "chaabi", "chaabiyan", "chabiyan")
        group("wifi", "wifi", "router", "internet", "broadband")
        group("size", "size", "measurement", "measurements", "naap")
        group("shoe", "shoe", "shoes", "footwear", "joota", "joote", "chappal", "sneakers")
        group("medicine", "medicine", "medicines", "tablet", "tablets", "dawai", "dawa", "pill", "pills")
        group("phone", "phone", "mobile", "number", "contact", "nambar")
        group("address", "address", "pata", "flat", "house", "ghar", "home")
        group("document", "passport", "visa", "aadhaar", "aadhar", "pan", "licence", "license", "document", "documents")
        group("doctor", "doctor", "dr", "dentist", "clinic", "hospital")
        group("money", "rent", "bill", "emi", "due", "salary", "paisa", "paise")
        group("left", "left", "kept", "placed", "rakha", "rakhi", "rakhe", "put")
    }

    private val SUFFIXES = listOf("ing", "ed", "es", "s")

    /** Crude word stem: "parked" / "parking" / "parks" → "park". Only for matching, never shown. */
    private fun stem(word: String): String {
        for (suffix in SUFFIXES) {
            if (word.length > suffix.length + 3 && word.endsWith(suffix)) return word.removeSuffix(suffix)
        }
        return word
    }

    private fun concepts(words: List<String>): Set<String> =
        words.mapNotNull { SYNONYMS[it] ?: SYNONYMS[stem(it)] }.toSet()

    /** Edit distance with swaps of neighbouring letters counted as one slip. */
    internal fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    /** 1.0 exact word, 0.9 same stem, 0.8 same concept, 0.6 prefix, 0.5 spelling slip, else 0. */
    private fun similarity(q: String, doc: List<String>): Double {
        val sq = stem(q)
        val cq = SYNONYMS[q] ?: SYNONYMS[sq]
        var best = 0.0
        for (w in doc) {
            val sw = stem(w)
            val s = when {
                w == q -> 1.0
                sw == sq -> 0.9
                cq != null && (SYNONYMS[w] ?: SYNONYMS[sw]) == cq -> 0.8
                q.length >= 3 && w.length >= 3 && (w.startsWith(q) || q.startsWith(w)) -> 0.6
                q.length >= 5 && w.length >= 5 && distance(sq, sw) <= if (q.length >= 9) 2 else 1 -> 0.5
                else -> 0.0
            }
            if (s > best) best = s
        }
        return best
    }

    /** A word found in few notes says more than one found in all of them. */
    private fun weight(q: String, docs: List<List<String>>): Double {
        if (docs.isEmpty()) return 1.0
        val hits = docs.count { similarity(q, it) >= 0.5 }
        return 1.0 + (1.0 - hits.toDouble() / docs.size)
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in STOP }
}
