package app.vidora.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.vidora.*

@Composable fun Line(title: String, note: String? = null, icon: ImageVector? = null, tap: (() -> Unit)? = null, on: Boolean = true, end: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().then(if (tap != null && on) Modifier.clickable(onClick = tap) else Modifier).alpha(if (on) 1f else 0.45f).heightIn(min = 56.dp).padding(18.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), MaterialTheme.colorScheme.onSecondaryContainer) }; Spacer(Modifier.width(16.dp)) }
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge); if (note != null) Text(note, Modifier.padding(top = 2.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
    end()
}
@Composable private fun Flip(checked: Boolean, on: Boolean, set: (Boolean) -> Unit) = Switch(checked, set, Modifier.padding(start = 12.dp), enabled = on, colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.tertiary, checkedThumbColor = androidx.compose.ui.graphics.Color.White))
@Composable fun Toggle(s: Setting<Boolean>, title: String, note: String?, on: Boolean, then: (Boolean) -> Unit) { val v by s.flow.collectAsState(); val set = { x: Boolean -> s.set(x); then(x) }
    Line(title, note, tap = { set(!v) }, on = on) { Flip(v, on, set) } }
@Composable fun <T> Pick(s: Setting<T>, title: String, options: List<Pair<T, String>>, on: Boolean) { val v by s.flow.collectAsState(); var open by remember { mutableStateOf(false) }
    Line(title, options.firstOrNull { it.first == v }?.second ?: "$v", tap = { open = true }, on = on)
    if (open) Sheet({ open = false }) { SheetTitle(title); options.forEach { (o, n) -> Choice(null, n, on = o == v) { s.set(o); open = false } } } }
/** Settings that belong together lie on one card. */
@Composable private fun Group(content: @Composable ColumnScope.() -> Unit) { val c = MaterialTheme.colorScheme; Column(Modifier.padding(12.dp, 5.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceVariant.copy(alpha = c.surfaceVariant.alpha * 0.5f)).padding(vertical = 4.dp), content = content) }
/** Shows the subtitles as large as they are on an upright phone. */
@Composable fun CaptionSample() = BoxWithConstraints(Modifier.padding(18.dp, 4.dp, 18.dp, 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.Color(0xFF3B4A5E), androidx.compose.ui.graphics.Color(0xFF1C222B)))).padding(12.dp, 18.dp), Alignment.Center) {
    val size = with(androidx.compose.ui.platform.LocalDensity.current) { ((maxWidth + 60.dp) * 9 / 16 * CAPTION * (Prefs.captionSize.value / 100f)).toSp() }
    Text("Subtitles look like this", Modifier.background(androidx.compose.ui.graphics.Color(0xBF080808)).padding(horizontal = 3.dp), androidx.compose.ui.graphics.Color.White, fontSize = size, lineHeight = size * 1.2f) }
