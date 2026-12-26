package app.vidora

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import android.text.Layout
import android.text.SpannableStringBuilder
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

/** The screens' view of the player. */
class Playing(context: Context) {
    private val future = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
    var player by mutableStateOf<MediaController?>(null); private set
    var item by mutableStateOf<Item?>(null); private set
    var queue by mutableStateOf<List<Item>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var wanted by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var ended by mutableStateOf(false); private set
    var speed by mutableFloatStateOf(1f); private set
    var loop by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var tracks by mutableStateOf(Tracks.EMPTY); private set
    /** The subtitles of this moment. */
    var words by mutableStateOf<List<Cue>>(emptyList()); internal set
    var ratio by mutableFloatStateOf(16f / 9); private set
    var height by mutableIntStateOf(0); private set
    var position by mutableLongStateOf(0L); private set
    var buffered by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var live by mutableStateOf(false); private set
    private var waiting: (() -> Unit)? = null

    init {
        future.addListener({
            player = runCatching { future.get() }.getOrNull()?.also { p ->
                p.addListener(object : Player.Listener { override fun onEvents(x: Player, e: Player.Events) = read(p, e.contains(Player.EVENT_TIMELINE_CHANGED) || e.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) })
                read(p, true)
            }
            // What was asked for while the player was still starting, such as a link from another app.
            if (player != null) { waiting?.invoke(); waiting = null }
        }, ContextCompat.getMainExecutor(context))
    }
    private fun read(p: Player, list: Boolean) {
        if (list || queue.size != p.mediaItemCount) queue = List(p.mediaItemCount) { p.getMediaItemAt(it).toItem() }
        item = p.currentMediaItem?.toItem(); index = p.currentMediaItemIndex
        playing = p.isPlaying; wanted = p.playWhenReady; ended = p.playbackState == Player.STATE_ENDED
        loading = p.playbackState == Player.STATE_BUFFERING
        speed = p.playbackParameters.speed; loop = p.repeatMode == Player.REPEAT_MODE_ONE; shuffle = p.shuffleModeEnabled
        tracks = p.currentTracks; val now = middle(p.currentCues.cues); if (now != words) words = now
        p.videoSize.let { if (it.width > 0 && it.height > 0) { ratio = (it.width * it.pixelWidthHeightRatio / it.height).coerceIn(0.4f, 3f); height = minOf(it.width, it.height) } }
        live = p.isCurrentMediaItemLive
        time()
    }
    /** Called while the player can be seen. */
    fun time() { player?.let { position = it.currentPosition; buffered = it.bufferedPosition; duration = it.duration.takeIf { d -> d > 0 } ?: 0 } }

