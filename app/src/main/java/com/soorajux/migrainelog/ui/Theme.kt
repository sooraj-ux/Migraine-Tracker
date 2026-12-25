package com.soorajux.migrainelog.ui

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/*
 * Light hurts during a migraine, so the dark palette stays dim: no pure white, no
 * saturated red. The attack form always uses it, whatever the phone is set to.
 */
private val Dim = darkColorScheme(
    background = Color(0xFF171B22), surface = Color(0xFF171B22),
    surfaceContainer = Color(0xFF202730), surfaceContainerHigh = Color(0xFF2A333E),
    surfaceContainerHighest = Color(0xFF323C48), surfaceVariant = Color(0xFF2A333E),
    onBackground = Color(0xFFD6DCE4), onSurface = Color(0xFFD6DCE4), onSurfaceVariant = Color(0xFFA3AEBB),
    primary = Color(0xFF9CC3C0), onPrimary = Color(0xFF12211F),
    primaryContainer = Color(0xFF2C4644), onPrimaryContainer = Color(0xFFCBE3E1),
    secondaryContainer = Color(0xFF2C4644), onSecondaryContainer = Color(0xFFCBE3E1),
    tertiary = Color(0xFFE3B98A), onTertiary = Color(0xFF2A1C0B),
    outline = Color(0xFF6E7A88), outlineVariant = Color(0xFF39434F), error = Color(0xFFE0A79B),
)
private val Day = lightColorScheme(
    background = Color(0xFFF2F5F5), surface = Color(0xFFF2F5F5),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFE6ECEC),
    surfaceContainerHighest = Color(0xFFDDE5E5), surfaceVariant = Color(0xFFE6ECEC),
    onBackground = Color(0xFF1E272C), onSurface = Color(0xFF1E272C), onSurfaceVariant = Color(0xFF536068),
    primary = Color(0xFF2B625F), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCFE4E2), onPrimaryContainer = Color(0xFF14403D),
    secondaryContainer = Color(0xFFCFE4E2), onSecondaryContainer = Color(0xFF14403D),
    tertiary = Color(0xFF8A5316), onTertiary = Color(0xFFFFFFFF),
    outline = Color(0xFF75828A), outlineVariant = Color(0xFFCBD4D6), error = Color(0xFF8C3B2C),
)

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
    MaterialTheme(colorScheme = if (dim) Dim else Day, content = content)
}
