package app.jarvis.android.task

/**
 * Notices when the assistant is going round in circles (tapping the same thing, the screen not
 * changing, the same failure again and again) and gives the model a short coaching note to
 * change approach or stop and ask the user. It never blocks anything: it only advises, and the
 * advice gets firmer the longer the loop lasts. Pure and unit-tested.
 */
class LoopGuard {
    private class Step(val tool: String, val args: String, val outcome: Int, val failed: Boolean)

    private val steps = ArrayDeque<Step>()
    private var total = 0

    /** A fresh request from the user: forget the old run. */
    fun reset() {
        steps.clear()
        total = 0
    }

    /**
     * Records one finished tool call. [outcome] is any stable fingerprint of what came back (the
     * screen it showed, the message); [failed] is true for a failed result. Returns advice or null.
     */
    fun observe(tool: String, args: String, outcome: Int, failed: Boolean): String? {
        steps.addLast(Step(tool, args, outcome, failed))
        if (steps.size > KEEP) steps.removeFirst()
        if (tool in ACTING) total++

        val repeats = steps.reversed().takeWhile { it.tool == tool && it.args == args && it.outcome == outcome }.size
        if (repeats >= STOP_AT) return STOP
        if (repeats >= HINT_AT) return "You've done this exact step $repeats times and the result didn't change. Do something different: another element, scroll, ui_tap_seen, go back, or a dedicated tool."

        val failures = steps.reversed().takeWhile { it.tool == tool && it.failed }.size
        if (failures >= STOP_AT) return STOP
        if (failures >= 2) return "$tool failed twice in a row. Don't repeat it unchanged: fix what the error said, use another tool, or tell the user."

        if (pingPong()) return "You're switching between the same two steps without progress. Stop, say what you see, and ask the user what to do."
        if (total >= BUDGET && total % BUDGET == 0) return "That's $total screen steps on one request. Check you're still on track; if not, tell the user where you got to and ask."
        return null
    }

    private fun pingPong(): Boolean {
        if (steps.size < 6) return false
        val last = steps.toList().takeLast(6)
        val a = last[0]
        val b = last[1]
        if (a.tool == b.tool && a.args == b.args) return false
        return last.withIndex().all { (i, s) ->
            val want = if (i % 2 == 0) a else b
            s.tool == want.tool && s.args == want.args && s.outcome == want.outcome
        }
    }

    companion object {
        private const val KEEP = 12
        private const val HINT_AT = 3
        private const val STOP_AT = 5
        private const val BUDGET = 20
        const val STOP = "You're stuck. Stop trying. Tell the user in one sentence what you tried and what you see, and ask what they'd like."
        private val ACTING = setOf("ui_click", "ui_tap_seen", "ui_type", "ui_scroll", "ui_key", "open_app")
    }
}

/** Plain-words recovery advice for a failed tool, so a failure leads somewhere instead of a dead end. */
object Recovery {
    fun hint(code: String): String? = when (code) {
        "no_screen", "no_scroll", "tap_failed", "not_seen", "sight_failed" ->
            "Read the screen again (ui_read) before trying something else; the screen may have changed."
        "not_found", "no_app" -> "Check the spelling or offer the closest match; don't guess."
        "timeout", "weather_failed", "studio_failed" -> "Try once more; if it fails again, say it isn't working right now."
        "no_key" -> "Tell the user to add their Gemini key in JARVIS settings."
        "needs_city", "no_query", "no_recipient", "no_message" -> "Ask the user for the missing detail in one short question."
        else -> null
    }
}
