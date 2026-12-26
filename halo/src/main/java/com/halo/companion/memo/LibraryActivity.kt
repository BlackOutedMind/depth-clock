package com.halo.companion.memo

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import android.widget.SeekBar
import android.widget.Switch
import com.halo.companion.Access
import com.halo.companion.R
import com.halo.companion.island.Demo
import com.halo.companion.island.Fit
import com.halo.companion.island.HaloService

private const val ADJUSTING = "adjusting"

/** Set-up at the top, then everything saved. */
class LibraryActivity : Activity() {
    private lateinit var setup: LinearLayout
    private lateinit var filters: LinearLayout
    private lateinit var items: LinearLayout
    private var search = ""
    private var adjusting = false
    private val handler = Handler(Looper.getMainLooper())
    private var opened = 0L
    private var shown: Any? = null
    private var category: Category? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Reader.prepare()
        adjusting = savedInstanceState?.getBoolean(ADJUSTING) == true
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
        opened = SystemClock.elapsedRealtime()
        showFilters()
        showItems()
        watch.run()
    }

    /** Unfolding the phone restarts this screen, and should not end an adjustment. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(ADJUSTING, adjusting)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(watch)
        shown = null
    }

    /** Keeps the set-up card true: a service can take a few seconds to start after it is allowed. */
    private val watch: Runnable = Runnable { checkAccess() }

    private fun checkAccess() {
        val states = Access.entries.associateWith { it.state(this) }
        val waited = SystemClock.elapsedRealtime() - opened > 4_000
        states.filterValues { it == Access.State.ON_BUT_NOT_RUNNING }.keys.forEach { it.nudge(this) }
        if (shown != states to waited) {
            shown = states to waited
            showSetup(states, waited)
        }
        if (states.values.any { it != Access.State.WORKING }) handler.postDelayed(watch, 1_500)
    }

    private fun showSetup() = showSetup(Access.entries.associateWith { it.state(this) }, waited = true)

    private fun showSetup(states: Map<Access, Access.State>, waited: Boolean) {
        setup.removeAllViews()
        if (states.values.any { it != Access.State.WORKING }) {
            val card = setup.card()
            states.forEach { (access, state) ->
                when (state) {
                    Access.State.WORKING -> card.words("✓ ${access.title}: working", 16f)
                        .setPadding(0, 0, 0, dp(12))
                    Access.State.OFF -> step(card, access, access.why, "Turn on")
                    Access.State.ON_BUT_NOT_RUNNING -> if (waited) {
                        step(
                            card, access,
                            "This is switched on, but Android has not started it. Switch it off and on again. " +
                                "If that does not help, restart the phone.",
                            "Open the switch",
                        )
                    } else {
                        step(card, access, "Starting…", null)
                    }
                }
            }
            if (Access.State.OFF in states.values) restrictedHelp(card)
        }
        val accessibility = states[Access.ACCESSIBILITY] != Access.State.OFF
        if (accessibility) islandSettings(setup.card())
    }

    private fun islandSettings(card: LinearLayout) {
        card.addView(Switch(this).apply {
            text = getString(R.string.show_island)
            textSize = 17f
            minHeight = dp(48)
            isChecked = HaloService.enabled(this@LibraryActivity)
            setOnCheckedChangeListener { _, on -> HaloService.setEnabled(this@LibraryActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val row = LinearLayout(this)
        row.addView(chip("Try a demo", on = true) { Demo.start(packageName) })
        row.addView(
            chip(if (adjusting) "Done" else "Adjust fit") {
                adjusting = !adjusting
                if (adjusting) Demo.start(packageName) else Demo.stop()
                showSetup()
            },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) },
        )
        card.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        if (adjusting) {
            val folds = packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
            card.words(
                "Halo finds the camera by itself. Use these only if it is a little off." +
                    if (folds) " Each screen keeps its own settings, so adjust it folded and unfolded." else "",
                14f, secondary = true,
            ).setPadding(0, dp(12), 0, 0)
            Fit.entries.forEach { fit ->
                card.words(fit.label, 13f, secondary = true).setPadding(0, dp(12), 0, 0)
                card.addView(SeekBar(this).apply {
                    min = fit.range.first
                    max = fit.range.last
                    progress = fit.get(this@LibraryActivity)
                    contentDescription = fit.label
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar, value: Int, byUser: Boolean) {
                            if (!byUser) return
                            fit.set(this@LibraryActivity, value)
                            HaloService.refresh()
                        }
                        override fun onStartTrackingTouch(bar: SeekBar) = Unit
                        override fun onStopTrackingTouch(bar: SeekBar) = Unit
                    })
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
        }
        if (adjusting) {
            card.button(chip("Reset to automatic") {
                Fit.entries.forEach { it.set(this, 0) }
                HaloService.refresh()
                showSetup()
            })
        }
        card.button(chip("Add the Save screen tile", run = ::addTile))
    }

    private fun step(card: LinearLayout, access: Access, why: String, button: String?) {
        card.words(access.title, 17f, bold = true)
        card.words(why, 14f, secondary = true)
        if (button != null) card.button(chip(button, on = true) { access.open(this) })
        else card.words("", 6f)
    }

    /** Android refuses both switches to apps installed from a file until this is done. */
    private fun restrictedHelp(card: LinearLayout) {
        card.words("Greyed out, or \"Restricted setting\"?", 15f, bold = true)
        card.words(
            "Android blocks these switches for apps installed from a file. To allow them:\n" +
                "1. Tap the switch once, so Android shows its refusal, and tap OK.\n" +
                "2. Come back here and tap App info.\n" +
                "3. Tap the three dots at the top right, then Allow restricted settings.\n" +
                "4. Come back and turn the switch on.\n" +
                "No three dots? Turn off Auto Blocker in Settings > Security and privacy, then do step 1 again.",
            14f, secondary = true,
        )
        card.button(chip("App info") { Access.openAppInfo(this) })
    }

    private fun LinearLayout.button(chip: View) = addView(
        chip,
        LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10); bottomMargin = dp(14) },
    )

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
