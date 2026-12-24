package moe.ouom.neriplayer.core.player.runtime.quality


import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.data.model.playback.PlaybackAudioSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackQualityOwnerTest {
    @Test
    fun `local server and absent sources never persist or refresh platform quality`() = runTest {
        for (source in listOf(null, PlaybackAudioSource.LOCAL, PlaybackAudioSource.SUBSONIC)) {
            val port = RecordingPort(source)
            val owner = PlaybackQualityOwner(backgroundScope, port)
            owner.changeCurrentPlaybackQuality("  ")
            owner.changeCurrentPlaybackQuality(" HIRES ")
            if (source != null) {
                owner.setPreferredQuality(source, "hires")
                owner.scheduleRefresh(source, "ignored")
            }
            runCurrent()
            assertTrue(port.persisted.isEmpty())
            assertTrue(port.refreshed.isEmpty())
            assertEquals("exhigh", owner.preferredKeys.value.netease)
        }
    }

    @Test
    fun `quality picker compares preference rather than measured stream`() = runTest {
        val port = RecordingPort(PlaybackAudioSource.NETEASE)
        val owner = PlaybackQualityOwner(backgroundScope, port)
        owner.setPreferredQuality(PlaybackAudioSource.NETEASE, "lossless")

        owner.changeCurrentPlaybackQuality(" lossless ")
        runCurrent()
        assertTrue(port.persisted.isEmpty())

        owner.changeCurrentPlaybackQuality(" EXHIGH ")
        runCurrent()
        assertEquals(listOf(PlaybackAudioSource.NETEASE to "exhigh"), port.persisted)
        // 选档后必须立刻重解析当前歌曲；只写偏好不刷新会让当前这首一直停在旧档位
        assertEquals(listOf(PlaybackAudioSource.NETEASE to "quality_changed:exhigh"), port.refreshed)
    }

    @Test
    fun `changing quality persists before refreshing the active song`() = runTest {
        val events = mutableListOf<String>()
        val port = object : PlaybackQualityPort {
            override fun currentAudioSource(): PlaybackAudioSource = PlaybackAudioSource.ACCOUNT_DIRECT
            override suspend fun persistPreferredQuality(source: PlaybackAudioSource, key: String) {
                events += "persist:${source.name}:$key"
            }
            override suspend fun refreshCurrentSong(source: PlaybackAudioSource, reason: String) {
                events += "refresh:${source.name}:$reason"
            }
        }
        val owner = PlaybackQualityOwner(backgroundScope, port)
        owner.changeCurrentPlaybackQuality("flac")
        runCurrent()

        assertEquals(
            listOf(
                "persist:ACCOUNT_DIRECT:flac",
                "refresh:ACCOUNT_DIRECT:quality_changed:flac"
            ),
            events
        )
        assertEquals("flac", owner.lxPreferredQuality)
    }

    @Test
    fun `one source refresh replaces its previous pending job`() = runTest {
        val port = RecordingPort(PlaybackAudioSource.BILIBILI)
        val owner = PlaybackQualityOwner(backgroundScope, port)

        owner.scheduleRefresh(PlaybackAudioSource.BILIBILI, "old")
        owner.scheduleRefresh(PlaybackAudioSource.BILIBILI, "latest")
        owner.scheduleRefresh(PlaybackAudioSource.LOCAL, "ignored")
        runCurrent()

        assertEquals(listOf(PlaybackAudioSource.BILIBILI to "latest"), port.refreshed)
    }

    @Test
    fun `preferred keys retain independent platform values`() = runTest {
        val owner = PlaybackQualityOwner(backgroundScope, RecordingPort(null))
        owner.setPreferredQuality(PlaybackAudioSource.NETEASE, "hires")
        owner.setPreferredQuality(PlaybackAudioSource.YOUTUBE_MUSIC, "medium")

        assertEquals("hires", owner.preferredKeys.value.netease)
        assertEquals("medium", owner.preferredKeys.value.youtube)
        assertEquals("high", owner.preferredKeys.value.bili)
    }

    @Test
    fun `every source maps to its preferred quality slot`() = runTest {
        val owner = PlaybackQualityOwner(backgroundScope, RecordingPort(null))

        owner.setPreferredQuality(PlaybackAudioSource.BILIBILI, "dolby")
        owner.setPreferredQuality(PlaybackAudioSource.LX, "flac")
        assertEquals("dolby", owner.biliPreferredQuality)
        assertEquals("flac", owner.lxPreferredQuality)

        // 账号直连与 LX 共享偏好槽位
        owner.setPreferredQuality(PlaybackAudioSource.ACCOUNT_DIRECT, "320k")
        assertEquals("320k", owner.lxPreferredQuality)

        val before = owner.preferredKeys.value
        owner.setPreferredQuality(PlaybackAudioSource.LOCAL, "ignored")
        owner.setPreferredQuality(PlaybackAudioSource.SUBSONIC, "ignored")
        assertEquals(before, owner.preferredKeys.value)
    }

    private class RecordingPort(private val source: PlaybackAudioSource?) : PlaybackQualityPort {
        val persisted = mutableListOf<Pair<PlaybackAudioSource, String>>()
        val refreshed = mutableListOf<Pair<PlaybackAudioSource, String>>()
        override fun currentAudioSource(): PlaybackAudioSource? = source
        override suspend fun persistPreferredQuality(source: PlaybackAudioSource, key: String) {
            persisted += source to key
        }
        override suspend fun refreshCurrentSong(source: PlaybackAudioSource, reason: String) {
            refreshed += source to reason
        }
    }
}
