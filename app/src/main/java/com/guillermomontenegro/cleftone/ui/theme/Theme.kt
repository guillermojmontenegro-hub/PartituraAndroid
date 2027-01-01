package com.guillermomontenegro.cleftone.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

enum class ThemeMode(val labelRes: Int) {
    SYSTEM(com.guillermomontenegro.cleftone.R.string.theme_system),
    LIGHT(com.guillermomontenegro.cleftone.R.string.theme_light),
    DARK(com.guillermomontenegro.cleftone.R.string.theme_dark)
}

/** Resuelve si este modo de tema es oscuro, dado el modo del sistema. */
fun ThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

private val LightColors = lightColorScheme(
    primary = Indigo40,
    onPrimary = PaperSurfaceLowest,
    primaryContainer = Indigo90,
    onPrimaryContainer = Indigo10,
    inversePrimary = Indigo80,
    secondary = Teal40,
    onSecondary = PaperSurfaceLowest,
    secondaryContainer = Teal90,
    onSecondaryContainer = Teal10,
    tertiary = Brass40,
    onTertiary = PaperSurfaceLowest,
    tertiaryContainer = Brass90,
    onTertiaryContainer = Brass10,
    background = PaperBackground,
    onBackground = PaperOnSurface,
    surface = PaperSurface,
    onSurface = PaperOnSurface,
    surfaceVariant = PaperSurfaceContainer,
    onSurfaceVariant = PaperOnSurfaceVariant,
    surfaceContainerLowest = PaperSurfaceLowest,
    surfaceContainerLow = PaperSurfaceLow,
    surfaceContainer = PaperSurfaceContainer,
    surfaceContainerHigh = PaperSurfaceHigh,
    surfaceContainerHighest = PaperSurfaceHighest,
    outline = PaperOutline,
    outlineVariant = PaperOutlineVariant,
    scrim = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.32f)
)

private val DarkColors = darkColorScheme(
    primary = Indigo80,
    onPrimary = Indigo20,
    primaryContainer = Indigo30,
    onPrimaryContainer = Indigo90,
    inversePrimary = Indigo40,
    secondary = Teal80,
    onSecondary = Teal20,
    secondaryContainer = Teal30,
    onSecondaryContainer = Teal90,
    tertiary = Brass80,
    onTertiary = Brass20,
    tertiaryContainer = Brass30,
    onTertiaryContainer = Brass90,
    background = InkBackground,
    onBackground = InkOnSurface,
    surface = InkSurface,
    onSurface = InkOnSurface,
    surfaceVariant = InkSurfaceContainer,
    onSurfaceVariant = InkOnSurfaceVariant,
    surfaceContainerLowest = InkBackground,
    surfaceContainerLow = InkSurfaceLow,
    surfaceContainer = InkSurfaceContainer,
    surfaceContainerHigh = InkSurfaceHigh,
    surfaceContainerHighest = InkSurfaceHighest,
    outline = InkOutline,
    outlineVariant = InkOutlineVariant
)

/** Esquinas suaves y consistentes en toda la app. */
val ClefShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ClefTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Color dinámico disponible en Android 12+. La identidad de marca se
    // mantiene por defecto; se puede activar desde MainActivity.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ClefShapes,
        content = content
    )
}
