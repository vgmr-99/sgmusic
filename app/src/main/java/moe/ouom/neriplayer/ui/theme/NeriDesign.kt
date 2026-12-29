package moe.ouom.neriplayer.ui.theme

import android.animation.ValueAnimator
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.data.model.settings.appearance.NeriMotionPreset
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import ui.feice.mochi.anim.MochiSprings

/**
 * Style-dependent geometry shared by pages, dialogs and chrome. Colors and type live in
 * MaterialTheme so stock Material components follow the active style automatically.
 */
@Immutable
data class NeriDesignTokens(
    val style: UiStyle,
    val cardShape: Shape,
    val groupShape: Shape,
    val controlShape: Shape,
    val chipShape: Shape,
    val coverSmallShape: Shape,
    val coverLargeShape: Shape,
    val dialogShape: Shape,
    val sheetShape: Shape,
    val menuShape: Shape,
    val miniPlayerShape: Shape,
    val pageHorizontalPadding: Dp,
    val sectionSpacing: Dp,
    val hairlineAlpha: Float,
    val pressScaleEnabled: Boolean,
    val liquidGlass: Boolean = false
) {
    val isClean: Boolean get() = style == UiStyle.Clean
}

internal val MaterialDesignTokens = NeriDesignTokens(
    style = UiStyle.Material,
    cardShape = RoundedCornerShape(16.dp),
    groupShape = RoundedCornerShape(24.dp),
    controlShape = RoundedCornerShape(16.dp),
    chipShape = RoundedCornerShape(12.dp),
    coverSmallShape = RoundedCornerShape(10.dp),
    coverLargeShape = RoundedCornerShape(16.dp),
    dialogShape = RoundedCornerShape(28.dp),
    sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    menuShape = RoundedCornerShape(16.dp),
    miniPlayerShape = RoundedCornerShape(24.dp),
    pageHorizontalPadding = 16.dp,
    sectionSpacing = 20.dp,
    hairlineAlpha = 0f,
    pressScaleEnabled = false
)

internal val CleanDesignTokens = NeriDesignTokens(
    style = UiStyle.Clean,
    cardShape = ContinuousRoundedCornerShape(20.dp),
    groupShape = ContinuousRoundedCornerShape(22.dp),
    controlShape = CircleShape,
    chipShape = CircleShape,
    coverSmallShape = ContinuousRoundedCornerShape(10.dp),
    coverLargeShape = ContinuousRoundedCornerShape(18.dp),
    dialogShape = ContinuousRoundedCornerShape(30.dp),
    sheetShape = ContinuousRoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    menuShape = ContinuousRoundedCornerShape(18.dp),
    miniPlayerShape = ContinuousRoundedCornerShape(22.dp),
    pageHorizontalPadding = 20.dp,
    sectionSpacing = 28.dp,
    hairlineAlpha = 0.06f,
    pressScaleEnabled = true
)

internal fun neriDesignTokensFor(style: UiStyle): NeriDesignTokens = when (style) {
    UiStyle.Material -> MaterialDesignTokens
    UiStyle.Clean -> CleanDesignTokens
}

val LocalNeriDesign = staticCompositionLocalOf { MaterialDesignTokens }

/** True while a custom background image is shown; clean chrome must stay translucent over it. */
val LocalHasCustomBackground = staticCompositionLocalOf { false }

object NeriDesign {
    val tokens: NeriDesignTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalNeriDesign.current

    val isClean: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalNeriDesign.current.isClean
}

/**
 * Transition builders run outside composition (NavHost lambdas, seekable transitions), so the
 * active style is mirrored here. Written from the root theme on every style change.
 */
object NeriMotionStyle {
    @Volatile
    var clean: Boolean = false

    /** 用户在设置里关闭界面动效时为 false，弹簧统一退化为近乎瞬时落位。 */
    @Volatile
    var userMotionEnabled: Boolean = true

