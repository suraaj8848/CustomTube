package app.vidora

import android.text.Layout
import androidx.media3.common.text.Cue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import app.vidora.ui.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Subtitles in the middle, their size, and the size of the app. Works without internet: files/test.mp4 is the video. */
@RunWith(AndroidJUnit4::class)
class SizeTest : Hands() {
    private val p get() = vm.playing
    @After fun stop() { runCatching { main { wide.value = false; p.stop(); Prefs.zoom.set(100) }; Store.dropFile(ID) } }
    private fun shot(n: String) { Thread.sleep(700); File(c.getExternalFilesDir(null), "size-$n.jpg").outputStream().use { ui.takeScreenshot()!!.copy(android.graphics.Bitmap.Config.ARGB_8888, false).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) } }
    private fun video() { val f = File(c.filesDir, "test.mp4"); assertTrue("test.mp4 is missing", f.exists()); val i = Item(Kind.VIDEO, ID, "A film with quite a long title that needs two lines", channel = "Tester"); Store.addFile(i, 360); Store.setFile(ID, Saved.DONE, f.length(), f.length(), f.path); main { vm.play(i, at = 60_000) }; assertTrue("plays: ${Now.problem.value}", wait(15.0) { p.playing }) }
    /** What YouTube's automatic subtitles look like: at the left edge, two lines apart from each other. */
    private val left = listOf("so this is the first line", "and this is the second one").mapIndexed { n, s -> Cue.Builder().setText(s).setPosition(0f).setPositionAnchor(Cue.ANCHOR_TYPE_START).setTextAlignment(Layout.Alignment.ALIGN_NORMAL).setLine(-2f + n, Cue.LINE_TYPE_NUMBER).build() }

    @Test fun subtitles() { open(); val one = main { p.middle(left) }.single()
        assertEquals("so this is the first line\nand this is the second one", "${one.text}"); assertEquals(Layout.Alignment.ALIGN_CENTER, one.textAlignment); assertEquals(Cue.DIMEN_UNSET, one.position); assertEquals(Cue.DIMEN_UNSET, one.line)
        assertTrue(main { p.middle(emptyList()) }.isEmpty()); assertTrue(main { p.middle(listOf(Cue.Builder().setText("  ").build())) }.isEmpty())
        val top = main { p.middle(left + Cue.Builder().setText("a sign").setLine(0.1f, Cue.LINE_TYPE_FRACTION).build()) }; assertEquals(2, top.size); assertEquals("a sign", "${top[0].text}")
        video(); for (s in listOf(80, 100, 200)) with(Prefs.captionSize to s) { main { p.words = p.middle(left) }; shot("words-$s") }
        main { wide.value = true }; Thread.sleep(2200); main { p.words = p.middle(left) }; shot("words-wide"); main { p.words = emptyList(); wide.value = false } }

    private fun pages(z: Int) { main { Prefs.zoom.set(z) }; open(); assertEquals(c.resources.displayMetrics.densityDpi * z / 100, a.resources.displayMetrics.densityDpi)
        video(); Thread.sleep(800); tap(width / 2, 250f); shot("$z-video"); main { vm.full = false }; Thread.sleep(700); main { vm.tab(Tab.DOWNLOADS) }; shot("$z-downloads")
        main { vm.go(Page.History) }; shot("$z-history"); tap("Options for A film", part = true); assertTrue(shows("Copy link")); shot("$z-menu"); back(); Thread.sleep(600); main { vm.tab(Tab.YOU) }; shot("$z-you"); main { vm.go(Page.Settings(null)) }; shot("$z-settings"); main { vm.go(Page.Settings("look")) }; shot("$z-look"); main { vm.go(Page.Settings("player")) }; shot("$z-player")
        main { vm.full = true; wide.value = true }; Thread.sleep(2500); tap(width / 2, 760f); shot("$z-wide"); if (see("Video settings") == null) tap(width / 2, 760f); tap("Video settings"); Thread.sleep(600); shot("$z-widemenu")
        // The last line must be reachable, also when the menu is taller than the screen.
        repeat(2) { drag(width / 2, 800f, width / 2, 250f, 200); Thread.sleep(400) }; isThere(true, "Small window"); back(); Thread.sleep(600); assertTrue(main { p.playing }); say("$z%: fine") }
    /** Narrow phones get fewer steps, and nothing outside of the steps is ever used. */
    @Test fun limits() { assertEquals(listOf(70, 180), Prefs.zooms(411).let { listOf(it.first(), it.last()) }); assertEquals(160, Prefs.zooms(360).last()); assertEquals(140, Prefs.zooms(320).last()); assertEquals(100, Prefs.zooms(200).last())
        for ((bad, want) in listOf(5000 to 180, -3 to 70, 0 to 70)) with(Prefs.zoom to bad) { assertEquals(want, Prefs.zoomNow) } }
    @Test fun small() = pages(70)
    @Test fun large() = pages(180)
    /** Changed in the settings: the app takes the new size at once, stays on its page, and the video goes on. */
    @Test fun changing() { open(); video(); main { vm.full = false; vm.go(Page.Settings("look")) }; Thread.sleep(700); val base = c.resources.displayMetrics.densityDpi
        for (z in listOf(180, 70, 110, 100)) { main { Prefs.zoom.set(z) }; Thread.sleep(1800); a = main { ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first() as MainActivity }
            assertEquals(base * z / 100, a.resources.displayMetrics.densityDpi); assertEquals(Page.Settings("look"), main { vm.page }); assertTrue("goes on at $z", main { p.playing }); assertTrue("page at $z", shows("Look")) }
        main { vm.full = true; wide.value = true }; Thread.sleep(2200); assertTrue(main { a.resources.configuration.orientation } == 2) }
    private companion object { const val ID = "aqz-KE-bpKQ" }
}
