package app.jarvis.android.learn

/**
 * Which habits fit right now. A command "fits" when most of its past use fell within an hour of
 * the current time, on the same kind of day (weekday or weekend) when there is enough history for
 * that. Used for the summary Gemini gets and for suggestions; it only ever suggests, never acts.
 * Pure and unit-tested.
 */
object Nudges {
    /** Uses of [key] within one hour of [hour] (midnight wraps round). */
    fun nearHour(uses: IntArray, hour: Int): Int =
        (-1..1).sumOf { uses.getOrElse(Math.floorMod(hour + it, 24)) { 0 } }

    /**
     * Keys that fit [hour] now, best first. [weekend]: today is Saturday or Sunday; the matching
     * day-type history is used when it has at least [MIN_USES] uses of the key, else all days.
     */
    fun fitting(
        all: Map<String, IntArray>,
        weekendOnly: Map<String, IntArray>,
        hour: Int,
        weekend: Boolean,
    ): List<String> = all.mapNotNull { (key, uses) ->
        val total = uses.sum()
        if (total < MIN_USES) return@mapNotNull null
        val weekendUses = weekendOnly[key]?.sum() ?: 0
        // Used plenty, but only on the other kind of day: not a habit for today.
        val todayUses = if (weekend) weekendUses else total - weekendUses
        if (total >= MIN_DAYTYPE && todayUses == 0) return@mapNotNull null
        val (inWindow, of) = when {
            weekend && weekendUses >= MIN_USES -> nearHour(weekendOnly.getValue(key), hour) to weekendUses
            !weekend && total - weekendUses >= MIN_USES -> {
                val weekdayNear = nearHour(uses, hour) - nearHour(weekendOnly[key] ?: IntArray(24), hour)
                weekdayNear to (total - weekendUses)
            }
            else -> nearHour(uses, hour) to total
        }
        if (inWindow >= MIN_USES && inWindow * 2 >= of) key to inWindow else null
    }.sortedByDescending { it.second }.map { it.first }

    /** One sentence offering the best fitting habit, or null when nothing fits or it was offered lately. */
    fun suggestion(fitting: List<String>, describe: (String) -> String, offeredRecently: (String) -> Boolean): String? {
        val key = fitting.firstOrNull { !offeredRecently(it) } ?: return null
        return "Around now you usually ${describe(key)}. Want me to?"
    }

    const val MIN_USES = 2
    private const val MIN_DAYTYPE = 4
}
