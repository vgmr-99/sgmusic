package moe.ouom.neriplayer.ui.component.playback

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.ui.component/WaveformSlider
 * Created: 2025/8/11
 */

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.ui.component.motion.elasticOvershootPx
import moe.ouom.neriplayer.ui.component.motion.formatSeekBubbleTime
import moe.ouom.neriplayer.ui.animation.AMBIENT_ANIMATION_FRAME_INTERVAL_NANOS
import moe.ouom.neriplayer.ui.theme.NeriMotion
import moe.ouom.neriplayer.ui.animation.isNewAmbientFrameSlot
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sin

private const val WAVE_AMPLITUDE = 6f   // 波浪的振幅
private const val WAVE_FREQUENCY = 0.08f // 波浪的频率
private const val WAVE_ANIMATION_DURATION_NS = 2_000_000_000L
private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val WAVE_SAMPLE_SPACING_PX = 6f
private const val MIN_WAVE_SEGMENTS = 48
private const val MAX_WAVE_SEGMENTS = 180
private const val WAITING_PULSE_ANIMATION_DURATION_NS = 1_400_000_000L
private const val WAITING_PULSE_RADIUS_SEGMENTS = 4f
private const val MIN_WAITING_PULSE_SEGMENTS = 1
private const val MAX_WAITING_PULSE_SEGMENTS = 72
private val WaveInactiveStroke = androidx.compose.ui.graphics.drawscope.Stroke(
    width = 4f,
    cap = StrokeCap.Round
)
private val WaveActiveStroke = androidx.compose.ui.graphics.drawscope.Stroke(
    width = 6f,
    cap = StrokeCap.Round
)

