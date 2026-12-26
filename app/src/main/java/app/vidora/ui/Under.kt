package app.vidora.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vidora.*
import com.liskovsoft.mediaserviceinterfaces.data.ChatItem
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem
import kotlinx.coroutines.launch

/** What is below the video: title, channel, buttons, comments and more videos. */
@Composable fun UnderVideo(item: Item) {
    val vm = LocalVm.current; val a = vm.about?.takeIf { it.id == item.id } ?: return Box(Modifier.fillMaxSize()); val c = LocalContext.current; val p = vm.playing
    var panel by rememberSaveable(item.id) { mutableStateOf("") }; val save = LocalSave.current; val load = LocalLoad.current
    BackHandler(panel.isNotEmpty() && vm.full) { panel = "" }
    val m = a.meta; val faces by Pictures.channels.collectAsState(); val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize()) {
        val list = rememberLazyListState()
        LaunchedEffect(item.id) { list.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), list) {
            item("title") { Column(Modifier.fillMaxWidth().clickable { panel = "about" }.padding(12.dp, 12.dp, 12.dp, 8.dp)) {
                val better by Honest.of(item.id).collectAsState()
                Text(better?.title ?: item.title.ifBlank { m?.title ?: "…" }, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp, lineHeight = 24.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 5.dp)) { Text(listOfNotNull(m?.viewCount?.takeIf { it.isNotBlank() }, (m?.relativePublishedDate ?: m?.publishedDate)?.takeIf { it.isNotBlank() }).joinToString("  "), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall); Text("  …more", style = MaterialTheme.typography.labelMedium) }
            } }
            item("channel") { Row(Modifier.fillMaxWidth().clickable(m?.channelId != null) { vm.go(Page.Channel(m!!.channelId, m.author.orEmpty())) }.padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(m?.authorImageUrl ?: item.channelId?.let { faces[it] }, m?.author ?: item.maker, 38.dp)
                Text(m?.author ?: item.maker, Modifier.weight(1f, false).padding(start = 12.dp), style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m?.subscriberCount.orEmpty().substringBefore(" "), Modifier.padding(horizontal = 8.dp), scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall); Spacer(Modifier.weight(0.01f))
                if (m?.channelId != null) Pill(if (a.subscribed) "Subscribed" else "Subscribe", !a.subscribed) { vm.subscribe(a) }
            } }
            item("buttons") { Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val votes by Prefs.dislikes.flow.collectAsState()
                Row(Modifier.height(36.dp).clip(CircleShape).background(scheme.surfaceVariant), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.fillMaxHeight().clickable { vm.like(a, 1) }.padding(start = 14.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (a.liked == 1) Icons.Default.ThumbUp else Icons.Outlined.ThumbUp, if (a.liked == 1) "Remove like" else "Like", Modifier.size(19.dp)); Text(" " + (a.likes ?: ""), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge) }
                    Box(Modifier.size(1.dp, 22.dp).background(scheme.outline))
                    Row(Modifier.fillMaxHeight().clickable { vm.like(a, 2) }.padding(start = 12.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (a.liked == 2) Icons.Default.ThumbDown else Icons.Outlined.ThumbDown, if (a.liked == 2) "Remove dislike" else "Dislike", Modifier.size(19.dp)); if (votes && a.dislikes != null) Text(" ${a.dislikes}", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge) }
                }
                Pill("Share", Icons.Outlined.Share) { share(c, item.link) }
                val changes by Store.changed.collectAsState(); val saved = remember(changes, item.id) { Store.file(item.id) }; val loads by Prefs.downloads.flow.collectAsState()
                if (loads && !p.live) Pill(when (saved?.state) { null -> "Download"; Saved.DONE -> "Downloaded"; Saved.FAILED -> "Try again"; Saved.PAUSED -> "Paused"; else -> "${saved.percent}%" }, if (saved?.state == Saved.DONE) Icons.Default.DownloadDone else Icons.Outlined.FileDownload) { if (saved == null || saved.state == Saved.FAILED) load(item.copy(title = item.title.ifBlank { m?.title.orEmpty() }, channel = m?.author ?: item.channel, durationMs = p.duration)) else { vm.full = false; vm.tab(Tab.DOWNLOADS) } }
                Pill("Save", Icons.Outlined.BookmarkBorder) { save(item) }
                val sound by Now.soundOnly.collectAsState(); val soundOn by Prefs.soundOnly.flow.collectAsState(); if (soundOn) Pill("Sound only", if (sound) Icons.Default.Headphones else Icons.Outlined.Headphones, sound) { Now.soundOnly.value = !sound }
                if (Prefs.timeLinks.value && p.position > 5000 && !p.live) Pill("Copy link at ${clock(p.position)}", Icons.Outlined.Link) { copy(c, item.link + "?t=${p.position / 1000}"); vm.say("Link copied.") }
            } }
            if (p.queue.size > 1) item("queue") { Row(Modifier.fillMaxWidth().padding(12.dp, 4.dp).clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant).clickable { panel = "queue" }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.AutoMirrored.Outlined.PlaylistPlay, null); Column(Modifier.weight(1f).padding(start = 12.dp)) { Text("Next: ${p.queue.getOrNull(p.index + 1)?.title ?: "end of the queue"}", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Queue · ${p.index + 1}/${p.queue.size}", color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }; Icon(Icons.Default.ExpandLess, null) } }
            if (m?.liveChatKey != null) item("chat") { Box(Modifier.padding(12.dp, 4.dp)) { Pill("Live chat", Icons.Outlined.Forum) { panel = "chat" } } }
            if (m?.commentsKey != null) item("comments") { Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp).clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant).clickable { panel = "comments" }.padding(12.dp)) {
                Row { Text("Comments ", style = MaterialTheme.typography.titleSmall); Text(m.commentsCount.orEmpty(), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
                a.comments.firstOrNull()?.let { Row(Modifier.padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) { Face(it.authorPhoto, it.authorName.orEmpty(), 24.dp); Text(it.message.orEmpty(), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) } }
            } }
            if (a.problem != null) item { Trouble(a.problem!!) { vm.reopen() } }
            if (a.meta == null && a.problem == null) item { Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) } }
            // The first shelf may be the playlist itself, which the queue already shows.
            shelves(vm, a.related.map { s -> Shelf("", s.items.filter { it.id != item.id }) }.let { l -> listOf(Shelf("", l.flatMap { it.items }.distinctBy { it.key })) }, true, "r")
            item { Spacer(Modifier.height(24.dp)) }
        }
        AnimatedVisibility(panel.isNotEmpty(), enter = slideInVertically(tween(220)) { it }, exit = slideOutVertically(tween(180)) { it }) { var last by remember { mutableStateOf(panel) }; if (panel.isNotEmpty()) last = panel
            Column(Modifier.fillMaxSize().background(scheme.background).clickable(false) {}) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text(when (last) { "about" -> "Description"; "comments" -> "Comments"; "queue" -> "Queue"; else -> "Live chat" }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp)); IconButton({ panel = "" }) { Icon(Icons.Default.Close, "Close") } }
                HorizontalDivider(color = scheme.outlineVariant)
                when (last) { "about" -> Description(a, item); "comments" -> Comments(a); "queue" -> Queue(); "chat" -> Chat(a) }
            }
        }
    }
}

