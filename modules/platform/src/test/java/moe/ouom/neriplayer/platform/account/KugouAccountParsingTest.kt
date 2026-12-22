package moe.ouom.neriplayer.platform.account

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 酷狗账号歌单与曲目解析测试（对齐 type=2 / data.info / data.songs 真实结构）。 */
class KugouAccountParsingTest {

    @Test
    fun `playlists parsed from v7 get_all_list info array`() {
        val root = JSONObject(
            """{"status":1,"error_code":0,"data":{"info":[
              {"listid":"1001","name":"我喜欢的音乐","pic":"","count":55,"is_def":2,"type":0},
              {"listid":"1002","name":"我的自建","pic":"http://imge.kugou.com/{size}/a.jpg","count":12,"is_def":0,"type":0},
              {"listid":"1003","name":"收藏的他人歌单","pic":"https://x/b.jpg","count":30,"is_def":1,"type":1,
               "list_create_gid":"collection_3_123_1_0","list_create_username":"某用户"}
            ]}}"""
        )
        val rows = KugouAccountParsing.parsePlaylists(root.optJSONObject("data")?.optJSONArray("info"))
        assertEquals(3, rows.size)
        assertTrue(rows[0].isFavorite)
        assertFalse(rows[0].isCollected)
        assertEquals(55, rows[0].trackCount)
        assertEquals("https://imge.kugou.com/240/a.jpg", rows[1].coverUrl)
        assertTrue(rows[2].isCollected)
        assertEquals("collection_3_123_1_0", rows[2].creatorGid)
        assertEquals("某用户", rows[2].creatorName)
    }

    @Test
    fun `own playlist tracks parsed from data info`() {
        val root = JSONObject(
            """{"status":1,"data":{"info":[
              {"hash":"3FD7E1EC51122C745C637735C8BDE716","name":"孙燕姿 - 我不难过.mp3",
               "timelen":320000,"singerinfo":[{"name":"孙燕姿"}],
               "trans_param":{"union_cover":"http://imge.kugou.com/stdmusic/{size}/c.jpg"}},
              {"hash":"ABCDEF","name":"周杰伦 - 发如雪.flac","timelen":299000,"singerinfo":[]}
            ]}}"""
        )
        val tracks = KugouAccountParsing.parseOwnTracks(root)
        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals("3fd7e1ec51122c745c637735c8bde716", first.hash)
        assertEquals("我不难过", first.name)
        assertEquals("孙燕姿", first.artist)
        assertEquals(320_000L, first.durationMs)
        assertEquals("https://imge.kugou.com/stdmusic/240/c.jpg", first.coverUrl)
        assertEquals("发如雪", tracks[1].name)
        assertEquals("周杰伦", tracks[1].artist)
        assertEquals(299_000L, tracks[1].durationMs)
    }

    @Test
    fun `collected playlist tracks parsed from data songs`() {
        val root = JSONObject(
            """{"status":1,"data":{"songs":[
              {"hash":"E1E2E3","name":"陈奕迅 - 孤勇者","timelen":250000,
               "singerinfo":[{"name":"陈奕迅"}],"cover":"http://x/y.jpg"}
            ]}}"""
        )
        val tracks = KugouAccountParsing.parseCollectedTracks(root)
        assertEquals(1, tracks.size)
        assertEquals("e1e2e3", tracks[0].hash)
        assertEquals("孤勇者", tracks[0].name)
        assertEquals("陈奕迅", tracks[0].artist)
        assertEquals("https://x/y.jpg", tracks[0].coverUrl)
    }

    @Test
    fun `splitFileName strips extension and splits on first separator`() {
        val (title, artists) = KugouAccountParsing.splitFileName("A-Lin - 有一种悲伤 - Live.mp3")
        assertEquals("有一种悲伤 - Live", title)
        assertEquals(listOf("A-Lin"), artists)
    }
}
