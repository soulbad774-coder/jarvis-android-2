package app.jarvis.android.tools

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import app.jarvis.android.Branding
import app.jarvis.android.control.ActionGate
import app.jarvis.android.control.ControlRules
import app.jarvis.android.control.ControlService
import app.jarvis.android.control.ScreenText
import app.jarvis.android.control.SightAim
import app.jarvis.android.data.KeyVault
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Phone control through Accessibility. Outgoing taps (Send, Call, Reply) ask the user by
 * voice first and run hands-free once the user says yes/haan (`voice_confirmed=true`).
 * Destructive taps still need Allow on screen; money, password and settings apps stay blocked.
 */
object ScreenTools {
    fun all(): List<PhoneTool> = listOf(UiRead, UiClick, UiTapSeen, UiType, UiScroll, UiKey, HandToUser)

    private fun control(): Pair<ControlService?, JSONObject?> {
        val service = ControlService.instance
            ?: return null to Results.failed(
                "control_off",
                "Phone control is off. Tell the user to turn it on: open ${Branding.ASSISTANT_NAME} and tap Phone control.",
            )
        if (service.overlay.stopped) {
            return null to Results.failed("stopped_by_user", "The user pressed Stop. Don't control the phone until they ask again.")
        }
        return service to null
    }

    private suspend fun afterAction(service: ControlService, did: String): JSONObject {
        service.overlay.showActive()
        delay(SETTLE_MS)
        val snap = service.snapshot() ?: return Results.done("$did The screen couldn't be read.")
        if (snap.blocked) return Results.done("$did Now in ${snap.appLabel}, which ${Branding.ASSISTANT_NAME} doesn't read.")
        return Results.done("$did Screen now:\n" + ScreenText.describe(snap.appLabel, snap.elements, snap.more))
    }

    private fun blocked(app: String) = Results.failed(
        "blocked",
        "${Branding.ASSISTANT_NAME} doesn't read or touch $app (money, passwords, app store or settings). The user does this part.",
    )

    private fun payment(label: String) = Results.failed(
        "payment_is_users",
        "\"${ScreenText.shorten(label.ifEmpty { "This" })}\" pays. Stop here: tell the user the total on screen and that they " +
            "tap it and pay themselves. Don't try another way.",
    )

    private fun askVoiceFirst(label: String, toolName: String): JSONObject {
        val shortLabel = ScreenText.shorten(label.ifEmpty { "this button" })
        return Results.failed(
            "confirm_voice",
            "Ask the user by voice first before tapping \"$shortLabel\" (e.g. 'Message likh diya hai, send karun kya?' or " +
                "'Number likh diya hai, call button pe tap karun?'). Wait for their answer, and call $toolName again " +
                "with voice_confirmed=true only after they clearly say yes/haan.",
        )
    }

    private object UiRead : PhoneTool {
        override val name = "ui_read"

        override fun declaration() = Schema.function(
            name,
            "Reads the app on screen as a numbered list of buttons, fields and text. Use before tapping.",
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val snap = service.snapshot() ?: return Results.failed("no_screen", "The screen couldn't be read.")
            if (snap.packageName == host.context.packageName) {
                return Results.failed(
                    "own_screen",
                    "The user is looking at ${Branding.ASSISTANT_NAME} itself. Ask them to open the app they mean, or offer open_app.",
                )
            }
            if (snap.blocked) return blocked(snap.appLabel)
            return Results.done(ScreenText.describe(snap.appLabel, snap.elements, snap.more))
        }
    }

    private object UiClick : PhoneTool {
        override val name = "ui_click"

