package moe.ouom.neriplayer.ui.component.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure math behind the micro-interaction pack (favorite burst, ink-drop tab
 * stretch, elastic seek overshoot, vinyl pull refresh, cassette loading).
 * Kept free of Compose so every curve is unit-testable without a device.
 * The feel is inspired by spring / rubber-band / snap motion studies and
 * reimplemented natively; no third-party code is copied.
 */

/** One particle of the favorite burst, in icon-size units from the center. */
internal data class BurstParticle(
    val offsetX: Float,
    val offsetY: Float,
    val alpha: Float,
    val radiusScale: Float
)

internal const val FAVORITE_BURST_COUNT = 8

/**
 * Particle [index] of [count] at burst [progress] (0..1): beads fly out on a
 * decelerating arc and are pulled back toward the heart while fading, so the
 * burst reads as magnetic beads gathering rather than an explosion.
 */
internal fun favoriteBurstParticle(index: Int, count: Int, progress: Float): BurstParticle {
    if (count <= 0 || index !in 0 until count) return BurstParticle(0f, 0f, 0f, 0f)
    val p = progress.coerceIn(0f, 1f)
    if (p <= 0f || p >= 1f) return BurstParticle(0f, 0f, 0f, 0f)
    val angle = (index.toFloat() / count) * (2f * PI.toFloat()) - PI.toFloat() / 2f
    // Out fast, then magnetic pull-back: radius peaks around 55% progress.
    val radius = sin(p * PI.toFloat() * 0.85f) * 0.95f
    val alpha = (1f - p) * (0.35f + 0.65f * sin(p * PI.toFloat()))
    return BurstParticle(
        offsetX = cos(angle) * radius,
        offsetY = sin(angle) * radius,
        alpha = alpha.coerceIn(0f, 1f),
        radiusScale = 0.5f + 0.5f * (1f - p)
    )
}

/**
 * Ink-drop stretch for the tab indicator: horizontal scale grows with travel
 * speed relative to one tab width and saturates, so a fast flick stretches
 * like a droplet while a slow drag stays round.
 */
internal fun inkStretchScale(velocityPxPerSec: Float, referenceWidthPx: Float): Float {
    if (!velocityPxPerSec.isFinite() || referenceWidthPx <= 0f) return 1f
    val normalized = abs(velocityPxPerSec) / referenceWidthPx
    // ~1 tab width per second is already a brisk switch; cap the stretch.
    return 1f + (normalized * 0.10f).coerceAtMost(0.22f)
}

/**
 * Elastic overshoot past a slider end: [rawBeyondPx] is how far the finger
 * travelled past the end (signed), the thumb only follows a damped fraction
 * and never exceeds [limitPx], so releasing springs it back to the end.
 */
internal fun elasticOvershootPx(rawBeyondPx: Float, limitPx: Float): Float {
    if (!rawBeyondPx.isFinite() || limitPx <= 0f || rawBeyondPx == 0f) return 0f
    val sign = if (rawBeyondPx < 0f) -1f else 1f
    val magnitude = abs(rawBeyondPx)
    val damped = limitPx * (1f - 1f / (magnitude / limitPx + 1f))
    return sign * damped
}

/** Tonearm swing for the vinyl pull indicator, degrees from rest. */
internal fun vinylTonearmAngleDeg(distanceFraction: Float, refreshing: Boolean): Float {
    val fraction = distanceFraction.coerceIn(0f, 1f)
    return if (refreshing) 28f else fraction * 28f
}

/** Vinyl label rotation while pulling: the record turns as it is pulled down. */
internal fun vinylPullRotationDeg(distanceFraction: Float): Float =
    distanceFraction.coerceIn(0f, 1.25f) * 140f

internal const val CASSETTE_LOADING_DELAY_MS = 400L

/** Delayed loading indicator: only show once a wait is actually noticeable. */
internal fun shouldShowDelayedLoading(elapsedMs: Long, delayMs: Long = CASSETTE_LOADING_DELAY_MS): Boolean =
    elapsedMs >= delayMs.coerceAtLeast(0L)

/** Cassette reel angle; the take-up reel turns slower than the supply reel. */
internal fun cassetteReelAngleDeg(elapsedMs: Long, takeUp: Boolean): Float {
    val speedDegPerMs = if (takeUp) 0.14f else 0.22f
    return (elapsedMs.coerceAtLeast(0L) * speedDegPerMs) % 360f
}

/** Seek bubble time label, m:ss or h:mm:ss, never negative. */
internal fun formatSeekBubbleTime(positionMs: Long): String {
    val totalSeconds = (positionMs.coerceAtLeast(0L)) / 1000L
    val seconds = totalSeconds % 60L
    val minutes = (totalSeconds / 60L) % 60L
    val hours = totalSeconds / 3600L
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:$ss"
    } else {
        "$minutes:$ss"
    }
}
