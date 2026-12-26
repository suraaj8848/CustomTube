package app.vidora.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.vidora.*

/** One line of the settings. The pages and the search are both made from the same list, so the search knows every setting. */
class Entry(val page: String, val head: String, val title: String, val note: String?, val words: String, val setting: Setting<*>?, val need: Pair<Setting<Boolean>, String>?, val draw: @Composable (Boolean) -> Unit) {
    private val inTitle = title.simple()
    private val inAll = listOfNotNull(title, note, words, head, pages[page]?.first).joinToString(" ").simple()
    /** 0 is no match. A higher number is a better one. */
    fun match(query: List<String>): Int = when { query.isEmpty() || query.any { it !in inAll } -> 0; query.all { inTitle.startsWith(it) || " $it" in inTitle } -> 3; query.all { it in inTitle } -> 2; else -> 1 }
}
/** Small letters, no signs. “Wi-Fi” and “wifi” are the same. */
fun String.simple() = lowercase().replace(Regex("[-'’]"), "").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").replace(Regex(" +"), " ").trim()
fun findSettings(text: String): List<Entry> { val q = text.simple().split(' ').filter { it.isNotEmpty() }; return entries.map { it to it.match(q) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first } }

/** Name and description of each page. */
val pages: Map<String, Pair<String, String>> = linkedMapOf(
    "account" to ("Accounts" to "Sign in, switch or sign out"),
    "look" to ("Look" to "Themes, colours, size, light or dark"),
    "player" to ("Video and sound" to "Quality, background play, captions"),
    "gestures" to ("Gestures" to "Double tap, hold, swipe, pinch"),
    "feed" to ("What you see" to "Recommendations, playing in the list, hiding videos"),
    "helpers" to ("SponsorBlock and more" to "Skip sponsors, dislike counts, honest titles"),
    "downloads" to ("Downloads" to "Wi-Fi, where the files are kept"),
    "privacy" to ("Privacy and links" to "Incognito, history, notifications"),
    "about" to ("About" to "Version ${BuildConfig.VERSION_NAME}"),
)

private class Maker {
    val list = mutableListOf<Entry>(); var page = ""; var head = ""
    fun page(p: String, body: Maker.() -> Unit) { page = p; head = ""; body() }
    fun switch(s: Setting<Boolean>, title: String, note: String? = null, words: String = "", need: Pair<Setting<Boolean>, String>? = null, then: (Boolean) -> Unit = {}) { list += Entry(page, head, title, note, words, s, need) { on -> Toggle(s, title, note, on, then) } }
    fun <T> pick(s: Setting<T>, title: String, options: List<Pair<T, String>>, words: String = "", need: Pair<Setting<Boolean>, String>? = null) { list += Entry(page, head, title, null, words + " " + options.joinToString(" ") { it.second }, s, need) { on -> Pick(s, title, options, on) } }
    fun own(title: String, note: String? = null, words: String = "", s: Setting<*>? = null, need: Pair<Setting<Boolean>, String>? = null, draw: @Composable (Boolean) -> Unit) { list += Entry(page, head, title, note, words, s, need, draw) }
}

