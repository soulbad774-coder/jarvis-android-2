package app.jarvis.android.control

import android.content.Context
import app.jarvis.android.local.LocalCommand

/**
 * What anyone may ask JARVIS while the phone is locked.
 */
object LockedUse {
    /** Gemini tools that work on a locked phone. Every other tool answers "unlock first". */
    val TOOLS = setOf(
        "get_current_datetime", "get_weather", "device_control", "media_control",
        "play_song", "set_alarm", "set_timer", "call_contact",
    )

    fun allowsTool(name: String): Boolean = name in TOOLS

    fun allows(command: LocalCommand): Boolean = when (command) {
        LocalCommand.Time, LocalCommand.Date, LocalCommand.Battery, LocalCommand.Stop, LocalCommand.Help, LocalCommand.StopListening, LocalCommand.TurnOff,
        is LocalCommand.Torch, is LocalCommand.SetVolume, is LocalCommand.StepVolume, is LocalCommand.Mute,
        is LocalCommand.Media, is LocalCommand.Timer, is LocalCommand.Alarm,
        -> true
        else -> false
    }

    const val UNLOCK_FIRST = "That needs the phone unlocked."

    const val TOOL_REFUSAL =
        "The phone is locked, so this isn't available. Tell the user it needs the phone unlocked. " +
            "While locked: time, weather, flashlight, volume, music, alarms, timers and calls work."

    fun locked(context: Context): Boolean =
        context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
}
