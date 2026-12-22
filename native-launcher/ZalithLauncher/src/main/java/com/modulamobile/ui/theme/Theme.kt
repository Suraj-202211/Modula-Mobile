package com.modulamobile.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.modulamobile.ui.settings.SettingsViewModel

@Composable
fun getDynamicColorScheme(themeName: String = "DEFAULT") = darkColorScheme(
    primary                 = ModulaGreen,
    onPrimary               = ModulaTextOnGreen,
    primaryContainer        = ModulaBgRaised,
    onPrimaryContainer      = ModulaGreen,
    secondary               = ModulaRed,
    onSecondary             = AuroraTextPrimary,
    secondaryContainer      = ModulaBgSurface,
    onSecondaryContainer    = AuroraTextPrimary,
    tertiary                = ModulaGreen,
    onTertiary              = ModulaTextOnGreen,
    background              = ModulaBgBase,
    onBackground            = AuroraTextPrimary,
    surface                 = ModulaBgSurface,
    onSurface               = AuroraTextPrimary,
    surfaceVariant          = ModulaBgRaised,
    onSurfaceVariant        = AuroraTextSecondary,
    surfaceContainer        = ModulaBgSurface,
    surfaceContainerHigh    = ModulaBgRaised,
    surfaceContainerHighest = AuroraBg4,
    outline                 = ModulaBorderSubtle,
    outlineVariant          = ModulaGreen.copy(alpha = 0.4f),
    error                   = ModulaRed,
    onError                 = AuroraTextPrimary
)

@Composable
fun ModulaTheme(
    viewModel: SettingsViewModel = hiltViewModel(),
    content: @Composable () -> Unit
) {
    val themeSelection by viewModel.themeSelection.collectAsState()
    val colorScheme = getDynamicColorScheme(themeSelection)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ModulaTypography,
        content = content
    )
}
