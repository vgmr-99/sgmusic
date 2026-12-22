package moe.ouom.neriplayer.platform.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

/**
 * 账号个人资料解析测试：用实测抓到的响应样本，防止把失效接口/错误字段当成"可用"。
 */
class AccountPlaylistApiTest {
    private val api = AccountPlaylistApi(okhttp3.OkHttpClient(), null, null)

    @Test
    fun `qq created playlists parsed from fcg_user_created_diss sample`() {
        // 实测样本（uin=10000 系统号）：disslist / diss_name / song_cnt / tid / dirid
        val sample = JSONObject(
            """{"code":0,"subcode":0,"message":"ok","data":{"encrypt_uin":"oKnzoen*","hostname":"10000","totoal":1,"disslist":[{"diss_name":"QZone背景音乐","diss_cover":"http://y.gtimg.cn/mediastyle/y/img/cover_qzone_130.jpg","song_cnt":1,"listen_num":0,"dirid":205,"tid":0,"dir_show":0}]}}"""
        )
        val list = api.parseCreatedPlaylists(sample, "10000")
        assertEquals(1, list.size)
        assertEquals("QZone背景音乐", list[0].name)
        assertEquals("dir:205", list[0].id) // 无 dissid/tid 时用 dirid 构造，避免 id 为空
        assertEquals(1, list[0].trackCount)
        assertTrue(list[0].coverUrl.startsWith("https://")) // http 强制升级 https
    }

    @Test
    fun `qq created playlists tolerate legacy list shape`() {
        val sample = JSONObject(
            """{"code":0,"data":{"list":[{"dissid":"123456","dissname":"我的歌单","imgurl":"http://x/y.jpg","song_count":42}]}}"""
        )
        val list = api.parseCreatedPlaylists(sample, "10000")
        assertEquals(1, list.size)
        assertEquals("123456", list[0].id)
        assertEquals("我的歌单", list[0].name)
        assertEquals(42, list[0].trackCount)
    }

    @Test
    fun `qq favorite songs parsed from profile order asset`() {
        val sample = JSONObject(
            """{"code":0,"data":{"totalsong":2,"songlist":[{"data":{"songid":1,"songname":"晴天","songmid":"0039MnYb0qxYhV","albumname":"叶惠美","albummid":"0025W0aQ1Y2s3P","interval":269,"singer":[{"name":"周杰伦"}]}},{"data":{"songname":"夜曲","songmid":"004AbCdE","singer":[]}}]}}"""
        )
        val songs = api.parseProfileSongs(sample)
        assertEquals(2, songs.size)
        assertEquals("晴天", songs[0].name)
        assertEquals("0039MnYb0qxYhV", songs[0].audioId)
        assertEquals("周杰伦", songs[0].artist)
        assertEquals(269_000L, songs[0].durationMs)
        assertTrue(songs[0].coverUrl!!.contains("0025W0aQ1Y2s3P"))
        assertEquals("", songs[1].artist) // 无歌手不抛异常
    }

    @Test
    fun `qq collected playlists albums artists parsed`() {
        val playlists = JSONObject(
            """{"code":0,"data":{"cdlist":[{"dissid":777,"dissname":"收藏的歌单","songnum":9,"logo":"http://x/c.jpg"}]}}"""
        )
        val albums = JSONObject(
            """{"code":0,"data":{"albumlist":[{"albummid":"A1B2","albumname":"收藏的专辑","singer":"周杰伦"}]}}"""
        )
        val artists = JSONObject(
            """{"code":0,"data":{"singerlist":[{"singermid":"S1","singername":"收藏的歌手"}]}}"""
        )
        val p = mutableListOf<AccountPlaylistApi.AccountProfileItem>()
        val a = mutableListOf<AccountPlaylistApi.AccountProfileItem>()
        val r = mutableListOf<AccountPlaylistApi.AccountProfileItem>()
        api.parseProfilePlaylists(playlists, p)
        api.parseProfileAlbums(albums, a)
        api.parseProfileArtists(artists, r)
        assertEquals(1, p.size)
        assertEquals(AccountPlaylistApi.ProfileKind.COLLECTED_PLAYLIST, p[0].kind)
        assertEquals("9 首", p[0].subtitle)
        assertEquals(1, a.size)
        assertEquals(AccountPlaylistApi.ProfileKind.COLLECTED_ALBUM, a[0].kind)
        assertEquals("周杰伦", a[0].subtitle)
        assertEquals(1, r.size)
        assertEquals(AccountPlaylistApi.ProfileKind.FOLLOWED_ARTIST, r[0].kind)
        assertTrue(r[0].routeKey.startsWith("profile:FOLLOWED_ARTIST:"))
    }

