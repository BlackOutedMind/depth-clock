package com.depthclock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    @Test
    fun coverCropKeepsTheAspectAndStaysInside() {
        for (focus in listOf(0f, 0.5f, 1f)) {
            val crop = Geometry.coverCrop(3000, 4000, 2f, 1.5f, focus, focus)
            assertEquals(2f, crop.width / crop.height, 0.001f)
            assertTrue(crop.left >= 0 && crop.top >= 0)
            assertTrue(crop.right <= 3000.01f && crop.bottom <= 4000.01f)
        }
    }

    @Test
    fun blendCropMatchesTheWallpaperUnderTheWidget() {
        // Photo at exactly twice the screen size: one screen pixel is two photo pixels.
        val crop = Geometry.blendCrop(2160, 4680, 1080, 2340, 1000, 500, 0.5f, 0.25f, 1f)
        assertEquals(80f, crop.left, 0.01f)
        assertEquals(920f, crop.top, 0.01f)
        assertEquals(2000f, crop.width, 0.01f)
        assertEquals(1000f, crop.height, 0.01f)
    }

    @Test
    fun textShrinksOnlyWhenTooWide() {
        assertEquals(100f, Geometry.fitTextSize(100f, 2f, 300f), 0f)
        assertEquals(150f, Geometry.fitTextSize(200f, 2f, 300f), 0f)
    }

    @Test
    fun largeBitmapsAreScaledDown() {
        val (width, height) = Geometry.limitPixels(2000, 1000, 500_000)
        assertTrue(width * height <= 500_000)
        assertEquals(2f, width.toFloat() / height, 0.01f)
    }

    @Test
    fun coveredFractionCountsTheSubject() {
        val area = Box(0f, 0f, 100f, 100f)
        assertEquals(0.5f, Geometry.coveredFraction(area, 100, 100) { _, y -> y >= 50 }, 0.01f)
        assertEquals(0f, Geometry.coveredFraction(area, 100, 100) { _, _ -> false }, 0f)
    }

    @Test
    fun wallpaperTintIsPaleAndKeepsTheHue() {
        val tint = Geometry.lightTint(0xFF203080.toInt())
        val red = (tint shr 16) and 0xFF
        val blue = tint and 0xFF
        assertTrue(blue > red)
        assertTrue(red > 180)
    }
}
