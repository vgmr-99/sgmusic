package moe.ouom.neriplayer.ui.screen.nowplaying.video

import moe.ouom.neriplayer.data.model.settings.appearance.VideoStageSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStageMatcherTest {

    private fun candidate(
        platform: VideoStagePlatform = VideoStagePlatform.Bilibili,
        title: String,
        author: String = "",
        durationMs: Long = 240_000
    ) = VideoStageCandidate(platform, "BV1xx411c7mD", title, author, durationMs)

    @Test
    fun `official mv with artist and close duration scores high`() {
        val score = scoreVideoStageCandidate(
            "晴天", "周杰伦", 269_000,
            candidate(title = "周杰伦 - 晴天 官方MV", author = "周杰伦", durationMs = 270_000)
        )
        assertTrue(score >= VIDEO_STAGE_MIN_SCORE)
    }

    @Test
    fun `cover and live versions are penalized below threshold`() {
        val cover = scoreVideoStageCandidate(
            "晴天", "周杰伦", 269_000,
            candidate(title = "晴天 翻唱", author = "路人", durationMs = 269_000)
        )
        val unrelated = scoreVideoStageCandidate(
            "晴天", "周杰伦", 269_000,
            candidate(title = "完全不同的歌", author = "周杰伦", durationMs = 269_000)
        )
        assertTrue(cover < VIDEO_STAGE_MIN_SCORE)
        assertEquals(0, unrelated)
    }

    @Test
    fun `pick best prefers higher score and rejects weak matches`() {
        val best = pickBestVideoStageMatch(
            "晴天", "周杰伦", 269_000,
            listOf(
                candidate(VideoStagePlatform.YouTube, "晴天", "某人", 269_000),
                candidate(VideoStagePlatform.Bilibili, "周杰伦 晴天 官方MV", "周杰伦", 268_000)
            )
        )
        assertEquals(VideoStagePlatform.Bilibili, best?.platform)
        assertNull(
            pickBestVideoStageMatch(
                "晴天", "周杰伦", 269_000,
                listOf(candidate(title = "晴天 钢琴版", author = "路人", durationMs = 120_000))
            )
        )
    }

    @Test
    fun `query cleans brackets and feat`() {
        assertEquals(
            "周杰伦 晴天 MV",
            buildVideoStageQuery("晴天 (Live版) feat. 某人", "周杰伦/方文山")
        )
    }

    @Test
    fun `extracts bvid and validates youtube id`() {
        assertEquals("BV1xx411c7mD", extractBilibiliBvid("Bilibili|123|BV1xx411c7mD"))
        assertEquals(
            "BV1xx411c7mD",
            extractBilibiliBvid(null, "https://www.bilibili.com/video/BV1xx411c7mD?p=1")
        )
        assertNull(extractBilibiliBvid("Bilibili|123"))
        assertEquals("dQw4w9WgXcQ", validYouTubeVideoId("dQw4w9WgXcQ"))
        assertNull(validYouTubeVideoId("not a video id!"))
        assertNull(validYouTubeVideoId(null))
    }

    @Test
    fun `source expands to platforms and storage round trips`() {
        assertEquals(
            listOf(VideoStagePlatform.Bilibili, VideoStagePlatform.YouTube),
            videoStagePlatformsFor(VideoStageSource.Auto)
        )
        assertEquals(
            listOf(VideoStagePlatform.YouTube),
            videoStagePlatformsFor(VideoStageSource.YouTube)
        )
        assertTrue(videoStagePlatformsFor(VideoStageSource.Off).isEmpty())
        VideoStageSource.entries.forEach {
            assertEquals(it, VideoStageSource.fromStorage(it.storageValue))
        }
        assertEquals(VideoStageSource.Auto, VideoStageSource.fromStorage("unknown"))
        assertEquals(VideoStageSource.Auto, VideoStageSource.fromStorage(null))
    }

    @Test
    fun `bilibili embed url is muted danmaku off with start time`() {
        val url = bilibiliEmbedUrl("BV1xx411c7mD", startSeconds = 65, autoplay = true)
        assertTrue(url.startsWith("https://player.bilibili.com/player.html?bvid=BV1xx411c7mD"))
        assertTrue("muted=1" in url)
        assertTrue("danmaku=0" in url)
        assertTrue("autoplay=1" in url)
        assertTrue("t=65" in url)
        assertTrue("autoplay=0" in bilibiliEmbedUrl("BV1xx411c7mD", -5, autoplay = false))
        assertTrue("t=0" in bilibiliEmbedUrl("BV1xx411c7mD", -5, autoplay = false))
    }

    @Test
    fun `resync only beyond threshold`() {
        assertFalse(shouldResyncVideoStage(60_000, 61_000))
        assertTrue(shouldResyncVideoStage(60_000, 62_000))
        assertTrue(shouldResyncVideoStage(60_000, 50_000, thresholdMs = 4_000))
        assertFalse(shouldResyncVideoStage(60_000, 63_000, thresholdMs = 4_000))
    }
}
