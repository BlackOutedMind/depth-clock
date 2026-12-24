package com.depthclock.app

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
    /** The family the "system" layouts name in XML, so measuring matches drawing. */
    private const val SYSTEM_FAMILY = "sec"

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

        val clock = measure(context, design, width, height)
        val textSize = clock.textSize
        val line = clock.line
        val advance = clock.advance
        val blockHeight = clock.blockHeight
        val centreY = clock.centreY
        val color = color(context, design)

        views.setViewVisibility(R.id.time_row, if (stacked) View.GONE else View.VISIBLE)
        for (id in intArrayOf(R.id.time_hour, R.id.time_minute)) {
            views.setViewVisibility(id, if (stacked) View.VISIBLE else View.GONE)
        }
        val lineHeight = ceil(line * textSize)
        for (id in intArrayOf(R.id.time_row, R.id.time_hour, R.id.time_minute)) {
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, textSize)
            views.setTextColor(id, color)
            // A fixed height, so tall line boxes are centred instead of squeezed.
            views.setViewLayoutHeight(id, lineHeight, TypedValue.COMPLEX_UNIT_PX)
        }
        val overlap = (advance - line) * textSize
        views.setViewLayoutMargin(
            R.id.time_minute, RemoteViews.MARGIN_TOP, overlap, TypedValue.COMPLEX_UNIT_PX,
        )

        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
        views.setCharSequence(R.id.date, "setFormat12Hour", pattern)
        views.setCharSequence(R.id.date, "setFormat24Hour", pattern)
        views.setTextViewTextSize(R.id.date, TypedValue.COMPLEX_UNIT_PX, clock.dateSize)
        views.setTextColor(R.id.date, color)
        val dateShown = if (design.showDate) View.VISIBLE else View.GONE
        views.setViewVisibility(R.id.date_group, dateShown)
        views.setViewVisibility(R.id.date_space, dateShown)
        for (id in intArrayOf(R.id.date, R.id.date_space)) {
            views.setViewLayoutHeight(id, clock.dateHeight, TypedValue.COMPLEX_UNIT_PX)
            views.setViewLayoutMargin(
                id, RemoteViews.MARGIN_BOTTOM, -clock.datePull, TypedValue.COMPLEX_UNIT_PX,
            )
        }
        views.setViewLayoutHeight(
            R.id.time_space,
            if (stacked) 2 * lineHeight + overlap else lineHeight,
            TypedValue.COMPLEX_UNIT_PX,
        )

        // Offset of the visible digits from the middle of the column.
        val dateRows = if (design.showDate) clock.dateHeight - clock.datePull else 0f
        val inkOffset = dateRows / 2 +
            (clock.ascent - clock.digitHeight / 2 - line / 2) * textSize
        val shiftX = (design.clockX - 0.5f) * width
        val shiftY = centreY - height / 2 - inkOffset * design.stretch
        for (id in intArrayOf(R.id.clock, R.id.date_group)) {
            views.setFloat(id, "setTranslationX", shiftX)
            views.setFloat(id, "setTranslationY", shiftY)
            views.setFloat(id, "setScaleY", design.stretch)
        }
        // Stretching applies to the digits, not to the date's letters.
        views.setFloat(R.id.date, "setScaleY", 1 / design.stretch)

        val transparent = design.blend && !preview
        if (transparent) views.setInt(android.R.id.background, "setBackgroundResource", 0)

        var photo: Bitmap? = null
        var subject: Bitmap? = null
        var hidden = 0f
        val source = art.photo
        if (source != null) {
            val crop = crop(design, source, widget)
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
                val clockWidth = clock.width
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

    /** Sizes of the clock. [line], [ascent], [digitHeight] and [advance] are per text size. */
    class ClockSize(
        val textSize: Float, val width: Float, val blockHeight: Float, val centreY: Float,
        val line: Float, val ascent: Float, val digitHeight: Float, val advance: Float,
        val dateSize: Float, val dateHeight: Float, val datePull: Float,
        /** Room the date needs above the digits. */
        val dateSpace: Float, val margin: Float,
    )

    fun measure(context: Context, design: Design, width: Float, height: Float): ClockSize {
        val font = ClockFonts.byKey(design.font)
        val weight = design.weight.coerceIn(0, ClockFonts.WEIGHTS.lastIndex)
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
        paint.textSize = dateSize
        val dateHeight = ceil(paint.fontMetrics.descent - paint.fontMetrics.ascent)
        // The date may move into the empty top of the digits' line box, but only half way,
        // in case the phone draws the font a little differently.
        val empty = max(0f, ascent - digitHeight)
        val kept = if (design.showDate) empty / 2 else 0f
        val dateFixed = if (design.showDate) (design.stretch + 1) * dateHeight / 2 else 0f
        val textSize = minOf(
            Geometry.fitTextSize(design.size * height / inkHeight, lineWidth, width * 0.94f),
            (height - 2 * margin - dateFixed) / ((inkHeight + kept) * design.stretch),
        )
        val datePull = empty / 2 * textSize
        val dateSpace = kept * textSize * design.stretch + dateFixed
        val blockHeight = inkHeight * textSize * design.stretch
        val highest = margin + dateSpace + blockHeight / 2
        val centreY = (design.clockY * height)
            .coerceIn(highest, max(highest, height - margin - blockHeight / 2))
        return ClockSize(
            textSize, textSize * lineWidth, blockHeight, centreY, line, ascent, digitHeight,
            advance, dateSize, dateHeight, datePull, dateSpace, margin,
        )
    }

    /**
     * Frames the photo (or, in blend mode, picks the widget's place on screen) and moves the
     * clock so the top of the foreground passes in front of it.
     */
    fun autoArrange(context: Context, design: Design, art: Art, widget: Dimensions): Design {
        val photo = art.photo ?: return design
        val subject = art.subject ?: return design
        val pixels = IntArray(subject.width * subject.height)
        subject.getPixels(pixels, 0, subject.width, 0, 0, subject.width, subject.height)
        val opaque = { x: Int, y: Int -> (pixels[y * subject.width + x] ushr 24) > 127 }
        val top = Arrange.topRow(subject.width, subject.height, opaque) ?: return design

        val start = design.copy(clockX = 0.5f, size = 0.55f, zoom = 1f, focusX = 0.5f)
        val width = widget.width.toFloat()
        val height = widget.height.toFloat()
        val clock = measure(context, start.copy(clockY = 0.5f), width, height)
        val lowestY = (clock.margin + clock.dateSpace + clock.blockHeight / 2) / height
        val placement = Arrange.place(
            top,
            cropAt = { crop(start.copy(focusY = it), photo, widget) },
            clockX = start.clockX,
            clockWidth = clock.width / width,
            clockHeight = clock.blockHeight / height,
            lowestY = lowestY,
            highestY = max(lowestY, 1 - (clock.margin + clock.blockHeight / 2) / height),
        ) { area -> Geometry.coveredFraction(area, subject.width, subject.height, opaque) }

        val arranged = start.copy(focusY = placement.position, clockY = placement.clockY)
        // White, unless the sky behind the clock is too bright for it.
        val crop = crop(arranged, photo, widget)
        var light = 0f
        var count = 0
        for (row in 0 until 8) {
            for (column in 0 until 16) {
                val x = crop.left + crop.width *
                    (arranged.clockX + ((column + 0.5f) / 16 - 0.5f) * clock.width / width)
                val y = crop.top + crop.height *
                    (arranged.clockY + ((row + 0.5f) / 8 - 0.5f) * clock.blockHeight / height)
                if (x < 0 || y < 0 || x >= photo.width || y >= photo.height) continue
                if (opaque(x.toInt(), y.toInt())) continue
                light += Color.luminance(photo.getPixel(x.toInt(), y.toInt()))
                count++
            }
        }
        val bright = count > 0 && light / count > 0.72f
        return arranged.copy(
            color = if (bright) 0xFF111111.toInt() else 0xFFFFFFFF.toInt(),
            wallpaperColor = false,
        )
    }

    /** In blend mode the photo already is the screen area behind the widget. */
    fun crop(design: Design, photo: Bitmap, widget: Dimensions): Box {
        if (design.blend) return Box(0f, 0f, photo.width.toFloat(), photo.height.toFloat())
        return Geometry.coverCrop(
            photo.width, photo.height, widget.width.toFloat() / widget.height,
            design.zoom, design.focusX, design.focusY,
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
            ?: Typeface.create(
                Typeface.create(SYSTEM_FAMILY, Typeface.NORMAL), ClockFonts.WEIGHTS[weight], false,
            )

    private fun show(views: RemoteViews, id: Int, bitmap: Bitmap?) {
        views.setViewVisibility(id, if (bitmap == null) View.GONE else View.VISIBLE)
        if (bitmap != null) views.setImageViewBitmap(id, bitmap)
    }
}
