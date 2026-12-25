package moe.ouom.neriplayer.ui.theme.reveal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.lifecycle.findViewTreeLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.neriplayer.data.model.settings.appearance.ThemeMode
import kotlin.coroutines.resume
import kotlin.math.sqrt
import kotlin.time.Duration.Companion.milliseconds

// the snapshot and its GPU texture overlap during the reveal, so bound bytes as well as edges
private const val THEME_REVEAL_SNAPSHOT_MAX_DIMENSION_PX = 4096
private const val THEME_REVEAL_SNAPSHOT_MAX_BYTES = 18L * 1024 * 1024
private const val THEME_REVEAL_SNAPSHOT_HEAP_DIVISOR = 16
private const val THEME_REVEAL_SNAPSHOT_BYTES_PER_PIXEL = 4
private const val THEME_REVEAL_STABLE_DRAW_PASSES = 1
internal const val THEME_REVEAL_DURATION_MILLIS = 640
internal const val THEME_REVEAL_REVERSE_DURATION_MILLIS = 560
// the first themed frame recomposes the whole app; too short a watchdog cut the circle mid-way
internal const val THEME_REVEAL_WATCHDOG_DELAY_MILLIS = 4000L
// PixelCopy 回调在部分 GPU/窗口状态下可能永不到达；捕获阶段没有看门狗，
// 无界等待会让 captureInFlight 永久阻塞后续主题切换，必须超时放弃快照
// （已附着硬件加速窗口不能软件回退绘制，见 drawScaledThemeRevealBitmap）
internal const val THEME_REVEAL_CAPTURE_TIMEOUT_MILLIS = 1500L
// 单次 PixelCopy 在部分 GPU/窗口状态下会卡死或返回无数据（模拟器软件
// 渲染尤甚），但窗口本身可复制：紧接着的下一次请求通常成功。直接放弃
// 快照会让遮罩在交接首帧以 fallbackColor 纯色近全屏覆盖，用户看到的
// 不是旧主题而是一整块纯色。因此有界重试，每次之间强制重绘一帧；
// 全部失败才走纯色交接。外部取消仍立即传播，不被重试吞掉。
internal const val THEME_REVEAL_CAPTURE_ATTEMPTS = 3
private val THEME_REVEAL_SNAPSHOT_CONFIG = Bitmap.Config.ARGB_8888

internal data class ThemeRevealSnapshotDimensions(
    val width: Int,
    val height: Int
)

internal fun resolveThemeRevealSnapshotByteBudget(maxMemoryBytes: Long): Long =
    minOf(
        THEME_REVEAL_SNAPSHOT_MAX_BYTES,
        (maxMemoryBytes / THEME_REVEAL_SNAPSHOT_HEAP_DIVISOR)
            .coerceAtLeast(THEME_REVEAL_SNAPSHOT_BYTES_PER_PIXEL.toLong())
    )

internal fun resolveThemeRevealSnapshotDimensions(
    width: Int,
    height: Int,
    maxDimensionPx: Int = THEME_REVEAL_SNAPSHOT_MAX_DIMENSION_PX,
    maxBitmapBytes: Long = THEME_REVEAL_SNAPSHOT_MAX_BYTES
): ThemeRevealSnapshotDimensions {
    val safeWidth = width.coerceAtLeast(1)
    val safeHeight = height.coerceAtLeast(1)
    val maxPixels = (maxBitmapBytes / THEME_REVEAL_SNAPSHOT_BYTES_PER_PIXEL).coerceAtLeast(1)
    val dimensionLimit = minOf(maxDimensionPx.coerceAtLeast(1).toLong(), maxPixels).toDouble()
    val downsampleRatio = maxOf(
        1.0,
        maxOf(safeWidth, safeHeight) / dimensionLimit,
        sqrt(safeWidth.toDouble() * safeHeight / maxPixels)
    )
    return ThemeRevealSnapshotDimensions(
        width = (safeWidth / downsampleRatio).toInt().coerceAtLeast(1),
        height = (safeHeight / downsampleRatio).toInt().coerceAtLeast(1)
    )
}

internal fun shouldBlockThemeModeChange(
    captureInFlight: Boolean,
    writeInFlight: Boolean,
    revealActive: Boolean,
    hasPendingThemePreference: Boolean
): Boolean = captureInFlight || writeInFlight || revealActive || hasPendingThemePreference

internal fun resolveThemeToggleTarget(isDark: Boolean): ThemeMode =
    if (isDark) ThemeMode.LIGHT else ThemeMode.DARK

private fun View.drawScaledThemeRevealBitmap(): Bitmap? {
    // 已附着的硬件加速窗口绝不能用软件 Canvas 回退绘制：层级里有
    // Config.HARDWARE 位图（如 Coil 默认硬件解码的自定义背景图）和
    // RenderEffect 模糊，软件绘制会抛
    // "Software rendering doesn't support hardware bitmaps"，且画出的
    // 结果与真实合成帧不一致。PixelCopy 超时/失败时返回 null，
    // 遮罩改用 fallbackColor 纯色交接（ThemeRevealOverlay 已支持）；
    // 软件回退只保留给未附着/非硬件加速的 View。
    if (shouldSkipSoftwareThemeRevealDraw()) return null
    return runCatching { drawScaledThemeRevealBitmapOrNull() }.getOrNull()
}

// isHardwareAccelerated 对未附着 View 恒为 false，先判它可短路，
// 未附着/非硬件加速时不读 isAttachedToWindow
private fun View.shouldSkipSoftwareThemeRevealDraw(): Boolean =
    isHardwareAccelerated && isAttachedToWindow

