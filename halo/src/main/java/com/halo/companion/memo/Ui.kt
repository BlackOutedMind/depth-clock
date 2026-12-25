package com.halo.companion.memo

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.halo.companion.R
import kotlin.math.roundToInt

fun Activity.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

/** A scrolling column that keeps clear of the system bars and keyboard. */
fun Activity.page(): LinearLayout {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(24))
    }
    val scroll = ScrollView(this).apply {
        addView(column)
        setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }
    setContentView(scroll)
    return column
}

fun Activity.rounded(color: Int, radius: Int) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
}

fun LinearLayout.card(): LinearLayout = LinearLayout(context).also { card ->
    val activity = context as Activity
    card.orientation = LinearLayout.VERTICAL
    card.background = activity.rounded(activity.getColor(R.color.card), 24)
    card.setPadding(activity.dp(18), activity.dp(16), activity.dp(18), activity.dp(16))
    addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = activity.dp(12) })
}

fun LinearLayout.words(value: String, size: Float = 15f, secondary: Boolean = false, bold: Boolean = false): TextView =
    TextView(context).also {
        it.text = value
        it.textSize = size
        it.setTextColor(context.getColor(R.color.text))
        if (secondary) it.alpha = 0.65f
        if (bold) it.typeface = Typeface.DEFAULT_BOLD
        addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

/** A pill button; filled with the accent colour when [on]. */
fun Activity.chip(value: String, on: Boolean = false, run: () -> Unit) = TextView(this).apply {
    text = value
    textSize = 14f
    setTextColor(if (on) Color.WHITE else getColor(R.color.text))
    background = rounded(getColor(if (on) R.color.accent else R.color.chip), 20)
    gravity = android.view.Gravity.CENTER
    minHeight = dp(40)
    setPadding(dp(16), dp(8), dp(16), dp(8))
    setOnClickListener { run() }
}
