package com.soorajux.migrainelog.ui

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.soorajux.migrainelog.R

/*
 * Light hurts during a migraine, so nothing here is pure white, not even in the light
 * theme, and the attack form always uses the dim one, whatever the phone is set to.
 *
 * Colour has a job: green (primary) is the record you keep, amber (tertiary) is pain.
 * Text on every background below has a contrast of at least 4.5 to 1.
 */
private val Dim = darkColorScheme(
    background = Color(0xFF141B1F), surface = Color(0xFF141B1F),
    surfaceContainerLowest = Color(0xFF10161A), surfaceContainerLow = Color(0xFF192126),
    surfaceContainer = Color(0xFF1D262B), surfaceContainerHigh = Color(0xFF232D33),
    surfaceContainerHighest = Color(0xFF28333A), surfaceVariant = Color(0xFF28333A),
    onBackground = Color(0xFFD3DBDD), onSurface = Color(0xFFD3DBDD), onSurfaceVariant = Color(0xFF9DABB0),
    primary = Color(0xFF8FBDB7), onPrimary = Color(0xFF10211F),
    primaryContainer = Color(0xFF2A4644), onPrimaryContainer = Color(0xFFC7E0DC),
    secondary = Color(0xFF8FBDB7), onSecondary = Color(0xFF10211F),
    secondaryContainer = Color(0xFF2A4644), onSecondaryContainer = Color(0xFFC7E0DC),
    tertiary = Color(0xFFDDAF78), onTertiary = Color(0xFF2B1C08),
    tertiaryContainer = Color(0xFF46341C), onTertiaryContainer = Color(0xFFF0D5AE),
    inverseSurface = Color(0xFF3A474F), inverseOnSurface = Color(0xFFE1E7E8), inversePrimary = Color(0xFFA9D1CB),
    outline = Color(0xFF73828A), outlineVariant = Color(0xFF36434A), error = Color(0xFFE0A79B),
)
private val Day = lightColorScheme(
    background = Color(0xFFDDE4E1), surface = Color(0xFFDDE4E1),
    surfaceContainerLowest = Color(0xFFEFF3F0), surfaceContainerLow = Color(0xFFE4EAE7),
    surfaceContainer = Color(0xFFEAEFEC), surfaceContainerHigh = Color(0xFFE6ECE9),
    surfaceContainerHighest = Color(0xFFD2DBD7), surfaceVariant = Color(0xFFD2DBD7),
    onBackground = Color(0xFF1A2829), onSurface = Color(0xFF1A2829), onSurfaceVariant = Color(0xFF46575A),
    primary = Color(0xFF1F5A57), onPrimary = Color(0xFFF1F6F3),
    primaryContainer = Color(0xFFB9D5CF), onPrimaryContainer = Color(0xFF0F3B39),
    secondary = Color(0xFF1F5A57), onSecondary = Color(0xFFF1F6F3),
    secondaryContainer = Color(0xFFB9D5CF), onSecondaryContainer = Color(0xFF0F3B39),
    tertiary = Color(0xFF94540F), onTertiary = Color(0xFFFBF1E4),
    tertiaryContainer = Color(0xFFEBCFA3), onTertiaryContainer = Color(0xFF3D2407),
    inverseSurface = Color(0xFF24393A), inverseOnSurface = Color(0xFFE6EDEA), inversePrimary = Color(0xFF9CCBC4),
    outline = Color(0xFF66777A), outlineVariant = Color(0xFFB9C5C2), error = Color(0xFF8A3527),
)

/** Atkinson Hyperlegible Next: drawn so that letters and numbers are hard to mix up. */
private val Legible = FontFamily(
    Font(R.font.hyperlegible_regular, FontWeight.Normal),
    Font(R.font.hyperlegible_semibold, FontWeight.SemiBold),
    Font(R.font.hyperlegible_bold, FontWeight.Bold),
)
private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = Legible, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp,
    fontFeatureSettings = "tnum")          // numbers of equal width, so columns line up

private val Type = Typography().let { m ->
    m.copy(
        displayLarge = m.displayLarge.copy(fontFamily = Legible), displayMedium = m.displayMedium.copy(fontFamily = Legible),
        displaySmall = m.displaySmall.copy(fontFamily = Legible), headlineLarge = m.headlineLarge.copy(fontFamily = Legible),
        headlineMedium = type(30, 36, FontWeight.Bold), headlineSmall = type(24, 30, FontWeight.Bold),
        titleLarge = type(21, 28, FontWeight.Bold), titleMedium = type(18, 24, FontWeight.SemiBold),
        titleSmall = type(16, 22, FontWeight.SemiBold),
        bodyLarge = type(17, 25), bodyMedium = type(16, 23), bodySmall = type(14, 20),
        labelLarge = type(17, 22, FontWeight.SemiBold), labelMedium = type(14, 18, FontWeight.SemiBold),
        labelSmall = type(13, 16, FontWeight.SemiBold),
    )
}

@Composable
fun LogTheme(dim: Boolean, content: @Composable () -> Unit) {
    val view = LocalView.current
    // Keep the clock and battery icons at the top readable on either background.
    SideEffect {
        (view.context as? Activity)?.window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !dim
            WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars = !dim
        }
    }
    MaterialTheme(colorScheme = if (dim) Dim else Day, typography = Type, content = content)
}
