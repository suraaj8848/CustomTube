package app.vidora

import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** What does not need YouTube. */
@RunWith(AndroidJUnit4::class)
class PhoneTest {
    private val c = InstrumentationRegistry.getInstrumentation().targetContext

    /** The login may never be readable in the app's files. */
    @Test fun loginIsEncrypted() {
        val p = GlobalPreferences.instance(c); val old = p.oAuth2AccountData; val secret = "refresh-token-TOPSECRET-äß漢"
        try {
            p.setOAuth2AccountData(secret); assertEquals(secret, p.oAuth2AccountData)
            // As after a restart: the key has to come from the phone's key store again.
            Class.forName("com.liskovsoft.sharedutils.prefs.Vault").getDeclaredField("sKey").apply { isAccessible = true }.set(null, null)
            assertEquals(secret, p.oAuth2AccountData)
            Thread.sleep(500)
            val files = File(c.applicationInfo.dataDir).walk().filter { it.isFile && it.length() < 5_000_000 && "cache" !in it.path }.toList()
            assertTrue(files.any { it.extension == "xml" })
            files.forEach { assertFalse(it.path, String(it.readBytes(), Charsets.ISO_8859_1).contains("TOPSECRET")) }
        } finally { p.setOAuth2AccountData(old) }
    }
    @Test fun placesAndPercents() {
        val i = Item(Kind.VIDEO, "test0000001", "Test", durationMs = 100_000)
        Store.keepPlace(i, 40_000, 100_000); assertEquals(40_000, Store.place(i.id)); assertEquals(40, Store.percents.value[i.id])
        Store.keepPlace(i, 99_000, 100_000); assertEquals(0, Store.place(i.id)); assertEquals(100, Store.percents.value[i.id])
        Store.readPercents(); assertEquals(100, Store.percents.value[i.id])
        Store.forgetPlace(i.id); assertNull(Store.percents.value[i.id]); assertTrue(Store.watched().none { it.id == i.id })
    }
    /** Lists rules, links and what SponsorBlock answers. */
    @Test fun rulesAndLinks() {
        val s = InstrumentationRegistry.getInstrumentation()
        val a = s.startActivitySync(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        val vm = androidx.lifecycle.ViewModelProvider(a)[Vm::class.java]
        val list = listOf(Item(Kind.VIDEO, "a", "Good film", channel = "Nice"), Item(Kind.VIDEO, "b", "A PRANK again", channel = "Nice"), Item(Kind.VIDEO, "c", "Other", channel = "Bad"), Item(Kind.VIDEO, "d", "Tiny", short = true), Item(Kind.VIDEO, "e", "Now", live = true))
        val words = Prefs.hiddenWords.value; val channels = Prefs.hiddenChannels.value; val live = Prefs.hideLive.value
        try {
            Prefs.hiddenWords.set("prank, xyz"); Prefs.hiddenChannels.set(setOf("Bad")); Prefs.hideLive.set(true)
            assertEquals(listOf("a"), vm.visible(list).map { it.id })
        } finally { Prefs.hiddenWords.set(words); Prefs.hiddenChannels.set(channels); Prefs.hideLive.set(live) }
        s.runOnMainSync { assertFalse(vm.link("https://example.com/watch?v=aqz-KE-bpKQ")); assertFalse(vm.link("just words")) }
        runBlocking { for (id in listOf("kJQP7kiw5Fk", "9bZkp7q19f0", "JGwWNGJdvx8", "OPf0YbXqDm0")) Log.i("VT", "skips $id: " + runCatching { Skips.ask(id, Skips.kinds.keys).map { "${it.kind} ${it.from}-${it.to}" } }) }
    }
}
