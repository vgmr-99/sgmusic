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
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <https://www.gnu.org/licenses/>.
 *
 * 方案 A：平台选择收进左侧下拉按钮，右侧整行留给分类胶囊，
 * 把原先「平台一排 + 分类一排」压成一行，首屏多出一整行内容。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource

private val PlatformPickerShape = RoundedCornerShape(50)
private const val PlatformPickerHeightDp = 34

/**
 * 平台下拉 + 分类胶囊单行栏。
 *
 * [categoryContent] 由调用方按当前页面状态提供（搜索类型分类 / 浏览分类）。
 */
@Composable
internal fun ExplorePlatformCategoryBar(
    sources: List<SearchSource>,
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    categoryContent: @Composable () -> Unit,
    modifier: Modifier = Modifier
) {
    if (sources.isEmpty() || labels.size != sources.size) return
    val safeIndex = selectedIndex.coerceIn(0, sources.lastIndex)
    val currentSource = sources[safeIndex]
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            Row(
                modifier = Modifier
                    .height(PlatformPickerHeightDp.dp)
                    .clip(PlatformPickerShape)
                    .background(colors.primary)
                    .border(width = 0.5.dp, color = colors.primary, shape = PlatformPickerShape)
                    .semantics { role = Role.Button }
                    .clickable {
                        context.performHapticFeedback()
                        expanded = true
                    }
                    .padding(start = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(colors.onPrimary)
                )
                Text(
                    text = labels[safeIndex],
                    color = colors.onPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                sources.forEachIndexed { index, source ->
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(sourceAccentColor(source))
                                )
                                Text(
                                    text = labels[index],
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        },
                        trailingIcon = {
                            if (index == safeIndex) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        onClick = {
                            context.performHapticFeedback()
                            expanded = false
                            if (index != safeIndex) onSelected(index)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            categoryContent()
        }
    }
}

/** 浏览态分类胶囊横滑行，与方案 A 的平台下拉排在同一行。 */
@Composable
internal fun ExploreBrowseCategoryChips(
    categories: List<String>,
    selectedCategory: String,
    categoryLabel: (String) -> String,
    onCategoryClick: (String) -> Unit,
    selectedAlpha: Float,
    unselectedAlpha: Float,
    borderAlpha: Float
) {
    if (categories.isEmpty()) return
    val tagListState = rememberLazyListState()
    val showTagStartFade by remember(tagListState) {
        derivedStateOf { tagListState.canScrollBackward }
    }
    val showTagEndFade by remember(tagListState) {
        derivedStateOf { tagListState.canScrollForward }
    }
    LazyRow(
        state = tagListState,
        contentPadding = PaddingValues(end = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .exploreHorizontalEdgeFade(
                showStartFade = showTagStartFade,
                showEndFade = showTagEndFade
            ),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(categories.size) { index ->
            val category = categories[index]
            ExploreTagChip(
                label = categoryLabel(category),
                selected = category == selectedCategory,
                onClick = { onCategoryClick(category) },
                selectedAlpha = selectedAlpha,
                unselectedAlpha = unselectedAlpha,
                borderAlpha = borderAlpha
            )
        }
    }
}
