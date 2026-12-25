package com.halo.companion.island

import android.view.Choreographer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min

/** One number pulled towards a target. Changing the target keeps the speed it already has. */
class Spring(var value: Float = 0f) {
    var target = value
    var velocity = 0f
    private var stiffness = 0f
    private var friction = 0f

    /** [response] is roughly how long it takes, in seconds. Below 1, [damping] lets it overshoot. */
    fun to(target: Float, response: Float, damping: Float) {
        this.target = target
        val speed = (2 * PI / response).toFloat()
        stiffness = speed * speed
        friction = 2 * damping * speed
    }

    fun jump(to: Float) {
        value = to
        target = to
        velocity = 0f
    }

    /** Moves on by [seconds] and says whether it is still moving. */
    fun step(seconds: Float, rest: Float): Boolean {
        // Small steps stay stable however late a frame is.
        var left = seconds
        while (left > 0) {
            val dt = min(left, 0.004f)
            velocity += (stiffness * (target - value) - friction * velocity) * dt
            value += velocity * dt
            left -= dt
        }
        if (abs(target - value) < rest && abs(velocity) < rest * 20) {
            jump(target)
            return false
        }
        return true
    }
}

/** Calls [frame] with the seconds since the last one, in step with the screen, until it says stop. */
class Motion(private val frame: (Float) -> Boolean) : Choreographer.FrameCallback {
    private var last = 0L
    var running = false
        private set

    fun start() {
        if (running) return
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(now: Long) {
        if (!running) return
        val seconds = if (last == 0L) 1 / 120f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        if (frame(seconds)) Choreographer.getInstance().postFrameCallback(this) else running = false
    }
}
