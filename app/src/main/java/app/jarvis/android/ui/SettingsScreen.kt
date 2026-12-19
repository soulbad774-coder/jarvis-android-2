package app.jarvis.android.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jarvis.android.Branding
import app.jarvis.android.assistant.AssistantViewModel
import app.jarvis.android.data.Settings as AppSettings
import app.jarvis.android.memory.MemoryStore
import app.jarvis.android.media.InbuiltMusicPlayer

@Composable
fun SettingsScreen(assistant: AssistantViewModel) {
    val context = LocalContext.current
    var batteryExempt by remember { mutableStateOf(assistant.batteryExempt) }
    val prefs = remember { AppSettings(context) }
    var musicLoop by remember { mutableStateOf(prefs.musicLoop) }
    var overlayCaptions by remember { mutableStateOf(prefs.overlayCaptions) }
    LifecycleResumeEffect(Unit) {
        batteryExempt = assistant.batteryExempt
        onPauseOrDispose { }
    }
    val open = { action: String -> context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))

        Section("Gemini") {
            val state by assistant.state.collectAsStateWithLifecycle()
            if (state.hasKey) {
                InfoRow("API key", "Your own key, encrypted with Android Keystore on this phone. Used only for requests the phone can't handle. Gemini usage counts against your key's limits.") {
                    TextButton(onClick = {
                        assistant.forgetKey()
                        assistant.addingKey = true
                    }) { Text("Replace") }
                }
            } else {
                InfoRow("API key", "Not added. Voice navigation and phone commands work without it; questions and messages need your own Gemini key.") {
                    TextButton(onClick = { assistant.addingKey = true }) { Text("Add") }
                }
            }
            InfoRow("Default assistant", "Long-press Home or swipe from a corner to talk.") {
                TextButton(onClick = { open(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) }) { Text("Open") }
            }
        }

        Section("Conversation") {
            LanguageRow(assistant.replyLanguage) { assistant.replyLanguage = it }
            VoiceRows()
        }

        VoiceControlSection()

        BriefingSection()

        Section("Music and floating orb") {
            SwitchRow(
                "Loop full playlist",
                "Automatically play the next song and restart the playlist after the last track.",
                musicLoop,
            ) {
                musicLoop = it
                prefs.musicLoop = it
                InbuiltMusicPlayer.setLoop(it)
            }
            SwitchRow(
                "Floating orb captions",
                "Show the assistant's latest spoken words beneath the floating orb.",
                overlayCaptions,
            ) {
                overlayCaptions = it
                prefs.overlayCaptions = it
                if (!it) app.jarvis.android.control.ActiveIndicator.setCaption(context, "")
            }
        }

        Section("Permissions") {
            ControlCard(Modifier.padding(vertical = 8.dp), showWhenOn = true)
            InfoRow("Background running", if (batteryExempt) "Allowed. A conversation keeps going in other apps." else "The phone may cut a conversation short in other apps to save battery. Allow ${Branding.ASSISTANT_NAME} under Battery → Unrestricted.") {
                TextButton(onClick = { open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) { Text("Open") }
            }
        }

        Section("Privacy") {
            InfoRow(
                "What leaves the phone",
                "Local commands and voice navigation stay on this phone. Gemini gets only requests the phone can't handle: " +
                    "then your voice (or typed words), and the screen only when you ask about it, go to Google's Gemini API with your own key. " +
                    "Nothing is recorded. The diagnostic log keeps timings and states, never your words.",
            )
            InfoRow("Standby", "Between requests nothing listens and Gemini is disconnected.")
            val memory = remember { MemoryStore(context) }
            var notes by remember { mutableStateOf(memory.notes().size) }
            LifecycleResumeEffect(Unit) {
                notes = memory.notes().size
                onPauseOrDispose { }
            }
            InfoRow(
                "What ${Branding.ASSISTANT_NAME} remembers",
                "${if (notes == 1) "1 note" else "$notes notes"} you asked it to remember, kept on this phone only. Gemini sees one only when you ask about it.",
            ) {
                if (notes > 0) TextButton(onClick = { memory.clearNotes().also { notes = 0 } }) { Text("Forget all") }
            }
        }

        PassSection(assistant)

        Section("About") {
            InfoRow(Branding.ASSISTANT_NAME, "Version ${versionName(context)}")
        }
        SupportSection()
        Spacer(Modifier.height(8.dp))
    }
}

private fun versionName(context: android.content.Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
