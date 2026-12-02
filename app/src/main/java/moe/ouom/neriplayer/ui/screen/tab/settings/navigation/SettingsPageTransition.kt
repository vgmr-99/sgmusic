package moe.ouom.neriplayer.ui.screen.tab.settings.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassNavigationHandoff
import moe.ouom.neriplayer.ui.effect.glass.AdvancedGlassScene
import moe.ouom.neriplayer.ui.effect.glass.LocalAdvancedGlassSceneOpacity
import moe.ouom.neriplayer.ui.effect.glass.isolatedAdvancedGlassHorizontalTransition
import moe.ouom.neriplayer.ui.screen.tab.settings.page.SettingsPage
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.settings.appearance.SettingsTransitionStyle
import moe.ouom.neriplayer.ui.screen.host.rememberHostPredictiveBackTransition
import kotlin.math.roundToInt
import moe.ouom.neriplayer.ui.screen.tab.settings.page.backTargetPage

// CyShineMusic app_motion.dart 容器变换规范：350ms + Cubic(0.42, 0, 0.22, 1)，
// 让设置页从被点条目「由内往外」平滑展开成整页，关闭时收拢回原处。
internal const val SETTINGS_PAGE_ENTER_DURATION_MS = 350
internal const val SETTINGS_PAGE_EXIT_DURATION_MS = 300
private val SettingsPageEnterEasing = CubicBezierEasing(0.42f, 0f, 0.22f, 1f)
private val SettingsPageExitEasing = CubicBezierEasing(0.42f, 0f, 0.22f, 1f)

internal fun settingsPageTransitionSceneTag(page: SettingsPage?): String =
    "settings-transition-scene-${page?.name ?: "home"}"

