package com.halo.companion.island

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

enum class Swipe { UP, DOWN, LEFT, RIGHT }

/** What the user did to the island. */
interface IslandActions {
    fun open(live: Live)
    fun expand()
    fun collapse()
    fun next()
    fun hide(live: Live)
    fun manage(live: Live)
    fun saveScreen()
    fun openSaved(id: Long)
}

/** The black capsule around the camera, and the card it grows into. */
@SuppressLint("ViewConstructor")
class IslandView(context: Context, private val actions: IslandActions) : LinearLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    /** True while a finger is on the island. */
    var touching = false
        private set

    private var rootDetector: GestureDetector? = null
    private var closable = false

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touching = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
        }
        return super.dispatchTouchEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (closable) actions.collapse()
            return true
        }
        return rootDetector?.onTouchEvent(event) ?: false
    }

    private fun reset(canClose: Boolean) {
        removeAllViews()
        rootDetector = null
        closable = canClose
    }

    /** Width of the capsule without the second bubble, which the window is centred on. */
    var capsuleWidth = 0
        private set

    /** Collapsed: icon, a gap for the camera, a short value. A second activity gets a bubble. */
    fun showCapsule(first: Live, second: Live?, gap: Int, height: Int, now: Long) {
        reset(canClose = false)
        orientation = HORIZONTAL
        background = null
        val wing = dp(58)
        capsuleWidth = wing * 2 + gap
        val capsule = LinearLayout(context).apply {
            background = pill(height / 2f)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "${first.title} ${first.badge(now)}"
        }
        capsule.addView(box(wing, height, Gravity.START, image(first, dp(20))))
        capsule.addView(View(context), LayoutParams(gap, height))
        capsule.addView(box(wing, height, Gravity.END, label(first.badge(now), 13f, Color.rgb(125, 170, 255))))
        gestures(capsule) { swipe ->
            when (swipe) {
                null -> actions.open(first)
                Swipe.DOWN -> actions.expand()
                Swipe.UP -> actions.hide(first)
                else -> actions.next()
            }
        }
        addView(capsule, LayoutParams(capsuleWidth, height))
        if (second != null) {
            val bubble = box(height, height, Gravity.CENTER, image(second, dp(18)))
            bubble.background = pill(height / 2f)
            bubble.contentDescription = second.title
            gestures(bubble) { actions.next() }
            addView(bubble, LayoutParams(height, height).apply { marginStart = dp(6) })
        }
    }

    /** Expanded: everything about one activity, with its controls. */
    fun showCard(live: Live, now: Long) {
        reset(canClose = true)
        orientation = VERTICAL
        background = pill(dp(32).toFloat())
        setPadding(dp(18), dp(16), dp(18), dp(12))

        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(image(live, dp(52)), LayoutParams(dp(52), dp(52)))
        val words = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }
        words.addView(label(live.title.ifBlank { appName(live.packageName) }, 17f, Color.WHITE))
        if (live.text.isNotBlank()) words.addView(label(live.text, 14f, Color.LTGRAY, lines = 2))
        header.addView(words, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (live.clockBase != null) header.addView(label(live.badge(now), 28f, Color.WHITE))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        if (live.kind == Kind.MEDIA && live.duration > 0) {
            val position = live.positionNow(now)
            addView(bar((position * 1000 / live.duration).toInt(), 1000), barParams())
            addView(label("${clock(position)} / ${clock(live.duration)}", 12f, Color.GRAY))
        } else if (live.max > 0) {
            addView(bar(live.progress, live.max), barParams())
        }

        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER }
        val controls = live.media?.transportControls
        if (controls != null) {
            buttons.addView(button("⏮", "Previous") { controls.skipToPrevious() })
            buttons.addView(button(if (live.playing) "⏸" else "▶", "Play or pause") {
                if (live.playing) controls.pause() else controls.play()
            })
            buttons.addView(button("⏭", "Next") { controls.skipToNext() })
        }
        live.actions.forEach { action ->
            buttons.addView(button(action.title, action.title) { send(context, action.intent) })
        }
        buttons.addView(button("⛶", "Save screen") { actions.saveScreen() })
        addView(buttons, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        rootDetector = detector(onHold = { actions.manage(live) }) { swipe ->
            when (swipe) {
                null -> actions.open(live)
                Swipe.DOWN -> Unit
                else -> actions.collapse()
            }
        }
    }

    /** A short confirmation after something is saved. */
    fun showSaved(id: Long, title: String, gap: Int, height: Int) {
        reset(canClose = true)
        orientation = VERTICAL
        background = pill(dp(28).toFloat())
        capsuleWidth = maxOf(dp(116) + gap, dp(260))
        setPadding(dp(18), height, dp(18), dp(14))
        addView(label("Saved", 12f, Color.rgb(125, 170, 255)))
        addView(label(title, 15f, Color.WHITE))
        rootDetector = detector(onHold = {}) { swipe ->
            if (swipe == null) actions.openSaved(id) else actions.collapse()
        }
    }

    private fun pill(radius: Float) = GradientDrawable().apply {
        setColor(Color.BLACK)
        cornerRadius = radius
        setStroke(dp(1), Color.argb(40, 255, 255, 255))
    }

    private fun box(width: Int, height: Int, side: Int, child: View) = LinearLayout(context).apply {
        gravity = side or Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(10), 0)
        if (side == Gravity.CENTER) setPadding(0, 0, 0, 0)
        layoutParams = LayoutParams(width, height)
        addView(child)
    }

    private fun label(value: String, size: Float, color: Int, lines: Int = 1) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        fontFeatureSettings = "tnum"
    }

    /** Album art when there is some, otherwise the notification's or the app's icon. */
    private fun image(live: Live, size: Int) = ImageView(context).apply {
        layoutParams = LayoutParams(size, size)
        scaleType = ImageView.ScaleType.CENTER_CROP
        val small = live.icon?.loadDrawable(context)
        when {
            live.art != null -> setImageBitmap(live.art)
            small != null -> {
                setImageDrawable(small)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            else -> setImageDrawable(
                runCatching { context.packageManager.getApplicationIcon(live.packageName) }.getOrNull(),
            )
        }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, view.width / 4f)
        }
        clipToOutline = true
    }

    private fun appName(packageName: String) = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    private fun bar(value: Int, of: Int) =
        ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = of
            progress = value
            progressTintList = ColorStateList.valueOf(Color.rgb(125, 170, 255))
        }

    private fun barParams() = LayoutParams(LayoutParams.MATCH_PARENT, dp(14)).apply { topMargin = dp(10) }

    private fun button(value: String, description: String, run: () -> Unit) =
        label(value, 15f, Color.WHITE).apply {
            gravity = Gravity.CENTER
            minWidth = dp(52)
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            contentDescription = description
            setOnClickListener { run() }
        }

    /** Reports a tap as null, a swipe as its direction, and a press and hold to [onHold]. */
    @SuppressLint("ClickableViewAccessibility")
    private fun gestures(view: View, done: (Swipe?) -> Unit) {
        val detector = detector(onHold = actions::expand, done)
        view.setOnTouchListener { _, event -> detector.onTouchEvent(event) }
    }

    private fun detector(onHold: () -> Unit, done: (Swipe?) -> Unit) =
        GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                done(null)
                return true
            }
            override fun onLongPress(e: MotionEvent) = onHold()
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                done(
                    if (abs(vx) > abs(vy)) {
                        if (vx > 0) Swipe.RIGHT else Swipe.LEFT
                    } else {
                        if (vy > 0) Swipe.DOWN else Swipe.UP
                    },
                )
                return true
            }
        })
}
