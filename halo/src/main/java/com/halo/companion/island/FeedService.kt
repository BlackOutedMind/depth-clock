package com.halo.companion.island

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** How long paused music stays on the island. */
private const val PAUSED_FOR = 120_000L

/** Reads notifications and media sessions. Nothing it reads is stored or sent anywhere. */
class FeedService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val callbacks = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private val pausedAt = HashMap<MediaSession.Token, Long>()
    private var controllers = emptyList<MediaController>()
    private val sessions by lazy { getSystemService(MediaSessionManager::class.java) }
    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }
    private val refresh = Runnable { publishMedia() }

    override fun onListenerConnected() {
        connected = true
        val me = ComponentName(this, FeedService::class.java)
        sessions.addOnActiveSessionsChangedListener(sessionsChanged, me, handler)
        watch(sessions.getActiveSessions(me))
        activeNotifications?.forEach(::onNotificationPosted)
    }

    override fun onListenerDisconnected() {
        connected = false
        sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
        watch(emptyList())
        LiveHub.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val live = liveFrom(sbn.key, sbn.packageName, sbn.notification, sbn.postTime)
        if (live == null) LiveHub.remove(sbn.key) else LiveHub.put(live)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = LiveHub.remove(sbn.key)

    private fun watch(active: List<MediaController>) {
        controllers = active
        val tokens = active.map { it.sessionToken }.toSet()
        callbacks.keys.filter { it !in tokens }.forEach { token ->
            callbacks.remove(token)?.let { (controller, callback) -> controller.unregisterCallback(callback) }
            pausedAt.remove(token)
        }
        active.filter { it.sessionToken !in callbacks }.forEach { controller ->
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
                override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
            }
            controller.registerCallback(callback, handler)
            callbacks[controller.sessionToken] = controller to callback
        }
        publishMedia()
    }

    private fun publishMedia() {
        handler.removeCallbacks(refresh)
        val now = SystemClock.elapsedRealtime()
        val shown = controllers.mapNotNull { controller ->
            val token = controller.sessionToken
            val state = controller.playbackState ?: return@mapNotNull null
            val playing = state.state == PlaybackState.STATE_PLAYING
            if (playing) {
                pausedAt[token] = 0
            } else {
                // Only something that was playing while we watched is worth keeping.
                if (state.state != PlaybackState.STATE_PAUSED) return@mapNotNull null
                val since = pausedAt[token] ?: return@mapNotNull null
                if (since == 0L) pausedAt[token] = now
                val left = PAUSED_FOR - (now - pausedAt.getValue(token))
                if (left <= 0) return@mapNotNull null
                handler.postDelayed(refresh, left)
            }
            val data = controller.metadata
            val elapsed = if (playing) ((now - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else 0
            Live(
                key = "media:${controller.packageName}",
                kind = Kind.MEDIA,
                packageName = controller.packageName,
                title = data?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
                text = data?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
                art = data?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                    ?: data?.getBitmap(MediaMetadata.METADATA_KEY_ART),
                open = controller.sessionActivity,
                media = controller,
                playing = playing,
                duration = data?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0,
                position = state.position + elapsed.coerceAtLeast(0),
                positionAt = System.currentTimeMillis(),
                since = now,
            )
        }
        LiveHub.setMedia(shown)
    }

    companion object {
        /** True while Android is passing notifications on. */
        var connected = false
            private set
    }
}
