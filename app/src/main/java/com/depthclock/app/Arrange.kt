package com.depthclock.app

import kotlin.math.abs

/**
 * Puts the clock where the highest part of the foreground reaches into its lower half.
 * Pure maths: the caller says how the photo is cropped and what is opaque.
 */
object Arrange {
    /** [position] is the vertical crop setting; [clockY] is the clock's place in the widget. */
    data class Placement(val position: Float, val clockY: Float)

    /** First row in which at least 2% of the pixels are foreground. */
    fun topRow(width: Int, height: Int, opaque: (Int, Int) -> Boolean): Int? =
        (0 until height).firstOrNull { y ->
            var count = 0
            for (x in 0 until width step 2) if (opaque(x, y)) count++
            count * 2 >= width * 0.02f
        }

    /**
     * @param top photo row where the foreground starts
     * @param cropAt photo area behind the widget for a position between 0 and 1; only the
     *   area's top may depend on the position, and linearly
     * @param clockWidth clock size as a fraction of the widget, as is [clockHeight]
     * @param covered fraction of a photo area hidden by the foreground
     */
    fun place(
        top: Int,
        cropAt: (Float) -> Box,
        clockX: Float, clockWidth: Float, clockHeight: Float,
        lowestY: Float, highestY: Float,
        minPosition: Float = 0f,
        covered: (Box) -> Float,
    ): Placement {
        val first = cropAt(0f)
        val travel = cropAt(1f).top - first.top
        var best = Placement(0.5f, (lowestY + highestY) / 2)
        var bestScore = Float.MAX_VALUE
        // Where inside the clock the foreground should start: half way down or lower.
        for (step in 0..9) {
            val inside = 0.5f + step * 0.05f
            for (wish in floatArrayOf(0.5f, 0.55f, 0.6f, 0.45f)) {
                val wanted = wish.coerceIn(lowestY, highestY)
                val u = wanted + (inside - 0.5f) * clockHeight
                val position = if (travel == 0f) 0f else
                    ((top - u * first.height - first.top) / travel).coerceIn(minPosition, 1f)
                val crop = cropAt(position)
                // If the crop could not move far enough, move the clock instead.
                val clockY = ((top - crop.top) / crop.height - (inside - 0.5f) * clockHeight)
                    .coerceIn(lowestY, highestY)
                fun hidden(from: Float, part: Float) = covered(
                    Box(
                        crop.left + (clockX - clockWidth / 2) * crop.width,
                        crop.top + (clockY - clockHeight / 2 + from * clockHeight) * crop.height,
                        clockWidth * crop.width,
                        part * clockHeight * crop.height,
                    ),
                )
                val upper = hidden(0f, 0.5f)
                val lower = hidden(0.5f, 0.5f)
                // Some overlap makes the depth visible; too much makes the time unreadable.
                val score = abs((upper + lower) / 2 - 0.16f) + upper +
                    (if (lower < 0.04f) 1f else 0f) + 0.3f * abs(clockY - 0.52f)
                if (score < bestScore) {
                    bestScore = score
                    best = Placement(position, clockY)
                }
            }
        }
        return best
    }
}
