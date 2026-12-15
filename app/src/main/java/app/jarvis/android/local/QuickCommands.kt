package app.jarvis.android.local

import android.app.NotificationManager
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.RingtoneManager
import android.graphics.Path
import android.graphics.Rect
import android.net.wifi.WifiManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import app.jarvis.android.control.ControlService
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
        val isCloseRecents = Regex("\\b(close|clear|dismiss)\\b.*\\b(recents?|recent apps?)\\b|\\b(close|dismiss)\\b.*\\bfrom recents\\b").containsMatchIn(text)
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
            Regex("\\b(wi-?fi|wlan|hot ?spot|mobile hotspot|personal hotspot)\\b").containsMatchIn(text) && (on || off) ->
                connectivity(context, text, on && !off)
            isCloseRecents -> {
                if (locked) return null
                closeRecents(context, text)
            }
            "find my phone" in text || "kahan ho" in text -> find(context)
            locked -> null
            "brightness" in text && percent != null -> brightness(context, percent)
            "brightness" in text && Regex("\\b(full|max|maximum|low|min|minimum|up|increase|higher|down|decrease|lower)\\b").containsMatchIn(text) -> {
                val current = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255
                val target = when {
                    Regex("\\b(full|max|maximum)\\b").containsMatchIn(text) -> 100
                    Regex("\\b(low|min|minimum)\\b").containsMatchIn(text) -> 1
                    Regex("\\b(up|increase|higher)\\b").containsMatchIn(text) -> (current + 10).coerceAtMost(100)
                    else -> (current - 10).coerceAtLeast(1)
                }
                brightness(context, target)
            }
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

    private fun connectivity(context: Context, text: String, turnOn: Boolean): String {
        val isWifi = Regex("\\b(wi-?fi|wlan)\\b").containsMatchIn(text)
        val label = if (isWifi) "Wi-Fi" else "Hotspot"
        val service = ControlService.instance
        if (service == null) return "Turn on phone control first to change $label, Boss."
        if (isWifi && android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val wifi = context.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION")
            if (wifi?.isWifiEnabled == turnOn) return "$label is already ${if (turnOn) "on" else "off"}, Boss."
            @Suppress("DEPRECATION")
            if (wifi?.setWifiEnabled(turnOn) == true) return "Turning $label ${if (turnOn) "on" else "off"}, Boss."
        }
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) {
            return "Couldn't open Quick Settings to change $label, Boss."
        }
        Handler(Looper.getMainLooper()).postDelayed({
            val names = if (isWifi) listOf("Wi-Fi", "Wi‑Fi", "WLAN") else listOf("Hotspot", "Mobile Hotspot", "Personal hotspot")
            val tile = findNode(service, names)
            @Suppress("DEPRECATION")
            val wifiEnabled = if (isWifi) context.getSystemService(WifiManager::class.java)?.isWifiEnabled else null
            val state = wifiEnabled ?: tile?.let(::toggleState)
            if (tile != null && state != null && state != turnOn) {
                var clickable = tile
                while (!clickable.isClickable && clickable.parent != null) clickable = clickable.parent
                clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            Handler(Looper.getMainLooper()).postDelayed({
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }, 350)
        }, 500)
        return "Changing $label ${if (turnOn) "on" else "off"}, Boss."
    }

    private fun closeRecents(context: Context, text: String): String {
        val service = ControlService.instance ?: return "Turn on phone control first to close recent apps, Boss."
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)) return "Couldn't open Recents, Boss."
        val all = Regex("\\b(all|everything|sab|sabhi)\\b").containsMatchIn(text) || Regex("\\b(close|clear|dismiss)\\s+(the\\s+|my\\s+)?recents?\\b").containsMatchIn(text)
        val target = if (all) "" else text
            .replace(Regex("\\b(close|dismiss|remove|the|my|app|from|recent|recents)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ").trim()
        Handler(Looper.getMainLooper()).postDelayed({
            if (all) {
                findNode(service, listOf("Close all", "Clear all", "Dismiss all"))?.let { clickNode(it) }
            } else if (target.isNotBlank()) {
                val node = findNode(service, listOf(target))
                if (node != null) {
                    val bounds = Rect().also(node::getBoundsInScreen)
                    val metrics = service.resources.displayMetrics
                    val x = bounds.centerX().toFloat().coerceIn(1f, (metrics.widthPixels - 1).toFloat())
                    val path = Path().apply {
                        moveTo(x, metrics.heightPixels * 0.65f)
                        lineTo(x, metrics.heightPixels * 0.12f)
                    }
                    service.dispatchGesture(
                        GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 220)).build(),
                        null,
                        null,
                    )
                }
            }
        }, 500)
        return if (all) "Closing recent apps, Boss." else "Closing $target from Recents, Boss."
    }

    private fun findNode(service: ControlService, labels: List<String>): AccessibilityNodeInfo? {
        val queue = ArrayDeque(service.windows.mapNotNull { it.root })
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val text = "${node.text ?: ""} ${node.contentDescription ?: ""}".trim()
            if (text.isNotEmpty() && labels.any { text.contains(it, ignoreCase = true) }) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let(queue::addLast)
        }
        return null
    }

    private fun toggleState(node: AccessibilityNodeInfo): Boolean? {
        val text = "${node.text ?: ""} ${node.contentDescription ?: ""}"
        return when {
            node.isCheckable -> node.isChecked
            Regex("\\b(on|enabled|connected)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> true
            Regex("\\b(off|disabled|disconnected)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) -> false
            else -> null
        }
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var target = node
        while (!target.isClickable && target.parent != null) target = target.parent
        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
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