package app.vidora

import com.liskovsoft.mediaserviceinterfaces.data.CommentGroup
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import com.liskovsoft.mediaserviceinterfaces.data.FeedbackEndpoint
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata
import com.liskovsoft.mediaserviceinterfaces.data.NotificationState
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService
import io.reactivex.rxjava3.core.Observable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.runInterruptible
import java.io.IOException

enum class Kind { VIDEO, CHANNEL, PLAYLIST }

/** Anything that can stand in a list: a video, a channel or a playlist. */
data class Item(
    val kind: Kind, val id: String, val title: String, val detail: String = "", val picture: String? = null,
    val channel: String = "", val channelId: String? = null, val badge: String? = null, val durationMs: Long = 0,
    val watched: Int = 0, val live: Boolean = false, val upcoming: Boolean = false, val short: Boolean = false,
    val playlistId: String? = null, val index: Int = -1, val raw: MediaItem? = null, val file: String? = null,
) {
    /** Two entries of one list may be the same video, so lists need more than the id. */
    val key get() = "$kind:$id:$playlistId:$index"
    val menu: FeedbackEndpoint? get() = raw?.feedbackEndpoint
    val link get() = when (kind) {
        Kind.VIDEO -> "https://youtu.be/$id"
        Kind.CHANNEL -> "https://www.youtube.com/channel/$id"
        Kind.PLAYLIST -> "https://www.youtube.com/playlist?list=$id"
    }
}

/** A list with an optional title, and what is needed to ask for more of it. */
data class Shelf(val title: String, val items: List<Item>, val raw: MediaGroup? = null) {
    val more get() = raw?.nextPageKey != null
}

