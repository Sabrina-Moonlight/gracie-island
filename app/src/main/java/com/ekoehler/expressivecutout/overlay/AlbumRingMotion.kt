package com.ekoehler.expressivecutout.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Time one full turn of the two strokes takes. */
private const val RING_SPIN_MS = 4500f

/** How far round each stroke reaches (a quarter turn, so the two leave a half turn of gap). */
private val RING_STROKE_SWEEP = (PI * 0.5).toFloat()

/** The stroke is a point at its tail and reaches full width this far along its length. */
private const val RING_TAIL_TAPER = 0.65f

/** The slide of a stroke towards the cover, as a share of the gap between cover and ring. */
private const val RING_DRIFT_OF_GAP = 0.4f

/** A stroke at rest reaches half a turn, so the two close the ring; a hair more hides the seam. */
private val RING_STILL_SWEEP = (PI + 0.01).toFloat()

/** At rest the taper is nearly gone, so the stroke is as wide along its whole length as the still ring. */
private const val RING_STILL_TAPER = 0.02f

/** Time the ring takes to settle into a pause, or to start moving again on a resume. */
private const val RING_TRANSITION_MS = 700f

private const val RING_SAMPLES = 40
private const val RING_MAX_BALLS = 3

/**
 * How far, in radians, a ball keeps from the end of a stroke (its round head, or the fine tail of the
 * next one) when it appears, so it hops out of the empty stretch of ring and never over a stroke.
 */
private const val RING_BALL_CLEARANCE = 0.25f

/**
 * The balls are only drawn while the ring is this close to full motion. When a pause starts the
 * strokes grow to close the ring, so the balls have to be gone before they could reach one.
 */
private const val RING_BALL_MIN_LEVEL = 0.9f
private val TAU = (2.0 * PI).toFloat()

/**
 * The state of the album ring's motion: where the two strokes are and which little balls are in
 * the air. Kept apart from the drawing so it survives the ring leaving composition on a pause and
 * picks up where it stopped.
 */
internal class AlbumRingSim(playing: Boolean = true) {
    class Ball(var angle: Float, val durationMs: Float, val height: Float, val radius: Float) {
        var ageMs = 0f
    }

    /** Where the first stroke's tail is, in radians. The second one sits half a turn behind it. */
    var angle = 0f
        private set
    val balls = ArrayList<Ball>()
    private var nextBallInMs = 300f

    /** How far the ring is towards playing: 0 is the still ring of a pause, 1 the full motion. */
    var progress = if (playing) 1f else 0f
        private set

    /** [progress] eased, so the ring slows into a pause and speeds out of it without a corner. */
    val level: Float
        get() = progress * progress * (3f - 2f * progress)