    @Volatile
    var userMotionSpeed: Float = NeriMotionScale.DefaultSpeed

    @Volatile
    var motionPreset: NeriMotionPreset = NeriMotionPreset.Balanced
}

/**
 * Non-linear motion vocabulary. Easing curves follow the emphasized family; springs are
 * critically-near damped so they settle without visible wobble on 60 Hz panels.
 *
 * 零重组纪律（Silky Motion 底座）：高频视觉值只写进 `Modifier.graphicsLayer {}` 或 `Canvas`
 * 绘制阶段，用 `Animatable` 驱动、用 `derivedStateOf` 收敛派生状态；严禁动画
 * width / height / padding，触控按压 80–150ms 内反馈且位移 <2px、不改布局边界。
 */
object NeriMotion {
    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val SmoothInOut: Easing = CubicBezierEasing(0.45f, 0f, 0.15f, 1f)
    val EmphasizedAccelerateSoft: Easing = CubicBezierEasing(0.55f, 0f, 0.3f, 1f)

    const val SmoothDamping = 0.88f
    const val SmoothStiffness = 380f
    const val SnappyDamping = 0.8f
    const val SnappyStiffness = 700f
    const val BouncyDamping = 0.7f
    const val BouncyStiffness = 460f
    const val IconPopDamping = 0.6f
    const val IconPopStiffness = 500f
    // 导航栏选中药丸的行程弹簧：对齐 Lejing NavigationDock 的 400ms 临界阻尼行程。
    const val NavigationTravelDamping = 0.92f
    const val NavigationTravelStiffness = 300f

    /** 关闭动效时的刚度：临界阻尼 + 极高刚度，近乎瞬时落到终态且不过冲。 */
    private const val DisabledStiffness = 10000f

    /**
     * 统一弹簧入口：按用户速度与风格缩放刚度/阻尼，关闭动效时近乎瞬时。
     * 默认（均衡 + 1.0×）为恒等缩放，既有手感不变。
     */
    private fun <T> scaledSpring(
        dampingRatio: Float,
        stiffness: Float,
        visibilityThreshold: T?
    ): SpringSpec<T> {
        if (!NeriMotionStyle.userMotionEnabled) {
            return spring(1f, DisabledStiffness, visibilityThreshold)
        }
        return spring(
            NeriMotionScale.scaledDamping(dampingRatio, NeriMotionStyle.motionPreset),
            NeriMotionScale.scaledStiffness(
                stiffness,
                NeriMotionStyle.userMotionSpeed,
                NeriMotionStyle.motionPreset
            ),
            visibilityThreshold
        )
    }

