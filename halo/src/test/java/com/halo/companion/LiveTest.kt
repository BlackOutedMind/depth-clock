package com.halo.companion

import android.app.Notification
import com.halo.companion.island.Kind
import com.halo.companion.island.Live
import com.halo.companion.island.LiveHub
import com.halo.companion.island.arrange
import com.halo.companion.island.clock
import com.halo.companion.island.liveFrom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveTest {
    private fun builder() = Notification.Builder(RuntimeEnvironment.getApplication(), "c")
        .setSmallIcon(android.R.drawable.ic_menu_add).setContentTitle("Title").setOngoing(true)

    private fun read(n: Notification) = liveFrom("k", "other.app", n, 0)

    @After
    fun clear() = LiveHub.clear()

    @Test
    fun notificationsAreSortedIntoKinds() {
        val timer = read(builder().setUsesChronometer(true).setChronometerCountDown(true).setWhen(90_000).build())!!
        assertEquals(Kind.TIMER, timer.kind)
        assertEquals("1:00", timer.badge(30_000))

        val call = read(builder().setCategory(Notification.CATEGORY_CALL).setUsesChronometer(true).setWhen(5_000).build())!!
        assertEquals(Kind.CALL, call.kind)
        assertEquals("0:05", call.badge(10_000))

        val download = read(builder().setProgress(200, 50, false).build())!!
        assertEquals(Kind.PROGRESS, download.kind)
        assertEquals("25%", download.badge(0))

        assertEquals(Kind.NAVIGATION, read(builder().setCategory(Notification.CATEGORY_NAVIGATION).build())!!.kind)
    }

    @Test
    fun ordinaryMessagesAndMediaNotificationsAreLeftOut() {
        assertNull(read(builder().build()))
        assertNull(read(builder().setOngoing(false).setProgress(10, 1, false).build()))
        val media = builder().setProgress(10, 1, false).build()
        media.extras.putBoolean(Notification.EXTRA_MEDIA_SESSION, true)
        assertNull(read(media))
    }

    @Test
    fun callsComeFirstAndSwipedOnesStayHidden() {
        val music = Live("m", Kind.MEDIA, "a", "Song")
        val call = Live("c", Kind.CALL, "b", "Someone")
        assertEquals(listOf(call, music), arrange(listOf(music, call), emptySet()))

        LiveHub.put(music)
        LiveHub.put(call)
        LiveHub.hide("c")
        LiveHub.put(call)
        assertEquals(listOf(music), LiveHub.current())
        LiveHub.remove("c")
        LiveHub.put(call)
        assertEquals(listOf(call, music), LiveHub.current())
    }

    @Test
    fun musicMovesOnOnlyWhileItPlaysAndReturnsAfterItsSessionEnds() {
        val song = Live("media:a", Kind.MEDIA, "a", "Song", playing = true, position = 1_000, positionAt = 10_000, duration = 5_000)
        assertEquals(3_000, song.positionNow(12_000))
        assertEquals(5_000, song.positionNow(60_000))
        assertEquals(1_000, song.copy(playing = false).positionNow(60_000))

        LiveHub.setMedia(listOf(song))
        LiveHub.hide("media:a")
        LiveHub.setMedia(listOf(song))
        assertEquals(emptyList<Live>(), LiveHub.current())
        LiveHub.setMedia(emptyList())
        LiveHub.setMedia(listOf(song))
        assertEquals(listOf(song), LiveHub.current())
    }

    @Test
    fun timesReadLikeAClock() {
        assertEquals("0:00", clock(-5_000))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
