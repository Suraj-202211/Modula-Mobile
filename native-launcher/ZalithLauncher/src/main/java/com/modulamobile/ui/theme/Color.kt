package com.modulamobile.ui.theme

import androidx.compose.ui.graphics.Color

// =========================================================================
// 1. Centralized Semantic Colour Tokens
// Modula Mobile Global Golden Accent Architecture (#FFD700)
// =========================================================================

// Primary Golden Accent (HEX: #FFD700, RGB: 255, 215, 0)
val ModulaGold             = Color(0xFFFFD700)
val ModulaGoldHover        = Color(0xFFFFE033) // Light gold for interactive hover / press
val ModulaGoldGlow05       = Color(0x0DFFD700) // 5% alpha subtle glow
val ModulaGoldGlow10       = Color(0x1AFFD700) // 10% alpha selection indicator
val ModulaGoldGlow20       = Color(0x33FFD700) // 20% alpha card border
val ModulaGoldGlow40       = Color(0x66FFD700) // 40% alpha active border
val ModulaGoldGlow60       = Color(0x99FFD700) // 60% alpha prominent border
val ModulaGoldGlow80       = Color(0xCCFFD700) // 80% alpha intense highlight

// Background & Surface Depth Layers (Near-Black & Dark Charcoal Surfaces)
val ModulaBackground       = Color(0xFF04040A) // Base canvas (near-black)
val ModulaSurface          = Color(0xFF080810) // Primary surface / dark charcoal
val ModulaSurfaceVariant   = Color(0xFF0C0C16) // Card and container surfaces
val ModulaSurfaceElevated  = Color(0xFF10101C) // Elevated cards, menus, headers
val ModulaSurfaceFloating  = Color(0xFF161626) // Floating dialogs & sheets
val ModulaSurfaceHighest   = Color(0xFF1C1C30) // Tooltips & top-level overlays

// Typography Hierarchy (White / Grey / Gold Contrast)
val ModulaTextPrimary      = Color(0xFFFFFFFF) // Main text: clean crisp white
val ModulaTextSecondary    = Color(0xFFAAAAAA) // Secondary text: muted light grey
val ModulaTextMuted        = Color(0xFF6E6E88) // Tertiary / placeholder text
val ModulaTextGold         = ModulaGold        // Highlight text in gold
val ModulaTextOnGold       = Color(0xFF060609) // High-contrast text on golden elements

// Functional Status Colours (Strictly Preserved - NOT Yellow)
val ModulaSuccess          = Color(0xFF22C55E) // Semantic success / active / verified
val ModulaWarning          = Color(0xFFF59E0B) // Semantic warning
val ModulaError            = Color(0xFFEF4444) // Semantic error / destructive
val ModulaInfo             = Color(0xFF3B82F6) // Semantic informational

// =========================================================================
// 2. Compatibility Aliases for Modula Mobile & Zalith UI Components
// =========================================================================

// Deep Void Background Layers
val ColorBg0 = ModulaBackground
val ColorBg1 = ModulaSurface
val ColorBg2 = ModulaSurfaceVariant
val ColorBg3 = ModulaSurfaceElevated
val ColorBg4 = ModulaSurfaceFloating
val ColorBg5 = ModulaSurfaceHighest

// Golden Primary Palette
val FluxGold   = ModulaGold
val FluxAmber  = ModulaGold
val FluxCopper = ModulaGold
val FluxPale   = ModulaGoldHover
val FluxDim    = Color(0xFFCCA800)

// Legacy Aliases
val GoldBright = ModulaGold
val GoldMid    = ModulaGold
val GoldDeep   = ModulaGold
val GoldGlow10 = ModulaGoldGlow10
val GoldGlow20 = ModulaGoldGlow20
val GoldGlow40 = ModulaGoldGlow40
val GoldGlow60 = ModulaGoldGlow60

// Typography Palette
val TextHero      = ModulaTextPrimary
val TextPrimary   = ModulaTextPrimary
val TextSecondary = ModulaTextSecondary
val TextMuted     = ModulaTextMuted
val TextGold      = ModulaGold
val TextOnGold    = ModulaTextOnGold

// Functional Status Colors
val ColorSuccess = ModulaSuccess
val ColorWarning = ModulaWarning
val ColorError   = ModulaError
val ColorInfo    = ModulaInfo
