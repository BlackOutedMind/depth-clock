package com.halo.companion.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.FrameLayout
import kotlin.math.sin

/** A black rounded shape. It covers the whole window and draws, and clips to, only [bounds]. */
class Shape(context: Context) : FrameLayout(context) {
    val bounds = RectF()
    private val path = Path()
    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    init {
        setWillNotDraw(false)
    }

    fun shape(to: RectF, radius: Float) {
        bounds.set(to)
        path.rewind()
        val r = radius.coerceAtMost(minOf(to.width(), to.height()) / 2)
        path.addRoundRect(to, r, r, Path.Direction.CW)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) = canvas.drawPath(path, black)

    override fun dispatchDraw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.clipPath(path)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saved)
    }
}

/** Bouncing bars for music. Still, and dimmer, when paused. */
class Bars(context: Context, private val color: Int) : View(context) {
    var playing = false
        set(value) {
            if (field != value) invalidate()
            field = value
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = this@Bars.color }

    override fun onDraw(canvas: Canvas) {
        paint.alpha = if (playing) 255 else 130
        val slot = width / 4f
        val bar = slot * 0.6f
        val time = System.nanoTime() / 1e9
        for (i in 0..3) {
            val wave = (sin(time * SPEED[i] + i * 1.7) + 1) / 2
            val share = if (playing) 0.3 + 0.7 * wave else 0.3
            val tall = (height * share).toFloat()
            val x = slot * i + (slot - bar) / 2
            canvas.drawRoundRect(x, (height - tall) / 2, x + bar, (height + tall) / 2, bar / 2, bar / 2, paint)
        }
        // Fifteen frames a second is smooth enough here and spares the battery.
        if (playing) postInvalidateDelayed(66)
    }

    private companion object {
        val SPEED = doubleArrayOf(5.1, 7.3, 6.2, 8.4)
    }
}

/** A progress ring, or a plain dot when there is no progress to show. */
class Ring(context: Context, private val color: Int) : View(context) {
    /** From 0 to 1, or null for the dot. */
    var share: Float? = null
        set(value) {
            if (field != value) invalidate()
            field = value
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val part = share
        paint.color = color
        if (part == null) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(width / 2f, height / 2f, size * 0.22f, paint)
            return
        }
        val stroke = size * 0.16f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        val r = (size - stroke) / 2
        paint.alpha = 70
        canvas.drawCircle(width / 2f, height / 2f, r, paint)
        paint.alpha = 255
        canvas.drawArc(
            width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r,
            -90f, 360f * part.coerceIn(0f, 1f), false, paint,
        )
    }
}

/** [color] made light enough to read on black. */
fun onBlack(color: Int): Int {
    val hsv = FloatArray(3)
    Color.colorToHSV(color, hsv)
    hsv[1] = hsv[1].coerceAtMost(0.62f)
    hsv[2] = 1f
    return Color.HSVToColor(hsv)
}

/** The colour that stands out most in a picture, for tinting the controls beside it. */
fun accentOf(picture: Bitmap): Int? = runCatching {
    val small = Bitmap.createScaledBitmap(
        if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture,
        12, 12, true,
    )
    val hsv = FloatArray(3)
    (0 until 144).map { small.getPixel(it % 12, it / 12) }.maxByOrNull {
        Color.colorToHSV(it, hsv)
        hsv[1] * hsv[2]
    }?.takeIf {
        Color.colorToHSV(it, hsv)
        hsv[1] * hsv[2] > 0.15f
    }?.let(::onBlack)
}.getOrNull()
