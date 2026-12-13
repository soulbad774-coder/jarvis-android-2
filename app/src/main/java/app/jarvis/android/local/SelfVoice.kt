package app.jarvis.android.local

import android.os.SystemClock

/** Whether JARVIS's own voice is speaking now or just was, so it can't wake itself. */
object SelfVoice {
    @Volatile private var speaking = false
    @Volatile private var endedAt = 0L

    fun started() {
        speaking = true
    }

    fun ended() {
        speaking = false
        endedAt = SystemClock.elapsedRealtime()
    }

    fun recent(): Boolean = speaking || SystemClock.elapsedRealtime() - endedAt < TAIL_MS

    private const val TAIL_MS = 1_500L
}
