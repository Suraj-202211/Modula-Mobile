package com.modulamobile.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class ModulaColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val bgBase: Color,
    val bgSurface: Color
)

val LocalModulaColors = staticCompositionLocalOf<ModulaColors> {
    ThemeManager.getColors("DEFAULT")
}

object ThemeManager {
    fun getColors(themeName: String = "DEFAULT"): ModulaColors {
        // Global Golden Accent Theme Architecture:
        // ModulaGold (#FFD700) is the global unified primary accent across every screen and tab
        return ModulaColors(
            primary   = ModulaGold,
            secondary = ModulaGold,
            tertiary  = ModulaGoldHover,
            bgBase    = ModulaBackground,
            bgSurface = ModulaSurface
        )
    }
}