/** Makes addresses and times in a text work. */
@Composable fun rich(text: String): AnnotatedString { val vm = LocalVm.current; val c = LocalContext.current; val blue = TextLinkStyles(SpanStyle(MaterialTheme.colorScheme.tertiary))
    return remember(text, blue) { buildAnnotatedString { var at = 0
        for (m in Regex("https?://[^\\s<>\"]+|(?<![\\d:.])(?:\\d{1,2}:)?\\d{1,2}:\\d{2}(?![\\d:])|(?<=^|\\s)#[\\p{L}\\p{N}_]+").findAll(text)) { append(text.substring(at, m.range.first)); at = m.range.last + 1; val s = m.value
            withLink(LinkAnnotation.Clickable(s, blue) { when { s.startsWith("http") -> if (!vm.link(s)) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(plainLink(s)))) }; s.startsWith("#") -> vm.go(Page.Search(s)); else -> vm.playing.seek(s.split(':').fold(0L) { t, x -> t * 60 + x.toLong() } * 1000) } }) { append(if (s.length > 48) s.take(45) + "…" else s) } }
        append(text.substring(at)) } } }
/** Without the detour over YouTube, which only counts the click. */
fun plainLink(s: String): String = if (!Prefs.plainLinks.value) s else Uri.parse(s).let { u -> if (u.host?.endsWith("youtube.com") == true && u.path == "/redirect") u.getQueryParameter("q") ?: s else s }

