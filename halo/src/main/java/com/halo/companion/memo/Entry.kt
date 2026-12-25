package com.halo.companion.memo

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.widget.Toast
import com.halo.companion.island.HaloService
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

private const val NEEDS_SERVICE = "Turn on Halo's accessibility service first"

/** Invisible: saves whatever is on screen underneath. For the Side button. */
class CaptureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = HaloService.instance
        if (service != null) {
            service.saveScreen()
        } else {
            Toast.makeText(this, NEEDS_SERVICE, Toast.LENGTH_LONG).show()
            startActivity(Intent(this, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}

/** The quick settings tile. */
class CaptureTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val service = HaloService.instance
        if (service != null) return service.saveScreen()
        val intent = Intent(this, LibraryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Saves a picture or a piece of text sent from another app's share sheet. */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        val picture = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf { it.scheme == "content" }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        if (intent.action != Intent.ACTION_SEND || (picture == null && text.isNullOrBlank())) {
            finish()
            return
        }
        val context = applicationContext
        Toast.makeText(context, "Saving to Halo…", Toast.LENGTH_SHORT).show()
        // The share permission lasts as long as this activity, so it stays until the save ends.
        Executors.newSingleThreadExecutor().apply {
            execute {
                val saved = runCatching {
                    if (picture != null) savePicture(context, decode(context, picture)) else saveText(context, text!!)
                }
                runOnUiThread {
                    val message = saved.fold({ "Saved: ${it.title}" }, { "Could not save that" })
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            shutdown()
        }
    }
}

/** Decodes at no more than 3200 pixels a side. */
fun decode(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = min(1f, 3200f / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize(
            (info.size.width * scale).roundToInt().coerceAtLeast(1),
            (info.size.height * scale).roundToInt().coerceAtLeast(1),
        )
    }
