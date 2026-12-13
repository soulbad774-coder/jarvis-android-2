package app.jarvis.android.tools

import android.accessibilityservice.AccessibilityService
import app.jarvis.android.Diag
import app.jarvis.android.control.ControlService
import app.jarvis.android.task.PowerGuard
import org.json.JSONObject

/**
 * Screen off, power off and restart. Android doesn't let an ordinary app switch the phone off,
 * so after three confirmations (see [PowerGuard]) JARVIS locks the screen, or opens the power
 * menu where the user picks Power off or Restart with their own finger. Needs Phone control.
 */
object PowerTools {
    fun all(): List<PhoneTool> = listOf(PowerControl)

    private val guard = PowerGuard()

    private object PowerControl : PhoneTool {
        override val name = "power_control"

        override fun declaration() = Schema.function(
            name,
            "Locks the screen, or powers off / restarts the phone. Power off and restart need the user to confirm in " +
                "words and on screen: call with the action, read the returned prompt to the user, and only after they " +
                "answer call again with their exact words in 'heard'. Never fill 'heard' yourself.",
            Schema.string("action", "What to do.", required = true, choices = listOf("screen_off", "power_off", "restart")),
            Schema.string("heard", "The user's exact spoken answer to the confirmation prompt; empty on the first call."),
        )

        override suspend fun run(args: JSONObject, host: ToolHost): JSONObject {
            val service = ControlService.instance
                ?: return Results.failed("no_control", "Phone control is off. The user turns it on in the app first.")
            val action = guard.parse(args.text("action"))
                ?: return Results.failed("bad_action", "Ask: lock the screen, power off or restart?")
            val heard = args.text("heard")
            var step = if (heard.isEmpty()) guard.request(action) else guard.heard(heard)
            if (step is PowerGuard.Step.TapAllow) {
                val allowed = service.overlay.confirm("${label(action)} (last step: tap Allow)")
                step = guard.tapped(allowed)
            }
            return when (step) {
                is PowerGuard.Step.SayIt -> Results.done(step.prompt + " Ask the user this now and wait for their answer.")
                is PowerGuard.Step.TapAllow -> Results.failed("error", "Something went wrong. Say so plainly.")
                is PowerGuard.Step.Refused -> Results.failed("not_confirmed", step.reason + " Tell the user nothing was changed.")
                is PowerGuard.Step.Go -> perform(service, step.action)
            }
        }

        private fun perform(service: ControlService, action: PowerGuard.Action): JSONObject {
            val global = if (action == PowerGuard.Action.ScreenOff) {
                AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
            } else {
                AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            }
            Diag.i("power: ${action.name} confirmed")
            if (!service.performGlobalAction(global)) return Results.failed("not_done", "Android didn't allow that. Say so.")
            return if (action == PowerGuard.Action.ScreenOff) {
                Results.done("Screen locked.")
            } else {
                Results.done("The power menu is open. Tell the user to tap ${if (action == PowerGuard.Action.Restart) "Restart" else "Power off"} themselves.")
            }
        }

        private fun label(action: PowerGuard.Action) = when (action) {
            PowerGuard.Action.ScreenOff -> "Lock the screen"
            PowerGuard.Action.PowerOff -> "Open the power-off menu"
            PowerGuard.Action.Restart -> "Open the restart menu"
        }
    }
}
