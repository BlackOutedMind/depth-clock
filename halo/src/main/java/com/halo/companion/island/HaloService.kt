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
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.halo.companion.memo.ItemActivity
import com.halo.companion.memo.saveScreenshot
import java.util.concurrent.Executors

private const val SAVED_FOR = 3_500L

/** Stands in for the item's id until it has one. */
const val SAVING = 0L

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
        if (away) return remove()
        if (confirmation == null && (live.isEmpty() || !enabled(this))) return leave()

        val first = live.getOrNull(turn % live.size.coerceAtLeast(1))
        val scene = when {
            confirmation != null -> Scene.Saved(confirmation.first, confirmation.second)
            expanded -> Scene.Card(first!!)
            else -> Scene.Capsule(first!!, if (live.size > 1) live[(turn + 1) % live.size] else null)
        }
        val view = island ?: add()
        view.show(scene, frame(this), System.currentTimeMillis())
        if (first?.ticks == true && confirmation == null) {
            // Just after the second changes, so the time never lags or skips.
            later(1000 - System.currentTimeMillis() % 1000 + 5)
        }
    }

    private fun add(): IslandView {
        // Dark controls, whatever the phone's theme, because the island is always black.
        val dark = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault)
        val view = IslandView(dark, this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            view.windowHeight,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            title = "Halo island"
        }
        windows.addView(view, params)
        island = view
        return view
    }

    /** Slides back into the camera, for when an activity ends. */
    private fun leave() {
        val view = island ?: return
        view.leave { if (island === view) remove() }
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
        draw()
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
        if (id == SAVING) return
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
                // Said at once, because reading the text takes a moment.
                if (picture != null) saved = SAVING to "Reading the text…"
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
                        }.onFailure {
                            dismissSaved.run()
                            failed("The screen could not be saved")
                        }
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

        /** Shows a change to the island's position at once. */
        fun refresh() {
            instance?.draw()
        }
    }
}
