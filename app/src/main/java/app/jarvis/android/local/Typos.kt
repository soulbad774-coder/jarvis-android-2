package app.jarvis.android.local

/**
 * Fixes small recogniser slips in command words ("volumn", "flashlite", "batery", "alram")
 * before the router looks at them. Deliberately cautious: a word is changed only when it is
 * long enough, is not already a known word, and is one slip away from exactly one command
 * word. Anything else is left alone (a wrong local guess is worse than asking Gemini).
 * Pure and unit-tested.
 */
object Typos {
    private val VOCABULARY = listOf(
        "volume", "flashlight", "battery", "charging", "timer", "alarm", "minutes", "seconds", "brightness",
        "unmute", "pause", "resume", "previous", "music", "torch", "reminder",
    )

    /** Words that look like a command word but are ordinary words: never "corrected". */
    private val KEEP = setOf("alarms", "timers", "volumes", "batteries", "torches", "pauses", "resumed", "minute", "second", "seconds")

    fun fix(text: String): String = text.split(" ").joinToString(" ") { fixWord(it) }

    /** Common sound-alike spellings too far from the word for the one-slip rule. */
    private val ALIASES = mapOf(
        "flashlite" to "flashlight", "flashlit" to "flashlight", "flashlyt" to "flashlight", "volyum" to "volume",
        "bateri" to "battery", "baterry" to "battery", "battary" to "battery", "batary" to "battery", "baterie" to "battery", "alaram" to "alarm",
    )

    fun fixWord(word: String): String {
        ALIASES[word]?.let { return it }
        if (word.length < 5 || word in VOCABULARY || word in KEEP || word.any { it.isDigit() }) return word
        val near = VOCABULARY.filter { close(word, it) }
        return if (near.size == 1) near.single() else word
    }

    private fun close(word: String, target: String): Boolean {
        if (kotlin.math.abs(word.length - target.length) > 1) return false
        val d = MemoryDistance.of(word, target)
        // A 5-letter word may only differ by two swapped letters ("alram"); longer words by one slip.
        return if (word.length == 5) d == 1 && swapped(word, target) else d <= 1
    }

    private fun swapped(a: String, b: String): Boolean =
        a.length == b.length && a.indices.count { a[it] != b[it] } == 2 &&
            a.indices.first { a[it] != b[it] }.let { i -> a[i] == b[i + 1] && a[i + 1] == b[i] }
}

/** Edit distance with neighbour swaps counted once; shared by the fuzzy matchers. */
object MemoryDistance {
    fun of(a: String, b: String): Int {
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
}
