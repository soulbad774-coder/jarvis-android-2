package app.jarvis.android.data

import android.content.Context
import android.content.SharedPreferences
import app.jarvis.android.assistant.Languages

/** Plain preferences (no secrets). Defaults match the desktop app. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE).also { LiveModels.attach(context) }

    /** The newest live-voice model the key can use ([LiveModels]), unless one was set by hand. */
    var model: String
        get() = prefs.getString("model", null)?.takeIf { it != DEFAULT_MODEL } ?: LiveModels.current()
        set(value) = prefs.edit().putString("model", value).apply()

    var voice: String
        get() = prefs.getString("voice", "Puck") ?: "Puck"
        set(value) = prefs.edit().putString("voice", value).apply()

    /** "auto", "hinglish" or a language code (assistant/Languages), as on desktop. Old values
     *  "english"/"hindi" read as "en"/"hi"; unknown ones as "auto". */
    var replyLanguage: String
        get() = Languages.normalize(prefs.getString("reply_language", Languages.AUTO))
        set(value) = prefs.edit().putString("reply_language", Languages.normalize(value)).apply()

    /** Mute the mic while the assistant speaks, unless headphones are in use. */
    var halfDuplex: Boolean
        get() = prefs.getBoolean("half_duplex", true)
        set(value) = prefs.edit().putBoolean("half_duplex", value).apply()

    /** Usage statistics: null = not asked yet (off), then the user's answer. Never content. */
    var analyticsConsent: Boolean?
        get() = if (prefs.contains("analytics_consent")) prefs.getBoolean("analytics_consent", false) else null
        set(value) = prefs.edit().apply { if (value == null) remove("analytics_consent") else putBoolean("analytics_consent", value) }.apply()

    /** Simple commands always run on the phone first; an old "off" saved by earlier versions is ignored. */
    val localCommands: Boolean get() = true

    /**
     * Let local commands use the phone's network speech service when it has no on-device one.
     * Off by default: that service sends the audio to its provider (usually Google).
     */
    var networkSpeech: Boolean
        get() = prefs.getBoolean("network_speech", false)
        set(value) = prefs.edit().putBoolean("network_speech", value).apply()

    /** Opt-in spoken notification briefings ([app.jarvis.android.notify.Briefer]). */
    var briefingOn: Boolean
        get() = prefs.getBoolean("briefing_on", false)
        set(value) = prefs.edit().putBoolean("briefing_on", value).apply()

    /** Apps the briefing may read (package names); empty until the user chooses. */
    var briefingApps: Set<String>
        get() = prefs.getStringSet("briefing_apps", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("briefing_apps", value).apply()

    /** Apps allowed to trigger the spoken incoming-message prompt. */
    var messageWatchOn: Boolean
        get() = prefs.getBoolean("message_watch_on", false)
        set(value) = prefs.edit().putBoolean("message_watch_on", value).apply()

    var messageWatchApps: Set<String>
        get() = prefs.getStringSet("message_watch_apps", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("message_watch_apps", value).apply()

    /** Keep the inbuilt music queue repeating after its last track. */
    var musicLoop: Boolean
        get() = prefs.getBoolean("music_loop", true)
        set(value) = prefs.edit().putBoolean("music_loop", value).apply()

    /** Show spoken reply captions under the floating orb. */
    var overlayCaptions: Boolean
        get() = prefs.getBoolean("overlay_captions", true)
        set(value) = prefs.edit().putBoolean("overlay_captions", value).apply()

    /** Apps the briefing reads first. */
    var briefingPriority: Set<String>
        get() = prefs.getStringSet("briefing_priority", emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet("briefing_priority", value).apply()

    /**
     * Routine learning and use were removed: always off, whatever an earlier version saved
     * ("routines_learning", "routines_on"). Saved routines and phrases stay on disk, unused.
     */
    val routinesLearning: Boolean get() = false
    val routinesOn: Boolean get() = false

    /** Seconds JARVIS waits for the next command after one is done (0 = until told to stop). */
    var listenSeconds: Int
        get() = prefs.getInt("listen_seconds", app.jarvis.android.local.ListenWindow.DEFAULT_SECONDS)
        set(value) = prefs.edit().putInt("listen_seconds", value).apply()

    /** JARVIS works on a locked phone (opened from the assistant button), for safe requests and confirmed calls ([LockedUse]). */
    var lockScreenUse: Boolean
        get() = prefs.getBoolean("lock_screen_use", true)
        set(value) = prefs.edit().putBoolean("lock_screen_use", value).apply()

    /** Learning from use (learn/Habits) was removed: always off, whatever was saved; its data is kept. */
    val learning: Boolean get() = false

    /** The first-run setup was finished (or skipped) once. */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(value) = prefs.edit().putBoolean("onboarded", value).apply()


    /** The on-screen sign while JARVIS listens for a command: "small", "big" or "off". */
    var listeningSign: String
        get() = prefs.getString("listening_sign", SIGN_SMALL) ?: SIGN_SMALL
        set(value) = prefs.edit().putString("listening_sign", value).apply()

    /** The last city asked about; weather questions without a city use it. */
    var homeCity: String
        get() = prefs.getString("home_city", "") ?: ""
        set(value) = prefs.edit().putString("home_city", value).apply()

    /** Calls [onChange] after any setting changes, from any screen or the notification. */
    fun watch(onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> onChange() }
            .also(prefs::registerOnSharedPreferenceChangeListener)

    fun unwatch(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(listener)

    val speechLanguages: List<String> = listOf("en-IN", "hi-IN")

    companion object {
        const val DEFAULT_MODEL = "gemini-3.1-flash-live-preview"
        const val SIGN_SMALL = "small"
        const val SIGN_BIG = "big"
        const val SIGN_OFF = "off"
    }
}
