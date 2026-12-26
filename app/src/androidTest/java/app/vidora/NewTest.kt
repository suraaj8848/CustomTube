package app.vidora

import android.content.res.Configuration
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vidora.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What came with 1.1.0. */
@RunWith(AndroidJUnit4::class)
class NewTest : Hands() {
    private val p get() = vm.playing
    @Before fun start() { main { Prefs.captions.set(false) } ; open() }
    @After fun stop() { runCatching { main { wide.value = false; Peek.release(); p.stop() } } }
    private fun both(s: Setting<Boolean>, check: (Boolean) -> Unit) { for (on in listOf(true, false, true)) with(s to on) { try { check(on) } catch (e: Throwable) { throw AssertionError("${s.key}=$on: ${e.message}", e) } }; say("${s.key}: on and off work") }
    private fun play() { main { vm.playing.play(listOf(Item(Kind.VIDEO, FILM, "Test film", channel = "Tester")), 0, 90_000); vm.full = true }; assertTrue("plays: ${Now.problem.value}", wait(25.0) { p.playing }); Thread.sleep(500) }
    private fun full(on: Boolean) { main { wide.value = on }; assertTrue(wait(6.0) { (a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) == on }); Thread.sleep(900) }

    /** Subscriptions, a video, fullscreen, and then only the back button. */
    @Test fun backStepByStep() { play(); main { vm.full = false; vm.tab(Tab.HOME); vm.tab(Tab.SUBSCRIPTIONS); vm.full = true }; Thread.sleep(700); full(true)
        back(); assertTrue("1 leaves fullscreen", wait(3.0) { !wide.value && vm.full }); Thread.sleep(1200); assertTrue("the video page stays", main { vm.full && !wide.value })
        back(); assertTrue("2 makes the video small", wait(3.0) { !vm.full }); Thread.sleep(600); assertEquals(Page.Main(Tab.SUBSCRIPTIONS), main { vm.page }); assertTrue("it plays on", main { p.item != null })
        back(); assertTrue("3 goes home", wait(3.0) { vm.page == Page.Main(Tab.HOME) }); Thread.sleep(600)
        back(); assertTrue("4 leaves the app", wait(4.0) { !a.hasWindowFocus() })
    }
    @Test fun backThroughPages() { main { vm.tab(Tab.HOME); vm.tab(Tab.SUBSCRIPTIONS); vm.go(Page.History); vm.tab(Tab.YOU); vm.go(Page.Settings("look")) }; Thread.sleep(700)
        for (want in listOf(Page.Main(Tab.YOU), Page.History, Page.Main(Tab.SUBSCRIPTIONS), Page.Main(Tab.HOME))) { back(); assertTrue("$want, not ${main { vm.trail }}", wait(3.0) { vm.page == want }); Thread.sleep(400) } }
    /** An open panel under the video closes first. */
    @Test fun backAndPanels() { play(); assertTrue(shows("…more", 12.0, true)); tap("…more", part = true); assertTrue(shows("Description")); Thread.sleep(400); back(); Thread.sleep(700); assertNull(see("Description")); assertTrue(main { vm.full }); full(true)
        val y = a.resources.displayMetrics.heightPixels; assertTrue(wait(12.0) { vm.about?.related?.isNotEmpty() == true })
        both(Prefs.moreUp) { on -> drag(width * .5f, y * .75f, width * .5f, y * .25f); Thread.sleep(700); isThere(on, "More videos"); if (on) { assertTrue(main { wide.value && p.playing }); if (on) shot("more"); back(); Thread.sleep(600); isThere(false, "Close more videos"); assertTrue("still fullscreen", main { wide.value }) } }
        // Down closes it too, and a tap plays in fullscreen.
        drag(width * .5f, y * .75f, width * .5f, y * .25f); Thread.sleep(700); drag(width * .5f, y * .6f, width * .5f, y * .95f); Thread.sleep(700); isThere(false, "Close more videos"); assertTrue(main { wide.value })
        drag(width * .5f, y * .75f, width * .5f, y * .25f); Thread.sleep(700); tap(width * .2f, y * .7f); assertTrue("another video plays", wait(25.0) { p.item?.id != FILM && p.playing }); assertTrue(main { wide.value }); full(false)
    }
    private fun shot(n: String) = File(c.getExternalFilesDir(null), "new-$n.jpg").outputStream().use { ui.takeScreenshot()!!.copy(android.graphics.Bitmap.Config.ARGB_8888, false).compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }

    /** Works without internet too: then the page with recommendations says that it is offline. */
    @Test fun homeOnAndOff() { main { vm.tab(Tab.HOME) }
        both(Prefs.homeFeed) { on -> Thread.sleep(700); isThere(!on, "Recommendations are off. Search for something, or see what is new from your channels."); if (!on) { shot("home-off"); tap("Go to subscriptions"); assertTrue(wait(2.0) { vm.tab == Tab.SUBSCRIPTIONS }); back(); assertTrue(wait(2.0) { vm.tab == Tab.HOME }) } }
        with(Prefs.homeFeed to false) { main { a.recreate() }; Thread.sleep(1500) } }
    /** A new account gets nothing from YouTube. The page must still have videos. */
    @Test fun homeIsNeverEmpty() { val l = runBlocking { Yt.filled(emptyList()) }; say("shelves: " + l.map { "${it.title} ${it.items.size}" }); assertTrue(l.sumOf { it.items.size } >= 20); assertEquals("nothing twice", l.sumOf { it.items.size }, l.flatMap { it.items }.map { it.id }.toSet().size) }

