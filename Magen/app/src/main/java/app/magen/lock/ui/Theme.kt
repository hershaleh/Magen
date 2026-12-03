package app.magen.lock.ui

import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Typography
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF0F9F8F),
    tertiary = Color(0xFF7C3AED),
    background = Color.White,
    onBackground = Color(0xFF14172B),
    surface = Color.White,
    onSurface = Color(0xFF14172B),
    surfaceVariant = Color(0xFFEEF0F8),
    onSurfaceVariant = Color(0xFF5A6078),
    outlineVariant = Color(0xFFDDE1EE),
    error = Color(0xFFDC2626),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8B93FF),
    onPrimary = Color(0xFF14123F),
    primaryContainer = Color(0xFF2B2E63),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFF2DD4BF),
    tertiary = Color(0xFFB794F6),
    background = Color(0xFF0E1120),
    onBackground = Color(0xFFE8EAF6),
    surface = Color(0xFF171B2E),
    onSurface = Color(0xFFE8EAF6),
    surfaceVariant = Color(0xFF212640),
    onSurfaceVariant = Color(0xFFA3A9C4),
    outlineVariant = Color(0xFF2E3454),
    error = Color(0xFFF87171),
)

private val MagenTypography = Typography(
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Medium),
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Medium),
    headlineSmall = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Normal),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Normal),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

/** The hero gradient, taken from the current colour scheme so it follows the accent and Material You. */
val HeroBrush: Brush
    @Composable get() {
        val p = MaterialTheme.colorScheme.primary
        return Brush.linearGradient(listOf(p, lerp(p, Color(0xFF0EA5A4), 0.45f), lerp(p, MaterialTheme.colorScheme.tertiary, 0.5f)))
    }

/** Index of the "colours from the wallpaper" choice; it exists only on Android 12 and later. */
val DYNAMIC_ACCENT = 6

/** The accent index that means "the colour the person picked by hand". */
const val CUSTOM_ACCENT = 7

/** The colour the grouped lists sit on: white-ish in light mode, a raised tone in dark mode. */
val ColorScheme.group: Color
    get() = if (background.luminance() > 0.5f) surfaceContainerLow else surfaceContainer

private fun tonalScheme(seed: Color, container: Color, dark: Boolean): ColorScheme {
    val white = Color.White
    // Neutrals follow Google's own app surfaces (Gmail, Drive, Home): cool grey, almost no tint.
    return if (!dark) lightColorScheme(
        primary = seed,
        onPrimary = white,
        primaryContainer = container,
        onPrimaryContainer = lerp(seed, Color.Black, 0.65f),
        secondary = Color(0xFF444746),
        onSecondary = white,
        secondaryContainer = Color(0xFFC2E7FF).let { lerp(it, container, 0.5f) },
        onSecondaryContainer = lerp(seed, Color.Black, 0.65f),
        tertiary = Color(0xFF146C2E),
        tertiaryContainer = Color(0xFFC4EED0),
        onTertiaryContainer = Color(0xFF072711),
        background = Color(0xFFF8FAFD),
        onBackground = Color(0xFF1F1F1F),
        surface = Color(0xFFF8FAFD),
        onSurface = Color(0xFF1F1F1F),
        surfaceVariant = Color(0xFFE1E3E1),
        onSurfaceVariant = Color(0xFF444746),
        surfaceContainerLowest = white,
        surfaceContainerLow = Color(0xFFF8FAFD),
        surfaceContainer = Color(0xFFF0F4F9),
        surfaceContainerHigh = Color(0xFFE9EEF6),
        surfaceContainerHighest = Color(0xFFDDE3EA),
        outline = Color(0xFF747775),
        outlineVariant = Color(0xFFC4C7C5),
        error = Color(0xFFB3261E),
        errorContainer = Color(0xFFF9DEDC),
        onErrorContainer = Color(0xFF410E0B),
    ) else darkColorScheme(
        primary = seed,
        onPrimary = lerp(Color.Black, seed, 0.2f),
        primaryContainer = container,
        onPrimaryContainer = lerp(white, seed, 0.25f),
        secondary = Color(0xFFC4C7C5),
        secondaryContainer = Color(0xFF004A77).let { lerp(it, container, 0.5f) },
        onSecondaryContainer = lerp(white, seed, 0.25f),
        tertiary = Color(0xFF6DD58C),
        tertiaryContainer = Color(0xFF0F5223),
        onTertiaryContainer = Color(0xFFC4EED0),
        background = Color(0xFF131314),
        onBackground = Color(0xFFE3E3E3),
        surface = Color(0xFF131314),
        onSurface = Color(0xFFE3E3E3),
        surfaceVariant = Color(0xFF444746),
        onSurfaceVariant = Color(0xFFC4C7C5),
        surfaceContainerLowest = Color(0xFF0E0E0F),
        surfaceContainerLow = Color(0xFF1B1B1C),
        surfaceContainer = Color(0xFF1E1F20),
        surfaceContainerHigh = Color(0xFF282A2C),
        surfaceContainerHighest = Color(0xFF333537),
        outline = Color(0xFF8E918F),
        outlineVariant = Color(0xFF444746),
        error = Color(0xFFF2B8B5),
        errorContainer = Color(0xFF601410),
        onErrorContainer = Color(0xFFF9DEDC),
    )
}

