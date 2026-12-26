package app.vidora.ui

import android.app.Activity
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.isUnspecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.vidora.Prefs

val Red = Color(0xFFFF0033)
private val light = lightColorScheme(
    primary = Color(0xFF0F0F0F), onPrimary = Color.White, background = Color.White, onBackground = Color(0xFF0F0F0F), surface = Color.White, onSurface = Color(0xFF0F0F0F),
    surfaceVariant = Color(0xFFF2F2F2), onSurfaceVariant = Color(0xFF606060), secondaryContainer = Color(0xFFE5E5E5), onSecondaryContainer = Color(0xFF0F0F0F), outlineVariant = Color(0xFFE5E5E5), outline = Color(0xFFCCCCCC),
    surfaceContainer = Color.White, surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFF2F2F2), inverseSurface = Color(0xFF212121), inverseOnSurface = Color.White, inversePrimary = Color(0xFF3EA6FF), tertiary = Color(0xFF065FD4), surfaceTint = Color.Transparent, error = Color(0xFFC00020),
)
private fun dark(ground: Color, raised: Color) = darkColorScheme(
    primary = Color(0xFFF1F1F1), onPrimary = Color(0xFF0F0F0F), background = ground, onBackground = Color(0xFFF1F1F1), surface = ground, onSurface = Color(0xFFF1F1F1),
    surfaceVariant = Color(0xFF272727), onSurfaceVariant = Color(0xFFAAAAAA), secondaryContainer = Color(0xFF3F3F3F), onSecondaryContainer = Color(0xFFF1F1F1), outlineVariant = Color(0xFF303030), outline = Color(0xFF505050),
    surfaceContainer = raised, surfaceContainerLow = raised, surfaceContainerHigh = raised, surfaceContainerHighest = Color(0xFF303030), inverseSurface = Color(0xFFF1F1F1), inverseOnSurface = Color(0xFF0F0F0F), inversePrimary = Color(0xFF065FD4), tertiary = Color(0xFF3EA6FF), surfaceTint = Color.Transparent, error = Color(0xFFFF6B81),
)
private val normal = dark(Color(0xFF0F0F0F), Color(0xFF212121))
private val black = dark(Color.Black, Color(0xFF181818))

@Composable fun isDark(): Boolean { val t by Prefs.theme.flow.collectAsState(); return when (t) { "light" -> false; "dark", "black" -> true; else -> isSystemInDarkTheme() } }

/** YouTube's greys with some of the colour in them. */
private fun tinted(seed: Color, dark: Boolean, black: Boolean): ColorScheme { if (dark) {
    val bg = if (black) Color.Black else lerp(Color(0xFF0E0E12), seed, 0.05f)
    fun up(f: Float) = lerp(bg, lerp(Color.White, seed, 0.4f), f)
    // Red turns pink when it is mixed with white.
    val main = lerp(seed, Color.White, if (seed == Red) 0.06f else 0.25f)
    return normal.copy(primary = main, onPrimary = if (main.luminance() > 0.3f) Color.Black else Color.White, background = bg, surface = bg, surfaceVariant = up(0.13f), secondaryContainer = lerp(bg, seed, 0.35f), onSecondaryContainer = Color.White, outlineVariant = up(0.16f), outline = up(0.3f),
        surfaceContainer = up(0.09f), surfaceContainerLow = up(0.09f), surfaceContainerHigh = up(0.09f), surfaceContainerHighest = up(0.16f), tertiary = lerp(seed, Color.White, 0.3f))
} else {
    val bg = lerp(Color.White, seed, 0.03f)
    fun up(f: Float) = lerp(bg, seed, f)
    val main = lerp(seed, Color.Black, 0.35f)
    return light.copy(primary = main, onPrimary = Color.White, background = bg, surface = bg, surfaceVariant = up(0.12f), secondaryContainer = up(0.2f), onSecondaryContainer = Color.Black, outlineVariant = up(0.18f), outline = up(0.4f),
        surfaceContainer = bg, surfaceContainerLow = bg, surfaceContainerHigh = bg, surfaceContainerHighest = up(0.12f), tertiary = lerp(seed, Color.Black, 0.4f))
} }

@Composable fun AppTheme(content: @Composable () -> Unit) {
    val choice by Prefs.theme.flow.collectAsState()
    val dark = isDark(); val view = LocalView.current
    SideEffect { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).run { isAppearanceLightNavigationBars = !dark } } }
    val style = Style.of(Prefs.style.value); val paint = paints.firstOrNull { it.id == Prefs.colour.value } ?: paints[0]; val wall = if (Build.VERSION.SDK_INT >= 31) androidx.compose.ui.res.colorResource(android.R.color.system_accent1_500) else Red
    val base = remember(dark, choice, paint, wall) { when {
        paint.id == "youtube" -> if (!dark) light else if (choice == "black") black else normal
        paint.colour.isUnspecified -> tinted(wall, dark, choice == "black")
        else -> tinted(paint.colour, dark, choice == "black")
    } }
    // Buttons and fields let the picture behind them shine through a little.
    val scheme = remember(base, style) { if (style.scenic) base.copy(surfaceVariant = base.onSurface.copy(alpha = if (dark) 0.13f else 0.08f)) else base }
    CompositionLocalProvider(LocalStyle provides style, LocalAccent provides if (paint.id == "youtube" || paint.colour == Red) Red else if (dark) scheme.primary else lerp(scheme.primary, Color.White, 0.2f)) { MaterialTheme(scheme, typography = Typography(
        headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp), titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.35).sp), titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.1).sp), titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp), bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp), bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp), labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium), labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium), labelSmall = TextStyle(fontSize = 10.5.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
    ), content = content) }
}
