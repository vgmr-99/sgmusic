package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingFlowingBackgroundTest {

    @Test
    fun `frame size follows the downsample factor and never collapses`() {
        assertEquals(IntSize(120, 67), resolveFlowingFrameSize(1920, 1080))
        assertEquals(IntSize(1, 1), resolveFlowingFrameSize(0, 0))
        assertEquals(IntSize(1, 1), resolveFlowingFrameSize(10, 5))
    }

    @Test
    fun `shortest hue delta wraps around the color wheel`() {
        assertEquals(20f, shortestHueDelta(350f, 10f), 0.001f)
        assertEquals(-20f, shortestHueDelta(10f, 350f), 0.001f)
        assertEquals(90f, shortestHueDelta(0f, 90f), 0.001f)
        assertEquals(0f, shortestHueDelta(45f, 45f), 0.001f)
    }

    @Test
    fun `anchor hue comes from the average cover color`() {
        assertEquals(0f, resolveFlowingAnchorHue(0xFFFF0000.toInt()), 0.01f)
        assertEquals(180f, resolveFlowingAnchorHue(0xFF00FFFF.toInt()), 0.01f)
        assertEquals(0f, resolveFlowingAnchorHue(null), 0f)
    }

    @Test
    fun `saturation boost keeps the hue and alpha of a soft pixel`() {
        val pixel = argb(alpha = 0x80, red = 204, green = 153, blue = 153)
        val out = adjustFlowingFramePixels(intArrayOf(pixel), anchorHueDegrees = 0f)

        val result = out[0]
        assertEquals("alpha must be preserved", 0x80, (result ushr 24) and 0xFF)
        val red = (result shr 16) and 0xFF
        val green = (result shr 8) and 0xFF
        val blue = result and 0xFF
        assertEquals("hue stays red-family", green, blue)
        assertTrue("red channel must stay dominant", red > green)
        assertTrue("saturation must increase", red - green > 51)
    }

    @Test
    fun `neutral grays stay neutral`() {
        val gray = argb(alpha = 0xFF, red = 120, green = 120, blue = 120)
        val out = adjustFlowingFramePixels(intArrayOf(gray), anchorHueDegrees = 200f)
        val result = out[0]
        val red = (result shr 16) and 0xFF
        val green = (result shr 8) and 0xFF
        val blue = result and 0xFF
        assertEquals(red, green)
        assertEquals(green, blue)
    }

    @Test
    fun `hues outside the tolerance are clamped to the anchor plus or minus tolerance`() {
        // 纯青色 hue=180，锚点 30°、容差 30° → 夹到 60°（黄）
        val cyan = argb(alpha = 0xFF, red = 0, green = 255, blue = 255)
        val clamped = adjustFlowingFramePixels(intArrayOf(cyan), anchorHueDegrees = 30f)[0]
        assertEquals(argb(alpha = 0xFF, red = 255, green = 255, blue = 0), clamped)

        // 纯品红 hue=300，锚点 330°、容差 30° → 已在容差内，保持品红
        val magenta = argb(alpha = 0xFF, red = 255, green = 0, blue = 255)
        val kept = adjustFlowingFramePixels(intArrayOf(magenta), anchorHueDegrees = 330f)[0]
        assertEquals(magenta, kept)
    }

    @Test
    fun `fully transparent pixels are left untouched`() {
        val out = adjustFlowingFramePixels(intArrayOf(0), anchorHueDegrees = 120f)
        assertEquals(0, out[0])
    }

    @Test
    fun `flowing layers always cover the viewport while drifting`() {
        val width = 1080f
        val height = 2400f
        for (layer in FlowingBackgroundLayers) {
            var timeSeconds = 0f
            while (timeSeconds < 60f) {
                val rect = resolveFlowingLayerRect(layer, timeSeconds, width, height)
                assertTrue("left=${rect.left} t=$timeSeconds", rect.left <= 0.5f)
                assertTrue("top=${rect.top} t=$timeSeconds", rect.top <= 0.5f)
                assertTrue("right=${rect.right} t=$timeSeconds", rect.right >= width - 0.5f)
                assertTrue("bottom=${rect.bottom} t=$timeSeconds", rect.bottom >= height - 0.5f)
                timeSeconds += 0.37f
            }
        }
    }

    @Test
    fun `flowing layers use distinct periods and opposite directions`() {
        assertEquals(3, FlowingBackgroundLayers.size)
        assertEquals(3, FlowingBackgroundLayers.map { it.periodSeconds }.distinct().size)
        assertTrue(FlowingBackgroundLayers.any { it.direction < 0f })
        assertTrue(FlowingBackgroundLayers.any { it.direction > 0f })
    }

    private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}
