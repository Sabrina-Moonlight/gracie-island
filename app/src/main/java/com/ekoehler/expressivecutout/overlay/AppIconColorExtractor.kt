package com.ekoehler.expressivecutout.overlay

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.createBitmap
import java.util.Collections
import java.util.WeakHashMap

/**
 * Extracts the primary branding color from an application's default launcher icon.
 * Results are cached by package name to avoid redundant icon decoding and palette analysis.
 */
object AppIconColorExtractor {
    private val colorCache = LruCache<String, Int>(64)
    private val unavailablePackages = LruCache<String, Boolean>(64)
    /** Palettes already read, so a cover is analysed once. Weak keys let the pictures be freed. */
    private val coverPalettes: MutableMap<Bitmap, List<Color>> = Collections.synchronizedMap(WeakHashMap())
    private val packageNamePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    /**
     * Retrieves the primary color for [packageName], or null if it cannot be resolved.
     */
    fun extractAppColor(context: Context, packageName: String): Color? {
        if (!packageNamePattern.matches(packageName) || unavailablePackages.get(packageName) == true) {
            return null
        }

        val cached = colorCache.get(packageName)
        if (cached != null) {
            return Color(cached)
        }

        val drawable = getPlainAppIcon(context, packageName) ?: run {
            unavailablePackages.put(packageName, true)
            return null
        }
        val bitmap = drawableToBitmap(drawable, 48, 48)
        val extractedInt = extractColors(bitmap, MIN_SATURATION).firstOrNull() ?: run {
            unavailablePackages.put(packageName, true)
            return null
        }
        colorCache.put(packageName, extractedInt)
        return Color(extractedInt)
    }

    /**
     * The dominant colour of an album cover or photo, lifted so it stays readable as a thin ring on
     * a dark island. Null when the cover has no usable pixels.
     */
    fun extractCoverColor(cover: androidx.compose.ui.graphics.ImageBitmap): Color? =
        extractCoverPalette(cover).firstOrNull()

    /**
     * Up to four main colours of a cover or photo, strongest first. A washed-out (pastel) picture
     * gets a second, more lenient pass before it is given up as grey. Empty when unreadable.
     */
    fun extractCoverPalette(cover: androidx.compose.ui.graphics.ImageBitmap): List<Color> = runCatching {
        val source = cover.asAndroidBitmap()
        coverPalettes[source]?.let { return@runCatching it }
        // A hardware bitmap cannot be read pixel by pixel, so work on a small software copy.
        val soft: Bitmap = (
            if (source.config == Bitmap.Config.HARDWARE) {
                source.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                source
            }
            ) ?: return@runCatching emptyList<Color>()
        val small = Bitmap.createScaledBitmap(soft, 48, 48, true)
        var colors = extractColors(small, MIN_SATURATION, forCover = true)
        if (colors.singleOrNull() == NEUTRAL_COLOR) colors = extractColors(small, PASTEL_SATURATION, forCover = true)
        colors.map { Color(it) }.also { coverPalettes[source] = it }
    }.getOrDefault(emptyList())

