package app.jarvis.android.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.jarvis.android.Branding
import app.jarvis.android.BuildConfig
import app.jarvis.android.Diag
import app.jarvis.android.MainActivity
import app.jarvis.android.local.ActivityLog
import app.jarvis.android.local.LocalActions
import app.jarvis.android.local.LocalCommand
import app.jarvis.android.local.LocalTurn
import app.jarvis.android.local.MediaKey
import app.jarvis.android.local.NavRouter
import app.jarvis.android.local.SkippedSteps
import app.jarvis.android.local.Steps
import app.jarvis.android.learn.Habits
import app.jarvis.android.data.Settings as AppSettings
import app.jarvis.android.data.CommunitySettings
import app.jarvis.android.data.CommunityRepository
import app.jarvis.android.R
import app.jarvis.android.control.ControlService
import app.jarvis.android.control.LockedUse
import app.jarvis.android.live.FunctionCall
import app.jarvis.android.live.FunctionResult
import app.jarvis.android.tools.AppTools
import app.jarvis.android.tools.BookingTools
import app.jarvis.android.tools.CalendarTools
import app.jarvis.android.tools.ClockTools
import app.jarvis.android.tools.CommsTools
import app.jarvis.android.tools.DeviceTools
import app.jarvis.android.tools.InfoTools
import app.jarvis.android.tools.MailTools
import app.jarvis.android.tools.MediaTools
import app.jarvis.android.tools.MemoryTools
import app.jarvis.android.tools.NotifyTools
import app.jarvis.android.tools.ReminderTools
import app.jarvis.android.tools.Results
import app.jarvis.android.tools.PowerTools
import app.jarvis.android.tools.ScreenTools
import app.jarvis.android.tools.StudioTools
import app.jarvis.android.tools.ToolHost
import app.jarvis.android.task.Capabilities
import app.jarvis.android.task.DuplicateGuard
import app.jarvis.android.task.Finish
import app.jarvis.android.task.Risk
import app.jarvis.android.task.TaskTracker
import app.jarvis.android.task.TurnTrust
import app.jarvis.android.notify.Replies
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs the model's tool calls in order and answers them. Apps open only after the spoken
 * reply, one per turn; anything that sends or calls is finished by the user in that app.
 * Android blocks opening apps while JARVIS is in the background, so then a notification
 * waits for the user's tap instead.
 */
