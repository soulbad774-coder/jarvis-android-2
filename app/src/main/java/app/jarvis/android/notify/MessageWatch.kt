package app.jarvis.android.notify

import android.Manifest
import app.jarvis.android.audio.VoiceVolume
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import app.jarvis.android.Diag
import app.jarvis.android.assistant.VoiceSession
import app.jarvis.android.local.LocalTurn
import java.util.Locale

/**
 * The "watch my messages" scene: for a while, JARVIS stays quiet and says out loud only when
 * a person needs the user ([WatchRules]), and asks before reading new message previews aloud.
 * Prompts and answers stay on the phone.
 */
object MessageWatch {
    @Volatile var untilMillis = 0L
        private set
    private var rules = WatchRules()
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private var pendingPrompt: Pair<Context, String>? = null
    @Volatile private var pendingRead: PendingRead? = null
    private val prompted = LinkedHashMap<String, Long>()

    private data class PendingRead(val message: String, val app: String, val sender: String, val atMillis: Long)

    val watching: Boolean get() = System.currentTimeMillis() < untilMillis

    fun start(minutes: Int) {
        untilMillis = System.currentTimeMillis() + minutes * 60_000L
        rules = WatchRules()
        Diag.i("watch: on for $minutes min")
    }

    fun stop() {
        untilMillis = 0L
        main.post(::shutDown)
        Diag.i("watch: off")
    }

    /** Called by [NotificationWatch] for every new notification. */
    fun posted(context: Context, n: Seen) {
        if (n.packageName == context.packageName) return
        val kind = Triage.classify(n).kind
        val isMessage = kind == Triage.Kind.Mail ||
            (kind == Triage.Kind.Needs &&
                n.category !in setOf("missed_call", "reminder", "event", "alarm") &&
                !n.text.contains("missed call", ignoreCase = true))
        if (isMessage) {
            val settings = app.jarvis.android.data.Settings(context)
            if (!settings.messageWatchOn || n.packageName !in settings.messageWatchApps) return
            if (claimPrompt(n, System.currentTimeMillis())) promptToRead(context, n)
            return
        }
        if (!watching) return
        val audio = context.getSystemService(AudioManager::class.java)
        val silent = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
        // Already read out by a briefing or "what did I miss?", or already announced: not again.
        val briefed = Briefed.get(context)
        val id = Triage.idOf(n)
        if (briefed.told(id)) return
        val line = rules.decide(n, System.currentTimeMillis(), silent, VoiceSession.get(context).active) ?: return
        briefed.announced(id)
        Diag.i("watch: speaking up")
        main.post { say(context.applicationContext, line) }
    }

    /** Consumes the first answer to an incoming-message read prompt locally; notification text never goes to Gemini. */
    fun answerReadPrompt(context: Context, answer: String): Boolean {
        val pending = pendingRead ?: return false
        pendingRead = null
        if (System.currentTimeMillis() - pending.atMillis > READ_ANSWER_MS) {
            LocalTurn.get(context).answerIncomingMessage("Boss, woh message prompt expire ho gaya. Naya message aaye toh main poochunga.")
            return true
        }
        val words = answer.lowercase().trim()
        val yes = Regex("""\b(haan|han|haa|yes|yeah|yep|padho|read it|go ahead)\b""").containsMatchIn(words)
        val no = Regex("""\b(no|nahi|nahin|mat|don't|dont|stop|cancel|nahi padho)\b""").containsMatchIn(words)
        if (yes && !no) {
            LocalTurn.get(context).answerIncomingMessage(
                "The user agreed to read this incoming message and draft a suggested reply. " +
                    "Sender: ${pending.sender}. App: ${pending.app}. Message: ${pending.message}. " +
                    "Suggest a concise reply in the user's language. Never send it until you read back the exact reply and the user explicitly confirms."
            )
        } else {
            LocalTurn.get(context).answerIncomingMessage("Theek hai Boss, main nahi padhunga.", sendToGemini = false)
        }
        return true
    }

