package app.vidora

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the app the same way with the extra features off and on, while the traffic is recorded outside (see ./traffic). */
@RunWith(AndroidJUnit4::class)
class TrafficTest : Hands() {
    private val extras get() = listOf(Prefs.sponsor, Prefs.sponsorAsk, Prefs.dislikes, Prefs.dearrow, Prefs.notify, Prefs.previews, Prefs.downloads)
    /** Leaves the switches as they are: putting them back here would already be new traffic. `reset` does it when nobody records any more. */
    private fun use(on: Boolean) { main { extras.forEach { it.set(on) } }
        open(); assertTrue("home", shows("Options for", 15.0, true)); Thread.sleep(2500)
        main { vm.playing.play(listOf(Item(Kind.VIDEO, "kJQP7kiw5Fk", "Song", channel = "Tester")), 0, 0); vm.full = true }
        assertTrue(wait(25.0) { vm.playing.playing }); Thread.sleep(9000); main { vm.playing.stop() }; Thread.sleep(1000)
    }
    @Test fun off() = use(false)
    @Test fun on() = use(true)
    @Test fun reset() { main { extras.forEach { @Suppress("UNCHECKED_CAST") (it as Setting<Any>).set(it.default) } } }
}
