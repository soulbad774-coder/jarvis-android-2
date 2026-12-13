package app.jarvis.android.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.jarvis.android.Branding
import app.jarvis.android.Diag
import app.jarvis.android.MainActivity
import app.jarvis.android.R
import app.jarvis.android.data.Network
import app.jarvis.android.local.LocalTurn

/**
 * Keeps JARVIS running while the user is in other apps during a conversation or a phone-command
 * turn, with the notification Android requires. Between requests it stops: nothing listens.
 */
class VoiceService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var foreground = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        watchState()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VoiceSession.get(this).stop("notification Stop")
            }
        }
        update()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** A session or a command turn running → keep the notification; else stop. */
    fun update() {
        if (VoiceSession.get(this).active || LocalTurn.get(this).active) {
            show(sessionNotification())
            return
        }
        stopSelf()
    }

    private fun watchState() {
        // A conversation that ends with a problem (connection lost, mic busy) says it aloud: a
        // user who can't see the screen would otherwise just hear silence.
        scope.launch {
            VoiceSession.get(this@VoiceService).state.map { it.problem }.distinctUntilChanged().collect { problem ->
                if (problem == null || problem == IDLE_PROBLEM) return@collect
                val offline = if (!Network.online(this@VoiceService)) " There's no internet." else ""
                LocalTurn.get(this@VoiceService).speak(problem + offline)
            }
        }
    }

    private fun show(notification: Notification) {
        if (!foreground) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
            foreground = true
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun sessionNotification() = builder(CHANNEL)
        .setContentTitle("${Branding.ASSISTANT_NAME} is listening")
        .setContentText("Talk any time. It stops after 3 quiet minutes.")
        .addAction(0, "Stop", action(ACTION_STOP, 1))
        .build()

    private fun builder(channel: String): NotificationCompat.Builder {
        val manager = getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(STANDBY_CHANNEL) // left over from the removed wake word
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Listening", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while ${Branding.ASSISTANT_NAME} can hear you."
            },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
    }

    private fun action(name: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, VoiceService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        /** The quiet-timeout note: the user stopped talking, so it isn't said aloud. */
        const val IDLE_PROBLEM = "Stopped listening after 3 quiet minutes."

        private const val CHANNEL = "listening"
        private const val STANDBY_CHANNEL = "wake_standby"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "app.jarvis.android.STOP"

        @Volatile private var instance: VoiceService? = null

        /**
         * Starts the service, or updates it if it's already running. A fresh start must
         * happen while the app is on screen (Android blocks starting a mic service from the
         * background); a running service can switch modes at any time.
         */
        fun start(context: Context) {
            instance?.let {
                it.update()
                return
            }
            // Nothing to run; starting would oblige a notification Android then crashes without.
            if (!VoiceSession.get(context).active && !LocalTurn.get(context).active) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java)) }
                .onFailure { Diag.w("service: could not start (${it.javaClass.simpleName})") }
        }

        /** A short beep that says "listening now" (after other audio has been paused). */
        fun listeningTone() = tone(ToneGenerator.TONE_PROP_BEEP2, 180)

        /** A short low blip that says "stopped listening, nothing heard" (no words over a video). */
        fun stoppedTone() = tone(ToneGenerator.TONE_PROP_NACK, 120)

        /** A short soft tone: the request is understood and is being worked on (Gemini is slower). */
        fun workingTone() = tone(ToneGenerator.TONE_PROP_PROMPT, 60)

        /**
         * Beep loudness on ToneGenerator's 0-100 scale (0.5 dB a step): 39 is 30% of the old 60,
         * to match JARVIS's quieter voice ([app.jarvis.android.audio.VoiceVolume]).
         */
        private const val TONE_LEVEL = 39

        private fun tone(type: Int, ms: Int) {
            runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_MUSIC, TONE_LEVEL)
                tone.startTone(type, ms)
                Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, ms + 250L)
            }
        }

        /** The session ended: stop unless something else still runs. */
        fun stop(context: Context) {
            instance?.update()
        }
    }
}