private val sizes = (listOf(70, 80, 90, 100, 110, 120, 130, 140, 150, 175, 200)).map { it to if (it == 100) "100% (normal)" else "$it%" }
val entries: List<Entry> by lazy { Maker().apply {
    page("account") {
        own("Google account", "Sign in, switch or sign out", "login log in logout google youtube user password add") { AccountLines() }
    }
    page("look") {
        own("Theme", "How the lists look", "design layout style appearance skin " + Style.entries.joinToString(" ") { it.title + " " + it.about }, Prefs.style) { StyleLine() }
        own("Colour", "The colour of buttons, bars and pages", "color accent tint paint " + paints.joinToString(" ") { it.title }, Prefs.colour) { PaintLine() }
        pick(Prefs.theme, "Light or dark", listOf("system" to "Same as the phone", "light" to "Light", "dark" to "Dark", "black" to "Black, saves battery on OLED screens"), "theme night mode design appearance amoled")
        pick(Prefs.zoom, "Size of the app", Prefs.zooms(App.context.resources.configuration.smallestScreenWidthDp).map { it to if (it == 100) "100% (normal)" else "$it%" }, "zoom scale bigger smaller larger text letters font display")
        switch(Prefs.fast, "Smoothest scrolling", "Uses the highest speed of the screen, for example 120 pictures per second. Needs a little more battery.", "smooth lag refresh rate hz 60 90 120 144 fluid fps")
        switch(Prefs.ambient, "Glow around the video", "The colour of the video shines onto the page below it", "ambient mode light background")
        pick(Prefs.startTab, "Start with", Tab.entries.map { it.ordinal to it.title }, "first page open launch")
    }
    page("player") {
        val q = listOf(0 to "Highest", 2160 to "2160p 4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p", 240 to "240p", 144 to "144p")
        head = "Quality"
        pick(Prefs.qualityWifi, "On Wi-Fi, up to", q, "resolution hd sharp wlan video quality")
        pick(Prefs.qualityMobile, "On mobile data, up to", q, "resolution hd cellular 4g 5g save data usage video quality")
        head = "Playing"
        switch(Prefs.background, "Background play", "The sound goes on when you leave the app or lock the phone", "screen off lock music")
        switch(Prefs.pip, "Small window", "The video floats when you leave the app", "picture in picture pip popup floating")
        switch(Prefs.autoplay, "Autoplay", "Plays a suggested video when the queue ends", "next automatic")
        switch(Prefs.resume, "Go on where I stopped", "Needs the history of this phone", "resume continue position remember", Prefs.localHistory to "Remember what I watched")
        switch(Prefs.soundOnly, "Sound only", "Adds a button that plays just the sound and saves data", "audio music radio button")
        switch(Prefs.sleepTimer, "Sleep timer", "Adds a timer to the menu of the video", "stop bed night")
        switch(Prefs.screenLock, "Screen lock", "Adds a button in fullscreen that ignores touches", "child kids touch button")
        switch(Prefs.previews, "Pictures while seeking", "Shows small pictures above the seek bar. They need a little data.", "preview thumbnail storyboard timeline scrub")
        head = "Speed"
        switch(Prefs.rememberSpeed, "Keep the speed for the next video", null, "remember playback rate")
        switch(Prefs.fastSpeeds, "Speeds above 2×", "Up to 4× in the speed menu", "fast faster 3x 4x playback")
        head = "Sound"
        switch(Prefs.originalAudio, "Prefer the original language", "Instead of dubbed sound", "audio track dub ai voice")
        switch(Prefs.evenLoudness, "Even loudness", "Videos that are too loud are turned down", "volume normalize quiet audio")
        switch(Prefs.skipSilence, "Skip silence", "Jumps over parts without sound", "quiet pause audio")
        head = "Captions"
        switch(Prefs.captions, "Always show captions", null, "subtitles cc text")
        own("Subtitle size", "How large the captions on the video are", "captions font letters text scale zoom bigger smaller larger " + sizes.joinToString(" ") { it.second }, Prefs.captionSize) { on -> Column { Pick(Prefs.captionSize, "Subtitle size", sizes, on); CaptionSample() } }
        pick(Prefs.captionLanguage, "Caption language", listOf("" to "Same as the phone") + listOf("English", "Nepali", "Hindi", "Spanish", "French", "German", "Japanese", "Korean", "Chinese", "Arabic", "Portuguese", "Russian").map { it to it }, "subtitles cc translate")
    }
    page("gestures") {
        switch(Prefs.doubleTap, "Double tap to skip", "Tap twice on the left or right side of the video", "seek forward back rewind 10 seconds")
        pick(Prefs.seekStep, "Double tap skips", listOf(5, 10, 15, 20, 30, 60).map { it to "$it seconds" }, "seek forward back rewind", Prefs.doubleTap to "Double tap to skip")
        switch(Prefs.hold, "Hold for faster playback", "Hold a finger on the video", "2x speed long press")
        pick(Prefs.holdSpeed, "Holding plays at", listOf(1.5f, 2f, 2.5f, 3f, 4f).map { it to speedName(it) }, "2x speed long press", Prefs.hold to "Hold for faster playback")
        head = "Fullscreen"
        switch(Prefs.swipeFull, "Swipe to open and close fullscreen", "Swipe the video up to open, down to close", "gesture full screen")
        switch(Prefs.moreUp, "Swipe up for more videos", "In fullscreen, in the middle of the screen", "gesture recommendations suggested related full screen")
        switch(Prefs.turnFull, "Turn the phone for fullscreen", null, "rotate landscape sideways full screen")
        switch(Prefs.swipeVolume, "Swipe for volume", "On the right side in fullscreen", "gesture loud sound")
        switch(Prefs.swipeLight, "Swipe for brightness", "On the left side in fullscreen", "gesture light dark screen")
        switch(Prefs.pinch, "Pinch to fill the screen", "With two fingers in fullscreen", "zoom crop")
    }
    page("feed") {
        head = "Home"
        switch(Prefs.homeFeed, "Recommendations on Home", "Off: Home stays empty, so nothing distracts you. Subscriptions and search work as always.", "suggested suggestions videos feed home screen page hide distraction focus")
        head = "Playing in the list"
        switch(Prefs.peekHold, "Hold a picture to play it", "Plays the video without sound in the list. Hold the title for the menu.", "preview hover long press finger inline muted")
        pick(Prefs.peekAuto, "Play by itself where I stop", listOf(0 to "Never", 1 to "Only on Wi-Fi", 2 to "Always, also on mobile data"), "preview inline muted autoplay feed home hover data")
        head = "Hide"
        switch(Prefs.hideShorts, "Hide Shorts", null, "short vertical")
        switch(Prefs.hideWatched, "Hide videos I have watched", null, "seen")
        switch(Prefs.hideLive, "Hide live videos", null, "stream")
        switch(Prefs.hideUpcoming, "Hide videos that have not started", null, "premiere upcoming scheduled")
        head = "Words"
        switch(Prefs.wordsOn, "Hide titles with certain words", null, "filter block keyword clickbait")
        own("Hidden words", "Your list of words", "filter block keyword list", Prefs.hiddenWords, Prefs.wordsOn to "Hide titles with certain words") { WordsLine(it) }
        head = "Channels"
        switch(Prefs.channelsOn, "Hide channels", "Adds “Hide” to the menu of every video", "block filter")
        own("Hidden channels", "The channels you have hidden", "block filter show again unhide list", Prefs.hiddenChannels, Prefs.channelsOn to "Hide channels") { ChannelLines(it) }
        head = "Lists"
        switch(Prefs.markWatched, "Mark as watched", "Adds it to the menu of every video", "seen menu")
        switch(Prefs.playlistTools, "Playlist tools", "Search in a playlist, and play it from the end", "reverse order find")
    }
    page("helpers") {
        head = "SponsorBlock"
        switch(Prefs.sponsor, "Skip marked parts", "Viewers mark these parts. SponsorBlock never learns which video you watch.", "sponsorblock ads advert advertising commercials promotion")
        val need = Prefs.sponsor to "Skip marked parts"
        switch(Prefs.sponsorAsk, "Ask before skipping", "Shows a button instead", "sponsorblock manual", need)
        Skips.kinds.forEach { (k, n) -> own(n, null, "sponsorblock skip segment ads category $k", Prefs.sponsorKinds, need) { on -> val kinds by Prefs.sponsorKinds.flow.collectAsState(); val set = { Prefs.sponsorKinds.set(if (k in kinds) kinds - k else kinds + k) }; Line(n, tap = set, on = on) { Checkbox(k in kinds, { set() }, enabled = on) } } }
        head = "Return YouTube Dislike"
        switch(Prefs.dislikes, "Show dislike counts", "An estimate from a free community service. It is told which videos you open.", "thumbs down votes")
        head = "DeArrow"
        switch(Prefs.dearrow, "Honest titles and pictures", "Replaces clickbait with what viewers wrote. The service is told which videos are in your lists.", "thumbnail clickbait")
    }
    page("downloads") {
        switch(Prefs.downloads, "Downloads", "Adds download buttons and the Downloads tab. Turned off, saved videos stay on the phone.", "save offline without internet") 
        val need = Prefs.downloads to "Downloads"
        switch(Prefs.downloadWifiOnly, "Only on Wi-Fi", "Mobile data is never used for downloads", "wlan cellular data usage", need) { Downloads.networkRule() }
        if (Downloads.canGoOut) own("Keep downloads in the phone's files", "On: normal files in Movies/CustomTube and Music/CustomTube, which other apps can open. Off: only inside this app.", "storage folder location gallery file manager system space inside app where", Prefs.filesOut, need) { on -> val vm = LocalVm.current
            Toggle(Prefs.filesOut, "Keep downloads in the phone's files", "On: normal files in Movies/CustomTube and Music/CustomTube, which other apps can open. Off: only inside this app.", on) { Downloads.place { vm.say(it) } } }
        if (Downloads.canGoOut) switch(Prefs.copyOut, "Copy to the phone's folders", "Adds a menu entry that puts a download into Movies or Music, for other apps", "export gallery file share", need)
        own("Where downloads are", "Inside the app. Android deletes them if you uninstall the app.", "folder storage location space") { val out by Prefs.filesOut.flow.collectAsState(); Line("Where downloads are", if (out) "In the phone's folders Movies/CustomTube and Music/CustomTube. They stay if you uninstall the app." else "Inside the app. Android deletes them if you uninstall the app.") }
    }
    page("privacy") {
        own("Incognito", "Nothing you watch goes into the history of your account or this phone", "private secret hidden tracking", Prefs.incognito) { IncognitoLine() }
        switch(Prefs.localHistory, "Remember what I watched", "Keeps the history and the places where you stopped on this phone", "history local")
        own("Watch history", "See it or clear it", "delete remove videos") { val vm = LocalVm.current; Line("Watch history", "See it or clear it", tap = { vm.go(Page.History) }) }
        own("Forget recent searches", null, "clear delete search history") { val vm = LocalVm.current; Line("Forget recent searches", tap = { Yt.clearSearches(); vm.say("Searches forgotten.") }) }
        head = "Links"
        switch(Prefs.plainLinks, "Open links directly", "Leaves out the detour over YouTube, which counts your clicks", "redirect tracking description url")
        switch(Prefs.timeLinks, "Links with a time", "Adds a button that copies a link to the moment you are watching", "copy share timestamp url")
        head = "Messages"
        own("New video messages", "Looks for new videos of your channels about once an hour", "notifications alerts bell subscriptions", Prefs.notify) { NotifyLine() }
    }
    page("about") {
        own("No adverts", "This app never loads YouTube's adverts, so there is nothing to switch on or off.", "ads ad blocker adblock commercials advertising") { Line("No adverts", "This app never loads YouTube's adverts, so there is nothing to switch on or off.") }
        own("No tracking", "This app has no server of its own. It talks to YouTube, and to the helpers you switch on.", "privacy data analytics") { Line("No tracking", "This app has no server of its own. It talks to YouTube, and to the helpers you switch on.") }
        own("Version", BuildConfig.VERSION_NAME, "vidora update number") { Line("Version", "${BuildConfig.VERSION_NAME}. Your own app, not made by Google.") }
        head = "Built on"
        listOf(Triple("SmartTube's engine", "By yuliskov (MIT)", "https://github.com/yuliskov/SmartTube"), Triple("NewTube", "By aleixrodriala (MIT)", "https://github.com/aleixrodriala/newtube"), Triple("SponsorBlock and DeArrow", "By Ajay Ramachandran. Data under CC BY-NC-SA 4.0.", "https://sponsor.ajay.app"), Triple("Return YouTube Dislike", "Community dislike counts", "https://returnyoutubedislike.com"), Triple("AndroidX Media3", "The player (Apache 2.0)", "https://github.com/androidx/media")).forEach { (n, d, u) ->
            own(n, d, "license open source credits") { val c = LocalContext.current; Line(n, d, tap = { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }) } }
    }
}.list }
