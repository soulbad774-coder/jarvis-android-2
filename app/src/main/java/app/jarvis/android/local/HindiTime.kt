package app.jarvis.android.local

/**
 * Hindi number words and clock idioms for volume, timers and alarms, in Roman spelling (the
 * script [HindiWords] already turns Devanagari into): "pachas percent", "dedh ghante ka timer",
 * "saade chhe baje" (6:30), "sawa saat baje" (7:15), "paune aath baje" (7:45). Pure, unit-tested.
 */
object HindiTime {
    /** Spelled-out numbers that are never ordinary English or Hinglish words, so always safe. */
    private val SAFE: Map<String, Int> = buildMap {
        val base = listOf(
            "ek", "teen", "chaar", "paanch", "panch", "chhe", "chhah", "saat", "aath", "nau", "gyarah", "barah", "terah",
            "chaudah", "pandrah", "solah", "satrah", "atharah", "unnees", "bees", "ikkees", "baees", "teis", "chaubees",
            "pachchees", "pachees", "chhabbees", "sattaees", "atthaees", "untees", "tees", "ikatees", "battees", "taintees",
            "chauntees", "paintees", "chhattees", "saintees", "adtees", "untaalees", "chaalees", "chalis", "pachas", "pachaas",
            "paintaalees", "sattar", "assi", "nabbe", "sau",
        )
        val values = listOf(
            1, 3, 4, 5, 5, 6, 6, 7, 8, 9, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 25, 26, 27, 28, 29, 30,
            31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 40, 50, 50, 45, 70, 80, 90, 100,
        )
        base.forEachIndexed { i, w -> put(w, values[i]) }
        put("das", 10); put("dus", 10); put("saath", 60); put("pachpan", 55); put("sath", 60)
    }

    /** Words that are also everyday words: a number only right before a unit ("saath minute"). */
    private val NEEDS_UNIT = setOf("das", "dus", "saath", "sath", "nau", "assi", "sau")

    private val UNITS = Regex("^(percent|minute|minutes|minat|min|mins|second|seconds|sec|secs|ghanta|ghante|hour|hours|baje|baj)$")

    /** "pachas percent" → "50 percent". Leaves everything else as it was. */
    fun numbers(s: String): String {
        val words = s.split(" ")
        return words.mapIndexed { i, w ->
            val n = SAFE[w]
            when {
                n == null -> w
                w in NEEDS_UNIT && !(words.getOrNull(i + 1)?.let { UNITS.matches(it) } ?: false) -> w
                else -> n.toString()
            }
        }.joinToString(" ")
    }

    /** "dedh ghante" → 5400 seconds; null when the words aren't a fractional length of time. */
    fun fractionSeconds(s: String): Int? {
        val m = Regex("\\b(aadha|adha|half|dedh|dhai|dhaai|sawa|sava)\\s+(?:an\\s+)?(ghanta|ghante|hour|minute|minat)\\b").find(s) ?: return null
        val unit = if (m.groupValues[2].startsWith("m")) 60 else 3600
        val times = when (m.groupValues[1]) {
            "aadha", "adha", "half" -> 0.5
            "dedh" -> 1.5
            "dhai", "dhaai" -> 2.5
            else -> 1.25
        }
        return (times * unit).toInt()
    }

    /** Clock idioms → hour and minute as said (1-12), or null. */
    fun clock(s: String): Pair<Int, Int>? {
        Regex("\\bdedh baje\\b").find(s)?.let { return 1 to 30 }
        Regex("\\bdhai baje\\b").find(s)?.let { return 2 to 30 }
        val m = Regex("\\b(saade|sade|sawa|sava|paune|pone)\\s+(\\d{1,2})\\b").find(s) ?: return null
        val h = m.groupValues[2].toInt()
        if (h !in 1..12) return null
        return when (m.groupValues[1]) {
            "saade", "sade" -> h to 30
            "sawa", "sava" -> h to 15
            else -> (if (h == 1) 12 else h - 1) to 45
        }
    }
}
