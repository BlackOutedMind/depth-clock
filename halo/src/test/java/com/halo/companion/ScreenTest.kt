package com.halo.companion

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.halo.companion.island.FeedService
import com.halo.companion.island.Fit
import com.halo.companion.island.Frame
import com.halo.companion.island.HaloService
import com.halo.companion.island.IslandActions
import com.halo.companion.island.IslandView
import com.halo.companion.island.Kind
import com.halo.companion.island.Live
import com.halo.companion.island.LiveAction
import com.halo.companion.island.LiveHub
import com.halo.companion.island.Scene
import com.halo.companion.island.Spring
import com.halo.companion.island.frame
import com.halo.companion.island.hole
import com.halo.companion.island.topCutout
import com.halo.companion.memo.Category
import com.halo.companion.memo.Fact
import com.halo.companion.memo.FactType
import com.halo.companion.memo.ItemActivity
import com.halo.companion.memo.LibraryActivity
import com.halo.companion.memo.Memo
import com.halo.companion.memo.MemoStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val done = mutableListOf<String>()
    private val actions = object : IslandActions {
        override fun open(live: Live) { done += "open" }
        override fun expand() { done += "expand" }
        override fun collapse() { done += "collapse" }
        override fun next() { done += "next" }
        override fun hide(live: Live) { done += "hide" }
        override fun manage(live: Live) { done += "manage" }
        override fun saveScreen() { done += "save" }
        override fun openSaved(id: Long) { done += "saved" }
    }
    private val frame = Frame(width = 1233, camera = Rect(586, 20, 646, 80), height = 96)
    private val open get() = PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
    private val timer get() = Live(
        "t", Kind.TIMER, context.packageName, "Pasta timer", "Clock", clockBase = 565_000, countDown = true,
        actions = listOf(LiveAction("Pause", open), LiveAction("Cancel", open)),
    )
    private val download = Live("d", Kind.PROGRESS, "org.robolectric.default", "Downloading", "map-offline.zip", progress = 2, max = 5)
    private val art = Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888).apply {
        Canvas(this).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, 60f, 60f, Color.rgb(255, 90, 60), Color.rgb(90, 20, 120), Shader.TileMode.CLAMP)
        })
    }
    private val song = Live(
        "media:a", Kind.MEDIA, "a", "Midnight Train", "The Lanterns", art = art, playing = true,
        duration = 214_000, position = 83_000,
    )

    @After
    fun clear() = LiveHub.clear()

    @Test
    fun theServiceShowsAWindowOnlyWhileSomethingIsRunning() {
        val service = Robolectric.setupService(HaloService::class.java)
        ReflectionHelpers.callInstanceMethod<Any>(service, "onServiceConnected")
        val manager = service.getSystemService(WindowManager::class.java)
        fun windows() = Shadow.extract<ShadowWindowManagerImpl>(manager).views.filterIsInstance<IslandView>()

        assertEquals(0, windows().size)
        LiveHub.put(Live("t", Kind.TIMER, "a", "Timer", clockBase = System.currentTimeMillis() + 60_000, countDown = true))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, windows().size)
        service.expand()
        assertEquals(1, windows().size)
        HaloService.setEnabled(context, false)
        idle()
        assertEquals(0, windows().size)
        HaloService.setEnabled(context, true)
        LiveHub.remove("t")
        idle()
        assertEquals(0, windows().size)
        service.onUnbind(Intent())
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)

    private fun show(scene: Scene, now: Long = 0, settle: Boolean = true, frame: Frame = this.frame) = IslandView(context, actions).also {
        it.show(scene, frame, now)
        layout(it)
        if (settle) it.settle()
        layout(it)
    }

    private fun layout(view: IslandView) {
        view.measure(exactly(1233), exactly(view.windowHeight))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private fun touch(view: View, vararg points: Pair<Float, Float>, held: Long = 40) {
        done.clear()
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, at: Pair<Float, Float>) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, at.first, at.second, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, points.first())
        shadowOf(Looper.getMainLooper()).idleFor(held, TimeUnit.MILLISECONDS)
        points.drop(1).forEach { send(MotionEvent.ACTION_MOVE, it) }
        send(MotionEvent.ACTION_UP, points.last())
        idle()
    }

    @Test
    fun touchingTheCapsule() {
        val view = show(Scene.Capsule(timer, download))
        val middle = 616f to 50f
        touch(view, middle)
        assertEquals(listOf("expand"), done)
        // Holding expands once, and lifting the finger afterwards does nothing more.
        touch(view, middle, held = 900)
        assertEquals(listOf("expand"), done)
        touch(view, middle, 616f to 90f, 616f to 200f)
        assertEquals(listOf("expand"), done)
        touch(view, middle, 700f to 50f, 900f to 50f)
        assertEquals(listOf("next"), done)
        touch(view, middle, 616f to 5f, 616f to 0f)
        assertEquals(listOf("hide"), done)
    }

    @Test
    fun touchingTheCard() {
        val view = show(Scene.Card(song))
        touch(view, 500f to 200f)
        assertEquals(listOf("open"), done)
        touch(view, 500f to 300f, 500f to 200f, 500f to 60f)
        assertEquals(listOf("collapse"), done)
        touch(view, 500f to 200f, held = 900)
        assertEquals(listOf("manage"), done)
        val save = ArrayList<View>().also { view.findViewsWithText(it, "Save screen", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION) }.single()
        save.performClick()
        assertEquals("save", done.last())
    }

    @Test
    fun springsKeepTheirSpeedAndSettle() {
        val spring = Spring(0f)
        spring.to(100f, 0.4f, 0.74f)
        repeat(12) { spring.step(1 / 120f, 0.4f) }
        val speed = spring.velocity
        assertTrue(speed > 0)
        spring.to(0f, 0.4f, 0.74f)
        assertEquals(speed, spring.velocity)
        var frames = 0
        while (spring.step(1 / 120f, 0.4f)) frames++
        assertEquals(0f, spring.value)
        assertTrue("took $frames frames", frames < 150)
    }

    @Test
    fun theCameraIsFoundInDifferentKindsOfCutout() {
        // A strip from the top edge down to the bottom of the hole.
        assertEquals(Rect(510, 34, 570, 94), hole(Rect(510, 0, 570, 94), 1080, 100, 60))
        // The hole alone.
        assertEquals(Rect(510, 30, 570, 90), hole(Rect(510, 30, 570, 90), 1080, 100, 60))
        // Not reported.
        assertEquals(Rect(510, 20, 570, 80), hole(null, 1080, 100, 60))
        // Reported far wider than it is.
        assertEquals(540, hole(Rect(300, 0, 780, 90), 1080, 100, 60).centerX())
    }

    @Test
    fun theOutlineOfTheCameraIsUsedWhenItIsKnown() {
        val hole = Path().apply { addCircle(1500f, 50f, 30f, Path.Direction.CW) }
        // Near a corner, the box Android reports reaches the side of the screen.
        assertEquals(Rect(1470, 20, 1530, 80), topCutout(listOf(Rect(1470, 20, 1968, 80)), hole, 100))
        assertEquals(Rect(1470, 0, 1530, 80), topCutout(listOf(Rect(1470, 0, 1530, 80)), null, 100))
        // An outline somewhere else says nothing about this box.
        assertEquals(Rect(10, 0, 70, 80), topCutout(listOf(Rect(10, 0, 70, 80)), hole, 100))
        // On an unfolded phone turned sideways, the camera is half way down the side.
        assertEquals(null, topCutout(listOf(Rect(0, 1400, 90, 1460)), null, 100))
        assertEquals(null, topCutout(emptyList(), null, 100))
    }

    @Test
    fun theIslandMovesWhenThePhoneIsUnfolded() {
        val service = Robolectric.setupService(HaloService::class.java)
        ReflectionHelpers.callInstanceMethod<Any>(service, "onServiceConnected")
        val manager = service.getSystemService(WindowManager::class.java)
        fun island() = Shadow.extract<ShadowWindowManagerImpl>(manager).views.filterIsInstance<IslandView>().singleOrNull()
        fun screen(qualifiers: String) {
            RuntimeEnvironment.setQualifiers(qualifiers)
            service.onConfigurationChanged(service.resources.configuration)
            idle()
        }
        LiveHub.put(timer)
        idle()
        val folded = island()
        assertNotNull(folded)
        Fit.WIDTH.set(service, 20)
        assertEquals(1233, frame(service).width)

        // Nearly square, and wider than it is tall once the bars are taken off.
        screen("w750dp-h740dp-land-xxhdpi")
        val unfolded = island()
        assertNotNull(unfolded)
        assertNotSame(folded, unfolded)
        assertEquals(2250, frame(service).width)
        assertEquals("the other screen's adjustment is left out", 0, Fit.WIDTH.get(service))

        screen("w411dp-h891dp-port-xxhdpi")
        assertNotNull(island())
        assertEquals(20, Fit.WIDTH.get(service))
        // An ordinary phone on its side still hides it.
        screen("w891dp-h411dp-land-xxhdpi")
        assertNull(island())
        service.onUnbind(Intent())
    }

    @Test
    fun theIslandFitsRoundACameraNearACorner() {
        listOf("right" to 1130, "left" to 40).forEach { (name, x) ->
            val at = Frame(width = 1233, camera = Rect(x, 20, x + 60, 80), height = 96)
            listOf(
                "capsule" to Scene.Capsule(timer, download), "music" to Scene.Capsule(song, null),
                "card" to Scene.Card(timer),
            ).forEach { (what, scene) -> save(show(scene, frame = at), "corner-$name-$what") }
        }
        val at = Frame(width = 1233, camera = Rect(1130, 20, 1190, 80), height = 96)
        val view = show(Scene.Capsule(timer, download), frame = at)
        touch(view, 1100f to 50f)
        assertEquals(listOf("expand"), done)
        touch(view, 850f to 50f)
        assertEquals(listOf("next"), done)
    }

    @Test
    fun drawTheIsland() {
        save(show(Scene.Capsule(timer, download)), "capsule")
        save(show(Scene.Capsule(song, null)), "capsule-music")
        save(show(Scene.Card(timer)), "card")
        save(show(Scene.Card(download)), "card-progress")
        save(show(Scene.Card(song)), "card-music")
        save(show(Scene.Saved(1, "Summer Jazz Night")), "saved")
    }

    private fun save(view: IslandView, name: String) = save(view, name, view.width, view.height)

    @Test
    fun permissionsCountAsWorkingOnlyOnceTheirServiceRuns() {
        assertEquals(Access.State.OFF, Access.ACCESSIBILITY.state(context))
        assertEquals(Access.State.OFF, Access.NOTIFICATIONS.state(context))
        save(Robolectric.buildActivity(LibraryActivity::class.java).setup().get().window.decorView.also { idle() }, "setup", 1233, 2673)

        Settings.Secure.putString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "other.app/.Service:com.halo.companion/.island.HaloService",
        )
        shadowOf(context.getSystemService(NotificationManager::class.java))
            .setNotificationListenerAccessGranted(ComponentName(context, FeedService::class.java), true)
        assertEquals(Access.State.ON_BUT_NOT_RUNNING, Access.ACCESSIBILITY.state(context))
        assertEquals(Access.State.ON_BUT_NOT_RUNNING, Access.NOTIFICATIONS.state(context))

        val service = Robolectric.setupService(HaloService::class.java)
        ReflectionHelpers.callInstanceMethod<Any>(service, "onServiceConnected")
        assertEquals(Access.State.WORKING, Access.ACCESSIBILITY.state(context))
        service.onUnbind(Intent())
        assertEquals(Access.State.ON_BUT_NOT_RUNNING, Access.ACCESSIBILITY.state(context))
    }

    @Test
    fun theAccessibilityServiceKeepsItsSwitch() {
        // Asking for the accessibility button makes Settings hide the on/off switch.
        val xml = context.resources.getXml(R.xml.halo_service)
        while (xml.next() != XmlPullParser.START_TAG) Unit
        val flags = xml.getAttributeIntValue("http://schemas.android.com/apk/res/android", "accessibilityFlags", 0)
        assertEquals(0, flags and AccessibilityServiceInfo.FLAG_REQUEST_ACCESSIBILITY_BUTTON)
    }

    @Test
    fun drawTheScreens() {
        val store = MemoStore(context)
        val item = store.add(
            Memo(created = System.currentTimeMillis(), text = "Summer Jazz Night", title = "Summer Jazz Night",
                summary = "An open air concert in the park with food stalls", category = Category.EVENT,
                facts = listOf(Fact(FactType.DATE, "Friday at 8pm", 1), Fact(FactType.LINK, "example.com/jazz"))),
        )
        store.close()
        val library = Robolectric.buildActivity(LibraryActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        screen(library.window.decorView, "library")
        val detail = Robolectric.buildActivity(ItemActivity::class.java, ItemActivity.intent(context, item.id)).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        screen(detail.window.decorView, "item")
    }

    private fun screen(view: View, name: String) = save(view, name, view.width, view.height)

    private fun save(view: View, name: String, width: Int, height: Int) {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(Color.rgb(90, 110, 140))
        view.draw(canvas)
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
