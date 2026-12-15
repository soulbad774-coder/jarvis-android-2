package app.jarvis.android.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import app.jarvis.android.Diag

/**
 * Pauses other audio (music, videos) while the user talks to the assistant, like Google
 * Assistant does: transient audio focus; the music app resumes when it is given back.
 */
class MusicPause(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    @Volatile private var held = false
    @Volatile private var keyPaused = false
    /** Something was playing when the user called; it should be playing again after the turn. */
    @Volatile private var interrupted = false
    private val ensurePlaying = Runnable {
        // Some players (YouTube, seen on the test phone) stay paused after two quick focus losses,
        // e.g. listening and then the spoken reply. A user who can't touch the phone would be
        // left with a frozen video, so press Play once.
        if (!held && !othersPlaying()) {
            key(KeyEvent.KEYCODE_MEDIA_PLAY)
            Diag.i("audio: player didn't resume by itself, sent Play")
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private val verify = Runnable {
        // Some players ignore a focus loss; check, and press Pause for them (Play again after).
        if (held && othersPlaying()) {
            key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            keyPaused = true
            Diag.i("audio: player kept playing, sent Pause")
        }
    }

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        // A music app we just started takes focus back; then there is nothing to give back.
        .setOnAudioFocusChangeListener { change -> if (change < 0) held = false }
        .build()

    fun pause() {
        if (held) return
        val wasPlaying = audio.isMusicActive
        held = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (held && wasPlaying) {
            interrupted = true
            main.removeCallbacks(ensurePlaying)
            Diag.i("audio: other audio paused while listening")
            main.postDelayed(verify, VERIFY_MS)
        }
    }

    /**
     * Waits until other audio has really stopped, pressing Pause if the player ignores the focus
     * loss. [then] gets false if it still plays after [maxMs]: then nobody should listen, or the
     * video's own words would be taken as a command.
     */
    fun awaitQuiet(maxMs: Long, then: (Boolean) -> Unit) {
        val start = android.os.SystemClock.elapsedRealtime()
        var pressed = false
        fun poll() {
            val waited = android.os.SystemClock.elapsedRealtime() - start
            when {
                !othersPlaying() -> then(true)
                waited >= maxMs -> then(false)
                else -> {
                    if (!pressed && waited >= PRESS_AFTER_MS) {
                        pressed = true
                        main.removeCallbacks(verify)
                        key(KeyEvent.KEYCODE_MEDIA_PAUSE)
                        keyPaused = true
                        Diag.i("audio: player still playing, sent Pause")
                    }
                    main.postDelayed(::poll, 50)
                }
            }
        }
        poll()
    }

    private fun key(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** Another app is playing music or video right now (our replies use USAGE_ASSISTANT). */
    fun othersPlaying(): Boolean = othersPlaying(audio)

    fun resume() {
        main.removeCallbacks(verify)
        if (keyPaused) {
            keyPaused = false
            key(KeyEvent.KEYCODE_MEDIA_PLAY)
        }
        if (interrupted) {
            interrupted = false
            main.postDelayed(ensurePlaying, ENSURE_MS)
        }
        if (!held) return
        held = false
        audio.abandonAudioFocusRequest(request)
    }

    /** Gives focus back without asking the player to play (it was told to stop or changed). */
    fun release() {
        main.removeCallbacks(verify)
        main.removeCallbacks(ensurePlaying)
        keyPaused = false
        interrupted = false
        if (!held) return
        held = false
        audio.abandonAudioFocusRequest(request)
    }

    private companion object {
        const val VERIFY_MS = 120L
        const val PRESS_AFTER_MS = 120L
        const val ENSURE_MS = 1_500L
    }
}

/** True while some app plays media; pair it with "our speaker is silent" during a session. */
fun othersPlaying(audio: AudioManager): Boolean =
    audio.isMusicActive && audio.activePlaybackConfigurations.any {
        it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA || it.audioAttributes.usage == AudioAttributes.USAGE_UNKNOWN
    }
