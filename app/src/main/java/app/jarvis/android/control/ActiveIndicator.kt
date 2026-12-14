package app.jarvis.android.control

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import app.jarvis.android.Diag
import app.jarvis.android.MainActivity
import app.jarvis.android.UnlockActivity

/**
 * The floating JARVIS bubble over other apps. It shows as soon as Phone control (the
 * accessibility service) is on. Drag it anywhere; tap it to start listening: JARVIS comes to
 * the front for a moment, starts the mic, and keeps listening in other apps (VoiceService).
 */
class ActiveIndicator(private val service: ControlService) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null) return
        val density = service.resources.displayMetrics.density
        val size = (56 * density).toInt()
        val slop = (8 * density)
        val bubble = TextView(service).apply {
            text = "🎤"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke((2 * density).toInt(), Color.CYAN)
                setColor(Color.argb(210, 0, 110, 120))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val lp = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = service.resources.displayMetrics.widthPixels - size - (8 * density).toInt()
            y = (160 * density).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        bubble.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moved && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        runCatching { windows.updateViewLayout(bubble, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) startListening()
                    true
                }
                else -> false
            }
        }

        runCatching { windows.addView(bubble, lp) }
            .onSuccess {
                view = bubble
                params = lp
            }
            .onFailure { Diag.w("session: bubble failed (${it.javaClass.simpleName})") }
    }

    /**
     * Unlocked phone: same as long-pressing Home with JARVIS as the assistant (MainActivity listens).
     * Locked phone: the lock-screen card (UnlockActivity), so nothing personal is shown.
     */
    private fun startListening() {
        val locked = LockedUse.locked(service)
        val intent = if (locked) {
            Intent(service, UnlockActivity::class.java)
        } else {
            Intent(service, MainActivity::class.java).setAction(Intent.ACTION_ASSIST)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { service.startActivity(intent) }
            .onFailure { Diag.w("session: bubble tap could not open JARVIS (${it.javaClass.simpleName})") }
    }

    fun hide() {
        val bubble = view ?: return
        view = null
        params = null
        runCatching { windows.removeView(bubble) }
    }
}
