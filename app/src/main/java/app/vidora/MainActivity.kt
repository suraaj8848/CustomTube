package app.vidora

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.OrientationEventListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.vidora.ui.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()
    private lateinit var tilt: OrientationEventListener
    private val askNotes = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) setNotes(true) else vm.say("Android does not let this app send messages. You can allow it in the phone's settings.") }
    private val askPlain = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    /** The size of the whole app. Done here and not in the pages, so menus and messages get it too. */
    override fun attachBaseContext(base: Context) { super.attachBaseContext(base)
        val z = Prefs.zoomNow; if (z != 100) applyOverrideConfiguration(Configuration().apply { fontScale = 0f; densityDpi = base.resources.configuration.densityDpi * z / 100 }) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        lifecycleScope.launch { Prefs.zoom.flow.drop(1).collect { recreate() } }
        enableEdgeToEdge()
        // Many phones run an app at 60 pictures per second unless it asks for more. A video in fullscreen does not need it.
        lifecycleScope.launch { combine(Prefs.fast.flow, wide) { fast, film -> fast && !film }.collect { fast -> runCatching { @Suppress("DEPRECATION") val d = windowManager.defaultDisplay; val now = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate }
            window.attributes = window.attributes.apply { preferredDisplayModeId = if (fast && best != null && best.refreshRate > 61f) best.modeId else 0 }
            if (Build.VERSION.SDK_INT >= 35) window.isFrameRatePowerSavingsBalanced = !fast } } }
        vm.pip = ::small
        vm.askNotes = { on -> if (on && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotes.launch(Manifest.permission.POST_NOTIFICATIONS) else setNotes(on) }
        // After leaving fullscreen the picture stays upright until the phone is held upright too.
        tilt = object : OrientationEventListener(this) { override fun onOrientationChanged(o: Int) { if (!wide.value && requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT && (o in 0..20 || o in 340..359)) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED } }
        lifecycleScope.launch { var was = false; wide.collect { on ->
            WindowCompat.getInsetsController(window, window.decorView).run { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars()) }
            if (on) requestedOrientation = if (vm.playing.ratio >= 1f) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else if (was) { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT; window.attributes = window.attributes.apply { screenBrightness = -1f } }
            was = on
        } }
        if (Build.VERSION.SDK_INT >= 31) lifecycleScope.launch { combine(snapshotFlow { Triple(vm.playing.playing, vm.playing.ratio, vm.full) }, Prefs.pip.flow, Now.soundOnly) { t, p, s -> t to (p && !s) }.collect { (t, allowed) -> runCatching { setPictureInPictureParams(shape(t.second).setAutoEnterEnabled(allowed && t.first && t.third).build()) } } }
        setContent { CompositionLocalProvider(LocalVm provides vm) { AppTheme { Shell() } } }
        if (saved == null) take(intent)
        if (Build.VERSION.SDK_INT >= 33 && !Prefs.store.getBoolean("askedNotes", false)) lifecycleScope.launch { snapshotFlow { vm.playing.playing }.collect { if (it && !Prefs.store.getBoolean("askedNotes", false)) { Prefs.store.edit().putBoolean("askedNotes", true).apply(); if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askPlain.launch(Manifest.permission.POST_NOTIFICATIONS) } } }
    }
    private fun setNotes(on: Boolean) { Prefs.notify.set(on); NewVideos.schedule(this); if (on && !vm.signedIn) vm.say("This works once you are signed in.") }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); take(intent) }
    /** Other apps can send anything here. */
    private fun take(i: Intent) = runCatching { read(i) }.onFailure { vm.say("This app can't open this address.") }
    private fun read(i: Intent) { when (i.action) {
        "open-player" -> vm.full = true
        "open-downloads" -> if (Prefs.downloads.value) vm.tab(Tab.DOWNLOADS)
        Intent.ACTION_VIEW -> i.dataString?.let { if (!vm.link(it)) vm.say("This app can't open this address.") }
        Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { if (!vm.link(it)) vm.go(Page.Search(it.take(100))) }
    } }

    private fun shape(ratio: Float) = PictureInPictureParams.Builder().setAspectRatio(Rational((ratio.coerceIn(0.42f, 2.38f) * 1000).toInt(), 1000))
    private fun small() { runCatching { enterPictureInPictureMode(shape(vm.playing.ratio).build()) }.onFailure { vm.say("This phone does not allow a small window.") } }
    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (Build.VERSION.SDK_INT < 31 && Prefs.pip.value && vm.full && vm.playing.playing && !Now.soundOnly.value) small() }
    override fun onPictureInPictureModeChanged(on: Boolean, c: Configuration) { super.onPictureInPictureModeChanged(on, c); inPip.value = on }

    override fun onStart() { super.onStart(); tilt.enable(); Now.watching.value = true }
    override fun onStop() {
        super.onStop(); tilt.disable()
        Now.watching.value = false; Peek.release()
        if (!Prefs.background.value && !isChangingConfigurations) vm.playing.pause()
    }
    override fun onDestroy() { if (isFinishing) { wide.value = false; inPip.value = false }; super.onDestroy() }
}

