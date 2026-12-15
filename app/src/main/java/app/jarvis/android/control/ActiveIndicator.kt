package app.jarvis.android.control

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import app.jarvis.android.Diag
import app.jarvis.android.MainActivity
import app.jarvis.android.assistant.VoiceSession
import app.jarvis.android.local.LocalTurn
import kotlin.math.sin

/**
 * Animated floating JARVIS HUD orb over other apps (no emoji/sticker).
 * Tapping starts voice listening directly in the background without opening MainActivity.
 */
class ActiveIndicator(private val context: Context) {
    private val appContext = context.applicationContext

    fun show() = showBubble(context)

    fun hide() = hideBubble(appContext)

    private fun showBubble(host: Context) {
        if (activeView != null) return
        val canOverlay = Settings.canDrawOverlays(appContext)
        val isAccessibility = host is ControlService
        if (!canOverlay && !isAccessibility) return

        val windowType = when {
            isAccessibility && !canOverlay -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }

        val winContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
            val dm = appContext.getSystemService(DisplayManager::class.java)
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                appContext.createDisplayContext(display).createWindowContext(windowType, null)
            } else {
                host
            }
        } else {
            host
        }
        val windows = winContext.getSystemService(WindowManager::class.java) ?: return

        val density = appContext.resources.displayMetrics.density
        val size = (58 * density).toInt()
        val slop = (8 * density)
        val bubble = JarvisOrbView(winContext)

        val lp = WindowManager.LayoutParams(
            size,
            size,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = appContext.resources.displayMetrics.widthPixels - size - (10 * density).toInt()
            y = (160 * density).toInt()
        }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        @SuppressLint("ClickableViewAccessibility")
        val touchListener = View.OnTouchListener { _, event ->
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
        bubble.setOnTouchListener(touchListener)

        runCatching { windows.addView(bubble, lp) }
            .onSuccess {
                activeView = bubble
                activeWindowManager = windows
            }
            .onFailure {
                bubble.stopAnim()
                Diag.w("session: bubble failed (${it.javaClass.simpleName}: ${it.message})")
            }
    }

    private fun startListening() {
        val micOk = appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!micOk) {
            val intent = Intent(appContext, MainActivity::class.java)
                .setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            runCatching { appContext.startActivity(intent) }
            return
        }
        if (!LocalTurn.get(appContext).start()) {
            VoiceSession.get(appContext).start()
        }
    }

    private class JarvisOrbView(context: Context) : View(context) {
        private var phase = 0f
        private val rectOuter = RectF()
        private val rectInner = RectF()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 6, 22, 34)
            style = Paint.Style.FILL
        }
        private val outerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 229, 255)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val innerArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 132, 255, 255)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val coreGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 0, 229, 255)
            style = Paint.Style.FILL
        }
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 255, 255)
            style = Paint.Style.FILL
        }

        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = (minOf(w, h) / 2f) - 4f

            canvas.drawCircle(cx, cy, r, bgPaint)

            outerArcPaint.strokeWidth = r * 0.12f
            val oR = r * 0.80f
            rectOuter.set(cx - oR, cy - oR, cx + oR, cy + oR)
            canvas.drawArc(rectOuter, phase, 110f, false, outerArcPaint)
            canvas.drawArc(rectOuter, phase + 180f, 110f, false, outerArcPaint)

            innerArcPaint.strokeWidth = r * 0.08f
            val iR = r * 0.56f
            rectInner.set(cx - iR, cy - iR, cx + iR, cy + iR)
            canvas.drawArc(rectInner, -phase * 1.5f, 85f, false, innerArcPaint)
            canvas.drawArc(rectInner, -phase * 1.5f + 180f, 85f, false, innerArcPaint)

            val pulse = 1f + 0.18f * sin(Math.toRadians((phase * 2f).toDouble())).toFloat()
            canvas.drawCircle(cx, cy, r * 0.34f * pulse, coreGlowPaint)
            canvas.drawCircle(cx, cy, r * 0.19f * pulse, corePaint)
        }

        fun stopAnim() {
            animator.cancel()
        }

        override fun onDetachedFromWindow() {
            stopAnim()
            super.onDetachedFromWindow()
        }
    }

    companion object {
        @Volatile private var activeView: View? = null
        @Volatile private var activeWindowManager: WindowManager? = null

        fun showOverlay(context: Context) {
            if (Settings.canDrawOverlays(context)) {
                ActiveIndicator(context).show()
            }
        }

        fun hideOverlay(context: Context) {
            hideBubble(context.applicationContext)
        }

        private fun hideBubble(appContext: Context) {
            val bubble = activeView ?: return
            val wm = activeWindowManager ?: appContext.getSystemService(WindowManager::class.java)
            activeView = null
            activeWindowManager = null
            if (bubble is JarvisOrbView) bubble.stopAnim()
            runCatching { wm?.removeView(bubble) }
        }
    }
}
