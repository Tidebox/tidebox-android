package dev.tidebox.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tidebox.app.R
import dev.tidebox.app.core.ThemeSync

// Fallback palette (Android 10/11, no Material You): a lagoon teal with a warm
// amber accent, tuned by hand on the Material tone scale (tones 40/90 light,
// 80/30 dark) so it reads as Tidebox rather than the stock blue.

private val LightColors = lightColorScheme(
    primary = Color(0xFF006A71),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9DF0F8),
    onPrimaryContainer = Color(0xFF002022),
    inversePrimary = Color(0xFF81D4DC),
    secondary = Color(0xFF4A6365),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8EA),
    onSecondaryContainer = Color(0xFF051F21),
    tertiary = Color(0xFF835414),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDDB7),
    onTertiaryContainer = Color(0xFF2A1700),
    background = Color(0xFFF4FBFB),
    onBackground = Color(0xFF161D1D),
    surface = Color(0xFFF4FBFB),
    onSurface = Color(0xFF161D1D),
    surfaceVariant = Color(0xFFDAE4E5),
    onSurfaceVariant = Color(0xFF3F4949),
    surfaceTint = Color(0xFF006A71),
    inverseSurface = Color(0xFF2B3232),
    inverseOnSurface = Color(0xFFECF2F2),
    outline = Color(0xFF6F7979),
    outlineVariant = Color(0xFFBEC8C9),
    surfaceBright = Color(0xFFF4FBFB),
    surfaceDim = Color(0xFFD5DBDB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5F5),
    surfaceContainer = Color(0xFFE9EFEF),
    surfaceContainerHigh = Color(0xFFE3E9E9),
    surfaceContainerHighest = Color(0xFFDDE4E4),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF81D4DC),
    onPrimary = Color(0xFF00363A),
    primaryContainer = Color(0xFF004F54),
    onPrimaryContainer = Color(0xFF9DF0F8),
    inversePrimary = Color(0xFF006A71),
    secondary = Color(0xFFB0CCCE),
    onSecondary = Color(0xFF1B3437),
    secondaryContainer = Color(0xFF324B4D),
    onSecondaryContainer = Color(0xFFCCE8EA),
    tertiary = Color(0xFFF9BA6E),
    onTertiary = Color(0xFF472A00),
    tertiaryContainer = Color(0xFF653E00),
    onTertiaryContainer = Color(0xFFFFDDB7),
    background = Color(0xFF0E1415),
    onBackground = Color(0xFFDDE4E4),
    surface = Color(0xFF0E1415),
    onSurface = Color(0xFFDDE4E4),
    surfaceVariant = Color(0xFF3F4949),
    onSurfaceVariant = Color(0xFFBEC8C9),
    surfaceTint = Color(0xFF81D4DC),
    inverseSurface = Color(0xFFDDE4E4),
    inverseOnSurface = Color(0xFF2B3232),
    outline = Color(0xFF899393),
    outlineVariant = Color(0xFF3F4949),
    surfaceBright = Color(0xFF343A3B),
    surfaceDim = Color(0xFF0E1415),
    surfaceContainerLowest = Color(0xFF090F10),
    surfaceContainerLow = Color(0xFF161D1D),
    surfaceContainer = Color(0xFF1A2121),
    surfaceContainerHigh = Color(0xFF252B2B),
    surfaceContainerHighest = Color(0xFF303636),
)

/** Outfit (OFL, bundled as a variable font): the voice of titles and headings. */
private fun outfit(weight: Int) = Font(
    R.font.outfit_variable,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val DisplayFamily = FontFamily(outfit(400), outfit(500), outfit(600), outfit(700))

private fun Typography.expressive(): Typography {
    fun TextStyle.display(weight: Int, tracking: Float = -0.01f) =
        copy(fontFamily = DisplayFamily, fontWeight = FontWeight(weight), letterSpacing = tracking.em)
    return copy(
        displayLarge = displayLarge.display(500, -0.02f),
        displayMedium = displayMedium.display(500, -0.02f),
        displaySmall = displaySmall.display(500),
        headlineLarge = headlineLarge.display(600),
        headlineMedium = headlineMedium.display(600),
        headlineSmall = headlineSmall.display(600),
        titleLarge = titleLarge.display(600, 0f),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Rounder than the baseline: small chips stay crisp, containers get soft and generous. */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * True when the system "Remove animations" setting (animator duration scale 0)
 * is on. Finite Compose animations already follow that scale; this flag turns
 * off the looping and decorative ones (empty-state illustrations, shimmer,
 * staggered entrances) that would otherwise spin or jump.
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * Whether the app is dark for an account theme of [ThemeSync]: light and dark
 * are fixed, "system" follows the phone's dark mode.
 */
@Composable
fun isDarkTheme(mode: String): Boolean = when (mode) {
    ThemeSync.LIGHT -> false
    ThemeSync.DARK -> true
    else -> isSystemInDarkTheme()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TideboxTheme(dark: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Always the Tidebox palette, never the wallpaper colours (dynamic
    // colour): the app looks like the web app on every phone.
    val colors: ColorScheme = if (dark) DarkColors else LightColors
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val typography = remember { Typography().expressive() }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.expressive(),
            shapes = ExpressiveShapes,
            typography = typography,
            content = content,
        )
    }
}

/** Large titles of the collapsing top bars. */
val LargeTitleStyle: TextStyle
    @Composable get() = androidx.compose.material3.MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp)
