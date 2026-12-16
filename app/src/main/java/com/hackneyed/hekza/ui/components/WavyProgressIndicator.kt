package com.hackneyed.hekza.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Material 3 Expressive style wavy progress indicator.
 *
 * The track is a continuously sliding sine wave while [active] is true. When
 * the download is paused the wave amplitude springs down to zero, smoothly
 * morphing into a static flat progress bar (and back again on resume).
 *
 * Material3 1.4.0 (the version resolved by the Compose BOM used here) does not
 * ship `LinearWavyProgressIndicator` yet, so this is the Canvas equivalent the
 * spec explicitly allows.
 */
@Composable
fun WavyProgressIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    amplitude: Dp = 2.5.dp,
    wavelength: Dp = 20.dp,
    strokeWidth: Dp = 3.dp,
) {
    val clamped = progress.coerceIn(0f, 1f)

    // Progress arrives in coarse database ticks (and can stall on a network
    // drop), so animate towards it instead of drawing the raw jumps.
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 450, easing = LinearEasing),
        label = "wavy-progress-value",
    )

    // 1f = full wave, 0f = flat bar. Springing this gives the morph.
    val waveAmount by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "wavy-progress-amplitude",
    )

    val phase = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            phase.animateTo(
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 900, easing = LinearEasing),
                ),
            )
        } else {
            phase.stop()
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val centerY = size.height / 2f
        val strokePx = strokeWidth.toPx()
        val amplitudePx = amplitude.toPx() * waveAmount
        val wavelengthPx = wavelength.toPx().coerceAtLeast(1f)

        // Track
        drawLine(
            color = trackColor,
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )

        if (animatedProgress <= 0f) return@Canvas

        val progressWidth = size.width * animatedProgress
        val phaseRadians = phase.value * 2f * PI.toFloat()

        // Only paint the wave inside the completed portion.
        clipRect(right = progressWidth) {
            val path = Path()
            var x = 0f
            path.moveTo(0f, centerY)
            while (x <= size.width + wavelengthPx) {
                val angle = (x / wavelengthPx) * 2f * PI.toFloat() - phaseRadians
                path.lineTo(x, centerY + sin(angle) * amplitudePx)
                x += 2f
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}
