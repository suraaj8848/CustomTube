package app.vidora.ui

import android.content.Intent
import android.view.TextureView
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vidora.*
import coil3.compose.AsyncImage

val LocalVm = staticCompositionLocalOf<Vm> { error("no Vm") }
/** Shows the menu of a list entry. */
val LocalMenu = staticCompositionLocalOf<(Item) -> Unit> { {} }
/** These stay open for the video they were opened for, even if the player goes on to the next one. */
val LocalSave = staticCompositionLocalOf<(Item) -> Unit> { {} }
val LocalLoad = staticCompositionLocalOf<(Item) -> Unit> { {} }

fun clock(ms: Long): String { val s = ms / 1000; val h = s / 3600; return if (h > 0) "%d:%02d:%02d".format(h, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }
fun size(bytes: Long) = when { bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9); bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"; else -> "${bytes / 1000} KB" }

@Composable fun Picture(url: String?, modifier: Modifier, spare: String? = null) {
    var broken by remember(url) { mutableStateOf(false) }
    AsyncImage(if (broken) spare else url, null, modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop, onError = { if (spare != null && spare != url) broken = true })
}

@Composable fun Face(url: String?, name: String, size: Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), Alignment.Center) {
    Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "", fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    if (!url.isNullOrEmpty()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

/** Holding a finger on the picture plays the video right there, without sound. A tap opens it, and holding the text shows the menu. */
@Composable private fun Modifier.peek(i: Item, tap: () -> Unit): Modifier {
    if (!Prefs.peekHold.value || i.kind != Kind.VIDEO || i.live || i.upcoming) return this
    val c = LocalContext.current; val vm = LocalVm.current; val touch = LocalHapticFeedback.current; val open by rememberUpdatedState(tap); val now by rememberUpdatedState(i)
    var down by remember { mutableStateOf(false) }; val small by animateFloatAsState(if (down) 0.97f else 1f, tween(140), label = "press")
    return graphicsLayer { scaleX = small; scaleY = small }.pointerInput(Unit) { detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }, onLongPress = { touch.performHapticFeedback(HapticFeedbackType.LongPress); Peek.start(c, now.key, now, true) { vm.say(it) } }) { open() } }
}
@Composable private fun BoxScope.PeekVideo(key: String) {
    DisposableEffect(key) { onDispose { Peek.leave(key) } }
    LaunchedEffect(key) { while (true) { Peek.time(); delay(300) } }
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { AndroidView({ TextureView(it).also(Peek::show) }, Modifier.aspectRatio(Peek.ratio, Peek.ratio < 16f / 9), onRelease = { Peek.hide(it) }) }
}

@Composable fun Thumb(i: Item, modifier: Modifier, corner: Dp, tap: (() -> Unit)? = null) = Box((if (tap == null) modifier else modifier.peek(i, tap)).clip(RoundedCornerShape(corner))) {
    val honest by Honest.of(i.id).collectAsState(); val playing by remember(i.key) { derivedStateOf { Peek.key == i.key } }
    if (playing && tap != null) PeekVideo(i.key)
    val seen = playing && tap != null && Peek.showing
    if (!seen) Picture(honest?.picture ?: i.picture ?: Pictures.sharp(i.id), Modifier.fillMaxSize(), if (i.kind == Kind.VIDEO) Pictures.of(i.id) else null)
    if (playing && tap != null) Box(Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp).background(Color(0x99000000), CircleShape), Alignment.Center) { if (seen) Icon(Icons.AutoMirrored.Filled.VolumeOff, "Plays without sound", Modifier.size(16.dp), Color.White) else CircularProgressIndicator(Modifier.size(16.dp), Color.White, 2.dp) }
    if (seen) { Text(clock((Peek.duration - Peek.position).coerceAtLeast(0)), Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp), Color.White, style = MaterialTheme.typography.labelMedium)
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxWidth(if (Peek.duration > 0) (Peek.position.toFloat() / Peek.duration).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(LocalAccent.current)) }
        return@Box }
    if (i.kind == Kind.PLAYLIST) Row(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null, Modifier.size(14.dp), Color.White); Text(" Playlist", color = Color.White, style = MaterialTheme.typography.labelMedium) }
    val badge = when { i.live -> "LIVE"; i.upcoming -> "Upcoming"; i.kind == Kind.PLAYLIST -> null; i.badge != null -> i.badge; i.durationMs > 0 -> clock(i.durationMs); else -> null }
    if (badge != null) Text(badge, Modifier.align(Alignment.BottomEnd).padding(6.dp).background(if (i.live) Color(0xFFCC0000) else Color(0xCC000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp), Color.White, style = MaterialTheme.typography.labelMedium)
    val watched = maxOf(i.watched, of(Store.percents, i.id) ?: 0)
    if (i.kind == Kind.VIDEO && watched > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x80AAAAAA))) { Box(Modifier.fillMaxWidth(watched / 100f).fillMaxHeight().background(LocalAccent.current)) }
}

