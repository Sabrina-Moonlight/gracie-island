package com.ekoehler.expressivecutout.overlay

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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

/** How far round each stroke reaches; the rest of each half turn is the gap the balls hop in. */
private val RING_STROKE_SWEEP = (PI * 0.62).toFloat()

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

/** The waves of light behind the strokes: how many, how finely drawn, and their size in strokes. */
private const val RING_RIBBONS = 3
private const val RING_RIBBON_SAMPLES = 90
private const val RING_RIBBON_WAVE = 0.28f
private const val RING_RIBBON_WIDTH = 0.34f
private const val RING_MAX_BALLS = 3

/**
 * How far past the geometric middle of an empty stretch a ball starts, in radians. The tail ahead
 * is too fine to see at first, so the gap the eye sees sits further round than the drawn one.
 */
private const val RING_BALL_CENTRE_LEAD = 0.18f

/** How long a burst of speed lasts, from leaving the normal pace to settling back into it. */
private const val RING_BURST_MS = 2300f

/** The first burst comes this long after the ring starts; later ones wait a random time in the range. */
private const val RING_FIRST_BURST_MS = 2200f
private const val RING_BURST_PAUSE_MIN_MS = 4000f
private const val RING_BURST_PAUSE_RANGE_MS = 3000f

/** The top speed of a burst, as a multiple of the normal one. */
private const val RING_BURST_SPEED = 5.5f

/** The longest a stroke stretches in a burst: just short of touching the tail of the other one. */
private val RING_BURST_SWEEP = (PI - 0.14).toFloat()

/** A ball fades out as the strokes stretch, and is gone once they are this much longer than usual. */
private const val RING_BALL_HIDE_STRETCH = 0.3f

/**
 * The balls are only drawn while the ring is this close to full motion. When a pause starts the
 * strokes grow to close the ring, so the balls have to be gone before they could reach one.
 */
private const val RING_BALL_MIN_LEVEL = 0.9f
/** Turns of the colours for each turn of the strokes. */
private const val RING_COLOR_DRIFT = 0.5f
private val TAU = (2.0 * PI).toFloat()

