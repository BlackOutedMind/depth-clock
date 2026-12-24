package com.depthclock.app

import kotlin.math.abs
import kotlin.math.max

/**
 * Finds everything that stands in front of the sky: towers, bridges, buildings, mountains.
 * The subject model looks for people, pets and objects, and tends to miss these.
 */
object Skyline {
    /** Largest channel difference between neighbouring sky pixels. */
    private const val STEP = 10
    /** Furthest the sky may drift from the colour along the top edge. */
    private const val DRIFT = 130
    /** Colour distance at which a cut-off pixel stops being sky, and where it is fully solid. */
    private const val SOFT = 28
    private const val SOLID = 52

    /**
     * Opacity (0..255) of the foreground for each pixel, or null if the top of the picture
     * is not sky.
     */
    fun mask(pixels: IntArray, width: Int, height: Int): ByteArray? {
        val seed = median(pixels, width)
        val sky = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        var tail = 0
        for (x in 0 until width) {
            if (distanceSquared(pixels[x], seed) <= 60 * 60) {
                sky[x] = true
                queue[tail++] = x
            }
        }
        if (tail < width / 2) return null

        // Grow downwards and sideways while the colour changes smoothly.
        var head = 0
        fun visit(from: Int, to: Int) {
            if (sky[to] || step(pixels[from], pixels[to]) > STEP) return
            if (distanceSquared(pixels[to], seed) > DRIFT * DRIFT) return
            sky[to] = true
            queue[tail++] = to
        }
        while (head < tail) {
            val at = queue[head++]
            val x = at % width
            if (x > 0) visit(at, at - 1)
            if (x < width - 1) visit(at, at + 1)
            if (at >= width) visit(at, at - width)
            if (at < pixels.size - width) visit(at, at + width)
        }
        if (tail < pixels.size * 0.12f) return null

        // Sky seen through arches and between cables is cut off from the top, so also
        // accept anything close to the sky colour of its row.
        val rowColour = IntArray(height)
        var last = seed
        var lowest = 0
        for (y in 0 until height) {
            var count = 0
            var r = 0L
            var g = 0L
            var b = 0L
            for (x in 0 until width) {
                if (!sky[y * width + x]) continue
                val c = pixels[y * width + x]
                r += (c shr 16) and 0xFF
                g += (c shr 8) and 0xFF
                b += c and 0xFF
                count++
            }
            if (count >= max(1, width / 25)) {
                last = ((r / count).toInt() shl 16) or ((g / count).toInt() shl 8) or (b / count).toInt()
                lowest = y
            }
            rowColour[y] = last
        }

        val mask = ByteArray(pixels.size)
        var solid = 0
        for (i in pixels.indices) {
            if (sky[i]) continue
            val y = i / width
            val alpha = if (y > lowest) {
                255
            } else {
                val distance = kotlin.math.sqrt(distanceSquared(pixels[i], rowColour[y]).toFloat())
                ((distance - SOFT) / (SOLID - SOFT) * 255).toInt().coerceIn(0, 255)
            }
            if (alpha > 127) solid++
            mask[i] = alpha.toByte()
        }
        return if (solid < pixels.size * 0.02f) null else mask
    }

    private fun median(pixels: IntArray, width: Int): Int {
        fun channel(shift: Int) =
            IntArray(width) { (pixels[it] shr shift) and 0xFF }.apply { sort() }[width / 2]
        return (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun step(a: Int, b: Int) = maxOf(
        abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
        abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)),
        abs((a and 0xFF) - (b and 0xFF)),
    )

    private fun distanceSquared(a: Int, b: Int): Int {
        val r = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val g = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val blue = (a and 0xFF) - (b and 0xFF)
        return r * r + g * g + blue * blue
    }
}
