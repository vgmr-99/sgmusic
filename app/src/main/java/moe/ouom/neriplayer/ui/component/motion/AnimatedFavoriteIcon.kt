package moe.ouom.neriplayer.ui.component.motion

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
 * File: moe.ouom.neriplayer.ui.component.motion/AnimatedFavoriteIcon
 *
 * 收藏红心的统一动画封装：Mochi 弹簧内核（按压 80ms 预压 -> 松手带初速度回弹）+
 * MochiMorphIcon 描边心原位变形为实心心 + Canvas 径向光点收尾。
 * 全程只写 graphicsLayer 与 Canvas，不触发重组、不改布局边界。
 */

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.theme.NeriMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal const val FavoritePressScale = 0.94f
internal const val FavoritePressDurationMs = 80
internal const val FavoriteGlowDurationMs = 180
internal const val FavoriteGlowRayCount = 8

/** 按压计时器用普通对象承载，避免每帧或按下时写入 Compose State 触发重组。 */
private class FavoritePressClock(var startNanos: Long = 0L)

/** 固定种子角度：每次收藏的光点分布完全一致，不会因随机抖动分散注意力。 */
internal fun favoriteGlowRayAngle(index: Int): Double =
    (index * 360.0 / FavoriteGlowRayCount + 22.5) * PI / 180.0

/** 光点透明度：起止均为 0，中段达到峰值，收尾不残留。 */
internal fun favoriteGlowRayAlpha(progress: Float): Float {
    val clamped = progress.coerceIn(0f, 1f)
    return (sin(clamped * PI) * 0.55).toFloat().coerceIn(0f, 1f)
}

/** 光点半径（占图标短边比例）：0.30 -> 0.44，ease-out 扩散。 */
internal fun favoriteGlowRayRadiusFraction(progress: Float): Float {
    val clamped = progress.coerceIn(0f, 1f)
    val eased = 1f - (1f - clamped) * (1f - clamped)
    return 0.30f + 0.14f * eased
}

/** 松手回弹初速度：按压时间越短，回弹越利落；限制在稳定区间避免过冲。 */
internal fun favoriteReleaseVelocity(heldMillis: Float): Float =
    (0.06f / (heldMillis.coerceAtLeast(16f) / 1000f)).coerceIn(0.5f, 3f)

/**
 * 带弹性动画的收藏图标。
 *
 * @param isFavorite 是否已收藏；切换时描边心通过 MochiMorphIcon 原位变形为实心心，
 *   颜色平滑过渡，收藏成功时放一圈克制光点
 * @param tint 未收藏时的颜色
 * @param favoriteTint 已收藏时的颜色（默认与 [tint] 相同）
 * @param favoriteIcon 已收藏时显示的图标（默认实心红心）
 * @param normalIcon 未收藏时显示的图标（默认描边红心）
 */
@Composable
internal fun AnimatedFavoriteIcon(
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    tint: Color,
    favoriteTint: Color = tint,
    favoriteIcon: ImageVector = Icons.Filled.Favorite,
    normalIcon: ImageVector = Icons.Outlined.FavoriteBorder,
    contentDescription: String? = null
) {
    val motionEnabled = NeriMotion.motionEnabled()
    val pressScale = rememberNeriSpring(1f)
    val glowProgress = rememberNeriSpring(0f)
    val pressClock = remember { FavoritePressClock() }
    var pressed by remember { mutableStateOf(false) }
    val animatedTint by androidx.compose.animation.animateColorAsState(
        targetValue = if (isFavorite) favoriteTint else tint,
        animationSpec = NeriMotion.smooth(),
        label = "favoriteIconTint"
    )

    LaunchedEffect(motionEnabled) {
        if (!motionEnabled) {
            pressScale.snapTo(1f)
            glowProgress.snapTo(0f)
        }
    }
    // 按压/松手只在 pointer down/up 各触发一次极低频状态变化，动画帧全程走 MochiSpringState
    LaunchedEffect(pressed, motionEnabled) {
        if (!motionEnabled) return@LaunchedEffect
        if (pressed) {
            pressClock.startNanos = System.nanoTime()
            pressScale.animateTo(
                targetValue = FavoritePressScale,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = FavoritePressDurationMs,
                    easing = NeriMotion.EmphasizedDecelerate
                )
            )
        } else if (pressClock.startNanos > 0L) {
            val heldMillis = (System.nanoTime() - pressClock.startNanos) / 1_000_000f
            pressClock.startNanos = 0L
            val velocity = favoriteReleaseVelocity(heldMillis)
            pressScale.animateTo(
                targetValue = 1f,
                animationSpec = neriIconPopSpring(),
                initialVelocity = velocity
            )
        }
    }
    // 连点会取消上一轮光点，最终态只由 isFavorite 决定，不会残留中间态
    LaunchedEffect(isFavorite, motionEnabled) {
        if (isFavorite && motionEnabled) {
            glowProgress.snapTo(0f)
            glowProgress.animateTo(
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = FavoriteGlowDurationMs,
                    easing = NeriMotion.EmphasizedDecelerate
                )
            )
            glowProgress.snapTo(0f)
        } else {
            glowProgress.snapTo(0f)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .pointerInput(motionEnabled) {
                if (!motionEnabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial)
                        if (down.changes.none { it.pressed }) continue
                        pressed = true
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.all { !it.pressed }) break
                        }
                        pressed = false
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val iconSide = if (constraints.hasBoundedWidth && constraints.hasBoundedHeight) {
            minOf(maxWidth, maxHeight)
        } else {
            24.dp
        }
        Canvas(modifier = Modifier.matchParentSize()) {
            val progress = glowProgress.value
            if (progress <= 0f || progress >= 1f) return@Canvas
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = minOf(size.width, size.height) * favoriteGlowRayRadiusFraction(progress)
            val alpha = favoriteGlowRayAlpha(progress)
            val dotRadius = 1.1.dp.toPx() * (1f - progress * 0.35f)
            repeat(FavoriteGlowRayCount) { index ->
                val angle = favoriteGlowRayAngle(index)
                val dotCenter = Offset(
                    x = center.x + cos(angle).toFloat() * radius,
                    y = center.y + sin(angle).toFloat() * radius
                )
                drawCircle(
                    color = animatedTint.copy(alpha = alpha),
                    radius = dotRadius,
                    center = dotCenter
                )
            }
        }
        NeriMorphIcon(
            icon = if (isFavorite) favoriteIcon else normalIcon,
            tint = animatedTint,
            size = iconSide,
            modifier = Modifier.semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            }
        )
    }
}
