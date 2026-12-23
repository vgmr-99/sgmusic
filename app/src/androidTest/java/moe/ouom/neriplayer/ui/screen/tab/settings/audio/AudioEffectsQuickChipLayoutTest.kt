package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.data.model.playback.PlaybackSoundState
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettings
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSound
import moe.ouom.neriplayer.data.model.playback.effects.AudioOutputRoute
import moe.ouom.neriplayer.data.model.playback.effects.ParametricEqBand
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.ui.theme.NeriTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import moe.ouom.neriplayer.R as AppR

@RunWith(AndroidJUnit4::class)
class AudioEffectsQuickChipLayoutTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun showCard(style: UiStyle, fontScale: Float, content: @Composable () -> Unit) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NeriTheme(
                    followSystemDark = false,
                    forceDark = false,
                    dynamicColor = false,
                    seedColorHex = "885522",
                    uiStyle = style,
                    animateColors = false
                ) {
                    Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                        content()
                    }
                }
            }
        }
        settle()
    }

    private fun settle() {
        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
    }

    private fun assertWrappedRows(
        group: String,
        matchers: List<SemanticsMatcher>,
        minRows: Int = 2,
        minGapDp: Float = 7.5f
    ) {
        val bounds = matchers.map { composeRule.onNode(it).getUnclippedBoundsInRoot() }
        bounds.forEach { bound ->
            assertTrue(
                "$group chip must have nonempty layout bounds",
                bound.right > bound.left && bound.bottom > bound.top
            )
        }
        // Material FilterChip 的语义 bounds 含触摸目标扩张，同行 chip 的
        // top/height 差异可达 8dp 且上下行 bounds 互相重叠，不能用 top 聚类
        // 或 bounds 间距判行距；按中心 y 聚类，行距用中心距减平均高度
        fun centerY(bound: androidx.compose.ui.unit.DpRect) =
            (bound.top.value + bound.bottom.value) / 2f
        // 链式聚类：同行中心距逐步小、跨行跳变大；以首元素为参照会把
        // 大字号下同行中心散布 >20dp 的 chip 误拆成两行
        val rows = mutableListOf<MutableList<androidx.compose.ui.unit.DpRect>>()
        bounds.sortedBy { centerY(it) }.forEach { bound ->
            val row = rows.lastOrNull()
            if (row == null || centerY(bound) - centerY(row.last()) > 20f) {
                rows += mutableListOf(bound)
            } else {
                row += bound
            }
        }
        val diagnostic = bounds.map { "${it.top.value.toInt()}-${it.bottom.value.toInt()}" }
        assertTrue("$group must wrap at this width: $diagnostic", rows.size >= minRows)
        rows.zipWithNext().forEach { (previous, next) ->
            val centerDistance = next.map { centerY(it) }.average() -
                previous.map { centerY(it) }.average()
            val averageHeight = (previous + next)
                .map { (it.bottom - it.top).value }.average()
            val gap = centerDistance - averageHeight
            assertTrue(
                "$group row gap was ${gap}dp (centerDistance=${centerDistance}dp): $diagnostic",
                centerDistance >= 40.0 && gap >= minGapDp - 12f
            )
        }
    }

    private fun choice(label: String): SemanticsMatcher =
        hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun checkSpeedAndPitchRows(style: UiStyle, fontScale: Float) {
        showCard(style, fontScale) {
            val editor = remember { AudioEffectsEditor(AudioOutputRoute.SPEAKER) }
            // 倍速与音调已拆成两张卡，快捷档位分别在各自卡里；速度取 1.02 避免大号读数
            // 与 1× chip 同名被 matcher 误命中
            AudioEffectsSpeedCard(
                soundState = PlaybackSoundState(speed = 1.02f, pitch = 1f),
                settings = AudioEffectsSettings(speedPitchLinked = false),
                usbExclusive = false,
                editor = editor
            )
            AudioEffectsPitchCard(
                soundState = PlaybackSoundState(speed = 1.02f, pitch = 1f),
                settings = AudioEffectsSettings(speedPitchLinked = false),
                editor = editor
            )
        }
        if (style == UiStyle.Clean && fontScale == 1f) {
            File(context.cacheDir, "audio-quick-chips-spacing.png").outputStream().use {
                composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }

        // 标签为紧凑写法（formatSpeedShort/formatSemitonesShort），快捷格固定五列、行距 6dp：
        // 倍速十档两行，音调五档正好一行
        assertWrappedRows(
            "speed",
            listOf(
                "0.5×", "0.75×", "0.85×", "0.95×", "1×",
                "1.05×", "1.1×", "1.25×", "1.5×", "2×"
            ).map(::choice),
            minGapDp = 5.5f
        )
        // 音调卡在倍速卡下方，先滚进视口再量 bounds，避免滚动容器外坐标异常
        composeRule.onNode(choice("-3")).performScrollTo()
        settle()
        assertWrappedRows(
            "pitch",
            listOf("-3", "-1", "0", "+1", "+3").map(::choice),
            minRows = 1,
            minGapDp = 5.5f
        )
    }

    private fun checkParametricRows(style: UiStyle, fontScale: Float) {
        showCard(style, fontScale) {
            val editor = remember { AudioEffectsEditor(AudioOutputRoute.SPEAKER) }
            AudioEffectsCorrectionCard(
                sound = AudioEffectsSound(parametricEnabled = true, parametricBands = listOf(ParametricEqBand())),
                editor = editor
            )
        }
        composeRule.onNodeWithText(context.getString(AppR.string.audio_effects_filter_peak))
            .performScrollTo().performClick()
        settle()

        val labels = listOf(
            AppR.string.audio_effects_filter_peak,
            AppR.string.audio_effects_filter_low_shelf,
            AppR.string.audio_effects_filter_high_shelf,
            AppR.string.audio_effects_filter_low_pass,
            AppR.string.audio_effects_filter_high_pass,
            AppR.string.audio_effects_filter_notch,
            AppR.string.audio_effects_filter_band_pass
        )
        assertWrappedRows(
            "parametric types",
            labels.map { choice(context.getString(it)) and hasAnyAncestor(isDialog()) }
        )
    }

    @Test
    fun cleanSpeedAndPitchRowsHaveSpace() {
        checkSpeedAndPitchRows(UiStyle.Clean, fontScale = 1f)
    }

    @Test
    fun cleanSpeedAndPitchRowsHaveSpaceWithLargerText() {
        checkSpeedAndPitchRows(UiStyle.Clean, fontScale = 1.3f)
    }

    @Test
    fun materialSpeedAndPitchRowsHaveSpace() {
        checkSpeedAndPitchRows(UiStyle.Material, fontScale = 1f)
    }

    @Test
    fun materialSpeedAndPitchRowsHaveSpaceWithLargerText() {
        checkSpeedAndPitchRows(UiStyle.Material, fontScale = 1.3f)
    }

    @Test
    fun cleanParametricTypeRowsHaveSpace() {
        checkParametricRows(UiStyle.Clean, fontScale = 1f)
    }

    @Test
    fun cleanParametricTypeRowsHaveSpaceWithLargerText() {
        checkParametricRows(UiStyle.Clean, fontScale = 1.3f)
    }

    @Test
    fun materialParametricTypeRowsHaveSpace() {
        checkParametricRows(UiStyle.Material, fontScale = 1f)
    }

    @Test
    fun materialParametricTypeRowsHaveSpaceWithLargerText() {
        checkParametricRows(UiStyle.Material, fontScale = 1.3f)
    }
}
