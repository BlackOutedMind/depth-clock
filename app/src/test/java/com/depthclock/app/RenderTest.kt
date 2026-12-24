package com.depthclock.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Inflates the real RemoteViews the way a launcher does, and draws it to
 * app/build/screenshots so the result can be looked at without a device.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class RenderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val widget = Dimensions(1100, 600)

    @Test
    fun everyFontAndLayoutInflates() {
        for (font in ClockFonts.ALL) {
            for (weight in ClockFonts.WEIGHTS.indices) {
                for (layout in ClockLayout.entries) {
                    val design = Design(font = font.key, weight = weight, layout = layout)
                    inflate(design, art())
                }
            }
        }
    }

    @Test
    fun subjectIsDrawnOverTheClock() {
        val root = inflate(Design(), art()) as ViewGroup
        val order = (0 until root.childCount).map { root.getChildAt(it).id }
        assertEquals(
            listOf(R.id.photo, R.id.clock, R.id.subject, R.id.date_group), order,
        )
        assertEquals(View.VISIBLE, root.findViewById<ImageView>(R.id.subject).visibility)
    }

    @Test
    fun depthCanBeTurnedOff() {
        val root = inflate(Design(depth = false), art())
        assertEquals(View.GONE, root.findViewById<ImageView>(R.id.subject).visibility)
    }

    @Test
    fun blendModeHidesThePhotoButKeepsTheSubject() {
        val root = inflate(Design(blend = true), art())
        assertEquals(View.GONE, root.findViewById<ImageView>(R.id.photo).visibility)
        assertEquals(View.VISIBLE, root.findViewById<ImageView>(R.id.subject).visibility)
    }

    @Test
    fun stackedShowsHoursAboveMinutes() {
        val root = inflate(Design(layout = ClockLayout.STACKED), art())
        val hour = root.findViewById<TextClock>(R.id.time_hour)
        val minute = root.findViewById<TextClock>(R.id.time_minute)
        assertEquals(View.GONE, root.findViewById<TextClock>(R.id.time_row).visibility)
        assertTrue(hour.text.isNotEmpty() && minute.text.isNotEmpty())
        assertTrue(minute.top > hour.top)
    }

    @Test
    fun clockStaysInsideTheWidgetAtFullSize() {
        for (font in ClockFonts.ALL) {
            val root = inflate(Design(font = font.key, size = 1f), art())
            val clock = root.findViewById<TextClock>(R.id.time_row)
            assertTrue(font.key, clock.text.contains(':'))
            assertTrue(font.key, clock.width > widget.width / 4)
            assertEquals(font.key, 1, clock.lineCount)
            assertTrue(font.key, clock.width <= widget.width)
        }
    }

    @Test
    fun digitsAreNeverCutOffAtTheExtremes() {
        for (font in ClockFonts.ALL) {
            for (layout in ClockLayout.entries) {
                for (clockY in listOf(0f, 1f)) {
                    // Blend mode has no background, so only the digits leave pixels.
                    val design = Design(
                        font = font.key, layout = layout, size = 1f, stretch = 2f,
                        clockY = clockY, blend = true, depth = false, showDate = false,
                    )
                    val rows = inkRows(draw(inflate(design, art())))
                    val label = "${font.key} $layout $clockY $rows"
                    assertTrue(label, rows.first > 0 && rows.last < widget.height - 1)
                    assertTrue(label, rows.last - rows.first > widget.height / 3)
                }
            }
        }
    }

    @Test
    fun theDateStaysClearOfAStretchedClock() {
        val design = Design(font = "condensed", size = 1f, stretch = 2f, blend = true, depth = false)
        val withDate = inkRows(draw(inflate(design, art())))
        val root = inflate(design, art())
        root.findViewById<View>(R.id.clock).visibility = View.INVISIBLE
        val date = inkRows(draw(root))
        root.findViewById<View>(R.id.clock).visibility = View.VISIBLE
        root.findViewById<View>(R.id.date_group).visibility = View.INVISIBLE
        val digits = inkRows(draw(root))
        assertTrue("$date $digits $withDate", date.last < digits.first)
    }

    @Test
    fun theDateNeverTouchesTheDigits() {
        for (font in ClockFonts.ALL) {
            for (layout in ClockLayout.entries) {
                for (stretch in listOf(1f, 2f)) {
                    val design = Design(
                        font = font.key, layout = layout, stretch = stretch,
                        blend = true, depth = false,
                    )
                    val root = inflate(design, art())
                    root.findViewById<View>(R.id.clock).visibility = View.INVISIBLE
                    val date = inkRows(draw(root))
                    root.findViewById<View>(R.id.clock).visibility = View.VISIBLE
                    root.findViewById<View>(R.id.date_group).visibility = View.INVISIBLE
                    val digits = inkRows(draw(root))
                    val label = "${font.key} $layout $stretch $date $digits"
                    assertTrue(label, date.first > 0 && date.last + 4 < digits.first)
                }
            }
        }
    }

    private fun draw(view: View) =
        Bitmap.createBitmap(widget.width, widget.height, Bitmap.Config.ARGB_8888)
            .also { view.draw(Canvas(it)) }

    private fun inkRows(bitmap: Bitmap): IntRange {
        val rows = (0 until bitmap.height).filter { y ->
            (0 until bitmap.width).any { x -> (bitmap.getPixel(x, y) ushr 24) > 127 }
        }
        return rows.first()..rows.last()
    }

    @Test
    fun aCoveringSubjectIsReported() {
        // A subject always has the photo's size.
        val covered = Bitmap.createBitmap(1800, 1000, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(Color.BLACK) }
        val art = Art(art().photo, covered)
        assertTrue(ClockRenderer.render(context, Design(), art, widget).hiddenFraction > 0.9f)
    }

    @Test
    fun designSurvivesSaving() {
        val design = Design(
            font = "condensed", weight = 3, layout = ClockLayout.STACKED, stretch = 1.5f,
            blend = false, color = Color.RED,
        )
        val store = DesignStore(context)
        store.save("7", design)
        store.copy("7", "8")
        assertEquals(design, store.load("8"))
    }

    @Test
    fun screenshots() {
        val directory = File("build/screenshots").apply { mkdirs() }
        val designs = mapOf(
            "rounded" to Design(blend = false, font = "roboto", weight = 3, size = 0.75f, clockY = 0.42f),
            "tall" to Design(blend = false, font = "condensed", weight = 2, size = 0.62f, stretch = 1.4f),
            "serif-stacked" to Design(
                blend = false, font = "serif", weight = 1, layout = ClockLayout.STACKED, size = 0.9f,
                clockX = 0.32f, clockY = 0.55f,
            ),
            "modern-no-depth" to Design(blend = false, font = "roboto", size = 0.75f, depth = false),
        )
        for ((name, design) in designs) {
            val bitmap = draw(inflate(design, art()))
            File(directory, "$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    /** Attached to a window, as on a launcher: a TextClock shows nothing until it is. */
    private fun inflate(design: Design, art: Art): View {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val views = ClockRenderer.render(context, design, art, widget).views
        val view = views.apply(activity, null)
        activity.setContentView(view, ViewGroup.LayoutParams(widget.width, widget.height))
        shadowOf(Looper.getMainLooper()).idle()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(widget.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(widget.height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, widget.width, widget.height)
        return view
    }

    /** A drawn mountain scene: sky, and a peak in front as the subject. */
    private fun art(): Art {
        val width = 1800
        val height = 1000
        val peak = Path().apply {
            moveTo(300f, 1000f)
            lineTo(900f, 470f)
            lineTo(1050f, 600f)
            lineTo(1200f, 520f)
            lineTo(1700f, 1000f)
            close()
        }
        val subject = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(subject).drawPath(
            peak,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 470f, 0f, 1000f, 0xFF3B3355.toInt(), 0xFF15121F.toInt(),
                    Shader.TileMode.CLAMP,
                )
            },
        )
        val photo = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(photo)
        canvas.drawPaint(Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, 1000f, 0xFF1D3A6E.toInt(), 0xFFF2A07B.toInt(), Shader.TileMode.CLAMP,
            )
        })
        canvas.drawBitmap(subject, 0f, 0f, null)
        return Art(photo, subject)
    }
}
