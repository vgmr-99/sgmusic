package moe.ouom.neriplayer.ui.component.motion

import android.os.Build
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import ui.feice.mochi.anim.MochiSpringState
import ui.feice.mochi.anim.mochiSpring
import ui.feice.mochi.effect.content.MochiMorphIcon
import ui.feice.mochi.effect.content.MochiMorphIconDefaults

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * File: moe.ouom.neriplayer.ui.component.motion/NeriMochiMotion
 *
 * Mochi 动效内核适配层：把 `MochiSpringState`（可打断、跨协程保留位置与速度）和
 * `mochiSpring(duration, bounce)` 包装成拾光组件统一使用的入口，业务页面不直接依赖库类型。
 */

/** 可打断标量弹簧：位置与速度在协程取消后保留，拖动/按压/松手可以共用同一个实例。 */
@Composable
internal fun rememberNeriSpring(initialValue: Float): MochiSpringState =
    remember { MochiSpringState(initialValue) }

/**
 * 图标回弹弹簧：对齐旧 iconPop（约 280ms、阻尼比 0.6）的手感，
 * bounce = 1 - dampingRatio。调用方若要继承手势速度，直接交给 [MochiSpringState.animateTo]。
 */
internal fun neriIconPopSpring(
    visibilityThreshold: Float = 0.001f
): AnimationSpec<Float> = mochiSpring(
    durationMillis = 280,
    bounce = 0.40,
    visibilityThreshold = visibilityThreshold
)

/** 1px 量级落位的临界阻尼弹簧，用于松手归位而不是回弹场景。 */
internal fun neriSettleSpring(): AnimationSpec<Float> = mochiSpring(
    durationMillis = 400,
    bounce = 0.0,
    visibilityThreshold = 0.001f
)

/**
 * `MochiMorphIcon` 会遍历 `androidx.compose.ui.graphics.Path`，API 34+ 由
 * `androidx.graphics.path` 原生库实现路径迭代；Robolectric 等 JVM 测试环境缺少该原生库，
 * 直接调用会在初始化 `PathIteratorApi34Impl` 时抛出 `UnsatisfiedLinkError`。
 * 这里探测原生库可用性，不可用时退回静态图标，真机行为不变。
 */
private val neriMorphIconSupported: Boolean by lazy {
    Build.VERSION.SDK_INT < 34 ||
        runCatching { System.loadLibrary("androidx.graphics.path") }.isSuccess
}

/** 原位变形图标：能力允许时走 [MochiMorphIcon]，否则静态图标兜底。 */
@Composable
internal fun NeriMorphIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color,
    size: Dp,
    spec: AnimationSpec<Float> = MochiMorphIconDefaults.Spring,
    blur: Dp = MochiMorphIconDefaults.Blur
) {
    if (neriMorphIconSupported) {
        MochiMorphIcon(
            icon = icon,
            modifier = modifier,
            tint = tint,
            size = size,
            spec = spec,
            blur = blur
        )
    } else {
        Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(size)
            )
        }
    }
}
