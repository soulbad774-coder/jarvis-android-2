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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jarvis.android.data.CommunityBus
import app.jarvis.android.data.CommunityRepository
import app.jarvis.android.data.CommunitySettings

private val privacyModes = listOf("Everyone", "Friends / Mutuals", "Specific Contacts", "Nobody")

@Composable
fun CommunityScreen() {
    val context = LocalContext.current
    val store = remember { CommunitySettings(context) }
    var username by remember { mutableStateOf(store.username) }
    var draftName by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var foundUsername by remember { mutableStateOf("") }
    var selectedPrivacy by remember { mutableStateOf(store.privacyMode) }
    var contact by remember { mutableStateOf("") }
    val backendReady by CommunityBus.ready.collectAsStateWithLifecycle()
    val backendMessage by CommunityBus.message.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf("") }
    val abuseCaller by CommunityBus.abuseCaller.collectAsStateWithLifecycle()
    val incoming by CommunityBus.calls.collectAsStateWithLifecycle()
    val friendRequests by CommunityBus.friends.collectAsStateWithLifecycle()
    val blocked = remember { mutableStateListOf<String>().also { it.addAll(store.blockedUsers) } }

    LaunchedEffect(backendReady, username) {
        if (backendReady && username.isNotBlank()) {
            CommunityRepository.register(
                username,
                onSuccess = { CommunityRepository.setPrivacy(selectedPrivacy) { message = it } },
                onError = { message = it },
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("Community", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 14.dp))
            Text("Jarvis-to-Jarvis communication", style = MaterialTheme.typography.titleMedium)
            Text(message.ifBlank { backendMessage }, style = MaterialTheme.typography.bodySmall)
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
                                    if (!backendReady) message = "Secure server is not connected. Username cannot be reserved yet."
                                    else CommunityRepository.register(
                                        clean,
                                        onSuccess = {
                                            store.username = clean
                                            username = clean
                                            message = "Username registered."
                                        },
                                        onError = { message = it },
                                    )
                                }
                            },
                            enabled = draftName.trim().removePrefix("@").length in 3..20,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Register username") }
                        Text("Username uniqueness is checked by the server. The private routing ID is never displayed or returned to this app.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Your public profile", style = MaterialTheme.typography.titleMedium)
                        Text("@$username", style = MaterialTheme.typography.headlineSmall)
                        Text("Your private routing ID stays hidden and is assigned by the server.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (friendRequests.isNotEmpty()) {
            items(friendRequests, key = { "friend:" + it.uid }) { request ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("@${request.caller} wants to be mutual friends.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { CommunityRepository.respondFriend(request.uid, true, { CommunityBus.removeFriend(request.uid); message = "You are now mutual friends." }, { message = it }) }) { Text("Accept") }
                            TextButton(onClick = { CommunityRepository.respondFriend(request.uid, false, { CommunityBus.removeFriend(request.uid) }, { message = it }) }) { Text("Decline") }
                        }
                    }
                }
            }
        }
        if (abuseCaller.isNotBlank()) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Repeated connection attempts from @$abuseCaller")
                        Text("This caller is temporarily muted. You can block them.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            if (backendReady) CommunityRepository.block(abuseCaller, { message = "User blocked." }, { message = it })
                            blocked.add(abuseCaller)
                            store.blockedUsers = blocked.toSet()
                            CommunityBus.clearAbuse()
                        }) { Text("Block caller") }
                        TextButton(onClick = { CommunityBus.clearAbuse() }) { Text("Dismiss") }
                    }
                }
            }
        }

        items(incoming, key = { it.id }) { request ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Incoming request from @${request.caller}", style = MaterialTheme.typography.titleMedium)
                    Text("No audio is routed until you accept. Voice transport is still being connected.", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            CommunityRepository.respond(request.id, true, {
                                message = "Request accepted. Voice transport is not active in this build yet."
                                CommunityBus.removeCall(request.id)
                            }, { message = it })
                        }) { Text("Accept") }
                        TextButton(onClick = {
                            CommunityRepository.respond(request.id, false, {
                                CommunityBus.removeCall(request.id)
                                message = "Request declined."
                            }, { message = it })
                        }) { Text("Decline") }
                    }
                }
            }
        }

        item {
            Text("Find a user", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = search,
                onValueChange = { search = it.take(40); foundUsername = "" },
                label = { Text("Username or private 4-digit ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    if (backendReady && search.isNotBlank()) CommunityRepository.lookup(
                        search.trim(),
                        onSuccess = { foundUsername = it; message = "User found." },
                        onUnavailable = { foundUsername = ""; message = "User unavailable" },
                        onError = { message = it },
                    ) else message = "Community server is not connected."
                },
                enabled = backendReady && search.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Search") }
            if (foundUsername.isNotBlank()) {
                Text("@$foundUsername", style = MaterialTheme.typography.titleMedium)
                Button(
                    onClick = { CommunityRepository.requestFriend(foundUsername, { message = "Friend request sent." }, { message = it }) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Add mutual friend") }
                Button(
                    onClick = { CommunityRepository.requestCall(search.trim(), { message = it }, { message = it }) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Request JARVIS voice call") }
            }
        }

        item {
            Text("Incoming communication privacy", style = MaterialTheme.typography.titleMedium)
            privacyModes.forEach { mode ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(mode, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        selectedPrivacy = mode
                        store.privacyMode = mode
                        if (backendReady) CommunityRepository.setPrivacy(mode) { message = it }
                        else message = "Saved locally; server enforcement is not connected."
                    }) { Text(if (selectedPrivacy == mode) "Selected" else "Choose") }
                }
            }
        }

        item {
            Text("Specific contacts allowlist", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it.take(40) },
                label = { Text("Username to allow") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                val value = contact.trim().removePrefix("@").lowercase()
                if (value.isNotBlank() && backendReady) CommunityRepository.allow(
                    value,
                    onSuccess = {
                        store.allowedUsers = store.allowedUsers + value
                        contact = ""
                        message = "Contact added to allowlist."
                    },
                    onError = { message = it },
                ) else message = "Connect to Community server to update the secure allowlist."
            }) { Text("Add allowed contact") }
            store.allowedUsers.forEach { name -> Text("@$name") }
        }

        item {
            Text("Blocked users", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it.take(40) },
                label = { Text("Username or private ID to block") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                val value = contact.trim().removePrefix("@").lowercase()
                if (value.isNotBlank()) {
                    val isPrivateId = value.matches(Regex("[0-9]{4}"))
                    if (!isPrivateId) {
                        if (value !in blocked) blocked.add(value)
                        store.blockedUsers = blocked.toSet()
                    }
                    if (backendReady) CommunityRepository.block(value, { message = "User blocked." }, { message = it })
                    else message = if (isPrivateId) "Private IDs are not stored on this phone. Connect the secure server to block it." else "Saved locally; server block is not active until connected."
                    contact = ""
                }
            }) { Text("Block user") }
            TextButton(onClick = {
                val value = contact.trim().removePrefix("@").lowercase()
                if (value.isNotBlank() && backendReady) CommunityRepository.unblock(value, { message = "User unblocked." }, { message = it })
                else message = "Connect to Community server to unblock this user."
                contact = ""
            }) { Text("Unblock entered user or ID") }
        }
        if (blocked.isNotEmpty()) {
            items(blocked.toList(), key = { it }) { name ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name.removePrefix("id:").let { if (name.startsWith("id:")) "Private ID blocked" else "@$it" })
                    TextButton(onClick = {
                        blocked.remove(name)
                        store.blockedUsers = blocked.toSet()
                        if (backendReady) CommunityRepository.unblock(name.removePrefix("id:"), { message = "User unblocked." }, { message = it })
                    }) { Text("Unblock") }
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Text("Security: server-side privacy checks, generic unavailable replies, unique IDs and rate limits are authoritative. Voice calls require the WebRTC media/signaling service; this build currently handles secure request signaling only.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(24.dp))
        }
    }
}
