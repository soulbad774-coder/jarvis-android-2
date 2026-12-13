package app.jarvis.android.local

import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import app.jarvis.android.control.ControlService

/** "Unlock phone": asks for the PIN each time and types it. The PIN is never stored or logged. */
object PinUnlock {
    private val REQUEST = Regex("(unlock (the |my )?phone|phone unlock( karo| kar do)?)")
    private val DIGITS = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")

    fun isRequest(text: String) = REQUEST.containsMatchIn(text.lowercase())

    /** "seven eight nine zero" or "7890" to "7890"; null unless it is 4 to 8 digits. */
    fun parse(text: String): String? {
        val pin = StringBuilder()
        for (word in text.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            when {
                word == "oh" -> pin.append('0')
                word in DIGITS -> pin.append(DIGITS.indexOf(word))
                word.all(Char::isDigit) -> pin.append(word)
                else -> return null
            }
        }
        return pin.toString().takeIf { it.length in 4..8 }
    }

    /** Wakes, swipes up and types [pin] once (no retries, to avoid a lockout). */
    @Suppress("DEPRECATION")
    fun unlock(context: Context, pin: String, done: (Boolean) -> Unit) {
        val service = ControlService.instance ?: return done(false)
        val main = Handler(Looper.getMainLooper())
        context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "jarvis:unlock")
            .acquire(10_000L)
        main.postDelayed({
            val screen = context.resources.displayMetrics
            val path = Path().apply {
                moveTo(screen.widthPixels / 2f, screen.heightPixels * 0.85f)
                lineTo(screen.widthPixels / 2f, screen.heightPixels * 0.2f)
            }
            service.dispatchGesture(
                GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build(), null, null,
            )
        }, 500)
        main.postDelayed({
            val typed = pin.all { press(service, "key$it", it.toString()) }
            if (typed) press(service, "key_enter", null)
            main.postDelayed({ done(!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) }, 1_200)
        }, 1_500)
    }

    private fun press(service: ControlService, id: String, label: String?): Boolean {
        val root = service.rootInActiveWindow ?: return false
        val node = root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").firstOrNull()
            ?: label?.let { wanted -> root.findAccessibilityNodeInfosByText(wanted).firstOrNull { it.text?.toString() == wanted } }
        return node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }
}
