package app.jarvis.android

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.jarvis.android.local.LocalPhase
import app.jarvis.android.local.LocalTurn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The lock-screen card. The bubble opens it on a locked phone: it shows over the lock screen
 * (nothing personal on it), starts listening, and goes away when the PIN has been heard, the
 * turn ends or the phone is unlocked. While it is visible Android lets JARVIS use the mic.
 * Say "phone unlock karo", then the PIN when asked; the PIN is heard on the phone only and
 * is never stored or logged.
 */
class UnlockActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        setContentView(
            TextView(this).apply {
                text = "🎤  Boliye: phone unlock karo"
                textSize = 20f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setBackgroundColor(Color.argb(200, 16, 22, 30))
            },
        )
        val micAllowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val local = LocalTurn.get(this)
        if (!micAllowed || !local.start()) return finish()
        lifecycleScope.launch {
            var seen = false
            local.phase.collect { phase ->
                if (phase != LocalPhase.Idle) seen = true
                if (seen && phase == LocalPhase.Idle) finish()
            }
        }
        lifecycleScope.launch {
            while (true) {
                delay(1_000)
                if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) finish()
            }
        }
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var current: UnlockActivity? = null

        /** Removes the card (the PIN pad must be reachable once the PIN has been heard). */
        fun close() {
            current?.runOnUiThread { current?.finish() }
        }
    }
}
