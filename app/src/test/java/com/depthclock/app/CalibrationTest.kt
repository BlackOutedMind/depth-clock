package com.depthclock.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews
import android.widget.TextClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CalibrationTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val left = 40
    private val top = 180
    private val size = Dimensions(1000, 520)

    /** A home screen: sky, a red tower reaching up, and ground. */
    private fun screen(): Bitmap {
        val bitmap = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(180, 195, 215))
        val paint = Paint()
        paint.color = Color.rgb(130, 50, 35)
        canvas.drawRect(200f, 480f, 380f, 2000f, paint)
        paint.color = Color.rgb(50, 60, 55)
        canvas.drawRect(0f, 1700f, 1080f, 2400f, paint)
        return bitmap
    }

    private fun screenshotWithFrame(): Bitmap {
        val frame = RemoteViews(context.packageName, R.layout.calibration).apply(context, null)
        layOut(frame)
        return screen().also {
            val canvas = Canvas(it)
            canvas.translate(left.toFloat(), top.toFloat())
            frame.draw(canvas)
        }
    }

    private fun layOut(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, size.width, size.height)
    }

    @Test
    fun theFrameTellsWhereTheWidgetIs() {
        val shot = screenshotWithFrame()
        val pixels = IntArray(shot.width * shot.height)
        shot.getPixels(pixels, 0, shot.width, 0, 0, shot.width, shot.height)
        val frame = Marker.find(pixels, shot.width, shot.height)!!
        assertEquals(left, frame.left)
        assertEquals(top, frame.top)
        assertEquals(size.width, frame.width)
        assertEquals(size.height, frame.height)
    }

    @Test
    fun aScreenshotWithoutAFrameIsRefused() {
        assertNull(Calibrator.read(context, screen()))
    }

    @Test
    fun theCutOutLinesUpWithTheScreenPixelForPixel() {
        val art = Calibrator.read(context, screenshotWithFrame())!!
        assertNotNull(art.subject)
        val design = Design(blend = true, color = Color.WHITE)
        val views = ClockRenderer.render(context, design, art, size).views
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val widget = views.apply(activity, null)
        activity.setContentView(widget, ViewGroup.LayoutParams(size.width, size.height))
        shadowOf(Looper.getMainLooper()).idle()
        layOut(widget)
        val time = widget.findViewById<TextClock>(R.id.time_row)
        assertTrue(time.text.isNotEmpty())

        val original = screen()
        val result = original.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(result).apply {
            translate(left.toFloat(), top.toFloat())
            widget.draw(this)
        }
        var changed = 0
        for (y in 0 until size.height) {
            for (x in 0 until size.width) {
                val before = original.getPixel(left + x, top + y)
                val after = result.getPixel(left + x, top + y)
                if (before == after) continue
                changed++
                // Only the white text may differ: anything else is the photo out of place.
                assertTrue(
                    "($x, $y) ${Integer.toHexString(before)} ${Integer.toHexString(after)}",
                    Color.red(after) >= Color.red(before) - 2 &&
                        Color.green(after) >= Color.green(before) - 2 &&
                        Color.blue(after) >= Color.blue(before) - 2,
                )
            }
        }
        assertTrue("the clock is visible", changed > 10_000)
    }

    @Test
    fun theTowerPassesInFrontOfTheClock() {
        val art = Calibrator.read(context, screenshotWithFrame())!!
        val arranged = ClockRenderer.autoArrange(context, Design(blend = true), art, size)
        val hidden = ClockRenderer.render(context, arranged, art, size).hiddenFraction
        assertTrue("$hidden", hidden > 0.03f && hidden < 0.5f)
    }
}
