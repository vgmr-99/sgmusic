package moe.ouom.neriplayer.ui.screen.nowplaying.cover

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import moe.ouom.neriplayer.ui.component.playback.NowPlayingActionBarShape
import moe.ouom.neriplayer.ui.component.playback.requiresSurface
import moe.ouom.neriplayer.ui.component.playback.usesGlassSurface
import moe.ouom.neriplayer.ui.component.playback.usesLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 底部功能键形态决策测试。
 *
 * 关键约束：用户关掉「工具栏底座」设置后，悬浮底座形态必须降级为纯图标，
 * 既有的底座开关不能因为新增样式而失效。
 */
class NowPlayingActionBarShapeTest {

    @Test
    fun `dock degrades to plain when the dock setting is off`() {
        assertEquals(
            NowPlayingActionBarShape.PLAIN,
            resolveNowPlayingActionBarShape(NowPlayingActionBarShape.DOCK, dockEnabled = false)
        )
    }

    @Test
    fun `label style is never affected by the dock setting`() {
        assertEquals(
            NowPlayingActionBarShape.LABEL,
            resolveNowPlayingActionBarShape(NowPlayingActionBarShape.LABEL, dockEnabled = false)
        )
        assertEquals(
            NowPlayingActionBarShape.LABEL,
            resolveNowPlayingActionBarShape(NowPlayingActionBarShape.LABEL, dockEnabled = true)
        )
    }

    @Test
    fun `surface and label flags match the style contract`() {
        assertTrue(NowPlayingActionBarShape.DOCK.requiresSurface())
        assertTrue(NowPlayingActionBarShape.GLASS.requiresSurface())
        assertFalse(NowPlayingActionBarShape.LABEL.requiresSurface())
        assertFalse(NowPlayingActionBarShape.PLAIN.requiresSurface())

        assertTrue(NowPlayingActionBarShape.LABEL.usesLabels())
        assertFalse(NowPlayingActionBarShape.DOCK.usesLabels())
        assertFalse(NowPlayingActionBarShape.PLAIN.usesLabels())
    }

    @Test
    fun `toolbar decoration follows the bar style and active state`() {
        val label = resolveNowPlayingToolbarDecoration(
            NowPlayingActionBarShape.LABEL, "队列", true, Color.Red, Color.Blue
        )
        assertEquals("队列", label.label)
        assertNull(label.shape)
        assertEquals(Color.Transparent, label.color)

        val glassActive = resolveNowPlayingToolbarDecoration(
            NowPlayingActionBarShape.GLASS, "队列", true, Color.Red, Color.Blue
        )
        assertNull(glassActive.label)
        assertEquals(CircleShape, glassActive.shape)
        assertEquals(Color.White.copy(alpha = 0.20f), glassActive.color)

        val glassInactive = resolveNowPlayingToolbarDecoration(
            NowPlayingActionBarShape.GLASS, "队列", false, Color.Red, Color.Blue
        )
        assertNull(glassInactive.label)
        assertNull(glassInactive.shape)
        assertEquals(Color.Transparent, glassInactive.color)

        listOf(NowPlayingActionBarShape.DOCK, NowPlayingActionBarShape.PLAIN).forEach { style ->
            listOf(true, false).forEach { active ->
                val decoration = resolveNowPlayingToolbarDecoration(
                    style, "队列", active, Color.Red, Color.Blue
                )
                assertNull(decoration.label)
                assertNull(decoration.shape)
                assertEquals(Color.Transparent, decoration.color)
            }
        }
    }

    @Test
    fun `dock spec keeps glass and card surfaces distinct`() {
        val glass = resolveNowPlayingCoverToolbarDockSpec(
            glass = true,
            surfaceColor = Color.Red,
            outlineColor = Color.Blue
        )
        assertEquals(Color.Red.copy(alpha = 0.18f), glass.surfaceColor)
        assertEquals(Color.White.copy(alpha = 0.22f), glass.borderColor)

        val card = resolveNowPlayingCoverToolbarDockSpec(
            glass = false,
            surfaceColor = Color.Red,
            outlineColor = Color.Blue
        )
        assertEquals(Color.Red.copy(alpha = 0.40f), card.surfaceColor)
        assertEquals(Color.Blue.copy(alpha = 0.12f), card.borderColor)
        assertNotEquals(glass.shape, card.shape)
    }

    @Test
    fun `lyrics toolbar is active only when lyrics are available and showing`() {
        assertTrue(nowPlayingLyricsToolbarActive(lyricsAvailable = true, lyricsShowing = true))
        assertFalse(nowPlayingLyricsToolbarActive(lyricsAvailable = true, lyricsShowing = false))
        assertFalse(nowPlayingLyricsToolbarActive(lyricsAvailable = false, lyricsShowing = true))
        assertFalse(nowPlayingLyricsToolbarActive(lyricsAvailable = false, lyricsShowing = false))
    }

    @Test
    fun `decoration background is applied only when the decoration has a shape`() {
        val plain = NowPlayingToolbarItemDecoration(label = "歌词")
        assertSame(Modifier, Modifier.toolbarDecorationBackground(plain))

        val highlighted = NowPlayingToolbarItemDecoration(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.20f)
        )
        assertNotEquals(Modifier, Modifier.toolbarDecorationBackground(highlighted))
    }

    @Test
    fun `glass is the only style with a translucent surface`() {
        assertTrue(NowPlayingActionBarShape.GLASS.usesGlassSurface())
        assertFalse(NowPlayingActionBarShape.DOCK.usesGlassSurface())
        assertFalse(NowPlayingActionBarShape.LABEL.usesGlassSurface())
    }

    @Test
    fun `navigation bars padding applies only outside wide landscape`() {
        assertSame(Modifier, Modifier.toolbarNavigationBarsPadding(wideLandscape = true, Modifier.padding(1.dp)))
        assertNotEquals(Modifier, Modifier.toolbarNavigationBarsPadding(wideLandscape = false, Modifier.padding(1.dp)))
    }
}
