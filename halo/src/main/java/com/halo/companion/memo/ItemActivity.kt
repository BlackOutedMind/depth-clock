package com.halo.companion.memo

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.text.format.DateUtils
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import com.halo.companion.R

/** One saved item, with what can be done with it. */
class ItemActivity : Activity() {
    private var memo: Memo? = null
    private lateinit var title: EditText
    private lateinit var note: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = MemoStore(this).use { it.get(intent.getLongExtra(ID, 0)) } ?: return finish()
        memo = item
        val page = page()
        title = EditText(this).apply {
            setText(item.title)
            textSize = 22f
            background = null
        }
        page.addView(title)
        page.words(
            "${item.category.label} · " + DateUtils.formatDateTime(
                this, item.created, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
            ),
            13f, secondary = true,
        )

        val actions = page.card()
        item.facts.forEach { fact ->
            val (label, open) = action(item, fact)
            add(actions, label, open)
        }
        if (item.text.isNotBlank()) add(actions, "Copy all text") { copy(item.text) }
        add(actions, "Share") { share(item) }

        if (item.summary.isNotBlank()) page.card().words(item.summary)

        note = EditText(this).apply {
            hint = "Add a note"
            setText(item.note)
            background = null
        }
        page.card().addView(note, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        item.picture?.let { name ->
            val file = MemoStore(this).pictureFile(name)
            val picture = ImageView(this).apply {
                adjustViewBounds = true
                setImageBitmap(BitmapFactory.decodeFile(file.path))
                contentDescription = "Saved screen"
            }
            page.card().addView(picture, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        add(page.card(), "Delete") {
            AlertDialog.Builder(this).setMessage("Delete this item?")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Delete") { _, _ ->
                    MemoStore(this).use { it.delete(item) }
                    memo = null
                    finish()
                }.show()
        }
    }

    override fun onPause() {
        super.onPause()
        val item = memo ?: return
        val edited = item.copy(title = title.text.toString().trim().ifEmpty { item.title }, note = note.text.toString())
        if (edited != item) MemoStore(this).use { it.update(edited) }
        memo = edited
    }

    private fun add(card: LinearLayout, label: String, run: () -> Unit) {
        card.addView(
            chip(label, run = run),
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) },
        )
    }

    private fun action(item: Memo, fact: Fact): Pair<String, () -> Unit> = when (fact.type) {
        FactType.DATE -> "Add to calendar: ${fact.value}" to {
            start(
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title.text.toString())
                    .putExtra(CalendarContract.Events.DESCRIPTION, item.summary)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, fact.time)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, fact.time + DateUtils.HOUR_IN_MILLIS)
                    .putExtra(
                        CalendarContract.Events.EVENT_LOCATION,
                        item.facts.firstOrNull { it.type == FactType.ADDRESS }?.value,
                    ),
            )
        }
        FactType.ADDRESS -> "Map: ${fact.value}" to {
            start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(fact.value))))
        }
        FactType.PHONE -> "Call ${fact.value}" to {
            start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", fact.value, null)))
        }
        FactType.EMAIL -> "Email ${fact.value}" to {
            start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", fact.value, null)))
        }
        FactType.LINK -> "Open ${fact.value}" to {
            val url = if ("://" in fact.value) fact.value else "https://${fact.value}"
            start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun start(intent: Intent) {
        runCatching { startActivity(intent) }
            .onFailure { Toast.makeText(this, "No app can open that", Toast.LENGTH_SHORT).show() }
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Halo", text))
    }

    private fun share(item: Memo) {
        val body = listOf(title.text.toString(), note.text.toString(), item.text)
            .filter { it.isNotBlank() }.joinToString("\n\n")
        start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null))
    }

    companion object {
        private const val ID = "id"

        fun intent(context: Context, id: Long): Intent =
            Intent(context, ItemActivity::class.java).putExtra(ID, id)
    }
}
