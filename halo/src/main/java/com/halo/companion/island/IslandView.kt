package com.halo.companion.island

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import com.halo.companion.R
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** What the island is showing. */
sealed interface Scene {
    data class Capsule(val first: Live, val second: Live?) : Scene
    data class Card(val live: Live) : Scene
    data class Saved(val id: Long, val title: String) : Scene
}

/** Where things go, in window pixels: the camera, and how tall the capsule around it is. */
data class Frame(val width: Int, val camera: Rect, val height: Int, val extraWidth: Int = 0) {
    val top get() = (camera.centerY() - height / 2).coerceAtLeast(0)
}

/**
 * The capsule around the camera, and the card it grows into. The window stays one size and the
 * black shape changes inside it, which is what makes the change smooth. Only the shape takes
 * touches; everything else in the window lets them through to the app below.
 */
@SuppressLint("ViewConstructor")
class IslandView(context: Context, private val actions: IslandActions) : FrameLayout(context) {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private val pill = Shape(context)
    private val bubble = Shape(context)
    // Placed around the camera, so by left and right whatever the reading order.
    private val capsuleBox = FrameLayout(context).apply { layoutDirection = LAYOUT_DIRECTION_LTR }
    private val cardBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipToPadding = false
        clipChildren = false
    }
    private val bubbleBox = FrameLayout(context)

    private var scene: Scene? = null
    private var frame = Frame(0, Rect(), 0)
    private var signature: Any? = null

    /** Refresh times and progress without rebuilding anything. */
    private val capsuleUpdates = mutableListOf<(Live, Long) -> Unit>()
    private val cardUpdates = mutableListOf<(Live, Long) -> Unit>()
    private val bubbleUpdates = mutableListOf<(Live, Long) -> Unit>()

    private val target = RectF()
    private var targetRadius = 0f
    private var bubbleTarget: RectF? = null
    private var bubbleOnLeft = false

    /** Left, top, right, bottom and corner of the main shape, then of the bubble. */
    private val pillAt = List(5) { Spring() }
    private val bubbleAt = List(5) { Spring() }
    private val capsuleShown = Spring()
    private val cardShown = Spring()
    private val bubbleShown = Spring()
    private var arrived: () -> Unit = {}
    private val motion = Motion(::step)

    init {
        addView(bubble, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(pill, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        bubble.addView(bubbleBox)
        pill.addView(capsuleBox)
        pill.addView(cardBox)
        cardBox.visibility = INVISIBLE
        cardBox.alpha = 0f
        capsuleBox.alpha = 0f
    }

    val windowHeight get() = dp(340)

    // ---- Showing ----

    fun show(next: Scene, at: Frame, now: Long) {
        // Unless it is still on its way out, it grows out of the camera.
        val first = pill.bounds.isEmpty
        val before = scene
        val sign = listOf(at, describe(next))
        scene = next
        if (sign != signature) {
            signature = sign
            frame = at
            if (first) {
                aim(pillAt, RectF(at.camera), at.camera.width() / 2f) { spring, to -> spring.jump(to) }
            }
            // A different activity in the same shape comes into focus.
            if (before is Scene.Capsule && next is Scene.Capsule && before.first.key != next.first.key) {
                capsuleShown.value = 0.1f
            }
            build(next)
        }
        update(now)
    }

    /** Shrinks into the camera, then calls [done]. */
    fun leave(done: () -> Unit) {
        scene = null
        signature = null
        bubbleTarget = null
        target.set(frame.camera)
        targetRadius = frame.camera.width() / 2f
        touchable(null)
        move(capsule = 0f, card = 0f, response = 0.26f, damping = 1f, done)
    }

    /** Skips to the end of any movement. */
    fun settle() {
        var more = true
        while (more) more = step(0.05f)
        motion.stop()
    }

    /** Everything that needs new views when it changes. Times and progress are left out. */
    private fun describe(scene: Scene): Any = when (scene) {
        is Scene.Saved -> scene
        is Scene.Card -> listOf("card", look(scene.live))
        is Scene.Capsule -> listOf(
            "capsule", look(scene.first), scene.second?.let(::look),
            scene.first.badge(System.currentTimeMillis()).length,
        )
    }

    private fun look(live: Live) = listOf(
        live.key, live.kind, live.title, live.text, live.art, live.color, live.max > 0,
        live.duration > 0, live.clockBase != null, live.actions.map { it.title },
    )

    private fun build(next: Scene) {
        when (next) {
            is Scene.Capsule -> {
                buildCapsule(next.first)
                buildBubble(next.second)
            }
            is Scene.Card -> {
                bubbleTarget = null
                cardUpdates.clear()
                buildCard(next.live)
                fitCard(cardWidth, dp(34))
            }
            is Scene.Saved -> {
                bubbleTarget = null
                cardUpdates.clear()
                buildSaved(next)
                fitCard((frame.width - dp(20)).coerceAtMost(dp(270)), dp(28))
            }
        }
        val isCapsule = next is Scene.Capsule
        touchable(next)
        if (isCapsule) move(1f, 0f, response = 0.36f, damping = 0.78f) else move(0f, 1f, response = 0.42f, damping = 0.74f)
    }

    private fun update(now: Long) {
        when (val shown = scene) {
            is Scene.Capsule -> {
                capsuleUpdates.forEach { it(shown.first, now) }
                shown.second?.let { second -> bubbleUpdates.forEach { it(second, now) } }
                contentDescription = "${shown.first.title} ${shown.first.badge(now)}"
            }
            is Scene.Card -> cardUpdates.forEach { it(shown.live, now) }
            else -> Unit
        }
    }

    /** Sends everything towards its new place, from wherever it is and however fast it is going. */
    private fun move(capsule: Float, card: Float, response: Float, damping: Float, done: () -> Unit = {}) {
        arrived = done
        aim(pillAt, target, targetRadius) { spring, to -> spring.to(to, response, damping) }
        // The top edge has nothing to bounce against but the edge of the screen.
        pillAt[1].to(target.top, response, 1f)

        // What leaves is gone quickly, so the two are never read on top of each other.
        fun show(spring: Spring, to: Float) = spring.to(to, if (to > spring.value) 0.34f else 0.16f, 1f)
        show(capsuleShown, capsule)
        show(cardShown, card)
        show(bubbleShown, if (bubbleTarget != null) 1f else 0f)
        if (card > 0) cardBox.visibility = VISIBLE

        // The bubble is pulled out of the main shape, and back into it.
        val tuck = if (bubbleOnLeft) target.left else target.right - frame.height
        val tucked = RectF(tuck, target.top, tuck + frame.height, target.top + frame.height)
        if (bubble.bounds.isEmpty) aim(bubbleAt, tucked, frame.height / 2f) { spring, to -> spring.jump(to) }
        aim(bubbleAt, bubbleTarget ?: tucked, frame.height / 2f) { spring, to -> spring.to(to, 0.42f, 0.68f) }

        if (Build.VERSION.SDK_INT >= 35) requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_HIGH
        motion.start()
    }

    private fun aim(springs: List<Spring>, to: RectF, corner: Float, set: (Spring, Float) -> Unit) =
        listOf(to.left, to.top, to.right, to.bottom, corner).forEachIndexed { i, value -> set(springs[i], value) }

    private fun step(seconds: Float): Boolean {
        var moving = false
        (pillAt + bubbleAt).forEach { if (it.step(seconds, 0.4f)) moving = true }
        listOf(capsuleShown, cardShown, bubbleShown).forEach { if (it.step(seconds, 0.004f)) moving = true }

        pill.shape(pillAt)
        reveal(capsuleBox, capsuleShown.value)
        reveal(cardBox, cardShown.value)
        val scale = 0.86f + 0.14f * cardShown.value
        cardBox.scaleX = scale
        cardBox.scaleY = scale
        if (bubbleTarget == null && bubbleShown.value < 0.02f) bubble.shape(RectF(), 0f) else bubble.shape(bubbleAt)
        reveal(bubbleBox, bubbleShown.value)

        if (!moving) {
            if (cardShown.value == 0f) cardBox.visibility = INVISIBLE
            if (Build.VERSION.SDK_INT >= 35) requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
            arrived.also { arrived = {} }()
        }
        return moving
    }

    private fun Shape.shape(at: List<Spring>) =
        shape(RectF(at[0].value, at[1].value, at[2].value, at[3].value), at[4].value)

    /** Fades [box], out of focus while it is part way. */
    private fun reveal(box: View, shown: Float) {
        box.alpha = shown.coerceIn(0f, 1f)
        val blur = (1 - box.alpha) * dp(10)
        box.setRenderEffect(
            if (blur < 0.5f || box.alpha == 0f) null
            else RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL),
        )
    }

    // ---- Capsule ----

    private fun buildCapsule(live: Live) {
        capsuleBox.removeAllViews()
        capsuleUpdates.clear()
        val height = frame.height
        val edge = dp(5)
        val icon = height - edge * 2
        val accent = accent(live)

        val end: View
        val endWidth: Int
        val badge = live.badge(System.currentTimeMillis())
        when {
            live.kind == Kind.MEDIA -> {
                endWidth = dp(18)
                end = Bars(context, accent)
                capsuleUpdates += { now, _ -> end.playing = now.playing }
            }
            badge.isEmpty() || (live.kind == Kind.PROGRESS && live.max > 0) -> {
                endWidth = icon - dp(4)
                end = Ring(context, accent)
                capsuleUpdates += { now, _ -> end.share = now.share() }
            }
            else -> {
                end = label("", 13f, accent).apply { gravity = Gravity.CENTER }
                // Every digit takes the room of a zero, so the capsule does not twitch.
                endWidth = end.paint.measureText(badge.replace(Regex("\\d"), "0")).roundToInt() + dp(2)
                capsuleUpdates += { now, time -> end.text = now.badge(time) }
            }
        }
        val endEdge = dp(9)
        // Equal sides keep the camera in the middle.
        val side = maxOf(edge + icon, endEdge + endWidth) + dp(5) + frame.extraWidth / 2
        val half = side + frame.camera.width() / 2
        val camera = frame.camera
        var left = camera.centerX() - half
        var right = camera.centerX() + half
        var iconGap = edge
        var endGap = if (end is Ring) edge + dp(2) else endEdge
        // With the camera near a corner there is room on one side only, so everything goes there.
        val clear = dp(6)
        if (right > frame.width - dp(4)) {
            right = minOf(camera.right + edge, frame.width)
            endGap = right - camera.left + clear
            left = camera.left - clear - endWidth - dp(8) - icon - edge - frame.extraWidth
        } else if (left < dp(4)) {
            left = maxOf(camera.left - edge, 0)
            iconGap = camera.right + clear - left
            right = left + iconGap + icon + dp(8) + endWidth + endGap + frame.extraWidth
        }
        target.set(left.toFloat(), frame.top.toFloat(), right.toFloat(), (frame.top + height).toFloat())
        targetRadius = height / 2f
        place(capsuleBox, target)
        capsuleBox.addView(picture(live, icon, round = true), LayoutParams(icon, icon, Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = iconGap })
        val endHeight = when (end) {
            is Bars -> dp(14)
            is Ring -> endWidth
            else -> LayoutParams.WRAP_CONTENT
        }
        capsuleBox.addView(end, LayoutParams(endWidth, endHeight, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = endGap })
    }

    private fun buildBubble(live: Live?) {
        if (live == null) {
            bubbleTarget = null
            return
        }
        bubbleBox.removeAllViews()
        bubbleUpdates.clear()
        val size = frame.height.toFloat()
        bubbleOnLeft = target.right + dp(5) + size > frame.width - dp(4)
        val left = if (bubbleOnLeft) target.left - dp(5) - size else target.right + dp(5)
        val at = RectF(left, target.top, left + size, target.top + size)
        bubbleTarget = at
        place(bubbleBox, at)
        val icon = frame.height - dp(if (live.max > 0) 16 else 10)
        bubbleBox.addView(picture(live, icon, round = true), LayoutParams(icon, icon, Gravity.CENTER))
        if (live.max > 0) {
            val ring = Ring(context, accent(live))
            bubbleBox.addView(ring, LayoutParams(frame.height - dp(5), frame.height - dp(5), Gravity.CENTER))
            bubbleUpdates += { now, _ -> ring.share = now.share() }
        }
    }

    // ---- Card ----

    private val cardWidth get() = (frame.width - dp(20)).coerceAtMost(dp(420))

    /** Under the camera, or as near as fits on the screen. */
    private fun cardLeft(width: Int) = (frame.camera.centerX() - width / 2)
        .coerceIn(dp(4), maxOf(dp(4), frame.width - width - dp(4)))

    /** Sizes the shape to the card's content, hanging from the top of the capsule. */
    private fun fitCard(width: Int, corner: Int) {
        cardBox.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        val left = cardLeft(width)
        target.set(
            left.toFloat(), frame.top.toFloat(),
            (left + width).toFloat(), (frame.top + cardBox.measuredHeight).toFloat(),
        )
        targetRadius = corner.toFloat()
        place(cardBox, target)
        cardBox.pivotX = width / 2f
        cardBox.pivotY = 0f
    }

    private fun buildCard(live: Live) {
        cardBox.removeAllViews()
        cardBox.setPadding(dp(20), 0, dp(20), dp(18))
        val accent = accent(live)

        // Either side of the camera: whose activity this is, and saving the screen.
        val strip = FrameLayout(context).apply {
            clipChildren = false
            layoutDirection = LAYOUT_DIRECTION_LTR
        }
        val stripWidth = cardWidth - dp(40)
        val camera = Rect(frame.camera).apply { offset(-cardLeft(cardWidth) - dp(20), 0) }
        // The camera is where the button would be, so the button moves in front of it.
        val saveMoves = camera.right > stripWidth - dp(26)
        val before = camera.left - dp(14) - (if (saveMoves) dp(32) else 0)
        val nameLeft = if (before >= dp(60)) 0 else camera.right + dp(14)
        val nameWidth = minOf(dp(130), if (nameLeft == 0) before else stripWidth - dp(44) - nameLeft)
        strip.addView(
            label(appName(live.packageName), 12f, GREY),
            LayoutParams(nameWidth, LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL)
                .apply { leftMargin = nameLeft },
        )
        strip.addView(
            iconButton(R.drawable.ic_capture, "Save screen", GREY, dp(18)) { actions.saveScreen() },
            LayoutParams(dp(44), LayoutParams.MATCH_PARENT, Gravity.END)
                .apply { rightMargin = if (saveMoves) stripWidth - camera.left else -dp(12) },
        )
        cardBox.addView(strip, row(maxOf(frame.height, dp(34))).apply { topMargin = dp(3) })

        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val size = dp(if (live.kind == Kind.MEDIA) 60 else 50)
        header.addView(picture(live, size, round = live.kind == Kind.CALL), LinearLayout.LayoutParams(size, size))
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(10), 0)
        }
        words.addView(label(live.title.ifBlank { appName(live.packageName) }, 17f, Color.WHITE))
        if (live.text.isNotBlank()) {
            words.addView(label(live.text, 14f, GREY, bold = false).apply { maxLines = 2 })
        }
        header.addView(words, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (live.kind == Kind.MEDIA) {
            val bars = Bars(context, accent)
            header.addView(bars, LinearLayout.LayoutParams(dp(24), dp(22)))
            cardUpdates += { now, _ -> bars.playing = now.playing }
        } else if (live.badge(System.currentTimeMillis()).isNotEmpty()) {
            val time = label("", 30f, accent, bold = false)
            header.addView(time)
            cardUpdates += { now, at -> time.text = now.badge(at) }
        }
        cardBox.addView(header, row(LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

        if (live.kind == Kind.MEDIA && live.duration > 0) buildSeek(live, accent)
        else if (live.max > 0) buildBar(accent)
        if (live.media != null) buildPlayer(live) else if (live.actions.isNotEmpty()) buildButtons(live, accent)
    }

    private fun buildSeek(live: Live, accent: Int) {
        var dragging = false
        val done = label("", 11f, GREY)
        val left = label("", 11f, GREY).apply { gravity = Gravity.END }
        val seek = SeekBar(context).apply {
            max = 1000
            progressDrawable.setTint(accent)
            thumb.setTint(Color.WHITE)
            splitTrack = false
            contentDescription = "Position"
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, byUser: Boolean) {
                    if (byUser) done.text = clock(value * live.duration / 1000)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {
                    dragging = true
                }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    live.media?.transportControls?.seekTo(bar.progress * live.duration / 1000)
                }
            })
        }
        cardBox.addView(seek, row(LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            marginStart = -dp(8)
            marginEnd = -dp(8)
        })
        val times = LinearLayout(context)
        times.addView(done, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        cardBox.addView(times, row(LinearLayout.LayoutParams.WRAP_CONTENT))
        cardUpdates += { now, at ->
            if (!dragging && now.duration > 0) {
                val position = now.positionNow(at)
                seek.progress = (position * 1000 / now.duration).toInt()
                done.text = clock(position)
                left.text = context.getString(R.string.time_left, clock(now.duration - position))
            }
        }
    }

    private fun buildBar(accent: Int) {
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(Color.WHITE)
        }
        cardBox.addView(bar, row(dp(12)).apply { topMargin = dp(12) })
        cardUpdates += { now, _ ->
            bar.max = now.max.coerceAtLeast(1)
            bar.progress = now.progress
        }
    }

    private fun buildPlayer(live: Live) {
        val controls = live.media?.transportControls ?: return
        val buttons = LinearLayout(context).apply { gravity = Gravity.CENTER }
        buttons.addView(iconButton(R.drawable.ic_previous, "Previous", Color.WHITE, dp(28)) { controls.skipToPrevious() }, square(60))
        val play = iconButton(R.drawable.ic_pause, "Play or pause", Color.WHITE, dp(36)) {
            if ((scene as? Scene.Card)?.live?.playing == true) controls.pause() else controls.play()
        }
        buttons.addView(play, square(60).apply { marginStart = dp(14); marginEnd = dp(14) })
        buttons.addView(iconButton(R.drawable.ic_next, "Next", Color.WHITE, dp(28)) { controls.skipToNext() }, square(60))
        var shown: Boolean? = null
        cardUpdates += { now, _ ->
            if (shown != now.playing) {
                shown = now.playing
                play.setImageDrawable(glyph(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play, dp(36)))
            }
        }
        cardBox.addView(buttons, row(dp(56)).apply { topMargin = dp(2); bottomMargin = -dp(4) })
    }

    private fun buildButtons(live: Live, accent: Int) {
        val buttons = LinearLayout(context)
        live.actions.forEachIndexed { index, action ->
            val button = label(action.title, 14f, accent).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), 0, dp(10), 0)
                background = GradientDrawable().apply {
                    cornerRadius = dp(21).toFloat()
                    setColor(Color.argb(46, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                setOnClickListener {
                    tap(it)
                    // By place, because the app may have replaced the intent since.
                    val now = (scene as? Scene.Card)?.live?.actions?.getOrNull(index) ?: action
                    now.run()
                    now.intent?.let { intent -> send(context, intent) }
                }
            }
            buttons.addView(button, LinearLayout.LayoutParams(0, dp(42), 1f).apply { if (index > 0) marginStart = dp(8) })
        }
        cardBox.addView(buttons, row(LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(14) })
    }

    private fun buildSaved(saved: Scene.Saved) {
        val ready = saved.id != SAVING
        cardBox.removeAllViews()
        cardBox.setPadding(dp(18), frame.height, dp(18), dp(14))
        val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(
            ImageView(context).apply {
                setImageResource(if (ready) R.drawable.ic_check else R.drawable.ic_capture)
                imageTintList = ColorStateList.valueOf(if (ready) GREEN else BLUE)
            },
            LinearLayout.LayoutParams(dp(28), dp(28)),
        )
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        words.addView(label(if (ready) "Saved" else "Saving", 12f, if (ready) GREEN else BLUE))
        words.addView(label(saved.title, 15f, Color.WHITE))
        line.addView(words)
        cardBox.addView(line)
    }

    // ---- Pieces ----

    private fun row(height: Int) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height)
    private fun square(size: Int) = LinearLayout.LayoutParams(dp(size), LinearLayout.LayoutParams.MATCH_PARENT)

    private fun place(box: View, at: RectF) {
        box.layoutParams = LayoutParams(at.width().roundToInt(), at.height().roundToInt()).apply {
            gravity = Gravity.TOP or Gravity.LEFT // screen coordinates, not reading order
            leftMargin = at.left.roundToInt()
            topMargin = at.top.roundToInt()
        }
    }

    private fun label(value: String, size: Float, color: Int, bold: Boolean = true) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) 600 else 400, false)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        fontFeatureSettings = "tnum"
        includeFontPadding = false
    }

    /** An icon at [size] pixels, whatever its own size. */
    private fun glyph(icon: Int, size: Int) = LayerDrawable(arrayOf(context.getDrawable(icon))).apply {
        setLayerSize(0, size, size)
    }

    private fun iconButton(icon: Int, description: String, color: Int, size: Int, run: () -> Unit) =
        ImageView(context).apply {
            setImageDrawable(glyph(icon, size))
            imageTintList = ColorStateList.valueOf(color)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            setOnClickListener {
                tap(it)
                run()
            }
        }

    private fun tap(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        view.animate().cancel()
        view.scaleX = 0.85f
        view.scaleY = 0.85f
        view.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator()).start()
    }

    /** Album art, a caller's photo or a turn arrow if there is one, otherwise the app's icon. */
    private fun picture(live: Live, size: Int, round: Boolean) = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        val large = live.large?.let { runCatching { it.loadDrawable(context) }.getOrNull() }
        val small = { live.icon?.let { runCatching { it.loadDrawable(context) }.getOrNull() } }
        val app: () -> Drawable? = {
            runCatching { context.packageManager.getApplicationIcon(live.packageName) }.getOrNull()
        }
        when {
            live.art != null -> setImageBitmap(live.art)
            large != null -> setImageDrawable(large)
            else -> app()?.let(::setImageDrawable) ?: small()?.let {
                setImageDrawable(it)
                imageTintList = ColorStateList.valueOf(accent(live))
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        val photo = live.art != null || large != null
        val corner = if (round && photo) size / 2f else size * 0.26f
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, corner)
        }
        clipToOutline = imageTintList == null
    }

    private var accentFor: Any? = null
    private var accentIs = 0

    private fun accent(live: Live): Int {
        live.art?.let { art ->
            if (accentFor !== art) {
                accentIs = accentOf(art) ?: Color.WHITE
                accentFor = art
            }
            return accentIs
        }
        return when (live.kind) {
            Kind.CALL -> GREEN
            Kind.TIMER -> AMBER
            else -> if (Color.alpha(live.color) == 0 || live.color == Color.BLACK) BLUE else onBlack(live.color)
        }
    }

    private fun appName(packageName: String) = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault("")

    // ---- Touch ----

    /** True while a finger is on the island. */
    var touching = false
        private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var used = true
    private val timer = Handler(Looper.getMainLooper())
    private val hold = Runnable {
        if (used) return@Runnable
        used = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        when (val shown = scene) {
            is Scene.Capsule -> actions.expand()
            is Scene.Card -> actions.manage(shown.live)
            else -> Unit
        }
    }

    /** Lets touches through everywhere but on the shape, with a little room around it. */
    private fun touchable(next: Scene?) {
        val region = Region()
        if (next != null) {
            val room = if (next is Scene.Capsule) dp(6) else 0
            fun add(at: RectF) = region.union(
                Rect(at.left.toInt() - room, 0, at.right.toInt() + room, at.bottom.toInt() + room),
            )
            add(target)
            bubbleTarget?.let(::add)
        }
        rootSurfaceControl?.setTouchableRegion(region)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        touchable(scene)
    }

    override fun onDetachedFromWindow() {
        timer.removeCallbacks(hold)
        motion.stop()
        super.onDetachedFromWindow()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> {
                if (scene is Scene.Card || scene is Scene.Saved) actions.collapse()
                return true
            }
            MotionEvent.ACTION_DOWN -> {
                touching = true
                used = false
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                timer.removeCallbacks(hold)
                press(false)
            }
        }
        return super.dispatchTouchEvent(event)
    }

    /** Takes a swipe that began on a button. */
    override fun onInterceptTouchEvent(event: MotionEvent) =
        event.actionMasked == MotionEvent.ACTION_MOVE && moved(event)

    private fun moved(event: MotionEvent) = abs(event.x - downX) > slop || abs(event.y - downY) > slop

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                timer.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                press(true)
            }
            // Acts as soon as the direction is clear, once for each touch.
            MotionEvent.ACTION_MOVE -> if (!used && moved(event)) {
                timer.removeCallbacks(hold)
                used = true
                swipe(event.x - downX, event.y - downY)
            }
            MotionEvent.ACTION_UP -> if (!used) {
                used = true
                tapped()
            }
        }
        return true
    }

    private fun tapped() {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        when (val shown = scene) {
            is Scene.Capsule -> if (onBubble()) actions.next() else actions.expand()
            is Scene.Card -> actions.open(shown.live)
            is Scene.Saved -> actions.openSaved(shown.id)
            null -> Unit
        }
    }

    private fun swipe(x: Float, y: Float) {
        val shown = scene
        if (shown !is Scene.Capsule) {
            if (abs(x) > abs(y) || y < 0) actions.collapse()
            return
        }
        when {
            abs(x) > abs(y) -> actions.next()
            y > 0 -> actions.expand()
            else -> actions.hide(shown.first)
        }
    }

    private fun onBubble() = bubbleTarget?.let {
        if (bubbleOnLeft) downX <= it.right + dp(2) else downX >= it.left - dp(2)
    } == true

    /** The capsule gives a little under the finger. */
    private fun press(down: Boolean) {
        val shape = if (scene is Scene.Capsule && down && onBubble()) bubble else pill
        listOf(pill, bubble).forEach { it.animate().cancel() }
        shape.pivotX = shape.bounds.centerX()
        shape.pivotY = shape.bounds.centerY()
        val scale = if (down) (if (scene is Scene.Capsule) 0.93f else 0.985f) else 1f
        listOf(pill, bubble).forEach {
            val to = if (it === shape) scale else 1f
            it.animate().scaleX(to).scaleY(to).setDuration(if (down) 90 else 260).start()
        }
    }

    private companion object {
        val GREY = Color.rgb(160, 160, 168)
        val BLUE = Color.rgb(122, 176, 255)
        val GREEN = Color.rgb(88, 222, 130)
        val AMBER = Color.rgb(255, 183, 77)
    }
}
