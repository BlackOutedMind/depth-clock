package com.depthclock.app

import android.content.Context
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.widget.TextClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeScreenFontTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun timeWidth(context: Context, layout: Int): Float {
        val view = LayoutInflater.from(context).inflate(layout, null) as View
        val paint = view.findViewById<TextClock>(R.id.time_row).paint
        paint.textSize = 200f
        return paint.measureText("12:47")
    }

    @Test
    fun designsSavedWithTheOldBundledFontsKeepASimilarOne() {
        assertEquals("condensed", ClockFonts.byKey("oswald").key)
        assertEquals("serif", ClockFonts.byKey("fraunces").key)
        assertEquals("roboto", ClockFonts.byKey("inter").key)
        assertEquals("system", ClockFonts.byKey("nunito").key)
    }

    @Test
    fun aSamsungFontIsOfferedOnlyWhereThePhoneHasIt() {
        val samsung = ClockFonts.byKey("num3l")
        assertFalse(samsung.available())
        val families = systemFamilies()
        families[samsung.family] = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        try {
            assertTrue(samsung.available())
        } finally {
            families.remove(samsung.family)
        }
        assertTrue(ClockFonts.ALL.filterNot { it.optional }.all { it.available() })
    }

    @Suppress("UNCHECKED_CAST")
    private fun systemFamilies() = Typeface::class.java.getDeclaredField("sSystemFontMap")
        .apply { isAccessible = true }
        .get(null) as MutableMap<String, Typeface>

    /**
     * A launcher inflates widgets in a restricted context, where Android will not load an
     * app's own font files. Every font offered has to look the same there as in the app.
     */
    @Test
    fun everyFontSurvivesTheHomeScreen() {
        val launcher = app.createPackageContext(app.packageName, Context.CONTEXT_RESTRICTED)
        launcher.setTheme(android.R.style.Theme_DeviceDefault)
        app.setTheme(android.R.style.Theme_DeviceDefault)
        ClockFonts.ALL.forEach { font ->
            font.layouts.forEach { layout ->
                assertEquals(font.label, timeWidth(app, layout), timeWidth(launcher, layout), 0.5f)
            }
        }
    }
}
