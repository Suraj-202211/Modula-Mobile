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
    primary                 = ModulaGold,
    onPrimary               = ModulaTextOnGold,
    primaryContainer        = ModulaSurfaceFloating,
    onPrimaryContainer      = ModulaGold,
    secondary               = ModulaGold,
    onSecondary             = ModulaTextOnGold,
    secondaryContainer      = ModulaSurfaceElevated,
    onSecondaryContainer    = ModulaTextPrimary,
    tertiary                = ModulaGoldHover,
    onTertiary              = ModulaTextOnGold,
    background              = ModulaBackground,
    onBackground            = ModulaTextPrimary,
    surface                 = ModulaSurface,
    onSurface               = ModulaTextPrimary,
    surfaceVariant          = ModulaSurfaceVariant,
    onSurfaceVariant        = ModulaTextSecondary,
    surfaceContainer        = ModulaSurfaceElevated,
    surfaceContainerHigh    = ModulaSurfaceFloating,
    surfaceContainerHighest = ModulaSurfaceHighest,
    outline                 = ModulaGoldGlow20,
    outlineVariant          = ModulaGoldGlow10,
    error                   = ModulaError,
    onError                 = ModulaTextPrimary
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
