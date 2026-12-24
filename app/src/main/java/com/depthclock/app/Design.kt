package com.depthclock.app

enum class ClockLayout { ROW, STACKED }

/** Everything that defines one widget. Positions are fractions, so it survives resizing. */
data class Design(
    val font: String = "system",
    /** Index into [ClockFonts.WEIGHTS]. */
    val weight: Int = 2,
    val color: Int = 0xFFFFFFFF.toInt(),
    /** Take the colour from the lock screen wallpaper instead of [color]. */
    val wallpaperColor: Boolean = false,
    val layout: ClockLayout = ClockLayout.ROW,
    /** Height of the digits block, as a fraction of the widget height. */
    val size: Float = 0.5f,
    val stretch: Float = 1f,
    val clockX: Float = 0.5f,
    val clockY: Float = 0.45f,
    val showDate: Boolean = true,
    val depth: Boolean = true,
    /** Transparent widget that lines up with the same photo used as home wallpaper. */
    val blend: Boolean = false,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val zoom: Float = 1f,
    /** Where the widget sits on the home screen (blend mode only). */
    val frameX: Float = 0.5f,
    val frameY: Float = 0.1f,
    val wallpaperZoom: Float = 1f,
)
