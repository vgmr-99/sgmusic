package moe.ouom.neriplayer.platform.account

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 汽水车机开放平台账号/歌单/曲目返回结构解析测试。 */
class QishuiCarParsingTest {

    @Test
    fun `parse profile reads nickname id and avatar urls`() {
        val root = JSONObject(
            """
            {"data":{"data":{"my_info":{"id":12345,"nickname":"汽水用户",
              "avatar_url":{"urls":["http://insecure","https://p3.douyinpic.com/avatar.jpeg"]}}}}}
            """.trimIndent()
        )
        val profile = QishuiCarParsing.parseProfile(root)
        assertEquals("12345", profile!!.id)
        assertEquals("汽水用户", profile.nickname)
        assertEquals("https://p3.douyinpic.com/avatar.jpeg", profile.avatarUrl)
        assertNull(QishuiCarParsing.parseProfile(JSONObject("""{"data":{"my_info":{}}}""")))
    }

    @Test
    fun `parse playlists maps base info cover and counts`() {
        val root = JSONObject(
            """
            {"playlists":[
              {"playlist":{"base_info":{"id":"PL1","title":"我喜欢的音乐","owner_id":"100","type":1},
                "display_info":{"url_cover":{"uri":"abc.jpeg"}},
                "resource_cnt":{"track_cnt":12}},
               "next_cursor":"",
               "has_more":false},
              {"playlist":{"base_info":{"id":"PL2","title":"通勤","owner_id":"100","type":0},
                "display_info":{"cover_url":"http://p3.douyinpic.com/cover.jpeg"},
                "resource_cnt":{"track_cnt":3}}}
            ]}
            """.trimIndent()
        )
        val playlists = QishuiCarParsing.parsePlaylists(root)
        assertEquals(2, playlists.size)
        val liked = playlists[0]
        assertEquals("PL1", liked.id)
        assertEquals("我喜欢的音乐", liked.name)
        assertEquals("100", liked.ownerId)
        assertEquals(1, liked.type)
        assertEquals(12, liked.trackCount)
        assertEquals("https://p3.douyinpic.com/aweme/720x720/abc.jpeg", liked.coverUrl)
        val normal = playlists[1]
        assertEquals("PL2", normal.id)
        assertEquals(0, normal.type)
        assertEquals(3, normal.trackCount)
        assertEquals("https://p3.douyinpic.com/cover.jpeg", normal.coverUrl)
    }

    @Test
    fun `parse playlists skips rows without id or title`() {
        val root = JSONObject("""{"playlists":[{"playlist":{"base_info":{"title":"x"}}},{"playlist":{"base_info":{"id":"1"}}}]}""")
        assertTrue(QishuiCarParsing.parsePlaylists(root).isEmpty())
    }

    @Test
    fun `parse tracks unwraps track wrapper and maps artists album cover`() {
        val root = JSONObject(
            """
            {"media_entities":[
              {"entity":{"track":{"base_info":{"id":"T1","name":"一点归鸿","duration_ms":215000},
                "related_info":{
                  "artist_links":[{"name":"张三"},{"simple_display_name":"李四"}],
                  "album_link":{"name":"归鸿"}},
                "display_info":{"cover_url":{"uri":"cover1"}}}}},
              {"track_wrapper":{"track":{"base_info":{"id":"T2","name":"晴天","duration":269},
                "artists":[{"name":"周杰伦"}],
                "album":{"name":"叶惠美","url_cover":"https://p3.douyinpic.com/a.jpg"}}}}
            ]}
            """.trimIndent()
        )
        val tracks = QishuiCarParsing.parseTracks(root)
        assertEquals(2, tracks.size)
        val first = tracks[0]
        assertEquals("T1", first.audioId)
        assertEquals("一点归鸿", first.name)
        assertEquals("张三/李四", first.artist)
        assertEquals("归鸿", first.album)
        assertEquals(215000L, first.durationMs)
        assertEquals("https://p3.douyinpic.com/aweme/720x720/cover1.jpeg", first.coverUrl)
        val second = tracks[1]
        assertEquals("T2", second.audioId)
        assertEquals("周杰伦", second.artist)
        assertEquals("叶惠美", second.album)
        assertEquals(269000L, second.durationMs)
        assertEquals("https://p3.douyinpic.com/a.jpg", second.coverUrl)
    }

    @Test
    fun `image url fallback prefers aweme uri when base is not aweme`() {
        assertEquals(
            "https://p3.douyinpic.com/aweme/720x720/path/cover.png",
            QishuiCarParsing.imageUrl(
                JSONObject("""{"urls":["https://other.example/a.jpg"],"uri":"/path/cover.png"}""")
            )
        )
        assertEquals(
            "https://p3.douyinpic.com/aweme/720x720/x.jpeg",
            QishuiCarParsing.imageUrl(JSONObject("""{"url":"https://p3.douyinpic.com/aweme/720x720/x.jpeg"}"""))
        )
        assertNull(QishuiCarParsing.imageUrl("relative/path"))
    }
}
