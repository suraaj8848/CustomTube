package app.vidora

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.Util
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.AdaptationSet
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.Descriptor
import androidx.media3.exoplayer.dash.manifest.Representation
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.vidora.newtube.LiveDashManifestParser
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** YouTube says no: removed, private, for members, not in this country. Asking again does not help. */
class Unplayable(message: String, val robotCheck: Boolean) : IOException(message)

/** What is known about the streams of the videos that were opened last. The screens show qualities and captions from here. */
object Streams {
    val infos = MutableStateFlow<Map<String, MediaItemFormatInfo>>(emptyMap())
    fun keep(id: String, info: MediaItemFormatInfo) = synchronized(this) { infos.value = (infos.value - id).entries.toList().takeLast(4).associate { it.toPair() } + (id to info) }
}

/** Parts that were already watched replay from here without using data. Only one may exist per process. */
internal object StreamCache {
    private var cache: SimpleCache? = null
    fun get(c: Context) = synchronized(this) { cache ?: SimpleCache(File(c.cacheDir, "stream"), LeastRecentlyUsedCacheEvictor(250L * 1024 * 1024), StandaloneDatabaseProvider(c)).also { cache = it } }
    /** Throws away what is kept of one video, because it may be damaged. */
    fun forget(c: Context, id: String) { runCatching { get(c).run { keys.filter { it.startsWith("$id/") }.forEach(::removeResource) } } }
}

/** Gives up at once on what will not get better, so the player can ask YouTube for new addresses. */
private class Patience : DefaultLoadErrorHandlingPolicy(4) {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (httpCode(info.exception) in setOf(403, 404, 410)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
}
fun httpCode(e: Throwable): Int = generateSequence(e) { it.cause }.take(8).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode ?: 0

/** Which parts of a video YouTube sent and which it refused, in milliseconds of the video. */
data class Loads(val refused: Long = -1, val lowest: Long = -1, val highest: Long = -1) {
    fun sent(at: Long) = if (at < 0) this else copy(lowest = if (lowest < 0) at else minOf(lowest, at), highest = maxOf(highest, at))
}

/** A video with adverts is held back for as long as the adverts would run. This waits that long, but only if YouTube really refuses. */
private class Held(private val info: MediaItemFormatInfo, private val up: DataSource.Factory) : DataSource.Factory {
    @Volatile private var sentAt = 0L
    override fun createDataSource(): DataSource = up.createDataSource().let { inner -> object : DataSource by inner {
        override fun open(spec: DataSpec): Long {
            var again = 0
            while (true) {
                val asked = SystemClock.elapsedRealtime()
                try { return inner.open(spec).also { if (sentAt == 0L && spec.uri.path.orEmpty().startsWith("/videoplayback")) sentAt = SystemClock.elapsedRealtime() } }
                catch (e: IOException) {
                    val now = SystemClock.elapsedRealtime(); val ready = info.mediaReadyAtMs
                    if (httpCode(e) != 403 || ready <= 0 || sentAt in 1 until asked) throw e
                    val wait = if (now < ready) ready - now else if (again < 2) 3000L * ++again else throw e
                    if (now + wait > ready + 10_000) throw e
                    runCatching { inner.close() }
                    try { Thread.sleep(wait) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
                }
            }
        }
    } }
}

class Sources(private val context: Context, private val meter: TransferListener, private val peek: Boolean = false) : MediaSource.Factory {
    private val net: DataSource.Factory = OkHttpDataSource.Factory(App.http).setUserAgent(AGENT).setTransferListener(meter)
    private val any: DataSource.Factory = DefaultDataSource.Factory(context, net)
    // The address of a stream changes every time, but its file does not.
    private fun cached(id: String, up: DataSource.Factory): DataSource.Factory = CacheDataSource.Factory().setCache(StreamCache.get(context)).setUpstreamDataSourceFactory(up).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).setCacheKeyFactory { streamKey(id, it.uri) ?: it.key ?: "${it.uri}" }

    override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = this
    override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = this
    override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_OTHER)

    override fun createMediaSource(item: MediaItem): MediaSource = Later(item) { build(item, item.mediaId) }

