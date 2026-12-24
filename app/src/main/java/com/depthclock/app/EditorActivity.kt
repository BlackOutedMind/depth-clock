package com.depthclock.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The app's only screen, also used to set up a widget. The options follow Samsung's lock
 * screen clock editor: font, thickness, colour, layout and depth.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")
class EditorActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var store: DesignStore
    private lateinit var design: Design
    private lateinit var widget: Dimensions
    private var art = Art(null, null)
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var preview: View? = null
    private var previewLayout = 0
    private var redrawQueued = false
    private var busy = false
    private var showColor: () -> Unit = {}

    private lateinit var previewHost: FrameLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor)
        padForSystemBars()

        widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (isWidgetSetup()) setResult(RESULT_CANCELED, resultData())

        store = DesignStore(this)
        if (savedInstanceState == null) {
            val own = widgetId.toString()
            val source = if (store.exists(own)) own else DesignStore.DEFAULT
            store.copy(source, DesignStore.EDITING)
        }
        design = store.load(DesignStore.EDITING)
        art = store.art(DesignStore.EDITING)
        widget = if (isWidgetSetup()) DepthClockWidget.size(this, widgetId)
        else DepthClockWidget.defaultSize(this)

        previewHost = findViewById(R.id.preview_host)
        status = findViewById(R.id.status)
        bindControls()
        previewHost.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) redraw()
        }
        redraw()
    }

    override fun onPause() {
        super.onPause()
        store.save(DesignStore.EDITING, design)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun isWidgetSetup() = widgetId != AppWidgetManager.INVALID_APPWIDGET_ID

    private fun resultData() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)

    private fun padForSystemBars() {
        findViewById<View>(R.id.root).setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun change(updated: Design) {
        design = updated
        redraw()
    }

    /** Coalesces the many changes of a drag into one redraw per frame. */
    private fun redraw() {
        if (redrawQueued) return
        redrawQueued = true
        previewHost.post {
            redrawQueued = false
            drawPreview()
        }
    }

    private fun drawPreview() {
        val available = previewHost.width - previewHost.paddingLeft - previewHost.paddingRight
        if (available <= 0) return
        val maxHeight = resources.displayMetrics.heightPixels * 0.34f
        val scale = min(available.toFloat() / widget.width, maxHeight / widget.height)
        val rendered = ClockRenderer.render(this, design, art, widget, scale, preview = true)

        val current = preview
        if (current != null && previewLayout == rendered.views.layoutId) {
            rendered.views.reapply(applicationContext, current)
        } else {
            previewHost.removeAllViews()
            val view = rendered.views.apply(applicationContext, previewHost)
            previewHost.addView(view)
            preview = view
            previewLayout = rendered.views.layoutId
        }
        preview?.layoutParams = FrameLayout.LayoutParams(
            (widget.width * scale).roundToInt(), (widget.height * scale).roundToInt(),
            android.view.Gravity.CENTER_HORIZONTAL,
        )

        status.text = when {
            busy -> getString(R.string.status_working)
            art.photo == null -> getString(R.string.status_no_photo)
            design.depth && art.subject == null -> getString(R.string.status_no_subject)
            rendered.hiddenFraction > 0.5f -> getString(R.string.status_hidden)
            else -> ""
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun bindControls() {
        findViewById<Button>(R.id.choose_photo).setOnClickListener {
            startActivityForResult(
                Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK_PHOTO,
            )
        }
        bindSwitch(R.id.depth, design.depth) { change(design.copy(depth = it)) }
        bindSwitch(R.id.show_date, design.showDate) { change(design.copy(showDate = it)) }
        bindSwitch(R.id.blend, design.blend) {
            change(design.copy(blend = it))
            showBlendOptions()
        }
        showBlendOptions()

        bindFonts()
        bindSlider(R.id.thickness, 0f, ClockFonts.WEIGHTS.lastIndex.toFloat(),
            ClockFonts.WEIGHTS.lastIndex, design.weight.toFloat()) {
            change(design.copy(weight = it.roundToInt()))
        }
        bindSlider(R.id.size, 0.2f, 1f, 80, design.size) { change(design.copy(size = it)) }
        bindSlider(R.id.stretch, 1f, 2f, 50, design.stretch) { change(design.copy(stretch = it)) }
        bindSlider(R.id.zoom, 1f, 3f, 100, design.zoom) { change(design.copy(zoom = it)) }
        bindSlider(R.id.wallpaper_zoom, 1f, 1.3f, 60, design.wallpaperZoom) {
            change(design.copy(wallpaperZoom = it))
        }

        val layouts = findViewById<RadioGroup>(R.id.layout_group)
        layouts.check(
            if (design.layout == ClockLayout.ROW) R.id.layout_row else R.id.layout_stacked,
        )
        layouts.setOnCheckedChangeListener { _, id ->
            val layout = if (id == R.id.layout_row) ClockLayout.ROW else ClockLayout.STACKED
            change(design.copy(layout = layout))
        }
        bindColors()
        bindDrag()
        findViewById<Button>(R.id.auto_arrange).setOnClickListener {
            if (art.subject == null) toast(R.string.nothing_to_arrange) else autoArrange()
        }

        findViewById<Button>(R.id.set_wallpaper).setOnClickListener { confirmWallpaper() }
        findViewById<Button>(R.id.save).apply {
            setText(if (isWidgetSetup()) R.string.save else R.string.add_to_home)
            setOnClickListener { save() }
        }
    }

    private fun bindSwitch(id: Int, value: Boolean, onChange: (Boolean) -> Unit) {
        findViewById<Switch>(id).apply {
            isChecked = value
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
    }

    private fun bindSlider(
        id: Int, from: Float, to: Float, steps: Int, value: Float, onChange: (Float) -> Unit,
    ) {
        findViewById<SeekBar>(id).apply {
            max = steps
            progress = ((value - from) / (to - from) * steps).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) onChange(from + (to - from) * progress / steps)
                }

                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
    }

    private fun bindFonts() {
        val row = findViewById<LinearLayout>(R.id.fonts)
        val buttons = ClockFonts.ALL.map { font ->
            val button = layoutInflater.inflate(R.layout.font_chip, row, false) as TextView
            button.text = getString(R.string.font_chip, font.label)
            font.fonts?.let { button.typeface = resources.getFont(it[2]) }
            row.addView(button)
            button
        }
        fun select() = buttons.forEachIndexed { index, button ->
            button.isSelected = ClockFonts.ALL[index].key == design.font
        }
        buttons.forEachIndexed { index, button ->
            button.setOnClickListener {
                change(design.copy(font = ClockFonts.ALL[index].key))
                select()
            }
        }
        select()
    }

    private fun bindColors() {
        val row = findViewById<LinearLayout>(R.id.colors)
        val wallpaper = findViewById<TextView>(R.id.wallpaper_color)
        val size = (40 * resources.displayMetrics.density).roundToInt()
        val swatches = mutableListOf<View>()
        showColor = {
            wallpaper.isSelected = design.wallpaperColor
            swatches.forEachIndexed { index, swatch ->
                val chosen = !design.wallpaperColor && design.color == COLORS[index]
                swatch.scaleX = if (chosen) 1f else 0.72f
                swatch.scaleY = swatch.scaleX
                swatch.isSelected = chosen
            }
        }
        COLORS.forEachIndexed { index, color ->
            val swatch = View(this)
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ColorStateList.valueOf(color))
                setStroke(size / 20, 0x66888888)
            }
            swatch.contentDescription = getString(R.string.colour_number, index + 1)
            swatch.setOnClickListener {
                change(design.copy(color = color, wallpaperColor = false))
                showColor()
            }
            row.addView(swatch, ViewGroup.MarginLayoutParams(size, size))
            swatches.add(swatch)
        }
        wallpaper.setOnClickListener {
            change(design.copy(wallpaperColor = true))
            showColor()
        }
        showColor()
    }

    /** Dragging the preview moves either the clock or the photo behind it. */
    @SuppressLint("ClickableViewAccessibility")
    private fun bindDrag() {
        val target = findViewById<RadioGroup>(R.id.drag_group)
        var lastX = 0f
        var lastY = 0f
        previewHost.setOnTouchListener { host, event ->
            val view = preview ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> host.parent.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.x - lastX) / max(1, view.width)
                    val dy = (event.y - lastY) / max(1, view.height)
                    if (target.checkedRadioButtonId == R.id.drag_clock) {
                        change(design.copy(
                            clockX = (design.clockX + dx).coerceIn(0f, 1f),
                            clockY = (design.clockY + dy).coerceIn(0f, 1f),
                        ))
                    } else {
                        dragPhoto(dx, dy)
                    }
                }
            }
            lastX = event.x
            lastY = event.y
            true
        }
    }

    private fun dragPhoto(dx: Float, dy: Float) {
        val photo = art.photo ?: return
        val crop = ClockRenderer.crop(this, design, photo, widget)
        if (design.blend) {
            // The photo is fixed to the screen here, so dragging moves the widget over it.
            val screen = ClockRenderer.screen(this)
            val freeX = max(1, screen.width - widget.width)
            val freeY = max(1, screen.height - widget.height)
            change(design.copy(
                frameX = (design.frameX - dx * widget.width / freeX).coerceIn(0f, 1f),
                frameY = (design.frameY - dy * widget.height / freeY).coerceIn(0f, 1f),
            ))
        } else {
            val freeX = max(1f, photo.width - crop.width)
            val freeY = max(1f, photo.height - crop.height)
            change(design.copy(
                focusX = (design.focusX - dx * crop.width / freeX).coerceIn(0f, 1f),
                focusY = (design.focusY - dy * crop.height / freeY).coerceIn(0f, 1f),
            ))
        }
    }

    private fun showBlendOptions() {
        findViewById<View>(R.id.blend_options).visibility =
            if (design.blend) View.VISIBLE else View.GONE
        findViewById<View>(R.id.zoom_options).visibility =
            if (design.blend) View.GONE else View.VISIBLE
    }

    private fun confirmWallpaper() {
        val photo = art.photo ?: return toast(R.string.status_no_photo)
        AlertDialog.Builder(this)
            .setMessage(R.string.wallpaper_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.replace) { _, _ -> applyWallpaper(photo) }
            .show()
    }

    private fun applyWallpaper(photo: Bitmap) {
        val screen = ClockRenderer.screen(this)
        worker.execute {
            val ok = runCatching {
                val crop = Geometry.coverCrop(
                    photo.width, photo.height, screen.width.toFloat() / screen.height,
                )
                WallpaperManager.getInstance(this).setBitmap(
                    ClockRenderer.draw(photo, crop, screen.width, screen.height),
                    null, true, WallpaperManager.FLAG_SYSTEM,
                )
            }.isSuccess
            runOnUiThread { toast(if (ok) R.string.wallpaper_set else R.string.wallpaper_failed) }
        }
    }

    @Deprecated("The framework photo picker reports through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode == PICK_PHOTO && resultCode == RESULT_OK && uri != null) load(uri)
    }

    private fun load(uri: Uri) {
        setBusy(true)
        worker.execute {
            val photo = runCatching { decode(uri) }.getOrNull()
            if (photo == null) {
                runOnUiThread {
                    setBusy(false)
                    toast(R.string.photo_failed)
                }
                return@execute
            }
            store.putPhoto(DesignStore.EDITING, photo)
            runOnUiThread {
                art = Art(photo, null)
                design = design.copy(focusX = 0.5f, focusY = 0.5f, zoom = 1f)
                findViewById<SeekBar>(R.id.zoom).progress = 0
                redraw()
            }
            val subject = runCatching { SubjectCutter.cut(applicationContext, photo) }
                .onFailure { Log.w("DepthClock", "Subject segmentation failed", it) }
            // A closed screen must not write into the working copy of a newer one.
            if (isDestroyed) return@execute
subject.getOrNull()?.let { store.putSubject(DesignStore.EDITING, it) }
            runOnUiThread {
                art = Art(photo, subject.getOrNull())
                setBusy(false)
                if (subject.isFailure) toast(R.string.cut_failed)
            }
        }
    }

    private fun autoArrange() {
        design = ClockRenderer.autoArrange(this, design, art, widget)
        // Show the new values on the controls they changed.
        findViewById<SeekBar>(R.id.size).progress = ((design.size - 0.2f) / 0.8f * 80).roundToInt()
        findViewById<SeekBar>(R.id.zoom).progress = ((design.zoom - 1f) / 2f * 100).roundToInt()
        showColor()
        redraw()
    }

    private fun decode(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            val longSide = max(info.size.width, info.size.height)
            if (longSide > MAX_PHOTO_SIDE) {
                decoder.setTargetSize(
                    info.size.width * MAX_PHOTO_SIDE / longSide,
                    info.size.height * MAX_PHOTO_SIDE / longSide,
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun setBusy(value: Boolean) {
        busy = value
        findViewById<Button>(R.id.save).isEnabled = !value
        findViewById<Button>(R.id.choose_photo).isEnabled = !value
        redraw()
    }

    private fun save() {
        store.save(DesignStore.EDITING, design)
        store.copy(DesignStore.EDITING, DesignStore.DEFAULT)
        if (isWidgetSetup()) {
            store.copy(DesignStore.EDITING, widgetId.toString())
            val context = applicationContext
            val id = widgetId
            worker.execute { DepthClockWidget.update(context, id) }
            setResult(RESULT_OK, resultData())
            finish()
            return
        }
        val manager = AppWidgetManager.getInstance(this)
        // The system adds the new widget's id to this intent, so it has to be mutable.
        val added = PendingIntent.getBroadcast(
            this, 0, Intent(this, PinReceiver::class.java),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val asked = manager.isRequestPinAppWidgetSupported &&
            manager.requestPinAppWidget(DepthClockWidget.component(this), null, added)
        if (!asked) toast(R.string.add_manually)
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val PICK_PHOTO = 1
        const val MAX_PHOTO_SIDE = 2400
        val COLORS = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFF6E7C8.toInt(), 0xFFFFB4A2.toInt(),
            0xFFFFD166.toInt(), 0xFFB7E4C7.toInt(), 0xFFA9D6FF.toInt(), 0xFFD7C4FF.toInt(),
        )
    }
}