private fun View.drawScaledThemeRevealBitmapOrNull(): Bitmap? {
    if (minOf(width, height) <= 0) return null
    val snapshotDimensions = resolveThemeRevealSnapshotDimensions(
        width = width,
        height = height,
        maxBitmapBytes = resolveThemeRevealSnapshotByteBudget(Runtime.getRuntime().maxMemory())
    )
    val bitmap = createBitmap(
        snapshotDimensions.width,
        snapshotDimensions.height,
        THEME_REVEAL_SNAPSHOT_CONFIG
    )
    try {
        val canvas = Canvas(bitmap)
        canvas.scale(
            snapshotDimensions.width.toFloat() / width.toFloat(),
            snapshotDimensions.height.toFloat() / height.toFloat()
        )
        draw(canvas)
    } catch (failure: Throwable) {
        // 绘制中途失败的半成品不能泄漏，也不能当快照发布
        bitmap.recycle()
        throw failure
    }
    return bitmap
}

internal suspend fun captureThemeRevealSnapshot(
    activity: Activity?,
    fallbackView: View
): ImageBitmap? {
    val captureActivity = activity ?: fallbackView.findAttachedThemeRevealActivity()
    return captureOptionalWindowThemeRevealSnapshot(captureActivity)?.asImageBitmap()
        ?: captureThemeRevealFallbackSnapshot(fallbackView)
}

private fun View.findAttachedThemeRevealActivity(): Activity? {
    if (!isAttachedToWindow) return null
    // DecorView 的 Context 可能不含 Activity，只接受当前窗口树的宿主
    val activity = rootView.findViewTreeLifecycleOwner() as? Activity
        ?: context.findThemeRevealActivity()
    return activity?.takeIf { it.window.decorView.rootView === rootView }
}

private tailrec fun Context.findThemeRevealActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findThemeRevealActivity()
    else -> null
}

private suspend fun captureOptionalWindowThemeRevealSnapshot(activity: Activity?): Bitmap? =
    activity?.let { captureWindowThemeRevealSnapshot(it) }

private suspend fun captureWindowThemeRevealSnapshot(activity: Activity): Bitmap? {
    repeat(THEME_REVEAL_CAPTURE_ATTEMPTS) { attempt ->
        val snapshot = withTimeoutOrNull(THEME_REVEAL_CAPTURE_TIMEOUT_MILLIS.milliseconds) {
            captureWindowThemeRevealSnapshotOrNull(activity)
        }
        if (snapshot != null) return snapshot
        if (attempt < THEME_REVEAL_CAPTURE_ATTEMPTS - 1) {
            // 卡死/无数据常因窗口没有新帧可复制；重试前强制重绘一帧
            // （awaitStableDraw 自带 120ms 上限，未附着时立即返回）
            awaitStableDraw(activity.window.decorView)
        }
    }
    return null
}

private suspend fun captureWindowThemeRevealSnapshotOrNull(activity: Activity): Bitmap? =
    suspendCancellableCoroutine { continuation ->
        val decorView = activity.window.decorView
        if (minOf(decorView.width, decorView.height) <= 0) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val snapshotDimensions = resolveThemeRevealSnapshotDimensions(
            width = decorView.width,
            height = decorView.height,
            maxBitmapBytes = resolveThemeRevealSnapshotByteBudget(Runtime.getRuntime().maxMemory())
        )
        val bitmap = createBitmap(
            snapshotDimensions.width,
            snapshotDimensions.height,
            THEME_REVEAL_SNAPSHOT_CONFIG
        )
        try {
            PixelCopy.request(
                activity.window,
                bitmap,
                { result ->
                    continuation.resume(pixelCopyBitmapOrNull(result, bitmap)) { _, abandonedBitmap, _ ->
                        abandonedBitmap?.recycle()
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (failure: Throwable) {
            // 窗口已失效等同步异常不能逃逸成主题切换崩溃；放弃快照走纯色交接
            bitmap.recycle()
            continuation.resume(null)
        }
    }

private fun pixelCopyBitmapOrNull(result: Int, bitmap: Bitmap): Bitmap? {
    if (result != PixelCopy.SUCCESS) {
        bitmap.recycle()
        return null
    }
    // 目标位图按 ARGB_8888 分配，正常不会变成 HARDWARE；防御性归一化，
    // 保证发布给遮罩 BitmapShader 的快照永远是软件可读配置
    if (bitmap.config != Bitmap.Config.HARDWARE) return bitmap
    val softwareBitmap = bitmap.copy(THEME_REVEAL_SNAPSHOT_CONFIG, false)
    bitmap.recycle()
    return softwareBitmap
}

private suspend fun captureThemeRevealFallbackSnapshot(view: View): ImageBitmap? {
    return withContext(Dispatchers.Main.immediate) {
        runCatching { view.drawScaledThemeRevealBitmap()?.asImageBitmap() }.getOrNull()
    }
}

private suspend fun awaitNextDraw(view: View) {
    if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) {
        return
    }

    withTimeoutOrNull(120L.milliseconds) {
        suspendCancellableCoroutine { continuation ->
            val observer = view.viewTreeObserver
            var handled = false
            val drawListener = object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    if (handled) return
                    handled = true
                    view.post {
                        if (observer.isAlive) {
                            observer.removeOnDrawListener(this)
                        }
                        if (continuation.isActive) {
                            continuation.resume(Unit)
                        }
                    }
                }
            }

            observer.addOnDrawListener(drawListener)
            continuation.invokeOnCancellation {
                if (handled) {
                    return@invokeOnCancellation
                }
                handled = true
                view.post {
                    if (observer.isAlive) {
                        observer.removeOnDrawListener(drawListener)
                    }
                }
            }
            view.invalidate()
        }
    }
}

internal suspend fun awaitStableDraw(view: View) {
    repeat(THEME_REVEAL_STABLE_DRAW_PASSES) {
        awaitNextDraw(view)
    }
}
