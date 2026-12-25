package com.halo.companion.island

import android.content.Context
import android.graphics.Rect
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.roundToInt

/** The user's own corrections to where the island sits, in dp. */
enum class Fit(val label: String, val range: IntRange) {
    UP_DOWN("Up or down", -12..12),
    HEIGHT("Height", -10..12),
    WIDTH("Width", -10..60);

    fun get(context: Context) = settings(context).getInt(name, 0)
    fun set(context: Context, value: Int) = settings(context).edit().putInt(name, value).apply()

    private fun settings(context: Context) = context.getSharedPreferences("island", Context.MODE_PRIVATE)
}

/** Finds the camera and sizes the capsule around it. */
fun frame(context: Context): Frame {
    val density = context.resources.displayMetrics.density
    fun dp(value: Number) = (value.toFloat() * density).roundToInt()
    val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
    val width = metrics.bounds.width()
    val status = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        .takeIf { it > 0 } ?: dp(28)
    val hole = hole(metrics.windowInsets.displayCutout?.boundingRectTop, width, status, dp(20))
    hole.offset(0, dp(Fit.UP_DOWN.get(context)))
    val height = (hole.height() + dp(10)).coerceIn(dp(28), dp(38)) + dp(Fit.HEIGHT.get(context))
    return Frame(width, hole, height, dp(Fit.WIDTH.get(context)))
}

/**
 * The camera itself, as a square. Phones often report the cutout as a strip from the top edge of
 * the screen down to the bottom of the hole, or far wider than the hole.
 */
fun hole(cutout: Rect?, screen: Int, status: Int, usual: Int): Rect {
    if (cutout == null || cutout.isEmpty) {
        return Rect(0, 0, usual, usual).apply { offsetTo((screen - usual) / 2, (status - usual) / 2) }
    }
    val size = minOf(cutout.width(), cutout.height(), usual * 3 / 2)
    val strip = cutout.top <= 0 && cutout.height() > cutout.width()
    val middle = when {
        strip -> cutout.bottom - size / 2
        // Square from the top edge: the rest of the status bar is centred on the camera.
        cutout.top <= 0 -> maxOf(cutout.centerY(), minOf(status / 2, cutout.bottom - size / 4))
        else -> cutout.centerY()
    }
    return Rect(0, 0, size, size).apply { offsetTo(cutout.centerX() - size / 2, middle - size / 2) }
}
