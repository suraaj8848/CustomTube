package app.vidora.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import android.os.SystemClock
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import app.vidora.*
import app.vidora.R
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Set by the activity while the video floats in its own small window. */
val inPip = MutableStateFlow(false)
/** Fullscreen, so the activity can hide the system bars and turn the picture. */
val wide = MutableStateFlow(false)

val MINI = 60.dp
val BAR = 52.dp

/** The player lies over the pages. `f` says how far it is open: 0 is the mini player, 1 covers the page. */
@Composable fun WatchLayer(bottom: Dp) {
    val vm = LocalVm.current; val p = vm.playing; val item = p.item ?: return
    val pip by inPip.collectAsState(); val full by wide.collectAsState()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val scope = rememberCoroutineScope(); val f = remember { Animatable(if (vm.full) 1f else 0f) }
    LaunchedEffect(vm.full) { f.animateTo(if (vm.full) 1f else 0f, tween(260)); if (!vm.full) wide.value = false }
    LaunchedEffect(item.id) { vm.open(item) }
    LaunchedEffect(p.playing, vm.full) { while (true) { p.time(); delay(if (p.playing) 250 else 1000) } }
    // Turning the phone opens fullscreen, but only for the open player and wide videos.
    // The small window counts as sideways too, also for a moment after it closes. That must not open fullscreen.
    val activity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(landscape, pip) { if (landscape && !pip) { delay(250); if (Prefs.turnFull.value && activity?.isInPictureInPictureMode != true && vm.full && p.ratio >= 1f) wide.value = true } }
    BackHandler(vm.full) { if (wide.value) wide.value = false else vm.full = false }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight; val open = f.value; val big = full || pip
        val status = if (big) 0.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        // Tall videos get more room, but the title below stays visible.
        // While the phone turns, the screen can be wider than it is tall for a moment.
        val videoH = if (big) h else minOf(h, (w / p.ratio).coerceIn(w * 9 / 16, maxOf(h * 0.62f, w * 9 / 16)))
        val gap = if (big) 0.dp else lerp(8.dp, 0.dp, (open * 3).coerceAtMost(1f)); val top = lerp(h - bottom - MINI - 4.dp, 0.dp, open)
        val round = if (big) RectangleShape else RoundedCornerShape(lerp(14.dp, 0.dp, (open * 3).coerceAtMost(1f)))
        val dragging = Modifier.pointerInput(big, h) {
            if (big) return@pointerInput
            val way = (h - bottom - MINI).toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false); var moved = 0f; var mine = false; var speed = 0f; var last = down.uptimeMillis
                while (true) {
                    val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (e.changes.size > 1) break
                    val d = c.positionChange(); moved += d.y
                    if (!mine && abs(moved) > viewConfiguration.touchSlop * 1.3f && abs(moved) > abs(c.position.x - down.position.x)) { if (vm.full && moved < 0) { if (Prefs.swipeFull.value && moved < -80.dp.toPx()) { c.consume(); wide.value = true; break } } else mine = true }
                    if (mine) { c.consume(); speed = d.y / (c.uptimeMillis - last).coerceAtLeast(1); scope.launch { f.snapTo((f.value - d.y / way).coerceIn(0f, 1f)) } }
                    last = c.uptimeMillis
                    if (!c.pressed) break
                }
                if (mine) { val to = if (speed < -0.6f) true else if (speed > 0.6f) false else f.value > 0.5f; vm.full = to; scope.launch { f.animateTo(if (to) 1f else 0f, tween(200)) } }
            }
        }
        if (big) Box(Modifier.fillMaxSize().background(Color.Black))
        Box(Modifier.offset { IntOffset(0, top.roundToPx()) }.padding(horizontal = gap).fillMaxWidth().height(if (big) h else lerp(MINI, h, open)).then(if (open < 0.5f && !big) Modifier.shadow(10.dp, round) else Modifier).clip(round)
            .background(lerp(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.background, if (big) 1f else (open * 3).coerceAtMost(1f)))
            .then(if (open < 0.05f && !big) Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open player") { vm.full = true } else Modifier.clickable(remember { MutableInteractionSource() }, null) {})) {
            Column(Modifier.fillMaxSize()) {
                if (!big) Spacer(Modifier.height(status * open).fillMaxWidth().background(Color.Black))
                val vh = if (big) h else lerp(MINI, videoH, open); val vw = if (big) w else lerp(minOf(MINI * 16 / 9, w * 0.3f), w - gap * 2, (open * 4).coerceAtMost(1f))
                val mini = with(LocalDensity.current) { MINI.toPx() }
                Row(Modifier.then(dragging)) {
                    Box(Modifier.size(vw, vh).background(Color.Black).clipToBounds()) { Video(open > 0.95f || big, big, pip) }
                    if (vw < w - 100.dp) Limited { Row(Modifier.weight(1f).height(with(LocalDensity.current) { mini.toDp() }).alpha((1 - open * 4).coerceIn(0f, 1f)), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(item.title.ifBlank { vm.about?.meta?.title ?: "…" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(item.maker.ifBlank { vm.about?.meta?.author.orEmpty() }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        IconButton({ p.toggle() }) { Icon(if (p.wanted && !p.ended) Icons.Default.Pause else Icons.Default.PlayArrow, if (p.wanted) "Pause" else "Play") }
                        IconButton({ p.stop() }) { Icon(Icons.Default.Close, "Close player") }
                    } }
                }
                if (!big && open > 0.1f) Box(Modifier.weight(1f).alpha(((open - 0.3f) / 0.7f).coerceIn(0f, 1f)).padding(bottom = under)) { Glow(item.id, Modifier.fillMaxWidth().height(260.dp)); UnderVideo(item) }
            }
            if (open < 0.4f && !big) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.outlineVariant)) { Box(Modifier.fillMaxWidth(if (p.duration > 0) (p.position.toFloat() / p.duration).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(LocalAccent.current)) }
        }
    }
}

/** The height of the letters, as a part of the height of the video. */
const val CAPTION = 0.055f
@Composable private fun Video(controls: Boolean, big: Boolean, pip: Boolean) {
    val vm = LocalVm.current; val p = vm.playing; val problem by Now.problem.collectAsState(); val sound by Now.soundOnly.collectAsState()
    var fill by rememberSaveable { mutableStateOf(false) }
    AndroidView({ c -> (LayoutInflater.from(c).inflate(R.layout.player, null) as PlayerView).apply { subtitleView?.visibility = android.view.View.GONE } }, Modifier.fillMaxSize(), onRelease = { it.player = null }) { v ->
        if (v.player !== p.player) v.player = p.player
        v.resizeMode = if (fill && big && !pip) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        v.keepScreenOn = p.playing
    }
    if (pip) return
    if (sound || p.height == 0) p.item?.let { i -> Picture(i.picture ?: Pictures.sharp(i.id), Modifier.fillMaxSize(), Pictures.of(i.id)) }
    if (controls && p.words.isNotEmpty()) AndroidView({ SubtitleView(it).apply { setApplyEmbeddedFontSizes(false); setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, 0xBF080808.toInt(), 0, CaptionStyleCompat.EDGE_TYPE_NONE, 0, null)) } }, Modifier.fillMaxSize()) { it.setFractionalTextSize(CAPTION * Prefs.captionSize.value / 100); it.setCues(p.words) }
    if (problem != null) Column(Modifier.fillMaxSize().background(Color(0xE6000000)).padding(20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text(problem!!, color = Color.White, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (controls) { Spacer(Modifier.height(12.dp)); if (big) Text("Exit fullscreen", Modifier.clickable { wide.value = false }.padding(12.dp), Color.White, style = MaterialTheme.typography.labelLarge); Text("Try again", Modifier.clip(CircleShape).background(Color.White).clickable { p.retry() }.padding(18.dp, 8.dp), Color.Black, style = MaterialTheme.typography.labelLarge) }
    } else if (controls) {
        // In a very large app the buttons on the video would lie on each other, so they stop growing earlier.
        Limited { Controls(big, fill) { fill = it } }
    }
}
/** What lies in here grows with the size of the app, but only up to 110%. */
@Composable private fun Limited(content: @Composable () -> Unit) { val d = LocalDensity.current; val z = Prefs.zoomNow
    CompositionLocalProvider(LocalDensity provides if (z > 110) Density(d.density * 110 / z, d.fontScale) else d, content) }

/** Behind the three large buttons, so they stay readable on a white picture. */
private val Ground = Color(0x59000000)
@Composable private fun Knob(icon: ImageVector, name: String, size: Dp = 24.dp, on: Boolean = true, ground: Color = Color.Transparent, tap: () -> Unit) = Box(Modifier.size(size + 24.dp).clip(CircleShape).background(ground).clickable(on, onClick = tap), Alignment.Center) { Icon(icon, name, Modifier.size(size), if (on) Color.White else Color(0x66FFFFFF)) }

@Composable private fun Controls(big: Boolean, fill: Boolean, setFill: (Boolean) -> Unit) {
    val vm = LocalVm.current; val p = vm.playing; val c = LocalContext.current; val touch = LocalHapticFeedback.current
    var shown by remember { mutableStateOf(false) }; var poke by remember { mutableIntStateOf(0) }; var menu by remember { mutableStateOf(false) }; var locked by rememberSaveable { mutableStateOf(false) }
    var jump by remember { mutableIntStateOf(0) }; var jumpAt by remember { mutableLongStateOf(0) }; var hold by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<Pair<ImageVector, Float>?>(null) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(shown, poke, p.playing, drag) { if (shown && p.playing && drag == null) { delay(3200); shown = false } }
    LaunchedEffect(jump) { if (jump != 0) { delay(750); jump = 0 } }
    LaunchedEffect(big) { if (!big) locked = false }
    var more by remember { mutableStateOf(false) }; val up = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    fun more(on: Boolean) { more = on; if (on) shown = false; scope.launch { up.animateTo(if (on) 1f else 0f, tween(240)) } }
    LaunchedEffect(big, p.ended) { if (!big && more) more(false) }
    BackHandler(big && more) { more(false) }
    fun go(way: Int) { val s = Prefs.seekStep.value * way; p.seek(p.position + s * 1000L); jump = if (jump * way > 0) jump + s else s; jumpAt = System.currentTimeMillis(); touch.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    val audio = remember { c.getSystemService(AudioManager::class.java) }
    Box(Modifier.fillMaxSize().pointerInput(big, locked) {
        var lastTap = 0L; var lastX = 0f
        awaitEachGesture {
            val down = awaitFirstDown(); val x = down.position.x / size.width; var moved = 0f; var mode = 0; var zoom = 1f
            var level = 0f
            val long = viewConfiguration.longPressTimeoutMillis
            // 0 undecided, 1 volume or light, 2 hold for speed, 3 pinch, 4 someone else's, 5 leaves fullscreen, 6 more videos
            while (true) {
                val e = if (mode == 0) try { withTimeout((long - (SystemClock.uptimeMillis() - down.uptimeMillis)).coerceAtLeast(1)) { awaitPointerEvent() } } catch (_: PointerEventTimeoutCancellationException) { if (Prefs.hold.value && !locked && p.playing && abs(moved) < viewConfiguration.touchSlop) { mode = 2; hold = true; shown = false; touch.performHapticFeedback(HapticFeedbackType.LongPress); p.speed(Prefs.holdSpeed.value, false) } else mode = 4; continue } else awaitPointerEvent()
                val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                if (Prefs.pinch.value && e.changes.count { it.pressed } > 1 && big && !locked) { mode = 3; zoom *= e.calculateZoom(); e.changes.forEach { it.consume() } }
                val dy = ch.positionChange().y; moved += dy
                if (mode == 0 && (abs(moved) > viewConfiguration.touchSlop * 1.5f || abs(ch.position.x - down.position.x) > viewConfiguration.touchSlop * 2)) {
                    val sideways = abs(ch.position.x - down.position.x) > abs(moved)
                    if (big && !locked && !sideways && (if (x < 0.5f) Prefs.swipeLight.value else Prefs.swipeVolume.value) && down.position.y > 48.dp.toPx() && (x < 0.3f || x > 0.7f)) {
                        mode = 1; val win = (c as Activity).window
                        level = if (x > 0.5f) audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) else win.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                    } else if (big && !locked && !sideways && moved > 0 && Prefs.swipeFull.value) { mode = 5 } else if (big && !locked && !sideways && moved < 0 && Prefs.moreUp.value && down.position.y < size.height - 24.dp.toPx()) { mode = 6; shown = false } else mode = 4
                }
                if (mode == 1) { ch.consume(); level = (level - dy / size.height * 1.3f).coerceIn(0f, 1f)
                    if (x > 0.5f) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (level * audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0); note = Icons.AutoMirrored.Filled.VolumeUp to level }
                    else { val win = (c as Activity).window; win.attributes = win.attributes.apply { screenBrightness = level.coerceAtLeast(0.01f) }; note = Icons.Default.LightMode to level } }
                if (mode == 5) ch.consume()
                if (mode == 6) { ch.consume(); val to = (-moved / PANEL.toPx()).coerceIn(0f, 1f); scope.launch { up.snapTo(to) } }
                if (e.changes.none { it.pressed }) break
            }
            note = null
            when (mode) {
                2 -> { hold = false; p.speed(if (Prefs.rememberSpeed.value) Prefs.speed.value else heldFrom, false) }
                3 -> if (zoom > 1.12f) setFill(true) else if (zoom < 0.9f) setFill(false)
                5 -> if (moved > 70.dp.toPx()) wide.value = false
                6 -> more(-moved > 56.dp.toPx())
                0 -> { val now = down.uptimeMillis; val side = if (x < 0.36f) -1 else if (x > 0.64f) 1 else 0
                    if (Prefs.doubleTap.value && !locked && side != 0 && (now - lastTap < 320 && abs(lastX - down.position.x) < size.width / 3 || System.currentTimeMillis() - jumpAt < 700 && jump * side > 0)) { go(side); shown = false; lastTap = now } else { shown = !shown; poke++; lastTap = now }
                    lastX = down.position.x }
            }
        }
    }) {
        LaunchedEffect(p.speed, hold) { if (!hold) heldFrom = p.speed }
        AnimatedVisibility(shown || drag != null, enter = fadeIn(tween(120)), exit = fadeOut(tween(160))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), 0.32f to Color(0x59000000), 0.62f to Color(0x59000000), 1f to Color(0xCC000000)))) {
                val side = if (big) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).padding(horizontal = 12.dp) else Modifier
                if (locked) Box(side.fillMaxSize(), Alignment.TopEnd) { Row(Modifier.padding(16.dp).clip(CircleShape).background(Color(0xCC202020)).clickable { locked = false; poke++ }.padding(16.dp, 10.dp)) { Icon(Icons.Outlined.LockOpen, null, tint = Color.White); Text("  Unlock screen", color = Color.White) } }
                else if (drag == null) {
                    Row(side.fillMaxWidth().align(Alignment.TopCenter).padding(top = if (big) 10.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!big) Knob(Icons.Default.KeyboardArrowDown, "Close to mini player", 28.dp) { vm.full = false }
                        if (big) Column(Modifier.weight(1f).padding(8.dp)) { Text(p.item?.title.orEmpty().ifBlank { vm.about?.meta?.title.orEmpty() }, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(p.item?.maker.orEmpty(), color = Color(0xCCFFFFFF), style = MaterialTheme.typography.bodySmall, maxLines = 1) } else Spacer(Modifier.weight(1f))
                        val auto by Prefs.autoplay.flow.collectAsState(); val captions by Prefs.captions.flow.collectAsState()
                        Switch(auto, { Prefs.autoplay.set(it); poke++; vm.say(if (it) "Autoplay is on." else "Autoplay is off.") }, Modifier.semantics { contentDescription = "Autoplay" }.scaleDown(0.62f), colors = SwitchDefaults.colors(checkedTrackColor = Color.White, checkedThumbColor = Color(0xFF303030), uncheckedTrackColor = Color(0x66FFFFFF), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
                        if (p.captions.isNotEmpty()) Knob(if (captions) Icons.Default.ClosedCaption else Icons.Outlined.ClosedCaption, if (captions) "Captions off" else "Captions on") { poke++; if (captions) p.caption(null) else p.caption(p.goodCaption()) }
                        if (big && Prefs.screenLock.value) Knob(Icons.Outlined.Lock, "Lock screen", 22.dp) { locked = true; shown = false }
                        Knob(Icons.Outlined.Settings, "Video settings") { menu = true }
                    }
                    Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(if (big) 40.dp else 20.dp), Alignment.CenterVertically) {
                        Knob(Icons.Default.SkipPrevious, "Previous", 28.dp, ground = Ground) { p.back(); poke++ }
                        Box(Modifier.size(68.dp).background(Ground, CircleShape), Alignment.Center) { if (p.loading && p.wanted) CircularProgressIndicator(Modifier.size(46.dp), Color.White, 3.dp) else Knob(if (p.ended) Icons.Default.Replay else if (p.wanted) Icons.Default.Pause else Icons.Default.PlayArrow, if (p.ended) "Watch again" else if (p.wanted) "Pause" else "Play", 40.dp) { p.toggle(); poke++ } }
                        val following by Now.following.collectAsState()
                        Knob(Icons.Default.SkipNext, "Next", 28.dp, ground = Ground, on = p.index < p.queue.lastIndex || following != null) { if (p.index < p.queue.lastIndex) p.forward() else following?.second?.let { p.last(it); p.forward() }; poke++ }
                    }
                }
                if (!locked) Column(side.align(Alignment.BottomCenter).padding(bottom = if (big) 10.dp else 0.dp)) {
                    val at = drag?.let { (it * p.duration).toLong() } ?: p.position
                    if (drag != null && Prefs.previews.value) Preview(at)
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (p.live) Row(Modifier.clickable { p.goLive() }, verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(Red, CircleShape)); Text("  Live", color = Color.White, style = MaterialTheme.typography.labelLarge) }
                        else { Text(clock(at), color = Color.White, style = MaterialTheme.typography.labelLarge); Text(" / ${clock(p.duration)}", color = Color(0xB3FFFFFF), style = MaterialTheme.typography.labelLarge) }
                        val chapter = vm.about?.meta?.chapters?.lastOrNull { it.startTimeMs <= at }
                        Text(if (chapter != null) "  •  ${chapter.title}" else "", Modifier.weight(1f), Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (big && Prefs.moreUp.value) Knob(Icons.Outlined.VideoLibrary, "More videos", 22.dp) { more(true) }
                        Knob(if (big) Icons.Default.FullscreenExit else Icons.Default.Fullscreen, if (big) "Exit fullscreen" else "Fullscreen") { wide.value = !big }
                    }
                    SeekBar(drag, Modifier.padding(horizontal = if (big) 14.dp else 0.dp)) { v, done -> if (done) { v?.let { p.seek((it * p.duration).toLong()) }; drag = null; poke++ } else drag = v }
                }
            }
        }
        // Without the controls a thin line still shows how far the video is.
        if (!shown && drag == null && !big && p.duration > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(Color(0x55FFFFFF))) { Box(Modifier.fillMaxWidth((p.position.toFloat() / p.duration).coerceIn(0f, 1f)).fillMaxHeight().background(LocalAccent.current)) }
        if (!shown && p.loading && p.wanted) CircularProgressIndicator(Modifier.align(Alignment.Center).size(46.dp), Color.White, 3.dp)
        if (jump != 0) Column(Modifier.align(if (jump < 0) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.36f).background(Color(0x40FFFFFF), if (jump < 0) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50) else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)), Arrangement.Center, Alignment.CenterHorizontally) { Icon(if (jump < 0) Icons.Default.FastRewind else Icons.Default.FastForward, null, tint = Color.White); Text("${abs(jump)} seconds", color = Color.White, style = MaterialTheme.typography.labelLarge) }
        if (hold) Row(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).background(Color(0xB3000000), CircleShape).padding(14.dp, 7.dp), verticalAlignment = Alignment.CenterVertically) { Text("${speedName(Prefs.holdSpeed.value)} ", color = Color.White, style = MaterialTheme.typography.labelLarge); Icon(Icons.Default.FastForward, null, Modifier.size(18.dp), Color.White) }
        note?.let { (icon, v) -> Row(Modifier.align(Alignment.TopCenter).padding(top = 20.dp).background(Color(0xB3000000), CircleShape).padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, Modifier.size(22.dp), Color.White); Spacer(Modifier.width(12.dp)); Box(Modifier.size(120.dp, 4.dp).background(Color(0x55FFFFFF), CircleShape)) { Box(Modifier.fillMaxWidth(v).fillMaxHeight().background(Color.White, CircleShape)) } } }
        SkipOffer(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = if (shown) 76.dp else 26.dp))
        if (p.ended) UpNext(Modifier.align(Alignment.Center))
        if (big && up.value > 0f) MoreVideos(up.value) { more(false) }
    }
    if (menu) VideoMenu { menu = false }
}
private val PANEL = 230.dp
/** More videos over the running one in fullscreen. */
@Composable private fun BoxScope.MoreVideos(open: Float, close: () -> Unit) { val vm = LocalVm.current; val a = vm.about; val now = vm.playing.item?.id
    val all = remember(a?.related, now) { vm.visible(a?.related.orEmpty().flatMap { it.items }).filter { it.kind == Kind.VIDEO && !it.upcoming && it.id != now }.distinctBy { it.id }.take(30) }
    val quiet = remember { MutableInteractionSource() }; val shut by rememberUpdatedState(close)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2000000))), alpha = open).clickable(quiet, null, onClickLabel = "Close more videos", onClick = close))
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(PANEL).offset { IntOffset(0, ((1 - open) * PANEL.toPx()).roundToInt()) }.pointerInput(Unit) { var way = 0f; detectVerticalDragGestures({ way = 0f }, { if (way > 40.dp.toPx()) shut() }) { c, d -> c.consume(); way += d } }.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Text("More videos", Modifier.weight(1f), Color.White, style = MaterialTheme.typography.titleMedium); Knob(Icons.Default.KeyboardArrowDown, "Close more videos", 24.dp, tap = close) }
        if (all.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { if (a?.meta == null && a?.problem == null) CircularProgressIndicator(Modifier.size(28.dp), Color.White, 3.dp) else Text(a.problem ?: "YouTube has no suggestions for this video.", color = Color(0xCCFFFFFF)) }
        else androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(all.size, { all[it].id }) { n -> val i = all[n]
            Column(Modifier.width(204.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).clickable { close(); vm.play(i) }) { Thumb(i, Modifier.fillMaxWidth().aspectRatio(16f / 9), 12.dp)
                Text(i.title, Modifier.padding(top = 7.dp), Color.White, style = MaterialTheme.typography.titleSmall.copy(lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(i.maker, Modifier.padding(top = 1.dp), Color(0xB3FFFFFF), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
    }
}
private var heldFrom = 1f
fun Playing.goodCaption(): Playing.Caption? { val all = captions; val mine = Prefs.captionLanguage.value.ifBlank { java.util.Locale.getDefault().getDisplayLanguage(java.util.Locale.ENGLISH) }
    return all.firstOrNull { !it.translated && it.name.startsWith(mine, true) && "auto-generated" !in it.name } ?: all.firstOrNull { !it.translated && it.name.startsWith(mine, true) } ?: all.firstOrNull { it.name.equals(mine, true) } ?: all.firstOrNull { !it.translated } ?: all.firstOrNull() }
/** A switch is too big for the top row of the player. */
private fun Modifier.scaleDown(s: Float): Modifier = size(52.dp * s + 8.dp, 32.dp).wrapContentSize(unbounded = true).scale(s)

@Composable private fun UpNext(modifier: Modifier) { val vm = LocalVm.current; val p = vm.playing; val following by Now.following.collectAsState(); val auto by Prefs.autoplay.flow.collectAsState()
    val next = following?.takeIf { it.first == p.item?.id }?.second ?: return
    if (!auto || p.index < p.queue.lastIndex) return
    var left by remember(next.id) { mutableIntStateOf(5) }; LaunchedEffect(next.id) { while (left > 0) { delay(1000); left-- } }
    Column(modifier.padding(bottom = 6.dp).background(Color(0xD9000000), RoundedCornerShape(12.dp)).padding(14.dp).widthIn(max = 300.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("Up next in $left", color = Color(0xCCFFFFFF), style = MaterialTheme.typography.bodySmall); Text(next.title, Modifier.padding(vertical = 4.dp), Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextButton({ p.toggle(); p.pause() }) { Text("Cancel", color = Color.White) }; TextButton({ p.last(next); p.forward() }) { Text("Play now", color = Color.White) } } } }

@Composable private fun SkipOffer(modifier: Modifier) { val vm = LocalVm.current; val offer by Now.offer.collectAsState()
    LaunchedEffect(Unit) { Now.skipped.collect { s -> vm.say("Skipped: ${Skips.kinds[s.kind] ?: "marked part"}", "Go back") { Now.dismissed = "${s.from}"; vm.playing.seek(s.from) } } }
    offer?.let { s -> Row(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xE6202020)).clickable { vm.playing.seek(s.to) }.padding(14.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) { Text("Skip ${(Skips.kinds[s.kind] ?: "part").lowercase()}", color = Color.White, style = MaterialTheme.typography.labelLarge); Icon(Icons.Default.SkipNext, null, Modifier.padding(start = 6.dp).size(20.dp), Color.White) } } }

private fun skipColor(kind: String) = when (kind) { "sponsor" -> Color(0xFF00D400); "selfpromo" -> Color(0xFFFFFF00); "interaction" -> Color(0xFFCC00FF); "intro" -> Color(0xFF00FFFF); "outro" -> Color(0xFF3355FF); "preview" -> Color(0xFF008FD6); "music_offtopic" -> Color(0xFFFF9900); else -> Color(0xFF7300FF) }

@Composable private fun SeekBar(drag: Float?, modifier: Modifier, move: (Float?, Boolean) -> Unit) { val vm = LocalVm.current; val p = vm.playing; val skips by Now.skips.collectAsState(); val chapters = vm.about?.meta?.chapters.orEmpty(); val length = p.duration
    val fat = drag != null; val accent = LocalAccent.current
    Canvas(modifier.fillMaxWidth().height(22.dp).semantics { contentDescription = "Seek bar" }.pointerInput(length) { if (length <= 0) return@pointerInput
        awaitEachGesture { val d = awaitFirstDown(); d.consume(); var v = (d.position.x / size.width).coerceIn(0f, 1f); move(v, false)
            while (true) { val e = awaitPointerEvent(); val c = e.changes.firstOrNull { it.id == d.id } ?: break; c.consume(); v = (c.position.x / size.width).coerceIn(0f, 1f); if (!c.pressed) break; move(v, false) }
            move(v, true) } }) {
        val y = size.height - (if (fat) 6 else 4).dp.toPx(); val t = (if (fat) 5 else 3).dp.toPx(); val at = drag ?: if (length > 0) (p.position.toFloat() / length).coerceIn(0f, 1f) else if (p.live) 1f else 0f
        fun bar(from: Float, to: Float, c: Color) { if (to > from) drawRect(c, Offset(from * size.width, y - t / 2), Size((to - from) * size.width, t)) }
        bar(0f, 1f, Color(0x55FFFFFF)); if (length > 0) bar(at, (p.buffered.toFloat() / length).coerceIn(0f, 1f), Color(0x77FFFFFF)); bar(0f, at, accent)
        if (length > 0) { skips.forEach { s -> bar(s.from.toFloat() / length, (s.to.toFloat() / length).coerceAtMost(1f), skipColor(s.kind)) }
            chapters.drop(1).forEach { ch -> val x = ch.startTimeMs.toFloat() / length * size.width; drawRect(Color(0xCC000000), Offset(x - 1.dp.toPx(), y - t / 2), Size(2.dp.toPx(), t)) } }
        drawCircle(accent, (if (fat) 9 else 6).dp.toPx(), Offset(at * size.width, y))
    } }

/** The small picture over the seek bar. YouTube sends many of them in one image. */
@Composable private fun Preview(at: Long) { val vm = LocalVm.current; val c = LocalContext.current; val id = vm.playing.item?.id ?: return; val infos by Streams.infos.collectAsState()
    val board = remember(id, infos[id]) { runCatching { infos[id]?.createStoryboard() }.getOrNull() }; val s = board?.groupSize ?: return
    if (s.durationEachMS <= 0 || s.rowCount <= 0 || s.colCount <= 0) return
    val n = (at / s.durationEachMS).toInt(); val per = s.rowCount * s.colCount; val group = n / per; var sheet by remember(id) { mutableStateOf<Pair<Int, ImageBitmap>?>(null) }
    LaunchedEffect(id, group) { delay(60); val url = runCatching { board.getGroupUrl(group + s.startNum) }.getOrNull() ?: return@LaunchedEffect; (SingletonImageLoader.get(c).execute(ImageRequest.Builder(c).data(url).allowHardware(false).size(coil3.size.Size.ORIGINAL).build()) as? SuccessResult)?.let { sheet = group to it.image.toBitmap().asImageBitmap() } }
    val image = sheet?.takeIf { it.first == group }?.second
    Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), Alignment.Center) { Canvas(Modifier.semantics { contentDescription = "Preview" }.width(150.dp).aspectRatio((s.width.toFloat() / s.height).coerceIn(0.5f, 2.5f)).clip(RoundedCornerShape(6.dp)).background(Color(0xFF202020))) { if (image != null) { val tile = n % per; val x = tile % s.colCount * s.width; val y = tile / s.colCount * s.height; if (x + s.width <= image.width && y + s.height <= image.height) drawImage(image, IntOffset(x, y), IntSize(s.width, s.height), IntOffset.Zero, IntSize(size.width.toInt(), size.height.toInt())) } } } }

fun speedName(v: Float) = if (v == 1f) "Normal" else "${"%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')}×"

@Composable private fun VideoMenu(close: () -> Unit) { val vm = LocalVm.current; val p = vm.playing; var part by remember { mutableStateOf("") }; val sound by Now.soundOnly.collectAsState(); val sleep by Now.sleep.collectAsState()
    Sheet(close) { when (part) {
        "" -> {
            Choice(Icons.Outlined.Tune, "Quality", if (sound) "Sound only" else p.chosenQuality?.let { p.name(it) } ?: ("Auto" + if (p.height > 0) " (${p.height}p)" else "")) { part = "quality" }
            Choice(Icons.Outlined.SlowMotionVideo, "Playback speed", speedName(p.speed)) { part = "speed" }
            if (p.captions.isNotEmpty()) Choice(Icons.Outlined.ClosedCaption, "Captions", p.caption?.name ?: "Off") { part = "captions" }
            if (p.voices.size > 1) Choice(Icons.Outlined.RecordVoiceOver, "Audio track") { part = "voice" }
            Choice(Icons.Outlined.Repeat, "Loop video", if (p.loop) "On" else "Off") { p.loop(!p.loop); close() }
            if (Prefs.soundOnly.value) Choice(Icons.Outlined.Headphones, "Sound only", if (sound) "On" else "Off") { Now.soundOnly.value = !sound; close() }
            if (Prefs.sleepTimer.value) Choice(Icons.Outlined.Bedtime, "Sleep timer", when (sleep) { 0L -> "Off"; Now.END -> "End of video"; else -> "${((sleep - System.currentTimeMillis()) / 60_000 + 1)} min left" }) { part = "sleep" }
            if (Prefs.pip.value) Choice(Icons.Outlined.PictureInPicture, "Small window") { close(); (vm.pip)() }
        }
        "quality" -> { SheetTitle("Quality for this video"); Choice(null, "Auto", on = p.chosenQuality == null) { p.quality(null); close() }; p.qualities.forEach { q -> Choice(null, p.name(q), on = p.chosenQuality == q) { p.quality(q); close() } } }
        "speed" -> { val top = if (Prefs.fastSpeeds.value) 4f else 2f; val steps = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f).filter { it <= top }; SheetTitle("Playback speed"); var v by remember { mutableFloatStateOf(p.speed) }; Text(speedName(v), Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.titleLarge); Slider(v, { v = (it * 20).roundToInt() / 20f; p.speed(v) }, Modifier.padding(horizontal = 20.dp), valueRange = 0.25f..top); Chips(steps.map(::speedName), steps.indexOf(v)) { v = steps[it]; p.speed(v) } }
        "captions" -> { SheetTitle("Captions"); val all = p.captions; var more by remember { mutableStateOf(false) }; androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) { item { Choice(null, "Off", on = p.caption == null) { p.caption(null); close() } }; val l = all.filter { more || !it.translated }; items(l.size) { n -> Choice(null, l[n].name, on = p.caption?.name == l[n].name) { p.caption(l[n]); close() } }; if (!more && all.any { it.translated }) item { Choice(Icons.Outlined.Translate, "Translate to another language") { more = true } } } }
        "voice" -> { SheetTitle("Audio track"); p.voices.forEach { (n, t) -> Choice(null, n, on = t.first.isTrackSelected(t.second)) { p.voice(t); close() } } }
        "sleep" -> { SheetTitle("Sleep timer"); Choice(null, "Off", on = sleep == 0L) { Now.sleep.value = 0; close() }; listOf(10, 20, 30, 45, 60, 90).forEach { m -> Choice(null, "$m minutes", on = false) { Now.sleep.value = System.currentTimeMillis() + m * 60_000L; vm.say("Playback stops in $m minutes."); close() } }; Choice(null, "End of this video", on = sleep == Now.END) { Now.sleep.value = Now.END; vm.say("Playback stops at the end of this video."); close() } }
    } } }
