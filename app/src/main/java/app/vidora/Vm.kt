package app.vidora

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val title: String) { HOME("Home"), SUBSCRIPTIONS("Subscriptions"), DOWNLOADS("Downloads"), YOU("You") }

sealed interface Page {
    data class Main(val tab: Tab) : Page
    data class Search(val text: String) : Page
    data class Channel(val id: String, val name: String) : Page
    data class Playlist(val item: Item) : Page
    data object History : Page
    data object Playlists : Page
    data object Channels : Page
    data object Notices : Page
    data object SignIn : Page
    data class Settings(val part: String?, val show: String? = null) : Page
}

/** A list that loads itself bit by bit. */
class Feed(private val vm: Vm, private val ask: suspend () -> List<Shelf>) {
    var shelves by mutableStateOf<List<Shelf>>(emptyList()); private set
    var loading by mutableStateOf(false); private set
    var growing by mutableStateOf(false); private set
    var problem by mutableStateOf<String?>(null); private set
    var asked = false; private set
    private var job: Job? = null
    val more get() = shelves.any { it.more }
    val empty get() = shelves.all { it.items.isEmpty() }

    fun start() { if (!asked) load() }
    fun load() {
        asked = true; job?.cancel(); loading = true; problem = null
        job = vm.viewModelScope.launch {
            try { shelves = ask().also { l -> l.forEach { Pictures.learnNames(it.items) } }; if (more && shelves.sumOf { vm.visible(it.items).size } < 6) grow() } catch (e: CancellationException) { throw e } catch (e: Exception) { problem = e.message; if (empty) shelves = emptyList() }
            loading = false; growing = false
        }
    }
    fun next() { if (loading || growing || !more) return; growing = true; job = vm.viewModelScope.launch { try { grow() } catch (e: CancellationException) { throw e } catch (e: Exception) { vm.say(e.message ?: "YouTube did not answer.") }; growing = false } }
    /** New entries always go to the end, so nothing moves under the finger. */
    private suspend fun grow() {
        var added = 0; var round = 0
        while (added < 4 && round++ < 4) {
            val i = shelves.indexOfFirst { it.more && it.items.firstOrNull()?.kind == Kind.VIDEO }.takeIf { it >= 0 } ?: shelves.indexOfFirst { it.more }
            if (i < 0) return
            val old = shelves[i]
            val all = try { Yt.more(old) } catch (e: Exception) { if (e !is CancellationException) shelves = shelves.toMutableList().also { it[i] = old.copy(raw = null) }; throw e }
            val known = shelves.flatMapTo(HashSet()) { s -> s.items.map { it.id } }
            val new = all.items.drop(old.items.size).filter { it.id !in known }
            added += vm.visible(new).size
            shelves = if (i == shelves.lastIndex) shelves.dropLast(1) + old.copy(items = old.items + new, raw = all.raw) else shelves.toMutableList().also { it[i] = old.copy(raw = null) } + Shelf("", new, all.raw)
        }
    }
    fun drop(id: String) { shelves = shelves.map { s -> s.copy(items = s.items.filter { it.id != id }) } }
}

/** Everything under the video that plays. */
class About(val id: String) {
    var meta by mutableStateOf<MediaItemMetadata?>(null)
    var problem by mutableStateOf<String?>(null)
    var liked by mutableIntStateOf(MediaItemMetadata.LIKE_STATUS_INDIFFERENT)
    var subscribed by mutableStateOf(false)
    var likes by mutableStateOf<String?>(null)
    var dislikes by mutableStateOf<String?>(null)
    var related by mutableStateOf<List<Shelf>>(emptyList())
    var comments by mutableStateOf<List<com.liskovsoft.mediaserviceinterfaces.data.CommentItem>>(emptyList())
    var moreComments by mutableStateOf<String?>(null)
    var commentsLoading by mutableStateOf(false)
    var commentsProblem by mutableStateOf<String?>(null)
}

class Vm(app: Application) : AndroidViewModel(app) {
    val playing = Playing(app)
    val messages = MutableSharedFlow<Message>(extraBufferCapacity = 8)
    class Message(val text: String, val action: String? = null, val run: () -> Unit = {})
    fun say(text: String, action: String? = null, run: () -> Unit = {}) { messages.tryEmit(Message(text, action, run)) }

    // --- Where the user is ---

