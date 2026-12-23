package com.modulamobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object LiteFlowColors {
    val Bg0 = TerrainBg
    val Bg1 = TerrainSurface
    val Bg2 = TerrainSurfaceVariant
    val BorderSubtle = TerrainBorder
    val Indigo = TerrainPrimary
    val Cyan = TerrainPrimary
    val TextPrimary = TerrainTextPrimary
    val TextSecondary = TerrainTextSecondary
    val TextMuted = ModulaTextDisabled
    val Success = TerrainPrimary
    val Warning = Color(0xFFF59E0B)
    val Error = TerrainError
}

object LiteFlowTypography {
    val headline = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    )
    val titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    )
    val titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp
    )
    val body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    )
    val label = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
}