@Composable private fun Description(a: About, item: Item) { val m = a.meta; val vm = LocalVm.current
    Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
        SelectionContainer { Text(m?.title ?: item.title, style = MaterialTheme.typography.titleLarge) }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), Arrangement.SpaceEvenly) { @Composable fun fact(v: String?, n: String) { if (!v.isNullOrBlank()) Column(horizontalAlignment = Alignment.CenterHorizontally) { Text(v, style = MaterialTheme.typography.titleMedium); Text(n, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) } }
            fact(a.likes, "Likes"); fact(a.dislikes, "Dislikes"); fact(m?.viewCount?.substringBefore(" "), "Views"); fact(m?.publishedDate?.removePrefix("Published on ")?.removePrefix("Premiered "), "Published") }
        val chapters = m?.chapters.orEmpty()
        if (chapters.isNotEmpty()) { Text("Chapters", Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.titleMedium); val now = chapters.lastOrNull { it.startTimeMs <= vm.playing.position }
            chapters.forEach { ch -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (ch === now) MaterialTheme.colorScheme.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent).clickable { vm.playing.seek(ch.startTimeMs) }.padding(10.dp)) { Text(clock(ch.startTimeMs), Modifier.width(64.dp), MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge); Text(ch.title.orEmpty(), style = MaterialTheme.typography.bodyMedium) } }; Spacer(Modifier.height(14.dp)) }
        val text = m?.description?.takeIf { it.isNotBlank() } ?: Streams.infos.collectAsState().value[a.id]?.description.orEmpty()
        SelectionContainer { Text(rich(text.ifBlank { "This video has no description." }), Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(12.dp), style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(30.dp))
    } }