    var trail by mutableStateOf<List<Page>>(listOf(Page.Main(Tab.entries.getOrElse(Prefs.startTab.value) { Tab.HOME }.takeIf { it != Tab.DOWNLOADS || Prefs.downloads.value } ?: Tab.HOME))); private set
    val page get() = trail.last()
    val tab get() = trail.filterIsInstance<Page.Main>().last().tab
    /** Goes up when the user taps the tab they are on: the list then goes to its top. */
    var again by mutableIntStateOf(0); private set
    /** Back always goes to the page before, and Home stays at the very start. */
    private fun walk(l: List<Page>) { trail = if (l.size > 40) listOf(Page.Main(Tab.HOME)) + l.takeLast(39) else l }
    fun go(p: Page) { full = false; if (p != page) walk(trail + p) }
    fun tab(t: Tab) { full = false; if (page == Page.Main(t)) again++ else if (t == Tab.HOME) trail = listOf(Page.Main(t)) else walk((trail.filter { it != Page.Main(t) }).let { if (it.firstOrNull() == Page.Main(Tab.HOME)) it else listOf(Page.Main(Tab.HOME)) + it } + Page.Main(t)) }
    fun back(): Boolean { if (trail.size > 1) { trail = trail.dropLast(1); return true }; return false }
    /** The big player covers the page. */
    var full by mutableStateOf(false)
    /** Set by the activity: moves the video into its own small window. */
    var pip: () -> Unit = {}
    var askNotes: (Boolean) -> Unit = {}

    // --- Lists ---

    private val feeds = LinkedHashMap<Any, Feed>(16, 0.75f, true)
    private fun feed(key: Any, ask: suspend () -> List<Shelf>) = feeds.getOrPut(key) { while (feeds.size > 14) feeds.remove(feeds.keys.first { it !is Tab }); Feed(this, ask) }
    val home get() = feed(Tab.HOME) { Yt.home() }
    val subscriptions get() = feed(Tab.SUBSCRIPTIONS) { listOf(Yt.subscriptions()) }
    val history get() = feed("history") { listOf(Yt.history()) }
    val playlists get() = feed("playlists") { listOf(Yt.playlists()) }
    val channels get() = feed("channels") { listOf(Yt.channels()) }
    val notices get() = feed("notices") { listOf(Yt.notifications()) }
    fun search(text: String, options: Int) = feed("s:$options:$text") { Yt.search(text, options) }
    fun channel(id: String) = feed("c:$id") { Yt.channel(id) }
    fun inChannel(id: String, text: String) = feed("cs:$id:$text") { listOf(Yt.inChannel(id, text)) }
    fun shelf(owner: String, s: Shelf) = feed("sh:$owner:${s.title}") { listOf(s) }
    fun playlist(item: Item) = feed("p:${item.id}") { listOf(Yt.open(item)) }

    /** Leaves out what the user never wants to see. */
    fun visible(items: List<Item>): List<Item> {
        val words = if (!Prefs.wordsOn.value) emptyList() else Prefs.hiddenWords.value.split(',', '\n').map { it.trim() }.filter { it.length > 1 }
        val channels = if (Prefs.channelsOn.value) Prefs.hiddenChannels.value else emptySet()
        return items.filter { i ->
            !(Prefs.hideShorts.value && i.short) && !(Prefs.hideLive.value && i.live) && !(Prefs.hideUpcoming.value && i.upcoming) && !(Prefs.hideWatched.value && i.kind == Kind.VIDEO && maxOf(i.watched, Store.percents.value[i.id] ?: 0) >= 90) &&
                words.none { i.title.contains(it, true) } && (channels.isEmpty() || i.channelId !in channels && i.maker !in channels)
        }
    }

    // --- The account ---

    var signedIn by mutableStateOf(false); private set
    var accountName by mutableStateOf<String?>(null); private set
    var accountPicture by mutableStateOf<String?>(null); private set
    var accountGeneration by mutableIntStateOf(0); private set
    private val accountListener = com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange { viewModelScope.launch { readAccount(true) } }
    suspend fun readAccount(changed: Boolean) {
        val (s, a) = withContext(Dispatchers.IO) { Yt.waitForLogin(); Yt.signedIn to runCatching { Yt.account }.getOrNull() }
        signedIn = s; accountName = a?.name ?: a?.email; accountPicture = a?.avatarImageUrl
        if (changed) { feeds.clear(); accountGeneration++; about = null; playing.item?.let { open(it) } }
    }

    // --- The video that plays ---

    var about by mutableStateOf<About?>(null); private set
    private var aboutJob: Job? = null
    init {
        Yt.onAccount(accountListener)
        viewModelScope.launch { readAccount(false) }
    }

