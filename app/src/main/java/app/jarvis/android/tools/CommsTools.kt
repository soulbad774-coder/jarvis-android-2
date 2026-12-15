package app.jarvis.android.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import app.jarvis.android.Diag
import app.jarvis.android.control.LockedUse
import app.jarvis.android.data.Settings
import app.jarvis.android.notify.Replies
import app.jarvis.android.notify.VoiceConsent
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import org.json.JSONObject
import java.util.Locale

/**
 * Calls and messages. Opens the right app with the number or message filled in, asks the
 * user by voice, and places the call or taps Send hands-free once the user says yes/haan.
 */
object CommsTools {
    fun all(): List<PhoneTool> = listOf(CallContact, WhatsAppSend, SmsSend)

    fun userSpoke(text: String) = SmsConsent.heard(text)

    private val who = arrayOf(
        Schema.string("name", "Contact name as the user said it. Leave empty if they gave a number."),
        Schema.string("number", "Phone number, only if the user said one."),
        Schema.string("which", "Which of the contact's numbers, e.g. mobile, work, or the last digits."),
    )

    private object CallContact : PhoneTool {
        override val name = "call_contact"

        override fun declaration() = Schema.function(
            name,
            "Opens the phone dialer with a number filled in, then asks the user by voice before calling. " +
                "Once the user says yes/haan, call call_contact again with confirmed=true (or tap Call with ui_click voice_confirmed=true).",
            *who,
            Schema.boolean("confirmed", "True once the user clearly said yes/haan to calling or tapping the Call button."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val to = when (val r = Recipients.resolve(args, host, "call")) {
                is Recipients.Result.Found -> r
                is Recipients.Result.Answer -> return r.json
            }
            if (LockedUse.locked(host.context)) return lockedCall(to, args.optBoolean("confirmed"), host)

            val confirmed = args.optBoolean("confirmed", false)
            val now = android.os.SystemClock.elapsedRealtime()
            val asked = askedToCall?.let { (number, at) -> number == to.number && now - at < CONFIRM_MS } == true
            if (confirmed && asked && host.hasPermission(Manifest.permission.CALL_PHONE)) {
                askedToCall = null
                val started = runCatching {
                    host.context.startActivity(
                        Intent(Intent.ACTION_CALL, Uri.fromParts("tel", to.number, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }.isSuccess
                if (started) return Results.done("Calling ${to.name}.")
            }

            askedToCall = to.number to now
            val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", to.number, null))
            return host.openApp(
                intent,
                "Phone",
                "The dialer will open with ${to.name}'s number filled in. Ask the user in their language " +
                    "'Number likh diya hai, call button pe tap karun?' and wait. Once they say yes/haan, " +
                    "call call_contact again with confirmed=true (or use ui_read + ui_click with voice_confirmed=true).",
            )
        }
    }

    @Volatile private var askedToCall: Pair<String, Long>? = null
    private const val CONFIRM_MS = 60_000L

    private fun lockedCall(to: Recipients.Result.Found, confirmed: Boolean, host: ToolHost): JSONObject {
        if (!Settings(host.context).lockScreenUse) return Results.failed("locked", LockedUse.TOOL_REFUSAL)
        val now = android.os.SystemClock.elapsedRealtime()
        val asked = askedToCall?.let { (number, at) -> number == to.number && now - at < CONFIRM_MS } == true
        if (!confirmed || !asked) {
            askedToCall = to.number to now
            return Results.failed(
                "confirm_first",
                "Ask exactly \"Call ${to.name}?\" and wait. Call call_contact again with confirmed=true only if the user clearly says yes.",
            )
        }
        if (!host.hasPermission(Manifest.permission.CALL_PHONE)) {
            return Results.failed("needs_permission", "Calls from the lock screen aren't allowed yet. Say a caregiver can allow them in Settings → Lock screen.")
        }
        askedToCall = null
        val started = runCatching {
            host.context.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", to.number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        Diag.i("tool: call from the lock screen ${if (started) "started" else "failed"}")
        return if (started) Results.done("Calling ${to.name}.") else Results.failed("error", "The call didn't start. Say so plainly.")
    }

    private object WhatsAppSend : PhoneTool {
        override val name = "whatsapp_send"

        override fun declaration() = Schema.function(
            name,
            "Opens a WhatsApp chat with the message typed in, then asks the user before sending hands-free.",
            *who,
            Schema.string("message", "The message, in the user's words and language.", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val message = args.text("message")
            if (message.isEmpty()) return Results.failed("no_message", "Ask what the message should say.")
            handsFree(args, WHATSAPP)?.let { return it }
            val to = when (val r = Recipients.resolve(args, host, "message")) {
                is Recipients.Result.Found -> r
                is Recipients.Result.Answer -> return r.json
            }
            val digits = internationalDigits(host.context, to.number)
                ?: return Results.failed("bad_number", "That number doesn't look complete. Ask for it with the country code.")
            val link = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=${Uri.encode(message)}")
            val intent = Intent(Intent.ACTION_VIEW, link)
            return host.openApp(
                intent,
                "WhatsApp",
                "WhatsApp will open with the message to ${to.name} typed in. Ask the user in their language " +
                    "'Message likh diya hai, send karun kya?' and wait. Once they say yes/haan, use ui_read and " +
                    "ui_click with voice_confirmed=true to tap the Send button hands-free. Never say it was sent until Send is tapped.",
            ) { SendCheck.watchWhatsApp(message) }
        }
    }

    private object SmsSend : PhoneTool {
        override val name = "sms_send"

        override fun declaration() = Schema.function(
            name,
            "Reads the exact SMS and recipient back, then sends directly only after the user clearly confirms.",
            *who,
            Schema.string("message", "The message, in the user's words and language.", required = true),
            Schema.boolean("confirmed", "True only after the user answers yes/haan to the exact read-back."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val message = args.text("message")
            if (message.isEmpty()) return Results.failed("no_message", "Ask what the message should say.")
            val to = when (val r = Recipients.resolve(args, host, "message")) {
                is Recipients.Result.Found -> r
                is Recipients.Result.Answer -> return r.json
            }
            if (!args.optBoolean("confirmed", false)) {
                val readBack = SmsConsent.prepare(to.number, message, to.name, System.currentTimeMillis())
                return Results.failed("awaiting_confirmation", "Say exactly: $readBack Then wait for the user's answer. Call sms_send again with confirmed=true only after a clear yes/haan.")
            }
            if (!SmsConsent.confirm(to.number, message, System.currentTimeMillis(), consume = false)) {
                return Results.failed("confirm_first", "No SMS was sent. Read back the exact message and recipient, then wait for a clear yes/haan.")
            }
            if (!host.hasPermission(Manifest.permission.SEND_SMS)) {
                host.requestPermission(Manifest.permission.SEND_SMS)
                return Results.needsPermission("Send SMS")
            }
            if (!SmsConsent.confirm(to.number, message, System.currentTimeMillis(), consume = true)) {
                return Results.failed("confirm_first", "No SMS was sent. Read back the exact message and recipient, then wait for a clear yes/haan.")
            }
            return runCatching {
                val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    host.context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                } ?: return Results.failed("sms_unavailable", "SMS service is unavailable on this phone.")
                val parts = sms.divideMessage(message)
                if (parts.size == 1) sms.sendTextMessage(to.number, null, message, null, null)
                else sms.sendMultipartTextMessage(to.number, null, parts, null, null)
                Results.done("SMS sent to ${to.name}.")
            }.getOrElse {
                Diag.w("sms: send failed (${it.javaClass.simpleName})")
                Results.failed("sms_failed", "The SMS couldn't be sent. Say so plainly; don't claim it was sent.")
            }
        }
    }

    private object SmsConsent {
        private data class Pending(val number: String, val message: String, val readBack: String, val at: Long)
        @Volatile private var pending: Pending? = null
        private val heard = StringBuilder()

        @Synchronized
        fun prepare(number: String, message: String, name: String, now: Long): String {
            val line = "Boss, kya main '$message' $name ko send karu?"
            pending = Pending(number, message, line, now)
            heard.setLength(0)
            return line
        }

        @Synchronized
        fun heard(text: String) {
            if (pending != null && text.isNotBlank()) heard.append(' ').append(text)
        }

        @Synchronized
        fun confirm(number: String, message: String, now: Long, consume: Boolean): Boolean {
            val waiting = pending ?: return false
            val response = heard.toString()
            val valid = waiting.number == number && waiting.message == message &&
                now - waiting.at <= CONSENT_MS && VoiceConsent.confirms(response, "", waiting.readBack)
            if (consume) {
                pending = null
                heard.setLength(0)
            }
            return valid
        }

        private const val CONSENT_MS = 2 * 60_000L
    }

    private fun internationalDigits(context: Context, number: String): String? {
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val region = (telephony?.simCountryIso?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().country)
            .uppercase()
        val e164 = PhoneNumberUtils.formatNumberToE164(number, region)
            ?: number.takeIf { it.trim().startsWith("+") }
        return e164?.filter(Char::isDigit)?.takeIf { it.length >= 8 }
    }
}

private fun handsFree(args: JSONObject, packages: Set<String>): JSONObject? {
    val name = args.text("name")
    val id = Replies.idFor(name, packages, System.currentTimeMillis()) ?: return null
    return Results.failed(
        "use_reply",
        "$name just messaged and can be answered without opening the app: call reply_prepare with reply_id $id " +
            "and this message, read its line back and wait for the user's yes.",
    )
}

private val WHATSAPP = setOf("com.whatsapp", "com.whatsapp.w4b")

object Recipients {
    sealed interface Result {
        data class Found(val name: String, val number: String) : Result
        data class Answer(val json: JSONObject) : Result
    }

    fun resolve(args: JSONObject, host: ToolHost, verb: String): Result {
        val spoken = args.text("number")
        if (spoken.count(Char::isDigit) >= 6) return Result.Found(args.text("name").ifEmpty { spoken }, spoken)
        val name = args.text("name")
        if (name.isEmpty()) return Result.Answer(Results.failed("no_recipient", "Ask who to $verb."))
        if (!host.hasPermission(ContactsReader.PERMISSION)) {
            host.requestPermission(ContactsReader.PERMISSION)
            return Result.Answer(Results.needsPermission("Contacts"))
        }
        val matches = ContactsReader(host.context).search(name)
        return when {
            matches.isEmpty() -> Result.Answer(
                Results.failed("not_found", "No contact called $name. Ask the user to spell it or say the number."),
            )
            matches.size > 1 -> Result.Answer(
                Results.ask("Several contacts match \"$name\". Ask which one.", matches.take(6).map { it.name }),
            )
            else -> pick(matches.single(), args.text("which"))
        }
    }

    fun pick(contact: Contact, which: String): Result {
        val numbers = contact.numbers
        if (numbers.isEmpty()) return Result.Answer(Results.failed("no_number", "${contact.name} has no phone number saved."))
        if (numbers.size == 1) return Result.Found(contact.name, numbers.single().number)
        val w = which.lowercase().trim()
        val chosen = if (w.isEmpty()) {
            emptyList()
        } else {
            numbers.filter { w in it.label || (w.any(Char::isDigit) && it.number.filter(Char::isDigit).endsWith(w.filter(Char::isDigit))) }
        }
        if (chosen.size == 1) return Result.Found(contact.name, chosen.single().number)
        return Result.Answer(
            Results.ask(
                "${contact.name} has several numbers. Ask which one.",
                numbers.map { "${it.label} ending ${it.number.filter(Char::isDigit).takeLast(4)}" },
            ),
        )
    }
}
