package moe.ouom.neriplayer.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下载可视化状态模型：线路状态流转、回退标记、进度与速度计算。 */
class UpdateDownloadStateTest {

    private val endpoints = UpdateEndpoints.apkCandidates(
        "https://github.com/vgmr-99/sgmusic/releases/download/v1.6.5/Timbre-1.6.5.apk"
    )

    @Test
    fun `initial snapshot lists every line waiting in probing phase`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
        assertEquals(listOf("github", "gh-proxy", "ghfast"), snapshot.lines.map { it.endpointId })
        assertTrue(snapshot.lines.all { it.status == UpdateLineStatus.Waiting })
        assertEquals(UpdateDownloadPhase.Probing, snapshot.phase)
        assertNull(snapshot.winner)
        assertFalse(snapshot.fallbackNotice)
    }

    @Test
    fun `winner line is highlighted and keeps elapsed time`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
            .withLineStatus("github", UpdateLineStatus.Probing)
            .withLineStatus("gh-proxy", UpdateLineStatus.Probing)
            .withLineStatus("ghfast", UpdateLineStatus.Probing)
            .withLineStatus("gh-proxy", UpdateLineStatus.Winner, elapsedMillis = 312L)
            .withLineStatus("github", UpdateLineStatus.Cancelled)
            .withLineStatus("ghfast", UpdateLineStatus.Failed, elapsedMillis = 900L)
            .beginDownload(isFallback = false)

        assertEquals("gh-proxy", snapshot.winner?.endpointId)
        assertEquals(312L, snapshot.winner?.elapsedMillis)
        assertEquals(UpdateDownloadPhase.Downloading, snapshot.phase)
        assertFalse(snapshot.fallbackNotice)
    }

    @Test
    fun `terminal line status is not overwritten by late events`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
            .withLineStatus("gh-proxy", UpdateLineStatus.Winner, elapsedMillis = 200L)
            .withLineStatus("gh-proxy", UpdateLineStatus.Cancelled)
            .withLineStatus("gh-proxy", UpdateLineStatus.Failed, elapsedMillis = 999L)

        assertEquals(UpdateLineStatus.Winner, snapshot.winner?.status)
        assertEquals(200L, snapshot.winner?.elapsedMillis)
    }

    @Test
    fun `fallback marks notice and cancels unfinished lines without a winner`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
            .withLineStatus("github", UpdateLineStatus.Failed, elapsedMillis = 5_000L)
            .withLineStatus("gh-proxy", UpdateLineStatus.Probing)
            .withLineStatus("ghfast", UpdateLineStatus.Failed, elapsedMillis = 6_000L)
            .beginDownload(isFallback = true)

        assertTrue(snapshot.fallbackNotice)
        assertNull(snapshot.winner)
        assertEquals(
            UpdateLineStatus.Cancelled,
            snapshot.lines.first { it.endpointId == "gh-proxy" }.status,
        )
        assertEquals(UpdateDownloadPhase.Downloading, snapshot.phase)
    }

    @Test
    fun `progress fraction and percent come from real bytes`() {
        val progress = UpdateDownloadProgress(
            bytesDownloaded = 30L * 1024 * 1024,
            totalBytes = 60L * 1024 * 1024,
            speedBytesPerSec = 2L * 1024 * 1024,
        )
        assertEquals(0.5f, progress.fraction!!, 0.001f)
        assertEquals(50, progress.percent)
    }

    @Test
    fun `unknown total size yields no fraction instead of a fake percent`() {
        val progress = UpdateDownloadProgress(bytesDownloaded = 1_024L, totalBytes = -1L)
        assertNull(progress.fraction)
        assertNull(progress.percent)
    }

    @Test
    fun `fraction is clamped when downloaded exceeds reported total`() {
        val progress = UpdateDownloadProgress(bytesDownloaded = 120L, totalBytes = 100L)
        assertEquals(1f, progress.fraction!!, 0.001f)
        assertEquals(100, progress.percent)
    }

    @Test
    fun `finish success fills progress to total and clears speed`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
            .beginDownload(isFallback = false)
            .withProgress(
                UpdateDownloadProgress(
                    bytesDownloaded = 59L,
                    totalBytes = 60L,
                    speedBytesPerSec = 10L,
                )
            )
            .finish(success = true)

        assertEquals(UpdateDownloadPhase.Completed, snapshot.phase)
        assertEquals(60L, snapshot.progress.bytesDownloaded)
        assertEquals(100, snapshot.progress.percent)
        assertEquals(0L, snapshot.progress.speedBytesPerSec)
    }

    @Test
    fun `finish failure keeps downloaded bytes for display`() {
        val snapshot = UpdateDownloadSnapshot.initial(endpoints)
            .beginDownload(isFallback = true)
            .withProgress(UpdateDownloadProgress(bytesDownloaded = 42L, totalBytes = 60L))
            .finish(success = false)

        assertEquals(UpdateDownloadPhase.Failed, snapshot.phase)
        assertEquals(42L, snapshot.progress.bytesDownloaded)
        assertTrue(snapshot.fallbackNotice)
    }

    @Test
    fun `speed is zero without a previous sample`() {
        assertEquals(
            0L,
            smoothedSpeedBytesPerSec(
                previousBytes = 0L,
                previousAtMillis = 0L,
                currentBytes = 1_000_000L,
                currentAtMillis = 1_000L,
                previousSpeedBytesPerSec = 0L,
            ),
        )
    }

    @Test
    fun `speed diffs adjacent samples and smooths spikes`() {
        // 500ms 内下载 1MB → 瞬时 2MB/s，首次采样直接采用
        assertEquals(
            2_000_000L,
            smoothedSpeedBytesPerSec(0L, 1_000L, 1_000_000L, 1_500L, 0L),
        )
        // 下一采样瞬时 4MB/s，与上一速度 2MB/s 平滑为 3MB/s
        assertEquals(
            3_000_000L,
            smoothedSpeedBytesPerSec(1_000_000L, 1_500L, 3_000_000L, 2_000L, 2_000_000L),
        )
    }

    @Test
    fun `speed is zero when bytes go backwards or time does not advance`() {
        assertEquals(
            0L,
            smoothedSpeedBytesPerSec(3_000_000L, 2_000L, 100L, 2_500L, 2_000_000L),
        )
        assertEquals(
            0L,
            smoothedSpeedBytesPerSec(0L, 2_000L, 1_000L, 2_000L, 0L),
        )
    }
}
