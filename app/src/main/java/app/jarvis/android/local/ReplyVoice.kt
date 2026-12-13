package app.jarvis.android.local

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.jarvis.android.Diag
import app.jarvis.android.audio.VoiceVolume
import java.util.Locale

/**
 * The phone's own voice for [LocalTurn]'s short replies and notices, at JARVIS's voice volume.
 * [onReplyDone] runs on the main thread when a reply has been spoken (or failed).
 */
class ReplyVoice(private val context: Context, private val main: Handler, private val onReplyDone: () -> Unit) {
    private var tts: TextToSpeech? = null

    @Volatile var ready = false
        private set
    private var partDone: ((Int) -> Unit)? = null
    private var lastPart = 0

    fun warmUp() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            // Some phones have no English (India) voice; speaking then stays silent. Fall back.
            val usable = listOf(Locale("en", "IN"), Locale.US, Locale.getDefault()).firstOrNull { locale ->
                (tts?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE
            }
            if (usable == null) Diag.w("local: the phone's voice has no usable language")
            tts?.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = SelfVoice.started()
                override fun onDone(utteranceId: String?) {
                    SelfVoice.ended()
                    if (utteranceId?.startsWith(PART) == true) utteranceId.removePrefix(PART).toIntOrNull()?.let { i -> main.post { partDone?.invoke(i) } }
                    if (utteranceId == REPLY) main.post { partDone?.invoke(lastPart); partDone = null; onReplyDone() }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { SelfVoice.ended(); if (utteranceId == REPLY) main.post { partDone = null; onReplyDone() } }
            })
        }
    }

    /** Speaks a turn's reply; false if the voice isn't ready (nothing is spoken then). */
    fun reply(text: String): Boolean {
        val voice = tts?.takeIf { ready } ?: return false
        voice.speak(text, TextToSpeech.QUEUE_FLUSH, VoiceVolume.ttsParams(), REPLY)
        return true
    }

    /**
     * Speaks [parts] one after another as one reply; [done] gets each part's index once that part
     * was spoken to the end (a stopped or failed part is never reported). False if not ready.
     */
    fun parts(parts: List<String>, done: (Int) -> Unit): Boolean {
        val voice = tts?.takeIf { ready } ?: return false
        if (parts.isEmpty()) return reply("")
        partDone = done
        lastPart = parts.lastIndex
        parts.forEachIndexed { i, text ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            voice.speak(text, mode, VoiceVolume.ttsParams(), if (i == parts.lastIndex) REPLY else "$PART$i")
        }
        return true
    }

    /** Stops speaking now (headphones unplugged during a private briefing); the reply counts as done. */
    fun stop() {
        partDone = null
        tts?.stop()
        main.post(onReplyDone)
    }

    /** Says [text] outside a turn, once the voice has started if it wasn't yet. */
    fun notice(text: String) {
        warmUp()
        main.postDelayed({
            val voice = tts?.takeIf { ready }
            if (voice != null) voice.speak(text, TextToSpeech.QUEUE_ADD, VoiceVolume.ttsParams(), "notice") else Diag.w("local: no voice for a notice")
        }, if (ready) 0 else WARMUP_MS)
    }

    fun shutDown() {
        tts?.shutdown()
        tts = null
        ready = false
    }

    companion object {
        const val WARMUP_MS = 1_200L
        private const val REPLY = "reply"
        private const val PART = "part:"
    }
}
