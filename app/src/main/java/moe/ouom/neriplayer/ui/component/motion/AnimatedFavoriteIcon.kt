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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
            modifier = modifier
        )
    }
}
