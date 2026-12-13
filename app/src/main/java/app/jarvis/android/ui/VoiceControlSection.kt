package app.jarvis.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.jarvis.android.data.Settings

/** Settings → Voice control: one example, the follow-up time, and the phone's speech service. */
@Composable
fun VoiceControlSection() {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var networkOn by remember { mutableStateOf(settings.networkSpeech) }
    Section("Voice control") {
        InfoRow("Phone commands", "Tap the mic and say \"Open YouTube.\"")
        ListenTimeRow()
        SwitchRow(
            "Use phone's speech service",
            "Use your phone's built-in speech recognition for voice commands.",
            networkOn,
        ) {
            networkOn = it
            settings.networkSpeech = it
        }
    }
}
