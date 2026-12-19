package app.jarvis.android.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jarvis.android.assistant.AssistantViewModel
import app.jarvis.android.assistant.UiState
import app.jarvis.android.control.ActiveIndicator
import app.jarvis.android.local.ActivityLog
import app.jarvis.android.local.LocalPhase
import app.jarvis.android.task.Task

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Automations("Automations", Icons.Filled.Star),
    Activity("Activity", Icons.Filled.List),
    Settings("Settings", Icons.Filled.Settings),
    Community("Community", Icons.Filled.Star),
}

@Composable
fun JarvisApp(assistant: AssistantViewModel) {
    val context = LocalContext.current
    val state by assistant.state.collectAsStateWithLifecycle()
    val localPhase by assistant.localPhase.collectAsStateWithLifecycle()
    val activity by assistant.activity.collectAsStateWithLifecycle()
    val level by assistant.level.collectAsStateWithLifecycle()
    val task by assistant.task.collectAsStateWithLifecycle()
    val voiceOpenHub by HoloHubBus.open.collectAsStateWithLifecycle()
    var onboarded by rememberSaveable { mutableStateOf(assistant.onboarded) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    CommunityMonitor(enabled = onboarded)

    LifecycleResumeEffect(Unit) {
        canOverlay = Settings.canDrawOverlays(context)
        if (canOverlay) ActiveIndicator.showOverlay(context)
        onPauseOrDispose {}
    }

    JarvisTheme {
        Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
            var studio by rememberSaveable { mutableStateOf(false) }
            var holoHub by rememberSaveable { mutableStateOf(false) }
            when {
                studio -> HoloStudioScreen { studio = false }
                holoHub || voiceOpenHub -> HoloHubScreen {
                    holoHub = false
                    HoloHubBus.closeHub()
                }
                else -> Box(Modifier.fillMaxSize()) {
                    Content(assistant, state, localPhase, level, task, activity, onboarded, { onboarded = true }, tab) { tab = it }
                    if (onboarded && tab == 0) {
                        Row(Modifier.align(Alignment.TopEnd).safeDrawingPadding()) {
                            if (!canOverlay) {
                                TextButton(onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }) { Text("Enable Orb") }
                            }
                            TextButton(onClick = { holoHub = true }) { Text("Hologram Hub") }
                            TextButton(onClick = { studio = true }) { Text("3D Skull") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Content(
    assistant: AssistantViewModel,
    state: UiState,
    localPhase: LocalPhase,
    level: Float,
    task: Task?,
    activity: List<ActivityLog.Entry>,
    onboarded: Boolean,
    onOnboarded: () -> Unit,
    tab: Int,
    setTab: (Int) -> Unit,
) {
    if (!onboarded || (assistant.addingKey && !state.hasKey)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Onboarding(assistant, state.hasKey) {
                assistant.onboarded = true
                assistant.addingKey = false
                onOnboarded()
            }
        }
        return
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                Tab.entries.forEach {
                    NavigationBarItem(
                        selected = tab == it.ordinal,
                        onClick = { setTab(it.ordinal) },
                        icon = { Icon(it.icon, contentDescription = null) },
                        label = { Text(it.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.Home -> HomeScreen(
                    state = state,
                    localPhase = localPhase,
                    level = level,
                    task = task,
                    activity = activity,
                    onStart = assistant::start,
                    onStop = assistant::stop,
                    onInterrupt = assistant::interrupt,
                    onMicDenied = assistant::micUnavailable,
                    onPermissionAnswered = assistant::permissionAnswered,
                    onQuick = assistant::quick,
                    onSeeActivity = { setTab(Tab.Activity.ordinal) },
                    favourites = remember(activity.size) { assistant.favourites() },
                )
                Tab.Automations -> AutomationsScreen()
                Tab.Community -> CommunityScreen()
                Tab.Activity -> ActivityScreen(
                    activity,
                    assistant::clearActivity,
                    quiet = state.phase == app.jarvis.android.assistant.Phase.Off && localPhase == LocalPhase.Idle && task == null,
                )
                Tab.Settings -> SettingsScreen(assistant)
            }
        }
    }
}