    fun play(item: Item, among: List<Item> = listOf(item), at: Long = -1) {
        if (item.kind != Kind.VIDEO) return tap(item)
        if (item.upcoming) { say("This video has not started yet."); return }
        full = true
        if (playing.item?.id == item.id && playing.queue.size == among.size && at < 0) { if (!playing.wanted) playing.toggle(); return }
        val list = among.filter { it.kind == Kind.VIDEO && !it.upcoming }
        val small = Peek.handOver(item.id); val from = if (at < 0 && small > 0 && Store.place(item.id) == 0L) small else at
        Snapshot.withMutableSnapshot { playing.play(list, list.indexOfFirst { it.key == item.key }.coerceAtLeast(0), from) }
    }
    /** What a tap on a list entry does. */
    fun tap(item: Item): Unit = when (item.kind) { Kind.VIDEO -> play(item); Kind.CHANNEL -> go(Page.Channel(item.id, item.title)); Kind.PLAYLIST -> go(Page.Playlist(item)) }

    fun open(item: Item) {
        if (about?.id == item.id) return
        val a = About(item.id); about = a
        aboutJob?.cancel()
        aboutJob = viewModelScope.launch {
            launch { Prefs.dislikes.flow.collect { on -> if (!on) a.dislikes = null else if (a.dislikes == null) runCatching { Yt.votes(item.id) }.getOrNull()?.let { a.dislikes = it.dislikeCount; if (a.likes == null) a.likes = it.likeCount } } }
            try {
                val m = Yt.watch(item.id, item.playlistId?.takeIf { !it.startsWith("VL") }, item.index.coerceAtLeast(0)) ?: return@launch
                a.meta = m; a.liked = m.likeStatus; a.subscribed = m.isSubscribed; m.likeCount?.let { a.likes = it }
                a.related = m.suggestions.shelves()
                if (item.title.isBlank() && !m.title.isNullOrBlank()) Now.named.value = item.copy(title = m.title, channel = m.author.orEmpty(), detail = m.author.orEmpty(), channelId = m.channelId)
                m.channelId?.let { c -> m.authorImageUrl?.let { Pictures.learn(c, it) }; withContext(Dispatchers.IO) { Store.setOwner(item.id, c) } }
                (m.nextVideo?.item()?.takeIf { it.kind == Kind.VIDEO && !it.short } ?: a.related.flatMap { visible(it.items) }.firstOrNull { it.kind == Kind.VIDEO && !it.live && !it.upcoming })?.let { Now.following.value = item.id to it }
                m.commentsKey?.let { loadComments(a, it) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { a.problem = e.message }
        }
    }
    fun reopen() { about = null; playing.item?.let { open(it) } }
    fun moreComments() { val a = about ?: return; val k = a.moreComments ?: return; if (!a.commentsLoading) viewModelScope.launch { loadComments(a, k) } }
    fun sortComments(newest: Boolean) { val a = about ?: return; val k = (if (newest) a.meta?.newestCommentsKey else a.meta?.commentsKey) ?: return; a.comments = emptyList(); viewModelScope.launch { loadComments(a, k) } }
    private suspend fun loadComments(a: About, key: String) {
        a.commentsLoading = true; a.commentsProblem = null
        try { val g: CommentGroup? = Yt.comments(key); val known = a.comments.mapTo(HashSet()) { it.id }; a.comments += g?.comments.orEmpty().filter { !it.isEmpty && known.add(it.id) }; a.moreComments = g?.nextCommentsKey } catch (e: CancellationException) { throw e } catch (e: Exception) { a.commentsProblem = e.message; a.moreComments = null } finally { a.commentsLoading = false }
    }

    // --- What needs an account ---

    private fun account(what: String, undo: () -> Unit = {}, run: suspend () -> Unit) {
        if (!signedIn) { undo(); say("Sign in to $what.", "Sign in") { go(Page.SignIn) }; return }
        viewModelScope.launch { try { run() } catch (e: CancellationException) { throw e } catch (e: Exception) { undo(); say(e.message ?: "That did not work.") } }
    }
    fun like(a: About, status: Int) {
        val was = a.liked; val now = if (was == status) 0 else status
        a.liked = now
        account(if (status == 1) "like videos" else "dislike videos", { a.liked = was }) { if (status == 1) Yt.like(null, a.id, now == 1) else Yt.dislike(null, a.id, now == 2) }
    }
    fun subscribe(a: About) {
        val c = a.meta?.channelId ?: return; val on = !a.subscribed
        a.subscribed = on
        account("subscribe", { a.subscribed = !on }) { Yt.subscribe(c, on); say(if (on) "Subscribed to ${a.meta?.author}." else "Unsubscribed."); feeds.remove(Tab.SUBSCRIPTIONS) }
    }
    fun follow(id: String, name: String, on: Boolean, set: (Boolean) -> Unit) {
        set(on)
        account("subscribe", { set(!on) }) { Yt.subscribe(id, on); feeds.remove(Tab.SUBSCRIPTIONS); feeds.remove("channels"); about?.let { if (it.meta?.channelId == id) it.subscribed = on }; say(if (on) "Subscribed to $name." else "Unsubscribed.") }
    }
    fun markWatched(i: Item) { viewModelScope.launch(Dispatchers.IO + App.calm) {
        val length = i.durationMs.coerceAtLeast(1000); if (Prefs.localHistory.value) Store.keepPlace(i, length, length)
        if (signedIn && !Prefs.incognito.value) runCatching { Yt.seen(i.id, length / 1000f) }
        withContext(Dispatchers.Main) { say("Marked as watched.") }
    } }
    fun watchLater(i: Item) = account("save videos") { Yt.put("WL", i.id, true); say("Saved to Watch later.", "Undo") { viewModelScope.launch { runCatching { Yt.put("WL", i.id, false) } } } }
    fun put(list: String, name: String, video: String, on: Boolean) = account("save videos") { Yt.put(list, video, on); feeds.keys.removeAll { it == "playlists" || it == "p:$list" }; say(if (on) "Added to $name." else "Removed from $name.") }
    fun create(name: String, video: String?) = account("make playlists") { Yt.create(name, video); feeds.remove("playlists"); accountGeneration++; say("Playlist “$name” created.") }
    fun rename(i: Item, name: String) = account("change playlists") { Yt.rename(i.id.removePrefix("VL"), name); feeds.remove("playlists"); accountGeneration++; say("Renamed.") }
    fun delete(i: Item) = account("change playlists") { Yt.delete(i.id.removePrefix("VL")); feeds.remove("playlists"); accountGeneration++; back(); say("Playlist deleted.") }
    fun notInterested(i: Item) {
        feeds.values.forEach { it.drop(i.id) }
        if (signedIn) account("tell YouTube") { Yt.notInterested(i); say("YouTube will show less like this.") } else say("Hidden.")
    }
    fun hideChannel(i: Item) {
        val name = i.maker.ifBlank { return }
        Prefs.hiddenChannels.set(Prefs.hiddenChannels.value + setOfNotNull(name, i.channelId ?: Pictures.owners.value[i.id]))
        say("$name is hidden.", "Undo") { Prefs.hiddenChannels.set(Prefs.hiddenChannels.value - setOfNotNull(name, i.channelId ?: Pictures.owners.value[i.id])) }
    }
    fun comment(text: String) { val a = about ?: return; account("comment") { val c = Yt.comment(a.id, text); if (c != null) a.comments = listOf(c) + a.comments; say("Comment added.") } }
    fun likeComment(key: String) = account("like comments") { Yt.likeComment(key) }

    fun download(i: Item, height: Int) { Downloads.add(i, height); say(if (height == 0) "Downloading the sound." else "Downloading in ${height}p.", "Show") { full = false; tab(Tab.DOWNLOADS) } }

    /** Opens a YouTube address that was shared, tapped or pasted. */
    fun link(text: String): Boolean {
        val url = Regex("https?://\\S+").find(text)?.value ?: return false
        val u = android.net.Uri.parse(url); val host = u.host?.removePrefix("www.")?.removePrefix("m.")?.removePrefix("music.") ?: return false
        if (host != "youtube.com" && host != "youtu.be") return false
        val parts = u.pathSegments
        val id = when { host == "youtu.be" -> parts.firstOrNull(); parts.firstOrNull() in setOf("shorts", "live", "embed", "v") -> parts.getOrNull(1); else -> u.getQueryParameter("v") }?.takeIf { it.matches(Regex("[\\w-]{11}")) }
        val list = u.getQueryParameter("list")
        when {
            id != null -> play(Item(Kind.VIDEO, id, "", playlistId = list), at = u.getQueryParameter("t")?.let(::seconds)?.times(1000) ?: -1)
            list != null -> go(Page.Playlist(Item(Kind.PLAYLIST, list, "Playlist")))
            parts.firstOrNull() == "channel" && parts.size > 1 -> go(Page.Channel(parts[1], ""))
            parts.firstOrNull()?.startsWith("@") == true -> go(Page.Search(parts[0]))
            else -> return false
        }
        return true
    }
    private fun seconds(t: String): Long = (t.toLongOrNull() ?: Regex("(\\d{1,7})([hms])").findAll(t).sumOf { it.groupValues[1].toLong() * when (it.groupValues[2]) { "h" -> 3600L; "m" -> 60L; else -> 1L } }).coerceIn(0, 1_000_000)

    override fun onCleared() { playing.close() }
}

/** The channel, wherever YouTube put its name this time. */
val Item.maker: String get() = (channel.ifBlank { detail }).substringBefore(" • ").trim()
