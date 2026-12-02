package moe.ouom.neriplayer.ui.screen.tab.explore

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
 * File: moe.ouom.neriplayer.ui.screen.tab.explore/SearchSourceDropMenu
 *
 * 搜索源选择的「液滴」弹出菜单：对应 Lejing 的 prism.PopupMenu（液滴形变弹出）。
 * 点击触发胶囊 → 菜单从锚点滴落展开（缩放 + 淡入），关闭时收拢回锚点。
 * 用于替代原先常驻的源标签栏（CleanSegmentedTabs / PrimaryScrollableTabRow）。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback

private val SourceTriggerShape = RoundedCornerShape(50)
private val SourceMenuShape = RoundedCornerShape(18.dp)
private const val SourceTriggerHeightDp = 36

/**
 * 「液滴」弹出式搜索源选择器。
 *
 * @param labels 各源显示名（顺序对应 [onSelected] 的下标）
 * @param selectedIndex 当前选中源下标
 * @param onSelected 选中某源时回调（下标）
 */
@Composable
internal fun SearchSourceDropMenu(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (labels.isEmpty()) return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = labels.getOrNull(selectedIndex) ?: labels.first()

    Box(modifier = modifier) {
        // 触发胶囊：显示当前源 + 展开箭头，点击弹出液滴菜单
        Row(
            modifier = Modifier
                .height(SourceTriggerHeightDp.dp)
                .clip(SourceTriggerShape)
                .background(colors.onSurface.copy(alpha = 0.06f))
                .semantics { role = Role.Button }
                .clickable {
                    context.performHapticFeedback()
                    expanded = true
                }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                maxLines = 1
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        // 液滴弹出：Material3 DropdownMenu 自带从锚点缩放展开（滴落）+ 淡入淡出动画，
        // 点击胶囊时菜单从按钮位置"滴落"展开，关闭时收拢回锚点，并自动处理外部点击/返回关闭。
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = SourceMenuShape,
            containerColor = MenuDefaults.containerColor
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                DropdownMenuItem(
                    text = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) colors.primary else colors.onSurface,
                            maxLines = 1
                        )
                    },
                    onClick = {
                        context.performHapticFeedback()
                        expanded = false
                        if (!selected) onSelected(index)
                    },
                    leadingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else null
                )
            }
        }
    }
}
