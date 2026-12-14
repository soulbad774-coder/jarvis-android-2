package app.jarvis.android.local

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.jarvis.android.ui.HoloHubBus

/** On-device phone commands. [run] returns what to say, or null if [said] isn't one of them. */
object QuickCommands {
    fun run(context: Context, said: String, locked: Boolean): String? {
        val text = said.lowercase().trim()
        val on = Regex("\\b(on|chalu|jalao|lagao)\\b").containsMatchIn(text)
        val off = Regex("\\b(off|band|bujhao|hatao)\\b").containsMatchIn(text)
        val words = listOf("ten", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety", "hundred")
        val percent = Regex("\\d{1,3}").find(text)?.value?.toInt()?.coerceIn(0, 100)
            ?: words.indexOfFirst { Regex("\\b$it\\b").containsMatchIn(text) }.takeIf { it >= 0 }?.let { (it + 1) * 10 }
        return when {
            Regex("\\b(developer|devloper|creator|programmer|owner|founder)\\b|डेवलपर|निर्माता|ڈویلپر|بنایا|who (made|built|created|developed|designed|programmed|owns) (you|u)\\b|(kisne|किसने).*(banaya|bnaya|banai|बनाया|बनाई)|(tumhara|aapka|tera|tumhare|aapke) (maker|malik|banane wala)").containsMatchIn(text) ->
                "My developer is Ruhullah Hussain Dar, Boss."
            !locked && ("hologram hub" in text || "hologram project" in text) -> {
                HoloHubBus.openHub()
                "Opening Hologram Project Hub, Boss."
            }
            !locked && Regex("\\b(x-?ray mode|wireframe mode|blueprint mode|rear view|front view|side view|rotate.*360|slow down.*rotation|automatic scanning|save.*hologram|import.*gallery)\\b").containsMatchIn(text) -> {
                HoloHubBus.send(text)
                "Updating hologram view, Boss."
            }
            Regex("\\block (the |my )?phone\\b|\\bphone lock\\b").containsMatchIn(text) -> {
                val done = app.jarvis.android.control.ControlService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
                if (done) "Locking, Boss." else "Turn on phone control first, Boss."
            }
            "screen off" in text -> {
                val done = app.jarvis.android.control.ControlService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
                if (done) "Screen off, Boss." else "Turn on phone control first, Boss."
            }
            "screen on" in text -> {
                @Suppress("DEPRECATION")
                context.getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "jarvis:screen")
                    .acquire(10_000L)
                "Screen on, Boss."
            }
            !locked && Regex("\\b(switch off (the |my )?phone|phone switch off|power off|restart phone)\\b").containsMatchIn(text) -> {
                val done = app.jarvis.android.control.ControlService.instance
                    ?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) == true
                if (done) "Power menu is open. Tap your choice, Boss." else "Turn on phone control first, Boss."
            }
            "torch" in text && (on || off) -> torch(context, on && !off)
            "volume" in text && percent != null -> {
                val audio = context.getSystemService(AudioManager::class.java)
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, max * percent / 100, 0)
                "Volume $percent percent, Boss."
            }
            "find my phone" in text || "kahan ho" in text -> find(context)
            locked -> null
            "brightness" in text && percent != null -> brightness(context, percent)
            ("do not disturb" in text || "dnd" in text) && (on || off) -> quiet(context, on && !off)
            "sone ja raha" in text || "good night mode" in text -> {
                quiet(context, true) + " " + brightness(context, 10)
            }
            else -> null
        }
    }

    private fun torch(context: Context, on: Boolean): String = runCatching {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.first {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        cameras.setTorchMode(id, on)
        if (on) "Torch on, Boss." else "Torch off, Boss."
    }.getOrDefault("I couldn't use the torch, Boss.")

    private fun brightness(context: Context, percent: Int): String {
        if (!Settings.System.canWrite(context)) {
            open(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
            return "Allow me to change settings, then ask again, Boss."
        }
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, (percent * 255 / 100).coerceAtLeast(1))
        return "Brightness $percent percent, Boss."
    }

    private fun quiet(context: Context, on: Boolean): String {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) {
            open(context, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "Give me Do Not Disturb access, then ask again, Boss."
        }
        manager.setInterruptionFilter(
            if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL,
        )
        return if (on) "Do not disturb on, Boss." else "Do not disturb off, Boss."
    }

    private fun find(context: Context): String {
        val tone = RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
            ?: return "I'm here, Boss."
        tone.play()
        Handler(Looper.getMainLooper()).postDelayed({ tone.stop() }, 15_000)
        return "Here I am, Boss."
    }

    private fun open(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}