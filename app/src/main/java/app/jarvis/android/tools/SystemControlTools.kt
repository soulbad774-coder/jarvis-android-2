package app.jarvis.android.tools

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import app.jarvis.android.control.ControlService
import kotlinx.coroutines.delay
import org.json.JSONObject

object SystemControlTools {
    fun all(): List<PhoneTool> = listOf(ToggleConnectivity, SetBrightness, CloseRecents)

    private object ToggleConnectivity : PhoneTool {
        override val name = "toggle_connectivity"

        override fun declaration() = Schema.function(
            name,
            "Turns Wi-Fi or Hotspot on or off using Android settings/quick-settings automation.",
            Schema.string("feature", "Either 'wifi' or 'hotspot'.", required = true),
            Schema.string("state", "Either 'on' or 'off'.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val feature = args.text("feature").lowercase()
            val requested = args.text("state").lowercase()
            val turnOn = requested in setOf("on", "enable", "enabled", "true", "start", "chalu")
            if (requested !in setOf("on", "off", "enable", "disable", "enabled", "disabled", "true", "false", "start", "stop", "chalu", "band")) {
                return Results.failed("invalid_state", "Choose on or off for the connectivity setting.")
            }
            val isWifi = feature in setOf("wifi", "wi-fi")
            if (!isWifi && feature !in setOf("hotspot", "mobile hotspot", "personal hotspot")) {
                return Results.failed("invalid_feature", "Choose Wi-Fi or Hotspot.")
            }
            val ctx = host.context

            if (isWifi) {
                @Suppress("DEPRECATION")
                val wm = ctx.applicationContext.getSystemService(WifiManager::class.java)
                if (wm != null && wm.isWifiEnabled == turnOn) {
                    return Results.done("Wi-Fi is already ${if (turnOn) "on" else "off"}, Boss.")
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && wm != null) {
                    @Suppress("DEPRECATION")
                    if (wm.setWifiEnabled(turnOn)) return Results.done("Wi-Fi turned ${if (turnOn) "on" else "off"}.")
                }
                val svc = ControlService.current()
                if (svc != null) {
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                    delay(650)
                    if (setQuickToggle(svc.rootInActiveWindow, listOf("Wi-Fi", "Wi‑Fi", "Internet"), turnOn) == true) {
                        delay(350)
                        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                        return Results.done("Wi-Fi is ${if (turnOn) "on" else "off"}, Boss.")
                    }
                }
                val intent = Intent(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return Results.done("Opened Wi-Fi control panel.")
            }

            // Hotspot
            val svc = ControlService.current()
            if (svc != null) {
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                delay(650)
                if (setQuickToggle(svc.rootInActiveWindow, listOf("Hotspot", "Mobile Hotspot", "Personal hotspot"), turnOn) == true) {
                    delay(350)
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    return Results.done("Hotspot is ${if (turnOn) "on" else "off"}, Boss.")
                }
            }
            val tether = Intent(Intent.ACTION_MAIN).apply {
                setClassName("com.android.settings", "com.android.settings.TetherSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(tether) }
                .onFailure { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return Results.done("Opened Hotspot settings.")
        }
    }

    private object SetBrightness : PhoneTool {
        override val name = "set_brightness"

        override fun declaration() = Schema.function(
            name,
            "Sets screen brightness percentage (0 to 100) or increases/decreases it.",
            Schema.integer("percent", "Brightness level 0-100.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val ctx = host.context
            if (!Settings.System.canWrite(ctx)) {
                val i = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return Results.failed("need_write_settings", "Please allow Modify System Settings once so I can control brightness.")
            }
            val pct = args.optInt("percent", 50).coerceIn(0, 100)
            val value = (pct * 255) / 100
            if (!Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) ||
                !Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            ) {
                return Results.failed("brightness_failed", "Android refused the brightness change.")
            }
            return Results.done("Brightness set to $pct percent, Boss.")
        }
    }

    private object CloseRecents : PhoneTool {
        override val name = "close_recent_apps"

        override fun declaration() = Schema.function(
            name,
            "Closes all recent apps or closes one specific app from Android Recents.",
            Schema.string("app_name", "Specific app name to close (e.g. 'Instagram', 'YouTube'), or 'all' to close all recent apps.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val target = args.text("app_name").trim()
            val svc = ControlService.current()
                ?: return Results.failed("no_accessibility", "Enable JARVIS Accessibility service first to close recent apps.")

            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            delay(750)
            val root = svc.rootInActiveWindow ?: return Results.failed("recents_unavailable", "Could not read Recents screen.")

            if (target.isEmpty() || target.equals("all", true) || target in setOf("sab", "sabhi", "everything") || target.contains("recent", true)) {
                if (clickNodeByText(root, listOf("Close all", "Clear all", "Dismiss all"))) {
                    return Results.done("Closed all recent apps, Boss.")
                }
                return Results.failed("clear_all_unavailable", "I couldn't find a Close all control. Recents is open; close apps manually.")
            }

            // Try finding specific app card in Recents and swiping it up
            for (attempt in 0 until 4) {
                val curRoot = svc.rootInActiveWindow ?: break
                val node = findNodeByText(curRoot, listOf(target))
                if (node != null) {
                    val bounds = Rect()
                    node.getBoundsInScreen(bounds)
                    val dm = svc.resources.displayMetrics
                    val x = bounds.centerX().toFloat().coerceIn(100f, dm.widthPixels - 100f)
                    val startY = (dm.heightPixels * 0.58f)
                    val endY = (dm.heightPixels * 0.12f)
                    swipe(svc, x, startY, x, endY)
                    delay(400)
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    return Results.done("Closed $target from recent apps, Boss.")
                }
                // Scroll recents horizontally to find the app
                val dm = svc.resources.displayMetrics
                swipe(svc, dm.widthPixels * 0.25f, dm.heightPixels * 0.5f, dm.widthPixels * 0.80f, dm.heightPixels * 0.5f)
                delay(450)
            }
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return Results.failed("app_not_in_recents", "$target wasn't found in recent apps.")
        }
    }

    private fun findNodeByText(root: AccessibilityNodeInfo?, labels: List<String>): AccessibilityNodeInfo? {
        root ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val text = "${n.text ?: ""} ${n.contentDescription ?: ""}".trim()
            if (text.isNotEmpty() && labels.any { text.contains(it, ignoreCase = true) }) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let(queue::add)
        }
        return null
    }

    private fun clickNodeByText(root: AccessibilityNodeInfo?, labels: List<String>): Boolean {
        var cur = findNodeByText(root, labels) ?: return false
        while (!cur.isClickable && cur.parent != null) cur = cur.parent
        return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun setQuickToggle(root: AccessibilityNodeInfo?, labels: List<String>, turnOn: Boolean): Boolean? {
        var node = findNodeByText(root, labels) ?: return null
        val text = "${node.text ?: ""} ${node.contentDescription ?: ""}"
        val current = when {
            node.isCheckable -> node.isChecked
            Regex("""\b(on|enabled|connected)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> true
            Regex("""\b(off|disabled|disconnected)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> false
            else -> null
        } ?: return null
        if (current == turnOn) return true
        while (!node.isClickable && node.parent != null) node = node.parent
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun swipe(svc: AccessibilityService, x1: Float, y1: Float, x2: Float, y2: Float) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 220)
        svc.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }
}