@Composable private fun title(i: Item): String { val h by Honest.of(i.id).collectAsState(); return h?.title ?: i.title }

/** Gets the next cards and their pictures ready before they come into sight. */
@Composable internal fun rememberSmoothList() = rememberLazyListState(cacheWindow = remember { androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow(ahead = 700.dp, behind = 0.dp) })

/** One value out of a large map. The card is drawn again only if its own value changes, not whenever any picture arrives. */
@Composable internal fun <V> of(all: kotlinx.coroutines.flow.StateFlow<Map<String, V>>, key: String?): V? { val now by all.collectAsState(); val mine by remember(all, key) { derivedStateOf { key?.let { now[it] } } }; return mine }

/** The big card of the home feed. */
@Composable fun BigCard(i: Item, modifier: Modifier = Modifier) {
    val vm = LocalVm.current; val menu = LocalMenu.current
    val found = of(Pictures.owners, i.id); val owner = i.channelId?.takeIf { it.startsWith("UC") } ?: found; val face = of(Pictures.channels, owner)
    val style = LocalStyle.current; val faces = style != Style.QUIET
    LaunchedEffect(i.key) { if (faces) Pictures.want(i); Honest.want(i) }
    Column(modifier.fillMaxWidth().combinedClickable(onLongClick = { menu(i) }) { vm.tap(i) }.padding(bottom = 14.dp)) {
        Thumb(i, Modifier.padding(horizontal = style.inset).fillMaxWidth().aspectRatio(16f / 9), style.corner) { vm.tap(i) }
        Row(Modifier.padding(start = maxOf(12.dp, style.inset), top = 11.dp)) {
            if (faces) Face(face, i.maker, 38.dp, Modifier.clickable(enabled = owner != null) { vm.go(Page.Channel(owner!!, i.maker)) })
            Column(Modifier.weight(1f).padding(start = if (faces) 12.dp else 0.dp, end = 4.dp)) {
                Text(title(i), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(i.detail.ifBlank { i.channel }.replace(" • ", " · "), Modifier.padding(top = 3.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton({ menu(i) }, Modifier.size(40.dp).offset(y = (-8).dp)) { Icon(Icons.Default.MoreVert, "Options for ${i.title}", Modifier.size(20.dp)) }
        }
    }
}

/** The first video in the Cinema theme. */
@Composable private fun Poster(i: Item) { val vm = LocalVm.current; val menu = LocalMenu.current
    LaunchedEffect(i.key) { Honest.want(i) }
    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 18.dp).fillMaxWidth().aspectRatio(1.25f).clip(RoundedCornerShape(16.dp)).combinedClickable(onLongClick = { menu(i) }) { vm.tap(i) }) {
        // The title lies where the length usually is, so the length goes next to the channel.
        Thumb(if (i.live) i else i.copy(badge = null, durationMs = 0, upcoming = false), Modifier.fillMaxSize(), 0.dp) { vm.tap(i) }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))).padding(start = 16.dp, end = 60.dp, top = 56.dp, bottom = 16.dp)) {
            Column { Text(title(i), color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(listOfNotNull(if (i.live) null else if (i.upcoming) "Upcoming" else i.badge ?: i.durationMs.takeIf { it > 0 }?.let(::clock), i.detail.ifBlank { i.channel }.replace(" • ", " · ")).joinToString(" · "), Modifier.padding(top = 4.dp), Color(0xFFDDDDDD), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        IconButton({ menu(i) }, Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp).background(Color(0x99000000), CircleShape)) { Icon(Icons.Default.MoreVert, "Options for ${i.title}", Modifier.size(20.dp), Color.White) }
    }
}
/** Two videos next to each other in the Gallery theme. */
@Composable private fun Duo(two: List<Item>) { val vm = LocalVm.current; val menu = LocalMenu.current
    Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        two.forEach { i -> LaunchedEffect(i.key) { Honest.want(i) }
            Column(Modifier.weight(1f).combinedClickable(onLongClick = { menu(i) }) { vm.tap(i) }) { Thumb(i, Modifier.fillMaxWidth().aspectRatio(16f / 9), 12.dp) { vm.tap(i) }
                Row { Column(Modifier.weight(1f).padding(top = 8.dp)) { Text(title(i), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(i.maker, Modifier.padding(top = 2.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    IconButton({ menu(i) }, Modifier.size(30.dp).offset(x = 6.dp, y = 3.dp)) { Icon(Icons.Default.MoreVert, "Options for ${i.title}", Modifier.size(18.dp)) } } } }
        if (two.size == 1) Spacer(Modifier.weight(1f))
    }
}
/** Neighbouring videos in twos. Everything else keeps its own line. */
internal fun twos(l: List<Item>): List<List<Item>> { val out = mutableListOf<MutableList<Item>>(); for (i in l) { val last = out.lastOrNull(); if (i.kind == Kind.VIDEO && last?.size == 1 && last[0].kind == Kind.VIDEO) last += i else out += mutableListOf(i) }; return out }

/** The picture in a line. In a large app, or on a narrow phone, it leaves room for the title. */
@Composable private fun side(): Dp { val all = with(androidx.compose.ui.platform.LocalDensity.current) { LocalResources.current.displayMetrics.run { minOf(widthPixels, heightPixels) }.toDp() }; return minOf(160.dp, all * 0.42f) }

/** One line of a list: search inside a channel, history, playlists, downloads. */
@Composable fun SmallCard(i: Item, modifier: Modifier = Modifier, active: Boolean = false, note: String? = null, end: (@Composable () -> Unit)? = null, tap: (() -> Unit)? = null) {
    val vm = LocalVm.current; val menu = LocalMenu.current
    LaunchedEffect(i.key) { Honest.want(i) }
    Row(modifier.fillMaxWidth().background(if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent).combinedClickable(onLongClick = { menu(i) }) { if (tap != null) tap() else vm.tap(i) }.padding(start = 12.dp, top = 7.dp, bottom = 7.dp)) {
        if (i.kind == Kind.CHANNEL) Box(Modifier.width(side()), Alignment.Center) { Face(i.picture, i.title, 82.dp) } else Thumb(i, Modifier.width(side()).aspectRatio(16f / 9), 8.dp) { if (tap != null) tap() else vm.tap(i) }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 2.dp).align(if (i.kind == Kind.CHANNEL) Alignment.CenterVertically else Alignment.Top)) {
            Text(title(i), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(note ?: i.detail.ifBlank { i.channel }.replace(" • ", " · "), Modifier.padding(top = 3.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (end != null) end() else if (i.kind != Kind.CHANNEL) IconButton({ menu(i) }, Modifier.size(36.dp).offset(y = (-6).dp)) { Icon(Icons.Default.MoreVert, "Options for ${i.title}", Modifier.size(18.dp)) }
    }
}

@Composable private fun ShelfRow(s: Shelf) {
    val vm = LocalVm.current; val menu = LocalMenu.current
    Column(Modifier.padding(bottom = 14.dp)) {
        if (s.title.isNotBlank()) Text(s.title, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(s.items, key = { it.key }) { i ->
                Column(Modifier.width(if (i.kind == Kind.CHANNEL) 96.dp else 190.dp).combinedClickable(onLongClick = { menu(i) }) { vm.tap(i) }, horizontalAlignment = if (i.kind == Kind.CHANNEL) Alignment.CenterHorizontally else Alignment.Start) {
                    if (i.kind == Kind.CHANNEL) Face(i.picture, i.title, 80.dp) else Thumb(i, Modifier.fillMaxWidth().aspectRatio(16f / 9), 10.dp) { vm.tap(i) }
                    Text(i.title, Modifier.padding(top = 7.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = if (i.kind == Kind.CHANNEL) TextAlign.Center else null)
                    if (i.kind != Kind.CHANNEL) Text(i.detail.replace(" • ", " · "), Modifier.padding(top = 2.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Videos go below each other. Shelves of playlists and channels go sideways. */
fun LazyListScope.shelves(vm: Vm, list: List<Shelf>, big: Boolean, name: String, among: Boolean = false, style: Style = Style.CLASSIC) {
    var first = true
    list.forEachIndexed { n, s ->
        val seen = vm.visible(s.items)
        if (seen.isEmpty()) return@forEachIndexed
        if (seen.count { it.kind == Kind.VIDEO } * 2 < seen.size && list.size > 1) item("$name$n-row", "row") { ShelfRow(s.copy(items = seen)) }
        else {
            if (s.title.isNotBlank() && list.size > 1) item("$name$n-title", "title") { Text(s.title, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp)) }
            if (big && style == Style.GALLERY) items(twos(seen), { "$name$n-${it[0].key}" }, { if (it[0].kind == Kind.VIDEO) "pair" else "small" }) { t -> if (t[0].kind == Kind.VIDEO) Duo(t) else SmallCard(t[0]) }
            else if (big && style == Style.STUDIO) items(seen, { "$name$n-${it.key}" }, { "small" }) { SmallCard(it) }
            else if (big && style == Style.CINEMA && first && seen[0].kind == Kind.VIDEO) { first = false; item("$name$n-${seen[0].key}", "poster") { Poster(seen[0]) }; items(seen.drop(1), { "$name$n-${it.key}" }, { if (it.kind == Kind.VIDEO) "big" else "small" }) { i -> if (i.kind == Kind.VIDEO) BigCard(i) else SmallCard(i) } }
            else items(seen, { "$name$n-${it.key}" }, { if (big && it.kind == Kind.VIDEO) "big" else "small" }) { i -> if (big && i.kind == Kind.VIDEO) BigCard(i) else SmallCard(i, tap = if (among && i.kind == Kind.VIDEO) ({ vm.play(i, seen) }) else null) }
        }
    }
}

@Composable fun LazyListState.OnEnd(run: () -> Unit) {
    val near by remember { derivedStateOf { val l = layoutInfo; l.totalItemsCount > 0 && (l.visibleItemsInfo.lastOrNull()?.index ?: 0) >= l.totalItemsCount - 5 } }
    val count by remember { derivedStateOf { layoutInfo.totalItemsCount } }
    LaunchedEffect(near, count) { if (near) run() }
}

@Composable fun FeedList(feed: Feed, modifier: Modifier = Modifier, big: Boolean = true, among: Boolean = false, empty: String = "Nothing here yet.", state: LazyListState = rememberSmoothList(), top: (LazyListScope.() -> Unit)? = null) {
    val vm = LocalVm.current
    LaunchedEffect(feed) { feed.start() }
    // Rules about what to hide work at once.
    Prefs.hiddenChannels.flow.collectAsState().value; Prefs.hiddenWords.flow.collectAsState().value; Prefs.channelsOn.flow.collectAsState().value; Prefs.wordsOn.flow.collectAsState().value; Prefs.hideShorts.flow.collectAsState().value; Prefs.hideWatched.flow.collectAsState().value; Prefs.hideLive.flow.collectAsState().value; Prefs.hideUpcoming.flow.collectAsState().value
    val style = LocalStyle.current
    state.OnEnd { feed.next() }
    val auto = Prefs.peekAuto.value; val c = LocalContext.current
    // Where the list stops for a moment, the first video that is fully in sight starts without sound.
    if (big && auto != 0) LaunchedEffect(state, feed, auto) { snapshotFlow { state.isScrollInProgress || vm.full || vm.playing.wanted || feed.empty }.collectLatest { busy -> if (busy) return@collectLatest
        delay(1200); val l = state.layoutInfo
        val at = l.visibleItemsInfo.firstOrNull { (it.contentType == "big" || it.contentType == "poster") && it.offset >= l.viewportStartOffset - 8 && it.offset + it.size * 0.72f <= l.viewportEndOffset } ?: return@collectLatest
        if (Peek.wished && Peek.key != null) return@collectLatest
        val key = "${at.key}".substringAfter('-'); feed.shelves.firstNotNullOfOrNull { s -> s.items.firstOrNull { it.key == key } }?.let { Peek.start(c, it.key, it, false) } } }
    PullToRefreshBox(feed.loading && !feed.empty, { feed.load() }, modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state) {
            top?.invoke(this)
            shelves(vm, feed.shelves, big, "f", among, style)
            when {
                feed.loading && feed.empty -> items(if (big && style != Style.STUDIO) 4 else 8) { Ghost(big && style != Style.STUDIO) }
                feed.empty && feed.problem != null -> item { Trouble(feed.problem!!) { feed.load() } }
                feed.empty && !feed.loading -> item { Empty(empty) }
                feed.growing -> item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) } }
            }
        }
    }
}

@Composable private fun Ghost(big: Boolean) {
    // A soft light runs over the shapes while the page loads.
    val base = MaterialTheme.colorScheme.surfaceVariant; val run by rememberInfiniteTransition(label = "wait").animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "wait")
    val wide = LocalResources.current.displayMetrics.widthPixels; val light = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f).compositeOver(base)
    val c = androidx.compose.ui.graphics.Brush.linearGradient(listOf(base, light, base), androidx.compose.ui.geometry.Offset(run * wide - wide * 0.35f, 0f), androidx.compose.ui.geometry.Offset(run * wide + wide * 0.35f, wide * 0.2f)); val style = LocalStyle.current
    if (big) Column(Modifier.padding(bottom = 22.dp)) {
        Box(Modifier.padding(horizontal = style.inset).fillMaxWidth().aspectRatio(16f / 9).background(c, RoundedCornerShape(style.corner)))
        Row(Modifier.padding(12.dp)) { Box(Modifier.size(38.dp).background(c, CircleShape)); Column(Modifier.padding(start = 12.dp)) { Box(Modifier.fillMaxWidth(0.9f).height(16.dp).background(c, RoundedCornerShape(4.dp))); Spacer(Modifier.height(8.dp)); Box(Modifier.fillMaxWidth(0.55f).height(14.dp).background(c, RoundedCornerShape(4.dp))) } }
    } else Row(Modifier.padding(12.dp, 7.dp)) { Box(Modifier.width(side()).aspectRatio(16f / 9).background(c, RoundedCornerShape(8.dp))); Column(Modifier.padding(start = 12.dp)) { Box(Modifier.fillMaxWidth(0.95f).height(14.dp).background(c, RoundedCornerShape(4.dp))); Spacer(Modifier.height(8.dp)); Box(Modifier.fillMaxWidth(0.6f).height(12.dp).background(c, RoundedCornerShape(4.dp))) } }
}
/** A picture in a soft circle, a line of text and one thing to do. */
@Composable private fun Note(icon: ImageVector, text: String, more: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().padding(36.dp, 64.dp), horizontalAlignment = Alignment.CenterHorizontally) { val c = MaterialTheme.colorScheme
    Box(Modifier.size(104.dp).background(c.surfaceVariant.copy(alpha = c.surfaceVariant.alpha * 0.55f), CircleShape), Alignment.Center) { Box(Modifier.size(72.dp).background(c.surfaceVariant, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(32.dp), c.onSurface) } }
    Text(text, Modifier.padding(top = 22.dp, bottom = 20.dp).widthIn(max = 300.dp), c.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge); more() }
@Composable fun Trouble(text: String, again: () -> Unit) = Note(if (text.startsWith("No internet")) Icons.Outlined.CloudOff else Icons.Outlined.ErrorOutline, text) { Pill("Try again", true, again)
    // Downloads still play.
    if (text.startsWith("No internet") && Prefs.downloads.value) { val vm = LocalVm.current; Spacer(Modifier.height(10.dp)); Pill("Go to downloads", false) { vm.tab(Tab.DOWNLOADS) } }
}
@Composable fun Empty(text: String, button: String? = null, icon: ImageVector = Icons.Outlined.VideoLibrary, run: () -> Unit = {}) = Note(icon, text) { if (button != null) Pill(button, true, run) }

@Composable fun Pill(text: String, strong: Boolean, tap: () -> Unit) = Pill(text, null, strong, Modifier, tap)
@Composable fun Pill(text: String, icon: ImageVector?, strong: Boolean = false, modifier: Modifier = Modifier, tap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (strong) c.primary else c.surfaceVariant).clickable(onClick = tap).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), if (strong) c.onPrimary else c.onSurface)
        if (icon != null && text.isNotEmpty()) Spacer(Modifier.width(7.dp))
        Text(text, color = if (strong) c.onPrimary else c.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
@Composable fun Chip(text: String, on: Boolean, tap: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) c.primary else c.surfaceVariant).clickable(onClick = tap).padding(horizontal = 12.dp, vertical = 7.dp), if (on) c.onPrimary else c.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}
@Composable fun Chips(names: List<String>, chosen: Int, modifier: Modifier = Modifier, tap: (Int) -> Unit) = Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { names.forEachIndexed { n, s -> Chip(s, n == chosen) { tap(n) } } }

// --- Sheets ---

@Composable fun Sheet(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 0.dp, bottomEnd = 0.dp), dragHandle = { Box(Modifier.padding(vertical = 9.dp).size(40.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) }) { Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).verticalScroll(rememberScrollState()).padding(bottom = 12.dp), content = content) }
@Composable fun Choice(icon: ImageVector?, text: String, note: String? = null, on: Boolean? = null, tap: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = tap).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, null, Modifier.size(24.dp)); Spacer(Modifier.width(18.dp)) }
    if (on != null) Box(Modifier.width(36.dp)) { if (on) Icon(Icons.Default.Check, "Chosen", Modifier.size(22.dp)) }
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
@Composable fun SheetTitle(text: String) = Text(text, Modifier.padding(18.dp, 4.dp, 18.dp, 8.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)

fun share(c: android.content.Context, link: String) = c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link), null))
fun copy(c: android.content.Context, text: String) = c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("link", text))

