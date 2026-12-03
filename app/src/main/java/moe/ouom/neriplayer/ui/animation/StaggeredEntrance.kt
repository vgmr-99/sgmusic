package moe.ouom.neriplayer.ui.animation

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
 * File: moe.ouom.neriplayer.ui.animation/StaggeredEntrance
 *
 * 列表/网格的阶梯式入场：每个条目按 index 依次延迟，淡入 + 轻微上浮。
 * 解决"首帧内容啪地整体出现"的僵硬感。LazyColumn/LazyGrid 里条目滚入可视区
 * 时也会各自播放入场，天然形成滚动节奏。
 */

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import moe.ouom.neriplayer.ui.theme.NeriMotion

/** 单个条目入场的最大延迟上限：避免长列表末尾等太久。 */
private const val StaggeredEntranceMaxDelaySteps = 10
/** 相邻条目的入场间隔毫秒数。 */
private const val StaggeredEntranceStepMillis = 55L

/**
 * 阶梯式入场修饰符：淡入 + 从下方 [startOffsetDp] 上浮。
 *
 * @param index 条目在列表中的下标，用于计算延迟；滚动中每次进入组合都会播放入场
 * @param startOffsetDp 初始上浮距离
 */
fun Modifier.staggeredEntrance(
    index: Int,
    startOffsetDp: Float = 18f
): Modifier = composed {
    val delayMillis = (index.coerceAtLeast(0) % StaggeredEntranceMaxDelaySteps) *
        StaggeredEntranceStepMillis
    val entranceProgress = remember { Animatable(0f) }
    val density = LocalDensity.current
    val startOffsetPx = with(density) { startOffsetDp.dp.toPx() }
    LaunchedEffect(Unit) {
        delay(delayMillis)
        entranceProgress.animateTo(
            1f,
            tween(durationMillis = NeriMotion.DurationExpressive, easing = NeriMotion.EmphasizedDecelerate)
        )
    }
    graphicsLayer {
        alpha = entranceProgress.value
        translationY = (1f - entranceProgress.value) * startOffsetPx
    }
}
