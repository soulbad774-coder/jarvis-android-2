package app.jarvis.android.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.jarvis.android.data.Settings
import app.jarvis.android.notify.NotificationWatch

/** Settings → Notification briefing: access, "What did I miss?", incoming announcements, and which apps the phone reads. */
@Composable
fun BriefingSection() {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var on by remember { mutableStateOf(settings.briefingOn) }
    var access by remember { mutableStateOf(NotificationWatch.allowed(context)) }
    var apps by remember { mutableStateOf(settings.briefingApps) }
    var priority by remember { mutableStateOf(settings.briefingPriority) }
    var messageOn by remember { mutableStateOf(settings.messageWatchOn) }
    var messageApps by remember { mutableStateOf(settings.messageWatchApps) }
    LifecycleResumeEffect(Unit) {
        access = NotificationWatch.allowed(context)
        onPauseOrDispose { }
    }
    Section("Notification briefing") {
        Text(
            "Ask \"What did I miss?\" to hear a summary of unread or recent notifications and see which ones may need your attention.",
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        InfoRow(
            "Notification access",
            if (access) {
                "Allowed. Notifications stay on this phone; Gemini gets a short summary only when you ask, with codes hidden."
            } else {
                "Off, so JARVIS can't see any notifications. Turn it on once: Open, then JARVIS, then Allow."
            },
        ) {
            TextButton(onClick = {
                context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text(if (access) "Change" else "Open") }
        }
        SwitchRow(
            "Read on the phone",
            "Briefings for the apps you tick below are read by the phone itself: who, what it says, and a possible next step. " +
                "Codes and bank alerts are never read, and only counts are given while the phone is locked. Off, or no apps " +
                "ticked: Gemini answers instead.",
            on,
        ) {
            on = it
            settings.briefingOn = it
        }
        SwitchRow(
            "Ask before reading selected app messages",
            "When a new message arrives from an app you enable below, JARVIS asks whether to read it. Turn this off to stop all prompts.",
            messageOn,
        ) {
            messageOn = it
            settings.messageWatchOn = it
        }
        // Apps that have notifications now, plus any already chosen. System parts ("Android System",
        // "shell", "Permission controller") have no icon in the app drawer, so they're left out.
        val pm = context.packageManager
        val seen = (NotificationWatch.showing().map { it.packageName to it.app } + apps.map { it to it } + messageApps.map { it to it }).distinctBy { it.first }
            .filter { it.first != context.packageName && (it.first in apps || pm.getLaunchIntentForPackage(it.first) != null) }
            .sortedBy { it.second.lowercase() }
        if (seen.isEmpty()) InfoRow("Apps", "Apps appear here once they have a notification.")
        seen.forEach { (pkg, name) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = pkg in apps, onCheckedChange = { c ->
                        apps = if (c) apps + pkg else apps - pkg
                        settings.briefingApps = apps
                    })
                    Text(if (name == pkg) pkg.substringAfterLast('.') else name)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = pkg in messageApps, onClick = {
                        messageApps = if (pkg in messageApps) messageApps - pkg else messageApps + pkg
                        settings.messageWatchApps = messageApps
                    }, label = { Text("Ask") })
                    FilterChip(selected = pkg in priority, onClick = {
                        priority = if (pkg in priority) priority - pkg else priority + pkg
                        settings.briefingPriority = priority
                    }, label = { Text("Read first") })
                }
            }
        }
    }
}