@Composable private fun Shell() { val vm = LocalVm.current; val snack = remember { SnackbarHostState() }; var menu by remember { mutableStateOf<Item?>(null) }; var save by remember { mutableStateOf<Item?>(null) }; var load by remember { mutableStateOf<Item?>(null) }
    val pip by inPip.collectAsState(); val big by wide.collectAsState(); val loads by Prefs.downloads.flow.collectAsState()
    LaunchedEffect(Unit) { vm.messages.collect { m -> snack.currentSnackbarData?.dismiss(); launch { if (snack.showSnackbar(m.text, m.action, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) m.run() } } }
    // The real player needs the phone's decoder for itself.
    LaunchedEffect(vm.full, vm.playing.wanted) { if (vm.full || vm.playing.wanted) Peek.release() }
    BackHandler(vm.trail.size > 1 && !vm.full) { vm.back() }
    CompositionLocalProvider(LocalMenu provides { menu = it }, LocalSave provides { save = it }, LocalLoad provides { load = it }, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(); val bar = BAR + nav; val mini = if (vm.playing.item != null) MINI + 8.dp else 0.dp
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            // The strip above an open video is black, so the clock on it must be white.
            val view = androidx.compose.ui.platform.LocalView.current; val dark = isDark(); val over = vm.full && vm.playing.item != null
            LaunchedEffect(dark, over) { (view.context as? android.app.Activity)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dark && !over } }
            val scenic = LocalStyle.current.scenic
            if (scenic && !pip && !big) Backdrop(vm)
            if (!pip && !big) Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).statusBarsPadding().padding(bottom = mini)) { val keep = rememberSaveableStateHolder(); val page = vm.page
                    // A page that was left with Back starts fresh the next time; the four main pages keep their place.
                    val keys = vm.trail.mapIndexedNotNull { n, p -> if (p is Page.Main) null else "${n + 1}:$p".take(300) }; val before = remember { mutableSetOf<String>() }
                    LaunchedEffect(keys) { (before - keys.toSet()).forEach(keep::removeState); before.clear(); before += keys }
                    val here = if (page is Page.Main) "$page" else "${vm.trail.size}:$page".take(300); val deep = vm.trail.size
                    // A new page comes in softly: deeper ones from the right, earlier ones from the left.
                    val way = remember { floatArrayOf(0f, deep.toFloat(), 1f) }
                    if (way[1] != deep.toFloat()) { way[0] = if (deep > way[1]) 1f else -1f; way[1] = deep.toFloat() }
                    val come = remember(here) { Animatable(way[2]).also { way[2] = 0f } }; LaunchedEffect(here) { come.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.25f + 0.75f * come.value; translationX = (1 - come.value) * way[0] * 28.dp.toPx() }) { keep.SaveableStateProvider(here) { when (page) {
                        is Page.Main -> when (page.tab) { Tab.HOME -> HomePage(); Tab.SUBSCRIPTIONS -> SubscriptionsPage(); Tab.DOWNLOADS -> DownloadsPage(); Tab.YOU -> YouPage() }
                        is Page.Search -> SearchPage(page); is Page.Channel -> ChannelPage(page); is Page.Playlist -> PlaylistPage(page.item); Page.History -> HistoryPage(); Page.Playlists -> PlaylistsPage(); Page.Channels -> ChannelsPage(); Page.Notices -> NoticesPage(); Page.SignIn -> SignInPage(); is Page.Settings -> SettingsPage(page.part, page.show)
                    } } } }
                if (!scenic) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().height(bar).padding(bottom = nav)) { Tab.entries.filter { it != Tab.DOWNLOADS || loads }.forEach { t -> val on = vm.tab == t
                    val pop by animateFloatAsState(if (on) 1.08f else 1f, spring(0.45f, 500f), label = "tab"); val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant, tween(160), label = "tab")
                    CompositionLocalProvider(LocalContentColor provides ink) { Column(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { vm.tab(t) }, Arrangement.Center, Alignment.CenterHorizontally) {
                        if (t == Tab.YOU && vm.signedIn) Face(vm.accountPicture, vm.accountName ?: "", 24.dp, Modifier.border(1.5.dp, if (on) ink else androidx.compose.ui.graphics.Color.Transparent, androidx.compose.foundation.shape.CircleShape)) else Icon(when (t) { Tab.HOME -> if (on) Icons.Default.Home else Icons.Outlined.Home; Tab.SUBSCRIPTIONS -> if (on) Icons.Default.Subscriptions else Icons.Outlined.Subscriptions; Tab.DOWNLOADS -> if (on) Icons.Default.FileDownload else Icons.Outlined.FileDownload; Tab.YOU -> if (on) Icons.Default.AccountCircle else Icons.Outlined.AccountCircle }, null, Modifier.size(24.dp).graphicsLayer { scaleX = pop; scaleY = pop })
                        Text(t.title, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall.let { if (Prefs.zoomNow > 150) it.copy(fontSize = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp)) else it }, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    } } } }
            }
            WatchLayer(bar)
            if (!pip) SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (vm.full) 0.dp else BAR + mini)) { Snackbar(it, shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)) }
        }
        menu?.let { i -> ItemMenu(i, { menu = null }, { save = it }, { load = it }) }
        save?.let { i -> SaveSheet(i) { save = null } }
        load?.let { i -> QualitySheet("Download", { load = null }) { vm.download(i, it) } }
    }
}
