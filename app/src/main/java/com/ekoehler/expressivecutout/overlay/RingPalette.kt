package com.ekoehler.expressivecutout.overlay

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.hypot
import android.graphics.Color as AndroidColor

/** The least share of its two colours' strength that a blend keeps, so it never turns muddy. */
private const val RING_BLEND_CHROMA = 0.85f

/** The same hue with its saturation and brightness scaled. */
private fun Color.shade(saturation: Float, value: Float): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(toArgb(), hsv)
    hsv[1] = (hsv[1] * saturation).coerceIn(0f, 1f)
    hsv[2] = (hsv[2] * value).coerceIn(0f, 1f)
    return Color(AndroidColor.HSVToColor(hsv)).copy(alpha = alpha)
}

/** The colour halfway between two, blended by eye (Oklab) and kept from fading towards grey. */
private fun between(a: Color, b: Color): Color {
    val from = a.convert(ColorSpaces.Oklab)
    val to = b.convert(ColorSpaces.Oklab)
    val mid = lerp(a, b, 0.5f).convert(ColorSpaces.Oklab)
    // In Oklab the green and blue channels hold the two colour axes; their length is the strength.
    val wanted = (hypot(from.green, from.blue) + hypot(to.green, to.blue)) / 2f * RING_BLEND_CHROMA
    val actual = hypot(mid.green, mid.blue)
    val boost = if (actual > 0.005f && actual < wanted) wanted / actual else 1f
    return Color(mid.red, mid.green * boost, mid.blue * boost, mid.alpha, ColorSpaces.Oklab)
        .convert(ColorSpaces.Srgb)
}

/**
 * The closed loop of colours for a ring: the main colours taking turns, or soft shades of the only
 * one. The first and last entries match, so the gradient has no seam.
 */
internal fun ringGradientStops(colors: List<Color>): List<Color> {
    if (colors.isEmpty()) return emptyList()
    val base = if (colors.size == 1) {
        val only = colors.first()
        val light = only.shade(saturation = 0.65f, value = 1.3f)
        val deep = only.shade(saturation = 1.15f, value = 0.75f)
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

/** A gradient running once round the centre through [stops]. */
internal fun ringBrush(stops: List<Color>): Brush =
    if (stops.size < 2) {
        Brush.linearGradient(List(2) { stops.firstOrNull() ?: Color.Transparent })
    } else {
        Brush.sweepGradient(stops)
    }
