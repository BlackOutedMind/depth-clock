package com.halo.companion

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.halo.companion.island.FeedService
import com.halo.companion.island.HaloService

/** The two permissions Halo needs, and whether they really work. */
enum class Access(val title: String, val why: String, private val service: Class<*>) {
    ACCESSIBILITY(
        "Accessibility service", "Draws the island and takes a screenshot when you ask.", HaloService::class.java,
    ),
    NOTIFICATIONS(
        "Notification access", "Tells the island about timers, calls, navigation, downloads and music.",
        FeedService::class.java,
    );

    enum class State { OFF, ON_BUT_NOT_RUNNING, WORKING }

    private fun name(context: Context) = ComponentName(context, service)

    fun state(context: Context): State {
        val running = when (this) {
            ACCESSIBILITY -> HaloService.instance != null
            NOTIFICATIONS -> FeedService.connected
        }
        return when {
            running -> State.WORKING
            switchedOn(context) -> State.ON_BUT_NOT_RUNNING
            else -> State.OFF
        }
    }

    private fun switchedOn(context: Context) = when (this) {
        NOTIFICATIONS -> context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(name(context))
        ACCESSIBILITY -> runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == name(context) }
        }.getOrDefault(false)
    }

    /** Asks Android to start a service that is allowed but not running. */
    fun nudge(context: Context) {
        if (this == NOTIFICATIONS) runCatching { NotificationListenerService.requestRebind(name(context)) }
    }

    /** Opens the page nearest to the switch that this phone has. */
    fun open(context: Context) {
        val pages = when (this) {
            NOTIFICATIONS -> listOf(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, name(context).flattenToString(),
                ),
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            )
            ACCESSIBILITY -> listOf(
                // One UI keeps other apps' services on a page of their own.
                Intent("com.samsung.accessibility.installed_service"),
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            )
        }.map { it.pointAt(name(context).flattenToString()) }
        // Not every phone has every page, so take the first one that opens.
        pages.firstOrNull { runCatching { context.startActivity(it) }.isSuccess }
    }

    /** Settings scrolls to and flashes the row with this key, where it supports that. */
    private fun Intent.pointAt(row: String) = putExtra(":settings:fragment_args_key", row).putExtra(
        ":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", row) },
    )

    companion object {
        fun openAppInfo(context: Context) = context.startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ),
        )
    }
}