@Composable private fun Head(t: String) = Text(t, Modifier.padding(26.dp, 16.dp, 18.dp, 3.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)

@Composable fun IncognitoLine() { val vm = LocalVm.current; val v by Prefs.incognito.flow.collectAsState(); Line("Incognito", "Nothing you watch goes into the history of your account or this phone", tap = { setIncognito(vm, !v) }) { Flip(v, true) { setIncognito(vm, it) } } }
@Composable fun NotifyLine() { val vm = LocalVm.current; val v by Prefs.notify.flow.collectAsState(); Line("New video messages", "Looks for new videos of your channels about once an hour", tap = { vm.askNotes(!v) }) { Flip(v, true) { vm.askNotes(it) } } }
@Composable fun WordsLine(on: Boolean) { val words by Prefs.hiddenWords.flow.collectAsState(); var edit by remember { mutableStateOf(false) }
    Line("Hidden words", words.ifBlank { "None yet" }, tap = { edit = true }, on = on)
    if (edit) { var t by remember { mutableStateOf(words) }; AlertDialog({ edit = false }, { TextButton({ Prefs.hiddenWords.set(t.trim()); edit = false }) { Text("Save", color = MaterialTheme.colorScheme.tertiary) } }, dismissButton = { TextButton({ edit = false }) { Text("Cancel") } }, title = { Text("Hidden words") }, text = { OutlinedTextField(t, { t = it }, placeholder = { Text("prank, reaction, …") }, supportingText = { Text("Put commas between them.") }) }) } }
@Composable fun ChannelLines(on: Boolean) { val hidden by Prefs.hiddenChannels.flow.collectAsState(); val names = hidden.filter { !it.matches(Regex("UC[\\w-]{22}")) }.sorted()
    Column { Line("Hidden channels", if (names.isEmpty()) "None yet. Hide one with the three dots next to its video." else "${names.size} hidden", on = on)
        names.forEach { n -> Line(n, on = on) { TextButton({ Prefs.hiddenChannels.set(if (names.size == 1) emptySet() else hidden - n) }, enabled = on) { Text("Show again", color = MaterialTheme.colorScheme.tertiary) } } } } }
@Composable fun AccountLines() { val vm = LocalVm.current; var gen by remember { mutableIntStateOf(0) }; val all = remember(gen, vm.accountGeneration, vm.signedIn) { Yt.accounts }; var out by remember { mutableStateOf<com.liskovsoft.mediaserviceinterfaces.oauth.Account?>(null) }
    Column {
        Line("Google account", if (!vm.signedIn) "Not signed in" else if (Yt.refused) "Google has ended this login. Sign out here and sign in again." else "Signed in")
        all.forEach { a -> Row(Modifier.fillMaxWidth().clickable { if (!a.isSelected) { Yt.choose(a); gen++ } }.padding(18.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) { Face(a.avatarImageUrl, a.name ?: a.email.orEmpty(), 44.dp); Column(Modifier.weight(1f).padding(start = 16.dp)) { Text(a.name ?: "Account", style = MaterialTheme.typography.bodyLarge); if (!a.email.isNullOrBlank()) Text(a.email, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }; if (a.isSelected) Icon(Icons.Default.Check, "In use"); TextButton({ out = a }) { Text("Sign out", color = MaterialTheme.colorScheme.error) } } }
        Choice(Icons.Outlined.PersonAdd, if (all.isEmpty()) "Sign in with Google" else "Add an account") { vm.go(Page.SignIn) }
        if (all.any { it.isSelected }) Choice(Icons.Outlined.VisibilityOff, "Use the app without an account") { Yt.choose(null); gen++; vm.say("No account is in use now.") }
        Text("Your login is stored encrypted on this phone. It is only ever sent to Google.", Modifier.padding(18.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    out?.let { a -> Ask("Sign out ${a.name ?: ""}?", "Your playlists and subscriptions stay in your Google account.", "Sign out", { out = null }) { Yt.signOut(a); gen++ } } }

private val icons get() = mapOf("account" to Icons.Outlined.AccountCircle, "look" to Icons.Outlined.Palette, "player" to Icons.Outlined.PlayCircle, "gestures" to Icons.Outlined.TouchApp, "feed" to Icons.Outlined.FilterList, "helpers" to Icons.Outlined.FastForward, "downloads" to Icons.Outlined.FileDownload, "privacy" to Icons.Outlined.Shield, "about" to Icons.Outlined.Info)

/** `show` is the title of the setting that the search found: the page scrolls there and lights it up for a moment. */
@Composable fun SettingsPage(part: String?, show: String?) = if (part == null) SettingsStart() else Column { Bar(pages[part]?.first ?: "Settings")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        entries.filter { it.page == part }.groupBy { it.head }.forEach { (head, all) -> if (head.isNotEmpty()) Head(head)
            Group { all.forEach { e -> key(e.title) { EntryLine(e, e.title == show) } } } }
    }
}
@Composable private fun EntryLine(e: Entry, found: Boolean) { val on = e.need?.first?.flow?.collectAsState()?.value ?: true
    val bring = remember { BringIntoViewRequester() }; var lit by rememberSaveable { mutableStateOf(found) }
    if (found) LaunchedEffect(Unit) { if (lit) { delay(150); bring.bringIntoView(); delay(1800); lit = false } }
    val shade by animateColorAsState(if (lit) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f) else androidx.compose.ui.graphics.Color.Transparent, tween(500), label = "found")
    Column(Modifier.bringIntoViewRequester(bring).background(shade)) { e.draw(on); if (!on) Text("Turn on “${e.need!!.second}” first.", Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
}

@Composable private fun SettingsStart() { val vm = LocalVm.current; var text by rememberSaveable { mutableStateOf("") }; val c = MaterialTheme.colorScheme
    BackHandler(text.isNotEmpty() && !vm.full) { text = "" }
    Column { Bar("Settings")
        Row(Modifier.fillMaxWidth().padding(12.dp, 4.dp, 12.dp, 8.dp).height(44.dp).background(c.surfaceVariant, CircleShape).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), c.onSurfaceVariant); Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) { if (text.isEmpty()) Text("Search settings", color = c.onSurfaceVariant)
                BasicTextField(text, { text = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Search settings" }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.onSurface), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)) }
            if (text.isNotEmpty()) IconButton({ text = "" }, Modifier.size(36.dp)) { Icon(Icons.Default.Close, "Clear", Modifier.size(20.dp)) }
        }
        val keys = LocalSoftwareKeyboardController.current
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 32.dp)) {
            if (text.isBlank()) listOf(listOf("account"), listOf("look", "player", "gestures"), listOf("feed", "helpers", "downloads"), listOf("privacy", "about")).forEach { g -> Group { g.forEach { id -> val p = pages.getValue(id); Line(p.first, if (id == "account") (if (vm.signedIn) vm.accountName else "Not signed in") else p.second, icons[id], { vm.go(Page.Settings(id)) }) } } }
            else { val hits = remember(text) { findSettings(text) }
                if (hits.isEmpty()) Empty("No setting matches “${text.trim()}”.")
                hits.forEach { e -> Line(e.title, listOfNotNull(pages[e.page]?.first, e.note).joinToString(" · "), icons[e.page], { keys?.hide(); vm.go(Page.Settings(e.page, e.title)) }) } }
        }
    }
}

@Composable fun SignInPage() { val vm = LocalVm.current; val c = LocalContext.current; var code by remember { mutableStateOf<String?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var round by remember { mutableIntStateOf(0) }
    LaunchedEffect(round) { code = null; problem = null; try { Yt.signIn().collect { code = it }; vm.readAccount(true); vm.say("Signed in" + (vm.accountName?.let { " as $it" } ?: "") + "."); vm.back() } catch (e: YtError) { problem = e.message ?: "It did not work." } }
    Column { Bar("Sign in"); Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (problem != null) Trouble(problem!!) { round++ } else if (code == null) CircularProgressIndicator(Modifier.padding(60.dp)) else {
            Text("Type this code on Google's page", style = MaterialTheme.typography.titleMedium)
            Text(code!!, Modifier.padding(vertical = 22.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { copy(c, code!!); vm.say("Code copied.") }.padding(26.dp, 16.dp), fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
            Pill("Copy code and open Google's page", Icons.Outlined.OpenInNew, true) { copy(c, code!!); runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://yt.be/activate"))) }.onFailure { vm.say("Open yt.be/activate in a browser.") } }
            Row(Modifier.padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Text("  Waiting until you have done that…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text("Google will say that you are signing in to “YouTube on TV”. That is right: this app uses the same way in as a television. You can also open yt.be/activate on a computer. It never sees your password.\n\nUse a spare Google account to be safe. Apps like this are against YouTube's rules, and an account could be blocked for it.", Modifier.padding(top = 26.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        } } } }
