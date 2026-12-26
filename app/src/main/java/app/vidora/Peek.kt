package app.vidora

import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter

/** Plays a video silently inside a list, without opening it. Only one at a time, small, and never while the real player plays. It leaves no trace in any history. */
object Peek {
    /** The list entry that was asked for. Its picture stays until the first frame is there. */
    var key by mutableStateOf<String?>(null); private set
    var id: String? = null; private set
    var showing by mutableStateOf(false); private set
    var ratio by mutableFloatStateOf(16f / 9); private set
    /** A finger asked for it. Then a list that stops does not take it away. */
    var wished = false; private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    private var player: ExoPlayer? = null
    private var trouble: ((String) -> Unit)? = null
    /** After a refusal it does not go on by itself for a while. */
    private var restUntil = 0L

    /** `wished` is a finger that was held. Otherwise the list stopped here. */
    fun start(c: Context, k: String, i: Item, wished: Boolean, say: (String) -> Unit = {}) {
        if (k == key || i.kind != Kind.VIDEO || i.upcoming || i.live) return
        if (!wished && (System.currentTimeMillis() < restUntil || !App.online || !allowed(c))) return
        stop(); key = k; id = i.id; this.wished = wished; trouble = if (wished) say else null
        val p = player ?: make(c.applicationContext).also { player = it }
        p.setMediaItem(i.toMediaItem()); p.prepare(); p.play()
    }
    private fun allowed(c: Context): Boolean {
        if (c.getSystemService(PowerManager::class.java).isPowerSaveMode) return false
        return when (Prefs.peekAuto.value) { 0 -> false; 1 -> !c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered; else -> true }
    }
    private fun make(c: Context) = ExoPlayer.Builder(c).setMediaSourceFactory(Sources(c, DefaultBandwidthMeter.getSingletonInstance(c), true))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4000, 8000, 400, 800).build()).build().apply {
            // No sound at all: nothing is loaded for it, and music from other apps goes on.
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setMaxVideoSize(854, 480).build()
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { showing = true }
                override fun onVideoSizeChanged(s: VideoSize) { if (s.height > 0) ratio = (s.width * s.pixelWidthHeightRatio / s.height).coerceIn(0.4f, 3f) }
                override fun onPlayerError(e: PlaybackException) { restUntil = System.currentTimeMillis() + 5 * 60_000; trouble?.invoke("This video can't be played here. Tap to open it."); stop() }
                override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) stop() }
            })
        }
    fun show(v: TextureView) { player?.setVideoTextureView(v) }
    fun hide(v: TextureView) { player?.clearVideoTextureView(v) }
    /** The entry scrolled out of sight. */
    fun leave(k: String) { if (key == k) stop() }
    /** The video is opened: it goes on where the small one was. -1 if there is nothing to go on with. */
    fun handOver(video: String): Long { player?.let { if (id == video && showing) position = it.currentPosition }; val at = if (id == video && showing && position > 3000) position else -1; release(); return at }
    fun time() { player?.let { position = it.currentPosition; duration = it.duration.coerceAtLeast(0) } }
    fun stop() { if (key == null) return; key = null; id = null; showing = false; position = 0; duration = 0; player?.run { stop(); clearMediaItems() } }
    /** The app is left or the real player starts: the decoder is needed elsewhere. */
    fun release() { stop(); player?.release(); player = null }
}
