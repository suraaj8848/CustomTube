package app.vidora.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.vidora.Kind
import app.vidora.Pictures
import app.vidora.Prefs
import app.vidora.Vm
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** The themes: how the lists look. Colour and light or dark are settings of their own, and every theme works with each of them. */
enum class Style(val id: String, val title: String, val about: String, val corner: Dp = 0.dp, val inset: Dp = 0.dp) {
    CLASSIC("classic", "Classic", "Large pictures from edge to edge"),
    CINEMA("cinema", "Cinema", "A large first picture, colours from the video", 12.dp, 12.dp),
    DUSK("dusk", "Dusk", "Calm, with large round cards", 22.dp, 16.dp),
    STUDIO("studio", "Studio", "Compact lists, more videos on one page"),
    GALLERY("gallery", "Gallery", "Two videos next to each other", 12.dp, 12.dp),
    QUIET("quiet", "Quiet", "Flat and plain, without channel pictures", 4.dp, 14.dp);

    /** The softened picture of a video lies behind the pages. */
    val scenic get() = this == CINEMA || this == DUSK || this == STUDIO || this == GALLERY
    companion object { fun of(id: String) = entries.firstOrNull { it.id == id } ?: CLASSIC }
}
val LocalStyle = staticCompositionLocalOf { Style.CLASSIC }
/** Progress bars and other small signs. */
val LocalAccent = staticCompositionLocalOf { Red }

class Paint(val id: String, val title: String, val colour: Color)
/** YouTube's own look is black and white with red signs. The others tint the whole app. */
val paints = listOf(
    Paint("youtube", "Original", Red), Paint("red", "Red", Red), Paint("violet", "Violet", Color(0xFF8B5CF6)), Paint("ocean", "Ocean", Color(0xFF0EA5E9)), Paint("emerald", "Emerald", Color(0xFF10B981)),
    Paint("sunset", "Sunset", Color(0xFFF97316)), Paint("rose", "Rose", Color(0xFFF43F5E)), Paint("gold", "Gold", Color(0xFFEAB308)), Paint("mono", "Mono", Color(0xFF94A3B8)), Paint("green", "Green", Color(0xFF1DB954)),
) + if (Build.VERSION.SDK_INT >= 31) listOf(Paint("wallpaper", "Wallpaper", Color.Unspecified)) else emptyList()

// --- The two settings ---