/** 0 to 1 with a soft start and end; [x] outside that range is clamped to it. */
private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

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
    /** Seconds of motion so far, which is what the waves of light move by. */
    var waveTime = 0f
        private set
    val balls = ArrayList<Ball>()
    private var nextBallInMs = 300f

    /** Which of the two empty stretches gets the next ball, so they take turns. */
    private var secondGapNext = false

    /** How long the current burst of speed has run, or negative when there is none. */
    private var burstMs = -1f
    private var nextBurstInMs = RING_FIRST_BURST_MS

    /** How far round each stroke reaches while playing; longer than usual during a burst. */
    var stretch = RING_STROKE_SWEEP
        private set

    /** How far the ring is towards playing: 0 is the still ring of a pause, 1 the full motion. */
    var progress = if (playing) 1f else 0f
        private set

    /** [progress] eased, so the ring slows into a pause and speeds out of it without a corner. */
    val level: Float
        get() = smooth(progress)

    /** How far round each stroke reaches right now, closing the ring as it settles into a pause. */
    val sweep: Float
        get() = RING_STILL_SWEEP + (stretch - RING_STILL_SWEEP) * level

    fun step(dtMs: Float, playing: Boolean) {
        val change = dtMs / RING_TRANSITION_MS
        progress = if (playing) min(1f, progress + change) else max(0f, progress - change)
        if (progress <= 0f) {
            balls.clear()
            burstMs = -1f
        }

        // A burst only starts at full pace: it speeds up while the strokes stretch, brakes back to
        // the normal speed (never below it) and then lets them shrink while they keep turning.
        if (burstMs < 0f && level >= 0.95f) {
            nextBurstInMs -= dtMs
            if (nextBurstInMs <= 0f) burstMs = 0f
        }
        var speed = 1f
        var newStretch = RING_STROKE_SWEEP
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
                val amount = if (p < 0.62f) smooth(p / 0.62f) else 1f - smooth((p - 0.62f) / 0.38f)
                newStretch = RING_STROKE_SWEEP + (RING_BURST_SWEEP - RING_STROKE_SWEEP) * amount
            }
        }
        // While a stroke shrinks its tail catches up, so its head never slows down or steps back.
        val catchUp = max(0f, stretch - newStretch) * level
        val turn = dtMs / RING_SPIN_MS * TAU * speed * level + catchUp
        stretch = newStretch
        angle += turn
        waveTime += dtMs / 1000f * level

        // New balls only hop once the ring is moving at full pace again, and wait out a burst.
        if (level >= 0.95f) nextBallInMs -= dtMs
        if (nextBallInMs <= 0f && burstMs < 0f) {
            if (balls.size < RING_MAX_BALLS) {
                // The two strokes sit half a turn apart and the balls ride the ring with them, so a
                // ball that starts in the middle of an empty stretch stays there.
                val gapStart = if (secondGapNext) PI.toFloat() else 0f
                balls += Ball(
                    angle = angle + gapStart + (sweep + PI.toFloat()) / 2f + RING_BALL_CENTRE_LEAD,
                    durationMs = 750f + Random.nextFloat() * 450f,
                    height = 0.04f + Random.nextFloat() * 0.03f,
                    radius = 0.036f + Random.nextFloat() * 0.008f,
                )
                secondGapNext = !secondGapNext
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
 * The ring around the album cover while the music plays: waves of light, and over them two strokes that turn together, each a
 * fine point at its tail that thickens into a round head and slides a little towards the cover,
 * with small balls now and then hopping out of the middle of the empty stretches of the ring and
 * back into them, one side and then the other. Every few seconds the strokes race round, stretching
 * until they almost touch, then brake to the normal speed and shrink back.
 * It takes the place the still ring has in [AlbumArt], inside the same footprint, so nothing around
 * it moves.
 */
@Composable
internal fun AnimatedAlbumRing(
    sim: AlbumRingSim,
    colors: List<Color>,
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
        // The colours drift slowly against the strokes, and hold still along with them.
        val brush = ringBrush(colors, -sim.angle / TAU * RING_COLOR_DRIFT)
        drawAlbumRing(sim, path, brush, round, strokeWidth.toPx(), gap.toPx())
    }
}

private fun DrawScope.drawAlbumRing(
    sim: AlbumRingSim,
    path: Path,
    brush: Brush,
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
    val sweep = sim.sweep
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
        drawPath(path, brush, style = Stroke(width = strokePx))
        return
    }

    // Soft ribbons of light rippling at their own pace, behind the strokes. They flatten and fade
    // as the ring settles into a pause.
    val time = sim.waveTime
    for (k in 0 until RING_RIBBONS) {
        path.rewind()
        for (i in 0 until RING_RIBBON_SAMPLES) {
            val theta = TAU * i / RING_RIBBON_SAMPLES
            val wave = sin(theta * (3 + k) + time * (2.2f - k * 1.7f)) +
                0.5f * sin(theta * 2 - time * 1.3f + k * 2)
            val p = point(theta, middle + wave * strokePx * RING_RIBBON_WAVE * level)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        val alpha = level * if (k == 0) 0.45f else 0.3f
        val width = strokePx * RING_RIBBON_WIDTH * if (k == 0) 1.4f else 1f
        // A wide faint pass under the thin one reads as a glow.
        drawPath(path, brush, alpha = alpha * 0.25f, style = Stroke(width = width * 3f))
        drawPath(path, brush, alpha = alpha, style = Stroke(width = width))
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
        drawPath(path, brush)
        drawCircle(brush, headRadius, point(start + sweep, middle - drift))
    }

    drawStroke(sim.angle)
    drawStroke(sim.angle + PI.toFloat())

    val ballShow = (1f - (sim.stretch - RING_STROKE_SWEEP) / RING_BALL_HIDE_STRETCH).coerceIn(0f, 1f)
    for (ball in sim.balls) {
        val p = ball.ageMs / ball.durationMs
        val hop = 4f * p * (1f - p)
        val fade = min(1f, min(p / 0.12f, (1f - p) / 0.12f)).coerceAtLeast(0f)
        drawCircle(
            brush = brush,
            radius = side * ball.radius * (1f + 0.25f * hop),
            center = point(ball.angle, middle + ball.height * side * hop),
            alpha = fade * ballShow * ((level - RING_BALL_MIN_LEVEL) / (1f - RING_BALL_MIN_LEVEL)).coerceIn(0f, 1f),
        )
    }
}
