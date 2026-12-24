package com.depthclock.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File

/**
 * One folder per design: a widget id, [DEFAULT] for new widgets, or [EDITING] for the
 * working copy. Photos stay in the app's private storage.
 */
class DesignStore(context: Context) {
    private val root = File(context.filesDir, "designs")

    fun exists(slot: String) = File(root, "$slot/$DESIGN").isFile

    fun load(slot: String): Design {
        val file = File(root, "$slot/$DESIGN")
        if (!file.isFile) return Design()
        return runCatching { fromJson(JSONObject(file.readText())) }.getOrDefault(Design())
    }

    fun save(slot: String, design: Design) {
        File(folder(slot), DESIGN).writeText(toJson(design).toString())
    }

    fun art(slot: String) = Art(read(slot, PHOTO), read(slot, SUBJECT))

    /** Stores a new photo. The old subject no longer matches it, so it is removed. */
    fun putPhoto(slot: String, photo: Bitmap) {
        File(folder(slot), SUBJECT).delete()
        File(folder(slot), PHOTO).outputStream().use {
            photo.compress(Bitmap.CompressFormat.JPEG, 94, it)
        }
    }

    fun putSubject(slot: String, subject: Bitmap) {
        File(folder(slot), SUBJECT).outputStream().use {
            subject.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** What a screenshot showed behind a see-through widget, or null if not aligned yet. */
    fun backdrop(slot: String): Art? = read(slot, BACKDROP)?.let { Art(it, read(slot, CUT_OUT)) }

    fun putBackdrop(slot: String, art: Art) {
        clearBackdrop(slot)
        val images = listOf(BACKDROP to art.photo, CUT_OUT to art.subject)
        for ((name, bitmap) in images) {
            if (bitmap == null) continue
            File(folder(slot), name).outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    fun clearBackdrop(slot: String) {
        File(root, "$slot/$BACKDROP").delete()
        File(root, "$slot/$CUT_OUT").delete()
    }

    fun copy(from: String, to: String) {
        if (from == to) return
        delete(to)
        val source = File(root, from)
        if (source.isDirectory) source.copyRecursively(File(root, to), overwrite = true)
    }

    fun delete(slot: String) {
        File(root, slot).deleteRecursively()
    }

    private fun folder(slot: String) = File(root, slot).apply { mkdirs() }

    private fun read(slot: String, name: String): Bitmap? {
        val file = File(root, "$slot/$name")
        return if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    companion object {
        const val DEFAULT = "default"
        const val EDITING = "editing"
        private const val DESIGN = "design.json"
        private const val PHOTO = "photo.jpg"
        private const val SUBJECT = "subject.png"
        private const val BACKDROP = "backdrop.png"
        private const val CUT_OUT = "cutout.png"

        fun toJson(d: Design): JSONObject = JSONObject()
            .put("font", d.font).put("weight", d.weight).put("color", d.color)
            .put("wallpaperColor", d.wallpaperColor).put("layout", d.layout.name)
            .put("size", d.size.toDouble()).put("stretch", d.stretch.toDouble())
            .put("clockX", d.clockX.toDouble()).put("clockY", d.clockY.toDouble())
            .put("showDate", d.showDate).put("depth", d.depth).put("seeThrough", d.blend)
            .put("focusX", d.focusX.toDouble()).put("focusY", d.focusY.toDouble())
            .put("zoom", d.zoom.toDouble())

        fun fromJson(json: JSONObject): Design {
            val d = Design()
            fun float(key: String, fallback: Float) =
                json.optDouble(key, fallback.toDouble()).toFloat()
            return Design(
                font = json.optString("font", d.font),
                weight = json.optInt("weight", d.weight),
                color = json.optInt("color", d.color),
                wallpaperColor = json.optBoolean("wallpaperColor", d.wallpaperColor),
                layout = ClockLayout.entries.firstOrNull { it.name == json.optString("layout") }
                    ?: d.layout,
                size = float("size", d.size),
                stretch = float("stretch", d.stretch),
                clockX = float("clockX", d.clockX),
                clockY = float("clockY", d.clockY),
                showDate = json.optBoolean("showDate", d.showDate),
                depth = json.optBoolean("depth", d.depth),
                blend = json.optBoolean("seeThrough", d.blend),
                focusX = float("focusX", d.focusX),
                focusY = float("focusY", d.focusY),
                zoom = float("zoom", d.zoom),
            )
        }
    }
}
