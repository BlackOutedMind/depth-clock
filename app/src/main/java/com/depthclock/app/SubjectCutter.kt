package com.depthclock.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** Finds the subject of a photo on the phone itself. The photo is never uploaded. */
object SubjectCutter {
    /**
     * Returns what should pass in front of the clock, on a transparent bitmap of the photo's
     * size, or null if nothing stands out. Combines the subject model with the skyline.
     * Blocks, so call it from a background thread.
     */
    fun cut(context: Context, photo: Bitmap): Bitmap? {
        val skyline = skyline(photo)
        val subject = try {
            model(context, photo)
        } catch (error: Exception) {
            if (skyline == null) throw error
            Log.w("DepthClock", "Subject model unavailable, using the skyline", error)
            null
        }
        if (skyline == null) return subject
        if (subject != null) {
            Canvas(skyline).drawBitmap(subject, 0f, 0f, null)
        }
        return skyline
    }

    /** The parts of the photo in front of the sky, or null if the photo has no sky on top. */
    fun skyline(photo: Bitmap): Bitmap? {
        val width = photo.width
        val height = photo.height
        val pixels = IntArray(width * height)
        photo.getPixels(pixels, 0, width, 0, 0, width, height)
        val mask = Skyline.mask(pixels, width, height) ?: return null
        for (i in pixels.indices) {
            pixels[i] = (pixels[i] and 0x00FFFFFF) or ((mask[i].toInt() and 0xFF) shl 24)
        }
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        result.setPixels(pixels, 0, width, 0, 0, width, height)
        return result
    }

    private fun model(context: Context, photo: Bitmap): Bitmap? {
        val segmenter = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundBitmap().build(),
        )
        try {
            // The model is delivered by Google Play services and may still be on its way.
            val request = ModuleInstallRequest.newBuilder().addApi(segmenter).build()
            Tasks.await(
                ModuleInstall.getClient(context).installModules(request), 60, TimeUnit.SECONDS,
            )
            var attempt = 0
            var result: SubjectSegmentationResult? = null
            while (result == null) {
                try {
                    result = Tasks.await(
                        segmenter.process(InputImage.fromBitmap(photo, 0)), 60, TimeUnit.SECONDS,
                    )
                } catch (error: ExecutionException) {
                    // Right after install the download can still be running.
                    val cause = error.cause as? MlKitException
                    if (cause?.errorCode != MlKitException.UNAVAILABLE || ++attempt >= 15) {
                        throw error
                    }
                    Thread.sleep(2000)
                }
            }
            val foreground = result.foregroundBitmap ?: return null
            return if (isEmpty(foreground)) null else foreground
        } finally {
            segmenter.close()
        }
    }

    private fun isEmpty(bitmap: Bitmap): Boolean {
        val whole = Box(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        return Geometry.coveredFraction(whole, bitmap.width, bitmap.height) { x, y ->
            (bitmap.getPixel(x, y) ushr 24) > 127
        } < 0.005f
    }
}
