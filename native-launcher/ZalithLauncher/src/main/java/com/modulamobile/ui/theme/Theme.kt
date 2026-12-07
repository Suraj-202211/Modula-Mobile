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
    primary                 = AuroraIndigo,
    onPrimary               = AuroraTextPrimary,
    primaryContainer        = AuroraBg3,
    onPrimaryContainer      = AuroraCyan,
    secondary               = AuroraViolet,
    onSecondary             = AuroraTextPrimary,
    secondaryContainer      = AuroraBg2,
    onSecondaryContainer    = AuroraTextPrimary,
    tertiary                = AuroraCyan,
    onTertiary              = AuroraTextOnAccent,
    background              = AuroraBg0,
    onBackground            = AuroraTextPrimary,
    surface                 = AuroraBg1,
    onSurface               = AuroraTextPrimary,
    surfaceVariant          = AuroraBg2,
    onSurfaceVariant        = AuroraTextSecondary,
    surfaceContainer        = AuroraBg2,
    surfaceContainerHigh    = AuroraBg3,
    surfaceContainerHighest = AuroraBg4,
    outline                 = AuroraBorderSubtle,
    outlineVariant          = AuroraBorderActive,
    error                   = AuroraError,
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
