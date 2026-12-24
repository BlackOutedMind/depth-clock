package com.depthclock.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.util.Log
import android.widget.RemoteViews
import java.util.concurrent.Executors

/** Runs widget work off the main thread while keeping the broadcast alive. */
private val worker = Executors.newSingleThreadExecutor()

private fun BroadcastReceiver.inBackground(block: () -> Unit) {
    val pending = goAsync()
    worker.execute {
        try {
            block()
        } catch (error: Exception) {
            Log.e("DepthClock", "Widget update failed", error)
        } finally {
            pending.finish()
        }
    }
}

/**
 * The home screen widget. TextClock ticks by itself, so there are no alarms or services:
 * this only runs when a widget is added, resized or edited, and for colour refreshes.
 */
class DepthClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        inBackground { ids.forEach { update(context, it) } }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle,
    ) {
        inBackground { update(context, id) }
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = DesignStore(context)
        ids.forEach { store.delete(it.toString()) }
    }

    companion object {
        fun component(context: Context) = ComponentName(context, DepthClockWidget::class.java)

        /** Portrait size of a placed widget, or of a 4 x 2 widget if it is not known yet. */
        fun size(context: Context, id: Int): Dimensions {
            val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
            val density = context.resources.displayMetrics.density
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            if (width <= 0 || height <= 0) return defaultSize(context)
            return Dimensions((width * density).toInt(), (height * density).toInt())
        }

        fun defaultSize(context: Context): Dimensions {
            val width = (ClockRenderer.screen(context).width * 0.92f).toInt()
            return Dimensions(width, (width * 0.55f).toInt())
        }

        fun update(context: Context, id: Int) {
            val store = DesignStore(context)
            val slot = if (store.exists(id.toString())) id.toString() else DesignStore.DEFAULT
            val views = ClockRenderer.render(
                context, store.load(slot), store.art(slot), size(context, id),
            ).views
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context, 0, Intent(AlarmClock.ACTION_SHOW_ALARMS),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            AppWidgetManager.getInstance(context).updateAppWidget(id, views)
        }
    }
}

/** Gives a widget pinned from inside the app the design that was on screen. */
class PinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        inBackground {
            DesignStore(context).copy(DesignStore.DEFAULT, id.toString())
            DepthClockWidget.update(context, id)
        }
    }
}

/**
 * Companion clock for Samsung's lock screen. One UI only shows one-colour, one-row widgets
 * there and tints them with the colour chosen for the lock screen clock, so this stays plain.
 */
class LockClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { update(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle,
    ) {
        update(context, manager, id)
    }

    private fun update(context: Context, manager: AppWidgetManager, id: Int) {
        val width = manager.getAppWidgetOptions(id)
            .getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val layout = if (width in 1..109) R.layout.lock_clock_tiny else R.layout.lock_clock_small
        manager.updateAppWidget(id, RemoteViews(context.packageName, layout))
    }
}