class YtError(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Everything the screens want from YouTube. The engine underneath can be replaced without touching them. */
object Yt {
    private val service get() = YouTubeServiceManager.instance()
    private val content get() = service.contentService
    private val media get() = service.mediaItemService

    private suspend fun <T : Any> ask(what: () -> Observable<T>): T? = runInterruptible(Dispatchers.IO) {
        try { what().firstElement().blockingGet() } catch (e: Throwable) { throw plain(e) }
    }
    private suspend fun act(what: () -> Observable<Void>) { runInterruptible(Dispatchers.IO) { try { what().ignoreElements().blockingAwait() } catch (e: Throwable) { throw plain(e) } } }

    private fun plain(e: Throwable): Throwable {
        val all = generateSequence(e) { it.cause }.take(8).toList()
        all.firstOrNull { it is InterruptedException }?.let { return it }
        if (all.any { it is java.net.UnknownHostException || it is java.net.ConnectException || it is java.net.NoRouteToHostException }) return YtError("No internet connection.", e)
        if (!App.online) return YtError("No internet connection.", e)
        if (all.any { it is java.net.SocketTimeoutException }) return YtError("YouTube takes too long to answer.", e)
        return YtError(all.firstNotNullOfOrNull { it.message?.takeIf { m -> m.length in 4..160 && "Exception" !in m && "null" !in m } } ?: "YouTube did not answer.", e)
    }

    // --- Lists ---

    /** A new account gets an empty page from YouTube. Then what is popular fills it, and what goes with the last video that was watched. */
    suspend fun home(): List<Shelf> {
        val mine = ask { content.homeObserve }.shelves()
        return if (mine.sumOf { it.items.size } >= 6) mine else filled(mine)
    }
    suspend fun filled(mine: List<Shelf>): List<Shelf> = coroutineScope {
        val last = if (Prefs.localHistory.value) runCatching { Store.watched(1).firstOrNull() }.getOrNull() else null
        val like = async { last?.let { l -> runCatching { watch(l.id)?.suggestions.shelves().flatMap { it.items }.filter { it.kind == Kind.VIDEO && it.id != l.id }.distinctBy { it.id } }.getOrNull() }.orEmpty() }
        val popular = listOf<() -> Observable<List<MediaGroup>>>({ content.musicObserve }, { content.newsObserve }, { content.gamingObserve }, { content.sportsObserve }).map { q -> async { runCatching { ask(q).shelves() }.getOrDefault(emptyList()) } }.awaitAll()
        // One shelf of each in turn, so the page does not start with thirty songs.
        val mixed = (0 until (popular.maxOfOrNull { it.size } ?: 0)).flatMap { n -> popular.mapNotNull { it.getOrNull(n) } }
        val seen = HashSet<String>()
        val all = (mine + listOf(Shelf("Because you watched ${last?.title?.take(40)}", like.await().take(12))) + mixed).map { s -> s.copy(items = s.items.filter { seen.add(it.id) }) }.filter { it.items.isNotEmpty() }
        if (all.isEmpty() && !App.online) throw YtError("No internet connection.")
        all
    }
    suspend fun subscriptions(): Shelf = ask { content.subscriptionsObserve }.shelf()
    suspend fun history(): Shelf = ask { content.historyObserve }.shelf()
    suspend fun playlists(): Shelf = ask { content.playlistsObserve }.shelf()
    suspend fun channels(): Shelf = ask { content.subscribedChannelsByNewContentObserve }.shelf()
    suspend fun notifications(): Shelf = ask { service.notificationsService.notificationItemsObserve }.shelf()
    suspend fun search(text: String, options: Int): List<Shelf> = ask { content.getSearchObserve(text, options) }.shelves()
    suspend fun suggest(text: String): List<String> = ask { content.getSearchTagsObserve(text) }.orEmpty()
    fun forgetSearch(text: String) = content.removeSearchTag(text)
    suspend fun channel(id: String): List<Shelf> = ask { content.getChannelObserve(id) }.shelves()
    suspend fun inChannel(id: String, text: String): Shelf = ask { content.getChannelSearchObserve(id, text) }.shelf()
    suspend fun more(shelf: Shelf): Shelf {
        val next = ask { content.continueGroupObserve(shelf.raw!!) } ?: return shelf.copy(raw = null)
        val new = next.shelf()
        val known = shelf.items.mapTo(HashSet()) { it.key }
        return Shelf(shelf.title, shelf.items + new.items.filter { known.add(it.key) }, next)
    }
    suspend fun open(item: Item): Shelf {
        val raw = item.raw
        if (raw != null) return ask { content.getGroupObserve(raw) }.shelf()
        // Opened by a link: only the id of the list is known.
        return ask { content.getGroupObserve(YouTubeMediaItem().apply { playlistId = item.id }) }.shelf()
    }

    // --- One video ---

    suspend fun watch(id: String, playlist: String? = null, index: Int = 0): MediaItemMetadata? =
        ask { if (playlist != null) media.getMetadataObserve(id, playlist, index, null) else media.getMetadataObserve(id) }
    /** Blocks. The player calls it on its own thread. */
    fun streams(id: String): MediaItemFormatInfo = try { media.getFormatInfo(id) } catch (e: Throwable) { throw plain(e) } ?: throw YtError(if (App.online) "YouTube did not answer." else "No internet connection.")
    /** Blocks. After a refusal the next answer comes from another of the engine's ways in. */
    fun refused(id: String, seen: Loads? = null) {
        VideoInfoService.instance().anchorRouteToVideo(id)
        VideoInfoService.instance().markCurrentPlaybackRouteForbidden()
        // YouTube cuts some sources off after one minute. The engine sees that in these times and avoids the source.
        if (seen != null) VideoInfoService.instance().notePlaybackMedia403(id, seen.refused, seen.lowest, seen.highest)
        YouTubeServiceManager.instance().applyNoPlaybackFix()
    }
    fun forgetStreams() = YouTubeMediaItemService.instance().invalidateCache()

    suspend fun votes(id: String) = ask { media.getDislikeDataObserve(id) }
    suspend fun honest(ids: List<String>) = runInterruptible(Dispatchers.IO) { runCatching { media.getDeArrowDataObserve(ids).toList().blockingGet() }.getOrDefault(emptyList()) }
    suspend fun seen(id: String, seconds: Float) = act { media.updateHistoryPositionObserve(id, seconds) }

    suspend fun comments(key: String): CommentGroup? = ask { service.commentsService.getCommentsObserve(key) }
    suspend fun likeComment(key: String) = act { service.commentsService.toggleLikeObserve(key) }
    suspend fun comment(video: String, text: String): CommentItem? = ask { service.commentsService.createCommentObserve(video, text) }
    suspend fun reply(video: String, to: String, text: String): CommentItem? = ask { service.commentsService.createReplyObserve(video, to, text) }
    fun chat(key: String): Flow<com.liskovsoft.mediaserviceinterfaces.data.ChatItem> = callbackFlow {
        val d = service.liveChatService.openLiveChatObserve(key).subscribe({ trySend(it) }, { close(plain(it)) }, { close() })
        awaitClose { d.dispose() }
    }

    // --- Changes to the account ---

    suspend fun like(item: MediaItem?, id: String, on: Boolean) = act { val i = item ?: bare(id); if (on) media.setLikeObserve(i) else media.removeLikeObserve(i) }
    suspend fun dislike(item: MediaItem?, id: String, on: Boolean) = act { val i = item ?: bare(id); if (on) media.setDislikeObserve(i) else media.removeDislikeObserve(i) }
    suspend fun subscribe(channel: String, on: Boolean) = act { if (on) media.subscribeObserve(channel) else media.unsubscribeObserve(channel) }
    suspend fun bell(state: NotificationState) = act { service.notificationsService.setNotificationStateObserve(state) }
    suspend fun playlistsFor(video: String): List<PlaylistInfo> = ask { media.getPlaylistsInfoObserve(video) }.orEmpty()
    suspend fun put(playlist: String, video: String, on: Boolean) = act { if (on) media.addToPlaylistObserve(playlist, video) else media.removeFromPlaylistObserve(playlist, video) }
    suspend fun create(name: String, video: String?) = act { media.createPlaylistObserve(name, video) }
    suspend fun rename(playlist: String, name: String) = act { media.renamePlaylistObserve(playlist, name) }
    suspend fun delete(playlist: String) = act { media.removePlaylistObserve(playlist) }
    suspend fun notInterested(item: Item) {
        val token = item.raw?.feedbackToken ?: item.menu?.let { ask { media.getFeedbackTokensObserve(it) } }?.firstOrNull() ?: throw YtError("YouTube has no such option for this video.")
        act { media.markAsNotInterestedObserve(token) }
    }
    fun clearHistory() = content.clearHistory()
    fun clearSearches() = content.clearSearchHistory()

    /** The engine only asks these for the id of the video. */
    private fun bare(id: String): MediaItem = java.lang.reflect.Proxy.newProxyInstance(MediaItem::class.java.classLoader, arrayOf(MediaItem::class.java)) { _, method, _ ->
        when (method.returnType) { String::class.java -> if (method.name == "getVideoId") id else null; Boolean::class.javaPrimitiveType -> false; Int::class.javaPrimitiveType -> 0; Long::class.javaPrimitiveType -> 0L; Double::class.javaPrimitiveType -> 0.0; else -> null }
    } as MediaItem

    // --- Signing in ---

    val signedIn get() = runCatching { service.signInService.isSigned }.getOrDefault(false)
    /** The engine loads the saved login on its own thread. Asking before that would look like "not signed in". Not for the main thread. */
    fun waitForLogin() = com.liskovsoft.youtubeapi.service.YouTubeSignInService.instance().awaitLoaded()
    val refused get() = signedIn && com.liskovsoft.youtubeapi.service.YouTubeSignInService.isRefused()
    val account: Account? get() = service.signInService.selectedAccount
    val accounts: List<Account> get() = service.signInService.accounts.orEmpty().filter { !it.isEmpty }
    fun choose(a: Account?) = service.signInService.selectAccount(a)
    fun signOut(a: Account) = service.signInService.removeAccount(a)
    fun onAccount(listener: com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange) = service.signInService.addOnAccountChange(listener)
    /** Gives the code to type in at yt.be/activate, and ends once that was done. */
    fun signIn(): Flow<String> = callbackFlow {
        val d = service.signInService.signInObserve().subscribe({ trySend(it) }, { close(plain(it)) }, { close() })
        awaitClose { d.dispose() }
    }

    // --- Channel pictures ---

    fun knownPictures(): Map<String, String> = runCatching { content.subscribedChannelAvatars }.getOrNull().orEmpty()
    fun picture(channel: String): String? = content.getChannelAvatarUrl(channel)
    fun channelOf(menu: FeedbackEndpoint): String? = content.getChannelIdFromMenu(menu)
}

fun List<MediaGroup>?.shelves() = this.orEmpty().map { it.shelf() }.filter { it.items.isNotEmpty() }
fun MediaGroup?.shelf(): Shelf {
    val seen = HashSet<String>()
    return Shelf(this?.title.orEmpty(), this?.mediaItems.orEmpty().filterNotNull().mapNotNull { it.item() }.filter { seen.add(it.key) }, this)
}

fun MediaItem.item(): Item? {
    val video = videoId
    val kind = when {
        !video.isNullOrEmpty() -> Kind.VIDEO
        type == MediaItem.TYPE_CHANNEL || !channelId.isNullOrEmpty() && playlistId.isNullOrEmpty() -> Kind.CHANNEL
        !playlistId.isNullOrEmpty() || !reloadPageKey.isNullOrEmpty() || !params.isNullOrEmpty() -> Kind.PLAYLIST
        else -> return null
    }
    val name = title?.takeIf { it.isNotBlank() } ?: return null
    return Item(
        kind, when (kind) { Kind.VIDEO -> video!!; Kind.CHANNEL -> channelId ?: return null; Kind.PLAYLIST -> playlistId ?: reloadPageKey ?: params }, name,
        secondTitle?.toString().orEmpty(), cardImageUrl?.takeIf { it.isNotBlank() }, author.orEmpty(), channelId, badgeText?.takeIf { it.isNotBlank() }, durationMs.coerceAtLeast(0),
        percentWatched.coerceIn(0, 100), isLive, isUpcoming, isShorts, playlistId, playlistIndex, this,
    )
}