private fun settingsPageContentTransform(
    origin: Rect?,
    screenSize: IntSize,
    style: SettingsTransitionStyle
): ContentTransform {
    val offset = if (origin != null) {
        IntOffset(
            ((origin.center.x - screenSize.width / 2f) * 0.28f).roundToInt(),
            ((origin.center.y - screenSize.height / 2f) * 0.28f).roundToInt()
        )
    } else IntOffset.Zero
    val revealOrigin = if (origin != null && screenSize.width > 0 && screenSize.height > 0) {
        TransformOrigin(
            pivotFractionX = (origin.center.x / screenSize.width).coerceIn(0f, 1f),
            pivotFractionY = (origin.center.y / screenSize.height).coerceIn(0f, 1f)
        )
    } else TransformOrigin.Center
    return when (style) {
        // 容器展开：从被点条目位置放大展开，收拢回原处（CyShineMusic）。
        SettingsTransitionStyle.CONTAINER -> {
            val enterSpec = tween<Float>(durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS, easing = SettingsPageEnterEasing)
            val exitSpec = tween<Float>(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            val enterOffsetSpec = tween<IntOffset>(durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS, easing = SettingsPageEnterEasing)
            val exitOffsetSpec = tween<IntOffset>(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            (fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.85f) + slideIn(enterOffsetSpec) { offset })
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 0.85f) + slideOut(exitOffsetSpec) { offset })
        }
        // 共享轴：沿轴滑动 + 淡入（Material Motion Shared Axis）。
        SettingsTransitionStyle.SHARED_AXIS -> {
            val enterSpec = tween<Float>(durationMillis = 300, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
            val exitSpec = tween<Float>(durationMillis = 300, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            val enterOffsetSpec = tween<IntOffset>(durationMillis = 300, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
            val exitOffsetSpec = tween<IntOffset>(durationMillis = 300, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            val enterSlide = IntOffset(0, (screenSize.height * 0.08f).roundToInt())
            val exitSlide = IntOffset(0, -(screenSize.height * 0.08f).roundToInt())
            (fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.92f) + slideIn(enterOffsetSpec) { enterSlide })
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 0.92f) + slideOut(exitOffsetSpec) { exitSlide })
        }
        // 淡入淡出：旧内容淡出 → 新内容淡入（Material Motion Fade Through）。
        SettingsTransitionStyle.FADE_THROUGH -> {
            val enterSpec = tween<Float>(durationMillis = 220, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
            val exitSpec = tween<Float>(durationMillis = 150, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            (fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.95f))
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 1.05f))
        }
        // 弹性缩放：带回弹的弹簧（M3 Expressive）。
        SettingsTransitionStyle.EXPRESSIVE -> {
            val enterSpring = spring<Float>(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)
            val exitSpec = tween<Float>(durationMillis = 200, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            (fadeIn(tween(durationMillis = 200)) + scaleIn(enterSpring, initialScale = 0.8f) + slideIn(tween(durationMillis = 300)) { offset })
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 0.9f))
        }
        // 圆形揭示：以被点条目为锚点，小圆放大成整页；退出时收拢回原锚点（Mochi 风格）。
        SettingsTransitionStyle.CIRCULAR_REVEAL -> {
            val enterSpec = tween<Float>(durationMillis = 420, easing = SettingsPageEnterEasing)
            val exitSpec = tween<Float>(durationMillis = 260, easing = SettingsPageExitEasing)
            (fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.3f, transformOrigin = revealOrigin))
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 1.08f, transformOrigin = revealOrigin))
        }
        // 高度缩放：新页面从下方抬升并轻微放大，旧页面缩回下层（Material Motion Elevation Scale）。
        SettingsTransitionStyle.ELEVATION_SCALE -> {
            val enterSpec = tween<Float>(durationMillis = 360, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
            val exitSpec = tween<Float>(durationMillis = 240, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            val enterOffsetSpec = tween<IntOffset>(durationMillis = 360, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))
            val exitOffsetSpec = tween<IntOffset>(durationMillis = 240, easing = CubicBezierEasing(0.4f, 0f, 1f, 1f))
            val enterSlide = IntOffset(0, (screenSize.height * 0.05f).roundToInt())
            val exitSlide = IntOffset(0, -(screenSize.height * 0.03f).roundToInt())
            (fadeIn(enterSpec) + scaleIn(enterSpec, initialScale = 0.92f) + slideIn(enterOffsetSpec) { enterSlide })
                .togetherWith(fadeOut(exitSpec) + scaleOut(exitSpec, targetScale = 1.06f) + slideOut(exitOffsetSpec) { exitSlide })
        }
    }
}

private fun Modifier.blockInactiveSettingsPage(blocked: Boolean): Modifier = if (blocked) {
    clearAndSetSemantics { hideFromAccessibility() }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }
    }
} else {
    this
}