class ToolRunner(
    override val context: Context,
    override val http: OkHttpClient,
    private val scope: CoroutineScope,
    private val answer: (List<FunctionResult>) -> Unit,
    private val askPermission: (String) -> Unit,
    private val onScreen: () -> Boolean,
    private val note: (String) -> Unit,
    private val endSoon: () -> Unit,
) : ToolHost {
    private val tools = (
        CommsTools.all() + ClockTools.all() + ReminderTools.all() + MediaTools.all() + InfoTools.all() +
            // Play build: no tool lets Gemini read or operate the screen (Play's Accessibility policy).
            (if (BuildConfig.AI_SCREEN_CONTROL) ScreenTools.all() + BookingTools.all() else emptyList()) +
            AppTools.all() + DeviceTools.all() + NotifyTools.all() + CalendarTools.all() + MailTools.all() + MemoryTools.all() + StudioTools.all() +
            // Screen/power actions go through Phone control, which the Play build keeps for the user's own voice only.
            (if (BuildConfig.AI_SCREEN_CONTROL) PowerTools.all() else emptyList())
        ).associateBy { it.name }

    private val duplicates = DuplicateGuard()
    private val trust = TurnTrust()
    private val loops = app.jarvis.android.task.LoopGuard()
    private val cancelled = Collections.synchronizedSet(mutableSetOf<String>())
    private class Pending(val intent: Intent, val label: String, val then: (suspend () -> String?)?)

    @Volatile private var pending: Pending? = null
    // What the user said and which tools ran since the last turn, for [afterTurn].
    private val heard = StringBuffer()
    private val NAV_WORDS = 5
    @Volatile private var offDone = false
    @Volatile private var dictatingAt = -DICTATION_MS
    private val used = Collections.synchronizedList(mutableListOf<SkippedSteps.Used>())

    fun declarations(): JSONArray = JSONArray().apply {
        tools.values.filter { Capabilities.of(it.name) != null }.forEach { put(it.declaration()) }
    }

    fun handle(calls: List<FunctionCall>) {
        calls.forEach { used += SkippedSteps.Used(it.name, it.args.optString("action")) }
        if (calls.any { it.name in DICTATION_TOOLS }) dictatingAt = android.os.SystemClock.elapsedRealtime()
        scope.launch(Dispatchers.Default) {
            val results = calls.map { call ->
                // Only tools in the capability registry run; the model can't invent others.
                val capability = Capabilities.of(call.name)
                val tool = tools[call.name]?.takeIf { capability != null }
                val args = call.args.toString()
                val sensitive = capability != null && capability.risk >= Risk.High
                val clean = trust.mayLearn
                val response = if (tool == null) {
                    Results.failed("unknown_tool", "There is no tool called ${call.name}.")
                } else if (LockedUse.locked(context) && !LockedUse.allowsTool(call.name)) {
                    Diag.i("tool: ${call.name} refused, phone locked")
                    Results.failed("locked", LockedUse.TOOL_REFUSAL)
                } else if (sensitive && !duplicates.allow(call.name, args)) {
                    Diag.w("tool: ${call.name} refused as a duplicate")
                    Results.failed("duplicate", "This exact action was just done. Tell the user; repeat only if they ask again in new words.")
                } else if (trust.verdict(capability!!) == TurnTrust.Verdict.AskUser && !allowedAfterScreen(capability.title)) {
                    Diag.i("tool: ${call.name} held, screen text was read this turn")
                    Results.failed(
                        "not_allowed",
                        "Screen text was read this turn, so this needed the user's Allow tap and it wasn't given. " +
                            "Ask the user in your own words whether they want it; do it only if they say so.",
                    )
                } else {
                    TaskTracker.step(call.name, capability.title)
                    try {
                        withTimeout(if (call.name == "hand_to_user") HANDOVER_TIMEOUT_MS else TIMEOUT_MS) { tool.run(call.args, this@ToolRunner) }
                    } catch (_: TimeoutCancellationException) {
                        Results.failed("timeout", "That took too long. Say so and offer to try again.")
                    } catch (e: Exception) {
                        Diag.w("tool: ${call.name} crashed: ${e.javaClass.simpleName}")
                        Results.failed("error", "Something went wrong on the phone. Say so plainly.")
                    }
                }
                Diag.i("tool: ${call.name} -> ${response.optString("status")} ${response.optString("code")}".trim())
                if (tool != null) coach(call.name, args, response)
                if (tool != null) trust.after(call.name)
                val status = response.optString("status")
                if (status == "done" && clean) learnFrom(call)
                if (sensitive && status != "done" && status != "needs_user_tap") duplicates.forget(call.name, args)
                if (tool != null && response.optString("code") != "duplicate") {
                    val handover = capability?.handover.orEmpty().takeIf { status == "done" || status == "needs_user_tap" }.orEmpty()
                    TaskTracker.result(call.name, status, handover)
                    if (TaskTracker.takeCompletionNotice()) {
                        note("Boss, the task JARVIS was monitoring has completed successfully.")
                    }
                }
                val outcome = if (capability?.finish == Finish.User && status == "done") "Opened; you finish it." else ActivityLog.statusLabel(status)
                ActivityLog.add(ActivityLog.Entry(capability?.title ?: ActivityLog.toolLabel(call.name), outcome, local = false))
                FunctionResult(call.id, call.name, response)
            }
            answer(results.filterNot { it.id in cancelled })
        }
    }

    /** Adds a short note to the result when the run is going in circles or a failure has a known way out. */
    private fun coach(tool: String, args: String, response: JSONObject) {
        val failed = response.optString("status") == "failed"
        val advice = loops.observe(tool, args, response.optString("message").hashCode(), failed)
            ?: if (failed) app.jarvis.android.task.Recovery.hint(response.optString("code")) else null
        if (advice != null) {
            Diag.i("tool: coach note on $tool")
            response.put("coach", advice)
        }
    }

    fun cancel(ids: List<String>) {
        cancelled += ids
    }

    /** The user spoke or typed: their words lead again ([TurnTrust]) and may answer a reply read-back. */
    fun userSpoke(text: String = "") {
        blockCommunityUser(text)
        val watchWords = app.jarvis.android.local.HindiWords.latin(text).lowercase()
        if (listOf("tell me when", "notify me when", "jab khatam", "khatam karega", "complete ho", "finish ho", "done ho jaye", "kaam khatam", "work completes").any { it in watchWords }) {
            TaskTracker.watchForCompletion()
            watchNamedOrForegroundApp(text)
        }
        trust.userSpoke()
        if (text.isNotBlank()) loops.reset()
        Replies.heard(text)
        CommsTools.userSpoke(text)
        MailTools.userSpoke(text)
        heard.append(text)
        if (text.isNotBlank()) Habits.get(context).stopExpecting()
        offCommand(heard.toString())
        phoneCommand(heard.toString())
    }

    /** Explicit voice command: "Jarvis, block username/1234". Numeric IDs are never persisted on-device. */
    private fun blockCommunityUser(spoken: String) {
        val normalized = app.jarvis.android.local.HindiWords.latin(spoken).trim()
            .replace(Regex("^[,!?]+|[,!?]+$"), "")
        val match = Regex("(?i)^(?:jarvis[, ]+)?block\\s+(@?[a-z0-9_]{3,20}|[0-9]{4})$").find(normalized) ?: return
        val target = match.groupValues[1].removePrefix("@").lowercase()
        if (!target.matches(Regex("[0-9]{4}"))) {
            val community = CommunitySettings(context)
            community.blockedUsers = community.blockedUsers + target
        }
        runCatching {
            CommunityRepository.block(
                target,
                { note("Okay, $target is blocked.") },
                { note("I couldn't confirm the block with the Community server. Please try again.") },
            )
        }.onFailure {
            note(if (target.matches(Regex("[0-9]{4}")) ) "The private ID could not be checked because Community is offline." else "The user is blocked on this phone; server sync is unavailable.")
            Diag.w("community: server block unavailable: ${it.javaClass.simpleName}")
        }
        Diag.i("community: explicit block command processed")
    }

    /** Resolve the app named in the user's request from all installed launcher apps; if unnamed, watch the current foreground app. */
    private fun watchNamedOrForegroundApp(spoken: String) {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val installed = runCatching {
            pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
        }.getOrDefault(emptyList())
        val words = app.jarvis.android.local.HindiWords.latin(spoken).lowercase()
        val compactWords = words.replace(Regex("[^a-z0-9]"), "")
        val named = installed.filter { (_, label) -> label.length >= 3 && compactWords.contains(label.lowercase().replace(Regex("[^a-z0-9]"), "")) }.maxByOrNull { it.second.length }
        val foreground = ControlService.instance?.foregroundPackage().orEmpty()
        val selected = named ?: installed.firstOrNull { it.first == foreground }
        if (selected != null) {
            TaskTracker.watchExternalApp(selected.first, selected.second)
            Diag.i("task: watching requested app ${selected.second}")
        } else {
            Diag.i("task: completion watch requested; no app could be identified")
        }
    }

    /** Numbers and taps have no Gemini tool: said in a chat, the chat ends and the phone does them. */
    private fun phoneCommand(said: String) {
        if (offDone || android.os.SystemClock.elapsedRealtime() - dictatingAt < DICTATION_MS) return
        val words = said.trim().split(Regex("\\s+"))
        val numbersOn = app.jarvis.android.control.ControlService.instance?.numbers?.showing == true
        val tail = (1..minOf(4, words.size)).map { words.takeLast(it).joinToString(" ") }.firstOrNull { t ->
            when (NavRouter.match(t)) {
                LocalCommand.ShowNumbers, LocalCommand.HideNumbers, LocalCommand.ShowGrid -> true
                is LocalCommand.TapNumber -> numbersOn
                else -> false
            }
        } ?: return
        offDone = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Diag.i("tool: phone command in a Gemini chat, handing back to the phone")
            app.jarvis.android.assistant.VoiceSession.get(context).stop("phone command")
            LocalTurn.get(context).takeOver(tail)
        }
    }

    /** "Turn off Jarvis" or "microphone off" said inside a Gemini chat works as it does on the phone. */
    private fun offCommand(said: String) {
        // While a message is being written, "Jarvis band karo" may be its words, not a command.
        if (offDone || android.os.SystemClock.elapsedRealtime() - dictatingAt < DICTATION_MS) return
        val words = app.jarvis.android.local.HindiWords.latin(said).lowercase().replace(Regex("[^a-z ]"), " ").trim().split(Regex("\\s+"))
        val endings = (1..minOf(5, words.size)).map { words.takeLast(it).joinToString(" ") }
        val command = when {
            NavRouter.endsWithTurnOff(said) -> LocalCommand.TurnOff
            endings.any { NavRouter.match(it) == LocalCommand.HandsFreeOff } -> LocalCommand.HandsFreeOff
            // A plain "stop" ends the chat only (Gemini often mishears "Jarvis": "John Wick ban karo").
            endings.any { it in CHAT_STOPS } -> {
                offDone = true
                Diag.i("tool: chat ended by the user")
                return android.os.Handler(android.os.Looper.getMainLooper()).post {
                    app.jarvis.android.assistant.VoiceSession.get(context).stop("user said stop")
                    LocalTurn.get(context).speak("Okay.")
                }.let { }
            }
            else -> return
        }
        offDone = true
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            LocalTurn.get(context).speak(LocalActions(context).run(command).reply)
        }
    }

    /**
     * Gemini's turn ended: a simple phone action the user asked for alongside other requests,
     * which Gemini didn't touch, is done on the phone now and Gemini is told ([SkippedSteps]).
     */
    fun afterTurn() {
        Habits.get(context).stopExpecting() // only the first request's own tools teach its words
        val missed = SkippedSteps.find(heard.toString(), used.toList())
        // Built-in navigation (scroll, back, home; English or Hindi) said alone, which Gemini didn't
        // act on: the phone does it, so these never depend on Gemini understanding the words.
        val nav = heard.toString().trim().takeIf { used.isEmpty() && !offDone && it.split(Regex("\\s+")).size <= NAV_WORDS }
            ?.takeIf { NavRouter.match(it).let { c -> c is LocalCommand.Scroll || c == LocalCommand.Back || c == LocalCommand.Home } }
        // Numbers and names only: the plan's outline and the tools used, never the words.
        if (heard.isNotEmpty()) Diag.i("tool: turn check (${Steps.shape(heard.toString())}; tools ${used.joinToString { it.tool }.ifEmpty { "none" }})")
        heard.setLength(0)
        used.clear()
        offDone = false
        if (nav != null) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Diag.i("tool: navigation in a Gemini chat, handing back to the phone")
                app.jarvis.android.assistant.VoiceSession.get(context).stop("phone command")
                LocalTurn.get(context).takeOver(nav)
            }
            return
        }
        if (missed.isEmpty()) return
        Diag.i("tool: Gemini skipped ${missed.size} phone step(s); the phone did them")
        val actions = LocalActions(context)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            val done = missed.filter { runCatching { !actions.run(it).reply.startsWith("Sorry") }.getOrDefault(false) }
            if (done.isNotEmpty()) {
                note("The user also asked for this and the phone has now done it: ${done.joinToString(" and ") { SkippedSteps.describe(it) }}. Tell them in one short sentence.")
            }
        }
    }

    /** JARVIS's own Allow card, which only a finger can press. No card (control off): not allowed. */
    private suspend fun allowedAfterScreen(title: String): Boolean {
        val overlay = ControlService.instance?.overlay?.takeUnless { it.stopped } ?: return false
        return overlay.confirm("$title (asked after reading the screen)")
    }

    /** Opens the app a tool queued, once the reply has been spoken. */
    fun openPending() {
        val open = pending ?: return
        pending = null
        if (!canOpenApps()) {
            offerTap(open.intent, open.label)
            return
        }
        Diag.i("tool: opening ${open.label}")
        if (start(open.intent)) open.then?.let { after -> scope.launch { after()?.let(note) } }
    }

    /** A phone command Gemini carried out: counts as use, and teaches the words that led to it. */
    private fun learnFrom(call: FunctionCall) {
        if (!AppSettings(context).learning) return
        val command = when (call.name) {
            "device_control" -> DeviceTools.command(call.args.optString("action"), call.args.optInt("percent", -1))
            "open_app" -> call.args.optString("name").trim().lowercase().takeIf { it.isNotEmpty() }?.let { LocalCommand.OpenApp(it) }
            "media_control" -> MediaKey.entries.firstOrNull { it.name.equals(call.args.optString("action"), ignoreCase = true) }?.let { LocalCommand.Media(it) }
            else -> null
        } ?: return
        val habits = Habits.get(context)
        habits.learn(command)
        habits.record(command, java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    }

    fun reset() {
        pending = null
        cancelled.clear()
        trust.userSpoke()
        loops.reset()
    }

    override fun openApp(intent: Intent, label: String, done: String, then: (suspend () -> String?)?): JSONObject {
        if (pending != null) {
            return Results.failed(
                "one_app_per_turn",
                "Another app is already opening this turn. Tell the user to ask for this one after.",
            )
        }
        if (!canOpenApps()) return offerTap(intent, label)
        pending = Pending(intent, label, then)
        return Results.done(done)
    }

    override fun endSessionSoon() = endSoon()

    override fun startNow(intent: Intent, label: String, done: String): JSONObject = when {
        !canOpenApps() -> offerTap(intent, label)
        start(intent) -> Results.done(done)
        else -> Results.failed("no_app", "The phone's $label app didn't accept it.")
    }

    override fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun requestPermission(permission: String) {
        askPermission(permission)
        // Android shows the prompt only on JARVIS's own screen; from the orb or the wake word, bring it up.
        if (!onScreen()) start(Intent(context, MainActivity::class.java))
    }

    // Android lets apps with a running Accessibility service open other apps from the background.
    private fun canOpenApps() = onScreen() || ControlService.instance != null || Settings.canDrawOverlays(context)

    /** A heads-up notification that opens [intent] when tapped (Android allows that). */
    private fun offerTap(intent: Intent, label: String): JSONObject {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Diag.w("tool: can't open $label from the background, notifications off")
            return Results.failed(
                "background",
                "Android doesn't let ${Branding.ASSISTANT_NAME} open $label from the background. Ask the user to open ${Branding.ASSISTANT_NAME} and repeat.",
            )
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(TAP_CHANNEL, "Open apps", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(
            context,
            TAP_ID,
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, TAP_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Open $label")
            .setContentText("Tap to finish what you asked.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setTimeoutAfter(TAP_TIMEOUT_MS)
            .build()
        manager.notify(TAP_ID, notification)
        Diag.i("tool: $label waits for a tap (background)")
        return Results.needsTap(label)
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        Diag.w("tool: no app for ${intent.action}")
        false
    } catch (_: SecurityException) {
        Diag.w("tool: not allowed to open ${intent.action}")
        false
    }

    companion object {
        /** Tools that take the user's words as content (a message, typed text). */
        private val DICTATION_TOOLS = setOf("reply_prepare", "reply_send", "whatsapp_send", "sms_send", "email_compose", "ui_type")
        private const val DICTATION_MS = 60_000L
        private val CHAT_STOPS = setOf("band karo", "ban karo", "bandh karo", "band kar do", "bas", "bas karo", "stop", "stop it", "bye", "that s all", "thats all", "goodbye")

        /** What the model is told after the user answered a permission request. */
        fun permissionNote(permission: String, granted: Boolean): String {
            val what = permission.substringAfterLast('.').replace('_', ' ').lowercase()
            Diag.i("permission: $what ${if (granted) "allowed" else "denied"}")
            return if (granted) {
                "The user allowed $what. Continue the request that needed it."
            } else {
                "The user did not allow $what. Say that this request can't be done without it."
            }
        }

        private const val TIMEOUT_MS = 45_000L // covers waiting for the user's Allow
        private const val HANDOVER_TIMEOUT_MS = 160_000L // the user's turn on a payment or login screen
        private const val TAP_CHANNEL = "open_apps"
        private const val TAP_ID = 2
        private const val TAP_TIMEOUT_MS = 2 * 60_000L
    }
}
