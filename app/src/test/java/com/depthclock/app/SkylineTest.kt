package com.depthclock.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SkylineTest {
    private val width = 200
    private val height = 400

    /** A graded sky, a tower with an opening you can see sky through, and ground. */
    private fun scene(x: Int, y: Int): Int {
        val tower = x in 60..110 && y >= 100
        val opening = x in 75..95 && y in 130..180
        return when {
            y >= 300 -> rgb(50, 60, 55)
            tower && !opening -> rgb(120, 50, 35)
            else -> rgb(170 + y / 10, 180 + y / 12, 200 + y / 20)
        }
    }

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private val pixels = IntArray(width * height) { scene(it % width, it / width) }

    private fun alpha(mask: ByteArray, x: Int, y: Int) = mask[y * width + x].toInt() and 0xFF

    @Test
    fun towerAndGroundAreInFrontOfTheSky() {
        val mask = Skyline.mask(pixels, width, height)
        assertNotNull(mask)
        assertEquals(255, alpha(mask!!, 65, 110))
        assertEquals(255, alpha(mask, 100, 250))
        assertEquals(255, alpha(mask, 10, 350))
        assertEquals(0, alpha(mask, 10, 50))
        assertEquals(0, alpha(mask, 180, 290))
    }

    @Test
    fun skySeenThroughAnOpeningStaysBehind() {
        assertEquals(0, alpha(Skyline.mask(pixels, width, height)!!, 85, 155))
    }

    @Test
    fun aPictureWithoutSkyOnTopIsLeftAlone() {
        val random = Random(1)
        val noise = IntArray(width * height) {
            rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256))
        }
        assertNull(Skyline.mask(noise, width, height))
        // Plain sky with nothing in front has nothing to cut out either.
        assertNull(Skyline.mask(IntArray(width * height) { rgb(170, 180, 200) }, width, height))
    }

    @Test
    fun theClockGoesWhereTheHighestPointReachesIntoIt() {
        val mask = Skyline.mask(pixels, width, height)!!
        val opaque = { x: Int, y: Int -> alpha(mask, x, y) > 127 }
        val top = Arrange.topRow(width, height, opaque)!!
        assertEquals(100, top)

        // A wide widget showing a 200 x 110 strip of the photo at any height.
        val cropAt = { position: Float -> Box(0f, position * 290, 200f, 110f) }
        val placement = Arrange.place(top, cropAt, 0.5f, 0.9f, 0.5f, 0.45f, 0.7f) { area ->
            Geometry.coveredFraction(area, width, height, opaque)
        }
        val crop = cropAt(placement.position)
        val clockTop = crop.top + (placement.clockY - 0.25f) * crop.height
        val clockBottom = clockTop + 0.5f * crop.height
        assertTrue("$placement", top > (clockTop + clockBottom) / 2 - 2 && top < clockBottom)
    }
}
