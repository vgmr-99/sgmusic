package moe.ouom.neriplayer.ui.screen.tab.settings.audio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import moe.ouom.neriplayer.data.model.playback.PlaybackSoundState
import moe.ouom.neriplayer.data.model.playback.effects.AudioEffectsSettings
import moe.ouom.neriplayer.data.model.playback.effects.AudioOutputRoute
import moe.ouom.neriplayer.data.model.settings.appearance.UiStyle
import moe.ouom.neriplayer.ui.theme.NeriTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "zh-rCN-w360dp-h1000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AudioEffectsSpeedLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            NeriTheme(
                followSystemDark = false,
                forceDark = false,
                dynamicColor = false,
                seedColorHex = "885522",
                uiStyle = UiStyle.Clean,
                animateColors = false
            ) {
                Column(Modifier.width(300.dp)) { content() }
            }
        }
    }

    /** 每行的格子等宽等高，并且第 n 个格子始终落在第 n 列 */
    private fun assertAlignedGrid(labels: List<String>, perRow: Int) {
        assertEquals("labels must be unique to find every cell", labels.size, labels.toSet().size)
        // 快捷档位带“已选中”语义；大号读数是普通按钮，同样的文字（如 1×）只匹配档位
        val selectable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)
        val bounds = labels.map { label ->
            composeRule.onNode(hasText(label) and selectable).getBoundsInRoot()
        }
        // 等宽列平分像素时，相邻列最多相差 1 个物理像素，属于取整误差
        bounds.chunked(perRow).forEach { row ->
            val first = row.first()
            row.forEachIndexed { column, cell ->
                assertEquals(
                    "cell width",
                    first.right.value - first.left.value,
                    cell.right.value - cell.left.value,
                    ROUNDING_TOLERANCE
                )
                assertEquals(
                    "cell height",
                    first.bottom.value - first.top.value,
                    cell.bottom.value - cell.top.value,
                    ROUNDING_TOLERANCE
                )
                assertEquals("column $column lines up", bounds[column].left.value, cell.left.value, ROUNDING_TOLERANCE)
            }
        }
    }

    private companion object {
        const val ROUNDING_TOLERANCE = 1.5f
    }

    @Test
    fun `speed quick values form two aligned rows of five`() {
        show {
            AudioEffectsSpeedCard(
                soundState = PlaybackSoundState(),
                settings = AudioEffectsSettings(),
                usbExclusive = false,
                editor = AudioEffectsEditor(AudioOutputRoute.SPEAKER)
            )
        }
        assertEquals(10, SpeedQuickValues.size)
        assertAlignedGrid(SpeedQuickValues.map(::formatSpeedShort), perRow = 5)
    }

    @Test
    fun `pitch quick values form one aligned row even while linked`() {
        show {
            AudioEffectsPitchCard(
                soundState = PlaybackSoundState(),
                settings = AudioEffectsSettings(speedPitchLinked = true),
                editor = AudioEffectsEditor(AudioOutputRoute.SPEAKER)
            )
        }
        assertAlignedGrid(PitchQuickSemitones.map(::formatSemitonesShort), perRow = 5)
    }
}