        override fun declaration() = Schema.function(
            name,
            "Taps an element from the last ui_read, by number (preferred) or exact label. For Send, Call, " +
                "Reply and similar outgoing buttons, ask the user by voice first and pass voice_confirmed=true " +
                "once they say yes/haan (no screen tap needed). Destructive taps show Allow; pay taps are refused.",
            Schema.integer("number", "Element number from ui_read."),
            Schema.string("label", "The element's label, if no number."),
            Schema.boolean("voice_confirmed", "True ONLY after you asked the user and they clearly said yes/haan to tapping Send, Call, Reply, etc."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val node = target(service, args) ?: return Results.failed(
                "not_found",
                "No such element on screen now. Call ui_read and use a number from it.",
            )
            node.second?.let { return it }
            val target = node.first!!
            val pkg = target.packageName?.toString().orEmpty()
            if (ControlRules.blocked(pkg)) return blocked(pkg)
            val label = service.labelOf(target)
            val risk = ControlRules.clickRisk(label, target.viewIdResourceName.orEmpty())
            if (risk == ControlRules.Risk.Money) return payment(label)
            val voiceConfirmed = args.optBoolean("voice_confirmed", false)
            var approval: ActionGate.Approval? = null
            if (risk != ControlRules.Risk.Safe) {
                if (risk == ControlRules.Risk.Outgoing) {
                    if (!voiceConfirmed) return askVoiceFirst(label, name)
                    approval = service.voiceApprove(target)
                } else {
                    val what = "Tap \"${ScreenText.shorten(label.ifEmpty { "this button" })}\""
                    approval = service.overlay.approve(what, service.approvalKey(target))
                        ?: return Results.failed("cancelled", "The user didn't allow it. Don't try again unless they ask.")
                }
            }
            if (!service.click(target, approval)) return Results.failed("tap_failed", "The tap didn't go through.")
            return afterAction(service, "Tapped \"${ScreenText.shorten(label)}\".")
        }

        private fun target(service: ControlService, args: JSONObject): Pair<AccessibilityNodeInfo?, JSONObject?>? {
            val number = args.optInt("number", 0)
            if (number > 0) return service.node(number)?.let { it to null }
            val label = args.text("label")
            val snap = service.snapshot() ?: return null
            if (snap.blocked) return null to blocked(snap.appLabel)
            val matches = ScreenText.find(snap.elements, label)
            return when {
                matches.isEmpty() -> null
                matches.size > 1 -> null to Results.ask(
                    "Several elements match. Ask which, or use a number.",
                    matches.take(6).map { "${it.number}. ${it.label}" },
                )
                else -> service.node(matches.single().number)?.let { it to null }
            }
        }
    }

    private object UiType : PhoneTool {
        override val name = "ui_type"

        override fun declaration() = Schema.function(
            name,
            "Types text into a field (replacing what's there). Doesn't send; ask the user before tapping Send.",
            Schema.string("text", "Exactly what to type, in the user's words.", required = true),
            Schema.integer("number", "Field number from ui_read; empty for the focused field."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val number = args.optInt("number", 0)
            val field = (if (number > 0) service.node(number) else service.focusedField())
                ?.takeIf { it.isEditable }
                ?: return Results.failed("no_field", "No text field selected. Call ui_read and give the field's number.")
            if (ControlRules.blocked(field.packageName?.toString().orEmpty())) return blocked("this app")
            if (!service.type(field, args.text("text"))) return Results.failed("type_failed", "Typing didn't work in that field.")
            return afterAction(service, "Typed it.")
        }
    }

    private object UiTapSeen : PhoneTool {
        override val name = "ui_tap_seen"

