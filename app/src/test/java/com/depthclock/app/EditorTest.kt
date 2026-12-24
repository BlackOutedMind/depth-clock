package com.depthclock.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.RemoteViews
import android.widget.Switch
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class EditorTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun setupScreenShowsThePreviewAndSavesTheWidget() {
        DesignStore(context).putPhoto(DesignStore.DEFAULT, photo())
        DesignStore(context).save(DesignStore.DEFAULT, Design(font = "nunito"))
        val intent = Intent(context, EditorActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 42)
        val activity = Robolectric.buildActivity(EditorActivity::class.java, intent).setup().get()
        idle()

        val host = activity.findViewById<FrameLayout>(R.id.preview_host)
        assertEquals(1, host.childCount)
        assertEquals(5, activity.findViewById<LinearLayout>(R.id.fonts).childCount)
        screenshot(activity, "editor")

        activity.findViewById<Switch>(R.id.show_date).isChecked = false
        activity.findViewById<RadioGroup>(R.id.layout_group).check(R.id.layout_stacked)
        activity.findViewById<LinearLayout>(R.id.fonts).getChildAt(3).performClick()
        idle()
        activity.findViewById<Button>(R.id.save).performClick()
        idle()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        val saved = DesignStore(context).load("42")
        assertEquals("oswald", saved.font)
        assertEquals(ClockLayout.STACKED, saved.layout)
        assertEquals(false, saved.showDate)
    }

    @Test
    fun leavingSetupWithoutSavingCancelsTheWidget() {
        val intent = Intent(context, EditorActivity::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 43)
        val activity = Robolectric.buildActivity(EditorActivity::class.java, intent).setup().get()
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }

    @Test
    fun lockScreenWidgetLayoutsInflate() {
        for (layout in listOf(R.layout.lock_clock_small, R.layout.lock_clock_tiny)) {
            val view = RemoteViews(context.packageName, layout).apply(context, null) as ViewGroup
            assertEquals(2, view.childCount)
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun screenshot(activity: Activity, name: String) {
        val view = activity.window.decorView
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1233, 2673)
        idle()
        view.layout(0, 0, 1233, 2673)
        val bitmap = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screenshots").mkdirs()
        File("build/screenshots/$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun photo(): Bitmap {
        val bitmap = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawPaint(Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, 1600f, Color.rgb(29, 58, 110), Color.rgb(242, 160, 123),
                Shader.TileMode.CLAMP,
            )
        })
        return bitmap
    }
}
