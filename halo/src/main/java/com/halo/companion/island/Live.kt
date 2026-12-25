package com.halo.companion.island

import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaController

/** In order of importance: the island shows the first of these that is running. */
enum class Kind { CALL, NAVIGATION, TIMER, UPDATE, PROGRESS, MEDIA }

class LiveAction(val title: String, val intent: PendingIntent?, val run: () -> Unit = {})

/** One thing happening right now, from a notification or a media session. */
data class Live(
    val key: String,
    val kind: Kind,
    val packageName: String,
    val title: String,
    val text: String = "",
    val since: Long = 0,
    /** Wall clock time a chronometer counts from, or down to. */
    val clockBase: Long? = null,
    val countDown: Boolean = false,
    val progress: Int = 0,
    val max: Int = 0,
    /** A few characters the app asked to show in a small space. */
    val shortText: String? = null,
    val icon: Icon? = null,
    /** A caller's photo or a turn arrow. */
    val large: Icon? = null,
    val art: Bitmap? = null,
    /** The app's colour for its notification, or 0. */
    val color: Int = 0,
    val open: PendingIntent? = null,
    val actions: List<LiveAction> = emptyList(),
    val media: MediaController? = null,
    val playing: Boolean = false,
    val duration: Long = 0,
    val position: Long = 0,
    /** Wall clock time at which [position] was true. */
    val positionAt: Long = 0,
) {
    fun positionNow(now: Long): Long {
        val moved = if (playing) (now - positionAt).coerceAtLeast(0) else 0
        return if (duration > 0) (position + moved).coerceAtMost(duration) else position + moved
    }

    /** What the right side of the collapsed capsule says. */
    fun badge(now: Long): String = when {
        clockBase != null -> clock(if (countDown) clockBase - now else now - clockBase)
        !shortText.isNullOrBlank() -> shortText.take(7)
        // Maps puts the distance to the turn first: "200 m · Main Street".
        kind == Kind.NAVIGATION -> DISTANCE.find("$title $text")?.value.orEmpty()
        max > 0 -> "${(progress * 100L / max).coerceIn(0, 100)}%"
        else -> ""
    }

    /** How far along it is, from 0 to 1, when the app says. */
    fun share(): Float? = if (max > 0) (progress.toFloat() / max).coerceIn(0f, 1f) else null

    /** True when the island has to redraw every second. */
    val ticks get() = clockBase != null || (kind == Kind.MEDIA && playing)
}

private val DISTANCE = Regex("\\b\\d+(?:[.,]\\d+)?\\s?(?:km|mi|m|ft|yd|min)\\b")

fun clock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** The live activity a notification describes, or null when it is an ordinary one. */
fun liveFrom(key: String, packageName: String, n: Notification, postTime: Long): Live? {
    val extras = n.extras
    // Media is read from its session, which also gives position and controls.
    if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return null
    if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
    if (n.flags and Notification.FLAG_ONGOING_EVENT == 0) return null

    val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
    val chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) && n.`when` > 0
    val promoted = extras.getBoolean(EXTRA_PROMOTED)
    val kind = when {
        n.category == Notification.CATEGORY_CALL -> Kind.CALL
        n.category == Notification.CATEGORY_NAVIGATION -> Kind.NAVIGATION
        chronometer -> Kind.TIMER
        promoted -> Kind.UPDATE
        max > 0 -> Kind.PROGRESS
        else -> return null
    }
    return Live(
        key = key,
        kind = kind,
        packageName = packageName,
        title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
        text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
        since = postTime,
        clockBase = if (chronometer) n.`when` else null,
        countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN),
        progress = extras.getInt(Notification.EXTRA_PROGRESS),
        max = max,
        shortText = extras.getCharSequence(EXTRA_SHORT_TEXT)?.toString(),
        icon = n.smallIcon,
        large = if (kind == Kind.CALL || kind == Kind.NAVIGATION) n.getLargeIcon() else null,
        color = n.color,
        open = n.contentIntent,
        actions = n.actions.orEmpty()
            // Replying inline needs a keyboard, which the island does not have.
            .filter { it.actionIntent != null && it.remoteInputs.isNullOrEmpty() }
            .take(3)
            .map { LiveAction(it.title?.toString().orEmpty(), it.actionIntent) },
    )
}

// Android 16 Live Updates, by their extra names so older releases are read the same way.
private const val EXTRA_PROMOTED = "android.requestPromotedOngoing"
private const val EXTRA_SHORT_TEXT = "android.shortCriticalText"

/** The activities to show: most important first, without the ones swiped away. */
fun arrange(all: Collection<Live>, hidden: Set<String>): List<Live> =
    all.filter { it.key !in hidden }
        .sortedWith(compareBy<Live> { it.kind.ordinal }.thenByDescending { it.since })
