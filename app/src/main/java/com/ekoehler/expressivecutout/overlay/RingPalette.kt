package com.ekoehler.expressivecutout.overlay

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.floor
import android.graphics.Color as AndroidColor

/** How far the hue moves to each side when there is only one colour to build a gradient from. */
private const val RING_HUE_SHIFT = 24f

/** Colours further apart in hue than this are blended directly, without walking the colour wheel. */
private const val RING_MAX_HUE_WALK = 120f

/** Points the gradient is sampled at, enough for the turn to look continuous. */
private const val RING_GRADIENT_STEPS = 36

/** The same colour with its hue turned and its brightness scaled. */
private fun Color.shade(hueShift: Float, saturation: Float, value: Float): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(toArgb(), hsv)
    hsv[0] = (hsv[0] + hueShift + 360f) % 360f
    hsv[1] = (hsv[1] * saturation).coerceIn(0f, 1f)
    hsv[2] = (hsv[2] * value).coerceIn(0f, 1f)
    return Color(AndroidColor.HSVToColor(hsv)).copy(alpha = alpha)
}

/** The colour halfway between two, keeping it lively when their hues are neighbours. */
private fun between(a: Color, b: Color): Color {
    val from = FloatArray(3)
    val to = FloatArray(3)
    AndroidColor.colorToHSV(a.toArgb(), from)
    AndroidColor.colorToHSV(b.toArgb(), to)
    val turn = (to[0] - from[0] + 540f) % 360f - 180f
    // A grey has no hue of its own, and far hues would pass through a colour the cover lacks.
    if (from[1] < 0.1f || to[1] < 0.1f || abs(turn) > RING_MAX_HUE_WALK) return lerp(a, b, 0.5f)
    val mid = floatArrayOf((from[0] + turn / 2f + 360f) % 360f, (from[1] + to[1]) / 2f, (from[2] + to[2]) / 2f)
    return Color(AndroidColor.HSVToColor(mid)).copy(alpha = (a.alpha + b.alpha) / 2f)
}

/**
 * The closed loop of colours for a ring: the main colours taking turns, or soft shades of the only
 * one. The first and last entries match, so the gradient has no seam.
 */
internal fun ringGradientStops(colors: List<Color>): List<Color> {
    if (colors.isEmpty()) return emptyList()
    val base = if (colors.size == 1) {
        val only = colors.first()
        val light = only.shade(RING_HUE_SHIFT, saturation = 0.7f, value = 1.3f)
        val deep = only.shade(-RING_HUE_SHIFT, saturation = 1.15f, value = 0.85f)
        listOf(only, light, only, deep)
    } else if (colors.size == 2) {
        colors + colors
    } else {
        colors
    }
    return base.indices.flatMap { i ->
        val next = base[(i + 1) % base.size]
        listOf(base[i], between(base[i], next))
    } + base.first()
}

/** A gradient running round the centre through [stops], turned by [phase] (1 is a full turn). */
internal fun ringBrush(stops: List<Color>, phase: Float = 0f): Brush {
    if (stops.size < 2) return Brush.linearGradient(List(2) { stops.firstOrNull() ?: Color.Transparent })
    val last = stops.size - 1
    val turned = List(RING_GRADIENT_STEPS + 1) { i ->
        val t = i / RING_GRADIENT_STEPS.toFloat() + phase
        val at = (t - floor(t)) * last
        val index = at.toInt().coerceIn(0, last - 1)
        lerp(stops[index], stops[index + 1], (at - index).coerceIn(0f, 1f))
    }
    return Brush.sweepGradient(turned)
}
