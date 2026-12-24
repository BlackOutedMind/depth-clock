package com.depthclock.app

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.TimeUnit

/** Finds the subject of a photo on the phone itself. The photo is never uploaded. */
object SubjectCutter {
    /**
     * Returns the subject on a transparent bitmap of the photo's size, or null if the photo
     * has no clear subject. Blocks, so call it from a background thread.
     */
    fun cut(context: Context, photo: Bitmap): Bitmap? {
        val segmenter = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundBitmap().build(),
        )
        try {
            // The model is delivered by Google Play services and may still be on its way.
            val request = ModuleInstallRequest.newBuilder().addApi(segmenter).build()
            Tasks.await(
                ModuleInstall.getClient(context).installModules(request), 60, TimeUnit.SECONDS,
            )
            val result = Tasks.await(
                segmenter.process(InputImage.fromBitmap(photo, 0)), 60, TimeUnit.SECONDS,
            )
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