/** Accent colours: name (Hebrew), name (English), light primary, light container, dark primary, dark container. */
class Accent(val he: String, val en: String, val light: Color, val lightContainer: Color, val dark: Color, val darkContainer: Color)

val ACCENTS = listOf(
    Accent("כחול גוגל", "Google blue", Color(0xFF0B57D0), Color(0xFFD3E3FD), Color(0xFFA8C7FA), Color(0xFF0842A0)),
    Accent("ירוק־טורקיז", "Teal", Color(0xFF0F766E), Color(0xFFCCFBF1), Color(0xFF2DD4BF), Color(0xFF134E4A)),
    Accent("כחול", "Blue", Color(0xFF1D4ED8), Color(0xFFDBEAFE), Color(0xFF7FA8FF), Color(0xFF1E3A8A)),
    Accent("ירוק", "Green", Color(0xFF15803D), Color(0xFFDCFCE7), Color(0xFF4ADE80), Color(0xFF14532D)),
    Accent("כתום", "Orange", Color(0xFFC2410C), Color(0xFFFFEDD5), Color(0xFFFB923C), Color(0xFF7C2D12)),
    Accent("ורוד", "Rose", Color(0xFFBE185D), Color(0xFFFCE7F3), Color(0xFFF472B6), Color(0xFF831843)),
)

@Composable
fun MagenTheme(content: @Composable () -> Unit) {
    val darkTheme = when (SpecUiPreferences.themeMode) {
        0 -> false
        1 -> true
        else -> isSystemInDarkTheme()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val choice = app.magen.lock.ExtrasStore.accent
    val scheme = if (choice == DYNAMIC_ACCENT && android.os.Build.VERSION.SDK_INT >= 31) {
        val d = if (darkTheme) androidx.compose.material3.dynamicDarkColorScheme(context) else androidx.compose.material3.dynamicLightColorScheme(context)
        d.copy(background = d.surfaceContainerLow, surface = d.surfaceContainerLow)
    } else if (choice == CUSTOM_ACCENT) {
        val seed = Color(app.magen.lock.ExtrasStore.customAccent)
        if (darkTheme) tonalScheme(lerp(seed, Color.White, 0.4f), lerp(seed, Color.Black, 0.6f), true)
        else tonalScheme(seed, lerp(seed, Color.White, 0.85f), false)
    } else {
        val a = ACCENTS[choice.coerceIn(0, ACCENTS.lastIndex)]
        if (darkTheme) tonalScheme(a.dark, a.darkContainer, true) else tonalScheme(a.light, a.lightContainer, false)
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = MagenTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp),
            extraLarge = RoundedCornerShape(36.dp),
        ),
        content = content,
    )
}
