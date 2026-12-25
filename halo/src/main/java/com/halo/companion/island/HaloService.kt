package com.halo.companion.island

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.halo.companion.memo.ItemActivity
import com.halo.companion.memo.saveScreenshot
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val SAVED_FOR = 3_500L

/** Time for the shade, or the card, to leave the screen before it is captured. */
private const val CAPTURE_DELAY = 700L

/**
 * Draws the island and takes screenshots. An accessibility service is the one way an ordinary
 * app can draw over the status bar, where the camera is.
 */
class HaloService : AccessibilityService(), IslandActions {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private var island: IslandView? = null
    private var expanded = false
    private var saved: Pair<Long, String>? = null
    private var capturing = false

    /** Which activity is in front when two or more are running. */
    private var turn = 0

    /** A redraw nobody asked for by touching, so it waits until the finger is lifted. */
    private val tick: Runnable = Runnable {
        if (island?.touching == true) later(250) else draw()
    }

    private fun later(millis: Long) {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, millis)
    }

    private val dismissSaved = Runnable {
        saved = null
        draw()
    }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            expanded = false
            draw()
        }
    }
    private val button = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) = saveScreen()
    }

    override fun onServiceConnected() {
        instance = this
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        accessibilityButtonController.registerAccessibilityButtonCallback(button)
        LiveHub.onChange = { tick.run() }
        draw()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) {
            instance = null
            LiveHub.onChange = {}
            unregisterReceiver(screen)
            accessibilityButtonController.unregisterAccessibilityButtonCallback(button)
        }
        handler.removeCallbacksAndMessages(null)
        remove()
        return false
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        draw()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun draw() {
        handler.removeCallbacks(tick)
        val live = LiveHub.current()
        // The lock screen has Samsung's Now Bar, and in landscape the camera is at the side.
        val away = capturing ||
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            !getSystemService(PowerManager::class.java).isInteractive
        if (live.isEmpty()) expanded = false
        val confirmation = saved
        if (away || (confirmation == null && (live.isEmpty() || !enabled(this)))) {
            remove()
            return
        }

        val view = island ?: IslandView(this, this)
        val metrics = windows.currentWindowMetrics
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val cutout = metrics.windowInsets.displayCutout?.boundingRectTop?.takeUnless { it.isEmpty }
        val statusBar = metrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
        val centre = cutout?.centerX() ?: (metrics.bounds.width() / 2)
        val height = dp(32)
        val top = ((cutout?.centerY() ?: (statusBar / 2)) - height / 2).coerceAtLeast(0)
        val gap = (cutout?.width() ?: 0) + dp(8)

        val now = System.currentTimeMillis()
        val card = expanded && confirmation == null
        val first = live.getOrNull(turn % live.size.coerceAtLeast(1))
        val width = when {
            confirmation != null -> {
                view.showSaved(confirmation.first, confirmation.second, gap, height)
                view.capsuleWidth
            }
            card -> {
                view.showCard(first!!, now)
                metrics.bounds.width() - dp(16)
            }
            else -> {
                val second = if (live.size > 1) live[(turn + 1) % live.size] else null
                view.setPadding(0, 0, 0, 0)
                view.showCapsule(first!!, second, gap, height, now)
                view.capsuleWidth
            }
        }
        place(
            view,
            x = if (card) dp(8) else (centre - width / 2).coerceIn(0, (metrics.bounds.width() - width).coerceAtLeast(0)),
            y = top,
            width = if (card || confirmation != null) width else WindowManager.LayoutParams.WRAP_CONTENT,
        )
        if (first?.ticks == true && confirmation == null) handler.postDelayed(tick, 1000)
    }

    private fun place(view: IslandView, x: Int, y: Int, width: Int) {
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT // screen coordinates, not reading order
           
            this.x = x
            this.y = y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        if (island == null) {
            windows.addView(view, params)
            island = view
        } else {
            windows.updateViewLayout(view, params)
        }
    }

    private fun remove() {
        island?.let { windows.removeView(it) }
        island = null
    }

    override fun open(live: Live) {
        expanded = false
        live.open?.let { send(this, it) }
        draw()
    }

    override fun expand() {
        expanded = true
        draw()
    }

    override fun collapse() {
        expanded = false
        saved = null
        draw()
    }

    override fun next() {
        turn++
        draw()
    }

    override fun hide(live: Live) {
        expanded = false
        turn = 0
        LiveHub.hide(live.key)
    }

    override fun manage(live: Live) {
        expanded = false
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, live.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        draw()
    }

    override fun openSaved(id: Long) {
        saved = null
        startActivity(ItemActivity.intent(this, id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        draw()
    }

    override fun saveScreen() {
        if (capturing) return
        capturing = true
        expanded = false
        saved = null
        draw()
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        handler.postDelayed(::capture, CAPTURE_DELAY)
    }

    private fun capture() {
        val statusBar = windows.currentWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val buffer = result.hardwareBuffer
                val picture = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                buffer.close()
                capturing = false
                draw()
                if (picture == null) return failed("The screen could not be saved")
                worker.execute {
                    val item = runCatching { saveScreenshot(applicationContext, picture, statusBar) }
                    handler.post {
                        item.onSuccess {
                            saved = it.id to it.title
                            handler.removeCallbacks(dismissSaved)
                            handler.postDelayed(dismissSaved, SAVED_FOR)
                            draw()
                        }.onFailure { failed("The screen could not be saved") }
                    }
                }
            }

            override fun onFailure(errorCode: Int) {
                capturing = false
                draw()
                failed("The screen could not be saved")
            }
        })
    }

    private fun failed(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        /** Set while the service is switched on. */
        var instance: HaloService? = null
            private set

        fun enabled(context: Context) =
            context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("on", true)

        fun setEnabled(context: Context, on: Boolean) {
            context.getSharedPreferences("island", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
            instance?.draw()
        }
    }
}