    private fun ready(run: () -> Unit) { if (player != null) run() else waiting = run }
    fun play(items: List<Item>, start: Int = 0, at: Long = -1) = ready {
        val p = player!!; val first = items.getOrNull(start) ?: return@ready
        val from = if (at >= 0) at else if (Prefs.resume.value && Prefs.localHistory.value && !first.live) runCatching { Store.place(first.id) }.getOrDefault(0) else 0
        ratio = 16f / 9; height = 0
        p.shuffleModeEnabled = false; p.repeatMode = Player.REPEAT_MODE_OFF
        p.setMediaItems(items.map { it.toMediaItem() }, start, from)
        p.prepare(); p.play()
    }
    fun next(item: Item) = ready { player!!.run { addMediaItem((currentMediaItemIndex + 1).coerceAtMost(mediaItemCount), item.toMediaItem()) } }
    fun last(item: Item) = ready { player!!.addMediaItem(item.toMediaItem()) }
    fun remove(i: Int) { player?.removeMediaItem(i) }
    fun move(from: Int, to: Int) { player?.moveMediaItem(from, to) }
    fun jump(i: Int) { player?.run { seekToDefaultPosition(i); prepare(); play() } }
    fun toggle() { player?.run { if (playWhenReady && playbackState == Player.STATE_READY) pause() else { if (playbackState == Player.STATE_ENDED) seekTo(0); if (playbackState == Player.STATE_IDLE) { Now.problem.value = null; prepare() }; play() } } }
    fun pause() { player?.pause() }
    fun retry() { Now.problem.value = null; player?.run { prepare(); play() } }
    fun seek(ms: Long) { player?.run { seekTo(ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)); time() } }
    fun goLive() { player?.seekToDefaultPosition() }
    fun forward() { player?.seekToNextMediaItem() }
    fun back() { player?.run { if (currentPosition > 5000 || !hasPreviousMediaItem()) seekTo(0) else seekToPreviousMediaItem() } }
    fun speed(v: Float, keep: Boolean = true) { player?.playbackParameters = PlaybackParameters(v); if (keep) Prefs.speed.set(v) }
    fun loop(on: Boolean) { player?.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
    fun shuffle(on: Boolean) { player?.shuffleModeEnabled = on }
    fun stop() { player?.run { pause(); clearMediaItems() }; Now.problem.value = null }

    // --- Qualities, captions, languages ---

    /** YouTube's automatic subtitles want to start at the left edge. Here they are always in the middle, at the bottom, or at the top if the maker put them there. */
    internal fun middle(all: List<Cue>): List<Cue> {
        fun Cue.high() = lineType == Cue.LINE_TYPE_FRACTION && line in 0f..0.4f || lineType == Cue.LINE_TYPE_NUMBER && line != Cue.DIMEN_UNSET && line in 0f..4f
        fun join(l: List<Cue>, top: Boolean): Cue? { val lines = l.mapNotNull { it.text?.trim() }.filter { it.isNotEmpty() }.distinctBy { it.toString() }; if (lines.isEmpty()) return null
            val text = SpannableStringBuilder(); lines.forEachIndexed { n, s -> if (n > 0) text.append('\n'); text.append(s) }
            return Cue.Builder().setText(text).setTextAlignment(Layout.Alignment.ALIGN_CENTER).apply { if (top) setLine(0.05f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START) }.build() }
        val (top, bottom) = all.filter { it.bitmap == null }.partition { it.high() }
        return listOfNotNull(join(top, true), join(bottom, false)) + all.filter { it.bitmap != null }
    }

    private fun formats(type: Int) = tracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it, true) }.map { Triple(g, it, g.getTrackFormat(it)) } }
    private val Format.short get() = minOf(width, height)
    val qualities: List<Int> get() = formats(C.TRACK_TYPE_VIDEO).map { it.third.short }.filter { it > 0 }.distinct().sortedDescending()
    fun name(q: Int): String { val f = formats(C.TRACK_TYPE_VIDEO).filter { it.third.short == q }.maxOfOrNull { it.third.frameRate } ?: 0f; return "${q}p" + (if (f > 40) "${f.toInt()}" else "") + (if (q >= 2160) " 4K" else if (q >= 720) " HD" else "") }
    /** Null means automatic. */
    val chosenQuality: Int? get() = player?.trackSelectionParameters?.overrides?.values?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }?.let { o -> o.mediaTrackGroup.getFormat(o.trackIndices.first()).short }
    fun quality(q: Int?) {
        val p = player ?: return
        val b = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (q != null) {
            // Prefer the newer, smaller format when the phone can play it.
            val best = formats(C.TRACK_TYPE_VIDEO).filter { it.third.short == q }.maxByOrNull { val c = it.third.codecs.orEmpty(); it.third.frameRate * 10 + if (c.startsWith("vp9") || c.startsWith("vp09")) 2 else if (c.startsWith("avc")) 1 else 0 } ?: return
            b.clearVideoSizeConstraints().setOverrideForType(TrackSelectionOverride(best.first.mediaTrackGroup, best.second))
        }
        p.trackSelectionParameters = b.build()
    }

    /** The engine marks a caption that a computer translated with a star. */
    class Caption(val name: String, val translated: Boolean, internal val group: Tracks.Group, internal val track: Int)
    val captions: List<Caption> get() = formats(C.TRACK_TYPE_TEXT).map { (g, i, f) -> val n = f.label ?: f.language ?: "Captions"; Caption(n.removeSuffix("*").replaceFirstChar { it.uppercase() }, n.endsWith("*") && !n.contains("auto-generated"), g, i) }
    val caption: Caption? get() = captions.firstOrNull { it.group.isTrackSelected(it.track) }
    fun caption(c: Caption?) {
        val p = player ?: return
        Prefs.captions.set(c != null)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, c == null).apply { if (c != null) setOverrideForType(TrackSelectionOverride(c.group.mediaTrackGroup, c.track)) }.build()
    }
    val voices: List<Pair<String, Triple<Tracks.Group, Int, Format>>> get() = formats(C.TRACK_TYPE_AUDIO).filter { !it.third.language.isNullOrBlank() }.groupBy { it.third.label ?: it.third.language!! }.map { (n, l) -> n.replaceFirstChar { it.uppercase() } to l.maxBy { it.third.bitrate } }
    fun voice(t: Triple<Tracks.Group, Int, Format>) { player?.run { trackSelectionParameters = trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.first.mediaTrackGroup, t.second)).build() } }

    fun close() = MediaController.releaseFuture(future)
}
