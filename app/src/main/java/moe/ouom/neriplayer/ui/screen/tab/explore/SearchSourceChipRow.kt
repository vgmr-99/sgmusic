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
 * File: moe.ouom.neriplayer.ui.screen.tab.explore/SearchSourceChipRow
 *
 * 搜索源选择「图标胶囊横滑条」（方案 A）：取消弹层，平台做成一排带彩色标识的胶囊
 * 横向排列，与探索页分类 chips 的布局语言统一。选中的胶囊实色填充 + 对勾，
 * 其余白底描边 + 平台色圆点，横向滑动查看全部平台，点击直达。
 */

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.theme.NeriMotion
import moe.ouom.neriplayer.ui.viewmodel.tab.SearchSource

private val SourceChipShape = RoundedCornerShape(50)
private const val SourceChipHeightDp = 34

/** 各平台的品牌识别色：胶囊未选中时的圆点用，一眼对应到平台。 */
internal fun sourceAccentColor(source: SearchSource): Color = when (source) {
    SearchSource.NETEASE -> Color(0xFFE24B4A)
    SearchSource.QQ_MUSIC -> Color(0xFF639922)
    SearchSource.KUGOU -> Color(0xFF378ADD)
    SearchSource.KUWO -> Color(0xFFEF9F27)
    SearchSource.MIGU -> Color(0xFFD4537E)
    SearchSource.BILIBILI -> Color(0xFFF09595)
    SearchSource.YOUTUBE_MUSIC -> Color(0xFFA32D2D)
    SearchSource.QISHUI -> Color(0xFF1D9E75)
    SearchSource.LINK_RECOGNITION -> Color(0xFF888780)
}

/**
 * 搜索源「图标胶囊横滑条」。
 *
 * @param sources 各源枚举（顺序对应 [onSelected] 的下标）
 * @param labels 各源显示名（与 [sources] 一一对应，调用方已本地化）
 * @param selectedIndex 当前选中源下标
 * @param onSelected 选中某源时回调（下标）
 */
@Composable
internal fun SearchSourceChipRow(
    sources: List<SearchSource>,
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (sources.isEmpty() || labels.size != sources.size) return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    // 选中项变化（含左右滑动 pager）时，把选中的胶囊滚进可视区
    LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0) {
            listState.animateScrollToItem(index = selectedIndex.coerceAtMost(sources.size - 1))
        }
    }

    LazyRow(
        state = listState,
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(sources, key = { _, source -> source }) { index, source ->
            val selected = index == selectedIndex
            // 选中态全部走 spring 过渡：背景/文字/描边颜色平滑变化，杜绝瞬间跳变
            val chipBackground by animateColorAsState(
                targetValue = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.05f),
                animationSpec = NeriMotion.smooth(),
                label = "sourceChipBackground"
            )
            val chipContentColor by animateColorAsState(
                targetValue = if (selected) colors.onPrimary else colors.onSurface,
                animationSpec = NeriMotion.smooth(),
                label = "sourceChipContent"
            )
            val chipBorderColor by animateColorAsState(
                targetValue = if (selected) colors.primary else colors.onSurface.copy(alpha = 0.16f),
                animationSpec = NeriMotion.smooth(),
                label = "sourceChipBorder"
            )
            Row(
                modifier = Modifier
                    .height(SourceChipHeightDp.dp)
                    .clip(SourceChipShape)
                    .background(chipBackground)
                    .border(width = 0.5.dp, color = chipBorderColor, shape = SourceChipShape)
                    .semantics { role = Role.Button }
                    .clickable {
                        context.performHapticFeedback()
                        if (!selected) onSelected(index)
                    }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // 选中 → 对勾弹入；取消 → 圆点缩回。用同尺寸容器切换，布局不跳动
                AnimatedContent(
                    targetState = selected,
                    transitionSpec = {
                        if (targetState) {
                            (scaleIn(NeriMotion.iconPop()) + fadeIn(NeriMotion.snappy())) togetherWith
                                scaleOut(NeriMotion.snappy()) + fadeOut(NeriMotion.snappy())
                        } else {
                            (scaleIn(NeriMotion.snappy()) + fadeIn(NeriMotion.snappy())) togetherWith
                                scaleOut(NeriMotion.iconPop()) + fadeOut(NeriMotion.snappy())
                        }
                    },
                    label = "sourceChipLeading"
                ) { isSelected ->
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .size(14.dp)
                                .padding(3.dp)
                                .clip(CircleShape)
                                .background(sourceAccentColor(source))
                        )
                    }
                }
                Text(
                    text = labels[index],
                    style = MaterialTheme.typography.labelLarge,
                    color = chipContentColor,
                    maxLines = 1
                )
            }
        }
    }
}
