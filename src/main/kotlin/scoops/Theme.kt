package scoops

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Status colours, defined once. Error uses the theme's error colour. */
object StatusColors {
    val ok = Color(0xFF2E7D32)
    /** Dark amber, readable on the light surfaces. */
    val warning = Color(0xFF8A5A00)
    val selectedRow = Color(0xFFFFF8E1)
}

private val ScoopsLight = lightColorScheme(
    primary = Color(0xFF3949AB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDEE0FF),
    onPrimaryContainer = Color(0xFF00105C),
    inversePrimary = Color(0xFFBAC3FF),
    secondary = Color(0xFFFFB300),
    onSecondary = Color(0xFF2B1700),
    secondaryContainer = Color(0xFFFFE082),
    onSecondaryContainer = Color(0xFF3E2723),
    tertiary = Color(0xFF5C6BC0),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE0E3FF),
    onTertiaryContainer = Color(0xFF14204F),
    background = Color(0xFFFBF8FF),
    onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE3E1EC),
    onSurfaceVariant = Color(0xFF46464F),
    surfaceTint = Color(0xFF3949AB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F2FA),
    surfaceContainer = Color(0xFFEFEDF4),
    surfaceContainerHigh = Color(0xFFEAE7EF),
    surfaceContainerHighest = Color(0xFFE4E1E9),
    outline = Color(0xFF767680),
    outlineVariant = Color(0xFFC6C5D0),
)

/** Indigo + Amber, light only. */
@Composable
fun ScoopsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ScoopsLight, content = content)
}
