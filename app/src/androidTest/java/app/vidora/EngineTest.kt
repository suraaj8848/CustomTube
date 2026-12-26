package app.vidora

import android.content.ComponentName
import android.content.Intent
import android.util.Log
import androidx.media3.common.C
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Asks the real YouTube. Every test makes only a few requests. */
@RunWith(AndroidJUnit4::class)
class EngineTest {
    /** Android only lets an app that is on the screen use the internet. */
    @Before fun open() {
        val i = InstrumentationRegistry.getInstrumentation()
        i.startActivitySync(Intent(i.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); Thread.sleep(500)
    }
    private fun say(s: String) { Log.i("VT", s) }
    private fun show(name: String, shelves: List<Shelf>) { say("$name: ${shelves.size} shelves, ${shelves.sumOf { it.items.size }} items"); shelves.take(3).forEach { s -> say("  [${s.title}] more=${s.more} " + s.items.take(2).joinToString(" || ") { "${it.kind} ${it.id} '${it.title.take(40)}' d='${it.detail}' ch='${it.channel}'/${it.channelId} b=${it.badge} dur=${it.durationMs} pic=${it.picture} menu=${it.menu != null}" }) } }

    @Test fun home() = runBlocking { val h = Yt.home(); show("home", h); assertTrue(h.isNotEmpty()) }
    @Test fun search() = runBlocking {
        val s = Yt.search("big buck bunny", 0); show("search", s); assertTrue(s.isNotEmpty())
        say("suggest: " + Yt.suggest("big buck").take(5))
    }
    @Test fun video() = runBlocking {
        val m = Yt.watch(ID)!!
        say("watch: '${m.title}' by '${m.author}' ${m.channelId} avatar=${m.authorImageUrl} views=${m.viewCount} likes=${m.likeCount} date=${m.publishedDate}/${m.relativePublishedDate} subs=${m.subscriberCount} comments=${m.commentsKey != null}/${m.commentsCount} chapters=${m.chapters?.size} next=${m.nextVideo?.title}")
        show("suggestions", m.suggestions.shelves())
        m.commentsKey?.let { k -> val c = Yt.comments(k)!!; say("comments: ${c.comments?.size} next=${c.nextCommentsKey != null} first='${c.comments?.firstOrNull()?.message?.take(60)}' by ${c.comments?.firstOrNull()?.authorName}") }
        say("votes: ${runCatching { Yt.votes(ID)?.dislikeCount }}  skips: ${runCatching { Skips.ask("dQw4w9WgXcQ", Skips.kinds.keys) }}")
    }
    @Test fun plays() {
        val i = InstrumentationRegistry.getInstrumentation(); val c = i.targetContext
        lateinit var f: com.google.common.util.concurrent.ListenableFuture<MediaController>
        i.runOnMainSync { f = MediaController.Builder(c, SessionToken(c, ComponentName(c, PlaybackService::class.java))).buildAsync() }
        val p = f.get()
        val t0 = System.currentTimeMillis()
        i.runOnMainSync { p.setMediaItem(Item(Kind.VIDEO, ID, "Test").toMediaItem()); p.prepare(); p.play() }
        var at = 0L
        for (n in 1..240) { Thread.sleep(250); i.runOnMainSync { at = p.currentPosition }; if (at > 0 && n % 4 == 0) say("at $at after ${System.currentTimeMillis() - t0}"); if (at > 8000) break; if (Now.problem.value != null) break }
        i.runOnMainSync {
            say("playing: at=$at length=${p.duration} size=${p.videoSize.width}x${p.videoSize.height} problem=${Now.problem.value} volume=${p.volume}")
            p.currentTracks.groups.forEach { g -> say("  track type=${g.type} " + (0 until g.length).joinToString { val x = g.getTrackFormat(it); (if (g.type == C.TRACK_TYPE_VIDEO) "${x.height}p${x.frameRate.toInt()} ${x.codecs}" else "${x.language}/${x.label}/${x.roleFlags} ${x.codecs ?: x.sampleMimeType}") + (if (g.isTrackSelected(it)) "*" else "") }.take(700)) }
            p.release()
        }
        assertTrue("at $at: ${Now.problem.value}", at > 8000)
    }
    private companion object { const val ID = "aqz-KE-bpKQ" } // Big Buck Bunny, a free film
}
