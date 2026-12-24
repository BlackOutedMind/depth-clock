package com.depthclock.app

/**
 * Finds the pink frame a widget shows while it waits to be aligned. A screenshot with the
 * frame tells exactly where the widget is, which Android does not let an app ask.
 */
object Marker {
    data class Frame(val left: Int, val top: Int, val width: Int, val height: Int, val line: Int)

    /** Tolerant of the colour shifts of a JPEG screenshot. */
    fun isMarker(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return r >= 190 && g <= 80 && b >= 190
    }

    fun find(pixels: IntArray, width: Int, height: Int): Frame? {
        val inRow = IntArray(height) { y ->
            var count = 0
            for (x in 0 until width) if (isMarker(pixels[y * width + x])) count++
            count
        }
        val long = width / 4
        val top = inRow.indexOfFirst { it >= long }
        val bottom = inRow.indexOfLast { it >= long }
        if (top < 0 || bottom - top < height * 0.03f) return null

        val tall = (bottom - top + 1) / 4
        fun isEdge(x: Int) = (top..bottom).count { isMarker(pixels[it * width + x]) } >= tall
        val left = (0 until width).firstOrNull(::isEdge) ?: return null
        val right = (width - 1 downTo 0).firstOrNull(::isEdge) ?: return null
        if (right - left < long) return null

        var line = 1
        while (top + line < bottom && inRow[top + line] >= long) line++
        return Frame(left, top, right - left + 1, bottom - top + 1, line)
    }
}
