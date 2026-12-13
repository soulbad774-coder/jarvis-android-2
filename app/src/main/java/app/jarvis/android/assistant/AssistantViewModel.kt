package app.jarvis.android.assistant

import android.app.Application
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import app.jarvis.android.data.Settings
import app.jarvis.android.learn.Habits
import app.jarvis.android.local.ActivityLog
import app.jarvis.android.local.LocalCommand
import app.jarvis.android.local.LocalPhase
import app.jarvis.android.local.LocalTurn
import app.jarvis.android.task.Task
import app.jarvis.android.task.TaskTracker
import app.jarvis.android.data.UsageStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.asStateFlow

/** The screen's handle on the voice session, which outlives the screen. */
class AssistantViewModel(app: Application) : AndroidViewModel(app) {
    private val session = VoiceSession.get(app)

    val state: StateFlow<UiState> = session.state
    val level: StateFlow<Float> = session.level
    val task: StateFlow<Task?> = TaskTracker.current
    private val settings = Settings(app)
    private val local = LocalTurn.get(app)

    val localPhase: StateFlow<LocalPhase> = local.phase

    val activity: StateFlow<List<ActivityLog.Entry>> = ActivityLog.entries

    /** Home's quick actions: run on the phone at once; returns the reply to show. */
    fun quick(command: LocalCommand): String = local.runNow(command)

    fun clearActivity() = ActivityLog.clear()

    private val habits get() = Habits.get(getApplication())

    val learning: Boolean
        get() = settings.learning

    /** Home's quick actions: the user's most used phone commands, once there are some. */
    fun favourites(): List<LocalCommand> = if (settings.learning) habits.top(4) else emptyList()

    /** What has been learned, in plain words for Settings. */
    fun learnedSummary(): String {
        val summary = habits.summary(java.time.LocalTime.now().hour)
        val phrases = habits.learnedPhrases()
        return listOfNotNull(
            summary.ifEmpty { null },
            if (phrases > 0) "$phrases of your own phrases now run on the phone." else null,
        ).joinToString(" ").ifEmpty { "Nothing yet." }
    }

    fun forgetLearned() = habits.forget()

    /** Settings → "Add key": shows the key step again (the app works without a key, phone commands only). */
    var addingKey by androidx.compose.runtime.mutableStateOf(false)

    var onboarded: Boolean
        get() = settings.onboarded
        set(value) { settings.onboarded = value }

    var replyLanguage: String
        get() = settings.replyLanguage
        set(value) { settings.replyLanguage = value }




    var networkSpeech: Boolean
        get() = settings.networkSpeech
        set(value) { settings.networkSpeech = value }

    /** "on-device", "offline", "network" or null (Gemini hears everything). */
    val speechEngine: String? get() = local.recogniser()

    /** Samsung and others stop background apps unless they're exempt from battery saving. */
    val batteryExempt: Boolean
        get() = getApplication<Application>().getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(getApplication<Application>().packageName)

    suspend fun saveKey(key: String): String? = session.saveKey(key)

    fun forgetKey() = session.forgetKey()

    /** The mic button: Gemini with a key; without one, a phone-only command turn. */
    fun start() {
        if (!state.value.hasKey && local.start()) return
        session.start()
    }

    fun stop() = session.stop("Stop button")

    fun interrupt() = session.interrupt()

    fun permissionAnswered(granted: Boolean) = session.permissionAnswered(granted)

    fun micUnavailable() = session.micUnavailable()

    var analyticsConsent: Boolean?
        get() = settings.analyticsConsent
        set(value) {
            settings.analyticsConsent = value
            UsageStats.applyConsent(getApplication())
        }
}
