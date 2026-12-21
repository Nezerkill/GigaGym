package ru.gigagym.app.ui.theme

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import ru.gigagym.app.data.model.ThemeMode

// Светлая схема: спокойный «каменный» фон, чистые белые карточки и глубокий хвойный акцент.
private val LightColors = lightColorScheme(
    primary = Color(0xFF146348),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3F0E3),
    onPrimaryContainer = Color(0xFF082B1E),
    secondary = Color(0xFF475D52),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCEBE3),
    onSecondaryContainer = Color(0xFF0E2319),
    tertiary = Color(0xFF8A5D00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFE7B8),
    onTertiaryContainer = Color(0xFF2B1C00),
    error = Color(0xFFB42318),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFEFF4F0),
    onBackground = Color(0xFF121915),
    surface = Color(0xFFEFF4F0),
    onSurface = Color(0xFF121915),
    surfaceVariant = Color(0xFFDCE5DF),
    onSurfaceVariant = Color(0xFF48544D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF8FBF9),
    surfaceContainerHigh = Color(0xFFE6EEE8),
    surfaceContainerHighest = Color(0xFFDCE6DF),
    outline = Color(0xFF6E7A73),
    outlineVariant = Color(0xFFD0DBD3),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7AD3AE),
    onPrimary = Color(0xFF032C1D),
    primaryContainer = Color(0xFF133D2E),
    onPrimaryContainer = Color(0xFFCCF4E2),
    secondary = Color(0xFFAEC7BA),
    onSecondary = Color(0xFF1B3126),
    secondaryContainer = Color(0xFF23362D),
    onSecondaryContainer = Color(0xFFD5EBE0),
    tertiary = Color(0xFFE8C26A),
    onTertiary = Color(0xFF412D00),
    tertiaryContainer = Color(0xFF4F3800),
    onTertiaryContainer = Color(0xFFFFE4A8),
    error = Color(0xFFFF8E84),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF7A1717),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0B100E),
    onBackground = Color(0xFFE4ECE7),
    surface = Color(0xFF0B100E),
    onSurface = Color(0xFFE4ECE7),
    surfaceVariant = Color(0xFF334039),
    onSurfaceVariant = Color(0xFFA7B5AD),
    surfaceContainerLowest = Color(0xFF070B09),
    surfaceContainerLow = Color(0xFF151D19),
    surfaceContainer = Color(0xFF121916),
    surfaceContainerHigh = Color(0xFF1E2823),
    surfaceContainerHighest = Color(0xFF28342E),
    outline = Color(0xFF7D8B83),
    outlineVariant = Color(0xFF2B3932),
)

private val BaseTypography = Typography()

private val AppTypography = Typography(
    displaySmall = BaseTypography.displaySmall.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum",
    ),
    titleLarge = BaseTypography.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = BaseTypography.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 20.sp),
    bodySmall = BaseTypography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = BaseTypography.labelLarge.copy(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = BaseTypography.labelMedium.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum",
    ),
)

private val AppShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
)

@SuppressLint("ContextCastToActivity") // контекст темы всегда приходит из Activity.
@Composable
fun GigaGymTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    /**
     * Материал You на Android 12+. По умолчанию выключен: фирменная зелёная
     * палитра — часть бренда, а ThemeMode отвечает только за светлую/тёмную.
     */
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val activity = context as? Activity
    if (activity != null) {
        SideEffect {
            val window = activity.window
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}