@Composable
internal fun SettingsPageTransitionHost(
    activePage: SettingsPage?,
    isolateAdvancedGlassTransitions: Boolean,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = false,
    onBack: () -> Unit = {},
    content: @Composable (SettingsPage?) -> Unit
) {
    var displayedPage by remember { mutableStateOf(activePage) }
    var settledPage by remember { mutableStateOf(activePage) }
    val currentActivePage by rememberUpdatedState(activePage)
    val screenSize = LocalWindowInfo.current.containerSize
    val transitionStyle by AppContainer.settingsRepo.settingsTransitionStyleFlow
        .collectAsStateWithLifecycle(initialValue = SettingsTransitionStyle.CONTAINER)
    // 返回手势按进度拖动缩放淡入的转场；拖到上一级后松手要立刻切换显示页，否则转场会先回弹
    val pageTransition = rememberHostPredictiveBackTransition(
        targetState = displayedPage,
        backEnabled = backEnabled && displayedPage == activePage,
        backTargetState = activePage?.backTargetPage(),
        onBack = { seekedToBackTarget ->
            val backTarget = currentActivePage?.backTargetPage()
            onBack()
            if (seekedToBackTarget) displayedPage = backTarget
        },
        label = "settings_page_switch"
    )
    val transitionIdle = !pageTransition.isRunning &&
        pageTransition.currentState == pageTransition.targetState
    // 连点时只保留最新请求，先完成当前交接，避免中断后旧场景被提前移除
    if (transitionIdle && settledPage == pageTransition.currentState && displayedPage != activePage) {
        displayedPage = activePage
    }
    pageTransition.AnimatedContent(
        modifier = modifier.fillMaxSize().clipToBounds(),
        contentAlignment = Alignment.Center,
        transitionSpec = {
            settingsPageContentTransform(
                origin = SettingsTransitionOrigin.bounds,
                screenSize = screenSize,
                style = transitionStyle
            ).using(SizeTransform(clip = true))
        }
    ) { page ->
        val sceneAlpha = transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) {
                    tween(
                        durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS,
                        easing = SettingsPageEnterEasing
                    )
                } else {
                    tween(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
                }
            },
            label = "settings_glass_opacity"
        ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
        val blocked by remember(page, activePage, displayedPage, sceneAlpha) {
            derivedStateOf { page != activePage || page != displayedPage || sceneAlpha.value <= 0f }
        }
        val parentGlassOpacity = LocalAdvancedGlassSceneOpacity.current
        val glassOpacity = remember(parentGlassOpacity, sceneAlpha) {
            { parentGlassOpacity() * sceneAlpha.value }
        }
        Box(Modifier.fillMaxSize().testTag(settingsPageTransitionSceneTag(page))) {
            Box(Modifier.fillMaxSize().blockInactiveSettingsPage(blocked)) {
                AdvancedGlassNavigationHandoff(
                    enabled = shouldHandoffGlass(isolateAdvancedGlassTransitions, transition.isRunning)
                ) {
                    AdvancedGlassScene(
                        active = shouldShowActiveGlassScene(isolateAdvancedGlassTransitions, page, activePage)
                    ) {
                        CompositionLocalProvider(LocalAdvancedGlassSceneOpacity provides glassOpacity) {
                            content(page)
                        }
                    }
                }
            }
        }
    }
    // 完成动画后先提交旧场景清理，避免切回上一页时复用尚未退出的场景
    SideEffect {
        if (transitionIdle) {
            settledPage = pageTransition.currentState
        }
    }
    LaunchedEffect(transitionIdle) {
        if (transitionIdle) SettingsTransitionOrigin.clear()
    }
}

@Composable
internal fun PhoneSettingsPageTransitionHost(
    activePage: SettingsPage?,
    isolateAdvancedGlassTransitions: Boolean,
    backEnabled: Boolean,
    onBack: () -> Unit,
    content: @Composable (SettingsPage?) -> Unit
) {
    // 返回手势按进度拖动同一个转场，松手后返回上一级，取消时回弹
    val pageTransition = rememberHostPredictiveBackTransition(
        targetState = activePage,
        backEnabled = backEnabled,
        backTargetState = activePage?.backTargetPage(),
        onBack = { onBack() },
        label = "settings_page_switch"
    )
    val screenSize = LocalWindowInfo.current.containerSize
    val transitionStyle by AppContainer.settingsRepo.settingsTransitionStyleFlow
        .collectAsStateWithLifecycle(initialValue = SettingsTransitionStyle.CONTAINER)
    pageTransition.AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            settingsPageContentTransform(
                origin = SettingsTransitionOrigin.bounds,
                screenSize = screenSize,
                style = transitionStyle
            ).using(SizeTransform(clip = true))
        }
    ) { page ->
        Box(Modifier.fillMaxSize().testTag(settingsPageTransitionSceneTag(page))) {
            AdvancedGlassNavigationHandoff(
                enabled = shouldHandoffGlass(isolateAdvancedGlassTransitions, transition.isRunning)
            ) {
                AdvancedGlassScene(
                    active = shouldShowActiveGlassScene(isolateAdvancedGlassTransitions, page, activePage)
                ) {
                    content(page)
                }
            }
        }
    }
    LaunchedEffect(activePage) {
        SettingsTransitionOrigin.clear()
    }
}
