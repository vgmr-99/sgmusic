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
 * File: moe.ouom.neriplayer.ui.component.motion/AnimatedFavoriteIcon
 *
 * 收藏红心的统一动画封装：图标切换走弹性 pop（iconPop），颜色走平滑过渡。
 * 播放页顶栏 / 队列菜单 / 歌词页顶栏共用，替代裸 Icon 三元切换的瞬间跳变。
 */

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.ui.haptic.HapticFeedbackEffect
import moe.ouom.neriplayer.ui.haptic.performHapticFeedback
import moe.ouom.neriplayer.ui.theme.NeriMotion

/**
 * 带弹性动画的收藏图标。
 *
 * @param isFavorite 是否已收藏；切换时红心做 scale pop，颜色平滑过渡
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
    val animatedTint by animateColorAsState(
        targetValue = if (isFavorite) favoriteTint else tint,
        animationSpec = NeriMotion.smooth(),
        label = "favoriteIconTint"
    )
    // 磁珠聚心 lite：只在「收藏」瞬间放一圈光点散开再被吸回，
    // 取消收藏不放；系统关动画时完全不放，只保留图标切换。
    val context = LocalContext.current
    val burst = remember { Animatable(0f) }
    val heartScale = remember { Animatable(1f) }
    val burstScope = rememberCoroutineScope()
    var previousFavorite by remember { mutableStateOf(isFavorite) }
    LaunchedEffect(isFavorite) {
        val becameFavorite = isFavorite && !previousFavorite
        previousFavorite = isFavorite
        if (becameFavorite && ValueAnimator.areAnimatorsEnabled()) {
            context.performHapticFeedback(HapticFeedbackEffect.Tick)
            // Heart pops to ~1.35x and springs back while beads fly.
            burstScope.launch {
                heartScale.snapTo(1.35f)
                heartScale.animateTo(1f, NeriMotion.bouncy())
            }
            burst.snapTo(0f)
            burst.animateTo(1f, tween(durationMillis = 650, easing = NeriMotion.EmphasizedDecelerate))
            burst.snapTo(0f)
        }
    }
    Box(contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = isFavorite,
            transitionSpec = {
                (scaleIn(NeriMotion.iconPop(), initialScale = 0.6f) + fadeIn(NeriMotion.snappy())) togetherWith
                    scaleOut(NeriMotion.snappy(), targetScale = 0.7f) + fadeOut(NeriMotion.snappy())
            },
            label = "favoriteIconMorph"
        ) { favorite ->
            Icon(
                imageVector = if (favorite) favoriteIcon else normalIcon,
                contentDescription = contentDescription,
                tint = animatedTint,
                modifier = modifier.graphicsLayer {
                    scaleX = heartScale.value
                    scaleY = heartScale.value
                }
            )
        }
        if (burst.value > 0f) {
            Canvas(modifier = Modifier.burstOverlay(96.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                // One unit = one icon width (~24dp); beads travel ~1.7 units.
                val unit = size.minDimension / 4f
                // Expanding halo ring behind the beads.
                drawCircle(
                    color = favoriteTint.copy(alpha = (1f - burst.value) * 0.55f),
                    radius = unit * (0.4f + 1.5f * burst.value),
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )
                repeat(FAVORITE_BURST_COUNT) { index ->
                    val particle = favoriteBurstParticle(index, FAVORITE_BURST_COUNT, burst.value)
                    if (particle.alpha > 0f) {
                        drawCircle(
                            color = favoriteTint.copy(alpha = particle.alpha),
                            radius = 3.8.dp.toPx() * particle.radiusScale,
                            center = Offset(
                                center.x + particle.offsetX * unit,
                                center.y + particle.offsetY * unit
                            )
                        )
                    }
                }
            }
        }
    }
}

/** Measures the burst canvas at [size] but reports a zero slot, so particles can
 *  overflow the icon without pushing layout around. */
private fun Modifier.burstOverlay(size: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, _ ->
    val px = size.roundToPx()
    val placeable = measurable.measure(Constraints.fixed(px, px))
    layout(0, 0) { placeable.place(-px / 2, -px / 2) }
}