    fun <T> smooth(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(SmoothDamping, SmoothStiffness, visibilityThreshold)

    fun <T> snappy(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(SnappyDamping, SnappyStiffness, visibilityThreshold)

    fun <T> bouncy(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(BouncyDamping, BouncyStiffness, visibilityThreshold)

    /** 导航栏选中药丸在标签间滑动的行程弹簧（约 400ms 落位）。 */
    fun <T> navigationTravel(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(NavigationTravelDamping, NavigationTravelStiffness, visibilityThreshold)

    // ---- Duration tokens：全局时长的唯一事实来源，替代散落的局部常量 ----
    /** 图标切换、色彩、chip 选中态等微交互。 */
    const val DurationFast = 150
    /** 容器/指示器/迷你条等常规过渡。 */
    const val DurationNormal = 220
    /** 页面转场、BottomSheet、morph 收尾等大件。 */
    const val DurationLarge = 300
    /** 启动编排、封面飞行收尾等表达性时刻。 */
    const val DurationExpressive = 450

    /**
     * 交互确认类弹簧：对话框弹出、按压回弹等需要"利落但不弹"的场景。
     * 收编原先散落的 DialogEnter(1f/900)、PressScale(1f/1000) 等局部常量。
     */
    fun <T> interactive(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(1f, 800f, visibilityThreshold)

    /**
     * 图标 pop 弹簧：红心收藏、播放/暂停切换等需要一点弹性的小图标。
     * 比 bouncy 略收，比默认 spring 更有生命力。
     */
    fun <T> iconPop(visibilityThreshold: T? = null): SpringSpec<T> =
        scaledSpring(IconPopDamping, IconPopStiffness, visibilityThreshold)

    /**
     * 带初速度的丝滑弹簧：手势松手时把手指速度交给弹簧，避免「先停住再弹一下」的断层。
     * 当前 Compose 版本的 [SpringSpec] 不携带初速度，调用方需同时向
     * `Animatable.animateTo(target, animationSpec = silkySpring(v), initialVelocity = v)`
     * 传入同一速度；不传初速度时与 [smooth] 完全等价。
     */
    fun <T> silkySpring(
        initialVelocity: Float,
        dampingRatio: Float = SmoothDamping,
        stiffness: Float = SmoothStiffness,
        visibilityThreshold: T? = null
    ): SpringSpec<T> {
        require(initialVelocity.isFinite()) { "initialVelocity must be finite" }
        return scaledSpring(dampingRatio, stiffness, visibilityThreshold)
    }

    /**
     * Mochi 弹簧预设（SwiftUI 的 duration + bounce 语义）：与 [silkySpring] 并存，
     * 新动效优先走这里，旧调用点保持原签名不动。bounce 为 0 时临界阻尼不回弹。
     */
    fun <T> mochiSmooth(
        durationMillis: Int = 400,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = MochiSprings.smooth(
        scaledMochiDuration(durationMillis),
        NeriMotionScale.scaledBounce(extraBounce, NeriMotionStyle.motionPreset),
        visibilityThreshold
    )

    /** 利落、带一点回弹的 Mochi 弹簧（默认 340ms / bounce 0.15）。 */
    fun <T> mochiSnappy(
        durationMillis: Int = 340,
        extraBounce: Double = 0.0,
        visibilityThreshold: T? = null
    ): SpringSpec<T> = MochiSprings.snappy(
        scaledMochiDuration(durationMillis),
        NeriMotionScale.scaledBounce(extraBounce, NeriMotionStyle.motionPreset),
        visibilityThreshold
    )

    /** 分组弹簧入口：时长与回弹取分组参数，再叠加用户速度与风格；关闭时近乎瞬时。 */
    fun <T> group(
        group: NeriMotionGroup,
        visibilityThreshold: T? = null
    ): SpringSpec<T> {
        if (!NeriMotionStyle.userMotionEnabled) {
            return spring(1f, DisabledStiffness, visibilityThreshold)
        }
        return MochiSprings.smooth(
            NeriMotionScale.scaledDurationMillis(
                group,
                NeriMotionStyle.userMotionSpeed,
                motionEnabled = true,
                preset = NeriMotionStyle.motionPreset
            ),
            NeriMotionScale.scaledBounce(group.bounce, NeriMotionStyle.motionPreset),
            visibilityThreshold
        )
    }

    private fun scaledMochiDuration(durationMillis: Int): Int =
        NeriMotionScale.scaledDurationMillis(
            durationMillis,
            NeriMotionStyle.userMotionSpeed,
            NeriMotionStyle.userMotionEnabled,
            NeriMotionStyle.motionPreset
        ).coerceAtLeast(1)

    /**
     * 低动态统一退化入口：读取系统动画缩放（与 [moe.ouom.neriplayer.ui.component.playback.WaveformSlider]
     * 同源）。返回 false 时所有新动效直接落到最终态，不残留按压缩放、光点或中间帧。
     * 应在绘制阶段或非重组路径读取，避免高频重组。
     */
    @Composable
    @ReadOnlyComposable
    fun motionEnabled(): Boolean =
        ValueAnimator.areAnimatorsEnabled() && NeriMotionStyle.userMotionEnabled
}
