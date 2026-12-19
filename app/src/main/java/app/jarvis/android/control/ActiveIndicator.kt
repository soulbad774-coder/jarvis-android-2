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
        val width = (68 * density).toInt()
        val height = (92 * density).toInt()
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
                    if (!moved) { if (!bubble.handleTap(event.x, event.y) && !isMicMuted) triggerBackgroundListen() }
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
        private val orbBitmap = android.graphics.BitmapFactory.decodeResource(resources, app.jarvis.android.R.drawable.orb2)
        @Volatile private var captionText: String = ""
        private var muteMenuOpen = false
        private var phase = 0f
        private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 10f * resources.displayMetrics.density
            setShadowLayer(2f, 0f, 1f, Color.BLACK)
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
            setBackgroundColor(Color.TRANSPARENT)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // Transparent canvas: ONLY the supplied white arrow-face PNG is drawn.
            // No dark disc, orbital rings, border, glow, or decorative background.
            val density = resources.displayMetrics.density
            val maxW = width - 12f * density
            val maxH = height - 34f * density
            val aspect = orbBitmap.width.toFloat() / orbBitmap.height.toFloat()
            var drawW = minOf(maxW, maxH * aspect)
            var drawH = drawW / aspect
            val pulse = 1f + 0.012f * sin(Math.toRadians(phase.toDouble())).toFloat()
            drawW *= pulse
            drawH *= pulse
            val left = (width - drawW) / 2f
            val top = 2f * density + (maxH - drawH) / 2f
            val dst = RectF(left, top, left + drawW, top + drawH)
            canvas.drawBitmap(orbBitmap, null, dst, imagePaint)

            if (muteMenuOpen) {
                val d = resources.displayMetrics.density
                val cx = width - 17f * d
                val cy = height - 17f * d
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (isMicMuted) Color.rgb(190, 55, 65) else Color.rgb(18, 105, 125) }
                canvas.drawCircle(cx, cy, 11f * d, p)
                captionPaint.textSize = 12f * d
                canvas.drawText(if (isMicMuted) "×" else "●", cx, cy + 4f * d, captionPaint)
                captionPaint.textSize = 10f * d
            }
            val caption = captionText.take(72)
            if (caption.isNotBlank()) {
                val maxTextWidth = width - 8f * density
                val fitted = if (captionPaint.measureText(caption) > maxTextWidth) caption.take(34).trimEnd() + "…" else caption
                canvas.drawText(fitted, width / 2f, height - 5f * density, captionPaint)
            }
        }

        fun handleTap(x: Float, y: Float): Boolean {
            val d = resources.displayMetrics.density
            if (muteMenuOpen && x >= width - 31f * d && y >= height - 31f * d) {
                setMicMuted(!isMicMuted)
                if (isMicMuted) {
                    VoiceSession.get(context).stop("microphone muted")
                    LocalTurn.get(context).stop("microphone muted")
                }
                return true
            }
            muteMenuOpen = !muteMenuOpen
            invalidate()
            return false
        }

        fun setCaption(value: String) {
            captionText = value
            postInvalidate()
        }

        fun stopAnim() {
            animator.cancel()
            if (!orbBitmap.isRecycled) orbBitmap.recycle()
        }

        override fun onDetachedFromWindow() {
            stopAnim()
            super.onDetachedFromWindow()
        }
    }

    companion object {
        @Volatile private var activeView: View? = null
        @Volatile private var activeWindowManager: WindowManager? = null
        @Volatile var isMicMuted: Boolean = false
            private set
        @Volatile var isListening: Boolean = false
            private set
        private var focusReq: AudioFocusRequest? = null
        private var focusContext: Context? = null
        private val legacyFocusListener = AudioManager.OnAudioFocusChangeListener { }

        fun setCaption(context: Context, text: String) {
            val enabled = runCatching { app.jarvis.android.data.Settings(context).overlayCaptions }.getOrDefault(true)
            (activeView as? JarvisCircularOrbView)?.setCaption(if (enabled) text else "")
        }

        fun setMicMuted(muted: Boolean) { isMicMuted = muted; activeView?.postInvalidate() }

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
