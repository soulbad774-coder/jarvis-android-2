package app.jarvis.android.tools

import android.content.Intent
import android.net.Uri
import app.jarvis.android.Diag
import app.jarvis.android.notify.VoiceConsent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Who an email goes to, decided without guessing. Pure, so it is unit-tested. */
object MailPick {
    sealed interface Pick {
        data class Address(val address: String, val name: String) : Pick
        data class Ask(val message: String, val choices: List<String>) : Pick
        data class NotFound(val message: String) : Pick
    }

    private val ADDRESS = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""")

    fun isAddress(text: String) = ADDRESS.matches(text.trim())

    fun choose(query: String, matches: List<Contact>): Pick = when {
        isAddress(query) -> Pick.Address(query.trim().lowercase(), query.trim())
        matches.isEmpty() -> Pick.NotFound("No contact called $query has an email address. Ask the user for the address.")
        matches.size > 1 -> Pick.Ask("Several contacts match \"$query\". Ask which one.", matches.take(6).map { it.name })
        matches.single().emails.size > 1 -> Pick.Ask(
            "${matches.single().name} has several email addresses. Ask which one.",
            matches.single().emails.take(6),
        )
        else -> Pick.Address(matches.single().emails.single(), matches.single().name)
    }
}

/**
 * Email through the phone's email app (Gmail, Outlook…): no Google sign-in or Gmail API, so
 * no restricted scopes or verification. The compose screen opens filled in and the user taps
 * Send. Reading a particular email is done in the app with the screen tools.
 */
object MailTools {
    fun all(): List<PhoneTool> = listOf(EmailCompose)
    fun userSpoke(text: String) = EmailConsent.heard(text)

    private object EmailCompose : PhoneTool {
        override val name = "email_compose"

        override fun declaration() = Schema.function(
            name,
            "Opens the email app's compose screen with the recipient, subject and text filled in; the user " +
                "first confirms the exact recipient and message by voice, then checks it and taps Send.",
            Schema.string("to", "Contact name or email address.", required = true),
            Schema.string("subject", "Subject line."),
            Schema.string("body", "The email text, in the user's words.", required = true),
            Schema.boolean("confirmed", "True only after the user clearly says yes/haan to the email read-back."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val to = args.text("to").ifEmpty { return Results.failed("no_recipient", "Ask who the email is for.") }
            val matches = if (MailPick.isAddress(to)) {
                emptyList()
            } else {
                if (!host.hasPermission(ContactsReader.PERMISSION)) {
                    host.requestPermission(ContactsReader.PERMISSION)
                    return Results.needsPermission("Contacts")
                }
                withContext(Dispatchers.IO) { ContactsReader(host.context).searchEmails(to) }
            }
            val address = when (val pick = MailPick.choose(to, matches)) {
                is MailPick.Pick.Address -> pick
                is MailPick.Pick.Ask -> return Results.ask(pick.message, pick.choices)
                is MailPick.Pick.NotFound -> return Results.failed("not_found", pick.message)
            }
            val subject = args.text("subject")
            val body = args.text("body")
            if (!args.optBoolean("confirmed", false)) {
                val readBack = EmailConsent.prepare(address.address, address.name, subject, body, System.currentTimeMillis())
                return Results.failed("awaiting_confirmation", "Say exactly: $readBack Then wait. Open the compose screen only after a clear yes/haan.")
            }
            if (!EmailConsent.confirm(address.address, subject, body, System.currentTimeMillis())) {
                return Results.failed("confirm_first", "No email was opened or sent. Read back the exact recipient and message, then wait for a clear yes/haan.")
            }
            val uri = Uri.parse(
                "mailto:" + Uri.encode(address.address, "@") +
                    "?subject=" + Uri.encode(subject) + "&body=" + Uri.encode(body),
            )
            // Some apps (Gmail) read the extras and ignore the mailto query, others the reverse: send both.
            val intent = Intent(Intent.ACTION_SENDTO, uri)
                .putExtra(Intent.EXTRA_EMAIL, arrayOf(address.address))
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, body)
            Diag.i("email: compose, subject ${subject.length} chars, body ${body.length} chars")
            return host.openApp(intent, "Email", "The confirmed email to ${address.name} is ready in the email app; the user checks it and taps Send.")
        }
    }

    private object EmailConsent {
        private data class Pending(val address: String, val subject: String, val body: String, val readBack: String, val at: Long)
        private var pending: Pending? = null
        private val heard = StringBuilder()

        @Synchronized
        fun prepare(address: String, name: String, subject: String, body: String, now: Long): String {
            val line = "Boss, kya main '$body' $name ko send karu?"
            pending = Pending(address, subject, body, line, now)
            heard.setLength(0)
            return line
        }

        @Synchronized
        fun heard(text: String) {
            if (pending != null && text.isNotBlank()) heard.append(' ').append(text)
        }

        @Synchronized
        fun confirm(address: String, subject: String, body: String, now: Long): Boolean {
            val waiting = pending ?: return false
            val valid = waiting.address == address && waiting.subject == subject && waiting.body == body &&
                now - waiting.at <= CONSENT_MS && VoiceConsent.confirms(heard.toString(), "", waiting.readBack)
            pending = null
            heard.setLength(0)
            return valid
        }

        private const val CONSENT_MS = 2 * 60_000L
    }
}
