package com.depthclock.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas

/** Takes the wallpaper behind a widget out of a screenshot that shows its pink frame. */
object Calibrator {
    /**
     * Returns the screen area of the widget as the photo, and what should pass in front of
     * the clock as the subject, or null if there is no frame. Call from a background thread.
     */
    fun read(context: Context, screenshot: Bitmap): Art? {
        val width = screenshot.width
        val height = screenshot.height
        val pixels = IntArray(width * height)
        screenshot.getPixels(pixels, 0, width, 0, 0, width, height)
        val frame = Marker.find(pixels, width, height) ?: return null

        // A few extra pixels, for the soft edge of the frame itself.
        val inset = frame.line + 3
        val innerWidth = frame.width - 2 * inset
        val innerHeight = frame.height - 2 * inset
        if (innerWidth <= 0 || innerHeight <= 0) return null

        // For the preview, stretch the inner pixels over where the frame was.
        val area = IntArray(frame.width * frame.height) { i ->
            val x = (i % frame.width).coerceIn(inset, frame.width - 1 - inset)
            val y = (i / frame.width).coerceIn(inset, frame.height - 1 - inset)
            pixels[(frame.top + y) * width + frame.left + x]
        }
        val backdrop = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        backdrop.setPixels(area, 0, frame.width, 0, 0, frame.width, frame.height)

        val inner = Bitmap.createBitmap(backdrop, inset, inset, innerWidth, innerHeight)
        val found = SubjectCutter.cut(context, inner) ?: return Art(backdrop, null)
        // The ring under the frame stays clear, so the real wallpaper shows there.
        val cutOut = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        Canvas(cutOut).drawBitmap(found, inset.toFloat(), inset.toFloat(), null)
        return Art(backdrop, cutOut)
    }
}
