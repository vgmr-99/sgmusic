package moe.ouom.neriplayer.ui.screen.tab.settings.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.flowOf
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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import moe.ouom.neriplayer.ui.screen.tab.settings.page.backTargetPage

// CyShineMusic app_motion.dart 容器变换规范：350ms + Cubic(0.42, 0, 0.22, 1)，
// 让设置页从被点条目「由内往外」平滑展开成整页，关闭时收拢回原处。
internal const val SETTINGS_PAGE_ENTER_DURATION_MS = 350
internal const val SETTINGS_PAGE_EXIT_DURATION_MS = 300
// CONTAINER 重叠交叉淡化：新页先淡入、旧页延迟淡出，避免两页同速交叉时中段发灰/露底；
// 缩放/位移仍走上面的 350/300，sceneAlpha 必须与这里的内容 fade 同曲线。
internal const val SETTINGS_CONTAINER_FADE_IN_MS = 260
internal const val SETTINGS_CONTAINER_FADE_OUT_MS = 220
internal const val SETTINGS_CONTAINER_FADE_OUT_DELAY_MS = 100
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
    return when (style) {
        // 容器展开：从被点条目位置放大展开，收拢回原处（CyShineMusic）。
        SettingsTransitionStyle.CONTAINER -> {
            val enterSpec = tween<Float>(durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS, easing = SettingsPageEnterEasing)
            val exitSpec = tween<Float>(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            val fadeInSpec = tween<Float>(durationMillis = SETTINGS_CONTAINER_FADE_IN_MS, easing = SettingsPageEnterEasing)
            val fadeOutSpec = tween<Float>(
                durationMillis = SETTINGS_CONTAINER_FADE_OUT_MS,
                delayMillis = SETTINGS_CONTAINER_FADE_OUT_DELAY_MS,
                easing = SettingsPageExitEasing
            )
            val enterOffsetSpec = tween<IntOffset>(durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS, easing = SettingsPageEnterEasing)
            val exitOffsetSpec = tween<IntOffset>(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            (fadeIn(fadeInSpec) + scaleIn(enterSpec, initialScale = 0.85f) + slideIn(enterOffsetSpec) { offset })
                .togetherWith(fadeOut(fadeOutSpec) + scaleOut(exitSpec, targetScale = 0.85f) + slideOut(exitOffsetSpec) { offset })
        }
        // 共享轴：真·水平推挤——新页从右缘推入 30% 宽，旧页同时向左滑出，方向感最强。
        SettingsTransitionStyle.SHARED_AXIS -> {
            val enterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
            val exitEasing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
            val enterOffsetSpec = tween<IntOffset>(durationMillis = 300, easing = enterEasing)
            val exitOffsetSpec = tween<IntOffset>(durationMillis = 300, easing = exitEasing)
            val enterSlide = IntOffset((screenSize.width * 0.30f).roundToInt(), 0)
            val exitSlide = IntOffset(-(screenSize.width * 0.30f).roundToInt(), 0)
            (fadeIn(tween(durationMillis = 240, easing = enterEasing)) + slideIn(enterOffsetSpec) { enterSlide })
                .togetherWith(fadeOut(tween(durationMillis = 200, easing = exitEasing)) + slideOut(exitOffsetSpec) { exitSlide })
        }
        // 淡入淡出：完全没有位移和缩放——旧内容干净利落地先消失，新内容随后浮现。
        SettingsTransitionStyle.FADE_THROUGH -> {
            (fadeIn(tween(durationMillis = 260, delayMillis = 110, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))))
                .togetherWith(fadeOut(tween(durationMillis = 130, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))))
        }
        // 弹性缩放：不做淡入遮掩，新页直接从 0.55 带明显回弹地弹出（果冻感），旧页向观者放大让位。
        SettingsTransitionStyle.EXPRESSIVE -> {
            val enterSpring = spring<Float>(dampingRatio = 0.5f, stiffness = 320f)
            (scaleIn(enterSpring, initialScale = 0.55f) + fadeIn(tween(durationMillis = 110)))
                .togetherWith(fadeOut(tween(durationMillis = 180, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))) +
                    scaleOut(tween(durationMillis = 180, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)), targetScale = 1.12f))
        }
        // 圆形揭示：几何交给真圆形遮罩（以被点条目为圆心扩散/收拢），这里只保留轻淡入辅助。
        SettingsTransitionStyle.CIRCULAR_REVEAL -> {
            (fadeIn(tween(durationMillis = 180, easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f))))
                .togetherWith(fadeOut(tween(durationMillis = 200, easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f))))
        }
        // 高度缩放（深度沉底）：旧页缩小、变暗、上移沉入背景层，新页从下方浮起，模拟 z 轴层级。
        SettingsTransitionStyle.ELEVATION_SCALE -> {
            val enterEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
            val exitEasing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
            val enterOffsetSpec = tween<IntOffset>(durationMillis = 320, easing = enterEasing)
            val exitOffsetSpec = tween<IntOffset>(durationMillis = 260, easing = exitEasing)
            val enterSlide = IntOffset(0, (screenSize.height * 0.10f).roundToInt())
            val exitSlide = IntOffset(0, -(screenSize.height * 0.02f).roundToInt())
            (fadeIn(tween(durationMillis = 280, easing = enterEasing)) +
                scaleIn(tween(durationMillis = 320, easing = enterEasing), initialScale = 0.94f) +
                slideIn(enterOffsetSpec) { enterSlide })
                .togetherWith(fadeOut(tween(durationMillis = 260, easing = exitEasing)) +
                    scaleOut(tween(durationMillis = 260, easing = exitEasing), targetScale = 0.94f) +
                    slideOut(exitOffsetSpec) { exitSlide })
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

/** 场景级 chrome 动画：圆形揭示的遮罩进度 + 高度缩放的沉底变暗量。 */
internal class SettingsSceneChrome(
    val reveal: State<Float>,
    val dim: State<Float>
)

@Composable
private fun rememberSettingsSceneChrome(
    transition: Transition<EnterExitState>,
    style: SettingsTransitionStyle
): SettingsSceneChrome {
    // 圆形揭示：遮罩从被点条目圆心扩散，比缩放更"挖洞"的揭示感
    val reveal = transition.animateFloat(
        transitionSpec = {
            // 非圆形揭示风格不使用遮罩：瞬时到位，避免无谓动画占用转场/延迟场景清理；
            // 仍保持 animateFloat 注册不变，只改 spec。用 snap() 而非 tween(0)：
            // 后者在 SeekableTransitionState 里是起止同点的退化片段。
            if (style != SettingsTransitionStyle.CIRCULAR_REVEAL) {
                snap()
            } else if (targetState == EnterExitState.Visible) {
                tween(SETTINGS_PAGE_ENTER_DURATION_MS + 120, easing = SettingsPageEnterEasing)
            } else {
                tween(SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            }
        },
        label = "settings_circular_reveal"
    ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
    // 高度缩放：离场页面向 0.32 的暗度沉底，进入页面保持全亮，强化"沉入下层"
    val dim = transition.animateFloat(
        transitionSpec = {
            // 非高度缩放风格不压暗：瞬时到位；仍保持 animateFloat 注册不变，只改 spec。
            if (style != SettingsTransitionStyle.ELEVATION_SCALE) {
                snap()
            } else if (targetState == EnterExitState.Visible) {
                tween(SETTINGS_PAGE_ENTER_DURATION_MS, easing = SettingsPageEnterEasing)
            } else {
                tween(SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
            }
        },
        label = "settings_elevation_dim"
    ) { state -> if (state == EnterExitState.Visible) 0f else 0.32f }
    return SettingsSceneChrome(reveal, dim)
}

/** 以指定圆心做圆形遮罩揭示；progress=1 时完全显示，0 时不可见。 */
private fun Modifier.settingsRevealClip(progress: Float, center: Offset?): Modifier {
    if (progress >= 1f) return this
    return drawWithContent {
        if (progress <= 0.001f) return@drawWithContent
        val c = center ?: Offset(size.width / 2f, size.height / 2f)
        val maxRadius = hypot(
            maxOf(c.x, size.width - c.x),
            maxOf(c.y, size.height - c.y)
        )
        val revealPath = Path().apply {
            addOval(Rect(center = c, radius = maxRadius * progress))
        }
        clipPath(revealPath) { this@drawWithContent.drawContent() }
    }
}

@Composable
internal fun SettingsPageTransitionHost(
    activePage: SettingsPage?,
    isolateAdvancedGlassTransitions: Boolean,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = false,
    onBack: () -> Unit = {},
    transitionStyleOverride: SettingsTransitionStyle? = null,
    content: @Composable (SettingsPage?) -> Unit
) {
    var displayedPage by remember { mutableStateOf(activePage) }
    var settledPage by remember { mutableStateOf(activePage) }
    val currentActivePage by rememberUpdatedState(activePage)
    val screenSize = LocalWindowInfo.current.containerSize
    val transitionStyle = rememberSettingsTransitionStyle(transitionStyleOverride)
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
    // idle 只看 currentState==targetState：fraction 跑满后 currentState 才置为
    // target，视觉段已完成；isRunning 要等 onTransitionEnd 才清，是滞后标志，
    // 拿它做队列门闩会在收尾窗口内死锁（返回程目标场景从未挂载）
    val transitionIdle = pageTransition.currentState == pageTransition.targetState
    // 连点时只保留最新请求，先完成当前交接，避免中断后旧场景被提前移除
    if (transitionIdle && settledPage == pageTransition.currentState && displayedPage != activePage) {
        displayedPage = activePage
    }
    // 转场结束不一定触发宿主重组，上面与 SideEffect 的推进都可能等不到下一次
    // composition 而永久卡在旧页（settledPage 不更新 -> 条件永假）。用
    // snapshotFlow 直接观察转场状态，落稳后提交 settledPage 并推进队列
    LaunchedEffect(pageTransition) {
        snapshotFlow {
            Triple(pageTransition.isRunning, pageTransition.currentState, currentActivePage)
        }.collect { (running, current, active) ->
            if (current == pageTransition.targetState) {
                settledPage = current
                if (displayedPage != active) displayedPage = active
            }
        }
    }
    // 按请求键控的等待者：每个新 activePage 一个，旧的自动取消（最新请求胜出）。
    // 常驻 snapshotFlow 的 settledPage 门闩在转场落稳 emission 丢失时会永久卡在
    // 旧页（返回程 Storage 场景从未挂载）；这里等转场 idle 后直接推进 displayedPage
    LaunchedEffect(activePage) {
        // 有界兜底：400ms > 段长 350ms，正常路径先走 idle；idle 信号任何形式
        // 丢失时超时后仍推进，避免 displayedPage 永久停在旧页
        withTimeoutOrNull(400) {
            snapshotFlow {
                pageTransition.currentState == pageTransition.targetState
            }.first { it }
        }
        if (displayedPage != activePage) displayedPage = activePage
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
                // 玻璃场景透明度必须与内容 fade 同曲线：CONTAINER 用交叉淡化常量，
                // 其余风格保持 350/300。
                if (targetState == EnterExitState.Visible) {
                    if (transitionStyle == SettingsTransitionStyle.CONTAINER) {
                        tween(
                            durationMillis = SETTINGS_CONTAINER_FADE_IN_MS,
                            easing = SettingsPageEnterEasing
                        )
                    } else {
                        tween(
                            durationMillis = SETTINGS_PAGE_ENTER_DURATION_MS,
                            easing = SettingsPageEnterEasing
                        )
                    }
                } else if (transitionStyle == SettingsTransitionStyle.CONTAINER) {
                    tween(
                        durationMillis = SETTINGS_CONTAINER_FADE_OUT_MS,
                        delayMillis = SETTINGS_CONTAINER_FADE_OUT_DELAY_MS,
                        easing = SettingsPageExitEasing
                    )
                } else {
                    tween(durationMillis = SETTINGS_PAGE_EXIT_DURATION_MS, easing = SettingsPageExitEasing)
                }
            },
            label = "settings_glass_opacity"
        ) { state -> if (state == EnterExitState.Visible) 1f else 0f }
        val chrome = rememberSettingsSceneChrome(transition, transitionStyle)
        val revealProgress = if (transitionStyle == SettingsTransitionStyle.CIRCULAR_REVEAL) {
            chrome.reveal.value
        } else 1f
        val blocked by remember(page, activePage, displayedPage, sceneAlpha) {
            derivedStateOf { page != activePage || page != displayedPage || sceneAlpha.value <= 0f }
        }
        val parentGlassOpacity = LocalAdvancedGlassSceneOpacity.current
        val glassOpacity = remember(parentGlassOpacity, sceneAlpha) {
            { parentGlassOpacity() * sceneAlpha.value }
        }
        Box(Modifier.fillMaxSize().testTag(settingsPageTransitionSceneTag(page))) {
            Box(
                Modifier.fillMaxSize()
                    .settingsRevealClip(revealProgress, SettingsTransitionOrigin.bounds?.center)
                    .blockInactiveSettingsPage(blocked)
            ) {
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
            // 高度缩放（深度沉底）：离场页面整体压暗，模拟沉入 z 轴下层
            if (transitionStyle == SettingsTransitionStyle.ELEVATION_SCALE && chrome.dim.value > 0.001f) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = chrome.dim.value)))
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
    transitionStyleOverride: SettingsTransitionStyle? = null,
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
    val transitionStyle = rememberSettingsTransitionStyle(transitionStyleOverride)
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
        val chrome = rememberSettingsSceneChrome(transition, transitionStyle)
        val revealProgress = if (transitionStyle == SettingsTransitionStyle.CIRCULAR_REVEAL) {
            chrome.reveal.value
        } else 1f
        Box(Modifier.fillMaxSize().testTag(settingsPageTransitionSceneTag(page))) {
            Box(
                Modifier.fillMaxSize()
                    .settingsRevealClip(revealProgress, SettingsTransitionOrigin.bounds?.center)
            ) {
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
            if (transitionStyle == SettingsTransitionStyle.ELEVATION_SCALE && chrome.dim.value > 0.001f) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = chrome.dim.value)))
            }
        }
    }
    LaunchedEffect(activePage) {
        SettingsTransitionOrigin.clear()
    }
}

/**
 * transitionStyleOverride 是为可测性留的接缝：传了 override 或容器未初始化
 * （单元测试裸 Application、安全模式）时不能读 settingsRepo——其 lazy 求值
 * 会访问未初始化的 lateinit application 直接崩溃，此时降级默认样式。
 */
@Composable
private fun rememberSettingsTransitionStyle(
    override: SettingsTransitionStyle?
): SettingsTransitionStyle {
    val stored by remember(override == null) {
        if (override == null && AppContainer.isInitialized()) {
            AppContainer.settingsRepo.settingsTransitionStyleFlow
        } else {
            flowOf(SettingsTransitionStyle.CONTAINER)
        }
    }.collectAsStateWithLifecycle(initialValue = SettingsTransitionStyle.CONTAINER)
    return override ?: stored
}
