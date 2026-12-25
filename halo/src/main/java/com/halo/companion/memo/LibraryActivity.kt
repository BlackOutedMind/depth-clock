package com.halo.companion.memo

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import com.halo.companion.R
import com.halo.companion.island.FeedService
import com.halo.companion.island.HaloService

/** Set-up at the top, then everything saved. */
class LibraryActivity : Activity() {
    private lateinit var setup: LinearLayout
    private lateinit var filters: LinearLayout
    private lateinit var items: LinearLayout
    private var search = ""
    private var category: Category? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reader.prepare()
        val page = page()
        page.words("Halo", 30f, bold = true)
        setup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(setup)

        val box = EditText(this).apply {
            hint = "Search what you saved"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    search = s.toString()
                    showItems()
                }
            })
        }
        page.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
        filters = LinearLayout(this)
        page.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(filters)
        })
        items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(items)
    }

    override fun onResume() {
        super.onResume()
        showSetup()
        showFilters()
        showItems()
    }

    private fun showSetup() {
        setup.removeAllViews()
        val accessibility = granted("enabled_accessibility_services", HaloService::class.java)
        val notifications = granted("enabled_notification_listeners", FeedService::class.java)
        val card = setup.card()
        step(
            card, "Accessibility service", accessibility,
            "Draws the island and takes a screenshot when you ask.",
        ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        step(
            card, "Notification access", notifications,
            "Tells the island about timers, calls, navigation, downloads and music.",
        ) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        if (!accessibility || !notifications) {
            card.words(
                "If a switch is greyed out, open App info, then the three dots, then Allow restricted settings.",
                13f, secondary = true,
            )
            card.addView(chip("App info") {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
                )
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        card.addView(Switch(this).apply {
            text = "Show the island"
            textSize = 17f
            minHeight = dp(48)
            isChecked = HaloService.enabled(this@LibraryActivity)
            setOnCheckedChangeListener { _, on -> HaloService.setEnabled(this@LibraryActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(chip("Add the Save screen tile", run = ::addTile), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    private fun step(card: LinearLayout, title: String, done: Boolean, why: String, open: () -> Unit) {
        card.words(if (done) "✓ $title" else title, 17f, bold = !done)
        if (done) return
        card.words(why, 13f, secondary = true)
        card.addView(chip("Turn on", on = true, run = open), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }

    private fun granted(setting: String, service: Class<*>): Boolean {
        val wanted = ComponentName(this, service)
        return Settings.Secure.getString(contentResolver, setting).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == wanted }
    }

    private fun addTile() {
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, CaptureTile::class.java), getString(R.string.capture_label),
            Icon.createWithResource(this, R.drawable.ic_capture), mainExecutor,
        ) {}
    }

    private fun showFilters() {
        filters.removeAllViews()
        (listOf(null) + Category.entries).forEach { choice ->
            filters.addView(
                chip(choice?.label ?: "All", on = choice == category) {
                    category = choice
                    showFilters()
                    showItems()
                },
                LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) },
            )
        }
    }

    private fun showItems() {
        items.removeAllViews()
        val saved = MemoStore(this).use { it.list(search, category) }
        if (saved.isEmpty()) {
            items.card().words(
                if (search.isBlank() && category == null) {
                    "Nothing saved yet. Use the Save screen tile, the button on an expanded island, " +
                        "or share something to Halo."
                } else {
                    "No matches."
                },
                secondary = true,
            )
        }
        saved.forEach(::row)
    }

    private fun row(memo: Memo) {
        val card = items.card()
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL
        val thumbnail = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            val file = memo.picture?.let { MemoStore(this@LibraryActivity).pictureFile(it) }
            val picture = file?.let {
                BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 8 })
            }
            setImageBitmap(picture)
            visibility = if (picture == null) View.GONE else View.VISIBLE
            background = rounded(getColor(R.color.chip), 12)
            clipToOutline = true
        }
        card.addView(thumbnail, LinearLayout.LayoutParams(dp(56), dp(72)).apply { marginEnd = dp(14) })
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.words(memo.title, 16f, bold = true).maxLines = 2
        val ago = DateUtils.getRelativeTimeSpanString(memo.created)
        words.words("${memo.category.label} · $ago", 13f, secondary = true)
        card.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        card.setOnClickListener { startActivity(ItemActivity.intent(this, memo.id)) }
    }
}
