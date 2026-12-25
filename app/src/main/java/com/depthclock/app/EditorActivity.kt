package com.depthclock.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Typeface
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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the editor does its slow work. Tests run it on their own thread. */
internal var editorWorker: () -> ExecutorService = Executors::newSingleThreadExecutor

/**
 * The app's only screen, also used to set up a widget. The options follow Samsung's lock
 * screen clock editor: font, thickness, colour, layout and depth.
 */
@SuppressLint("UseSwitchCompatOrMaterialCode")
class EditorActivity : Activity() {
    private val worker = editorWorker()
    private lateinit var store: DesignStore
    private lateinit var design: Design
    private lateinit var widget: Dimensions
    private var art = Art(null, null)
    private var backdrop: Art? = null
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

        // Opened from the app icon while a widget waits for its screenshot: edit that one.
        widgetId = savedInstanceState?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID)
            ?: intent.getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
            ).takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }
            ?: DepthClockWidget.widgetToAlign(this)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (isWidgetSetup()) setResult(RESULT_CANCELED, resultData())

        store = DesignStore(this)
        if (savedInstanceState == null) {
            val own = widgetId.toString()
            val source = if (store.exists(own)) own else DesignStore.DEFAULT
            store.copy(source, DesignStore.EDITING)
        }
        design = store.load(DesignStore.EDITING)
        art = store.art(DesignStore.EDITING)
        backdrop = store.backdrop(DesignStore.EDITING)
        widget = if (isWidgetSetup()) DepthClockWidget.size(this, widgetId)
        else DepthClockWidget.defaultSize(this)

        previewHost = findViewById(R.id.preview_host)
        status = findViewById(R.id.status)
        bindControls()
        // Placed widgets may still show what an older version of the app drew.
        val context = applicationContext
        worker.execute {
            DepthClockWidget.placed(context).forEach {
                runCatching { DepthClockWidget.update(context, it) }
            }
        }
        previewHost.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) redraw()
        }
        redraw()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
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

    /** What the preview shows: the screenshot area once a see-through widget is aligned. */
    private fun shownArt() = backdrop?.takeIf { design.blend } ?: art

    private fun shownSize(): Dimensions {
        val screen = backdrop?.photo
        return if (design.blend && screen != null) Dimensions(screen.width, screen.height)
        else widget
    }

    private fun drawPreview() {
        val available = previewHost.width - previewHost.paddingLeft - previewHost.paddingRight
        if (available <= 0) return
        val size = shownSize()
        val maxHeight = resources.displayMetrics.heightPixels * 0.34f
        val scale = min(available.toFloat() / size.width, maxHeight / size.height)
        // Without a screenshot, a see-through widget is previewed over the chosen photo.
        val shown = if (design.blend && backdrop == null) design.copy(blend = false) else design
        val rendered = ClockRenderer.render(this, shown, shownArt(), size, scale, preview = true)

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
            (size.width * scale).roundToInt(), (size.height * scale).roundToInt(),
            android.view.Gravity.CENTER_HORIZONTAL,
        )

        status.text = when {
            busy -> getString(R.string.status_working)
            design.blend && backdrop == null -> getString(R.string.status_calibrate)
            design.blend && design.depth && backdrop?.subject == null ->
                getString(R.string.status_no_overlap)
            design.blend -> if (rendered.hiddenFraction > 0.5f) {
                getString(R.string.status_hidden)
            } else {
                ""
            }
            art.photo == null -> getString(R.string.status_no_photo)
            design.depth && art.subject == null -> getString(R.string.status_no_subject)
            rendered.hiddenFraction > 0.5f -> getString(R.string.status_hidden)
            else -> ""
        }
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
        findViewById<View>(R.id.show_frame).visibility =
            if (backdrop != null) View.VISIBLE else View.GONE
    }

    private fun bindControls() {
        findViewById<Button>(R.id.choose_photo).setOnClickListener {
            pick(PICK_PHOTO)
        }
        bindSwitch(R.id.depth, design.depth) { change(design.copy(depth = it)) }
        bindSwitch(R.id.show_date, design.showDate) { change(design.copy(showDate = it)) }
        val modes = findViewById<RadioGroup>(R.id.mode_group)
        modes.check(if (design.blend) R.id.mode_blend else R.id.mode_photo)
        modes.setOnCheckedChangeListener { _, id ->
            change(design.copy(blend = id == R.id.mode_blend))
            showModeOptions()
        }
        showModeOptions()

        bindFonts()
        bindSlider(R.id.thickness, 0f, ClockFonts.WEIGHTS.lastIndex.toFloat(),
            ClockFonts.WEIGHTS.lastIndex, design.weight.toFloat()) {
            change(design.copy(weight = it.roundToInt()))
        }
        bindSlider(R.id.size, 0.2f, 1f, 80, design.size) { change(design.copy(size = it)) }
        bindSlider(R.id.stretch, 1f, 2f, 50, design.stretch) { change(design.copy(stretch = it)) }
        bindSlider(R.id.zoom, 1f, 3f, 100, design.zoom) { change(design.copy(zoom = it)) }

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
            if (shownArt().subject == null) toast(R.string.nothing_to_arrange) else autoArrange()
        }

        findViewById<Button>(R.id.choose_screenshot).setOnClickListener {
            // The widget may have been added since this screen was opened.
            if (!isWidgetSetup()) {
                DepthClockWidget.widgetToAlign(this)?.let {
                    widgetId = it
                    findViewById<Button>(R.id.save).setText(R.string.save)
                }
            }
            if (isWidgetSetup()) pick(PICK_SCREENSHOT) else toast(R.string.add_first)
        }
        findViewById<Button>(R.id.show_frame).setOnClickListener {
            store.clearBackdrop(DesignStore.EDITING)
            backdrop = null
            applyToWidget()
            toast(R.string.now_screenshot)
            redraw()
        }
        findViewById<Button>(R.id.save).apply {
            setText(if (isWidgetSetup()) R.string.save else R.string.add_to_home)
            setOnClickListener { save() }
        }
    }

    private fun pick(request: Int) {
        startActivityForResult(
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), request,
        )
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
        val fonts = ClockFonts.ALL.filter { it.available() }
        findViewById<View>(R.id.no_samsung_fonts).visibility =
            if (fonts.none { it.optional }) View.VISIBLE else View.GONE
        val buttons = fonts.map { font ->
            val button = layoutInflater.inflate(R.layout.font_chip, row, false) as TextView
            button.text = getString(R.string.font_chip, font.label)
            button.typeface = Typeface.create(font.family, Typeface.NORMAL)
            row.addView(button)
            button
        }
        fun select() = buttons.forEachIndexed { index, button ->
            button.isSelected = fonts[index].key == design.font
        }
        buttons.forEachIndexed { index, button ->
            button.setOnClickListener {
                change(design.copy(font = fonts[index].key))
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
                    if (design.blend || target.checkedRadioButtonId == R.id.drag_clock) {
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
        // An aligned photo is fixed to the screen.
        if (design.blend && backdrop != null) return
        val crop = ClockRenderer.crop(design.copy(blend = false), photo, widget)
        val freeX = max(1f, photo.width - crop.width)
        val freeY = max(1f, photo.height - crop.height)
        change(design.copy(
            focusX = (design.focusX - dx * crop.width / freeX).coerceIn(0f, 1f),
            focusY = (design.focusY - dy * crop.height / freeY).coerceIn(0f, 1f),
        ))
    }

    private fun showModeOptions() {
        findViewById<View>(R.id.blend_options).visibility =
            if (design.blend) View.VISIBLE else View.GONE
        findViewById<View>(R.id.photo_options).visibility =
            if (design.blend) View.GONE else View.VISIBLE
    }

    @Deprecated("The framework photo picker reports through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        if (requestCode == PICK_PHOTO) load(uri)
        if (requestCode == PICK_SCREENSHOT) align(uri)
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

    /** Reads the wallpaper behind the widget from a screenshot showing its frame. */
    private fun align(uri: Uri) {
        setBusy(true)
        worker.execute {
            val found = runCatching {
                // Full size and in sRGB: every pixel has to line up with the screen.
                val options = BitmapFactory.Options().apply {
                    inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
                }
                val screenshot = contentResolver.openInputStream(uri)!!.use {
                    BitmapFactory.decodeStream(it, null, options)!!
                }
                Calibrator.read(applicationContext, screenshot)
            }.onFailure { Log.w("DepthClock", "Could not read the screenshot", it) }
            val result = found.getOrNull()
            if (isDestroyed) return@execute
            result?.let { store.putBackdrop(DesignStore.EDITING, it) }
            runOnUiThread {
                if (result != null) {
                    backdrop = result
                    autoArrange()
                    // Apply at once, so there is no second step to forget.
                    applyToWidget()
                    setResult(RESULT_OK, resultData())
                    toast(R.string.widget_updated)
                } else {
                    toast(if (found.isFailure) R.string.photo_failed else R.string.no_frame)
                }
                setBusy(false)
            }
        }
    }

    private fun autoArrange() {
        // Without a screenshot the preview is the photo, so arrange it as one.
        val blend = design.blend
        val shown = if (blend && backdrop == null) design.copy(blend = false) else design
        design = ClockRenderer.autoArrange(this, shown, shownArt(), shownSize())
            .copy(blend = blend)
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

    private fun applyToWidget() {
        store.save(DesignStore.EDITING, design)
        store.copy(DesignStore.EDITING, widgetId.toString())
        val context = applicationContext
        val id = widgetId
        worker.execute {
            runCatching { DepthClockWidget.update(context, id) }
                .onFailure { Log.e("DepthClock", "Widget update failed", it) }
        }
    }

    private fun save() {
        store.save(DesignStore.EDITING, design)
        store.copy(DesignStore.EDITING, DesignStore.DEFAULT)
        // An alignment belongs to one widget's place on screen.
        store.clearBackdrop(DesignStore.DEFAULT)
        if (isWidgetSetup()) {
            applyToWidget()
            if (design.blend && backdrop == null) toast(R.string.now_screenshot)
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
        const val PICK_SCREENSHOT = 2
        const val MAX_PHOTO_SIDE = 2400
        val COLORS = intArrayOf(
            0xFFFFFFFF.toInt(), 0xFF111111.toInt(), 0xFFF6E7C8.toInt(), 0xFFFFB4A2.toInt(),
            0xFFFFD166.toInt(), 0xFFB7E4C7.toInt(), 0xFFA9D6FF.toInt(), 0xFFD7C4FF.toInt(),
        )
    }
}