@Composable
fun WaveformSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onValueChangeStarted: (Float) -> Unit = {},
    onValueChangeCanceled: () -> Unit = {},
    enabled: Boolean = true,
    isPlaybackWaiting: Boolean = false,
    isProgressStalled: Boolean = false,
    isProgressPreviewing: Boolean = false,
    activeTint: Color = MaterialTheme.colorScheme.primary,
    durationMs: Long = 0L,
    playbackSpeed: Float = 1f,
    playbackSessionKey: String? = null,
    // 进度条形状：默认 WAVE 保持所有现有调用点行为不变；仅播放页按 NowPlayingStyle 显式传入。
    shape: NowPlayingProgressShape = NowPlayingProgressShape.WAVE
) {
    val clampedValue = normalizeWaveProgress(value)
    val activeColor = activeTint.copy(alpha = if (enabled) 1f else 0.55f)
    val inactiveColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.3f else 0.18f)
    val thumbColor = activeTint.copy(alpha = if (enabled) 1f else 0.55f)

    var isDragging by remember { mutableStateOf(false) }
    // 橡皮筋 lite：拖过两端时拇指只跟随阻尼后的越界量，松手弹簧收回端点。
    val overshootPx = remember { Animatable(0f) }
    val overshootScope = rememberCoroutineScope()
    // 拖动时 thumb 放大一点，给手指一个"抓住"的实感反馈
    val thumbDragScale by animateFloatAsState(
        targetValue = if (isDragging) 1.6f else 1f,
        animationSpec = NeriMotion.snappy(),
        label = "waveThumbDragScale"
    )
    val latestOnValueChangeCanceled by rememberUpdatedState(onValueChangeCanceled)
    LaunchedEffect(enabled, isDragging) {
        if (!enabled && isDragging) {
            isDragging = false
            latestOnValueChangeCanceled()
        }
    }

    val animatedAmplitude by animateFloatAsState(
        targetValue = if (
            enabled && isPlaying && !isPlaybackWaiting && !isDragging
        ) WAVE_AMPLITUDE else 0f,
        animationSpec = tween(durationMillis = 500, easing = NeriMotion.SmoothInOut),
        label = "amplitude_animation"
    )

    var phase by remember { mutableFloatStateOf(0f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    val isWaitingPulseAnimating = animationsEnabled && isPlaybackWaiting && !isDragging
    val isWaveAnimating =
        animationsEnabled && enabled && isPlaying && !isPlaybackWaiting && !isDragging
    val isProgressPredicting = shouldPredictWaveProgress(
        isWaveAnimating = isWaveAnimating,
        isProgressStalled = isProgressStalled,
        isProgressPreviewing = isProgressPreviewing
    )
    val waveProgress = remember(playbackSessionKey) { WaveProgressPredictor(clampedValue) }
    LaunchedEffect(
        playbackSessionKey,
        clampedValue,
        durationMs,
        playbackSpeed,
        isProgressPredicting
    ) {
        waveProgress.updateTarget(
            targetValue = clampedValue,
            durationMs = durationMs,
            playbackSpeed = playbackSpeed,
            animate = isProgressPredicting
        )
    }
    LaunchedEffect(
        lifecycleOwner,
        waveProgress,
        isWaitingPulseAnimating,
        isWaveAnimating,
        isProgressPredicting
    ) {
        if (!isWaitingPulseAnimating && !isWaveAnimating) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            waveProgress.resetFrameAnchor()
            val anchorPhase = phase
            var anchorFrameNs = 0L
            var lastRenderedFrameNs = 0L
            while (isActive) {
                // 状态必须在帧回调内写入，协程恢复后再写会落到下一帧，和其它动画错开一个 vsync
                withFrameNanos { frameNs ->
                    if (!isNewAmbientFrameSlot(lastRenderedFrameNs, frameNs, AMBIENT_ANIMATION_FRAME_INTERVAL_NANOS)) {
                        return@withFrameNanos
                    }
                    lastRenderedFrameNs = frameNs
                    if (anchorFrameNs == 0L) {
                        anchorFrameNs = frameNs
                    }
                    val elapsedNs = frameNs - anchorFrameNs
                    if (isProgressPredicting) {
                        waveProgress.onFrame(frameNs)
                    }
                    phase = if (isWaitingPulseAnimating) {
                        resolveWaitingPulsePhase(anchorPhase, elapsedNs)
                    } else {
                        resolveWavePhase(anchorPhase, elapsedNs)
                    }
                }
            }
        }
    }

    val dragModifier = if (enabled) {
        Modifier.pointerInput(
            onValueChange,
            onValueChangeFinished,
            onValueChangeStarted,
            onValueChangeCanceled
        ) {
            detectDragGestures(
                onDragStart = { offset ->
                    isDragging = true
                    overshootScope.launch { overshootPx.snapTo(0f) }
                    sliderFractionAt(offset.x, size.width.toFloat())?.let(onValueChangeStarted)
                },
                onDragEnd = {
                    isDragging = false
                    overshootScope.launch {
                        // Under-damped spring: one visible overshoot past the end.
                        overshootPx.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 380f))
                    }
                    onValueChangeFinished()
                },
                onDragCancel = {
                    isDragging = false
                    overshootScope.launch {
                        overshootPx.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 380f))
                    }
                    onValueChangeCanceled()
                },
                onDrag = { change, _ ->
                    val widthPx = size.width.toFloat()
                    val rawBeyondPx = when {
                        change.position.x < 0f -> change.position.x
                        change.position.x > widthPx -> change.position.x - widthPx
                        else -> 0f
                    }
                    val damped = if (ValueAnimator.areAnimatorsEnabled()) {
                        elasticOvershootPx(rawBeyondPx, 48.dp.toPx())
                    } else {
                        0f
                    }
                    overshootScope.launch { overshootPx.snapTo(damped) }
                    sliderFractionAt(change.position.x, widthPx)?.let(onValueChange)
                }
            )
        }.pointerInput(onValueChangeStarted, onValueChangeFinished) {
            detectTapGestures { offset ->
                val fraction = sliderFractionAt(offset.x, size.width.toFloat()) ?: return@detectTapGestures
                onValueChangeStarted(fraction)
                onValueChangeFinished()
            }
        }
    } else {
        Modifier
    }
    val wavePath = remember { Path() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(clampedValue, 0f..1f)
            }
            .then(dragModifier)
    ) {
        val centerY = size.height / 2
        val progressValue = if (isProgressPredicting) {
            waveProgress.currentValue
        } else {
            clampedValue
        }
        val progressPx = progressValue * size.width
        val currentPhase = phase

        if (isPlaybackWaiting && !isDragging) {
            val preferredSpacingPx = 8.dp.toPx()
            val pulseSegmentCount = resolveWaitingPulseSegmentCount(
                widthPx = size.width,
                preferredSpacingPx = preferredSpacingPx
            )
            val pulseSegmentWidth = size.width / pulseSegmentCount
            val pulseStrokeWidth = (pulseSegmentWidth * 0.42f)
                .coerceIn(1.5.dp.toPx(), 3.dp.toPx())
            val minHalfHeight = 2.dp.toPx()
            val maxHalfHeight = 7.dp.toPx()

            repeat(pulseSegmentCount) { index ->
                val x = (index + 0.5f) * pulseSegmentWidth
                val strength = resolveWaitingPulseStrength(
                    segmentIndex = index,
                    segmentCount = pulseSegmentCount,
                    phase = currentPhase
                )
                val halfHeight = minHalfHeight + (maxHalfHeight - minHalfHeight) * strength
                val baseColor = if (x <= progressPx) activeColor else inactiveColor
                val pulseColor = baseColor.copy(
                    alpha = (baseColor.alpha * (0.55f + 0.45f * strength)).coerceIn(0f, 1f)
                )
                drawLine(
                    color = pulseColor,
                    start = Offset(x, centerY - halfHeight),
                    end = Offset(x, centerY + halfHeight),
                    strokeWidth = pulseStrokeWidth,
                    cap = StrokeCap.Round
                )
            }

            drawCircle(
                color = thumbColor,
                radius = 16f,
                center = Offset(progressPx, centerY)
            )
            return@Canvas
        }

        when (shape) {
            NowPlayingProgressShape.WAVE -> drawWaveTrack(
                centerY = centerY,
                progressPx = progressPx,
                currentPhase = currentPhase,
                animatedAmplitude = animatedAmplitude,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                thumbColor = thumbColor,
                thumbScale = thumbDragScale,
                thumbOffsetPx = overshootPx.value,
                isDragging = isDragging,
                wavePath = wavePath
            )

            NowPlayingProgressShape.CAPSULE -> drawCapsuleTrack(
                sizeWidth = size.width,
                centerY = centerY,
                progressPx = progressPx,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                thumbColor = thumbColor,
                thumbScale = thumbDragScale,
                thumbOffsetPx = overshootPx.value
            )

            NowPlayingProgressShape.SEGMENTED -> drawSegmentedTrack(
                sizeWidth = size.width,
                centerY = centerY,
                progressPx = progressPx + overshootPx.value,
                activeColor = activeColor,
                inactiveColor = inactiveColor,
                thumbColor = thumbColor,
                thumbScale = thumbDragScale,
                isDragging = isDragging
            )
        }
    }
    // 拖动时间气泡：跟随拇指、放大呈现当前 seek 位置；
    // 只在拖动且已知时长时出现，不遮挡歌词 seek 预览（那是歌词区自己的反馈）。
    if (isDragging && durationMs > 0L) {
        val bubbleScale = remember { Animatable(0.7f) }
        LaunchedEffect(Unit) {
            if (ValueAnimator.areAnimatorsEnabled()) {
                bubbleScale.animateTo(1f, NeriMotion.iconPop())
            } else {
                bubbleScale.snapTo(1f)
            }
        }
        val bubbleWidth = 72.dp
        val bubbleX = (maxWidth * clampedValue - bubbleWidth / 2)
            .coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(bubbleX.roundToPx(), (-56).dp.roundToPx()) }
                .graphicsLayer {
                    scaleX = bubbleScale.value
                    scaleY = bubbleScale.value
                }
                .shadow(6.dp, RoundedCornerShape(10.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = formatSeekBubbleTime((clampedValue * durationMs).toLong()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                // Pointer tail aimed at the thumb.
                Box(
                    modifier = Modifier
                        .offset(y = 10.dp)
                        .size(12.dp)
                        .graphicsLayer { rotationZ = 45f }
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                )
            }
        }
    }
    }
}