    /** Runs on a thread of its own, because it waits for YouTube. */
    private fun build(item: MediaItem, id: String): MediaSource {
        Store.file(id)?.takeIf { it.state == Saved.DONE }?.path?.let { path ->
            if (Downloads.there(path)) return ProgressiveMediaSource.Factory(any).createMediaSource(item.buildUpon().setUri(if (Downloads.outside(path)) Uri.parse(path) else Uri.fromFile(File(path))).build())
        }
        val info = Yt.streams(id)
        if (info.isUnplayable) throw Unplayable(info.playabilityReason?.takeIf { it.isNotBlank() } ?: "This video can't be played.", info.isBotCheckRequired)
        // The screens only want to know about the video in the real player.
        if (!peek) Streams.keep(id, info)
        val live = info.isLive
        val net = if (live || info.mediaReadyAtMs <= 0) net else Held(info, net)
        return when {
            live && info.containsDashUrl() -> DashMediaSource.Factory(DefaultDashChunkSource.Factory(net), net).setManifestParser(LiveDashManifestParser()).setLoadErrorHandlingPolicy(Patience())
                .createMediaSource(item.buildUpon().setUri(info.dashManifestUrl).setMimeType(MimeTypes.APPLICATION_MPD).build())
            live && info.containsHlsUrl() -> hls(item, info.hlsManifestUrl, net)
            info.containsDashFormats() -> {
                val mpd = info.createMpdStream() ?: throw YtError("YouTube sent no video.")
                val manifest = Still().parse(Uri.parse("https://youtube.com/$id.mpd"), mpd)
                DashMediaSource.Factory(DefaultDashChunkSource.Factory(cached(id, net)), null).setLoadErrorHandlingPolicy(Patience()).createMediaSource(manifest, item)
            }
            info.containsHlsUrl() -> hls(item, info.hlsManifestUrl, net)
            info.containsUrlFormats() -> ProgressiveMediaSource.Factory(net).setLoadErrorHandlingPolicy(Patience()).createMediaSource(item.buildUpon().setUri(info.createUrlList().first()).build())
            else -> throw YtError("YouTube sent no video.")
        }
    }
    private fun hls(item: MediaItem, url: String, net: DataSource.Factory) = HlsMediaSource.Factory(net).setAllowChunklessPreparation(true).setLoadErrorHandlingPolicy(Patience())
        .createMediaSource(item.buildUpon().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())

    companion object {
        const val AGENT = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"
        fun streamKey(video: String, uri: Uri): String? {
            if (uri.host?.endsWith("googlevideo.com") != true) return null
            fun part(name: String) = uri.getQueryParameter(name) ?: Regex("/$name/([^/]+)").find(uri.path.orEmpty())?.groupValues?.get(1)
            val tag = part("itag") ?: return null
            // Old and new versions of the same stream must not be mixed.
            return listOf(video, tag, part("lmt"), part("xtags"), part("sq"), part("range")).joinToString("/")
        }
    }
}

/** The engine's description sometimes calls a finished video "dynamic", which makes a player wait for more of it. */
private class Still : DashManifestParser() {
    // "drc" is a second version of the sound with everything equally loud. The original is what people expect.
    override fun buildAdaptationSet(id: Long, contentType: Int, representations: List<Representation>, accessibilityDescriptors: List<Descriptor>, essentialProperties: List<Descriptor>, supplementalProperties: List<Descriptor>): AdaptationSet =
        super.buildAdaptationSet(id, contentType, representations.filter { it.format.id?.endsWith("-drc") != true }.ifEmpty { representations }, accessibilityDescriptors, essentialProperties, supplementalProperties)
    override fun buildMediaPresentationDescription(availabilityStartTime: Long, durationMs: Long, minBufferTimeMs: Long, dynamic: Boolean, minUpdateTimeMs: Long, timeShiftBufferDepthMs: Long, suggestedPresentationDelayMs: Long, publishTimeMs: Long, programInformation: androidx.media3.exoplayer.dash.manifest.ProgramInformation?, utcTiming: androidx.media3.exoplayer.dash.manifest.UtcTimingElement?, serviceDescription: androidx.media3.exoplayer.dash.manifest.ServiceDescriptionElement?, location: Uri?, periods: MutableList<androidx.media3.exoplayer.dash.manifest.Period>) =
        super.buildMediaPresentationDescription(C.TIME_UNSET, durationMs, minBufferTimeMs, false, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET, publishTimeMs, programInformation, utcTiming, serviceDescription, location, periods)
}

/** A source that is only asked for when the player gets to it, and asked again after an error. */
private class Later(@Volatile private var item: MediaItem, private val find: () -> MediaSource) : CompositeMediaSource<Int>() {
    private var child: MediaSource? = null
    private var problem: IOException? = null
    private var work: Future<*>? = null
    private var round = 0

    override fun getMediaItem() = item
    override fun canUpdateMediaItem(new: MediaItem) = new.mediaId == item.mediaId
    override fun updateMediaItem(new: MediaItem) { item = new }
    override fun prepareSourceInternal(listener: TransferListener?) {
        super.prepareSourceInternal(listener)
        val home: Handler = Util.createHandlerForCurrentLooper()
        val mine = ++round
        problem = null
        work = threads.submit {
            val result = runCatching(find)
            home.post {
                if (mine != round) return@post
                result.onSuccess { child = it; prepareChildSource(0, it) }.onFailure { problem = it as? IOException ?: IOException(it.message, it) }
            }
        }
    }
    override fun maybeThrowSourceInfoRefreshError() { problem?.let { throw it }; super.maybeThrowSourceInfoRefreshError() }
    override fun onChildSourceInfoRefreshed(id: Int, source: MediaSource, timeline: Timeline) = refreshSourceInfo(object : ForwardingTimeline(timeline) {
        // Screens and the notification read title and picture from here.
        override fun getWindow(index: Int, window: Window, projection: Long): Window = super.getWindow(index, window, projection).also { it.mediaItem = item }
    })
    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, start: Long): MediaPeriod = child!!.createPeriod(id, allocator, start)
    override fun releasePeriod(period: MediaPeriod) { child?.releasePeriod(period) }
    override fun releaseSourceInternal() {
        round++
        work?.cancel(true)
        super.releaseSourceInternal()
        child = null
    }
    private companion object { val threads = Executors.newCachedThreadPool { Thread(it, "streams").apply { isDaemon = true } } }
}
