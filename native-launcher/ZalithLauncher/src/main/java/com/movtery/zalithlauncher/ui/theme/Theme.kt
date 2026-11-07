package com.movtery.zalithlauncher.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.modulamobile.ui.theme.*

private val ModulaDarkColorScheme = darkColorScheme(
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
fun ModulaMobileTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ModulaDarkColorScheme,
        content     = content
    )
}

@Composable
fun ZalithLauncherTheme(
    backgroundViewModel: com.movtery.zalithlauncher.viewmodel.BackgroundViewModel? = null,
    festivals: List<Any>? = null,
    content: @Composable () -> Unit
) {
    ModulaMobileTheme(content)
}
