package app.vidora

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.vidora.ui.*
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Breaks things on purpose. The app may complain, but it must not crash, hang or forget. */
@RunWith(AndroidJUnit4::class)
class FaultTest : Hands() {
    private val p get() = vm.playing
    @Volatile private var watching = true
    @Volatile private var longest = 0L
    @Volatile private var where = ""
    @Before fun start() { open()
        // Measures how long the screen is ever stuck, and where.
        val home = Handler(Looper.getMainLooper())
        Thread { while (watching) { val l = CountDownLatch(1); val t = SystemClock.uptimeMillis(); home.post { l.countDown() }
            if (!l.await(700, TimeUnit.MILLISECONDS)) { val s = Looper.getMainLooper().thread.stackTrace.filter { "vidora" in it.className || "liskov" in it.className }.take(4).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }; l.await(20, TimeUnit.SECONDS); if (SystemClock.uptimeMillis() - t > longest) where = s }
            longest = maxOf(longest, SystemClock.uptimeMillis() - t); Thread.sleep(50) } }.start() }
    @After fun stop() { App.fault = null; shell("svc wifi enable"); shell("svc data enable"); runCatching { main { wide.value = false; p.stop() } }; watching = false; say("longest hang of the screen: $longest ms $where"); assertTrue("the screen hung for $longest ms at $where", longest < 4000) }
    private fun shell(c: String) = ui.executeShellCommand(c).use { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes().decodeToString() }
    private fun media(c: Interceptor.Chain) = c.request().url.host.endsWith("googlevideo.com")
    private fun answer(c: Interceptor.Chain, code: Int, body: ByteArray, vararg h: Pair<String, String>) = Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(code).message("test").apply { h.forEach { header(it.first, it.second) } }.body(body.toResponseBody()).build()
    private fun state(id: String = ZOO) = Store.file(id)?.state
    private fun fresh() { Downloads.remove(ZOO); Thread.sleep(500) }
    private fun halves() = Downloads.half.listFiles().orEmpty().filter { it.name.startsWith(ZOO) }
    private fun play(id: String, at: Long = 0) = main { p.play(listOf(Item(Kind.VIDEO, id, "Test", channel = "Tester")), 0, at); vm.full = true }

    @Test fun downloadEmptyAnswers() { fresh(); val asked = AtomicInteger()
        App.fault = Interceptor { c -> if (media(c)) { asked.incrementAndGet(); answer(c, 206, ByteArray(0), "Content-Range" to "bytes 0-0/9999") } else c.proceed(c.request()) }
        Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); assertTrue("gives up: ${state()}", wait(40.0) { state() == Saved.FAILED }); assertTrue("asked ${asked.get()} times", asked.get() < 12)
        App.fault = null; Downloads.go(ZOO); assertTrue("works again: ${Store.file(ZOO)}", wait(25.0) { state() == Saved.DONE }); fresh() }
    @Test fun downloadGarbage() { fresh()
        App.fault = Interceptor { c -> if (media(c)) { val r = c.proceed(c.request()); val n = r.body.bytes().size; answer(c, r.code, Random(1).nextBytes(n), "Content-Range" to r.header("Content-Range").orEmpty()) } else c.proceed(c.request()) }
        Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); assertTrue("notices: ${state()}", wait(30.0) { state() == Saved.FAILED }); assertTrue("nothing damaged is kept: ${halves()}", halves().isEmpty())
        App.fault = null; Downloads.go(ZOO); assertTrue("starts anew: ${Store.file(ZOO)}", wait(25.0) { state() == Saved.DONE }); fresh() }
    @Test fun downloadCutOff() { fresh(); val n = AtomicInteger()
        // Every answer breaks off in the middle, and every third request does not arrive at all.
        App.fault = Interceptor { c -> if (!media(c)) c.proceed(c.request()) else if (n.incrementAndGet() % 3 == 0) throw IOException("cut") else { val r = c.proceed(c.request()); val all = r.body.bytes(); answer(c, r.code, all.copyOf(maxOf(1, all.size * 2 / 3)), "Content-Range" to r.header("Content-Range").orEmpty()) } }
        Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); assertTrue("finishes: ${Store.file(ZOO)} after ${n.get()}", wait(50.0) { state() == Saved.DONE })
        App.fault = null; android.media.MediaMetadataRetriever().run { setDataSource(Store.file(ZOO)!!.path); assertTrue(extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() in 18_000..20_000); assertNotNull(getFrameAtTime(9_000_000)); release() }; fresh() }
    @Test fun downloadPauseCounts() { for (after in listOf(0L, 60, 250, 700)) { fresh(); App.fault = Interceptor { c -> if (media(c)) Thread.sleep(1500); c.proceed(c.request()) }
        Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); Thread.sleep(200 + after); Downloads.pause(ZOO); Thread.sleep(5000); assertEquals("paused after $after", Saved.PAUSED, state()) }
        App.fault = null; Downloads.go(ZOO); assertTrue(wait(25.0) { state() == Saved.DONE }); fresh() }
    @Test fun downloadHammer() { fresh(); val ids = listOf(ZOO, "aaaaaaaaaa1", "aaaaaaaaaa2")
        // Not one real request to the video servers. It is about eight fingers pressing everything at once.
        App.fault = Interceptor { c -> if (media(c)) { Thread.sleep(30); throw IOException("cut") } else c.proceed(c.request()) }
        val end = SystemClock.uptimeMillis() + 15_000; val bad = AtomicInteger()
        val t = List(8) { n -> Thread { val r = Random(n); while (SystemClock.uptimeMillis() < end) runCatching { val id = ids[r.nextInt(3)]; when (r.nextInt(7)) { 0, 1 -> Downloads.add(Item(Kind.VIDEO, id, "x"), 144); 2 -> Downloads.pause(id); 3 -> Downloads.go(id); 4 -> Downloads.remove(id); 5 -> Store.files().size; else -> Downloads.networkRule() }; Thread.sleep(r.nextLong(40)) }.onFailure { bad.incrementAndGet() } }.apply { start() } }
        t.forEach { it.join(30_000); assertFalse("stuck", it.isAlive) }; assertEquals(0, bad.get()); ids.forEach { Downloads.remove(it) }; Thread.sleep(1500)
        assertTrue("all gone: ${Store.files()}", ids.none { Store.file(it) != null })
        App.fault = null; Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); assertTrue("still works: ${Store.file(ZOO)}", wait(40.0) { state() == Saved.DONE }); fresh() }
    @Test fun leftovers() { fresh(); val a = Downloads.folder.resolve("gone.mp4.part"); val b = Downloads.half.resolve("gone0000000.140.55"); a.writeText("x"); b.writeText("x"); Downloads.sweep(); assertFalse(a.exists() || b.exists()) }

    @Test fun playerRefused() { App.fault = Interceptor { c -> if (media(c)) answer(c, 403, ByteArray(0)) else c.proceed(c.request()) }
        play(FILM, 200_000); assertTrue("says so", wait(50.0) { Now.problem.value != null }); say("message: ${Now.problem.value}"); assertTrue(shows("Try again", 3.0))
        App.fault = null; tap("Try again"); assertTrue("plays again: ${Now.problem.value}", wait(30.0) { p.playing }) }
    @Test fun playerShaky() { val n = AtomicInteger()
        App.fault = Interceptor { c -> if (!media(c)) c.proceed(c.request()) else when (n.incrementAndGet() % 4) { 0 -> throw IOException("cut"); 1 -> answer(c, 500, ByteArray(0)); 2 -> { Thread.sleep(800); c.proceed(c.request()) }; else -> c.proceed(c.request()) } }
        play(FILM, 300_000); assertTrue("plays: ${Now.problem.value}", wait(40.0) { p.playing }); val a = main { p.player!!.currentPosition }; Thread.sleep(10_000); assertTrue("goes on", main { p.player!!.currentPosition } > a + 4000) }
    @Test fun playerGarbage() { App.fault = Interceptor { c -> if (media(c)) { val r = c.proceed(c.request()); answer(c, r.code, Random(2).nextBytes(r.body.bytes().size), "Content-Range" to r.header("Content-Range").orEmpty()) } else c.proceed(c.request()) }
        c.cacheDir.resolve("x"); play("9bZkp7q19f0", 120_000); assertTrue("says so", wait(55.0) { Now.problem.value != null }); App.fault = null; main { p.retry() }; assertTrue("plays again: ${Now.problem.value}", wait(30.0) { p.playing }) }
    @Test fun helpersBroken() { App.fault = Interceptor { c -> if ("ajay" in c.request().url.host) answer(c, 200, "[{\"videoID\":\"kJQP7kiw5Fk\",\"segments\":[{\"segment\":[5]},null,{}]}]".toByteArray()) else if ("ytimg" in c.request().url.host) answer(c, 200, "no picture".toByteArray()) else c.proceed(c.request()) }
        play("kJQP7kiw5Fk"); assertTrue(wait(25.0) { p.playing }); Thread.sleep(3000); assertTrue(p.playing); main { vm.full = false; vm.tab(Tab.HOME) }; assertTrue(shows("Options for", 10.0, true)) }
    @Test fun offlineAndBack() { play(FILM, 100_000); assertTrue(wait(25.0) { p.playing }); shell("svc wifi disable"); shell("svc data disable"); Thread.sleep(2500)
        main { vm.go(Page.Search("offline ${System.nanoTime()}")) }; assertTrue("says so: ${screen()}", shows("No internet", 20.0, true)); play("jNQXAC9IVRw"); assertTrue("player says so", wait(30.0) { Now.problem.value != null }); assertEquals("No internet connection.", Now.problem.value)
        fresh(); Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); Thread.sleep(3000); assertEquals("the download waits", Saved.WAITING, state())
        shell("svc wifi enable"); shell("svc data enable"); Thread.sleep(6000); main { p.retry() }; assertTrue("plays again: ${Now.problem.value}", wait(40.0) { p.playing }); assertTrue("the download goes on by itself: ${Store.file(ZOO)}", wait(60.0) { state() == Saved.DONE }); fresh() }
    @Test fun offlineInTheMiddle() { fresh(); App.fault = Interceptor { c -> if (media(c)) Thread.sleep(2500); c.proceed(c.request()) }
        Downloads.add(Item(Kind.VIDEO, ZOO, "Zoo"), 144); Thread.sleep(2500); shell("svc wifi disable"); shell("svc data disable"); Thread.sleep(7000); assertNotEquals("not given up: ${Store.file(ZOO)}", Saved.FAILED, state())
        shell("svc wifi enable"); shell("svc data enable"); App.fault = null; assertTrue("goes on by itself: ${Store.file(ZOO)}", wait(70.0) { state() == Saved.DONE }); fresh() }

    @Test fun oddLinks() { val odd = listOf("https://youtu.be/", "https://youtu.be/%%%", "https://www.youtube.com/watch?v=", "https://www.youtube.com/watch?v=<script>", "https://youtube.com/playlist?list=", "https://youtube.com/channel/", "https://youtube.com/@", "https://youtube.com:99999/watch", "https://", "http://[::1", "mailto:a@b.c", "", " ", "\u0000", "https://youtu.be/jNQXAC9IVRw?t=99999999999999999999h", "https://youtu.be/jNQXAC9IVRw?t=-5", "https://youtu.be/jNQXAC9IVRw?t=9223372036854775807", "https://youtu.be/jNQXAC9IVRw?t=1h2m3s4x", "https://evil.example/youtube.com/watch?v=jNQXAC9IVRw", "https://youtube.com.evil.example/watch?v=jNQXAC9IVRw", "x".repeat(200_000))
        for (s in odd) for (act in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) { val it = Intent(act).setClass(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); if (act == Intent.ACTION_VIEW) it.data = android.net.Uri.parse(s.take(5000)) else it.putExtra(Intent.EXTRA_TEXT, s); main { i.callActivityOnNewIntent(a, it) }; Thread.sleep(60) }
        main { i.callActivityOnNewIntent(a, Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, 5)); i.callActivityOnNewIntent(a, Intent("nonsense")); i.callActivityOnNewIntent(a, Intent(Intent.ACTION_VIEW)) }
        assertFalse("other pages are not opened", main { vm.link("https://youtube.com.evil.example/watch?v=jNQXAC9IVRw") }); Thread.sleep(1000); assertFalse(a.isDestroyed) }
    @Test fun oddValues() { val old = Prefs.all.associateWith { it.value }
        try { for (r in 0 until 6) { main { Prefs.all.forEach { s -> @Suppress("UNCHECKED_CAST") (s as Setting<Any>).set(when (val d = s.default) { is Boolean -> r % 2 == 0; is Int -> listOf(-1, 0, Int.MAX_VALUE, Int.MIN_VALUE, 7, 1)[r]; is Float -> listOf(0.25f, 1f, 4f, 2f, 1.5f, 3f)[r]; is String -> listOf("", "???", "ž".repeat(500), ",,,", "dark", "en")[r]; is Set<*> -> if (r % 2 == 0) setOf("", "???") else emptySet<String>(); else -> d!! }) } }
            for (pg in pages.keys) { main { vm.go(Page.Settings(pg)) }; Thread.sleep(120) }; main { vm.tab(Tab.HOME) }; Thread.sleep(200); main { vm.tab(Tab.YOU) }; Thread.sleep(200) } }
        finally { main { old.forEach { (s, v) -> @Suppress("UNCHECKED_CAST") (s as Setting<Any>).set(v!!) } } }; assertFalse(a.isDestroyed) }
    @Test fun hugeQueue() { val l = List(4000) { n -> Item(Kind.VIDEO, "x%010d".format(n), "Video number $n with quite a long title", channel = "Channel $n", picture = "https://i.ytimg.com/vi/x/hq720.jpg") }
        val t = SystemClock.uptimeMillis(); main { p.play(l, 3999, 0) }; assertTrue("${p.queue.size}", wait(15.0) { p.queue.size == 4000 && p.index == 3999 }); say("4000 videos: ${SystemClock.uptimeMillis() - t} ms"); main { vm.full = true }; Thread.sleep(1500) }
    @Test fun quickFingers() { val r = Random(5); val ids = listOf(FILM, ZOO, "dQw4w9WgXcQ")
        repeat(12) { play(ids[it % 3], 10_000L * it); Thread.sleep(r.nextLong(250)); main { p.toggle(); p.seek(r.nextLong(600_000)); p.speed(1.5f); p.forward(); p.back(); wide.value = it % 4 == 1; vm.back(); vm.tab(Tab.entries[it % 4]); vm.full = it % 2 == 0; p.speed(1f) }; Thread.sleep(r.nextLong(250)) }
        main { wide.value = false }; play(FILM, 50_000); assertTrue("plays in the end: ${Now.problem.value}", wait(30.0) { p.playing && p.item?.id == FILM }) }
    @Test fun turnedOften() { play(FILM, 60_000); assertTrue(wait(25.0) { p.playing })
        try { repeat(8) { ui.setRotation(it % 4); Thread.sleep(350) } } finally { ui.setRotation(0); Thread.sleep(500); ui.setRotation(android.app.UiAutomation.ROTATION_UNFREEZE) }; repeat(3) { main { a.recreate() }; Thread.sleep(900); a = current() }; assertTrue("still plays", wait(10.0) { p.playing }) }
    private fun current(): MainActivity = main { androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first() as MainActivity }
    /** The same handful of videos again and again: threads and memory must not pile up. */
    @Test fun nothingPilesUp() {
        fun threads() = Thread.getAllStackTraces().size
        fun mb() = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }.totalPss / 1024
        fun round() { for (id in listOf(FILM, ZOO)) { play(id, 5000); wait(20.0) { p.playing && p.item?.id == id }; Thread.sleep(500); main { vm.full = false; vm.tab(Tab.HOME) }; Thread.sleep(150) }; main { p.stop() } }
        repeat(2) { round() }; Runtime.getRuntime().gc(); Thread.sleep(500); val t = threads(); val m = mb(); repeat(8) { round() }; Runtime.getRuntime().gc(); Thread.sleep(1500); say("threads $t -> ${threads()}, memory $m -> ${mb()} MB"); assertTrue(threads() < t + 15); assertTrue(mb() < m + 90) }
    private companion object { const val ZOO = "jNQXAC9IVRw"; const val FILM = "aqz-KE-bpKQ" }
}
