package app.jarvis.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import app.jarvis.android.data.CommunityBus
import app.jarvis.android.data.CommunityRepository
import app.jarvis.android.local.LocalTurn

/** Keeps incoming Community request listeners alive across all app tabs. */
@Composable
fun CommunityMonitor(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(enabled, context) {
        if (enabled) {
            CommunityRepository.start(
                context = context,
                onReady = { CommunityBus.connected() },
                onIncoming = { id, caller ->
                    CommunityBus.addCall(id, caller)
                    LocalTurn.get(context).speak("Hello Sir, $caller wants to communicate with you.")
                },
                onAbuse = { caller ->
                    CommunityBus.setAbuse(caller)
                    LocalTurn.get(context).speak("Sir, $caller has tried to contact you repeatedly. Would you like me to block them?")
                },
                onFriendRequest = { uid, caller -> CommunityBus.addFriend(uid, caller) },
                onError = { CommunityBus.disconnected(it) },
            )
        } else {
            CommunityRepository.stop()
        }
        onDispose { CommunityRepository.stop() }
    }
}