/** 波形轨道（原有绘制逻辑，原样保留）。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWaveTrack(
    centerY: Float,
    progressPx: Float,
    currentPhase: Float,
    animatedAmplitude: Float,
    activeColor: Color,
    inactiveColor: Color,
    thumbColor: Color,
    thumbScale: Float,
    thumbOffsetPx: Float = 0f,
    isDragging: Boolean = false,
    wavePath: Path
) {
    val segmentCount = resolveWaveSegmentCount(size.width)
    val segmentWidth = size.width / segmentCount

    wavePath.rewind()
    wavePath.moveTo(0f, centerY + sin(currentPhase) * animatedAmplitude)
    for (index in 1..segmentCount) {
        val x = index * segmentWidth
        val angle = x * WAVE_FREQUENCY + currentPhase
        val y = centerY + sin(angle) * animatedAmplitude
        wavePath.lineTo(x, y)
    }

    drawPath(path = wavePath, color = inactiveColor, style = WaveInactiveStroke)
    val thumbX = progressPx + thumbOffsetPx
    clipRect(right = thumbX.coerceIn(0f, size.width)) {
        drawPath(path = wavePath, color = activeColor, style = WaveActiveStroke)
    }

    val thumbY = centerY + sin(progressPx * WAVE_FREQUENCY + currentPhase) * animatedAmplitude
    if (isDragging) {
        // Thick glowing wave segment around the drag point + thumb halo.
        clipRect(left = thumbX - 40.dp.toPx(), right = thumbX + 40.dp.toPx()) {
            drawPath(
                path = wavePath,
                color = activeColor.copy(alpha = 0.4f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 16f,
                    cap = StrokeCap.Round
                )
            )
        }
        drawCircle(
            color = thumbColor.copy(alpha = 0.28f),
            radius = 30f * thumbScale,
            center = Offset(thumbX, thumbY)
        )
    }
    drawCircle(
        color = thumbColor,
        radius = 16f * thumbScale,
        center = Offset(thumbX, thumbY)
    )
}

/** 分段刻度轨道：沿轨道等距竖条，进度内高亮。 */private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSegmentedTrack(
    sizeWidth: Float,
    centerY: Float,
    progressPx: Float,
    activeColor: Color,
    inactiveColor: Color,
    thumbColor: Color = activeColor,
    thumbScale: Float = 1f,
    isDragging: Boolean = false
) {
    val segmentCount = resolveWaveSegmentCount(sizeWidth)
    val segmentWidth = sizeWidth / segmentCount
    val barWidth = (segmentWidth * 0.45f).coerceIn(1.5f, 4f)
    val baseHalfHeight = 3.dp.toPx()
    val activeHalfHeight = 7.dp.toPx()
    repeat(segmentCount) { index ->
        val x = (index + 0.5f) * segmentWidth
        val active = x <= progressPx
        // Bars near the drag point grow and light up so the grab point is obvious.
        val proximity = if (isDragging) {
            (1f - abs(x - progressPx) / 48.dp.toPx()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val halfHeight = (if (active) activeHalfHeight else baseHalfHeight) +
            proximity * 9.dp.toPx()
        drawLine(
            color = if (active || proximity > 0.4f) activeColor else inactiveColor,
            start = Offset(x, centerY - halfHeight),
            end = Offset(x, centerY + halfHeight),
            strokeWidth = barWidth + proximity * 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
    if (isDragging) {
        drawCircle(
            color = thumbColor.copy(alpha = 0.28f),
            radius = 30f * thumbScale,
            center = Offset(progressPx, centerY)
        )
        drawCircle(
            color = thumbColor,
            radius = 16f * thumbScale,
            center = Offset(progressPx, centerY)
        )
    }
}

/** 粗胶囊轨道 + 胶囊拇指。 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCapsuleTrack(
    sizeWidth: Float,
    centerY: Float,
    progressPx: Float,
    activeColor: Color,
    inactiveColor: Color,
    thumbColor: Color,
    thumbScale: Float = 1f,
    thumbOffsetPx: Float = 0f
) {
    val trackHalfHeight = 6.dp.toPx()
    drawLine(
        color = inactiveColor,
        start = Offset(0f, centerY),
        end = Offset(sizeWidth, centerY),
        strokeWidth = trackHalfHeight * 2,
        cap = StrokeCap.Round
    )
    clipRect(right = (progressPx + thumbOffsetPx).coerceIn(0f, sizeWidth)) {
        drawLine(
            color = activeColor,
            start = Offset(0f, centerY),
            end = Offset(sizeWidth, centerY),
            strokeWidth = trackHalfHeight * 2,
            cap = StrokeCap.Round
        )
    }
    // 胶囊拇指：用胶囊形（圆角矩形），高度略大于轨道
    val thumbHalfWidth = 4.dp.toPx() * thumbScale
    val thumbHalfHeight = (trackHalfHeight + 3.dp.toPx()) * thumbScale
    drawRoundRect(
        color = thumbColor,
        topLeft = Offset(progressPx + thumbOffsetPx - thumbHalfWidth, centerY - thumbHalfHeight),
        size = androidx.compose.ui.geometry.Size(thumbHalfWidth * 2, thumbHalfHeight * 2),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(thumbHalfWidth)
    )
}

private val TWO_PI = 2f * Math.PI.toFloat()

internal fun resolveWaveSegmentCount(widthPx: Float): Int {
    return ceil(widthPx.coerceAtLeast(0f) / WAVE_SAMPLE_SPACING_PX)
        .toInt()
        .coerceIn(MIN_WAVE_SEGMENTS, MAX_WAVE_SEGMENTS)
}

internal fun resolveWavePhase(anchorPhase: Float, elapsedNs: Long): Float {
    return resolveAnimationPhase(anchorPhase, elapsedNs, WAVE_ANIMATION_DURATION_NS)
}

internal fun resolveWaveProgress(
    anchorValue: Float,
    durationMs: Long,
    playbackSpeed: Float,
    elapsedNs: Long
): Float {
    val anchor = normalizeWaveProgress(anchorValue)
    if (durationMs <= 0L) return anchor
    val speed = normalizeWavePlaybackSpeed(playbackSpeed)
    if (speed <= 0f) return anchor
    val elapsedMs = elapsedNs.coerceAtLeast(0L).toDouble() / NANOS_PER_MILLISECOND
    val progressAdvance = elapsedMs / durationMs.toDouble() * speed
    return (anchor + progressAdvance.toFloat()).coerceIn(0f, 1f)
}

internal fun shouldPredictWaveProgress(
    isWaveAnimating: Boolean,
    isProgressStalled: Boolean,
    isProgressPreviewing: Boolean
): Boolean {
    return isWaveAnimating && !isProgressStalled && !isProgressPreviewing
}

internal fun resolveWaitingPulsePhase(anchorPhase: Float, elapsedNs: Long): Float {
    return resolveAnimationPhase(
        anchorPhase = anchorPhase,
        elapsedNs = elapsedNs,
        durationNs = WAITING_PULSE_ANIMATION_DURATION_NS
    )
}

internal fun resolveWaitingPulseSegmentCount(
    widthPx: Float,
    preferredSpacingPx: Float
): Int {
    if (preferredSpacingPx <= 0f) return MIN_WAITING_PULSE_SEGMENTS
    return ceil(widthPx.coerceAtLeast(0f) / preferredSpacingPx)
        .toInt()
        .coerceIn(MIN_WAITING_PULSE_SEGMENTS, MAX_WAITING_PULSE_SEGMENTS)
}

internal fun resolveWaitingPulseStrength(
    segmentIndex: Int,
    segmentCount: Int,
    phase: Float
): Float {
    if (segmentCount <= 0 || segmentIndex !in 0 until segmentCount) return 0f
    val normalizedPhase = phase.floorMod(TWO_PI)
    val travelDistance = segmentCount - 1 + WAITING_PULSE_RADIUS_SEGMENTS * 2f
    val pulseHead = normalizedPhase / TWO_PI * travelDistance - WAITING_PULSE_RADIUS_SEGMENTS
    val distance = abs(segmentIndex - pulseHead)
    return (1f - distance / WAITING_PULSE_RADIUS_SEGMENTS)
        .coerceIn(0f, 1f)
        .pow(2)
}

private fun resolveAnimationPhase(
    anchorPhase: Float,
    elapsedNs: Long,
    durationNs: Long
): Float {
    val elapsedInCycle = elapsedNs.floorMod(durationNs)
    val cycleFraction = elapsedInCycle.toFloat() / durationNs.toFloat()
    return (anchorPhase + TWO_PI * cycleFraction).floorMod(TWO_PI)
}

private fun normalizeWaveProgress(value: Float): Float {
    return value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
}

private fun normalizeWavePlaybackSpeed(value: Float): Float {
    return value.takeIf { it.isFinite() && it > 0f } ?: 0f
}

internal class WaveProgressPredictor(initialValue: Float) {
    private var anchorValue = normalizeWaveProgress(initialValue)
    private var targetValue = anchorValue
    private var durationMs = 0L
    private var playbackSpeed = 0f
    private var anchorFrameNs = 0L
    private var hasPendingAnchor = true
    private var wasAnimating = false

    var currentValue = anchorValue
        private set

    fun updateTarget(
        targetValue: Float,
        durationMs: Long,
        playbackSpeed: Float,
        animate: Boolean
    ) {
        val normalizedTarget = normalizeWaveProgress(targetValue)
        val normalizedDurationMs = durationMs.coerceAtLeast(0L)
        val normalizedPlaybackSpeed = normalizeWavePlaybackSpeed(playbackSpeed)
        val inputChanged = normalizedTarget != this.targetValue ||
            normalizedDurationMs != this.durationMs ||
            normalizedPlaybackSpeed != this.playbackSpeed
        if (inputChanged || !animate || !wasAnimating) {
            anchorValue = normalizedTarget
            currentValue = normalizedTarget
            hasPendingAnchor = true
        }
        this.targetValue = normalizedTarget
        this.durationMs = normalizedDurationMs
        this.playbackSpeed = normalizedPlaybackSpeed
        wasAnimating = animate
    }

    fun onFrame(frameNs: Long) {
        if (frameNs <= 0L) return
        if (hasPendingAnchor || anchorFrameNs == 0L || frameNs < anchorFrameNs) {
            anchorFrameNs = frameNs
            currentValue = anchorValue
            hasPendingAnchor = false
            return
        }
        currentValue = resolveWaveProgress(
            anchorValue = anchorValue,
            durationMs = durationMs,
            playbackSpeed = playbackSpeed,
            elapsedNs = frameNs - anchorFrameNs
        )
    }

    fun resetFrameAnchor() {
        anchorValue = currentValue
        anchorFrameNs = 0L
        hasPendingAnchor = true
    }
}

private fun Long.floorMod(other: Long): Long {
    return ((this % other) + other) % other
}

private fun Float.floorMod(other: Float): Float {
    return ((this % other) + other) % other
}

/** 触点在进度条上的比例；宽度未测量时返回 null */
internal fun sliderFractionAt(x: Float, width: Float): Float? =
    if (width > 0f) (x / width).coerceIn(0f, 1f) else null