    /**
     * Fetches the plain default launcher icon for an application, avoiding themed/dynamic icon tinting.
     */
    private fun getPlainAppIcon(context: Context, packageName: String): Drawable? = runCatching {
        val pm = context.packageManager
        val launchIntent = pm.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveActivity(launchIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                pm.resolveActivity(launchIntent, 0)
            }
            val icon = resolveInfo?.activityInfo?.loadIcon(pm)
            if (icon != null) return@runCatching icon
        }
        pm.getApplicationIcon(packageName)
    }.getOrNull()

    private fun drawableToBitmap(drawable: Drawable, width: Int, height: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            if (src.width == width && src.height == height) return src
            return Bitmap.createScaledBitmap(src, width, height, true)
        }
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        return bitmap
    }

    /**
     * The colours a person would name for a [Bitmap]: its strongest hues, strongest first. Pixels are grouped by hue
     * rather than by exact shade, so a gradient or a shaded area adds up instead of losing to a small
     * flat patch. Only the inscribed circle counts, which is what the round badge shows. A picture
     * with next to no colour (black and white logos and photos) gives a neutral light grey.
     */
    private fun extractColors(bitmap: Bitmap, minSaturation: Float, forCover: Boolean = false): List<Int> {
        // A cover is judged more by how much of it a colour fills, and may give one colour more.
        val maxColors = if (forCover) MAX_COVER_COLORS else MAX_COLORS
        val extraShare = if (forCover) MIN_COVER_EXTRA_SHARE else MIN_EXTRA_SHARE
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val weights = FloatArray(HUE_BINS)
        val reds = FloatArray(HUE_BINS)
        val greens = FloatArray(HUE_BINS)
        val blues = FloatArray(HUE_BINS)
        val hsv = FloatArray(3)
        val radius = minOf(width, height) / 2f
        var visible = 0
        var colourful = 0

        for (y in 0 until height) {
            for (x in 0 until width) {
                val dx = x + 0.5f - width / 2f
                val dy = y + 0.5f - height / 2f
                if (dx * dx + dy * dy > radius * radius) continue
                val pixel = pixels[y * width + x]
                if (AndroidColor.alpha(pixel) < 128) continue
                visible++
                AndroidColor.colorToHSV(pixel, hsv)
                if (hsv[1] < minSaturation || hsv[2] < MIN_VALUE) continue
                colourful++
                val bin = (hsv[0] / (360f / HUE_BINS)).toInt().coerceIn(0, HUE_BINS - 1)
                val weight = (if (forCover) hsv[1] else hsv[1] * hsv[1]) * hsv[2]
                weights[bin] += weight
                reds[bin] += AndroidColor.red(pixel) * weight
                greens[bin] += AndroidColor.green(pixel) * weight
                blues[bin] += AndroidColor.blue(pixel) * weight
            }
        }

        if (visible == 0) return emptyList()
        if (colourful < visible * MIN_COLOURFUL_SHARE) return listOf(NEUTRAL_COLOR)

        // A hue can straddle two bins, so each one is judged together with its two neighbours.
        fun around(bin: Int) = intArrayOf((bin + HUE_BINS - 1) % HUE_BINS, bin, (bin + 1) % HUE_BINS)
        fun weightAround(bin: Int) = around(bin).fold(0f) { sum, i -> sum + weights[i] }
        val allWeight = weights.sum()
        val taken = BooleanArray(HUE_BINS)
        val result = ArrayList<Int>(maxColors)
        while (result.size < maxColors) {
            val best = (0 until HUE_BINS).filter { !taken[it] }.maxByOrNull { weightAround(it) } ?: break
            var total = 0f
            var r = 0f
            var g = 0f
            var b = 0f
            for (i in around(best)) {
                if (taken[i]) continue
                total += weights[i]
                r += reds[i]
                g += greens[i]
                b += blues[i]
            }
            // A further colour has to hold a real share of the picture, not be a few stray pixels.
            if (total <= 0f || (result.isNotEmpty() && total < allWeight * extraShare)) break

            // Too dark a colour vanishes against the black island, so lift it to a visible level.
            AndroidColor.RGBToHSV((r / total).toInt(), (g / total).toInt(), (b / total).toInt(), hsv)
            if (hsv[2] < MIN_RESULT_VALUE) hsv[2] = MIN_RESULT_VALUE
            result += AndroidColor.HSVToColor(hsv)
            // Keep the next pick clearly apart from this one.
            for (step in -HUE_SPREAD..HUE_SPREAD) taken[(best + step + HUE_BINS) % HUE_BINS] = true
        }
        return result
    }

    private const val HUE_BINS = 36
    private const val MIN_SATURATION = 0.25f
    private const val PASTEL_SATURATION = 0.12f
    private const val MAX_COLORS = 3
    private const val MIN_EXTRA_SHARE = 0.12f
    private const val HUE_SPREAD = 3
    private const val MAX_COVER_COLORS = 4
    private const val MIN_COVER_EXTRA_SHARE = 0.08f
    private const val MIN_VALUE = 0.2f
    private const val MIN_COLOURFUL_SHARE = 0.06f
    private const val MIN_RESULT_VALUE = 0.65f
    private const val NEUTRAL_COLOR = 0xFFCCCCCC.toInt()
}
