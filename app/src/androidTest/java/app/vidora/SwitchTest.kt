package app.vidora

import android.content.res.Configuration
import android.media.AudioManager
import androidx.media3.common.C
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.vidora.ui.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Every switch on and off, by what the app really does then. */
@RunWith(AndroidJUnit4::class)
class SwitchTest : Hands() {
    private val p get() = vm.playing
    @Before fun start() { main { Prefs.captions.set(false) }; open() }
    @After fun stop() { runCatching { main { wide.value = false; p.stop() } } }

    private fun play(id: String = FILM, at: Long = 90_000, vararg more: String) {
        main { val l = (listOf(id) + more).map { Item(Kind.VIDEO, it, "Test $it", channel = "Tester") }; vm.playing.play(l, 0, at); vm.full = true }
        assertTrue("$id does not play: ${Now.problem.value}", wait(25.0) { p.playing && p.item?.id == id }); Thread.sleep(500)
    }
    private val y get() = 400f
    private fun full(on: Boolean) { main { wide.value = on }; assertTrue(wait(6.0) { (a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) == on }); Thread.sleep(900) }
    private fun at() = main { p.player!!.currentPosition }
    private fun both(s: Setting<Boolean>, check: (Boolean) -> Unit) { for (on in listOf(true, false, true)) with(s to on) { try { check(on) } catch (e: Throwable) { throw AssertionError("${s.key}=$on: ${e.message}", e) } }; say("${s.key}: on and off work") }

    @Test fun tapAndHold() { play()
        both(Prefs.doubleTap) { on -> Thread.sleep(900); val b = at(); tap(width * .85f, y); Thread.sleep(90); tap(width * .85f, y); Thread.sleep(350); val d = at() - b; assertEquals("moved $d", on, d > 8000) }
        with(Prefs.seekStep to 30) { Thread.sleep(900); val b = at(); tap(width * .85f, y); Thread.sleep(90); tap(width * .85f, y); Thread.sleep(350); assertTrue(at() - b in 28_000..34_000) }
        both(Prefs.hold) { on -> Thread.sleep(1200); hold(width * .5f, y, 900) { assertEquals(if (on) 2f else 1f, main { p.player!!.playbackParameters.speed }) }; Thread.sleep(300); assertEquals(1f, main { p.player!!.playbackParameters.speed }) }
    }
    // With volume or light switched off, a swipe up opens more videos there instead. NewTest looks at that.
    @Test fun swipes() = with(Prefs.moreUp to false) { play()
        both(Prefs.swipeFull) { on -> drag(width * .5f, 600f, width * .5f, 250f); assertEquals(on, wait(2.0) { wide.value }); if (on) { Thread.sleep(1500); drag(width * .5f, 300f, width * .5f, 800f); assertTrue("closes", wait(3.0) { !wide.value }); Thread.sleep(1500) } }
        full(true); with(Prefs.swipeFull to false) { drag(width * .5f, 300f, width * .5f, 800f); assertFalse(wait(1.0) { !wide.value }) }
        val m = c.getSystemService(AudioManager::class.java)
        both(Prefs.swipeVolume) { on -> m.setStreamVolume(AudioManager.STREAM_MUSIC, 3, 0); drag(width * .85f, 850f, width * .85f, 450f); Thread.sleep(250); assertEquals(on, m.getStreamVolume(AudioManager.STREAM_MUSIC) > 3) }
        both(Prefs.swipeLight) { on -> main { a.window.attributes = a.window.attributes.apply { screenBrightness = .3f } }; drag(width * .15f, 850f, width * .15f, 450f); Thread.sleep(250); assertEquals(on, main { a.window.attributes.screenBrightness } > .35f) }
        both(Prefs.pinch) { on -> val v = { find(a.window.decorView)!!.resizeMode }; pinch(width * .5f, 500f, 300f, 120f); Thread.sleep(400); assertEquals(0, main(v)); pinch(width * .5f, 500f, 120f, 420f); Thread.sleep(400); assertEquals(if (on) androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM else 0, main(v)); if (on) pinch(width * .5f, 500f, 420f, 120f) }
        full(false)
    }
    @Test fun lockButton() { play(); full(true)
        both(Prefs.screenLock) { on -> controls("Exit fullscreen"); Thread.sleep(150); isThere(on, "Lock screen"); Thread.sleep(300) }
        full(false)
    }
    private fun find(v: android.view.View): androidx.media3.ui.PlayerView? = v as? androidx.media3.ui.PlayerView ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
    /** Shows the buttons on the video, whether or not they were there already. */
    private fun controls(known: String) { repeat(4) { if (see(known) != null) return; tap(width * .5f, if (wide.value) 760f else 250f); if (shows(known, 2.6)) return }; fail("no controls") }
    private fun menu() { controls("Video settings"); tap("Video settings"); assertTrue(shows("Playback speed")); Thread.sleep(500) }
    private fun close() { back(); Thread.sleep(700) }

