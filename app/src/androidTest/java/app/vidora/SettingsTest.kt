package app.vidora

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vidora.ui.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The settings pages and their search. Needs no internet. */
@RunWith(AndroidJUnit4::class)
class SettingsTest : Hands() {
    @Test fun a_searchFindsEverySetting() {
        val missing = Prefs.all.map { it.key } - entries.mapNotNull { it.setting?.key }.toSet()
        // Not settings: the speed that was used last and the quality that was picked last.
        assertEquals(setOf("speed", "downloadQuality"), missing.toSet())
        assertEquals("titles must be unique", entries.size, entries.map { it.title }.toSet().size)
        for (e in entries) {
            assertEquals(e.title, findSettings(e.title).first().title)
            e.note?.let { n -> assertTrue("${e.title} by its description", e in findSettings(n)) }
            (e.title + " " + e.note.orEmpty()).simple().split(' ').filter { it.length > 2 }.forEach { w -> assertTrue("${e.title} by '$w'", e in findSettings(w)) }
        }
        fun top(q: String) = findSettings(q).map { it.title }
        for ((q, want) in listOf("ads" to "No adverts", "ads" to "Skip marked parts", "dark" to "Light or dark", "gallery" to "Theme", "ocean" to "Colour", "color" to "Colour", "sponsor" to "Skip marked parts", "background" to "Background play", "night mode" to "Light or dark", "subtitles" to "Always show captions", "2x" to "Hold for faster playback", "double" to "Double tap to skip", "HD" to "On Wi-Fi, up to", "picture in picture" to "Small window", "notifications" to "New video messages", "login" to "Google account", "dislike" to "Show dislike counts", "clickbait" to "Honest titles and pictures", "wifi" to "Only on Wi-Fi", "history" to "Watch history", "zoom" to "Pinch to fill the screen", "rotate" to "Turn the phone for fullscreen", "volume" to "Swipe for volume")) assertTrue("$q finds ${top(q)}", want in top(q))
        assertTrue(findSettings("qwertz").isEmpty()); assertTrue(findSettings("  ").isEmpty())
        say("settings: ${entries.size}, switches: ${entries.count { it.setting?.default is Boolean }}")
    }
    /** Types every title into the search, opens the result and flips the switch there with a finger. */
    private fun walk(list: List<Entry>) {
        open()
        for (e in list) {
            main { vm.tab(Tab.YOU) }; Thread.sleep(200); main { vm.go(Page.Settings(null)) }
            assertTrue(shows("Search settings")); tap("Search settings"); Thread.sleep(150)
            i.sendStringSync(e.title.map { if (it.code < 128) it else ' ' }.joinToString("").take(24)); Thread.sleep(250)
            // The first hit lies right below the search bar; the typed text itself is not a hit.
            assertTrue("no hit for ${e.title}: ${screen()}", shows(pages[e.page]!!.first, 3.0, true))
            val hit = see(listOfNotNull(pages[e.page]!!.first, e.note).joinToString(" · "), true) ?: error("hit not shown: ${e.title}: ${screen()}")
            tap(hit.exactCenterX(), hit.exactCenterY())
            assertTrue("page of ${e.title}: ${main { vm.page }}", wait(3.0) { (vm.page as? Page.Settings)?.let { it.part == e.page && it.show == e.title } == true })
            assertTrue("${e.title} is not visible on its page: ${screen()}", wait(3.0) { true } && run { var n = 0; while (inPage(e.title) == null && n++ < 30) Thread.sleep(100); inPage(e.title) != null }); Thread.sleep(450)
            val s = e.setting
            if (s?.default is Boolean && s !== Prefs.notify) { @Suppress("UNCHECKED_CAST") s as Setting<Boolean>
                val was = s.value; val r = inPage(e.title)!!
                tap(r.exactCenterX(), r.exactCenterY()); assertTrue("${e.title} flips", wait(2.0) { s.value != was }); assertEquals(!was, Prefs.store.getBoolean(s.key, was))
                Thread.sleep(120); val r2 = inPage(e.title)!!
                tap(r2.exactCenterX(), r2.exactCenterY()); assertTrue("${e.title} flips back", wait(2.0) { s.value == was })
            }
        }
        say("walked ${list.size}: ${list.count { it.setting?.default is Boolean }} switches")
    }
    @Test fun b_firstThird() = walk(entries.filterIndexed { n, _ -> n % 3 == 0 })
    @Test fun c_secondThird() = walk(entries.filterIndexed { n, _ -> n % 3 == 1 })
    @Test fun d_lastThird() = walk(entries.filterIndexed { n, _ -> n % 3 == 2 })
}
