package com.depthclock.app

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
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
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** A photo and, if one was found, its subject on a transparent bitmap of the same size. */
class Art(val photo: Bitmap?, val subject: Bitmap?)

data class Dimensions(val width: Int, val height: Int)

class Rendered(val views: RemoteViews, val hiddenFraction: Float)

/** Builds the widget. The editor preview uses the same code, so it matches the home screen. */
object ClockRenderer {
    private const val MAX_BITMAP_PIXELS = 1_100_000
    /** Distance between stacked lines, in digit heights. */
    private const val STACK_ADVANCE = 1.12f
    private const val EDGE = 0.04f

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

        val paint = Paint().apply {
            typeface = typeface(context, font, weight)
            fontFeatureSettings = "lnum"
            textSize = 100f
        }
        // All in units of the text size. Fonts differ a lot, so measure rather than assume.
        val digit = ('0'..'9').maxOf { paint.measureText(it.toString()) } / 100f
        val lineWidth = if (stacked) 2 * digit else 4 * digit + paint.measureText(":") / 100f
        val ascent = -paint.fontMetrics.ascent / 100f
        val line = ascent + paint.fontMetrics.descent / 100f
        val bounds = Rect().also { paint.getTextBounds("0", 0, 1, it) }
        val digitHeight = bounds.height() / 100f
        val advance = STACK_ADVANCE * digitHeight
        // What is actually visible, without the empty space fonts keep above and below.
        val inkHeight = if (stacked) digitHeight + advance else digitHeight

        val margin = EDGE * height
        val dateSize = min(height * 0.085f, width * 0.055f)
        val dateSpace = if (design.showDate) dateSize * 1.7f else 0f
        val room = height - 2 * margin - dateSpace
        val textSize = minOf(
            Geometry.fitTextSize(design.size * height / inkHeight, lineWidth, width * 0.94f),
            room / (inkHeight * design.stretch),
        )
        val blockHeight = inkHeight * textSize * design.stretch
        val centreY = (design.clockY * height).coerceIn(
            margin + dateSpace + blockHeight / 2,
            max(margin + dateSpace + blockHeight / 2, height - margin - blockHeight / 2),
        )
        val color = color(context, design)

        views.setViewVisibility(R.id.time_row, if (stacked) View.GONE else View.VISIBLE)
        for (id in intArrayOf(R.id.time_hour, R.id.time_minute)) {
            views.setViewVisibility(id, if (stacked) View.VISIBLE else View.GONE)
        }
        for (id in intArrayOf(R.id.time_row, R.id.time_hour, R.id.time_minute)) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, textSize)
            views.setTextColor(id, color)
            // A fixed height, so tall line boxes are centred instead of squeezed.
            views.setViewLayoutHeight(id, ceil(line * textSize), TypedValue.COMPLEX_UNIT_PX)
        }
        views.setViewLayoutMargin(
            R.id.time_minute, RemoteViews.MARGIN_TOP,
            (advance - line) * textSize, TypedValue.COMPLEX_UNIT_PX,
        )
        // Offset of the visible digits from the middle of their line boxes.
        val inkOffset = (ascent - digitHeight / 2 - line / 2) * textSize
        views.setFloat(R.id.clock, "setTranslationX", (design.clockX - 0.5f) * width)
        views.setFloat(
            R.id.clock, "setTranslationY", centreY - height / 2 - inkOffset * design.stretch,
        )
        views.setFloat(R.id.clock, "setScaleY", design.stretch)

        views.setViewVisibility(R.id.date_group, if (design.showDate) View.VISIBLE else View.GONE)
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
        views.setCharSequence(R.id.date, "setFormat12Hour", pattern)
        views.setCharSequence(R.id.date, "setFormat24Hour", pattern)
        views.setTextViewTextSize(R.id.date, TypedValue.COMPLEX_UNIT_PX, dateSize)
        views.setTextColor(R.id.date, color)
        val dateY = centreY - blockHeight / 2 - dateSpace / 2
        views.setFloat(R.id.date_group, "setTranslationX", (design.clockX - 0.5f) * width)
        views.setFloat(R.id.date_group, "setTranslationY", dateY - height / 2)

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
                val clockWidth = textSize * lineWidth
                val area = Box(
                    (design.clockX * width - clockWidth / 2) * toBitmap,
                    (centreY - blockHeight / 2) * toBitmap,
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
