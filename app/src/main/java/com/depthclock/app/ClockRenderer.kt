package com.depthclock.app

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.text.format.DateFormat
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.View
import android.widget.RemoteViews
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** A photo and, if one was found, its subject on a transparent bitmap of the same size. */
class Art(val photo: Bitmap?, val subject: Bitmap?)

data class Dimensions(val width: Int, val height: Int)

class Rendered(val views: RemoteViews, val hiddenFraction: Float)

/** Builds the widget. The editor preview uses the same code, so it matches the home screen. */
object ClockRenderer {
    private const val MAX_BITMAP_PIXELS = 1_100_000
    private const val LINE_HEIGHT = 1.17f
    private const val STACK_OVERLAP = 0.22f

    /**
     * @param widget the real widget size in pixels, which decides the photo crop
     * @param scale draw size relative to the real widget (below 1 for the editor preview)
     * @param preview keeps the photo visible in blend mode, where the real widget hides it
     */
    fun render(
        context: Context, design: Design, art: Art, widget: Dimensions,
        scale: Float = 1f, preview: Boolean = false,
    ): Rendered {
        val font = ClockFonts.byKey(design.font)
        val weight = design.weight.coerceIn(0, ClockFonts.WEIGHTS.lastIndex)
        val views = RemoteViews(context.packageName, font.layouts[weight])

        val width = widget.width * scale
        val height = widget.height * scale
        val stacked = design.layout == ClockLayout.STACKED

        val paint = Paint().apply { typeface = typeface(context, font, weight) }
        paint.textSize = 100f
        val digit = ('0'..'9').maxOf { paint.measureText(it.toString()) }
        val lineWidth = if (stacked) 2 * digit else 4 * digit + paint.measureText(":")
        val textSize = Geometry.fitTextSize(
            design.size * height / (if (stacked) 1.7f else 1f), lineWidth / 100f, width * 0.94f,
        )
        val blockHeight = design.stretch * textSize *
            (if (stacked) 2 * LINE_HEIGHT - STACK_OVERLAP else LINE_HEIGHT)
        val color = color(context, design)

        views.setViewVisibility(R.id.time_row, if (stacked) View.GONE else View.VISIBLE)
        for (id in intArrayOf(R.id.time_hour, R.id.time_minute)) {
            views.setViewVisibility(id, if (stacked) View.VISIBLE else View.GONE)
        }
        for (id in intArrayOf(R.id.time_row, R.id.time_hour, R.id.time_minute)) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, textSize)
            views.setTextColor(id, color)
        }
        views.setViewLayoutMargin(
            R.id.time_minute, RemoteViews.MARGIN_TOP,
            -STACK_OVERLAP * textSize, TypedValue.COMPLEX_UNIT_PX,
        )
        views.setFloat(R.id.clock, "setTranslationX", (design.clockX - 0.5f) * width)
        views.setFloat(R.id.clock, "setTranslationY", (design.clockY - 0.5f) * height)
        views.setFloat(R.id.clock, "setScaleY", design.stretch)

        val dateSize = min(height * 0.085f, width * 0.055f)
        views.setViewVisibility(R.id.date_group, if (design.showDate) View.VISIBLE else View.GONE)
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
        views.setCharSequence(R.id.date, "setFormat12Hour", pattern)
        views.setCharSequence(R.id.date, "setFormat24Hour", pattern)
        views.setTextViewTextSize(R.id.date, TypedValue.COMPLEX_UNIT_PX, dateSize)
        views.setTextColor(R.id.date, color)
        val dateY = (design.clockY - 0.5f) * height - blockHeight / 2 - dateSize * 0.6f
        views.setFloat(R.id.date_group, "setTranslationX", (design.clockX - 0.5f) * width)
        views.setFloat(R.id.date_group, "setTranslationY", max(dateY, -height / 2 + dateSize))

        val transparent = design.blend && !preview
        if (transparent) views.setInt(android.R.id.background, "setBackgroundResource", 0)

        var photo: Bitmap? = null
        var subject: Bitmap? = null
        var hidden = 0f
        val source = art.photo
        if (source != null) {
            val crop = crop(context, design, source, widget)
            val screen = screen(context)
            val (outWidth, outHeight) = Geometry.limitPixels(
                width.toInt(), height.toInt(),
                min(MAX_BITMAP_PIXELS, screen.width * screen.height * 6 / 10),
            )
            if (!transparent) photo = draw(source, crop, outWidth, outHeight)
            val cutOut = art.subject
            if (design.depth && cutOut != null) {
                val drawn = draw(cutOut, crop, outWidth, outHeight)
                subject = drawn
                val toBitmap = outWidth / width
                val clockWidth = textSize * lineWidth / 100f
                val area = Box(
                    (design.clockX * width - clockWidth / 2) * toBitmap,
                    (design.clockY * height - blockHeight / 2) * toBitmap,
                    clockWidth * toBitmap,
                    blockHeight * toBitmap,
                )
                hidden = Geometry.coveredFraction(area, outWidth, outHeight) { x, y ->
                    (drawn.getPixel(x, y) ushr 24) > 127
                }
            }
        }
        show(views, R.id.photo, photo)
        show(views, R.id.subject, subject)
        return Rendered(views, hidden)
    }

    fun crop(context: Context, design: Design, photo: Bitmap, widget: Dimensions): Box {
        if (!design.blend) {
            return Geometry.coverCrop(
                photo.width, photo.height, widget.width.toFloat() / widget.height,
                design.zoom, design.focusX, design.focusY,
            )
        }
        val screen = screen(context)
        return Geometry.blendCrop(
            photo.width, photo.height, screen.width, screen.height,
            widget.width, widget.height, design.frameX, design.frameY, design.wallpaperZoom,
        )
    }

    fun draw(source: Bitmap, crop: Box, width: Int, height: Int): Bitmap {
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val matrix = Matrix().apply {
            setRectToRect(
                RectF(crop.left, crop.top, crop.right, crop.bottom),
                RectF(0f, 0f, width.toFloat(), height.toFloat()),
                Matrix.ScaleToFit.FILL,
            )
        }
        Canvas(result).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return result
    }

    /** Portrait size of the main display. */
    fun screen(context: Context): Dimensions {
        val display = context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return Dimensions(
            min(metrics.widthPixels, metrics.heightPixels),
            max(metrics.widthPixels, metrics.heightPixels),
        )
    }

    fun color(context: Context, design: Design): Int {
        if (!design.wallpaperColor) return design.color
        // Wallpaper colours are public even though the wallpaper image is not.
        val manager = WallpaperManager.getInstance(context)
        val colors = manager.getWallpaperColors(WallpaperManager.FLAG_LOCK)
            ?: manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            ?: return design.color
        return Geometry.lightTint(colors.primaryColor.toArgb())
    }

    private fun typeface(context: Context, font: ClockFont, weight: Int): Typeface =
        font.fonts?.let { context.resources.getFont(it[weight]) }
            ?: Typeface.create(Typeface.SANS_SERIF, ClockFonts.WEIGHTS[weight], false)

    private fun show(views: RemoteViews, id: Int, bitmap: Bitmap?) {
        views.setViewVisibility(id, if (bitmap == null) View.GONE else View.VISIBLE)
        if (bitmap != null) views.setImageViewBitmap(id, bitmap)
    }
}
