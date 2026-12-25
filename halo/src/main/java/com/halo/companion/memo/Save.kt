package com.halo.companion.memo

import android.content.Context
import android.graphics.Bitmap
import java.io.File

private fun insightOf(lines: List<Line>, now: Long): Pair<String, Insight> {
    val text = lines.joinToString("\n") { it.text }
    return text to understand(lines, simpleFacts(text) + Reader.facts(text), now)
}

/** Reads and files a screenshot. Blocks: call off the main thread. */
fun saveScreenshot(context: Context, picture: Bitmap, statusBar: Int): Memo {
    // The status bar's clock and icons would otherwise be read as part of the page.
    val top = statusBar.coerceIn(0, picture.height - 1)
    val body = Bitmap.createBitmap(picture, 0, top, picture.width, picture.height - top)
    return savePicture(context, body)
}

fun savePicture(context: Context, picture: Bitmap): Memo {
    val store = MemoStore(context)
    val now = System.currentTimeMillis()
    val name = "$now-${System.nanoTime()}.jpg"
    val file: File = store.pictureFile(name)
    file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    val (text, insight) = insightOf(Reader.lines(picture), now)
    return store.use { it.add(insight.toMemo(now, text, name)) }
}

fun saveText(context: Context, shared: String): Memo {
    val now = System.currentTimeMillis()
    // Shared text has no letter sizes, so its first line makes the title.
    val lines = shared.lines().mapIndexed { index, line -> Line(line, if (index == 0) 2 else 1) }
    val (text, insight) = insightOf(lines, now)
    return MemoStore(context).use { it.add(insight.toMemo(now, text, null)) }
}

private fun Insight.toMemo(now: Long, text: String, picture: String?) = Memo(
    created = now, picture = picture, text = text, title = title,
    summary = summary, category = category, facts = facts,
)
