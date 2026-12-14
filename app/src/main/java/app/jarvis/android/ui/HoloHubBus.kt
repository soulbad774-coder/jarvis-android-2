package app.jarvis.android.ui

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight event bus connecting J.A.R.V.I.S. voice commands to the Hologram Project Hub.
 */
object HoloHubBus {
    private val _open = MutableStateFlow(false)
    val open = _open.asStateFlow()

    private val _commands = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val commands = _commands.asSharedFlow()

    fun openHub() {
        _open.value = true
    }

    fun closeHub() {
        _open.value = false
    }

    fun send(command: String) {
        _open.value = true
        _commands.tryEmit(command)
    }
}