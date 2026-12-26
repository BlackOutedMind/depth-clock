package com.halo.companion.island

import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.DisplayCutout
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowMetrics
import kotlin.math.roundToInt

/** The user's own corrections to where the island sits, in dp. A foldable has a set for each screen. */
enum class Fit(val label: String, val range: IntRange) {
    UP_DOWN("Up or down", -12..12),
    HEIGHT("Height", -10..12),
    WIDTH("Width", -10..60);

    fun get(context: Context) = settings(context).getInt(key(context), 0)
    fun set(context: Context, value: Int) = settings(context).edit().putInt(key(context), value).apply()

    private fun key(context: Context) = if (largeScreen(context)) "${name}_LARGE" else name
    private fun settings(context: Context) = context.getSharedPreferences("island", Context.MODE_PRIVATE)
}

/** The whole screen in use now, even from an activity in split screen. */
private fun screen(context: Context): WindowMetrics =
    context.getSystemService(WindowManager::class.java).maximumWindowMetrics

/** An unfolded phone or a tablet. */
fun largeScreen(context: Context): Boolean {
    val bounds = screen(context).bounds
    return minOf(bounds.width(), bounds.height()) >= 600 * context.resources.displayMetrics.density
}

/**
 * A phone on its side, where the camera is not at the top. Measured rather than taken from the
 * configuration, which can call a nearly square unfolded screen landscape.
 */
fun onItsSide(context: Context) =
    !largeScreen(context) && screen(context).bounds.let { it.width() > it.height() }

/** Finds the camera and sizes the capsule around it. */
fun frame(context: Context): Frame {
    val density = context.resources.displayMetrics.density
    fun dp(value: Number) = (value.toFloat() * density).roundToInt()
    val metrics = screen(context)
    val width = metrics.bounds.width()
    val status = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        .takeIf { it > 0 } ?: dp(28)
    val hole = hole(metrics.windowInsets.displayCutout?.let { topCutout(it, status) }, width, status, dp(20))
    hole.offset(0, dp(Fit.UP_DOWN.get(context)))
    val height = (hole.height() + dp(10)).coerceIn(dp(28), dp(38)) + dp(Fit.HEIGHT.get(context))
    return Frame(width, hole, height, dp(Fit.WIDTH.get(context)))
}

private fun topCutout(cutout: DisplayCutout, status: Int) =
    topCutout(cutout.boundingRects, cutout.cutoutPath, status)

/**
 * The cutout in the status bar, if there is one. Its box can be far bigger than the hole, and
 * reaches the side of the screen for a camera near a corner, so the outline is used if known.
 */
fun topCutout(boxes: List<Rect>, outline: Path?, status: Int): Rect? {
    val box = boxes.firstOrNull { !it.isEmpty && it.centerY() <= status } ?: return null
    if (outline == null) return box
    val part = Path().apply { addRect(RectF(box), Path.Direction.CW) }
    if (!part.op(outline, Path.Op.INTERSECT) || part.isEmpty) return box
    val bounds = RectF().also { part.computeBounds(it, true) }
    return Rect().also { bounds.round(it) }.takeUnless { it.isEmpty } ?: box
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
