package app.jarvis.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import app.jarvis.android.R
import app.jarvis.android.assistant.Phase

/** Uses the exact supplied blue-furry JARVIS orb artwork; only its subtle scale is animated. */
@Composable
fun Orb(phase: Phase, modifier: Modifier = Modifier, level: Float = 0f) {
    val transition = rememberInfiniteTransition(label = "jarvis-orb")
    val pulse = transition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(tween(if (phase == Phase.Speaking) 700 else 1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "orb-pulse",
    ).value
    val energy = when (phase) {
        Phase.Off -> 1f
        Phase.Connecting -> 1.015f
        Phase.Listening -> 1.025f
        Phase.Speaking -> 1.035f + (level.coerceIn(0f, 1f) * 0.025f)
    }
    Image(
        painter = painterResource(R.drawable.orb),
        contentDescription = "J.A.R.V.I.S. blue furry orb",
        modifier = modifier.graphicsLayer {
            scaleX = pulse * energy
            scaleY = pulse * energy
        },
        contentScale = ContentScale.Fit,
    )
}
