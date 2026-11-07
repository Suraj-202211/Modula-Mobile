package com.movtery.zalithlauncher.ui.theme

import androidx.compose.ui.graphics.Color
import com.modulamobile.ui.theme.ModulaGold
import com.modulamobile.ui.theme.ModulaGoldHover
import com.modulamobile.ui.theme.ModulaGoldGlow05
import com.modulamobile.ui.theme.ModulaGoldGlow10
import com.modulamobile.ui.theme.ModulaGoldGlow20
import com.modulamobile.ui.theme.ModulaGoldGlow40
import com.modulamobile.ui.theme.ModulaGoldGlow60
import com.modulamobile.ui.theme.ModulaGoldGlow80
import com.modulamobile.ui.theme.ModulaBackground
import com.modulamobile.ui.theme.ModulaSurface
import com.modulamobile.ui.theme.ModulaSurfaceVariant
import com.modulamobile.ui.theme.ModulaSurfaceElevated
import com.modulamobile.ui.theme.ModulaSurfaceFloating
import com.modulamobile.ui.theme.ModulaSurfaceHighest
import com.modulamobile.ui.theme.ModulaTextPrimary
import com.modulamobile.ui.theme.ModulaTextSecondary
import com.modulamobile.ui.theme.ModulaTextMuted
import com.modulamobile.ui.theme.ModulaTextGold
import com.modulamobile.ui.theme.ModulaTextOnGold
import com.modulamobile.ui.theme.ModulaSuccess
import com.modulamobile.ui.theme.ModulaWarning
import com.modulamobile.ui.theme.ModulaError
import com.modulamobile.ui.theme.ModulaInfo

// Background depth layers (Near-black / dark charcoal surfaces)
val Bg0          = ModulaBackground
val Bg1          = ModulaSurface
val Bg2          = ModulaSurfaceVariant
val Bg3          = ModulaSurfaceElevated
val Bg4          = ModulaSurfaceFloating
val Bg5          = ModulaSurfaceHighest

// Golden palette (#FFD700 - RGB 255, 215, 0)
val FluxGold     = ModulaGold
val FluxAmber    = ModulaGold
val FluxCopper   = ModulaGold
val FluxPale     = ModulaGoldHover
val FluxDim      = Color(0xFFCCA800)

// Glow overlays
val Glow05       = ModulaGoldGlow05
val Glow10       = ModulaGoldGlow10
val Glow20       = ModulaGoldGlow20
val Glow35       = ModulaGold.copy(alpha = 0.35f)
val Glow60       = ModulaGoldGlow60
val Glow80       = ModulaGoldGlow80

// Text
val TextHero      = ModulaTextPrimary
val TextPrimary   = ModulaTextPrimary
val TextSecondary = ModulaTextSecondary
val TextMuted     = ModulaTextMuted
val TextGold      = ModulaTextGold
val TextOnGold    = ModulaTextOnGold

// Status
val StateSuccess  = ModulaSuccess
val StateError    = ModulaError
val StateWarning  = ModulaWarning
val StateInfo     = ModulaInfo
val DiscordBlue   = Color(0xFF5865F2)
