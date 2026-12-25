package com.ekoehler.expressivecutout.overlay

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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.ekoehler.expressivecutout.service.ProgressData
import kotlin.math.cos

/** The ring's diameter, as a fraction of the collapsed pill's height. */
internal const val PROGRESS_RING_SIZE_FRACTION = 0.5f
private const val RING_STROKE_FRACTION = 0.06f

/** One stretch-and-catch-up cycle of the loading ring, and one full turn of its steady spin. */
private const val LOADING_CYCLE_MS = 1600L
private const val LOADING_TURN_MS = 2200L

/** The loading arc is never shorter than the first nor longer than both together, so it never closes. */
private const val LOADING_MIN_SWEEP = 22f
private const val LOADING_STRETCH = 250f

/**
 * The progress ring on the trailing edge of the collapsed pill. With a percentage it fills up and
 * ends in a check mark; without one it spins as a loading arc.
 */
@Composable
internal fun CollapsedProgressRing(
    progress: ProgressData,
    heightDp: Int,
    color: Color,
    trackColor: Color,
    checkColor: Color,
    modifier: Modifier = Modifier,
) {
    val ringSize = (heightDp * PROGRESS_RING_SIZE_FRACTION).dp
    val strokeWidth = (heightDp * RING_STROKE_FRACTION).dp

    if (progress.isIndeterminate) {
        LoadingRing(color, trackColor, strokeWidth.value, modifier.size(ringSize))
        return
    }

    val fraction = if (progress.max <= 0) 0f
        else (progress.current.toFloat() / progress.max).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "collapsedProgress",
    )
    val isComplete = progress.isComplete
    val fillScale by animateFloatAsState(
        targetValue = if (isComplete) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "progressCompleteFill",
    )

    Box(modifier = modifier.size(ringSize), contentAlignment = Alignment.Center) {
        if (isComplete) CompletionPulse(color, Modifier.size(ringSize))
        CircularProgressIndicator(
            progress = { animatedFraction },
            modifier = Modifier.size(ringSize),
            color = color,
            trackColor = trackColor,
            strokeWidth = strokeWidth,
            strokeCap = ProgressIndicatorDefaults.LinearStrokeCap,
        )
        if (fillScale > 0f) {
            Box(
                modifier = Modifier
                    .size(ringSize)
                    .graphicsLayer {
                        scaleX = fillScale
                        scaleY = fillScale
                    }
                    .clip(CircleShape)
                    .background(color),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = checkColor,
                    modifier = Modifier.size(ringSize * 0.65f),
                )
            }
        }
    }
}

/** The wave that radiates out of a finished ring. */
@Composable
private fun CompletionPulse(color: Color, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "completedProgressPulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = 1f + 1.2f * pulse
                scaleY = 1f + 1.2f * pulse
                alpha = 0.65f * (1f - pulse)
            }
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * The loading arc: it spins steadily while its front end runs ahead and then its back end catches up.
 * Driven by the frame clock, so it keeps moving when the phone has animations turned off.
 */
@Composable
private fun LoadingRing(color: Color, trackColor: Color, strokeDp: Float, modifier: Modifier) {
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) withFrameMillis { elapsed = it - start }
    }
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = strokeDp.dp.toPx(), cap = StrokeCap.Round)
        val inset = stroke.width / 2f
        val arcSize = Size(size.width - stroke.width, size.height - stroke.width)
        val topLeft = Offset(inset, inset)

        val cycles = elapsed / LOADING_CYCLE_MS
        val phase = (elapsed % LOADING_CYCLE_MS) / LOADING_CYCLE_MS.toFloat()
        val front = easeSine(phase * 2f)
        val back = easeSine(phase * 2f - 1f)
        val spin = (elapsed % LOADING_TURN_MS) * 360f / LOADING_TURN_MS
        val carried = (cycles * LOADING_STRETCH.toLong()) % 360L

        drawArc(trackColor, 0f, 360f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(
            color = color,
            startAngle = spin + carried + LOADING_STRETCH * back - 90f,
            sweepAngle = LOADING_MIN_SWEEP + LOADING_STRETCH * (front - back),
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = stroke,
        )
    }
}

/** A half-cosine ease from 0 to 1, clamped outside that range. */
private fun easeSine(x: Float): Float = (1f - cos(Math.PI.toFloat() * x.coerceIn(0f, 1f))) / 2f