    fun step(dtMs: Float, playing: Boolean) {
        val change = dtMs / RING_TRANSITION_MS
        progress = if (playing) min(1f, progress + change) else max(0f, progress - change)
        val turn = dtMs / RING_SPIN_MS * TAU * level
        angle += turn
        if (progress <= 0f) balls.clear()
        // New balls only hop once the ring is moving at full pace again.
        if (level >= 0.95f) nextBallInMs -= dtMs
        if (nextBallInMs <= 0f) {
            // The two strokes sit half a turn apart and the balls ride the ring with them, so a ball
            // that starts in the empty stretch after one stroke stays clear of both of them.
            val sweep = RING_STILL_SWEEP + (RING_STROKE_SWEEP - RING_STILL_SWEEP) * level
            val from = sweep + RING_BALL_CLEARANCE
            val to = PI.toFloat() - RING_BALL_CLEARANCE
            if (balls.size < RING_MAX_BALLS && to > from) {
                val stretch = if (Random.nextBoolean()) 0f else PI.toFloat()
                balls += Ball(
                    angle = angle + stretch + from + Random.nextFloat() * (to - from),
                    durationMs = 750f + Random.nextFloat() * 450f,
                    height = 0.04f + Random.nextFloat() * 0.03f,
                    radius = 0.025f + Random.nextFloat() * 0.015f,
                )
            }
            nextBallInMs = 700f + Random.nextFloat() * 1600f
        }
        for (ball in balls) {
            ball.ageMs += dtMs
            // The balls ride the ring, so they leave and land on the same spot of it.
            ball.angle += turn
        }
        balls.removeAll { it.ageMs >= it.durationMs }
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
 * The ring around the album cover while the music plays: two strokes that turn together, each a
 * fine point at its tail that thickens into a round head and slides a little towards the cover,
 * with small balls now and then hopping out of the empty stretches of the ring and back into them.
 * It takes the place the still ring has in [AlbumArt], inside the same footprint, so nothing around
 * it moves.
 */
@Composable
internal fun AnimatedAlbumRing(
    sim: AlbumRingSim,
    color: Color,
    round: Boolean,
    strokeWidth: Dp,
    gap: Dp,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val tick = remember { mutableLongStateOf(0L) }
    val path = remember { Path() }
    // Runs while playing and until a pause has finished settling, then stops: a ring at rest costs
    // no frames. The last pass leaves the still ring drawn.
    LaunchedEffect(sim, playing) {
        if (!playing && sim.progress <= 0f) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (playing || sim.progress > 0f) {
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
        drawAlbumRing(sim, path, color, round, strokeWidth.toPx(), gap.toPx())
    }
}

private fun DrawScope.drawAlbumRing(
    sim: AlbumRingSim,
    path: Path,
    color: Color,
    round: Boolean,
    strokePx: Float,
    gapPx: Float,
) {
    val side = size.minDimension
    val centre = Offset(size.width / 2f, size.height / 2f)
    // The cover's own half side and corner radius, as AlbumArt lays it out inside the ring.
    val coverHalf = side / 2f - strokePx - gapPx
    val coverCorner = if (round) coverHalf else coverHalf * 0.48f
    // The ring's middle line sits this far from the cover's edge, as does the old still ring.
    val middle = gapPx + strokePx / 2f
    val level = sim.level
    val drift = gapPx * RING_DRIFT_OF_GAP * level
    val headRadius = strokePx / 2f
    val sweep = RING_STILL_SWEEP + (RING_STROKE_SWEEP - RING_STILL_SWEEP) * level
    val taper = RING_STILL_TAPER + (RING_TAIL_TAPER - RING_STILL_TAPER) * level

    fun point(theta: Float, offset: Float): Offset {
        val r = roundedSquareRadius(theta, coverHalf + offset, coverCorner + offset)
        return Offset(centre.x + cos(theta) * r, centre.y + sin(theta) * r)
    }

    if (level <= 0f) {
        // At rest: one plain ring, the same line the strokes close into, drawn in a single pass so
        // a see-through colour doesn't darken where two strokes would meet.
        path.rewind()
        val steps = RING_SAMPLES * 4
        for (i in 0..steps) {
            val p = point(TAU * i / steps, middle)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        drawPath(path, color, style = Stroke(width = strokePx))
        return
    }

    fun drawStroke(start: Float) {
        path.rewind()
        for (i in 0..RING_SAMPLES) {
            val t = i / RING_SAMPLES.toFloat()
            val width = headRadius * min(1f, t / taper).pow(0.9f)
            val p = point(start + t * sweep, middle + drift * (1f - 2f * t) + width)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        for (i in RING_SAMPLES downTo 0) {
            val t = i / RING_SAMPLES.toFloat()
            val width = headRadius * min(1f, t / taper).pow(0.9f)
            val p = point(start + t * sweep, middle + drift * (1f - 2f * t) - width)
            path.lineTo(p.x, p.y)
        }
        path.close()
        drawPath(path, color)
        drawCircle(color, headRadius, point(start + sweep, middle - drift))
    }

    drawStroke(sim.angle)
    drawStroke(sim.angle + PI.toFloat())

    for (ball in sim.balls) {
        val p = ball.ageMs / ball.durationMs
        val hop = 4f * p * (1f - p)
        val fade = min(1f, min(p / 0.12f, (1f - p) / 0.12f)).coerceAtLeast(0f)
        drawCircle(
            color = color,
            radius = side * ball.radius * (1f + 0.25f * hop),
            center = point(ball.angle, middle + ball.height * side * hop),
            alpha = fade * ((level - RING_BALL_MIN_LEVEL) / (1f - RING_BALL_MIN_LEVEL)).coerceIn(0f, 1f),
        )
    }
}
