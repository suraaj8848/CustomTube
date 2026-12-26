package app.vidora.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vidora.*
import app.vidora.R
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions
import kotlinx.coroutines.delay

@Composable fun Bar(title: String, back: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) { val vm = LocalVm.current
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = if (back) 4.dp else 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) IconButton({ vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** The top bar makes room while the list goes down and comes back with the first move up. */
class Lid(private val height: Float) : NestedScrollConnection { var open by mutableFloatStateOf(1f)
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (source != NestedScrollSource.UserInput && available.y > 0) return Offset.Zero
        val was = open; open = (open + available.y / height).coerceIn(0f, 1f); return Offset(0f, (open - was) * height) } }
@Composable fun rememberLid(): Lid { val h = with(LocalDensity.current) { 52.dp.toPx() }; return remember(h) { Lid(h) } }
/** The bar slides away with the page. The page keeps its size and is only moved, so nothing has to be measured again while the finger moves. */
@Composable private fun Lid.Page(bar: @Composable () -> Unit, content: @Composable ColumnScope.() -> Unit) = androidx.compose.ui.layout.Layout({ Box { bar() }; Column(content = content) }, Modifier.clipToBounds().nestedScroll(this)) { parts, room ->
    val tall = 52.dp.roundToPx(); val top = parts[0].measure(room.copy(minHeight = tall, maxHeight = tall)); val page = parts[1].measure(room)
    layout(room.maxWidth, room.maxHeight) { page.placeWithLayer(0, tall) { translationY = (open - 1f) * tall }; top.placeWithLayer(0, 0) { translationY = (open - 1f) * tall; alpha = (open * 1.6f - 0.6f).coerceIn(0f, 1f) } } }

@Composable private fun MainBar(title: String?) { val vm = LocalVm.current
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (title == null) {
            Box(Modifier.size(30.dp, 22.dp).background(Red, RoundedCornerShape(6.dp)), Alignment.Center) { Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_play), null, Modifier.size(15.dp), androidx.compose.ui.graphics.Color.White) }
            Text("CustomTube", Modifier.weight(1f).padding(start = 6.dp), maxLines = 1, autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(11.sp, 21.sp, 1.sp), fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
        } else Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        val incognito by Prefs.incognito.flow.collectAsState()
        if (incognito) IconButton({ vm.go(Page.Settings("privacy")) }) { Icon(Icons.Outlined.VisibilityOff, "Incognito is on") }
        if (vm.signedIn) IconButton({ vm.go(Page.Notices) }) { Icon(Icons.Outlined.Notifications, "Notifications") }
        IconButton({ vm.go(Page.Search("")) }) { Icon(Icons.Outlined.Search, "Search") }
    }
}

@Composable fun HomePage() { val vm = LocalVm.current; val state = rememberSmoothList()
    val feed = remember(vm.accountGeneration) { vm.home }
    var pick by rememberSaveable { mutableIntStateOf(0) }
    val lid = rememberLid(); LaunchedEffect(vm.again) { if (vm.again > 0) { lid.open = 1f; state.animateScrollToItem(0) } }
    lid.Page({ MainBar(null) }) {
        if (!Prefs.homeFeed.value) { Empty("Recommendations are off. Search for something, or see what is new from your channels.", "Go to subscriptions", Icons.Outlined.Home) { vm.tab(Tab.SUBSCRIPTIONS) }; return@Page }
        // YouTube groups the feed itself. The chips jump to one of its groups.
        val groups = feed.shelves.filter { it.title.isNotBlank() && it.items.isNotEmpty() }.map { it.title }.distinct().take(12)
        if (groups.size > 1) Chips(listOf("All") + groups, pick.coerceAtMost(groups.size)) { pick = it }
        val name = groups.getOrNull(pick - 1)
        if (name == null) FeedList(feed, state = state, empty = "Nothing to show right now. Pull down to try again.")
        else { val s = feed.shelves.first { it.title == name }; FeedList(remember(name, feed) { vm.shelf("home", s) }) }
    }
}