@Composable private fun Comments(a: About) { val vm = LocalVm.current; val state = rememberLazyListState(); var newest by rememberSaveable(a.id) { mutableStateOf(false) }; var write by remember { mutableStateOf("") }
    state.OnEnd { vm.moreComments() }
    Column { LazyColumn(Modifier.weight(1f), state) {
        if (a.meta?.newestCommentsKey != null) item { Chips(listOf("Top", "Newest"), if (newest) 1 else 0) { newest = it == 1; vm.sortComments(newest) } }
        itemsIndexed(a.comments, { n, x -> x.id ?: n }) { _, x -> CommentView(x) }
        if (a.commentsLoading) item { Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp) } }
        else if (a.comments.isEmpty()) item { Empty(a.commentsProblem ?: "No comments yet.") }
    }
        if (vm.signedIn) Row(Modifier.fillMaxWidth().imePadding().padding(12.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) { OutlinedTextField(write, { write = it }, Modifier.weight(1f), placeholder = { Text("Add a comment") }, maxLines = 4, shape = RoundedCornerShape(20.dp)); IconButton({ vm.comment(write.trim()); write = "" }, enabled = write.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") } }
    } }

@Composable private fun CommentView(x: CommentItem, inner: Boolean = false) { val vm = LocalVm.current; val scope = rememberCoroutineScope(); var long by remember { mutableStateOf(false) }; var replies by remember { mutableStateOf<List<CommentItem>?>(null) }; var loading by remember { mutableStateOf(false) }; var liked by remember { mutableStateOf(x.isLiked) }
    Row(Modifier.fillMaxWidth().padding(start = if (inner) 52.dp else 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp)) { Face(x.authorPhoto, x.authorName.orEmpty().removePrefix("@"), if (inner) 24.dp else 30.dp)
        Column(Modifier.padding(start = 12.dp)) {
            if (x.pinnedLabel != null) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Outlined.PushPin, null, Modifier.size(13.dp), MaterialTheme.colorScheme.onSurfaceVariant); Text(" ${x.pinnedLabel}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            Text(listOfNotNull(x.authorName, x.publishedDate).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            var cut by remember { mutableStateOf(false) }
            Text(rich(x.message.orEmpty()), Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyMedium, maxLines = if (long) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, onTextLayout = { if (it.hasVisualOverflow) cut = true })
            if (cut) Text(if (long) "Show less" else "Read more", Modifier.clickable { long = !long }.padding(vertical = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Row(Modifier.clip(CircleShape).clickable(x.nestedCommentsKey != null || x.id != null) { x.id?.let { liked = !liked; vm.likeComment(it) } }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (liked) Icons.Default.ThumbUp else Icons.Outlined.ThumbUp, "Like comment", Modifier.size(15.dp), MaterialTheme.colorScheme.onSurfaceVariant); Text("  ${x.likeCount.orEmpty()}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                val key = x.nestedCommentsKey
                if (!inner && key != null && x.replyCount != null) TextButton({ if (replies != null) replies = null else { loading = true; scope.launch { replies = runCatching { Yt.comments(key)?.comments.orEmpty().filter { it.id != x.id } }.getOrElse { vm.say(it.message ?: "No answer."); null }; loading = false } } }, contentPadding = PaddingValues(12.dp, 0.dp), modifier = Modifier.height(30.dp)) { Text(if (loading) "Loading…" else if (replies != null) "Hide replies" else x.replyCount!!.let { if (it.any(Char::isLetter)) it else if (it == "1") "1 reply" else "$it replies" }, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelLarge) } }
        } }
    replies?.forEach { CommentView(it, true) }
}

@Composable private fun Queue() { val vm = LocalVm.current; val p = vm.playing; val state = rememberLazyListState((p.index - 1).coerceAtLeast(0))
    Column { Row(Modifier.padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pill("Shuffle", Icons.Default.Shuffle, p.shuffle) { p.shuffle(!p.shuffle) }; Pill("Loop video", Icons.Default.RepeatOne, p.loop) { p.loop(!p.loop) } }
        LazyColumn(state = state) { itemsIndexed(p.queue) { n, i -> SmallCard(i, active = n == p.index, note = i.maker, tap = { p.jump(n) }, end = { if (n > 0) IconButton({ p.move(n, n - 1) }, Modifier.size(34.dp)) { Icon(Icons.Default.KeyboardArrowUp, "Move up", Modifier.size(20.dp)) }; IconButton({ p.remove(n) }, Modifier.size(34.dp)) { Icon(Icons.Default.Close, "Remove", Modifier.size(18.dp)) } }) } } } }

@Composable private fun Chat(a: About) { val key = a.meta?.liveChatKey ?: return; val lines = remember { mutableStateListOf<ChatItem>() }; var problem by remember { mutableStateOf<String?>(null) }; val state = rememberLazyListState()
    LaunchedEffect(key) { try { Yt.chat(key).collect { if (!it.message.isNullOrBlank()) { lines.add(0, it); if (lines.size > 200) lines.removeAt(lines.lastIndex) } } } catch (e: YtError) { problem = e.message } }
    if (lines.isEmpty()) Empty(problem ?: "Waiting for messages…") else LazyColumn(Modifier.fillMaxSize(), state, reverseLayout = true) { items(lines) { l -> Row(Modifier.padding(14.dp, 5.dp)) { Face(l.authorPhoto, l.authorName.orEmpty(), 24.dp); Text(buildAnnotatedString { pushStyle(SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Medium)); append(l.authorName.orEmpty()); pop(); append("  "); append(l.message) }, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium) } } } }

/** Puts a video into playlists of the account. */
@Composable fun SaveSheet(i: Item, close: () -> Unit) { val vm = LocalVm.current; var lists by remember { mutableStateOf<List<Pair<com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo, Boolean>>?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var new by remember { mutableStateOf(false) }
    if (!vm.signedIn) { LaunchedEffect(Unit) { close(); vm.say("Sign in to save videos.", "Sign in") { vm.go(Page.SignIn) } }; return }
    LaunchedEffect(i.id) { try { lists = Yt.playlistsFor(i.id).map { it to it.isSelected } } catch (e: YtError) { problem = e.message } }
    if (new) { AskName("New playlist", "", "Create", { new = false; close() }) { vm.create(it, i.id) }; return }
    Sheet(close) { SheetTitle("Save to…"); val l = lists
        if (l == null) Text(problem ?: "Loading…", Modifier.padding(18.dp)) else LazyColumn(Modifier.heightIn(max = 420.dp)) { itemsIndexed(l) { n, (pl, on) -> Row(Modifier.fillMaxWidth().clickable { lists = l.toMutableList().also { it[n] = pl to !on }; vm.put(pl.playlistId, pl.title, i.id, !on) }.padding(18.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(on, null, Modifier.padding(end = 16.dp, top = 8.dp, bottom = 8.dp)); Text(pl.title, style = MaterialTheme.typography.bodyLarge) } } }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant); Choice(Icons.Default.Add, "New playlist") { new = true } } }
