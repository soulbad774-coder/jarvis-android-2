package app.jarvis.android.task

/**
 * Screen off, power off and restart, behind three separate confirmations so a misheard word,
 * a message or a web page can never switch the phone off:
 *  1. the user asks (voice or typing),
 *  2. the user repeats the exact action in words ("yes, restart" / "haan, restart"),
 *  3. the user taps Allow on JARVIS's own card (only a finger can press it).
 * Each step expires after [WINDOW_MS], and changing the action starts over. Pure; unit-tested.
 */
class PowerGuard(private val clock: () -> Long = System::currentTimeMillis) {
    enum class Action(val spoken: List<String>) {
        ScreenOff(listOf("screen off", "lock", "lock screen", "screen band", "lock karo")),
        PowerOff(listOf("power off", "switch off", "shut down", "shutdown", "band karo phone", "phone band")),
        Restart(listOf("restart", "reboot", "restart karo")),
    }

    sealed interface Step {
        /** Ask the user to say the action in words. */
        data class SayIt(val action: Action, val prompt: String) : Step

        /** Show the Allow card now. */
        data class TapAllow(val action: Action) : Step

        /** All three done: carry the action out. */
        data class Go(val action: Action) : Step

        /** Not (or no longer) in the middle of a request. */
        data class Refused(val reason: String) : Step
    }

    private var pending: Action? = null
    private var said = false
    private var since = 0L

    /** Step 1: the user asked for [action]. Screen off is low risk (one confirmation); the others need all three. */
    fun request(action: Action): Step {
        if (action == Action.ScreenOff) return Step.Go(action)
        pending = action
        said = false
        since = clock()
        return Step.SayIt(action, "To ${label(action)}, say \"yes, ${label(action)}\". Anything else cancels.")
    }

    /** Step 2: what the user said next. Only the matching words move on. */
    fun heard(text: String): Step {
        val action = pending ?: return Step.Refused("Nothing is waiting to be confirmed.")
        if (expired()) return cancel("That took too long, so I cancelled it.")
        val words = text.lowercase().replace(Regex("[^a-z ]"), " ").trim().replace(Regex("\\s+"), " ")
        val yes = Regex("^(yes|haan|han|ha|confirm|pakka)\\b").containsMatchIn(words)
        val named = label(action).split(" ").all { it in words.split(" ") } || (action == Action.PowerOff && "off" in words && ("power" in words || "switch" in words))
        if (!(yes && named)) return cancel("Cancelled. Nothing was changed.")
        said = true
        since = clock()
        return Step.TapAllow(action)
    }

    /** Step 3: the Allow card's answer. False (or a late tap) cancels. */
    fun tapped(allowed: Boolean): Step {
        val action = pending ?: return Step.Refused("Nothing is waiting to be confirmed.")
        if (!said) return cancel("Say the action in words first.")
        if (expired() || !allowed) return cancel("Cancelled. Nothing was changed.")
        pending = null
        said = false
        return Step.Go(action)
    }

    fun cancel(reason: String = "Cancelled."): Step {
        pending = null
        said = false
        return Step.Refused(reason)
    }

    /** The tool's action word → [Action], or null. */
    fun parse(word: String): Action? = when (word.lowercase().trim()) {
        "screen_off", "lock" -> Action.ScreenOff
        "power_off", "shutdown" -> Action.PowerOff
        "restart", "reboot" -> Action.Restart
        else -> null
    }

    private fun label(action: Action) = when (action) {
        Action.ScreenOff -> "lock the screen"
        Action.PowerOff -> "power off"
        Action.Restart -> "restart"
    }

    private fun expired() = clock() - since > WINDOW_MS

    companion object {
        const val WINDOW_MS = 30_000L
    }
}