    @Test
    fun `privacy response yields empty instead of crash`() {
        // 实测 privacy 响应（code=4000）
        val privacy = JSONObject("""{"code":4000,"subcode":4000,"msg":"privacy","data":{}}""")
        assertTrue(api.parseProfileSongs(privacy).isEmpty())
        assertTrue(api.parseCreatedPlaylists(privacy, "10000").isEmpty())
    }

    @Test
    fun `qq playlist tracks parsed from cdlist not data`() {
        // getcdinfo 实测结构：cdlist[0].songlist；new_format=1 字段 mid/name/album.mid，
        // 旧格式 songmid/songname/albummid 也要兼容
        val sample = JSONObject(
            """{"code":0,"cdlist":[{"dissname":"收藏的歌单","songlist":[{"mid":"M1","name":"新格式歌","interval":200,"singer":[{"name":"歌手甲"}],"album":{"mid":"AL1","name":"专辑甲"}},{"songmid":"M2","songname":"旧格式歌","interval":180,"singer":[{"name":"歌手乙"}],"albummid":"AL2","albumname":"专辑乙"}]}]}"""
        )
        val songs = api.parseQqPlaylistTracks(sample)
        assertEquals(2, songs.size)
        assertEquals("M1", songs[0].audioId)
        assertEquals("新格式歌", songs[0].name)
        assertEquals("歌手甲", songs[0].artist)
        assertEquals("专辑甲", songs[0].album)
        assertEquals(200_000L, songs[0].durationMs)
        assertTrue(songs[0].coverUrl!!.contains("AL1"))
        assertEquals("M2", songs[1].audioId)
        assertEquals("旧格式歌", songs[1].name)
        assertEquals("专辑乙", songs[1].album)
    }

    @Test
    fun `qq playlist tracks empty on error or missing cdlist`() {
        assertTrue(api.parseQqPlaylistTracks(JSONObject("""{"code":4000,"cdlist":[]}""")).isEmpty())
        // 旧代码误读的 data.songlist 结构不应被当成歌单曲目
        assertTrue(
            api.parseQqPlaylistTracks(JSONObject("""{"code":0,"data":{"songlist":[]}}""")).isEmpty()
        )
        assertTrue(api.parseQqPlaylistTracks(null).isEmpty())
    }

    @Test
    fun `qq dir playlist id and favorite mapping`() {
        assertEquals(205L, api.qqDirId("dir:205"))
        assertNull(api.qqDirId("123456"))
        assertNull(api.qqDirId("dir:abc"))
        assertTrue(api.isQqFavoritePlaylistId("favorite"))
        assertTrue(api.isQqFavoritePlaylistId("dir:201"))
        assertTrue(!api.isQqFavoritePlaylistId("dir:205"))
    }

    @Test
    fun `jsonp response stripped`() {
        assertEquals(0, api.parseJsonOrJsonp("""callback({"code":0})""")!!.optInt("code"))
        assertEquals(0, api.parseJsonOrJsonp("""{"code":0}""")!!.optInt("code"))
        assertNull(api.parseJsonOrJsonp("not json"))
    }

    @Test
    fun `qq album tracks parsed from songInfo wrapper`() {
        val list = org.json.JSONArray(
            """[{"songInfo":{"mid":"M3","name":"专辑歌","interval":190,"singer":[{"name":"歌手丙"}],"album":{"mid":"AL3","name":"专辑丙"}}}]"""
        )
        val songs = api.parseQqSongs(list)
        assertEquals(1, songs.size)
        assertEquals("M3", songs[0].audioId)
        assertEquals("专辑歌", songs[0].name)
        assertEquals("专辑丙", songs[0].album)
    }
}