/** The themes as small drawings of the home page. */
@Composable fun StyleLine() { val now = Style.of(Prefs.style.value); val c = MaterialTheme.colorScheme
    Column { Line("Theme", now.about)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Style.entries.forEach { s -> val on = s == now
                Column(Modifier.width(92.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { Prefs.style.set(s.id) }.semantics { selected = on }.border(2.dp, if (on) c.tertiary else c.outlineVariant, RoundedCornerShape(10.dp)).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Drawing(s); Text(s.title, Modifier.padding(top = 6.dp), if (on) c.tertiary else c.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
@Composable private fun Drawing(s: Style) { val c = MaterialTheme.colorScheme; val accent = LocalAccent.current
    Canvas(Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(6.dp)).background(c.background).border(1.dp, c.outlineVariant, RoundedCornerShape(6.dp))) {
        val u = size.width / 80
        if (s.scenic) drawRect(Brush.verticalGradient(listOf(lerp(c.background, accent, 0.45f), c.background), endY = size.height * 0.6f))
        val picture = lerp(c.background, c.onBackground, 0.25f); val line = lerp(c.background, c.onBackground, 0.4f)
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, k: Color) = drawRoundRect(k, androidx.compose.ui.geometry.Offset(x * u, y * u), androidx.compose.ui.geometry.Size(w * u, h * u), androidx.compose.ui.geometry.CornerRadius(r * u))
        box(6f, 5f, 24f, 4f, 2f, accent)
        when (s) {
            Style.STUDIO -> repeat(5) { n -> val y = 15f + n * 15; box(6f, y, 22f, 12f, 1.5f, picture); box(32f, y + 2, 38f, 2.5f, 1f, line); box(32f, y + 7, 24f, 2f, 1f, picture) }
            Style.GALLERY -> repeat(6) { n -> val x = 6f + n % 2 * 35.5f; val y = 15f + n / 2 * 27; box(x, y, 32.5f, 18f, 2.5f, picture); box(x, y + 20.5f, 24f, 2.5f, 1f, line) }
            Style.CINEMA -> { box(4f, 14f, 72f, 46f, 3f, picture); box(9f, 52f, 40f, 3f, 1f, c.onBackground); box(4f, 65f, 72f, 24f, 3f, picture) }
            else -> { val x = if (s == Style.CLASSIC) 0f else 6f; val r = when (s) { Style.DUSK -> 7f; else -> 0f }
                repeat(2) { n -> val y = 14f + n * 42; box(x, y, 80f - 2 * x, 30f, r, picture); if (s == Style.QUIET) box(6f, y + 33, 40f, 2.5f, 1f, line) else { box(6f, y + 33, 6f, 6f, 3f, picture); box(15f, y + 34, 40f, 2.5f, 1f, line) } } }
        }
    }
}
@Composable fun PaintLine() { val now = Prefs.colour.value; val c = MaterialTheme.colorScheme
    Column { Line("Colour", paints.firstOrNull { it.id == now }?.title ?: "Original")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            paints.forEach { p -> val on = p.id == now
                val k = if (p.colour.isSpecified) p.colour else if (Build.VERSION.SDK_INT >= 31) androidx.compose.ui.res.colorResource(android.R.color.system_accent1_500) else Red
                Column(Modifier.width(66.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { Prefs.colour.set(p.id) }.semantics { selected = on }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // YouTube's own colours: red on black and white.
                    Box(Modifier.size(42.dp).border(2.dp, if (on) c.onSurface else Color.Transparent, CircleShape).padding(5.dp).clip(CircleShape).background(if (p.id == "youtube") Brush.horizontalGradient(0f to c.onBackground, 0.5f to c.onBackground, 0.5f to Red, 1f to Red) else SolidColor(k)), Alignment.Center) { if (on) Icon(Icons.Default.Check, "Chosen", Modifier.size(18.dp), if (p.id == "youtube") Color.Gray else if (k.luminance() > 0.45f) Color.Black else Color.White) }
                    Text(p.title, Modifier.padding(top = 4.dp), if (on) c.onSurface else c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, textAlign = TextAlign.Center)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// --- The picture behind the pages ---

private class Scene(val image: ImageBitmap, val lightest: Float, val glow: Color)
private object Scenes {
    /** The last few pictures, about 60 KB each. */
    private val known = object : LinkedHashMap<String, Scene>(8, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Scene>) = size > 6 }
    fun known(url: String) = synchronized(known) { known[url] }
    suspend fun find(context: android.content.Context, url: String): Scene? = known(url) ?: withContext(Dispatchers.Default) {
        val b = SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(url).size(160).allowHardware(false).build()).image?.toBitmap() ?: return@withContext null
        val small = Bitmap.createScaledBitmap(b, 160, 90, true); val p = IntArray(160 * 90); small.getPixels(p, 0, 160, 0, 0, 160, 90)
        val s = soften(p, 160, 90, 6); Scene(Bitmap.createBitmap(s, 160, 90, Bitmap.Config.ARGB_8888).asImageBitmap(), lightest(s), glow(s)).also { synchronized(known) { known[url] = it } }
    }
}
/** Three passes of a plain average look like a real lens. Works on every Android version, and once per picture is enough. */
internal fun soften(all: IntArray, w: Int, h: Int, radius: Int): IntArray {
    var from = all.copyOf(); var to = IntArray(all.size); val d = 2 * radius + 1
    fun line(start: Int, step: Int, n: Int) { var r = 0; var g = 0; var b = 0
        fun add(i: Int, k: Int) { val p = from[start + i.coerceIn(0, n - 1) * step]; r += k * (p shr 16 and 255); g += k * (p shr 8 and 255); b += k * (p and 255) }
        for (i in -radius..radius) add(i, 1)
        for (i in 0 until n) { to[start + i * step] = (255 shl 24) or (r / d shl 16) or (g / d shl 8) or b / d; add(i + radius + 1, 1); add(i - radius, -1) } }
    repeat(3) { for (y in 0 until h) line(y * w, 1, w); from = to.also { to = from }; for (x in 0 until w) line(x, w, h); from = to.also { to = from } }
    return from
}
/** How light the lightest parts are, from 0 to 1. Single bright points do not count. */
private fun lightest(all: IntArray): Float { val count = IntArray(256); for (p in all) count[((p shr 16 and 255) * 54 + (p shr 8 and 255) * 183 + (p and 255) * 19) shr 8]++
    var left = all.size / 20; for (i in 255 downTo 0) { left -= count[i]; if (left < 0) return i / 255f }; return 0f }

/** The mean colour, with the lively parts counting more, so a red shirt wins over a grey wall. */
private fun glow(all: IntArray): Color { var r = 0f; var g = 0f; var b = 0f; var sum = 0f
    for (n in all.indices step 7) { val p = all[n]; val x = (p shr 16 and 255) / 255f; val y = (p shr 8 and 255) / 255f; val z = (p and 255) / 255f; val w = 0.04f + max(x, max(y, z)) - minOf(x, y, z); r += x * w; g += y * w; b += z * w; sum += w }
    return Color(r / sum, g / sum, b / sum) }
/** The colour of the video shines onto what is below it. */
@Composable fun Glow(id: String, modifier: Modifier) { if (!Prefs.ambient.value) return; val context = LocalContext.current; val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var colour by remember { mutableStateOf(Color.Transparent) }; LaunchedEffect(id) { Scenes.find(context, Pictures.of(id))?.let { colour = it.glow } }
    val now by androidx.compose.animation.animateColorAsState(colour.copy(alpha = if (colour == Color.Transparent) 0f else if (dark) 0.42f else 0.26f), tween(900), label = "glow")
    Canvas(modifier) { drawRect(Brush.verticalGradient(0f to now, 0.4f to now.copy(alpha = now.alpha * 0.45f), 1f to now.copy(alpha = 0f))) }
}

/** The video that is on, or else the first one of the home page. Darkened just enough for white text (lightened in the light mode), and it runs out into the plain colour. */
@Composable fun Backdrop(vm: Vm) { val context = LocalContext.current; val base = MaterialTheme.colorScheme.background; val dark = base.luminance() < 0.5f
    val id = vm.playing.item?.id ?: vm.home.shelves.firstNotNullOfOrNull { s -> s.items.firstOrNull { it.kind == Kind.VIDEO } }?.id
    var scene by remember { mutableStateOf(id?.let { Scenes.known(Pictures.of(it)) }) }
    LaunchedEffect(id) { if (id != null) Scenes.find(context, Pictures.of(id))?.let { scene = it } }
    Crossfade(scene, Modifier.fillMaxSize().clipToBounds(), tween(600), label = "backdrop") { s -> if (s != null) Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }) { // Painted once and kept, instead of three layers in every frame.
        val tall = size.height * 0.62f; val scale = max(size.width / s.image.width, tall / s.image.height); val w = (s.image.width * scale).roundToInt(); val h = (s.image.height * scale).roundToInt()
        drawImage(s.image, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), 0), dstSize = IntSize(w, h), filterQuality = FilterQuality.Low)
        if (dark) drawRect(Color.Black.copy(alpha = 1f - 0.42f / s.lightest.coerceAtLeast(0.42f)))
        val veil = if (dark) 0.3f else 0.72f
        drawRect(Brush.verticalGradient(0f to base.copy(alpha = veil), 0.45f to base.copy(alpha = veil + (1f - veil) * 0.45f), 1f to base, startY = 0f, endY = tall))
    } }
}