/** The three-dot menu of any list entry. */
@Composable fun ItemMenu(i: Item, close: () -> Unit, save: (Item) -> Unit, download: (Item) -> Unit) {
    val vm = LocalVm.current; val c = LocalContext.current
    fun done(run: () -> Unit) = { close(); run() }
    Sheet(close) {
        if (i.kind == Kind.VIDEO) {
            Choice(Icons.AutoMirrored.Outlined.PlaylistPlay, "Play next in queue", tap = done { if (vm.playing.item == null) vm.play(i) else { vm.playing.next(i); vm.say("Plays next.") } })
            Choice(Icons.AutoMirrored.Outlined.PlaylistAdd, "Add to the end of the queue", tap = done { if (vm.playing.item == null) vm.play(i) else { vm.playing.last(i); vm.say("Added to the queue.") } })
            Choice(Icons.Outlined.WatchLater, "Save to Watch later", tap = done { vm.watchLater(i) })
            Choice(Icons.Outlined.BookmarkBorder, "Save to playlist", tap = done { save(i) })
            if (Prefs.downloads.value) Choice(Icons.Outlined.FileDownload, "Download", tap = done { download(i) })
        }
        Choice(Icons.Outlined.Share, "Share", tap = done { share(c, i.link) })
        Choice(Icons.Outlined.Link, "Copy link", tap = done { copy(c, i.link); vm.say("Link copied.") })
        if (i.kind == Kind.VIDEO) {
            if (Prefs.markWatched.value && (Prefs.localHistory.value || vm.signedIn)) Choice(Icons.Outlined.DoneAll, "Mark as watched", tap = done { vm.markWatched(i) })
            Choice(Icons.Outlined.NotInterested, "Not interested", tap = done { vm.notInterested(i) })
            if (Prefs.channelsOn.value && i.maker.isNotBlank()) Choice(Icons.Outlined.VisibilityOff, "Hide ${i.maker}", tap = done { vm.hideChannel(i) })
        }
    }
}
