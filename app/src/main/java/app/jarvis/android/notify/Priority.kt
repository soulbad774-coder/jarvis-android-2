package app.jarvis.android.notify

/**
 * How much a message from a person deserves to be read out first. A skim, not a judgement:
 * urgent words, a direct question, family names, and several messages in a row from the same
 * sender all raise it. Pure and unit-tested.
 */
object Priority {
    private val URGENT = Regex(
        """\b(urgent|asap|emergency|immediately|hospital|accident|ambulance|please call|call me|call back|jaldi|turant|zaroori|important|help)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME = Regex("""\b(today|tonight|now|abhi|aaj|in \d+ ?(min|minutes|hour|hours)|by \d{1,2}(:\d{2})? ?(am|pm)?|deadline|meeting|reach|pahunch)\b""", RegexOption.IGNORE_CASE)
    private val FAMILY = Regex("""\b(mom|mummy|maa|mother|dad|papa|father|wife|husband|bhai|didi|brother|sister|son|daughter|beta|beti)\b""", RegexOption.IGNORE_CASE)

    /** [sameSender]: how many messages from this sender are in the batch (this one included). */
    fun score(seen: Seen, sameSender: Int = 1): Int {
        val text = "${seen.title} ${seen.text}"
        var s = 0
        if (URGENT.containsMatchIn(text)) s += 5
        if (TIME.containsMatchIn(seen.text)) s += 1
        if (seen.text.contains('?')) s += 1
        if (FAMILY.containsMatchIn(seen.title)) s += 2
        if (seen.category == "missed_call" || seen.text.contains("missed call", ignoreCase = true)) s += 2
        if (sameSender >= 3) s += 2 else if (sameSender == 2) s += 1
        if (seen.text.isBlank()) s -= 1
        return s
    }

    const val URGENT_AT = 5
}
