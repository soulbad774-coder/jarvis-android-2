package app.jarvis.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.jarvis.android.data.Settings
import app.jarvis.android.local.ListenWindow

/** One row, "Wait for my next command [value]"; tapping it opens a single-choice dialog. */
@Composable
fun ListenTimeRow() {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var seconds by remember { mutableIntStateOf(settings.listenSeconds) }
    var choosing by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Change") { choosing = true }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Wait for my next command", style = MaterialTheme.typography.titleMedium)
            Text(listenLabel(seconds), style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Wait for my next command") },
            text = {
                Column(Modifier.selectableGroup()) {
                    ListenWindow.CHOICES.forEach { choice ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = seconds == choice, role = Role.RadioButton) {
                                    seconds = choice
                                    settings.listenSeconds = choice
                                    choosing = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = seconds == choice, onClick = null)
                            Text(listenLabel(choice), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        )
    }
}

fun listenLabel(seconds: Int): String = if (seconds <= 0) "Until I say stop" else "$seconds seconds"
