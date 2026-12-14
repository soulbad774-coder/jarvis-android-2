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
    private val REQUEST = Regex(
        "(unlock (the |my )?phone|phone\\s*(ko )?unlock|unlock\\s*(karo|kro|kar do|kardo|kar de)|फोन अनलॉक|फ़ोन अनलॉक|अनलॉक)",
    )

    /** Spoken digits: English, Hindi/Hinglish in Latin letters, and Devanagari. */
    private val WORDS = mapOf(
        "zero" to '0', "oh" to '0', "shunya" to '0', "shoonya" to '0', "jero" to '0', "जीरो" to '0', "शून्य" to '0',
        "one" to '1', "ek" to '1', "एक" to '1',
        "two" to '2', "do" to '2', "दो" to '2',
        "three" to '3', "teen" to '3', "तीन" to '3',
        "four" to '4', "char" to '4', "chaar" to '4', "चार" to '4',
        "five" to '5', "paanch" to '5', "panch" to '5', "pach" to '5', "पांच" to '5', "पाँच" to '5',
        "six" to '6', "chhe" to '6', "chhah" to '6', "chheh" to '6', "che" to '6', "cheh" to '6', "छह" to '6', "छे" to '6',
        "seven" to '7', "saat" to '7', "sat" to '7', "सात" to '7',
        "eight" to '8', "aath" to '8', "ath" to '8', "आठ" to '8',
        "nine" to '9', "nau" to '9', "nov" to '9', "नौ" to '9',
    )

    /** Words around the digits that are not part of the PIN ("pin hai 1 2 3 4 sir"). */
    private val FILLER = setOf("pin", "is", "hai", "ha", "my", "the", "its", "it's", "sir", "boss", "password", "code", "पिन", "है", "सर")

    fun isRequest(text: String) = REQUEST.containsMatchIn(text.lowercase())

    /** "seven eight nine zero", "saat aath nau zero" or "7890" to "7890"; null unless it is 4 to 8 digits. */
    fun parse(text: String): String? {
        val pin = StringBuilder()
        val words = text.lowercase().replace(Regex("[,.\\-]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (word in words) {
            when {
                word in FILLER -> Unit
                word in WORDS -> pin.append(WORDS.getValue(word))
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
