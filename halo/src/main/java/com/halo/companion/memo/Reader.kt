package com.halo.companion.memo

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.entityextraction.Entity
import com.google.mlkit.nl.entityextraction.EntityExtraction
import com.google.mlkit.nl.entityextraction.EntityExtractionParams
import com.google.mlkit.nl.entityextraction.EntityExtractorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "Halo"

/** The ML Kit calls. Both run on the phone, and both block, so call them off the main thread. */
object Reader {
    /** Text in the picture, in the Latin alphabet. */
    fun lines(picture: Bitmap): List<Line> = runCatching {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { recognizer ->
            val text = Tasks.await(recognizer.process(InputImage.fromBitmap(picture, 0)), 60, TimeUnit.SECONDS)
            text.textBlocks.flatMap { it.lines }.map { Line(it.text, it.boundingBox?.height() ?: 0) }
        }
    }.onFailure { Log.w(TAG, "Could not read the text", it) }.getOrDefault(emptyList())

    private fun extractor() = EntityExtraction.getClient(
        EntityExtractorOptions.Builder(
            EntityExtractorOptions.fromLanguageTag(Locale.getDefault().language)
                ?: EntityExtractorOptions.ENGLISH,
        ).build(),
    )

    /** Starts the model download, so the first save does not wait for it. */
    fun prepare() {
        runCatching {
            val client = extractor()
            client.downloadModelIfNeeded().addOnCompleteListener { client.close() }
        }
    }

    /** Dates, places and phone numbers. Needs a model that is downloaded on first use. */
    fun facts(text: String): List<Fact> = runCatching {
        extractor().use {
            // Offline, save without dates rather than keep the user waiting.
            Tasks.await(it.downloadModelIfNeeded(), 8, TimeUnit.SECONDS)
            val params = EntityExtractionParams.Builder(text).build()
            Tasks.await(it.annotate(params), 30, TimeUnit.SECONDS).flatMap { annotation ->
                annotation.entities.mapNotNull { entity ->
                    val value = annotation.annotatedText
                    when (entity.type) {
                        Entity.TYPE_DATE_TIME ->
                            Fact(FactType.DATE, value, entity.asDateTimeEntity()?.timestampMillis ?: 0)
                        Entity.TYPE_ADDRESS -> Fact(FactType.ADDRESS, value)
                        Entity.TYPE_PHONE -> Fact(FactType.PHONE, value)
                        else -> null
                    }
                }
            }
        }
    }.onFailure { Log.w(TAG, "Could not look for dates and places", it) }.getOrDefault(emptyList())
}
