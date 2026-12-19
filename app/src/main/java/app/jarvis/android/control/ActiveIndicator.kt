package app.jarvis.android.control

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import app.jarvis.android.Diag
import app.jarvis.android.assistant.VoiceSession
import app.jarvis.android.local.LocalTurn
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure circular J.A.R.V.I.S. holographic orb (inspired by uploaded video) with
 * angled orbital trails, inner segmented ring, and a Green->Red status ring when listening.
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
            if (display != null) appContext.createDisplayContext(display).createWindowContext(windowType, null) else host
        } else host
        val windows = winContext.getSystemService(WindowManager::class.java) ?: return

        val density = appContext.resources.displayMetrics.density
        val width = (124 * density).toInt()
        val height = (104 * density).toInt()
        val slop = 8 * density
        val bubble = JarvisCircularOrbView(winContext)

        val lp = WindowManager.LayoutParams(
            width,
            height,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = appContext.resources.displayMetrics.widthPixels - width - (10 * density).toInt()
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
                    if (!moved) triggerBackgroundListen()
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
                Diag.w("orb: failed (${it.javaClass.simpleName})")
            }
    }

    private fun triggerBackgroundListen() {
        val micOk = appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!micOk) {
            Diag.w("orb: microphone permission is not granted")
            return
        }
        // Pause/duck Instagram Reels or YouTube audio so mic hears user clearly
        pauseBackgroundReels(appContext)
        setListening(true)
        if (!LocalTurn.get(appContext).start()) {
            VoiceSession.get(appContext).start()
        }
    }

    private class JarvisCircularOrbView(context: Context) : View(context) {
        private var phase = 0f
        private var listenSweep = 0f
        @Volatile private var captionText: String = ""
        private val oval = RectF()
        private val statusRect = RectF()
        private val clipCircle = Path()
        private val gradMatrix = Matrix()

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(235, 3, 14, 32)
            style = Paint.Style.FILL
        }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 0, 175, 255)
            style = Paint.Style.STROKE
        }
        private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(190, 40, 210, 255)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(190, 248, 255)
            style = Paint.Style.FILL
        }
        private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 225, 255)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.BUTT
        }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            setShadowLayer(5f, 0f, 2f, 0xAA6CCBFF.toInt())
        }
        private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(12, 20, 34)
            style = Paint.Style.FILL
        }
        private val fiberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(170, 108, 218, 255)
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 10f * resources.displayMetrics.density
            setShadowLayer(3f, 0f, 1f, Color.BLACK)
        }
        private val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }

        private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                if (isListening) {
                    listenSweep = (listenSweep + 7f) % 360f
                }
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
            val cy = h * 0.37f
            val r = (minOf(w * 0.72f, h * 0.70f) / 2f) - 3f

            canvas.save()
            clipCircle.rewind()
            clipCircle.addCircle(cx, cy, minOf(w, h) / 2f, Path.Direction.CW)
            canvas.clipPath(clipCircle)

            // Circular core sphere
            canvas.drawCircle(cx, cy, r, bgPaint)
            // Fine blue fibers make the floating orb resemble the supplied fuzzy blue reference.
            for (i in 0 until 180) {
                val angle = i * (Math.PI * 2.0 / 180.0)
                val length = r * (0.025f + ((i * 17) % 9) * 0.004f)
                fiberPaint.strokeWidth = r * (0.012f + ((i * 7) % 4) * 0.003f)
                val inner = r * 0.91f
                canvas.drawLine(
                    cx + cos(angle).toFloat() * inner,
                    cy + sin(angle).toFloat() * inner,
                    cx + cos(angle).toFloat() * (r + length),
                    cy + sin(angle).toFloat() * (r + length),
                    fiberPaint,
                )
            }
            rimPaint.strokeWidth = r * 0.05f
            canvas.drawCircle(cx, cy, r * 0.94f, rimPaint)

            // Angled elliptical orbital rings (like uploaded video)
            orbitPaint.strokeWidth = r * 0.045f
            val angles = floatArrayOf(-32f, 32f, 88f)
            angles.forEachIndexed { idx, deg ->
                canvas.save()
                canvas.rotate(deg + (if (idx == 2) phase * 0.25f else 0f), cx, cy)
                oval.set(cx - r * 0.88f, cy - r * 0.36f, cx + r * 0.88f, cy + r * 0.36f)
                canvas.drawOval(oval, orbitPaint)
                val rad = Math.toRadians((phase * (if (idx % 2 == 0) 1.4f else -1.4f) + idx * 120f).toDouble())
                val dx = cx + (r * 0.88f * cos(rad)).toFloat()
                val dy = cy + (r * 0.36f * sin(rad)).toFloat()
                canvas.drawCircle(dx, dy, r * 0.065f, dotPaint)
                canvas.restore()
            }

            // Inner segmented HUD ring
            segPaint.strokeWidth = r * 0.09f
            val segR = r * 0.56f
            oval.set(cx - segR, cy - segR, cx + segR, cy + segR)
            for (s in 0 until 8) {
                canvas.drawArc(oval, phase * 0.6f + s * 45f, 28f, false, segPaint)
            }

            // Fixed white rounded directional arrow and its two dark eyes.
            val arrow = Path().apply {
                moveTo(cx - r * 0.47f, cy - r * 0.55f)
                cubicTo(cx - r * 0.60f, cy - r * 0.72f, cx - r * 0.46f, cy - r * 0.79f, cx - r * 0.28f, cy - r * 0.69f)
                lineTo(cx + r * 0.50f, cy - r * 0.22f)
                cubicTo(cx + r * 0.70f, cy - r * 0.10f, cx + r * 0.67f, cy + r * 0.08f, cx + r * 0.46f, cy + r * 0.14f)
                lineTo(cx + r * 0.12f, cy + r * 0.22f)
                lineTo(cx - r * 0.08f, cy + r * 0.62f)
                cubicTo(cx - r * 0.19f, cy + r * 0.83f, cx - r * 0.39f, cy + r * 0.76f, cx - r * 0.43f, cy + r * 0.55f)
                close()
            }
            canvas.drawPath(arrow, arrowPaint)
            canvas.drawOval(cx - r * 0.23f, cy - r * 0.27f, cx - r * 0.11f, cy - r * 0.02f, eyePaint)
            canvas.drawOval(cx + r * 0.02f, cy - r * 0.24f, cx + r * 0.15f, cy + r * 0.01f, eyePaint)

            // Outer Green -> Red loading circle when listening/processing
            if (isListening) {
                statusPaint.strokeWidth = r * 0.10f
                val sr = r + 2f
                statusRect.set(cx - sr, cy - sr, cx + sr, cy + sr)
                val sweep = SweepGradient(
                    cx,
                    cy,
                    intArrayOf(Color.rgb(0, 230, 118), Color.rgb(255, 214, 0), Color.rgb(255, 23, 68), Color.rgb(0, 230, 118)),
                    floatArrayOf(0f, 0.45f, 0.85f, 1f),
                )
                gradMatrix.setRotate(phase * 2f, cx, cy)
                sweep.setLocalMatrix(gradMatrix)
                statusPaint.shader = sweep
                canvas.drawArc(statusRect, phase * 2f, 360f, false, statusPaint)
                statusPaint.shader = null
            }
            canvas.restore()
            val caption = captionText.take(48)
            if (caption.isNotBlank()) {
                val maxWidth = w - 8f * resources.displayMetrics.density
                val fitted = if (captionPaint.measureText(caption) > maxWidth) {
                    val shortened = caption.take(36).trimEnd()
                    "$shortened…"
                } else caption
                canvas.drawText(fitted, cx, h - 5f * resources.displayMetrics.density, captionPaint)
            }
        }

        fun setCaption(value: String) {
            captionText = value
            postInvalidate()
        }

        fun stopAnim() { animator.cancel() }

        override fun onDetachedFromWindow() {
            stopAnim()
            super.onDetachedFromWindow()
        }
    }

    companion object {
        @Volatile private var activeView: View? = null
        @Volatile private var activeWindowManager: WindowManager? = null
        @Volatile var isListening: Boolean = false
            private set
        private var focusReq: AudioFocusRequest? = null
        private var focusContext: Context? = null
        private val legacyFocusListener = AudioManager.OnAudioFocusChangeListener { }

        fun setCaption(context: Context, text: String) {
            val enabled = runCatching { app.jarvis.android.data.Settings(context).overlayCaptions }.getOrDefault(true)
            (activeView as? JarvisCircularOrbView)?.setCaption(if (enabled) text else "")
        }

        fun setListening(listening: Boolean) {
            isListening = listening
            activeView?.postInvalidate()
            if (!listening) {
                focusContext?.let(::releaseAudioFocus)
            }
        }

        fun pauseBackgroundReels(context: Context) {
            focusContext = context.applicationContext
            val am = context.getSystemService(AudioManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .build()
                focusReq = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(legacyFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }

        private fun releaseAudioFocus(context: Context) {
            val am = context.getSystemService(AudioManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusReq?.let { am.abandonAudioFocusRequest(it) }
                focusReq = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(legacyFocusListener)
            }
            focusContext = null
        }

        fun showOverlay(context: Context) {
            if (Settings.canDrawOverlays(context)) ActiveIndicator(context).show()
        }

        fun hideOverlay(context: Context) {
            hideBubble(context.applicationContext)
        }

        private fun hideBubble(appContext: Context) {
            val bubble = activeView ?: return
            val wm = activeWindowManager ?: appContext.getSystemService(WindowManager::class.java)
            activeView = null
            activeWindowManager = null
            if (bubble is JarvisCircularOrbView) bubble.stopAnim()
            runCatching { wm?.removeView(bubble) }
        }
    }
}