    private fun promptToRead(context: Context, n: Seen) {
        if (VoiceSession.get(context).active || LocalTurn.get(context).active) {
            main.post { say(context.applicationContext, "${n.app} se ${n.title.ifBlank { "kisi ne" }} ka message aaya hai.") }
            return
        }
        val sender = n.title.ifBlank { n.app }
        val line = "Boss, ${n.app} par $sender ka message aaya hai. Main padh kar reply suggest karun?"
        pendingRead = PendingRead(
            n.text.take(MAX_READ_LENGTH).ifBlank { "Is message ka preview available nahi hai." },
            n.app,
            sender,
            System.currentTimeMillis(),
        )
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingRead = null
            main.post { say(context.applicationContext, "${n.app} se $sender ka message aaya hai.") }
            return
        }
        main.post { speakPrompt(context.applicationContext, line) }
    }

    private fun speakPrompt(context: Context, line: String) {
        app.jarvis.android.control.ActiveIndicator.setCaption(context, line)
        pendingPrompt = context to line
        val voice = tts
        if (voice != null) {
            if (ttsReady) dispatchPendingPrompt()
            return
        }
        lateinit var created: TextToSpeech
        created = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) {
                pendingRead = null
                Diag.w("watch: no voice for incoming message")
                return@TextToSpeech
            }
            listOf(Locale("en", "IN"), Locale.US, Locale.getDefault()).firstOrNull { created.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
            created.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            ttsReady = true
            dispatchPendingPrompt()
        }
        tts = created
    }

    private fun setPromptListener(voice: TextToSpeech, context: Context) {
        voice.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId == INCOMING_PROMPT) main.post {
                    val started = runCatching { LocalTurn.get(context).start() }.getOrDefault(false)
                    if (!started) {
                        pendingRead = null
                        say(context, "Boss, voice listening isn't available right now.")
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == INCOMING_PROMPT) pendingRead = null
                Diag.w("watch: incoming message prompt failed")
            }
        })
    }

    private fun dispatchPendingPrompt() {
        val (context, line) = pendingPrompt ?: return
        pendingPrompt = null
        val voice = tts ?: return
        setPromptListener(voice, context)
        voice.speak(line, TextToSpeech.QUEUE_FLUSH, VoiceVolume.ttsParams(), INCOMING_PROMPT)
    }

    private fun say(context: Context, line: String) {
        app.jarvis.android.control.ActiveIndicator.setCaption(context, line)
        tts?.let {
            it.speak(line, TextToSpeech.QUEUE_ADD, VoiceVolume.ttsParams(), "watch")
            return
        }
        lateinit var voice: TextToSpeech
        voice = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Diag.w("watch: no voice")
                return@TextToSpeech
            }
            listOf(Locale("en", "IN"), Locale.US, Locale.getDefault()).firstOrNull { voice.setLanguage(it) >= TextToSpeech.LANG_AVAILABLE }
            voice.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            ttsReady = true
            voice.speak(line, TextToSpeech.QUEUE_ADD, VoiceVolume.ttsParams(), "watch")
            dispatchPendingPrompt()
        }
        tts = voice
    }

    private fun shutDown() {
        tts?.shutdown()
        tts = null
        ttsReady = false
        pendingPrompt = null
    }

    @Synchronized
    private fun claimPrompt(n: Seen, now: Long): Boolean {
        val key = Triage.idOf(n)
        prompted.entries.removeAll { now - it.value > PROMPT_DUPLICATE_MS }
        if (now - (prompted[key] ?: Long.MIN_VALUE / 2) < PROMPT_DUPLICATE_MS) return false
        prompted[key] = now
        while (prompted.size > MAX_PROMPT_KEYS) prompted.remove(prompted.keys.first())
        return true
    }

    private const val INCOMING_PROMPT = "incoming-message-prompt"
    private const val MAX_READ_LENGTH = 1000
    private const val READ_ANSWER_MS = 30_000L
    private const val PROMPT_DUPLICATE_MS = 60_000L
    private const val MAX_PROMPT_KEYS = 100
}
