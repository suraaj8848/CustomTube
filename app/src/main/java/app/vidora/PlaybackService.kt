package app.vidora

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun Item.toMediaItem(): MediaItem = MediaItem.Builder().setMediaId(id).setUri("vidora://v/$id").setMediaMetadata(
    MediaMetadata.Builder().setTitle(title).setArtist(channel.ifBlank { detail.substringBefore(" • ") }).setArtworkUri((picture ?: Pictures.of(id)).let(Uri::parse)).setIsPlayable(true).setIsBrowsable(false)
        .setExtras(Bundle().apply { putString("detail", detail); putString("channel", channel); putString("channelId", channelId); putLong("duration", durationMs); putString("playlist", playlistId); putInt("index", index); putString("picture", picture) }).build(),
).build()
fun MediaItem.toItem(): Item = mediaMetadata.extras.let { e ->
    Item(Kind.VIDEO, mediaId, "${mediaMetadata.title ?: ""}", e?.getString("detail").orEmpty(), e?.getString("picture"), e?.getString("channel").orEmpty(), e?.getString("channelId"), durationMs = e?.getLong("duration") ?: 0, playlistId = e?.getString("playlist"), index = e?.getInt("index") ?: -1)
}

/** What the player service and the screens tell each other. Both live in the same process. */
object Now {
    /** Marked parts of the video that plays. */
    val skips = MutableStateFlow<List<Skip>>(emptyList())
    val skipped = MutableSharedFlow<Skip>(extraBufferCapacity = 4)
    /** A marked part that starts now, when the user wants to be asked. */
    val offer = MutableStateFlow<Skip?>(null)
    /** What comes after this video, from YouTube's own list. */
    val following = MutableStateFlow<Pair<String, Item>?>(null)
    /** Stops at this time, or at the end of the video if it is END. */
    val sleep = MutableStateFlow(0L)
    /** Title and channel of a video that was opened by a link, once they are known. */
    val named = MutableStateFlow<Item?>(null)
    const val END = Long.MAX_VALUE
    /** The video in the player. */
    @Volatile var id: String? = null
    /** Without a visible picture only the sound is fetched. */
    val watching = MutableStateFlow(true)
    val soundOnly = MutableStateFlow(false)
    val problem = MutableStateFlow<String?>(null)
    var dismissed: String? = null
}

