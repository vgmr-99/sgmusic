package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.data.model.playback.PlaybackSoundState
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsBuiltInPresets
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsPresetCategory
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsProfile
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettings
import moe.ouom.neriplayer.data.model.playback.effects.AudioOutputRoute
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.ui.theme.NeriTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "zh-rCN-w360dp-h1000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AudioEffectsPresetLayoutTest {

    /** 等宽列平分像素时允许的取整误差（单位为像素） */
    private companion object {
        const val ROUNDING_TOLERANCE = 1.5f
    }

    @get:Rule
    val composeRule = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun checkPresetGridAlignment(fontScale: Float) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                NeriTheme(
                    followSystemDark = false,
                    forceDark = false,
                    dynamicColor = false,
                    seedColorHex = "885522",
                    uiStyle = UiStyle.Clean,
                    animateColors = false
                ) {
                    Column(Modifier.width(300.dp)) {
                        AudioEffectsPresetCard(
                            settings = AudioEffectsSettings(),
                            profile = AudioEffectsProfile(),
                            editor = AudioEffectsEditor(AudioOutputRoute.SPEAKER)
                        )
                    }
                }
            }
        }

        AudioEffectsPresetCategory.entries.forEach { category ->
            composeRule.onNodeWithText(context.getString(category.tabLabelRes())).performClick()
            val presets = AudioEffectsBuiltInPresets.filter { it.category == category }
            val bounds = presets.map { preset ->
                composeRule.onNodeWithTag(PRESET_TILE_TAG_PREFIX + preset.id).getBoundsInRoot()
            }
            val rows = bounds.groupBy { it.top.value.roundToInt() }.toSortedMap().values.toList()

            // 固定三列：满三块才换行，最后一行可以不满
            assertEquals("$category row count", (presets.size + PRESET_GRID_COLUMNS - 1) / PRESET_GRID_COLUMNS, rows.size)
            rows.forEach { row -> assertTrue("$category has at most three tiles per row", row.size <= PRESET_GRID_COLUMNS) }

            // 等宽等高。三列平分奇数像素时，相邻列最多相差 1 个物理像素，属于取整误差；
            // 高度由固定槽位决定，不随文字变化，所以要求完全相等
            val heights = presets.indices.associate { index ->
                presets[index].id to (bounds[index].bottom.value - bounds[index].top.value)
            }
            val tileWidth = bounds.first().right.value - bounds.first().left.value
            val tileHeight = bounds.first().bottom.value - bounds.first().top.value
            bounds.forEachIndexed { index, tile ->
                assertEquals(
                    "$category tile width ${presets[index].id}",
                    tileWidth,
                    tile.right.value - tile.left.value,
                    ROUNDING_TOLERANCE
                )
                assertEquals(
                    "$category tile height ${presets[index].id} heights=$heights",
                    tileHeight,
                    tile.bottom.value - tile.top.value,
                    0.01f
                )
            }

            // 每一行的第 n 块都落在同一列上
            rows.forEach { row ->
                row.forEachIndexed { column, tile ->
                    assertEquals(
                        "$category column $column",
                        bounds[column].left.value,
                        tile.left.value,
                        ROUNDING_TOLERANCE
                    )
                }
            }

            // 行距一致
            rows.zipWithNext().forEach { (above, below) ->
                val gap = below.first().top.value - above.first().bottom.value
                assertTrue("$category row gap was ${gap}dp", gap >= 7.5f)
                assertEquals("$category uniform row gap", 8f, gap, ROUNDING_TOLERANCE)
            }
        }
    }

    @Test
    fun `preset tiles form an aligned three column grid in every category`() {
        checkPresetGridAlignment(fontScale = 1f)
    }

    @Test
    fun `preset tiles keep the same grid with larger text`() {
        checkPresetGridAlignment(fontScale = 1.3f)
    }
}
