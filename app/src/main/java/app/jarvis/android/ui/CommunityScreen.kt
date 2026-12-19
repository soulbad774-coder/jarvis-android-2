package app.jarvis.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.jarvis.android.data.CommunitySettings

private val privacyModes = listOf("Everyone", "Friends / Mutuals", "Specific Contacts", "Nobody")

@Composable
fun CommunityScreen() {
    val context = LocalContext.current
    val store = remember { CommunitySettings(context) }
    var username by remember { mutableStateOf(store.username) }
    var draftName by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var selectedPrivacy by remember { mutableStateOf(store.privacyMode) }
    var contact by remember { mutableStateOf("") }
    val blocked = remember { mutableStateListOf<String>().also { it.addAll(store.blockedUsers) } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Community", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 14.dp))
            Text("Connect with other JARVIS users. Calls will activate when secure community services are connected.", style = MaterialTheme.typography.bodyMedium)
        }
        if (username.isBlank()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Create your public username", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = draftName,
                            onValueChange = { draftName = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(20) },
                            label = { Text("@username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                val clean = draftName.trim().removePrefix("@").lowercase()
                                if (clean.length in 3..20 && clean.matches(Regex("[a-z0-9_]+"))) {
                                    store.username = clean
                                    username = clean
                                }
                            },
                            enabled = draftName.trim().removePrefix("@").length in 3..20,
                        ) { Text("Save username") }
                        Text("Username availability is verified by the community server when it is connected.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Your public profile", style = MaterialTheme.typography.titleMedium)
                        Text("@$username", style = MaterialTheme.typography.headlineSmall)
                        Text("Private routing ID is server-assigned and is never shown here.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            store.username = ""
                            username = ""
                            draftName = ""
                        }) { Text("Change username") }
                    }
                }
            }
        }
        item {
            Text("Find a user", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(40) },
                label = { Text("Username or private ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { /* Search requires authenticated server lookup. */ }, enabled = false, modifier = Modifier.fillMaxWidth()) {
                Text("Search users — server connection required")
            }
            Text("User lookup and AI-to-AI calling are unavailable until the authenticated backend is configured. No audio is sent directly.", style = MaterialTheme.typography.bodySmall)
        }
        item {
            Text("Incoming communication privacy", style = MaterialTheme.typography.titleMedium)
            privacyModes.forEach { mode ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(mode, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        selectedPrivacy = mode
                        store.privacyMode = mode
                    }) { Text(if (selectedPrivacy == mode) "Selected" else "Choose") }
                }
            }
        }
        item {
            Text("Allowed contacts", style = MaterialTheme.typography.titleMedium)
            Text("Used only when Specific Contacts is selected.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it.take(40) },
                label = { Text("Username to allow") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                val value = contact.trim().removePrefix("@").lowercase()
                if (value.isNotBlank() && value !in store.allowedUsers) {
                    store.allowedUsers = store.allowedUsers + value
                    contact = ""
                }
            }) { Text("Add allowed contact") }
            store.allowedUsers.forEach { name -> Text("@$name") }
        }
        item {
            Text("Blocked users", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it.take(40) },
                label = { Text("Username to block") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                val value = contact.trim().removePrefix("@").lowercase()
                if (value.isNotBlank() && value !in blocked) {
                    blocked.add(value)
                    store.blockedUsers = blocked.toSet()
                    contact = ""
                }
            }) { Text("Block user") }
        }
        if (blocked.isNotEmpty()) {
            items(blocked.toList()) { name ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("@$name")
                    TextButton(onClick = {
                        blocked.remove(name)
                        store.blockedUsers = blocked.toSet()
                    }) { Text("Unblock") }
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Text("Security: private IDs, username uniqueness, silent denial, blocking and 3-attempt rate limits must be enforced by the server—not trusted to this device.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
        }
    }
}
