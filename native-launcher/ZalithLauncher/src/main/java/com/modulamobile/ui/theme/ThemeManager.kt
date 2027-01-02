package com.modulamobile.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class ModulaColors(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val bgBase: Color,
    val bgSurface: Color,
    val textPrimary: Color = TerrainTextPrimary,
    val textSecondary: Color = TerrainTextSecondary,
    val borderSubtle: Color = TerrainBorder
)

val LocalModulaColors = staticCompositionLocalOf<ModulaColors> {
    ThemeManager.getColors("DEFAULT")
}

object ThemeManager {
    fun getColors(themeName: String = "MIDNIGHT"): ModulaColors {
        return when (themeName.uppercase()) {
            "EMERALD" -> ModulaColors(
                primary   = Color(0xFF10B981),
                secondary = Color(0xFF34D399),
                tertiary  = Color(0xFF06B6D4),
                bgBase    = Color(0xFF07110D),
                bgSurface = Color(0xFF0F1F18)
            )
            "CRIMSON" -> ModulaColors(
                primary   = Color(0xFFF43F5E),
                secondary = Color(0xFFFB7185),
                tertiary  = Color(0xFFF59E0B),
                bgBase    = Color(0xFF12080B),
                bgSurface = Color(0xFF1E1015)
            )
            "SOLAR" -> ModulaColors(
                primary   = Color(0xFFF59E0B),
                secondary = Color(0xFFFBBF24),
                tertiary  = Color(0xFFFB923C),
                bgBase    = Color(0xFF120E07),
                bgSurface = Color(0xFF1F180D)
            )
            "OCEANIC" -> ModulaColors(
                primary   = Color(0xFF0EA5E9),
                secondary = Color(0xFF38BDF8),
                tertiary  = Color(0xFF2DD4BF),
                bgBase    = Color(0xFF070E14),
                bgSurface = Color(0xFF0E1A24)
            )
            "AMETHYST" -> ModulaColors(
                primary   = Color(0xFFA855F7),
                secondary = Color(0xFFC084FC),
                tertiary  = Color(0xFFEC4899),
                bgBase    = Color(0xFF0E0814),
                bgSurface = Color(0xFF191024)
            )
            "SAKURA" -> ModulaColors(
                primary   = Color(0xFFEC4899),
                secondary = Color(0xFFF472B6),
                tertiary  = Color(0xFFA855F7),
                bgBase    = Color(0xFF130910),
                bgSurface = Color(0xFF21111C)
            )
            else -> ModulaColors(
                primary   = Color(0xFF6366F1),
                secondary = Color(0xFF8B5CF6),
                tertiary  = Color(0xFF06B6D4),
                bgBase    = AuroraBg0,
                bgSurface = AuroraBg2
            )
        }
    }
}
