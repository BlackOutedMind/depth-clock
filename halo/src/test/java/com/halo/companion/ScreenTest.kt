package com.halo.companion

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Looper
import android.view.View
import android.view.WindowManager
import com.halo.companion.island.HaloService
import com.halo.companion.island.IslandActions
import com.halo.companion.island.IslandView
import com.halo.companion.island.Kind
import com.halo.companion.island.Live
import com.halo.companion.island.LiveAction
import com.halo.companion.island.LiveHub
import com.halo.companion.memo.Category
import com.halo.companion.memo.Fact
import com.halo.companion.memo.FactType
import com.halo.companion.memo.ItemActivity
import com.halo.companion.memo.LibraryActivity
import com.halo.companion.memo.Memo
import com.halo.companion.memo.MemoStore
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val actions = object : IslandActions {
        override fun open(live: Live) = Unit
        override fun expand() = Unit
        override fun collapse() = Unit
        override fun next() = Unit
        override fun hide(live: Live) = Unit
        override fun manage(live: Live) = Unit
        override fun saveScreen() = Unit
        override fun openSaved(id: Long) = Unit
    }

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
        assertEquals(0, windows().size)
        HaloService.setEnabled(context, true)
        LiveHub.remove("t")
        assertEquals(0, windows().size)
        service.onUnbind(Intent())
    }

    @Test
    fun drawTheIsland() {
        val open = PendingIntent.getActivity(context, 0, Intent(), PendingIntent.FLAG_IMMUTABLE)
        val icon = Icon.createWithResource(context, android.R.drawable.ic_lock_idle_alarm)
        val timer = Live("t", Kind.TIMER, "a", "Pasta timer", icon = icon, clockBase = 565_000, countDown = true,
            actions = listOf(LiveAction("Pause", open), LiveAction("Cancel", open)))
        val download = Live("d", Kind.PROGRESS, "b", "Downloading", text = "map-offline.zip", progress = 2, max = 5,
            icon = Icon.createWithResource(context, android.R.drawable.stat_sys_download))
        val view = IslandView(context, actions)

        view.showCapsule(timer, download, gap = 120, height = 96, now = 0)
        draw(view, "capsule", width = null)
        view.showCard(timer, now = 0)
        draw(view, "card", width = 1185)
        view.showCard(download, now = 0)
        draw(view, "card-progress", width = 1185)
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

    private fun draw(view: View, name: String, width: Int?) {
        val spec = width?.let { View.MeasureSpec.makeMeasureSpec(it, View.MeasureSpec.EXACTLY) }
            ?: View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(spec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        save(view, name, view.width, view.height)
    }

    private fun save(view: View, name: String, width: Int, height: Int) {
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(Color.rgb(90, 110, 140))
        view.draw(canvas)
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
