package app.jarvis.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import app.jarvis.android.assistant.Phase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Violet = Color(0xFF8B7CF6)
private val Blue = Color(0xFF4F7BFF)
private val Pink = Color(0xFFE879C6)
private val Deep = Color(0xFF243B8F)

/**
 * The assistant's presence: a soft, colour-shifting shape. Standby is one still frame (no
 * battery cost); listening breathes and swells with the voice [level] (0..1), thinking adds
 * a turning arc, speaking moves the most.
 */
@Composable
fun Orb(phase: Phase, modifier: Modifier = Modifier, level: Float = 0f) {
    val accent = Accent
    val highlight = if (isSystemInDarkTheme()) 0.30f else 0.55f
    val energy by animateFloatAsState(
        when (phase) {
            Phase.Off -> 0f
            Phase.Connecting -> 0.3f
            Phase.Listening -> 0.45f
            Phase.Speaking -> 0.85f
        },
        tween(700),
        label = "energy",
    )
    val voice by animateFloatAsState(level, spring(stiffness = Spring.StiffnessLow), label = "voice")
    val t = if (phase == Phase.Off) {
        0f
    } else {
        rememberInfiniteTransition(label = "orb").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "t",
        ).value
    }
    val lights = remember(accent) { listOf(accent, Violet, Pink) }
    val path = remember { Path() }

    Canvas(modifier) {
        val c = center
        val base = size.minDimension / 2 * 0.56f * (1 + 0.06f * voice)
        val wobble = 0.025f + 0.05f * energy + 0.10f * voice
        val a = t * 2 * PI.toFloat()

        // Soft glow behind, brighter with the voice.
        drawCircle(
            Brush.radialGradient(listOf(accent.copy(alpha = 0.22f + 0.25f * voice + 0.1f * energy), Color.Transparent), c, base * 1.9f),
            radius = base * 1.9f,
            center = c,
        )

        // Fine blue fibers around the silhouette reproduce the soft, furry orb reference.
        for (i in 0 until 240) {
            val angle = i * 2 * PI.toFloat() / 240f
            val inner = base * (0.93f + 0.025f * sin(i * 1.7f))
            val outer = base * (1.04f + 0.045f * sin(i * 2.31f + a))
            drawLine(
                color = Color(0xFF68CFFF).copy(alpha = 0.45f + 0.25f * sin(i * 0.73f).let { kotlin.math.abs(it) }),
                start = Offset(c.x + inner * cos(angle), c.y + inner * sin(angle)),
                end = Offset(c.x + outer * cos(angle), c.y + outer * sin(angle)),
                strokeWidth = 0.8f + (i % 3) * 0.25f,
            )
        }

        // The shape: a circle bent by three slow waves.
        path.reset()
        for (i in 0..POINTS) {
            val th = i * 2 * PI.toFloat() / POINTS
            val r = base * (
                1 + wobble * (
                    0.55f * sin(3 * th + 3 * a) +
                        0.30f * sin(5 * th - 2 * a) +
                        0.15f * sin(2 * th + 5 * a)
                    )
                )
            val x = c.x + r * cos(th)
            val y = c.y + r * sin(th)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()

        // Inside the shape, three coloured lights drift round each other, like a liquid.
        clipPath(path) {
            drawCircle(Brush.radialGradient(listOf(Blue, Deep), c, base * 1.1f), radius = base * 1.2f, center = c)
            lights.forEachIndexed { i, color ->
                val angle = a * (i + 1) * if (i % 2 == 0) 1 else -1
                val spot = Offset(c.x + base * 0.45f * cos(angle + i * 2.1f), c.y + base * 0.45f * sin(angle + i * 2.1f))
                drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), spot, base * 0.95f), radius = base * 1.2f, center = c)
            }
            // A light from the top left gives it depth.
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = highlight), Color.Transparent),
                    center = Offset(c.x - base * 0.35f, c.y - base * 0.4f),
                    radius = base * 0.9f,
                ),
                radius = base * 1.3f,
                center = c,
            )
        }

        // Fixed white rounded arrow and eyes stay centered while the blue halo animates.
        val arrow = Path().apply {
            moveTo(c.x - base * 0.48f, c.y - base * 0.56f)
            cubicTo(c.x - base * 0.61f, c.y - base * 0.73f, c.x - base * 0.46f, c.y - base * 0.79f, c.x - base * 0.28f, c.y - base * 0.69f)
            lineTo(c.x + base * 0.50f, c.y - base * 0.22f)
            cubicTo(c.x + base * 0.70f, c.y - base * 0.10f, c.x + base * 0.67f, c.y + base * 0.08f, c.x + base * 0.46f, c.y + base * 0.14f)
            lineTo(c.x + base * 0.12f, c.y + base * 0.22f)
            lineTo(c.x - base * 0.08f, c.y + base * 0.62f)
            cubicTo(c.x - base * 0.19f, c.y + base * 0.83f, c.x - base * 0.39f, c.y + base * 0.76f, c.x - base * 0.43f, c.y + base * 0.55f)
            close()
        }
        drawPath(arrow, Brush.linearGradient(listOf(Color.White, Color(0xFFE8F4FF)), Offset(c.x, c.y - base), Offset(c.x, c.y + base)))
        drawCircle(Color(0xFF101827), radius = base * 0.085f, center = Offset(c.x - base * 0.17f, c.y - base * 0.14f))
        drawCircle(Color(0xFF101827), radius = base * 0.09f, center = Offset(c.x + base * 0.08f, c.y - base * 0.12f))

        // Thinking: an arc chasing round the outside.
        if (phase == Phase.Connecting) {
            val ring = base * 1.32f
            rotate(t * 360f * 8) {
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, accent, Color.Transparent), c),
                    startAngle = 0f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(c.x - ring, c.y - ring),
                    size = Size(ring * 2, ring * 2),
                    style = Stroke(width = 3 * density),
                )
            }
        }
    }
}

private const val CYCLE_MS = 12_000
private const val POINTS = 96
