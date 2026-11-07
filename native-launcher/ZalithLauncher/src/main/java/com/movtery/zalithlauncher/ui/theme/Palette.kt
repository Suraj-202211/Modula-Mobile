/*
 * Zalith Launcher 2
 * Copyright (C) 2025 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.modulamobile.ui.theme.ModulaBackground
import com.modulamobile.ui.theme.ModulaSurface
import com.modulamobile.ui.theme.ModulaSurfaceVariant
import com.modulamobile.ui.theme.ModulaTextPrimary
import com.modulamobile.ui.theme.ModulaTextSecondary
import com.movtery.zalithlauncher.ui.components.influencedByBackgroundColor

/** 应用整体背景的颜色 */
@Composable
fun backgroundColor(): Color = ModulaBackground

@Composable
fun onBackgroundColor(): Color = ModulaTextSecondary

/**
 * 卡片背景颜色
 * [androidx.compose.material3.Card]
 * [com.movtery.zalithlauncher.ui.components.BackgroundCard]
 * [androidx.compose.ui.window.Dialog]
 * @param influencedByBackground 是否受背景内容影响，更改自身不透明度
 */
@Composable
fun cardColor(
    influencedByBackground: Boolean = true
): Color = influencedByBackgroundColor(
    color = ModulaSurfaceVariant,
    enabled = influencedByBackground
)

@Composable
fun onCardColor(): Color = ModulaTextPrimary

/**
 * 卡片顶部Title的背景颜色，半透明的surface
 */
@Composable
fun cardTitleColor(): Color = ModulaSurface.copy(alpha = 0.75f)

/**
 * 卡片上的Item的背景颜色
 * @param influencedByBackground 是否受背景内容影响，更改自身不透明度
 */
@Composable
fun itemColor(
    influencedByBackground: Boolean = true,
    isDark: Boolean = true
): Color {
    return influencedByBackgroundColor(
        color = ModulaSurfaceVariant,
        enabled = influencedByBackground
    )
}

@Composable
fun onItemColor(): Color = ModulaTextPrimary
