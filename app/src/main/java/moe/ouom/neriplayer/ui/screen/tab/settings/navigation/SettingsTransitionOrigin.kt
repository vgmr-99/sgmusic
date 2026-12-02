package moe.ouom.neriplayer.ui.screen.tab.settings.navigation

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.screen.tab.settings.navigation/SettingsTransitionOrigin
 */

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect

/**
 * 记录最后一次被点击的设置条目在窗口中的位置，供设置页切换做 container transform。
 * 对应 Lejing 的 OpenContainer：页面从被点 tile 的位置放大展开，关闭时收拢回去。
 */
internal object SettingsTransitionOrigin {
    var bounds: Rect? by mutableStateOf<Rect?>(null)
        private set

    fun capture(rect: Rect) {
        bounds = rect
    }

    fun clear() {
        bounds = null
    }
}
