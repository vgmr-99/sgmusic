package moe.ouom.neriplayer.ui.view

import android.animation.ValueAnimator
import android.graphics.Color as AndroidColor
import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.math.max

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.TIRAMISU)
class BgEffectPainterRenderTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var referencePainter: BgEffectPainter
    private lateinit var directPainter: BgEffectPainter
    private lateinit var referenceView: View
    private lateinit var directView: HyperBackgroundShaderView
    private var coverPreflight: String = "not-run"

    @Before
    fun assumeDeviceUnlocked() {
        assumeComposeHostAvailable()
    }

    @Test
    fun directCanvasRendering_matchesRenderEffectAndTracksUniformUpdates() {
        composeRule.setContent {
            Row {
                AndroidView(
                    factory = { context ->
                        referencePainter = BgEffectPainter(context.applicationContext)
                        View(context).apply {
                            setWillNotDraw(false)
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            referenceView = this
                        }
                    },
                    modifier = Modifier
                        .size(testViewSize)
                        .testTag(ReferenceTag)
                )
                AndroidView(
                    factory = { context ->
                        directPainter = BgEffectPainter(context.applicationContext)
                        HyperBackgroundShaderView(context).apply {
                            effectPainter = directPainter
                            directView = this
                        }
                    },
                    modifier = Modifier
                        .size(testViewSize)
                        .testTag(DirectTag)
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = DrawTimeoutMs) {
            ::referenceView.isInitialized &&
                ::directView.isInitialized &&
                referenceView.width > 0 &&
                directView.width > 0
        }
        awaitDraws(referenceView, directView) {
            configurePainter(referencePainter, InitialAnimTime)
            referencePainter.setResolution(referenceView.width.toFloat(), referenceView.height.toFloat())
            referenceView.setRenderEffect(
                RenderEffect.createRuntimeShaderEffect(referencePainter.mBgRuntimeShader, "uTex")
            )
            configurePainter(directPainter, InitialAnimTime)
        }

        val referenceImage = composeRule.onNodeWithTag(ReferenceTag).captureToImage()
        val directImage = composeRule.onNodeWithTag(DirectTag).captureToImage()
        val comparison = compareImages(referenceImage, directImage)

        assertTrue("reference image must contain rendered pixels", comparison.opaquePixelRatio > 0.99)
        assertTrue(
            "direct shader differs from RenderEffect: mean=${comparison.meanChannelDifference}, " +
                "outliers=${comparison.outlierPixelRatio}",
            comparison.meanChannelDifference <= MaxMeanChannelDifference &&
                comparison.outlierPixelRatio <= MaxOutlierPixelRatio
        )

        awaitDraws(directView) {
            configurePainter(directPainter, UpdatedAnimTime)
        }
        val updatedDirectImage = composeRule.onNodeWithTag(DirectTag).captureToImage()
        val changedPixelRatio = changedPixelRatio(directImage, updatedDirectImage)

        assertTrue(
            "RuntimeShader uniforms did not update through Canvas drawing: changed=$changedPixelRatio",
            changedPixelRatio >= MinChangedPixelRatio
        )
    }

    @Test
    fun painterPreparedOnAWorkerRendersAfterHandingItToTheMainThread() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val executor = Executors.newSingleThreadExecutor()
        val painter = try {
            executor.submit<BgEffectPainter> {
                check(Looper.myLooper() != Looper.getMainLooper())
                BgEffectPainter(context.applicationContext)
            }.get(DrawTimeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            executor.shutdownNow()
        }
        var preparedHost: View? = null
        composeRule.setContent {
            AndroidView(
                factory = { hostContext ->
                    View(hostContext).apply {
                        setWillNotDraw(false)
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        preparedHost = this
                    }
                },
                modifier = Modifier.size(testViewSize).testTag(ProductionTag)
            )
        }
        composeRule.waitUntil(DrawTimeoutMs) { (preparedHost?.width ?: 0) > 0 }
        val view = checkNotNull(preparedHost)
        awaitDraws(view) {
            check(Looper.myLooper() == Looper.getMainLooper())
            configurePainter(painter, InitialAnimTime)
            painter.setResolution(view.width.toFloat(), view.height.toFloat())
            view.setRenderEffect(painter.renderEffect)
        }

        val image = composeRule.onNodeWithTag(ProductionTag).captureToImage()
        assertTrue("交接后的 shader 必须真实绘制颜色", coloredPixelRatio(image) >= MinColoredPixelRatio)
    }

    @Test
    fun hyperBackgroundComposable_rendersDynamicShader() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(
                modifier = Modifier
                    .size(testViewSize)
                    .background(Color.Black)
            ) {
                HyperBackground(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(ProductionTag),
                    isDark = true,
                    coverUrl = null
                )
            }
        }

        val image = awaitProductionFrame { coloredPixelRatio(it) >= MinColoredPixelRatio }
        val coloredPixelRatio = coloredPixelRatio(image)

        assertTrue(
            "HyperBackground rendered transparent or black: colored=$coloredPixelRatio",
            coloredPixelRatio >= MinColoredPixelRatio
        )
    }

    @Test
    fun hyperBackgroundReopensAfterThemeChangesWithoutLosingItsLatestHost() {
        val visible = mutableStateOf(true)
        val dark = mutableStateOf(true)
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            Box(Modifier.size(testViewSize).background(Color.Black)) {
                if (visible.value) {
                    HyperBackground(
                        modifier = Modifier.fillMaxSize().testTag(ProductionTag),
                        isDark = dark.value,
                        coverUrl = null
                    )
                }
            }
        }
        awaitProductionFrame { darkPixelRatio(it) >= MinColoredPixelRatio }

        repeat(3) {
            composeRule.runOnIdle {
                dark.value = !dark.value
            }
            // 仅有颜色仍可能是旧深色帧，等待浅色调色板真正出帧
            val lightFrame = awaitProductionFrame {
                coloredPixelRatio(it, MinLightThemeColorChannel) >= MinColoredPixelRatio
            }
            val lightPixelRatio = coloredPixelRatio(lightFrame, MinLightThemeColorChannel)
            assertTrue("浅色主题必须在隐藏前真实绘制，浅色像素比例=$lightPixelRatio",
                lightPixelRatio >= MinColoredPixelRatio)
            awaitChangedFrameIfAnimatorsEnabled(lightFrame)
            composeRule.runOnIdle { visible.value = false }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithTag(ProductionTag).assertDoesNotExist()
            composeRule.runOnIdle {
                dark.value = !dark.value
                visible.value = true
            }
            val reopenedDarkFrame = awaitProductionFrame {
                darkPixelRatio(it) >= MinColoredPixelRatio
            }
            val reopenedDarkPixelRatio = darkPixelRatio(reopenedDarkFrame)
            assertTrue("深色主题重显后必须真实绘制，深色像素比例=$reopenedDarkPixelRatio",
                reopenedDarkPixelRatio >= MinColoredPixelRatio)
            awaitChangedFrameIfAnimatorsEnabled(reopenedDarkFrame)
        }
    }

    @Test
    fun hyperBackground_recreatedHostRetainsPaletteWithoutReloadingCover() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val cover = File(context.cacheDir, "rotation-palette-${System.nanoTime()}.png")
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(AndroidColor.rgb(220, 20, 40))
            cover.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        val generation = mutableIntStateOf(0)
        // 生产 HyperBackground 走 Coil 单例；仪器环境里应用单例带磁盘缓存与
        // 共享 OkHttp，本地 file 封面提色曾静默失败停在默认调色板
        // （CI 实测 red=0 colored=1 dark=1）。换隔离 loader（无磁盘缓存、
        // 保留内存缓存供下方清除步骤）使提色路径确定，测后恢复单例。
        val savedLoader = Coil.imageLoader(context)
        val isolatedLoader = ImageLoader.Builder(context).diskCache(null).build()
        try {
            Coil.setImageLoader(isolatedLoader)
            // 预检：与生产相同的请求必须能解出红色封面；失败时把结果带进
            // 断言信息，区分封面加载失败与调色板应用失败。
            val preflight = runBlocking {
                isolatedLoader.execute(
                    ImageRequest.Builder(context)
                        .data(Uri.fromFile(cover))
                        .size(320)
                        .allowHardware(false)
                        .build()
                )
            }
            coverPreflight = preflight.javaClass.simpleName
            check(preflight is SuccessResult) {
                "cover preflight load failed: $preflight"
            }
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                key(generation.intValue) {
                    Box(Modifier.size(if (generation.intValue % 2 == 0) 192.dp else 128.dp,
                        if (generation.intValue % 2 == 0) 128.dp else 192.dp).background(Color.Black)) {
                        HyperBackground(
                            modifier = Modifier.fillMaxSize().testTag(ProductionTag),
                            isDark = true,
                            // 生产 coverUrl 是 URL/Uri 字符串；裸文件路径 Coil
                            // 解析不出 scheme 时提色静默失败、停在默认调色板
                            // （CI 实测 red=0 colored=1 dark=1），传 file Uri
                            coverUrl = Uri.fromFile(cover).toString(),
                            coverIdentityKey = cover.name
                        )
                    }
                }
            }
            awaitProductionFrame { redPalettePixelRatio(it) > 0.90 }

            // 排除图片缓存重新提色，重建必须直接使用已经提取的颜色
            val memoryCache = Coil.imageLoader(context).memoryCache
            memoryCache?.keys?.filter { it.key.contains(cover.absolutePath) }
                ?.forEach { memoryCache.remove(it) }
            check(cover.delete())
            repeat(2) {
                composeRule.runOnIdle { generation.intValue++ }
                val ratio = redPalettePixelRatio(awaitProductionFrame { redPalettePixelRatio(it) > 0.90 })
                assertTrue("横竖尺寸重建后必须保留封面取色，红色像素比例=$ratio", ratio > 0.90)
            }
        } finally {
            Coil.setImageLoader(savedLoader)
            isolatedLoader.shutdown()
            if (cover.exists()) check(cover.delete())
        }
    }

    /**
     * 系统关动画时生产只渲染一帧静态背景（b194448），画面不会继续变化；
     * 此时深/浅帧比例断言已能排除旧帧与宿主丢失，只在动画开启时等动态变化
     */
    private fun awaitChangedFrameIfAnimatorsEnabled(frame: ImageBitmap) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            awaitProductionFrame { changedPixelRatio(frame, it) >= MinChangedPixelRatio }
        }
    }

    private fun awaitProductionFrame(ready: (ImageBitmap) -> Boolean): ImageBitmap {
        var frame: ImageBitmap? = null
        try {
            // swiftshader 软件渲染下 captureToImage+取色较慢，5s 预算偶发不够；
            // 有界放宽到 30s（与同类仪器等待一致），超时带最后一帧像素比例诊断
            composeRule.waitUntil(ProductionFrameTimeoutMs) {
                composeRule.mainClock.advanceTimeBy(64L)
                val captured = composeRule.onNodeWithTag(ProductionTag).captureToImage()
                frame = captured
                ready(captured)
            }
        } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
            val last = frame
            throw AssertionError(
                "awaitProductionFrame timeout: frame=${last?.width}x${last?.height} " +
                    "red=${last?.let { redPalettePixelRatio(it) }} " +
                    "colored=${last?.let { coloredPixelRatio(it) }} " +
                    "dark=${last?.let { darkPixelRatio(it) }} preflight=$coverPreflight " +
                    "animatorsEnabled=${ValueAnimator.areAnimatorsEnabled()}",
                error
            )
        }
        return checkNotNull(frame)
    }

    private fun redPalettePixelRatio(image: ImageBitmap): Double {
        val pixels = image.toPixelMap()
        var redPixels = 0
        var comparedPixels = 0
        for (y in PixelInset until image.height - PixelInset) {
            for (x in PixelInset until image.width - PixelInset) {
                val color = pixels[x, y]
                if (color.red > color.green + 0.025f && color.red > color.blue + 0.025f) redPixels++
                comparedPixels++
            }
        }
        return redPixels.toDouble() / comparedPixels
    }

    private fun configurePainter(painter: BgEffectPainter, animTime: Float) {
        painter.setAnimTime(animTime)
        painter.setReactive(TestMusicLevel, TestBeat)
        painter.updateMaterials()
    }

    private fun awaitDraws(vararg views: View, update: () -> Unit) {
        val drawLatch = CountDownLatch(views.size)
        val listeners = views.associateWith { view ->
            ViewTreeObserver.OnDrawListener { drawLatch.countDown() }
        }
        composeRule.runOnIdle {
            listeners.forEach { (view, listener) ->
                view.viewTreeObserver.addOnDrawListener(listener)
            }
            update()
            views.forEach(View::postInvalidateOnAnimation)
        }
        assertTrue("views did not draw in time", drawLatch.await(DrawTimeoutMs, TimeUnit.MILLISECONDS))
        composeRule.runOnIdle {
            listeners.forEach { (view, listener) ->
                if (view.viewTreeObserver.isAlive) {
                    view.viewTreeObserver.removeOnDrawListener(listener)
                }
            }
        }
    }

    private fun compareImages(first: ImageBitmap, second: ImageBitmap): ImageComparison {
        assertEquals(first.width, second.width)
        assertEquals(first.height, second.height)
        val firstPixels = first.toPixelMap()
        val secondPixels = second.toPixelMap()
        var channelDifferenceSum = 0.0
        var opaquePixels = 0
        var outlierPixels = 0
        var comparedPixels = 0

        for (y in PixelInset until first.height - PixelInset) {
            for (x in PixelInset until first.width - PixelInset) {
                val firstColor = firstPixels[x, y]
                val secondColor = secondPixels[x, y]
                val maxDifference = max(
                    max(abs(firstColor.red - secondColor.red), abs(firstColor.green - secondColor.green)),
                    max(abs(firstColor.blue - secondColor.blue), abs(firstColor.alpha - secondColor.alpha))
                )
                channelDifferenceSum += maxDifference
                if (firstColor.alpha >= OpaqueAlphaThreshold) opaquePixels++
                if (maxDifference > OutlierChannelDifference) outlierPixels++
                comparedPixels++
            }
        }

        return ImageComparison(
            meanChannelDifference = channelDifferenceSum / comparedPixels,
            opaquePixelRatio = opaquePixels.toDouble() / comparedPixels,
            outlierPixelRatio = outlierPixels.toDouble() / comparedPixels
        )
    }

    private fun changedPixelRatio(first: ImageBitmap, second: ImageBitmap): Double {
        assertEquals(first.width, second.width)
        assertEquals(first.height, second.height)
        val firstPixels = first.toPixelMap()
        val secondPixels = second.toPixelMap()
        var changedPixels = 0
        var comparedPixels = 0

        for (y in PixelInset until first.height - PixelInset) {
            for (x in PixelInset until first.width - PixelInset) {
                val firstColor = firstPixels[x, y]
                val secondColor = secondPixels[x, y]
                val maxDifference = max(
                    max(abs(firstColor.red - secondColor.red), abs(firstColor.green - secondColor.green)),
                    max(abs(firstColor.blue - secondColor.blue), abs(firstColor.alpha - secondColor.alpha))
                )
                if (maxDifference > ChangedChannelDifference) changedPixels++
                comparedPixels++
            }
        }

        return changedPixels.toDouble() / comparedPixels
    }

    private fun darkPixelRatio(image: ImageBitmap): Double {
        // 排除透明或纯黑底色，以及上一主题遗留的浅色帧
        return coloredPixelRatio(image) - coloredPixelRatio(image, MinLightThemeColorChannel)
    }

    private fun coloredPixelRatio(
        image: ImageBitmap,
        minVisibleColorChannel: Float = MinVisibleColorChannel
    ): Double {
        val pixels = image.toPixelMap()
        var coloredPixels = 0
        var comparedPixels = 0
        for (y in PixelInset until image.height - PixelInset) {
            for (x in PixelInset until image.width - PixelInset) {
                val color = pixels[x, y]
                if (max(color.red, max(color.green, color.blue)) > minVisibleColorChannel) {
                    coloredPixels++
                }
                comparedPixels++
            }
        }
        return coloredPixels.toDouble() / comparedPixels
    }

    private data class ImageComparison(
        val meanChannelDifference: Double,
        val opaquePixelRatio: Double,
        val outlierPixelRatio: Double
    )

    private companion object {
        val testViewSize = 128.dp
        const val ReferenceTag = "render-effect-reference"
        const val DirectTag = "direct-runtime-shader"
        const val ProductionTag = "production-hyper-background"
        const val DrawTimeoutMs = 5_000L
        const val ProductionFrameTimeoutMs = 30_000L
        const val PixelInset = 2
        const val InitialAnimTime = 0.75f
        const val UpdatedAnimTime = 2.25f
        const val TestMusicLevel = 0.42f
        const val TestBeat = 0.58f
        const val OpaqueAlphaThreshold = 0.99f
        const val OutlierChannelDifference = 2f / 255f
        const val ChangedChannelDifference = 1f / 255f
        const val MaxMeanChannelDifference = 1.5 / 255.0
        const val MaxOutlierPixelRatio = 0.01
        const val MinChangedPixelRatio = 0.25
        const val MinVisibleColorChannel = 0.02f
        const val MinLightThemeColorChannel = 0.5f
        const val MinColoredPixelRatio = 0.95
    }
}
