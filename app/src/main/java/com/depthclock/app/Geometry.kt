package com.depthclock.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height
}

/** Pure maths, kept free of Android classes so it can be tested on the JVM. */
object Geometry {
    /** The part of a source image shown when it fills an area of the given aspect (w / h). */
    fun coverCrop(
        srcWidth: Int, srcHeight: Int, aspect: Float,
        zoom: Float = 1f, focusX: Float = 0.5f, focusY: Float = 0.5f,
    ): Box {
        var width = srcWidth.toFloat()
        var height = width / aspect
        if (height > srcHeight) {
            height = srcHeight.toFloat()
            width = height * aspect
        }
        width /= max(1f, zoom)
        height /= max(1f, zoom)
        return Box(
            (srcWidth - width) * focusX.coerceIn(0f, 1f),
            (srcHeight - height) * focusY.coerceIn(0f, 1f),
            width, height,
        )
    }

    /**
     * The part of the photo that lies behind a widget when the photo is the home wallpaper.
     * [frameX] and [frameY] place the widget inside the space left free on the screen.
     */
    fun blendCrop(
        photoWidth: Int, photoHeight: Int,
        screenWidth: Int, screenHeight: Int,
        widgetWidth: Int, widgetHeight: Int,
        frameX: Float, frameY: Float, wallpaperZoom: Float,
    ): Box {
        val wallpaper = coverCrop(
            photoWidth, photoHeight, screenWidth.toFloat() / screenHeight, wallpaperZoom,
        )
        val x = frameX.coerceIn(0f, 1f) * max(0, screenWidth - widgetWidth)
        val y = frameY.coerceIn(0f, 1f) * max(0, screenHeight - widgetHeight)
        val perPixelX = wallpaper.width / screenWidth
        val perPixelY = wallpaper.height / screenHeight
        return Box(
            wallpaper.left + x * perPixelX,
            wallpaper.top + y * perPixelY,
            widgetWidth * perPixelX,
            widgetHeight * perPixelY,
        )
    }

    /** Shrinks a text size until the line fits. [widthPerPx] is the line width at size 1. */
    fun fitTextSize(wanted: Float, widthPerPx: Float, available: Float): Float =
        if (widthPerPx <= 0f) wanted else min(wanted, available / widthPerPx)

    /** Scales a size down, keeping its aspect, until it has at most [maxPixels] pixels. */
    fun limitPixels(width: Int, height: Int, maxPixels: Int): Pair<Int, Int> {
        val pixels = width.toLong() * height
        if (pixels <= maxPixels) return max(1, width) to max(1, height)
        val scale = sqrt(maxPixels.toDouble() / pixels)
        return max(1, (width * scale).toInt()) to max(1, (height * scale).toInt())
    }

    /** Fraction of [area] covered by the subject, sampled on a grid. */
    fun coveredFraction(area: Box, width: Int, height: Int, opaque: (Int, Int) -> Boolean): Float {
        val columns = 48
        val rows = 24
        var covered = 0
        for (row in 0 until rows) {
            val y = (area.top + (row + 0.5f) * area.height / rows).toInt()
            for (column in 0 until columns) {
                val x = (area.left + (column + 0.5f) * area.width / columns).toInt()
                if (x in 0 until width && y in 0 until height && opaque(x, y)) covered++
            }
        }
        return covered.toFloat() / (columns * rows)
    }

    /** A pale version of a wallpaper colour that stays readable as clock text. */
    fun lightTint(color: Int): Int {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val high = maxOf(r, g, b)
        val low = minOf(r, g, b)
        val delta = high - low
        val lightness = (high + low) / 2
        val saturation = if (delta == 0f) 0f else delta / (1 - abs(2 * lightness - 1))
        val hue = when {
            delta == 0f -> 0f
            high == r -> ((g - b) / delta).mod(6f)
            high == g -> (b - r) / delta + 2
            else -> (r - g) / delta + 4
        }
        return hsl(hue, min(saturation, 0.7f), 0.86f)
    }

    private fun hsl(hue: Float, saturation: Float, lightness: Float): Int {
        val chroma = (1 - abs(2 * lightness - 1)) * saturation
        val second = chroma * (1 - abs(hue.mod(2f) - 1))
        val (r, g, b) = when (hue.toInt()) {
            0 -> Triple(chroma, second, 0f)
            1 -> Triple(second, chroma, 0f)
            2 -> Triple(0f, chroma, second)
            3 -> Triple(0f, second, chroma)
            4 -> Triple(second, 0f, chroma)
            else -> Triple(chroma, 0f, second)
        }
        val base = lightness - chroma / 2
        fun channel(value: Float) = ((value + base) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
}
