package com.halo.companion.island

import android.graphics.Color
import android.os.Handler
import android.os.Looper

/** Pretend activities, for trying the island without starting anything. */
object Demo {
    private const val LENGTH = 120_000L
    private val handler = Handler(Looper.getMainLooper())
    private var steps = 0
    private val advance = Runnable { step() }

    fun start(packageName: String) {
        stop()
        steps = 0
        val stop = LiveAction("Stop demo", null) { stop() }
        LiveHub.put(
            Live(
                "demo:timer", Kind.TIMER, packageName, "Demo timer", "Tap outside to close",
                since = 2, clockBase = System.currentTimeMillis() + LENGTH, countDown = true, actions = listOf(stop),
            ),
        )
        this.packageName = packageName
        step()
    }

    private var packageName = ""

    private fun step() {
        if (steps > 100) return stop()
        LiveHub.put(
            Live(
                "demo:progress", Kind.PROGRESS, packageName, "Demo download", "holiday-photos.zip",
                since = 1, progress = steps++, max = 100, color = Color.rgb(90, 140, 255),
                actions = listOf(LiveAction("Stop demo", null) { stop() }),
            ),
        )
        handler.postDelayed(advance, LENGTH / 100)
    }

    fun stop() {
        handler.removeCallbacks(advance)
        LiveHub.remove("demo:timer")
        LiveHub.remove("demo:progress")
    }
}