        override fun declaration() = Schema.function(
            name,
            "Taps something by looking at the screen. Only when ui_read doesn't list it (image buttons, " +
                "games). Sends a screenshot to Gemini. For Send/Call, ask the user by voice first and pass voice_confirmed=true.",
            Schema.string("target", "What to tap, as seen: e.g. \"the green send button\".", required = true),
            Schema.boolean("voice_confirmed", "True ONLY after you asked the user and they clearly said yes/haan to tapping Send, Call, etc."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val target = args.text("target").ifEmpty { return Results.failed("no_target", "Say what to tap.") }
            val pkg = service.foregroundPackage()
            if (pkg == host.context.packageName) return Results.failed("own_screen", "That's ${Branding.ASSISTANT_NAME} itself.")
            if (ControlRules.blocked(pkg)) return blocked("this app")
            val key = KeyVault(host.context).read(KeyVault.GEMINI_KEY)
                ?: return Results.failed("no_key", "Looking at the screen needs the Gemini key.")
            val shot = service.screenshot() ?: return Results.failed(
                "no_sight",
                "This screen can't be looked at (protected, or Android older than 11). The user taps this part.",
            )
            val seen = when (val found = SightAim(host.http, key).locate(shot, target)) {
                is SightAim.Outcome.Found -> found
                SightAim.Outcome.NotFound -> return Results.failed("not_seen", "Couldn't see \"$target\" on screen. Say what you see instead.")
                is SightAim.Outcome.Failed -> return Results.failed("sight_failed", found.message)
            }
            val node = service.nodeAt(seen.x, seen.y)
            val there = node?.packageName?.toString().orEmpty()
            if (there == host.context.packageName) return Results.failed("own_screen", "That spot is ${Branding.ASSISTANT_NAME}'s own button.")
            if (ControlRules.blocked(there)) return blocked("this app")
            val label = node?.let(service::labelOf).orEmpty()
            val risk = listOf(
                ControlRules.clickRisk(target, ""),
                ControlRules.clickRisk(seen.sees, ""),
                ControlRules.clickRisk(label, node?.viewIdResourceName.orEmpty()),
            ).maxBy { it.ordinal }
            val name = ScreenText.shorten(label.ifEmpty { seen.sees }.ifEmpty { target })
            if (risk == ControlRules.Risk.Money) return payment(name)
            val voiceConfirmed = args.optBoolean("voice_confirmed", false)
            var approval: ActionGate.Approval? = null
            val seenLabel = listOf(target, seen.sees).joinToString(" ")
            if (risk != ControlRules.Risk.Safe) {
                val gateKey = ActionGate.key(there.ifEmpty { pkg }, listOf(seenLabel, label).joinToString(" "), node?.viewIdResourceName.orEmpty())
                if (risk == ControlRules.Risk.Outgoing) {
                    if (!voiceConfirmed) return askVoiceFirst(name, this.name)
                    approval = service.voiceApproveKey(gateKey)
                } else {
                    approval = service.overlay.approve("Tap \"$name\"", gateKey)
                        ?: return Results.failed("cancelled", "The user didn't allow it. Don't try again unless they ask.")
                }
            }
            if (!service.tapAt(seen.x, seen.y, seenLabel, approval)) return Results.failed("tap_failed", "The tap didn't go through.")
            return afterAction(service, "Tapped \"$name\" (by sight).")
        }
    }

    private object HandToUser : PhoneTool {
        override val name = "hand_to_user"

        override fun declaration() = Schema.function(
            name,
            "Gives one step to the user and waits (up to 2.5 min) until they tap Done: paying, a PIN, " +
                "password or OTP, a banking/UPI app, or anything a tool said the user must do. Then " +
                "returns the screen so you can finish the rest.",
            Schema.string("step", "The step in a few words, e.g. \"Enter your UPI PIN and pay\".", required = true),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val step = ScreenText.shorten(args.text("step").ifEmpty { "Finish this step" })
            if (!service.overlay.handover(step)) {
                return Results.failed("stopped", "The user stopped or didn't finish. Ask what they'd like; don't carry on by yourself.")
            }
            val pkg = service.foregroundPackage()
            if (pkg == host.context.packageName || ControlRules.blocked(pkg)) {
                return Results.done("The user tapped Done. The screen now is one ${Branding.ASSISTANT_NAME} doesn't read; ask what's next if unsure.")
            }
            return afterAction(service, "The user tapped Done.")
        }
    }

    private object UiScroll : PhoneTool {
        override val name = "ui_scroll"

        override fun declaration() = Schema.function(
            name,
            "Scrolls the screen to show more.",
            Schema.string("direction", "down shows what's further down.", required = true, choices = listOf("down", "up")),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            if (ControlRules.blocked(service.foregroundPackage())) return blocked("this app")
            if (!service.scroll(down = args.text("direction") != "up")) return Results.failed("no_scroll", "Nothing to scroll here.")
            return afterAction(service, "Scrolled.")
        }
    }

    private object UiKey : PhoneTool {
        override val name = "ui_key"

        override fun declaration() = Schema.function(
            name,
            "Presses a phone key: back, home, recents, notifications (pull down the shade).",
            Schema.string("key", "Which key.", required = true, choices = KEYS.keys.toList()),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val (service, problem) = control()
            service ?: return problem!!
            val action = KEYS[args.text("key")] ?: return Results.failed("bad_key", "Use back, home, recents or notifications.")
            if (service.globalAction(action).verdict != ActionGate.Verdict.Allow) return Results.failed("key_failed", "The phone didn't take that key.")
            return afterAction(service, "Pressed ${args.text("key")}.")
        }

        private val KEYS = mapOf(
            "back" to AccessibilityService.GLOBAL_ACTION_BACK,
            "home" to AccessibilityService.GLOBAL_ACTION_HOME,
            "recents" to AccessibilityService.GLOBAL_ACTION_RECENTS,
            "notifications" to AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS,
        )
    }

    private const val SETTLE_MS = 900L
}