@Composable fun SubscriptionsPage() { val vm = LocalVm.current; val state = rememberSmoothList()
    val lid = rememberLid(); LaunchedEffect(vm.again) { if (vm.again > 0) { lid.open = 1f; state.animateScrollToItem(0) } }
    lid.Page({ MainBar("Subscriptions") }) {
        if (!vm.signedIn) Empty("Sign in to see new videos from the channels you follow.", "Sign in", Icons.Outlined.Subscriptions) { vm.go(Page.SignIn) }
        else { val channels = remember(vm.accountGeneration) { vm.channels }; LaunchedEffect(channels) { channels.start() }
            FeedList(remember(vm.accountGeneration) { vm.subscriptions }, state = state, empty = "The channels you follow have no new videos.") {
                val faces = channels.shelves.flatMap { it.items }.filter { it.kind == Kind.CHANNEL }
                if (faces.isNotEmpty()) item("faces") { Row(verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(faces.take(40), { it.key }) { i -> Column(Modifier.width(64.dp).clickable { vm.tap(i) }, horizontalAlignment = Alignment.CenterHorizontally) { Face(i.picture, i.title, 54.dp); Text(i.title, Modifier.padding(top = 5.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
                    TextButton({ vm.go(Page.Channels) }) { Text("All", color = MaterialTheme.colorScheme.tertiary) }
                } }
            } }
    }
}

@Composable fun YouPage() { val vm = LocalVm.current
    val changes by Store.changed.collectAsState(); val local = remember(changes, vm.playing.item?.id) { Store.watched(20) }
    val lists = remember(vm.accountGeneration, vm.signedIn) { if (vm.signedIn) vm.playlists else null }; LaunchedEffect(lists) { lists?.start() }
    LazyColumn(Modifier.fillMaxSize()) {
        item { MainBar("You") }
        item { val c = MaterialTheme.colorScheme; val large = Prefs.zoomNow > 120; val round = if (large) 40.dp else 64.dp; Row(Modifier.padding(14.dp, 4.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceVariant.copy(alpha = c.surfaceVariant.alpha * 0.6f)).clickable { vm.go(if (vm.signedIn) Page.Settings("account") else Page.SignIn) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (vm.signedIn) Face(vm.accountPicture, vm.accountName ?: "", round) else Box(Modifier.size(round).background(c.secondaryContainer, CircleShape), Alignment.Center) { Icon(Icons.Outlined.PersonOutline, null, Modifier.size(32.dp), c.onSecondaryContainer) }
            Column(Modifier.weight(1f).padding(start = if (large) 12.dp else 16.dp)) { Text(if (vm.signedIn) vm.accountName ?: "Your account" else "Not signed in", style = MaterialTheme.typography.headlineMedium.copy(fontSize = if (large) 18.sp else 22.sp, lineHeight = if (large) 23.sp else 28.sp), maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis); Text(if (vm.signedIn) "Switch account or sign out" else "Sign in for your subscriptions, playlists and history", Modifier.padding(top = 2.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            Icon(Icons.Default.ChevronRight, null, tint = c.onSurfaceVariant)
        } }
        item { val hidden by Prefs.incognito.flow.collectAsState()
            Row(Modifier.padding(14.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile(if (hidden) "Turn off Incognito" else "Turn on Incognito", Icons.Outlined.VisibilityOff, hidden) { setIncognito(vm, !hidden) }
                Tile("Settings", Icons.Outlined.Settings, false) { vm.go(Page.Settings(null)) } } }
        item { Heading("History") { vm.go(Page.History) } }
        if (local.isEmpty()) item { Text("Videos you watch show up here.", Modifier.padding(14.dp, 4.dp, 14.dp, 14.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
        else item { MiniRow(local) }
        if (lists != null) {
            item { Heading("Playlists") { vm.go(Page.Playlists) } }
            item { val l = lists.shelves.flatMap { it.items }; if (l.isEmpty()) Text(if (lists.loading) "Loading…" else lists.problem ?: "You have no playlists yet.", Modifier.padding(14.dp, 4.dp, 14.dp, 14.dp), MaterialTheme.colorScheme.onSurfaceVariant) else MiniRow(l) }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant) }
        if (Prefs.downloads.value) item { Choice(Icons.Outlined.FileDownload, "Downloads") { vm.tab(Tab.DOWNLOADS) } }
        if (vm.signedIn) item { Choice(Icons.Outlined.Subscriptions, "Channels you follow") { vm.go(Page.Channels) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
@Composable private fun RowScope.Tile(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, tap: () -> Unit) { val c = MaterialTheme.colorScheme; val ink = if (on) c.onPrimary else c.onSurface
    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (on) c.primary else c.surfaceVariant).clickable(onClick = tap).padding(14.dp, 12.dp)) { Icon(icon, null, Modifier.size(22.dp), ink); Text(text, Modifier.padding(top = 8.dp), ink, style = MaterialTheme.typography.labelLarge, maxLines = 2, minLines = if (Prefs.zoomNow > 120) 2 else 1, overflow = TextOverflow.Ellipsis) } }
fun setIncognito(vm: Vm, on: Boolean) { Prefs.incognito.set(on); com.liskovsoft.youtubeapi.service.AccountWrites.setHistoryBlocked(on); vm.say(if (on) "Incognito is on. Nothing you watch is remembered." else "Incognito is off.") }
@Composable private fun Heading(text: String, all: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = all).padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) { Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp)); Text("View all", Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp, 6.dp), style = MaterialTheme.typography.labelMedium) }
@Composable private fun MiniRow(l: List<Item>) { val vm = LocalVm.current; val menu = LocalMenu.current
    LazyRow(contentPadding = PaddingValues(14.dp, 2.dp, 14.dp, 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(l.take(20), { it.key }) { i -> Column(Modifier.width(144.dp).clickable { vm.tap(i) }) { Thumb(i, Modifier.fillMaxWidth().aspectRatio(16f / 9), 8.dp); Text(i.title, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(i.maker, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) } } } }

@Composable fun HistoryPage() { val vm = LocalVm.current; var here by rememberSaveable { mutableStateOf(!vm.signedIn) }; var ask by remember { mutableStateOf(false) }
    val changes by Store.changed.collectAsState(); val local = remember(changes, here) { Store.watched() }
    Column {
        Bar("History") { IconButton({ ask = true }) { Icon(Icons.Outlined.DeleteOutline, "Clear history") } }
        if (vm.signedIn) Chips(listOf("Your account", "This phone"), if (here) 1 else 0) { here = it == 1 }
        if (here) { if (local.isEmpty()) Empty("Videos you watch on this phone show up here.") else LazyColumn { items(local, { it.key }) { i -> SmallCard(i, note = i.maker) } } }
        else FeedList(remember(vm.accountGeneration) { vm.history }, big = false, empty = "Your account has no history.")
    }
    if (ask) Ask(if (here) "Clear the history of this phone?" else "Clear the history of your YouTube account?", if (here) "Places where you stopped are forgotten too." else "This clears it everywhere, not just in this app.", "Clear", { ask = false }) { if (here) Store.forgetPlace(null) else Thread { runCatching { Yt.clearHistory() } }.start(); if (!here) vm.history.load(); vm.say("History cleared.") }
}
@Composable fun Ask(title: String, text: String?, yes: String, close: () -> Unit, run: () -> Unit) = AlertDialog(close, { TextButton({ close(); run() }) { Text(yes, color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = text?.let { { Text(it) } })
@Composable fun AskName(title: String, start: String, yes: String, close: () -> Unit, run: (String) -> Unit) { var t by remember { mutableStateOf(start) }; val f = remember { FocusRequester() }; LaunchedEffect(Unit) { f.requestFocus() }
    AlertDialog(close, { TextButton({ close(); run(t.trim()) }, enabled = t.isNotBlank()) { Text(yes, color = MaterialTheme.colorScheme.tertiary) } }, dismissButton = { TextButton(close) { Text("Cancel") } }, title = { Text(title, style = MaterialTheme.typography.titleLarge) }, text = { OutlinedTextField(t, { t = it.take(150) }, Modifier.focusRequester(f), singleLine = true) }) }

@Composable fun PlaylistsPage() { val vm = LocalVm.current; var new by remember { mutableStateOf(false) }
    Column { Bar("Playlists") { IconButton({ new = true }) { Icon(Icons.Default.Add, "New playlist") } }; FeedList(remember(vm.accountGeneration) { vm.playlists }, big = false, empty = "You have no playlists yet.") }
    if (new) AskName("New playlist", "", "Create", { new = false }) { vm.create(it, null) }
}
@Composable fun ChannelsPage() { val vm = LocalVm.current; Column { Bar("Channels you follow"); FeedList(remember(vm.accountGeneration) { vm.channels }, big = false, empty = "You don't follow any channels yet.") } }
@Composable fun NoticesPage() { val vm = LocalVm.current; Column { Bar("Notifications"); FeedList(remember(vm.accountGeneration) { vm.notices }, big = false, empty = "No notifications.") } }

@Composable fun PlaylistPage(i: Item) { val vm = LocalVm.current; val c = LocalContext.current; val feed = remember(i.id, vm.accountGeneration) { vm.playlist(i) }
    var menu by remember { mutableStateOf(false) }; var ask by remember { mutableStateOf<String?>(null) }; var pick by remember { mutableStateOf(false) }; var search by rememberSaveable { mutableStateOf<String?>(null) }
    // A playlist that was opened by a link gets its name from YouTube.
    val name = i.title.takeIf { it != "Playlist" } ?: feed.shelves.firstOrNull()?.title?.ifBlank { null } ?: i.title
    val all = feed.shelves.flatMap { it.items }.filter { it.kind == Kind.VIDEO }
    val mine = vm.signedIn && (i.id.removePrefix("VL").startsWith("PL")) && vm.playlists.shelves.any { s -> s.items.any { it.id == i.id } }
    Column {
        if (search == null) Bar(name) { if (Prefs.playlistTools.value) IconButton({ search = "" }) { Icon(Icons.Outlined.Search, "Search in this playlist") }; Box { IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Share") }, { menu = false; share(c, i.copy(id = i.id.removePrefix("VL")).link) }); if (Prefs.playlistTools.value) DropdownMenuItem({ Text("Play from the end") }, { menu = false; if (all.isNotEmpty()) all.reversed().let { vm.play(it[0], it) } }); DropdownMenuItem({ Text("Load the whole list") }, { menu = false; feed.next(); vm.say("Scroll down to load more.") }, enabled = feed.more); if (mine) { DropdownMenuItem({ Text("Rename") }, { menu = false; ask = "name" }); DropdownMenuItem({ Text("Delete playlist") }, { menu = false; ask = "delete" }) } } } }
        else SearchField(search!!, "Search in ${i.title}", { search = null }, { search = it }) {}
        val q = search.orEmpty().trim()
        if (q.isNotEmpty()) { val hits = all.filter { it.title.contains(q, true) || it.detail.contains(q, true) }; if (hits.isEmpty()) Empty(if (feed.more) "Not found in the part that is loaded so far." else "Not in this playlist.") else LazyColumn { items(hits, { it.key }) { v -> SmallCard(v, tap = { vm.play(v, all) }) } } }
        else FeedList(feed, big = false, among = true, empty = "This playlist is empty.") {
            item("head") { Column(Modifier.padding(12.dp)) {
                val face = i.picture ?: all.firstOrNull()?.let { it.picture ?: Pictures.sharp(it.id) }
                Picture(face, Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp)), all.firstOrNull()?.let { Pictures.of(it.id) })
                Text(name, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp)); if (i.detail.isNotBlank()) Text(i.detail.replace(" • ", " · "), Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Play all", Icons.Default.PlayArrow, true, Modifier.weight(1f)) { if (all.isNotEmpty()) vm.play(all[0], all) }
                    Pill("Shuffle", Icons.Default.Shuffle, false, Modifier.weight(1f)) { if (all.isNotEmpty()) { val mix = all.shuffled(); vm.play(mix[0], mix) } }
                    if (Prefs.downloads.value) Pill("", Icons.Outlined.FileDownload) { if (all.isNotEmpty()) pick = true }
                }
            } }
        }
    }
    if (pick) QualitySheet("Download ${all.size} videos", { pick = false }) { h -> Downloads.add(all, h); vm.say("Downloading ${all.size} videos.", "Show") { vm.tab(Tab.DOWNLOADS) } }
    if (ask == "name") AskName("Rename playlist", i.title, "Save", { ask = null }) { vm.rename(i, it) }
    if (ask == "delete") Ask("Delete “${i.title}”?", "It is deleted from your YouTube account. The videos themselves stay on YouTube.", "Delete", { ask = null }) { vm.delete(i) }
}

@Composable fun ChannelPage(p: Page.Channel) { val vm = LocalVm.current; val feed = remember(p.id, vm.accountGeneration) { vm.channel(p.id) }; LaunchedEffect(feed) { feed.start() }
    val faces by Pictures.channels.collectAsState(); LaunchedEffect(p.id) { Pictures.want(Item(Kind.CHANNEL, p.id, p.name, channelId = p.id)) }
    var pick by rememberSaveable(p.id) { mutableIntStateOf(0) }; var search by rememberSaveable(p.id) { mutableStateOf<String?>(null) }; var asked by rememberSaveable(p.id) { mutableStateOf("") }
    val named = feed.shelves.filter { it.items.isNotEmpty() && !(Prefs.hideShorts.value && it.items.all { i -> i.short }) }
    val names = named.mapIndexed { n, s -> s.title.ifBlank { if (n == 0) "Videos" else "More" } }.distinct()
    val head: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = { item("head") { Column {
        Row(Modifier.padding(14.dp, 8.dp, 14.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { Face(faces[p.id], p.name, 76.dp); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(p.name.ifBlank { feed.shelves.firstNotNullOfOrNull { s -> s.items.firstOrNull { it.kind == Kind.VIDEO }?.maker } ?: "Channel" }, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp)); Spacer(Modifier.height(10.dp)); FollowButton(p.id, p.name) } }
        if (names.size > 1) Chips(names, pick.coerceIn(0, names.lastIndex)) { pick = it }
    } } }
    Column {
        if (search == null) Bar(p.name) { IconButton({ search = "" }) { Icon(Icons.Outlined.Search, "Search in this channel") }; val c = LocalContext.current; IconButton({ share(c, "https://www.youtube.com/channel/${p.id}") }) { Icon(Icons.Outlined.Share, "Share") } }
        else SearchField(search!!, "Search in ${p.name}", { search = null; asked = "" }, { search = it }) { asked = it }
        if (asked.isNotBlank() && search != null) FeedList(remember(asked) { vm.inChannel(p.id, asked) }, big = false, empty = "Nothing found in this channel.")
        else if (names.size <= 1 || feed.empty) FeedList(feed, big = false, empty = "This channel shows nothing.", top = head)
        else { val at = pick.coerceIn(0, names.lastIndex); val s = named.first { (it.title.ifBlank { if (named.indexOf(it) == 0) "Videos" else "More" }) == names[at] }; FeedList(remember(names[at], feed) { vm.shelf(p.id, s) }, big = false, top = head) }
    }
}

@Composable fun FollowButton(id: String, name: String) { val vm = LocalVm.current
    // Only the page of a video says whether the user follows its channel, so the list of channels decides here.
    var on by remember(id, vm.accountGeneration) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(id, vm.channels.shelves) { if (vm.signedIn) { vm.channels.start(); if (vm.channels.shelves.isNotEmpty() && on == null) on = vm.channels.shelves.any { s -> s.items.any { it.id == id || it.channelId == id } } } else on = false }
    Pill(if (on == true) "Subscribed" else "Subscribe", on != true) { val now = on != true; vm.follow(id, name, now) { on = it } }
}

// --- Search ---

@Composable fun SearchField(text: String, hint: String, back: () -> Unit, change: (String) -> Unit, go: (String) -> Unit) { val keys = LocalSoftwareKeyboardController.current; val f = remember { FocusRequester() }
    var v by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (v.text != text) v = TextFieldValue(text, TextRange(text.length))
    LaunchedEffect(Unit) { if (text.isEmpty()) { f.requestFocus(); keys?.show() } }
    Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(back, Modifier.padding(start = 4.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Row(Modifier.weight(1f).height(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { if (text.isEmpty()) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(v, { v = it; if (it.text != text) change(it.text) }, Modifier.fillMaxWidth().focusRequester(f), singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keys?.hide(); if (text.isNotBlank()) go(text.trim()) })) }
            if (text.isNotEmpty()) IconButton({ change(""); f.requestFocus(); keys?.show() }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Clear", Modifier.size(20.dp)) }
        }
    }
}

private val dates = listOf("Any time" to 0, "Last hour" to SearchOptions.UPLOAD_DATE_LAST_HOUR, "Today" to SearchOptions.UPLOAD_DATE_TODAY, "This week" to SearchOptions.UPLOAD_DATE_THIS_WEEK, "This month" to SearchOptions.UPLOAD_DATE_THIS_MONTH, "This year" to SearchOptions.UPLOAD_DATE_THIS_YEAR)
private val lengths = listOf("Any length" to 0, "Under 4 minutes" to SearchOptions.DURATION_UNDER_4, "4 to 20 minutes" to SearchOptions.DURATION_BETWEEN_4_20, "Over 20 minutes" to SearchOptions.DURATION_OVER_20)
private val types = listOf("Everything" to 0, "Videos" to SearchOptions.TYPE_VIDEO, "Channels" to SearchOptions.TYPE_CHANNEL, "Playlists" to SearchOptions.TYPE_PLAYLIST)
private val orders = listOf("Best match" to 0, "Newest" to SearchOptions.SORT_BY_UPLOAD_DATE, "Most views" to SearchOptions.SORT_BY_VIEW_COUNT)

@Composable fun SearchPage(p: Page.Search) { val vm = LocalVm.current; val keys = LocalSoftwareKeyboardController.current
    var text by rememberSaveable(p.text) { mutableStateOf(p.text) }; var typing by rememberSaveable(p.text) { mutableStateOf(p.text.isEmpty()) }; var filter by remember { mutableStateOf(false) }
    var date by rememberSaveable { mutableIntStateOf(0) }; var length by rememberSaveable { mutableIntStateOf(0) }; var type by rememberSaveable { mutableIntStateOf(0) }; var order by rememberSaveable { mutableIntStateOf(0) }
    var ideas by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(text, typing) { if (typing) { if (text.isNotEmpty()) delay(180); ideas = runCatching { Yt.suggest(text) }.getOrDefault(emptyList()) } }
    fun go(t: String) { keys?.hide(); if (vm.link(t)) return; typing = false; text = t; if (t != p.text) { if (p.text.isEmpty()) vm.back(); vm.go(Page.Search(t)) } }
    BackHandler(typing && p.text.isNotEmpty() && !vm.full) { typing = false; text = p.text }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { SearchField(text, "Search videos", { if (typing && p.text.isNotEmpty()) { typing = false; text = p.text } else vm.back() }, { text = it; typing = true }, ::go) }; if (!typing) IconButton({ filter = true }) { Icon(Icons.Outlined.Tune, "Filters") } }
        if (typing) LazyColumn { items(ideas.distinct(), { it }) { s -> Row(Modifier.fillMaxWidth().clickable { go(s) }.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (text.isEmpty()) Icons.Outlined.History else Icons.Outlined.Search, null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurfaceVariant); Text(s, Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 13.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis); if (text.isEmpty()) IconButton({ Yt.forgetSearch(s); ideas = ideas - s }) { Icon(Icons.Default.Close, "Remove $s", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) } else IconButton({ text = s }) { Icon(Icons.Outlined.NorthWest, "Edit $s", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant) } } } }
        else { val o = dates[date].second or lengths[length].second or types[type].second or orders[order].second; FeedList(remember(p.text, o, vm.accountGeneration) { vm.search(p.text, o) }, empty = "Nothing found for “${p.text}”.") }
    }
    if (filter) Sheet({ filter = false }) { SheetTitle("Filters")
        @Composable fun part(l: List<Pair<String, Int>>, at: Int, set: (Int) -> Unit) = Chips(l.map { it.first }, at, tap = set)
        part(orders, order) { order = it }; part(types, type) { type = it }; part(dates, date) { date = it }; part(lengths, length) { length = it }
    }
}

// --- Downloads ---

@Composable fun DownloadsPage() { val vm = LocalVm.current; val changes by Store.changed.collectAsState(); val files = remember(changes) { Store.files() }; var open by remember { mutableStateOf<Saved?>(null) }; var all by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { Downloads.check() }
    Column {
        MainBar("Downloads")
        if (files.isEmpty()) Empty("Videos you download play here without internet.", icon = Icons.Outlined.FileDownload) else LazyColumn(Modifier.fillMaxSize()) {
            item { val left = files.count { it.state < 2 }; val c = MaterialTheme.colorScheme; val used = files.filter { it.state == Saved.DONE }.sumOf { it.total }; val free = remember(changes) { App.context.filesDir.usableSpace }
                Column(Modifier.padding(14.dp, 4.dp, 14.dp, 10.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceVariant.copy(alpha = c.surfaceVariant.alpha * 0.6f)).padding(start = 16.dp, top = 6.dp, end = 6.dp, bottom = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("${files.count { it.state == Saved.DONE }} saved, ${size(used)}" + if (left > 0) " · $left to go" else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); TextButton({ all = true }) { Text("Delete all", color = c.onSurfaceVariant) } }
                    Box(Modifier.padding(end = 10.dp, top = 2.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(c.outlineVariant)) { Box(Modifier.fillMaxWidth((used.toFloat() / (used + free).coerceAtLeast(1)).coerceIn(0.01f, 1f)).fillMaxHeight().clip(CircleShape).background(LocalAccent.current)) }
                    Text("${size(free)} free on the phone · " + if (Prefs.filesOut.value) "in the folder Movies/CustomTube" else "kept inside the app", Modifier.padding(top = 8.dp), c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                } }
            val done = files.filter { it.state == Saved.DONE }.map { it.item }
            items(files, { it.item.id }) { f ->
                val note = when (f.state) { Saved.DONE -> f.item.maker + "\n" + (if (f.sound) "Sound only" else "${f.height}p") + " · " + size(f.total); Saved.LOADING -> "Downloading ${f.percent}%" + if (f.total > 0) " of ${size(f.total)}" else ""; Saved.PAUSED -> "Paused at ${f.percent}%"; Saved.FAILED -> f.problem ?: "It did not work."; else -> "Waiting" + if (Prefs.downloadWifiOnly.value) " for Wi-Fi or its turn" else "" }
                Column { SmallCard(f.item, note = note, tap = { when (f.state) { Saved.DONE -> vm.play(f.item, done); Saved.PAUSED, Saved.FAILED -> Downloads.go(f.item.id); else -> Downloads.pause(f.item.id) } }, end = {
                    if (f.state != Saved.DONE) IconButton({ if (f.state == Saved.PAUSED || f.state == Saved.FAILED) Downloads.go(f.item.id) else Downloads.pause(f.item.id) }, Modifier.size(40.dp)) { Icon(if (f.state == Saved.PAUSED) Icons.Default.PlayArrow else if (f.state == Saved.FAILED) Icons.Default.Refresh else Icons.Default.Pause, if (f.state == Saved.PAUSED) "Go on" else if (f.state == Saved.FAILED) "Try again" else "Pause") }
                    IconButton({ open = f }, Modifier.size(40.dp)) { Icon(Icons.Default.MoreVert, "Options for ${f.item.title}", Modifier.size(20.dp)) } })
                    if (f.state == Saved.LOADING || f.state == Saved.PAUSED) LinearProgressIndicator({ f.percent / 100f }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(4.dp), color = LocalAccent.current, trackColor = MaterialTheme.colorScheme.surfaceVariant) }
            }
        }
    }
    open?.let { f -> val c = LocalContext.current; Sheet({ open = null }) { SheetTitle(f.item.title)
        if (f.state == Saved.DONE && Prefs.copyOut.value && Downloads.canGoOut && !Downloads.outside(f.path)) Choice(Icons.Outlined.FolderOpen, if (f.sound) "Copy to the phone's Music folder" else "Copy to the phone's Movies folder") { open = null; Downloads.share(f) { vm.say(it) } }
        Choice(Icons.Outlined.Share, "Share link") { open = null; share(c, f.item.link) }
        Choice(Icons.Outlined.DeleteOutline, if (f.state == Saved.DONE) "Delete download" else "Cancel download") { open = null; Downloads.remove(f.item.id) }
    } }
    if (all) Ask("Delete all downloads?", "This frees ${size(files.sumOf { it.done })}.", "Delete all", { all = false }) { Downloads.removeAll() }
}

@Composable fun QualitySheet(title: String, close: () -> Unit, pick: (Int) -> Unit) = Sheet(close) { SheetTitle(title); listOf(1080 to "Full HD", 720 to "HD", 480 to "Standard", 360 to "Saves space", 0 to "").forEach { (h, n) -> Choice(if (h == 0) Icons.Outlined.MusicNote else Icons.Outlined.Movie, if (h == 0) "Sound only" else "${h}p", n) { close(); Prefs.downloadQuality.set(h); pick(h) } } }