    @Test fun menus() { play()
        both(Prefs.soundOnly) { on -> menu(); isThere(true, "Loop video"); isThere(on, "Sound only"); close() }
        with(Prefs.soundOnly to true) { main { Now.soundOnly.value = true }; assertTrue("no picture is loaded", wait(3.0) { PlaybackService.now!!.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) }); main { Prefs.soundOnly.set(false) }; assertTrue("picture is back", wait(3.0) { !Now.soundOnly.value && !PlaybackService.now!!.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO) }) }
        both(Prefs.sleepTimer) { on -> menu(); isThere(on, "Sleep timer"); close() }
        with(Prefs.sleepTimer to true) { main { Now.sleep.value = System.currentTimeMillis() + 60_000; Prefs.sleepTimer.set(false) }; assertTrue(wait(2.0) { Now.sleep.value == 0L }); main { Prefs.sleepTimer.set(true); Now.sleep.value = System.currentTimeMillis() + 700 }; assertTrue("the timer stops the video", wait(3.0) { !p.playing }); main { p.toggle() } }
        both(Prefs.pip) { on -> menu(); isThere(on, "Small window"); close() }
        both(Prefs.fastSpeeds) { on -> menu(); tap("Playback speed"); assertTrue(shows("1.25×")); Thread.sleep(400); assertEquals(if (on) 4f else 2f, if (hasMore("3×")) 4f else 2f); close() }
    }
    /** The last speeds are at the end of a row that has to be pushed. */
    private fun hasMore(t: String): Boolean { val r = see("1.25×")!!; repeat(2) { drag(width * .8f, r.exactCenterY(), width * .2f, r.exactCenterY(), 200); Thread.sleep(400) }; return see(t) != null }

    @Test fun buttonsUnderTheVideo() { play()
        both(Prefs.downloads) { on -> isThere(on, "Download"); main { vm.full = false }; Thread.sleep(700); isThere(on, "Downloads"); main { vm.full = true }; Thread.sleep(700) }
        fun row() { val r = see("Share")!!; drag(width * .8f, r.exactCenterY(), width * .1f, r.exactCenterY(), 250); Thread.sleep(500) }
        fun back() { val r = see("Save") ?: see("Sound only") ?: return; drag(width * .1f, r.exactCenterY(), width * .9f, r.exactCenterY(), 200); Thread.sleep(400); }
        both(Prefs.timeLinks) { on -> Thread.sleep(1200); row(); runCatching { val r = see("Save") ?: see("Sound only")!!; drag(width * .8f, r.exactCenterY(), width * .1f, r.exactCenterY(), 250) }; Thread.sleep(500); isThere(on, "Copy link at", true); back(); back(); back() }
        both(Prefs.previews) { on -> controls("Seek bar"); val r = see("Seek bar")!!; val t = android.os.SystemClock.uptimeMillis(); drag(width * .4f, r.exactCenterY(), width * .6f, r.exactCenterY(), 500) { Thread.sleep(700); isThere(on, "Preview") }; Thread.sleep(700) }
    }
    @Test fun turningThePhone() { play()
        try { both(Prefs.turnFull) { on -> ui.setRotation(android.app.UiAutomation.ROTATION_FREEZE_90); assertEquals(on, wait(3.0) { wide.value }); main { wide.value = false; a.requestedOrientation = -1 }; ui.setRotation(android.app.UiAutomation.ROTATION_FREEZE_0); Thread.sleep(1500) } } finally { ui.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE) }
    }
    @Test fun leavingTheApp() { play()
        fun again() { c.startActivity(android.content.Intent(c, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(1500); main { if (!p.playing) p.toggle(); vm.full = true }; assertTrue(wait(8.0) { p.playing }); Thread.sleep(800) }
        with(Prefs.background to true) { both(Prefs.pip) { on -> Thread.sleep(400); home(); assertEquals(on, wait(2.5) { inPip.value }); again() } }
        with(Prefs.pip to false) { both(Prefs.background) { on -> Thread.sleep(400); home(); Thread.sleep(1800); assertEquals(on, main { PlaybackService.now!!.isPlaying }); again() } }
    }
    @Test fun whatComesNext() {
        both(Prefs.autoplay) { on -> play(SHORT, 0); assertTrue("next is known", wait(8.0) { Now.following.value?.first == SHORT }); main { p.seek(p.duration - 700) }; assertEquals(on, wait(9.0) { p.item?.id != SHORT }) }
        both(Prefs.rememberSpeed) { on -> play(FILM, 60_000, SHORT); main { p.speed(1.5f) }; Thread.sleep(300); main { p.forward() }; assertTrue(wait(6.0) { p.item?.id == SHORT }); Thread.sleep(300); assertEquals(if (on) 1.5f else 1f, main { PlaybackService.now!!.playbackParameters.speed }); main { p.speed(1f) } }
    }
    @Test fun historyAndPlaces() {
        fun leave(at: Long) { Store.forgetPlace(FILM); play(FILM, at); main { p.pause() }; Thread.sleep(700) }
        both(Prefs.localHistory) { on -> leave(120_000); assertEquals(on, Store.watched().any { it.id == FILM }) }
        with(Prefs.incognito to true) { leave(120_000); assertTrue(Store.watched().none { it.id == FILM }) }
        leave(120_000); both(Prefs.resume) { on -> play(FILM, -1); assertEquals(on, at() > 100_000); main { p.stop() }; Store.keepPlace(Item(Kind.VIDEO, FILM, "x", durationMs = 634_000), 120_000, 634_000) }
        Store.forgetPlace(FILM)
    }
    @Test fun soundAndCaptions() { Downloads.remove(SONG); Thread.sleep(300); play(SONG, 30_000)
        val level = Streams.infos.value[SONG]!!.volumeLevel; say("level $level")
        both(Prefs.evenLoudness) { on -> Thread.sleep(300); assertEquals(if (on && level in .05f..1f) level else 1f, main { PlaybackService.now!!.volume }) }
        both(Prefs.skipSilence) { on -> assertTrue(wait(2.0) { PlaybackService.now!!.skipSilenceEnabled == on }) }
        both(Prefs.originalAudio) { on -> assertTrue(wait(2.0) { (PlaybackService.now!!.trackSelectionParameters.preferredAudioRoleFlags == C.ROLE_FLAG_MAIN) == on }) }
        both(Prefs.captions) { on -> Thread.sleep(700); assertEquals(on, main { PlaybackService.now!!.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT) }) }
        with(Prefs.qualityWifi to 360) { assertTrue(wait(9.0) { PlaybackService.now!!.trackSelectionParameters.maxVideoHeight == 360 }); assertTrue("360p arrives", wait(25.0) { p.height in 1..360 }) }
    }
    @Test fun helpers() {
        with(Prefs.sponsorKinds to setOf("music_offtopic"), Prefs.sponsorAsk to false) {
            both(Prefs.sponsor) { on -> play(MARKED, 0); assertEquals(on, wait(8.0) { PlaybackService.now!!.currentPosition > 21_000 }); if (!on) assertTrue(Now.skips.value.isEmpty()) }
            both(Prefs.sponsorAsk) { on -> play(MARKED, 0); if (on) { assertTrue(wait(8.0) { Now.offer.value != null }); assertTrue(at() < 15_000); assertTrue(shows("Skip ", 1.0, true)) } else assertTrue(wait(8.0) { PlaybackService.now!!.currentPosition > 21_000 }) }
        }
        with(Prefs.sponsorKinds to emptySet<String>(), Prefs.sponsorAsk to false) { play(MARKED, 0); assertFalse(wait(4.0) { PlaybackService.now!!.currentPosition > 21_000 }) }
        both(Prefs.dislikes) { on -> assertEquals(on, wait(if (on) 8.0 else 2.0) { vm.about?.dislikes != null }) }
        both(Prefs.dearrow) { on -> val i = Item(Kind.VIDEO, MARKED, "x"); Honest.want(i); assertEquals(on, Honest.of(MARKED) !== Honest.of("nothing here")) }
    }
    @Test fun lists() {
        val l = listOf(Item(Kind.VIDEO, "a", "Good"), Item(Kind.VIDEO, "b", "A prank", channel = "x"), Item(Kind.VIDEO, "c", "Other", channel = "Bad"), Item(Kind.VIDEO, "d", "Tiny", short = true), Item(Kind.VIDEO, "e", "Now", live = true), Item(Kind.VIDEO, "f", "Soon", upcoming = true), Item(Kind.VIDEO, "g", "Seen", watched = 100))
        with(Prefs.hiddenWords to "prank", Prefs.hiddenChannels to setOf("Bad"), Prefs.hideShorts to false, Prefs.hideLive to false, Prefs.hideUpcoming to false, Prefs.hideWatched to false, Prefs.wordsOn to false, Prefs.channelsOn to false) {
            assertEquals(l, vm.visible(l))
            for ((s, id) in listOf(Prefs.hideShorts to "d", Prefs.hideLive to "e", Prefs.hideUpcoming to "f", Prefs.hideWatched to "g", Prefs.wordsOn to "b", Prefs.channelsOn to "c")) both(s) { on -> assertEquals(if (on) l.filter { it.id != id } else l, vm.visible(l)) }
        }
        both(Prefs.plainLinks) { on -> val s = "https://www.youtube.com/redirect?event=x&q=https%3A%2F%2Fexample.com%2Fa"; assertEquals(if (on) "https://example.com/a" else s, plainLink(s)) }
        // The menu of a video, here in the history of this phone.
        Store.keepPlace(Item(Kind.VIDEO, FILM, "Film", channel = "Tester", durationMs = 600_000), 60_000, 600_000)
        main { vm.go(Page.History) }
        fun options(what: String, on: Boolean) { tap("Options for Film"); assertTrue(shows("Copy link")); Thread.sleep(500); isThere(on, what); close() }
        both(Prefs.markWatched) { on -> options("Mark as watched", on) }
        both(Prefs.channelsOn) { on -> options("Hide Tester", on) }
        both(Prefs.downloads) { on -> options("Download", on) }
        Store.forgetPlace(FILM)
    }
    @Test fun playlists() {
        main { vm.link("https://www.youtube.com/playlist?list=UUSMOQeBJ2RAnuFungnQOxLg") }; assertTrue(shows("Play all", 12.0)); assertTrue("the playlist has videos", shows("Options for", 12.0, true))
        both(Prefs.playlistTools) { on -> main { vm.go(Page.History) }; Thread.sleep(400); main { vm.back() }; Thread.sleep(600); isThere(on, "Search in this playlist"); tap("More"); assertTrue(shows("Load the whole list")); isThere(on, "Play from the end"); close() }
    }
    @Test fun downloadsAndMessages() {
        val w = WorkManager.getInstance(c); Store.dropFile(SHORT)
        fun state() = w.getWorkInfosForUniqueWork("downloads").get().lastOrNull()
        with(Prefs.downloads to false) { Store.addFile(Item(Kind.VIDEO, SHORT, "Zoo"), 144); Downloads.go(SHORT); Thread.sleep(4000); assertEquals("nothing loads", Saved.WAITING, Store.file(SHORT)!!.state)
            main { Prefs.downloads.set(true) }; assertTrue("goes on: ${state()}", wait(30.0) { Store.file(SHORT)?.state == Saved.DONE }) }
        both(Prefs.copyOut) { on -> main { vm.tab(Tab.HOME); vm.tab(Tab.DOWNLOADS) }; tap("Options for Zoo"); assertTrue(shows("Share link")); Thread.sleep(500); isThere(on, "Copy to the phone's Movies folder"); close() }
        both(Prefs.downloadWifiOnly) { on -> Downloads.pause(SHORT); Thread.sleep(200); Downloads.networkRule(); Store.setFile(SHORT, Saved.WAITING); Downloads.networkRule(); Thread.sleep(500); assertEquals(if (on) NetworkType.UNMETERED else NetworkType.CONNECTED, state()!!.constraints.requiredNetworkType) }
        Downloads.remove(SHORT)
        both(Prefs.notify) { on -> Thread.sleep(700); assertEquals(on, w.getWorkInfosForUniqueWork("new").get().any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }) }
    }
    @Test fun look() { val seen = HashSet<Int>()
        for (t in listOf("light", "dark", "black")) with(Prefs.theme to t) { Thread.sleep(700); val s = ui.takeScreenshot()!!; seen += s.copy(android.graphics.Bitmap.Config.ARGB_8888, false).getPixel(5, s.height / 2) }
        assertEquals(3, seen.size)
    }
    /** Every theme in light and dark: the home page still shows videos, can be moved, and the menu of a video opens. */
    @Test fun themes() { main { vm.tab(Tab.HOME) }; assertTrue(shows("Options for", 15.0, true)); val looks = HashSet<Int>()
        for (s in Style.entries) for (t in listOf("light", "dark")) with(Prefs.style to s.id, Prefs.theme to t) { Thread.sleep(900); assertTrue("${s.id} $t", shows("Options for", 4.0, true))
            val b = ui.takeScreenshot()!!.copy(android.graphics.Bitmap.Config.ARGB_8888, false); var h = 0; for (y in 300 until 2000 step 90) for (x in 40 until b.width step 90) h = h * 31 + b.getPixel(x, y); looks += h
            java.io.File(c.getExternalFilesDir(null), "look-${s.id}-$t.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }
            if (t == "dark") { drag(width / 2, 1700f, width / 2, 700f, 200); Thread.sleep(500); tap("Options for", part = true); assertTrue(shows("Copy link")); close(); drag(width / 2, 600f, width / 2, 1900f, 200); Thread.sleep(600) } }
        assertEquals("they all look different", 2 * Style.entries.size, looks.size) }
    /** Every colour in light, dark and black: text and buttons stay readable. */
    @Test fun colours() { main { vm.tab(Tab.YOU) }; Thread.sleep(500); main { vm.go(Page.Settings("look")) }; val bars = HashSet<Int>()
        for (k in paints) for (t in listOf("light", "dark", "black")) with(Prefs.colour to k.id, Prefs.theme to t) { Thread.sleep(300)
            val b = ui.takeScreenshot()!!.copy(android.graphics.Bitmap.Config.ARGB_8888, false); val ground = b.getPixel(6, b.height / 2); bars += ground
            val far = (120 until 300 step 2).maxOf { x -> (175..215 step 2).maxOf { y -> val p = b.getPixel(x, y); contrast(p, ground) } }
            assertTrue("${k.id} $t: contrast of the title is $far", far > 9)
            if (t == "dark") java.io.File(c.getExternalFilesDir(null), "colour-${k.id}.jpg").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, it) } }
        assertTrue("grounds: ${bars.size}", bars.size > paints.size) }
    private fun light(p: Int) = 0.2126 * ch(p shr 16 and 255) + 0.7152 * ch(p shr 8 and 255) + 0.0722 * ch(p and 255)
    private fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
    private fun contrast(a: Int, b: Int) = light(a).let { x -> val y = light(b); (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }
    private companion object { const val FILM = "aqz-KE-bpKQ"; const val SHORT = "jNQXAC9IVRw"; const val SONG = "dQw4w9WgXcQ"; const val MARKED = "kJQP7kiw5Fk" }
}
