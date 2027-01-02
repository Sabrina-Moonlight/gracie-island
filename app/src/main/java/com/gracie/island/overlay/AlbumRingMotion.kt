package com.gracie.island.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Time one full turn takes while the music plays, and while it is paused or ringing a notification. */
private const val RING_SPIN_MS = 4500f
private const val RING_IDLE_SPIN_MS = 9000f

/** Time the ring takes to slow into a pause, or to speed up again on a resume. */
private const val RING_TRANSITION_MS = 700f

/** How long a burst of speed lasts, from leaving the normal pace to settling back into it. */
private const val RING_BURST_MS = 2300f

/** The first burst comes this long after the ring starts; later ones wait a random time in the range. */
private const val RING_FIRST_BURST_MS = 2200f
private const val RING_BURST_PAUSE_MIN_MS = 4000f
private const val RING_BURST_PAUSE_RANGE_MS = 3000f

/** The top speed of a burst, as a multiple of the normal one. */
private const val RING_BURST_SPEED = 5.5f

private val TAU = (2.0 * PI).toFloat()

/**
 * One ribbon of light: three waves of different lengths (whole numbers, so it closes) mixed into a
 * shape of its own, where they start, its pace, its strength and how far it sits from the ring's
 * middle line.
 */
private class Ribbon(
    val lobes: Int,
    val ripples: Int,
    val shimmers: Int,
    val phase: Float,
    val pace: Float,
    val alpha: Float,
    val offset: Float,
)

private val RIBBONS = arrayOf(
    Ribbon(3, 5, 8, 0f, 1f, 0.95f, 0f),
    Ribbon(4, 7, 9, 1.9f, 0.72f, 0.8f, 0.012f),
    Ribbon(2, 5, 7, 3.7f, 1.25f, 0.8f, -0.012f),
    Ribbon(5, 6, 11, 5.1f, 0.86f, 0.55f, 0.022f),
    Ribbon(3, 4, 10, 2.6f, 1.13f, 0.6f, -0.02f),
)

/** How much each of a ribbon's three waves adds to its shape; together they make one. */
private const val RING_LOBE_SHARE = 0.6f
private const val RING_RIPPLE_SHARE = 0.28f
private const val RING_SHIMMER_SHARE = 0.12f

/** Every size below is a share of a unit in which the picture's half side is this much. */
private const val RING_COVER_SHARE = 0.33f
private const val RING_MIDDLE = 0.055f
private const val RING_WAVE = 0.023f
private const val RING_LINE = 0.0105f

/** Rings narrower than this draw fewer, thicker ribbons, or they turn into a smudge. */
private val RING_SMALL_SIDE = 60.dp
private val RING_LINE_MIN_WIDTH = 1.dp
private const val RING_SAMPLES = 120

/** Where each sample of a ribbon points, worked out once for every ring and frame. */
private val RING_COS = FloatArray(RING_SAMPLES) { cos(TAU * it / RING_SAMPLES) }
private val RING_SIN = FloatArray(RING_SAMPLES) { sin(TAU * it / RING_SAMPLES) }

/** 0 to 1 with a soft start and end; [x] outside that range is clamped to it. */
private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * The state of the ring's motion. Kept apart from the drawing so it survives the ring leaving
 * composition and picks up where it stopped.
 */
internal class AlbumRingSim(playing: Boolean = true) {
    /** How far the ribbons have turned, in radians; it only grows, which is clockwise on screen. */
    var angle = 0f
        private set

    /** The clock the waves sway by; half pace through a pause, and as fast as the turn in a burst. */
    var waveTime = 0f
        private set

    /** 0 while paused, 1 while playing. */
    private var progress = if (playing) 1f else 0f
    private var burstMs = -1f
    private var nextBurstInMs = RING_FIRST_BURST_MS

    fun step(dtMs: Float, playing: Boolean) {
        val change = dtMs / RING_TRANSITION_MS
        progress = if (playing) min(1f, progress + change) else max(0f, progress - change)
        val level = smooth(progress)
        if (progress <= 0f) burstMs = -1f

        if (burstMs < 0f && level >= 0.95f) {
            nextBurstInMs -= dtMs
            if (nextBurstInMs <= 0f) burstMs = 0f
        }
        var speed = 1f
        if (burstMs >= 0f) {
            burstMs += dtMs
            val p = burstMs / RING_BURST_MS
            if (p >= 1f) {
                burstMs = -1f
                nextBurstInMs = RING_BURST_PAUSE_MIN_MS + Random.nextFloat() * RING_BURST_PAUSE_RANGE_MS
            } else {
                val extra = RING_BURST_SPEED - 1f
                speed = if (p < 0.55f) {
                    1f + extra * smooth(p / 0.45f)
                } else {
                    RING_BURST_SPEED - extra * smooth((p - 0.55f) / 0.25f)
                }
            }
        }
        val idle = 1f / RING_IDLE_SPIN_MS
        angle += dtMs * TAU * (idle + (speed / RING_SPIN_MS - idle) * level)
        waveTime += dtMs / 1000f * (0.5f + (speed - 0.5f) * level)
    }
}

/**
 * The distance from the centre of a rounded square (half its side [half], corner radius [corner])
 * to its edge along the direction [theta]. With [corner] equal to [half] it is a circle. A square
 * with offset edges is another rounded square whose corner radius grew by the same amount, so the
 * ring keeps an even distance from a square cover this way.
 */
internal fun roundedSquareRadius(theta: Float, half: Float, corner: Float): Float {
    val ux = abs(cos(theta))
    val uy = abs(sin(theta))
    val flat = half / max(ux, uy)
    val inset = half - min(corner, half)
    if (flat * ux <= inset || flat * uy <= inset) return flat
    val dot = (ux + uy) * inset
    return dot + sqrt(dot * dot - 2f * inset * inset + corner * corner)
}

