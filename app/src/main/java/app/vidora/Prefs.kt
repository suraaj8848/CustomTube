package app.vidora

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One setting. Screens watch it, and a change is saved at once. */
class Setting<T>(val key: String, val default: T, private val read: SharedPreferences.(String, T) -> T, private val write: SharedPreferences.Editor.(String, T) -> Unit) {
    private val state = MutableStateFlow(default)
    /** Screens that read this draw themselves again when it changes. */
    var value by mutableStateOf(default); private set
    val flow: StateFlow<T> get() = state
    fun load(p: SharedPreferences) { value = runCatching { p.read(key, default) }.getOrDefault(default); state.value = value }
    fun set(v: T) { value = v; state.value = v; Prefs.store.edit { write(key, v) } }
}

object Prefs {
    lateinit var store: SharedPreferences private set
    val all = mutableListOf<Setting<*>>()
    private fun bool(key: String, default: Boolean) = Setting(key, default, { k, d -> getBoolean(k, d) }, { k, v -> putBoolean(k, v) }).also { all += it }
    private fun int(key: String, default: Int) = Setting(key, default, { k, d -> getInt(k, d) }, { k, v -> putInt(k, v) }).also { all += it }
    private fun float(key: String, default: Float) = Setting(key, default, { k, d -> getFloat(k, d) }, { k, v -> putFloat(k, v) }).also { all += it }
    private fun text(key: String, default: String) = Setting(key, default, { k, d -> getString(k, d) ?: d }, { k, v -> putString(k, v) }).also { all += it }
    private fun set(key: String, default: Set<String>) = Setting(key, default, { k, d -> getStringSet(k, d)?.toSet() ?: d }, { k, v -> putStringSet(k, v) }).also { all += it }

    // Look
    /** system, light, dark or black */
    val theme = text("theme", "system")
    /** One of `Style` */
    val style = text("style", "classic")
    /** One of `paints` */
    val colour = text("colour", "youtube")
    val startTab = int("startTab", 0)
    // Feed
    val hideShorts = bool("hideShorts", true)
    val hideWatched = bool("hideWatched", false)
    val hideLive = bool("hideLive", false)
    val hideUpcoming = bool("hideUpcoming", false)
    val wordsOn = bool("wordsOn", true)
    val channelsOn = bool("channelsOn", true)
    val markWatched = bool("markWatched", true)
    val playlistTools = bool("playlistTools", true)
    val plainLinks = bool("plainLinks", true)
    val timeLinks = bool("timeLinks", true)
    val hiddenWords = text("hiddenWords", "")
    val hiddenChannels = set("hiddenChannels", emptySet())
    // Player
    val qualityWifi = int("qualityWifi", 1080)
    val qualityMobile = int("qualityMobile", 480)
    val background = bool("background", true)
    val pip = bool("pip", true)
    val autoplay = bool("autoplay", true)
    val speed = float("speed", 1f)
    val rememberSpeed = bool("rememberSpeed", false)
    val holdSpeed = float("holdSpeed", 2f)
    val seekStep = int("seekStep", 10)
    val doubleTap = bool("doubleTap", true)
    val hold = bool("hold", true)
    val swipeVolume = bool("swipeVolume", true)
    val swipeLight = bool("swipeLight", true)
    /** Dragging up in fullscreen shows more videos. */
    val moreUp = bool("moreUp", true)
    /** Off: Home stays empty and asks YouTube for nothing. */
    val homeFeed = bool("homeFeed", true)
    val peekHold = bool("peekHold", true)
    /** Playing by itself where a list stops: 0 never, 1 on Wi-Fi, 2 always. Off at first, because every start asks YouTube, and too many questions get a connection limited. */
    val peekAuto = int("peekAuto", 0)
    val ambient = bool("ambient", true)
    val fast = bool("fast", true)
    val swipeFull = bool("swipeFull", true)
    val turnFull = bool("turnFull", true)
    val pinch = bool("pinch", true)
    val previews = bool("previews", true)
    val screenLock = bool("screenLock", true)
    val soundOnly = bool("soundOnly", true)
    val sleepTimer = bool("sleepTimer", true)
    val fastSpeeds = bool("fastSpeeds", true)
    val resume = bool("resume", true)
    val captions = bool("captions", false)
    /** In percent of the normal size. */
    val captionSize = int("captionSize", 100)
    val zoom = int("zoom", 100)
    /** From 70% for sharp eyes and large phones to 180% for weak eyes. The page must stay at least 225 dp wide, so a narrow phone, or one that is already set to large in Android, gets fewer steps. Then nobody ends up in an app that is too large to use. */
    fun zooms(wide: Int): List<Int> = (70..180 step 10).filter { it <= 100 || wide * 100 / it >= 225 }
    val zoomNow: Int get() { val all = zooms(App.context.resources.configuration.smallestScreenWidthDp); return zoom.value.coerceIn(all.first(), all.last()) }
    val captionLanguage = text("captionLanguage", "")
    val originalAudio = bool("originalAudio", true)
    val evenLoudness = bool("evenLoudness", true)
    val skipSilence = bool("skipSilence", false)
    // Helpers
    val sponsor = bool("sponsor", true)
    val sponsorKinds = set("sponsorKinds", setOf("sponsor", "selfpromo", "interaction"))
    val sponsorAsk = bool("sponsorAsk", false)
    val dislikes = bool("dislikes", true)
    val dearrow = bool("dearrow", false)
    // Account and data
    val incognito = bool("incognito", false)
    val localHistory = bool("localHistory", true)
    val downloads = bool("downloads", true)
    val copyOut = bool("copyOut", true)
    /** Downloads are normal files of the phone. Off: they stay inside the app. */
    val filesOut = bool("filesOut", false)
    val notify = bool("notify", false)
    val downloadWifiOnly = bool("downloadWifiOnly", true)
    val downloadQuality = int("downloadQuality", 720)

    fun init(context: Context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        all.forEach { it.load(store) }
    }
}
