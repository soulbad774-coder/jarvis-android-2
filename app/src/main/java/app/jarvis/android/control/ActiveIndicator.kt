package app.jarvis.android.control

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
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
 * The floating JARVIS bubble over other apps. Works via TYPE_APPLICATION_OVERLAY as soon
 * as "Appear on top" is granted (even before Accessibility is turned on), and falls back to
 * TYPE_ACCESSIBILITY_OVERLAY when attached to [ControlService].
 */
class ActiveIndicator(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { show() }
            return
        }
        if (view != null || sharedView != null) return
        val canOverlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        val isAccessibility = context is ControlService
        if (!canOverlay && !isAccessibility) return

        val density = context.resources.displayMetrics.density
        val size = (56 * density).toInt()
        val slop = (8 * density)
        val bubble = TextView(context).apply {
            text = "🎤"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke((2 * density).toInt(), Color.CYAN)
                setColor(Color.argb(220, 0, 110, 120))
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val windowType = if (canOverlay && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        val lp = WindowManager.LayoutParams(
            size,
            size,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = context.resources.displayMetrics.widthPixels - size - (10 * density).toInt()
            y = (180 * density).toInt()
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
                sharedView = bubble
                params = lp
                Diag.i("session: bubble shown")
            }
            .onFailure { Diag.w("session: bubble failed (${it.javaClass.simpleName})") }
    }

    private fun startListening() {
        val locked = LockedUse.locked(context)
        val intent = if (locked) {
            Intent(context, UnlockActivity::class.java)
        } else {
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_ASSIST)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { context.startActivity(intent) }
            .onFailure { Diag.w("session: bubble tap could not open JARVIS (${it.javaClass.simpleName})") }
    }

    fun hide() {
        val bubble = view ?: return
        view = null
        if (sharedView === bubble) sharedView = null
        params = null
        runCatching { windows.removeView(bubble) }
    }

    companion object {
        @Volatile private var sharedView: View? = null
        @Volatile private var globalIndicator: ActiveIndicator? = null

        fun ensureShown(context: Context) {
            val app = context.applicationContext
            val indicator = globalIndicator ?: ActiveIndicator(app).also { globalIndicator = it }
            indicator.show()
        }

        fun openOverlaySettings(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }
}
