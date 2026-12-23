package io.github.leonhardweiler.diffusion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.leonhardweiler.diffusion.MyApp
import io.github.leonhardweiler.diffusion.R

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B4ED8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBE5FE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF52525B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4D4D8),
    onSecondaryContainer = Color(0xFF18181B),
    tertiary = Color(0xFF973C00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C6),
    onTertiaryContainer = Color(0xFF7B3306),
    error = Color(0xFFC10007),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCEBEC),
    onErrorContainer = Color(0xFF9F0712),
    background = Color(0xFFFCFCFC),
    onBackground = Color(0xFF27272A),
    surface = Color(0xFFFCFCFC),
    onSurface = Color(0xFF27272A),
    surfaceVariant = Color(0xFFE4E4E7),
    onSurfaceVariant = Color(0xFF56565F),
    surfaceTint = Color(0xFF1B4ED8),
    inverseSurface = Color(0xFF27272A),
    inverseOnSurface = Color(0xFFFCFCFC),
    inversePrimary = Color(0xFF8FB0FF),
    outline = Color(0xFF71717B),
    outlineVariant = Color(0xFFE4E4E7),
    scrim = Color(0xFF000000),
    surfaceDim = Color(0xFFE4E4E7),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F8F9),
    surfaceContainer = Color(0xFFF4F4F5),
    surfaceContainerHigh = Color(0xFFF1F1F3),
    surfaceContainerHighest = Color(0xFFE4E4E7),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7DA2FF),
    onPrimary = Color(0xFF0A0A0A),
    primaryContainer = Color(0xFF1B2E63),
    onPrimaryContainer = Color(0xFFDBE5FE),
    secondary = Color(0xFFA3A3A3),
    onSecondary = Color(0xFF0A0A0A),
    secondaryContainer = Color(0xFF323436),
    onSecondaryContainer = Color(0xFFF5F5F5),
    tertiary = Color(0xFFFFB900),
    onTertiary = Color(0xFF0A0A0A),
    tertiaryContainer = Color(0xFF312108),
    onTertiaryContainer = Color(0xFFFFD230),
    error = Color(0xFFFF6467),
    onError = Color(0xFF0A0A0A),
    errorContainer = Color(0xFF301214),
    onErrorContainer = Color(0xFFFF9A9C),
    background = Color(0xFF0A0A0A),
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF0A0A0A),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF242526),
    onSurfaceVariant = Color(0xFFA3A3A3),
    surfaceTint = Color(0xFF7DA2FF),
    inverseSurface = Color(0xFFF5F5F5),
    inverseOnSurface = Color(0xFF0A0A0A),
    inversePrimary = Color(0xFF1B4ED8),
    outline = Color(0xFF818181),
    outlineVariant = Color(0xFF2A2B2C),
    scrim = Color(0xFF000000),
    surfaceDim = Color(0xFF0A0A0A),
    surfaceBright = Color(0xFF2A2B2C),
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = Color(0xFF111111),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1A1B1B),
    surfaceContainerHighest = Color(0xFF242526),
)

@Composable
fun DiffusionTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        shapes = Shape,
        content = content
    )
}

enum class Theme {
    SYSTEM,
    LIGHT,
    DARK;

    override fun toString(): String {
        val resource = when (this) {
            SYSTEM -> R.string.system_theme
            LIGHT -> R.string.light_theme
            DARK -> R.string.dark_theme
        }
        return MyApp.appModule.uiHelper.getString(resource)
    }
}