class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + App.calm)
    private var tries = 0
    private var lastTry = 0L
    private var details: Job? = null

    override fun onCreate() {
        super.onCreate()
        val meter = DefaultBandwidthMeter.getSingletonInstance(this)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(Sources(this, meter)).setBandwidthMeter(meter)
            // Enough for a tunnel, little enough not to waste data on videos that are left early.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 45_000, 700, 1500).setPrioritizeTimeOverSizeThresholds(true).setBackBuffer(15_000, true).build())
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
        now = player
        player.addListener(Events())
        player.addAnalyticsListener(Watch())
        if (BuildConfig.DEBUG) player.addAnalyticsListener(androidx.media3.exoplayer.util.EventLogger("VPlayer"))
        scope.launch { Streams.infos.collect { choose(false); name() } }
        scope.launch { combine(Prefs.sponsor.flow, Prefs.sponsorKinds.flow) { a, k -> a to k }.drop(1).collect { Now.skips.value = emptyList(); Now.offer.value = null; player.currentMediaItem?.let(::prepareDetails) } }
        scope.launch { Now.named.collect { name() } }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction("open-player").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(Rights())
            .setMediaButtonPreferences(listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10).setDisplayName("Back 10 seconds").setPlayerCommand(Player.COMMAND_SEEK_BACK).setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10).setDisplayName("Forward 10 seconds").setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build(),
            )).build()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).setChannelId("player").setChannelName(R.string.note_player).build().apply { setSmallIcon(R.drawable.ic_note) })
        scope.launch { combine(Prefs.qualityWifi.flow, Prefs.qualityMobile.flow, Prefs.captions.flow, Prefs.captionLanguage.flow, Prefs.originalAudio.flow) { _, _, _, _, _ -> }.collect { choose() } }
        scope.launch { combine(Now.watching, Now.soundOnly) { w, s -> w && !s }.collect { on -> player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build() } }
        scope.launch { Prefs.skipSilence.flow.collect { player.skipSilenceEnabled = it } }
        scope.launch { Prefs.evenLoudness.flow.collect { loudness() } }
        scope.launch { while (true) { tick(); delay(250) } }
        scope.launch { while (true) { delay(10_000); if (player.isPlaying) remember(false) } }
    }

    /** The limits that hold until the user picks something else for one video. */
    private fun choose(anew: Boolean = true) {
        val metered = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        val limit = if (metered) Prefs.qualityMobile.value else Prefs.qualityWifi.value
        val b = player.trackSelectionParameters.buildUpon()
        if (anew) b.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        // The limit counts the short side, so tall videos get the same sharpness.
        val tall = player.currentMediaItem?.mediaId?.let { Streams.infos.value[it] }?.adaptiveFormats?.firstOrNull { it.height > 0 }?.let { it.height > it.width } == true
        if (limit <= 0) b.clearVideoSizeConstraints() else if (tall) b.setMaxVideoSize(limit, limit * 3) else b.setMaxVideoSize(limit * 3, limit)
        val language = Prefs.captionLanguage.value.ifBlank { null }
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !Prefs.captions.value).setPreferredTextLanguage(language ?: java.util.Locale.getDefault().language).setSelectUndeterminedTextLanguage(true)
        b.setPreferredAudioRoleFlags(if (Prefs.originalAudio.value) C.ROLE_FLAG_MAIN else 0)
        player.trackSelectionParameters = b.build()
        android.util.Log.d("CustomTube", "limit $limit metered=$metered tall=$tall max=${player.trackSelectionParameters.maxVideoWidth}x${player.trackSelectionParameters.maxVideoHeight} view=${player.trackSelectionParameters.viewportWidth}x${player.trackSelectionParameters.viewportHeight}")
    }
    /** A video that was opened by a link has no title until YouTube has answered. */
    private fun name() {
        val media = player.currentMediaItem ?: return; val old = media.toItem()
        if (old.title.isNotBlank()) return
        val better = Now.named.value?.takeIf { it.id == old.id } ?: Store.file(old.id)?.item ?: Streams.infos.value[old.id]?.let { old.copy(title = it.title.orEmpty(), channel = it.author.orEmpty(), detail = it.author.orEmpty(), channelId = it.channelId) } ?: return
        if (better.title.isNotBlank()) player.replaceMediaItem(player.currentMediaItemIndex, better.toMediaItem())
    }
    private fun loudness() {
        val info = player.currentMediaItem?.mediaId?.let { Streams.infos.value[it] }
        player.volume = if (Prefs.evenLoudness.value) info?.volumeLevel?.takeIf { it in 0.05f..1f } ?: 1f else 1f
    }

    private var loads = Loads()
    private var spare: Job? = null

    /** Sees a refusal while the player still has something to play, and gets new addresses in the meantime. */
    private inner class Watch : AnalyticsListener {
        override fun onLoadCompleted(t: AnalyticsListener.EventTime, e: LoadEventInfo, d: MediaLoadData) { if (d.dataType == C.DATA_TYPE_MEDIA) loads = loads.sent(d.mediaStartTimeMs) }
        override fun onLoadError(t: AnalyticsListener.EventTime, e: LoadEventInfo, d: MediaLoadData, error: java.io.IOException, canceled: Boolean) {
            if (canceled || d.dataType != C.DATA_TYPE_MEDIA || httpCode(error) != 403 || spare?.isActive == true) return
            val id = player.currentMediaItem?.mediaId ?: return
            loads = loads.copy(refused = d.mediaStartTimeMs)
            spare = scope.launch { renew(id) }
        }
    }
    private suspend fun renew(id: String) { val seen = loads; loads = Loads(); withContext(Dispatchers.IO) { runCatching { Yt.refused(id, seen); Yt.streams(id) } } }

    private inner class Events : Player.Listener {
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            Now.id = item?.mediaId
            Now.skips.value = emptyList(); Now.offer.value = null; Now.dismissed = null; Now.problem.value = null
            if (item != null && Now.following.value?.first != item.mediaId) Now.following.value = null
            if (Now.sleep.value == Now.END && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) { player.pause(); Now.sleep.value = 0 }
            if (item == null) return
            tries = 0; loads = Loads(); spare?.cancel(); spare = null
            choose()
            if (!Prefs.rememberSpeed.value) player.playbackParameters = PlaybackParameters(1f)
            prepareDetails(item); name()
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) { loudness(); if (System.currentTimeMillis() - lastTry > 60_000) tries = 0 }
            if (state == Player.STATE_ENDED) { remember(true); scope.launch { goOn() } }
        }
        override fun onIsPlayingChanged(playing: Boolean) { if (!playing) remember(false) }
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (old.mediaItem?.mediaId != new.mediaItem?.mediaId) old.mediaItem?.let { save(it, old.positionMs, 0) }
        }
        override fun onPlayerError(error: PlaybackException) = recover(error)
    }

    private fun prepareDetails(media: MediaItem) {
        details?.cancel()
        details = scope.launch {
            val id = media.mediaId
            launch { if (Prefs.sponsor.value) runCatching { withContext(Dispatchers.IO) { Skips.ask(id, Prefs.sponsorKinds.value) } }.onSuccess { if (player.currentMediaItem?.mediaId == id) Now.skips.value = it } }
        }
    }

    /** Fresh addresses for the first problems, and then the reason. */
    private fun recover(error: PlaybackException) {
        val id = player.currentMediaItem?.mediaId ?: return
        val reasons = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
        val no = reasons.filterIsInstance<Unplayable>().firstOrNull()
        val offline = reasons.any { it is java.net.UnknownHostException } || reasons.filterIsInstance<YtError>().any { "internet" in it.message.orEmpty() }
        android.util.Log.w("CustomTube", "player: ${reasons.joinToString(" < ") { "${it.javaClass.simpleName} ${it.message?.take(120)}" }}")
        // Damaged data would be played again from the memory of watched parts, and fail again.
        val damaged = error.errorCode in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
        if (offline || no != null && !no.robotCheck || tries >= 4) {
            Now.problem.value = when { offline -> "No internet connection."; no != null -> no.message; else -> reasons.filterIsInstance<YtError>().firstOrNull()?.message ?: "YouTube refuses to send this video right now. Try again in a few minutes." }
            if (damaged) App.scope.launch { StreamCache.forget(this@PlaybackService, id) }
            // The user's own "Try again" gets all the attempts.
            tries = 0
            return
        }
        tries++; lastTry = System.currentTimeMillis()
        val at = player.currentPosition
        scope.launch {
            // Usually the new addresses are already here, because the refusal came long before the buffer ran out.
            val ready = spare; spare = null
            if (httpCode(error) == 403 && ready != null) ready.join() else withContext(Dispatchers.IO) { if (damaged) StreamCache.forget(this@PlaybackService, id); runCatching { if (httpCode(error) == 403 || no != null) Yt.refused(id) else Yt.forgetStreams() } }
            if (tries > 1) delay(400L * tries)
            if (player.currentMediaItem?.mediaId != id) return@launch
            player.seekTo(at); player.prepare()
        }
    }

    /** Runs four times a second: marked parts and the sleep timer. */
    private fun tick() {
        val until = Now.sleep.value
        if (until in 1 until Now.END && System.currentTimeMillis() >= until) { player.pause(); Now.sleep.value = 0 }
        if (!player.isPlaying) return
        val at = player.currentPosition
        val skip = Now.skips.value.firstOrNull { at >= it.from && at < it.to - 400 }
        if (skip == null) { Now.offer.value = null; return }
        val name = "${skip.from}"
        if (Prefs.sponsorAsk.value || Now.dismissed == name) { Now.offer.value = skip; return }
        val end = player.duration
        if (end > 0 && skip.to >= end - 500 && !player.hasNextMediaItem()) player.seekTo((end - 200).coerceAtLeast(at)) else player.seekTo(skip.to)
        Now.skipped.tryEmit(skip)
    }

    private fun remember(finished: Boolean) { player.currentMediaItem?.let { save(it, if (finished) player.duration.coerceAtLeast(0) else player.currentPosition, player.duration.takeIf { d -> d > 0 } ?: 0) } }
    private fun save(media: MediaItem, at: Long, length: Long) {
        if (Prefs.incognito.value || at < 3000) return
        val item = media.toItem(); val signed = Yt.signedIn
        val live = Streams.infos.value[item.id]?.isLive == true
        // Not in the scope of the player: Android may close that right now, and the place would be lost.
        App.scope.launch {
            if (Prefs.localHistory.value) runCatching { Store.keepPlace(item, if (live) 0 else at, if (length > 0) length else item.durationMs) }
            // This is what fills the history of the account and teaches YouTube what to suggest.
            if (signed && Store.file(item.id)?.state != Saved.DONE) runCatching { Yt.seen(item.id, at / 1000f) }
        }
    }

    private suspend fun goOn() {
        if (Now.sleep.value == Now.END) { Now.sleep.value = 0; return }
        if (!Prefs.autoplay.value || player.hasNextMediaItem()) return
        val id = player.currentMediaItem?.mediaId ?: return
        val next = Now.following.value?.takeIf { it.first == id }?.second ?: runCatching { Yt.watch(id)?.let { m -> m.nextVideo?.item() ?: m.suggestions.shelves().firstOrNull()?.items?.firstOrNull { it.kind == Kind.VIDEO && !it.short } } }.getOrNull() ?: return
        // Time to say no, like on YouTube.
        if (Now.watching.value) delay(5000)
        if (player.playbackState != Player.STATE_ENDED || player.currentMediaItem?.mediaId != id || !Prefs.autoplay.value) return
        player.addMediaItem(next.toMediaItem()); player.seekToNextMediaItem(); player.play()
    }

    private inner class Rights : MediaSession.Callback {
        // Other apps and the system may control playback, but only this app may choose what plays.
        override fun onAddMediaItems(s: MediaSession, who: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
            if (who.packageName != packageName) Futures.immediateFuture(mutableListOf()) else Futures.immediateFuture(items.map { it.buildUpon().setUri("vidora://v/${it.mediaId}").build() }.toMutableList())
        override fun onPlaybackResumption(s: MediaSession, who: MediaSession.ControllerInfo, forPlay: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val last = Store.watched(1).firstOrNull() ?: return Futures.immediateFailedFuture(UnsupportedOperationException())
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(last.toMediaItem()), 0, Store.place(last.id)))
        }
    }

    /** Only the tests look at this. */
    companion object { var now: ExoPlayer? = null; private set }
    override fun onGetSession(who: MediaSession.ControllerInfo) = session
    override fun onTaskRemoved(intent: Intent?) { if (!player.playWhenReady || player.mediaItemCount == 0 || !Prefs.background.value) { remember(false); player.stop(); stopSelf() } }
    override fun onDestroy() {
        remember(false)
        scope.cancel()
        session.release(); player.release(); now = null
        super.onDestroy()
    }
}
