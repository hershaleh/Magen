package app.magen.lock.ui

import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Typography
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
)

val HeroBrush: Brush
    get() = if (app.magen.lock.ExtrasStore.accent == 0) Brush.linearGradient(listOf(Color(0xFF4F46E5), Color(0xFF7C3AED), Color(0xFF0EA5A4)))
    else ACCENTS[app.magen.lock.ExtrasStore.accent.coerceIn(0, ACCENTS.lastIndex)].let { Brush.linearGradient(listOf(it.light, it.dark.copy(alpha = 0.85f), it.light)) }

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
    MaterialTheme(
        colorScheme = ACCENTS[app.magen.lock.ExtrasStore.accent.coerceIn(0, ACCENTS.lastIndex)].let { a ->
            if (darkTheme) Dark.copy(primary = a.dark, primaryContainer = a.darkContainer, tertiary = a.dark)
            else Light.copy(primary = a.light, primaryContainer = a.lightContainer, onPrimaryContainer = a.light.copy(alpha = 1f).let { Color(0xFF14172B) }, tertiary = a.light)
        },
        typography = MagenTypography,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