    @Test fun holdToPlay() { main { vm.tab(Tab.HOME) }; with(Prefs.peekAuto to 0, Prefs.localHistory to true) { assertTrue(shows("Options for", 15.0, true)); Thread.sleep(1500)
        val before = Store.watched(5).map { it.id }
        both(Prefs.peekHold) { on -> hold(width / 2, 620f, 900) {}; if (on) { assertTrue("plays in the list", wait(20.0) { Peek.showing }); Thread.sleep(1500); shot("peek"); main { Peek.time() }; assertTrue(main { Peek.position } > 300); assertTrue("nothing was opened", main { p.item == null && !vm.full }); assertEquals("no history", before, Store.watched(5).map { it.id }); main { Peek.release() } }
            else { assertTrue("the menu comes instead", shows("Copy link")); assertNull(main { Peek.key }); back() }; Thread.sleep(700) }
        // Scrolled away it stops. Opened, it goes on where it was.
        hold(width / 2, 620f, 900) {}; assertTrue(wait(20.0) { Peek.showing }); drag(width / 2, 1700f, width / 2, 400f, 200); drag(width / 2, 1700f, width / 2, 400f, 200); assertTrue("stops", wait(4.0) { Peek.key == null }); repeat(4) { drag(width / 2, 700f, width / 2, 1900f, 200) }; Thread.sleep(900)
        hold(width / 2, 620f, 900) {}; assertTrue(wait(20.0) { Peek.showing }); val id = main { Peek.id }; Store.forgetPlace(id); assertTrue(wait(12.0) { Peek.time(); Peek.position > 4500 }); tap(width / 2, 620f); assertTrue(wait(20.0) { p.playing && p.item?.id == id }); assertTrue("goes on: ${main { p.player!!.currentPosition }}", main { p.player!!.currentPosition } > 3500); assertNull(main { Peek.key }) } }
    @Test fun playsByItself() { main { vm.tab(Tab.HOME) }; assertTrue(shows("Options for", 15.0, true))
        for (v in listOf(2, 0, 2)) with(Prefs.peekAuto to v) { main { Peek.release() }; drag(width / 2, 1500f, width / 2, 1200f, 300); Thread.sleep(300); drag(width / 2, 1200f, width / 2, 1500f, 300); assertEquals("setting $v", v != 0, wait(if (v == 0) 5.0 else 20.0) { Peek.showing }) } }

    /** Finished downloads move out and back in, play from both places, and nothing is left behind. */
    @Test fun whereDownloadsAre() { val id = SHORT; runBlocking { Downloads.remove(id).join() }; val names = { c.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf("_display_name", "relative_path"), "relative_path LIKE 'Movies/CustomTube%' AND owner_package_name=?", arrayOf(c.packageName), null)!!.use { q -> buildList { while (q.moveToNext()) add(q.getString(1) + q.getString(0)) } } }
        c.contentResolver.delete(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "relative_path LIKE 'Movies/CustomTube%' AND owner_package_name=?", arrayOf(c.packageName))
        fun load() { Downloads.add(Item(Kind.VIDEO, id, "Zoo: \"a/b\" हाथीहरूको बारेमा धेरै लामो शीर्षक भएको भिडियो हाथीहरूको बारेमा धेरै लामो शीर्षक भएको भिडियो 🐘🐘🐘"), 144); assertTrue("loads: ${Store.file(id)}", wait(40.0) { Store.file(id)?.state == Saved.DONE }) }
        fun plays() { main { Prefs.localHistory.set(false); vm.play(Item(Kind.VIDEO, id, "Zoo", channel = "T")) }; assertTrue("plays", wait(15.0) { p.playing }); assertTrue("from the file", PlaybackService.now != null && Streams.infos.value[id] == null); main { p.stop(); vm.full = false }; Thread.sleep(500); main { Prefs.localHistory.set(true) } }
        with(Prefs.filesOut to false, Prefs.downloadWifiOnly to false) { load(); val f = File(Store.file(id)!!.path!!); assertTrue(f.exists()); plays(); assertEquals(0, names().size)
            main { vm.go(Page.Settings("downloads")) }; tap("Keep downloads in the phone's files"); assertTrue("moves out", wait(10.0) { Downloads.outside(Store.file(id)?.path) }); Thread.sleep(500); say("${names()}"); assertEquals(1, names().size); assertFalse("no second copy", f.exists()); plays()
            main { vm.go(Page.Settings("downloads")) }; tap("Keep downloads in the phone's files"); assertTrue("moves in", wait(10.0) { Store.file(id)?.path?.startsWith("/") == true }); Thread.sleep(500); assertEquals(0, names().size); assertTrue(File(Store.file(id)!!.path!!).length() > 10_000); plays() }
        runBlocking { Downloads.remove(id).join() }
        with(Prefs.filesOut to true, Prefs.downloadWifiOnly to false) { load(); assertTrue("a new one goes out at once", Downloads.outside(Store.file(id)!!.path)); assertEquals(1, names().size); assertEquals("nothing inside", 0, Downloads.folder.listFiles()!!.count { it.name.startsWith(id) }); plays()
            // Another app deletes the file: it can be loaded again, and until then the video comes from YouTube.
            c.contentResolver.delete(Uri.parse(Store.file(id)!!.path), null, null); main { vm.tab(Tab.HOME); vm.tab(Tab.DOWNLOADS) }; assertTrue(wait(5.0) { Store.file(id)?.state == Saved.FAILED }); assertTrue(shows("The file is no longer on the phone. Tap to download it again."))
            Downloads.go(id); assertTrue("again", wait(40.0) { Store.file(id)?.state == Saved.DONE }); assertEquals(1, names().size)
            runBlocking { Downloads.remove(id).join() }; assertEquals("deleting takes the file away", 0, names().size) } }
    private companion object { const val FILM = "aqz-KE-bpKQ"; const val SHORT = "jNQXAC9IVRw" }
}
