package app.vidora

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import androidx.work.Configuration
import app.vidora.newtube.BotWallPrefsStore
import app.vidora.newtube.EmbedIdentityPrefsStore
import app.vidora.newtube.PlaybackIdentityPrefsStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper
import com.liskovsoft.sharedutils.okhttp.OkHttpManager
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.app.AppServiceIntCached
import com.liskovsoft.youtubeapi.browse.v2.BrowseServiceGates
import com.liskovsoft.youtubeapi.innertube.ytcfg.EmbedIdentityPersistence
import com.liskovsoft.youtubeapi.next.v2.WatchNextGates
import com.liskovsoft.youtubeapi.search.v2.SearchServiceGates
import com.liskovsoft.youtubeapi.service.AccountWrites
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService
import com.liskovsoft.youtubeapi.videoinfo.models.VodDelivery
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class App : Application(), SingletonImageLoader.Factory, Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        context = this
        Prefs.init(this)
        startEngine()
        switches()
        Downloads.init()
        NewVideos.schedule(this)
    }

    /** Turning something off also stops what it is doing right now. */
    private fun switches() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + calm)
        scope.launch { Prefs.soundOnly.flow.collect { if (!it) Now.soundOnly.value = false } }
        scope.launch { Prefs.sleepTimer.flow.collect { if (!it) Now.sleep.value = 0 } }
        scope.launch { Prefs.dearrow.flow.collect { if (!it) Honest.clear() } }
        scope.launch(Dispatchers.IO) { Prefs.localHistory.flow.collect { runCatching { if (it) Store.readPercents() else Store.percents.value = emptyMap() } } }
        scope.launch { Prefs.downloads.flow.drop(1).collect { Downloads.switched() } }
        scope.launch { Prefs.notify.flow.drop(1).collect { NewVideos.schedule(this@App) } }
    }

    /** The same switches the phone version of the engine was tested with. */
    private fun startEngine() {
        // Must come before anything opens a connection.
        OkHttpManager.setPreferHttp2(true)
        GlobalPreferences.instance(this)
        AccountWrites.setHistoryBlocked(Prefs.incognito.value)
        DefaultHeaders.brotliEnabled = true
        BrowseServiceGates.skipContinuationPreCombine = true
        SearchServiceGates.historyMatchesQuery = true
        WatchNextGates.suggestionsSectionContinuation = true
        YouTubeMediaItemService.setSingleFlightEnabled(true)
        YouTubeMediaItemService.setPreconnectMediaHost(true)
        AppServiceIntCached.setPersistedAppInfoEnabled(true)
        EmbedIdentityPersistence.setStore(EmbedIdentityPrefsStore(this))
        // The order of sources made for phones. Without it, videos stop after exactly one minute.
        VideoInfoService.setPreferNoPotClient(true)
        VodDelivery.setHlsEnabled(true)
        VideoInfoService.setKidsChannelHintEnabled(true)
        VideoInfoService.setLiveCardHintEnabled(true)
        VideoInfoService.setEmbedRerollEnabled(true)
        VideoInfoService.setFoldHlsChallenge(true)
        VideoInfoService.setKeepSigRuntimeAlive(true)
        VideoInfoService.setPreferDashManifestForLive(true)
        VideoInfoService.setSkipLiveDashInfoWithManifest(true)
        VideoInfoService.setBotWallStore(BotWallPrefsStore(this))
        VideoInfoService.setWallMemoryStore(PlaybackIdentityPrefsStore(this, PlaybackIdentityPrefsStore.KEY_WALLS))
        VideoInfoService.setPlaybackIdentityStore(PlaybackIdentityPrefsStore(this))
        VideoInfoService.setWallMemoryEnabled(true)
        VideoInfoService.setVodVrLateEnabled(true)
        VideoInfoService.setPlaybackRerollEnabled(true)
        VideoInfoService.setPlaybackKeepEnabled(true)
        VideoInfoService.setSkipStoryboardEnrichment(true)
        Thread { runCatching { RetrofitHelper.warmUpApiConnection("https://www.youtube.com/generate_204") } }.apply { isDaemon = true }.start()
        // The proof that YouTube asks for before it sends video takes a while. Get it ready once the first screen is there.
        Handler(Looper.getMainLooper()).postDelayed({ runCatching { VideoInfoService.warmUpPoTokenGate() } }, 3000)
        var first = true
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Connections of the old network would hang.
                if (!first) Thread { runCatching { OkHttpManager.evictConnections() } }.start()
                first = false
            }
        })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) VideoInfoService.releaseSigRuntime()
    }

    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("pictures")).maxSizeBytes(120L * 1024 * 1024).build() }
        .crossfade(120).build()

    companion object {
        lateinit var context: Context private set
        /** A job in the background that fails, for example because the phone is full, must not take the app down. */
        val calm = CoroutineExceptionHandler { _, e -> android.util.Log.w("CustomTube", "background: ${e.javaClass.simpleName} ${e.message}") }
        /** For what has to be finished even if the screen or the player closes. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + calm)
        /** The engine often only says that there was no answer. This tells whether the phone has a connection at all. */
        val online get() = runCatching { context.getSystemService(ConnectivityManager::class.java).activeNetwork != null }.getOrDefault(true)
        /** Tests put a broken internet in here. It does nothing in the finished app. */
        @Volatile var fault: okhttp3.Interceptor? = null
        /** For pictures and video. The engine's own client adds headers that the video servers refuse. */
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).fastFallback(true).pingInterval(10, TimeUnit.SECONDS)
                .apply { if (BuildConfig.DEBUG) addInterceptor { c -> fault?.intercept(c) ?: c.proceed(c.request()) } }.build()
        }
    }
}
