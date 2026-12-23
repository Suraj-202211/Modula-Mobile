package com.modulamobile.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// =========================================================================
// 0. Modula Terrain — Official Design Tokens (WCAG AA Verified)
// =========================================================================

val TerrainBg             = Color(0xFF111510)
val TerrainSurface        = Color(0xFF1B211B)
val TerrainSurfaceVariant = Color(0xFF232A23)
val TerrainBorder         = Color(0xFF2F382F)

val TerrainPrimary        = Color(0xFFA3C66A)
val TerrainOnPrimary      = Color(0xFF111510)
val TerrainWarm           = Color(0xFFD5C39A)

val TerrainTextPrimary    = Color(0xFFE5E9E1)
val TerrainTextSecondary  = Color(0xFF8D988A)
val TerrainError          = Color(0xFFE06C65)

val ModulaBgBase       = TerrainBg
val ModulaBgSurface    = TerrainSurface
val ModulaBgRaised     = TerrainSurfaceVariant
val ModulaBorderSubtle = TerrainBorder

val ModulaGreen        = TerrainPrimary
val ModulaRed          = TerrainError

val ModulaTextOnGreen  = TerrainOnPrimary
val ModulaTextDisabled = Color(0xFF5E695C)

// =========================================================================
// 1. Cosmic Fusion Aurora — Semantic Color Tokens (UX-03 / UX-06.2)
// =========================================================================

// Layered Deep Obsidian Surfaces (Unified with Modula 2.0)
val AuroraBg0 = ModulaBgBase       // #0B0D14 Base canvas
val AuroraBg1 = ModulaBgSurface    // #121521 Bottom nav, recessed containers
val AuroraBg2 = ModulaBgSurface    // #121521 Standard cards & settings groups
val AuroraBg3 = ModulaBgRaised     // #1A1F2E Elevated cards, active chips, pressed states
val AuroraBg4 = Color(0xFF22283A)  // Modal sheets, dialogs, menus

// Hairline Borders
val AuroraBorderSubtle = ModulaBorderSubtle // #272D40
val AuroraBorderActive = Color(0x6601FF0A)  // 40% ModulaGreen

// Controlled Modula Accents (Aurora purple/cyan retired)
val AuroraIndigo = ModulaGreen // Primary brand accent, active nav indicator
val AuroraViolet = ModulaRed   // Secondary brand accent
val AuroraCyan   = ModulaGreen // Highlight CTA, progress bar fill

// Restrained Hero Gradient (Dark neutral + subtle green tint)
val AuroraHeroGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF0E1A14),
        Color(0xFF121521),
        Color(0xFF0B0D14)
    )
)

// Explicit Text Hierarchy (WCAG AA on ModulaBgBase..AuroraBg4)
val AuroraTextPrimary   = Color(0xFFF8FAFC)
val AuroraTextSecondary = Color(0xFFCBD5E1)
val AuroraTextMuted     = Color(0xFF94A3B8)
val AuroraTextDisabled  = Color(0xFF64748B)
val AuroraTextOnAccent  = ModulaTextOnGreen

// Functional Status Colors
val AuroraSuccess = ModulaGreen
val AuroraWarning = Color(0xFFF59E0B)
val AuroraError   = ModulaRed
val AuroraInfo    = Color(0xFF38BDF8)

// =========================================================================
// 2. Compatibility Aliases for Existing Modula & Zalith Components
// =========================================================================

val ModulaGold        = AuroraIndigo
val ModulaGoldHover   = AuroraCyan
val ModulaGoldGlow05  = Color(0x0D6366F1)
val ModulaGoldGlow10  = Color(0x1A6366F1)
val ModulaGoldGlow20  = Color(0x336366F1)
val ModulaGoldGlow40  = AuroraBorderActive
val ModulaGoldGlow60  = Color(0x996366F1)
val ModulaGoldGlow80  = Color(0xCC6366F1)

val ModulaBackground      = AuroraBg0
val ModulaSurface         = AuroraBg1
val ModulaSurfaceVariant  = AuroraBg2
val ModulaSurfaceElevated = AuroraBg3
val ModulaSurfaceFloating = AuroraBg4
val ModulaSurfaceHighest  = AuroraBg4

val ModulaTextPrimary   = AuroraTextPrimary
val ModulaTextSecondary = AuroraTextSecondary
val ModulaTextMuted     = AuroraTextMuted
val ModulaTextGold      = AuroraCyan
val ModulaTextOnGold    = AuroraTextOnAccent

val ModulaSuccess = AuroraSuccess
val ModulaWarning = AuroraWarning
val ModulaError   = AuroraError
val ModulaInfo    = AuroraInfo

val ColorBg0 = AuroraBg0
val ColorBg1 = AuroraBg1
val ColorBg2 = AuroraBg2
val ColorBg3 = AuroraBg3
val ColorBg4 = AuroraBg4
val ColorBg5 = AuroraBg4

val FluxGold   = AuroraIndigo
val FluxAmber  = AuroraViolet
val FluxCopper = AuroraCyan
val FluxPale   = AuroraCyan
val FluxDim    = Color(0xFF4F46E5)

val GoldBright = AuroraCyan
val GoldMid    = AuroraIndigo
val GoldDeep   = AuroraViolet
val GoldGlow10 = ModulaGoldGlow10
val GoldGlow20 = ModulaGoldGlow20
val GoldGlow40 = AuroraBorderActive
val GoldGlow60 = ModulaGoldGlow60

val TextHero      = AuroraTextPrimary
val TextPrimary   = AuroraTextPrimary
val TextSecondary = AuroraTextSecondary
val TextMuted     = AuroraTextMuted
val TextGold      = AuroraCyan
val TextOnGold    = AuroraTextOnAccent

val ColorSuccess = AuroraSuccess
val ColorWarning = AuroraWarning
val ColorError   = AuroraError
val ColorInfo    = AuroraInfo