/**
 * The ring around the album cover: complete ribbons of light that follow the cover's shape, each
 * waved its own way, turning clockwise. While the music plays they race round every few seconds,
 * keeping their shape; on a pause they keep turning slowly. It draws inside the cover's footprint,
 * so nothing around it moves.
 */
@Composable
internal fun AnimatedAlbumRing(
    sim: AlbumRingSim,
    colors: List<Color>,
    round: Boolean,
    strokeWidth: Dp,
    gap: Dp,
    playing: Boolean,
    animate: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val tick = remember { mutableLongStateOf(0L) }
    val path = remember { Path() }
    // Built once per set of colours; each ribbon turns it by turning the canvas.
    val brush = remember(colors) { ringBrush(colors) }
    LaunchedEffect(sim, playing, animate) {
        // Still ring: no frames are asked for, it is drawn once where it is.
        if (!animate) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            sim.step(((now - last) / 1_000_000f).coerceIn(0f, 50f), playing)
            last = now
            tick.longValue = now
        }
    }
    Canvas(modifier) {
        // Read so each frame redraws the ring without recomposing anything.
        @Suppress("UNUSED_VARIABLE")
        val frame = tick.longValue
        val coverHalf = size.minDimension / 2f - strokeWidth.toPx() - gap.toPx()
        val coverCorner = if (round) coverHalf else coverHalf * 0.48f
        drawAuroraRibbons(path, brush, coverHalf, coverCorner, sim.angle, sim.waveTime)
    }
}

/** The ribbons round a picture of half side [coverHalf] and corner radius [coverCorner]. */
private fun DrawScope.drawAuroraRibbons(
    path: Path,
    brush: Brush,
    coverHalf: Float,
    coverCorner: Float,
    angle: Float,
    time: Float,
) {
    val small = size.minDimension < RING_SMALL_SIDE.toPx()
    val unit = coverHalf / RING_COVER_SHARE
    val line = max(unit * RING_LINE * if (small) 1.5f else 1f, RING_LINE_MIN_WIDTH.toPx())
    val wave = unit * RING_WAVE
    val spread = if (small) 0.35f else 0.5f
    // The finest wave would only smudge a small ring.
    val shimmerShare = if (small) 0f else RING_SHIMMER_SHARE
    val glow = 0.9f
    // On a circle the radius is the same all round, so the rounded square sums can be skipped.
    val circle = coverCorner >= coverHalf
    // Two wide faint passes under the fine line read as its glow. All ribbons share these.
    val wide = Stroke(width = line * 6.6f)
    val soft = Stroke(width = line * 2.9f)
    val fine = Stroke(width = line)
    for (k in 0 until if (small) 3 else RIBBONS.size) {
        val ribbon = RIBBONS[k]
        val turn = angle * ribbon.pace
        val away = unit * (RING_MIDDLE + ribbon.offset * spread)
        val sway = ribbon.phase + 0.6f * sin(time * 0.5f + k)
        val ripple = k * 2f - time * (0.8f + k * 0.17f)
        val shimmer = k + time * (1.1f + k * 0.13f)
        // Each ribbon swells and settles on its own.
        val swell = wave * (1f + 0.15f * sin(time * 0.7f + k * 1.7f))
        // How far this ribbon's colours have turned: it is drawn unturned, then rotated that much.
        val shift = (turn + k * 1.3f) % TAU
        path.rewind()
        for (i in 0 until RING_SAMPLES) {
            // The angle this sample will be at on screen, once rotated.
            val theta = TAU * i / RING_SAMPLES + shift
            val offset = away + swell * (
                RING_LOBE_SHARE * sin(ribbon.lobes * (theta - turn) + sway) +
                    RING_RIPPLE_SHARE * sin(ribbon.ripples * theta + ripple) +
                    shimmerShare * sin(ribbon.shimmers * theta + shimmer)
                )
            val r = if (circle) {
                coverHalf + offset
            } else {
                roundedSquareRadius(theta, coverHalf + offset, coverCorner + offset)
            }
            val x = center.x + RING_COS[i] * r
            val y = center.y + RING_SIN[i] * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val alpha = ribbon.alpha * glow
        rotate(shift * 360f / TAU) {
            drawPath(path, brush, alpha = min(1f, alpha * 0.07f), style = wide)
            drawPath(path, brush, alpha = min(1f, alpha * 0.2f), style = soft)
            drawPath(path, brush, alpha = min(1f, alpha), style = fine)
        }
    }
}

/**
 * The ring of a notification's badge: the same ribbons of light turning slowly clockwise round the
 * picture, which sits [strokeWidth] plus [gap] in from the edge. It draws behind the content and
 * only asks for frames while the badge is in composition.
 */
@Composable
internal fun Modifier.auroraRing(colors: List<Color>, strokeWidth: Dp, gap: Dp): Modifier {
    val seconds = remember { mutableFloatStateOf(0f) }
    val path = remember { Path() }
    val brush = remember(colors) { ringBrush(colors) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { seconds.floatValue = (it - start) / 1_000_000_000f }
        }
    }
    return drawBehind {
        // Read while drawing, so each frame redraws the ring without recomposing anything.
        val now = seconds.floatValue
        val half = size.minDimension / 2f - strokeWidth.toPx() - gap.toPx()
        val angle = now * TAU * 1000f / RING_IDLE_SPIN_MS
        drawAuroraRibbons(path, brush, half, half, angle, now * 0.5f)
    }
}
