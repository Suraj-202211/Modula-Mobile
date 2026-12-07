package com.modulamobile.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// =========================================================================
// 1. Cosmic Fusion Aurora — Semantic Color Tokens (UX-03 / UX-06.2)
// =========================================================================

// Layered Deep Obsidian Surfaces
val AuroraBg0 = Color(0xFF090A12) // Base canvas
val AuroraBg1 = Color(0xFF10121E) // Bottom nav, recessed containers
val AuroraBg2 = Color(0xFF171A2B) // Standard cards & settings groups
val AuroraBg3 = Color(0xFF1F2338) // Elevated cards, active chips, pressed states
val AuroraBg4 = Color(0xFF272C45) // Modal sheets, dialogs, menus

// Hairline Borders
val AuroraBorderSubtle = Color(0x14FFFFFF) // 8% white
val AuroraBorderActive = Color(0x666366F1) // 40% AuroraIndigo

// Controlled Aurora Accents
val AuroraIndigo = Color(0xFF6366F1) // Primary brand accent, active nav indicator
val AuroraViolet = Color(0xFF8B5CF6) // Secondary accent, loader badges
val AuroraCyan   = Color(0xFF22D3EE) // Highlight CTA (PLAY), progress bar fill

// Restrained Hero Gradient (Home Play Card & Onboarding Header only)
val AuroraHeroGradient = Brush.linearGradient(
    colors = listOf(
        Color(0xFF1E1B4B),
        Color(0xFF171A2B),
        Color(0xFF0F172A)
    )
)

// Explicit Text Hierarchy (WCAG AA on AuroraBg0..AuroraBg4)
val AuroraTextPrimary   = Color(0xFFF8FAFC)
val AuroraTextSecondary = Color(0xFFCBD5E1)
val AuroraTextMuted     = Color(0xFF94A3B8)
val AuroraTextDisabled  = Color(0xFF64748B)
val AuroraTextOnAccent  = Color(0xFF060812)

// Functional Status Colors
val AuroraSuccess = Color(0xFF22C55E)
val AuroraWarning = Color(0xFFF59E0B)
val AuroraError   = Color(0xFFEF4444)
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
