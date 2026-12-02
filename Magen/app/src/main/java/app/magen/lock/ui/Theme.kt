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
    headlineSmall = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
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

/** The colour the grouped lists sit on: white-ish in light mode, a raised tone in dark mode. */
val ColorScheme.group: Color
    get() = if (background.luminance() > 0.5f) surfaceContainerLowest else surfaceContainerHigh

private fun tonalScheme(seed: Color, container: Color, dark: Boolean): ColorScheme {
    val white = Color.White
    val black = Color(0xFF0B0C10)
    return if (!dark) lightColorScheme(
        primary = seed,
        onPrimary = white,
        primaryContainer = container,
        onPrimaryContainer = lerp(seed, black, 0.7f),
        secondary = lerp(seed, Color(0xFF475569), 0.55f),
        onSecondary = white,
        secondaryContainer = lerp(white, seed, 0.14f),
        onSecondaryContainer = lerp(seed, black, 0.65f),
        tertiary = lerp(seed, Color(0xFF0EA5A4), 0.5f),
        tertiaryContainer = lerp(white, Color(0xFF0EA5A4), 0.16f),
        onTertiaryContainer = Color(0xFF053B3A),
        background = lerp(white, seed, 0.05f),
        onBackground = Color(0xFF14172B),
        surface = lerp(white, seed, 0.05f),
        onSurface = Color(0xFF14172B),
        surfaceVariant = lerp(white, seed, 0.11f),
        onSurfaceVariant = Color(0xFF5A6078),
        surfaceContainerLowest = white,
        surfaceContainerLow = lerp(white, seed, 0.035f),
        surfaceContainer = lerp(white, seed, 0.07f),
        surfaceContainerHigh = lerp(white, seed, 0.10f),
        surfaceContainerHighest = lerp(white, seed, 0.13f),
        outline = Color(0xFF7A8096),
        outlineVariant = lerp(Color(0xFFD9DCE8), seed, 0.12f),
        error = Color(0xFFDC2626),
        errorContainer = Color(0xFFFFE2E0),
        onErrorContainer = Color(0xFF5C0A0A),
    ) else darkColorScheme(
        primary = seed,
        onPrimary = lerp(black, seed, 0.12f),
        primaryContainer = container,
        onPrimaryContainer = lerp(white, seed, 0.2f),
        secondary = lerp(seed, Color(0xFFB6BDD0), 0.5f),
        secondaryContainer = lerp(black, seed, 0.28f),
        onSecondaryContainer = lerp(white, seed, 0.2f),
        tertiary = lerp(seed, Color(0xFF2DD4BF), 0.5f),
        tertiaryContainer = lerp(black, Color(0xFF2DD4BF), 0.2f),
        onTertiaryContainer = Color(0xFFBFF5EC),
        background = lerp(black, seed, 0.05f),
        onBackground = Color(0xFFE8EAF6),
        surface = lerp(black, seed, 0.05f),
        onSurface = Color(0xFFE8EAF6),
        surfaceVariant = lerp(black, seed, 0.16f),
        onSurfaceVariant = Color(0xFFA9AFC6),
        surfaceContainerLowest = lerp(black, seed, 0.03f),
        surfaceContainerLow = lerp(black, seed, 0.07f),
        surfaceContainer = lerp(black, seed, 0.10f),
        surfaceContainerHigh = lerp(black, seed, 0.14f),
        surfaceContainerHighest = lerp(black, seed, 0.18f),
        outline = Color(0xFF8B91A8),
        outlineVariant = lerp(Color(0xFF2B3040), seed, 0.14f),
        error = Color(0xFFF87171),
        errorContainer = Color(0xFF5C1A1A),
        onErrorContainer = Color(0xFFFFD9D6),
    )
}

/** Accent colours: name (Hebrew), name (English), light primary, light container, dark primary, dark container. */
class Accent(val he: String, val en: String, val light: Color, val lightContainer: Color, val dark: Color, val darkContainer: Color)

val ACCENTS = listOf(
    Accent("סגול־אינדיגו", "Indigo", Color(0xFF4F46E5), Color(0xFFE0E7FF), Color(0xFF8B93FF), Color(0xFF2B2E63)),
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
