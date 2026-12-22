package moe.ouom.neriplayer.platform.search.api.client

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索结果详情（歌单 / 专辑 / 歌手 → 曲目）的解析测试。
 *
 * 端点本身已实测可用，这里锁住响应结构与字段映射：
 * QQ 歌单是 JSONP、QQ 专辑走免签 musicu、QQ 歌手要按 singer mid 过滤、酷狗只有 filename、
 * 酷我专辑没有按 id 取曲目的接口、只能靠「专辑名 + 歌手」搜索兜底并按歌手过滤。
 */
class PlatformSearchDetailApiTest {
    private val requests = CopyOnWriteArrayList<Request>()
    private val replies = ArrayDeque<String>()
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        requests += chain.request()
        val body = if (replies.isEmpty()) "{}" else replies.removeFirst()
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("fixture")
            .body(body.toResponseBody())
            .build()
    }.build()

    @After
    fun closeClient() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun requestBody(request: Request): String {
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun `qq collection strips jsonp and reads the playlist songs`() = runTest {
        replies += """jsonCallback({"code":0,"cdlist":[{"dissname":"歌单","songlist":[{"mid":"mid-1","name":"晴天","interval":269,"singer":[{"name":"周杰伦","mid":"s1"}],"album":{"mid":"alb","name":"叶惠美"}}]}]})"""

        val results = QqSearchDetailApi(client).collectionTracks("7039749142", "歌单")

        assertEquals(1, results?.size)
        val song = results!!.single()
        assertEquals(PlatformSearchType.SONG, song.type)
        assertEquals("mid-1", song.id)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.subtitle)
        assertEquals("叶惠美", song.album)
        assertEquals(269_000L, song.durationMs)
        assertTrue(requests.single().url.encodedPath.contains("fcg_ucc_getcdinfo_byids_cp.fcg"))
    }

    @Test
    fun `qq artist keeps only songs sung by the requested singer`() = runTest {
        replies += """
            {"music.search.SearchCgiService":{"code":0,"data":{"body":{"song":{"list":[
              {"mid":"m1","name":"晴天","interval":269,"singer":[{"name":"周杰伦","mid":"0025NhlN2yWrP4"}]},
              {"mid":"m2","name":"别人的歌","interval":200,"singer":[{"name":"别人","mid":"other"}]}
            ]}}}}}
        """.trimIndent()

        val results = QqSearchDetailApi(client).artistTracks("0025NhlN2yWrP4", "周杰伦", page = 1)

        assertEquals(1, results?.size)
        assertEquals("m1", results!!.single().id)
        // 签名接口必须带 zzc 签名，否则服务端直接拒绝
        assertTrue(requests.single().url.queryParameter("sign")?.startsWith("zzc") == true)
    }

    @Test
    fun `qq artist albums keep only the singer's albums`() = runTest {
        replies += """
            {"music.search.SearchCgiService":{"code":0,"data":{"body":{"album":{"list":[
              {"albumMID":"0041WVfh2vtlJE","albumName":"太阳之子","singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","publicTime":"2026-03-25"},
              {"albumMID":"other","albumName":"别人的专辑","singerMID":"other","singerName":"别人"}
            ]}}}}}
        """.trimIndent()

        val albums = QqSearchDetailApi(client).artistAlbums("0025NhlN2yWrP4", "周杰伦", page = 2)

        assertEquals(1, albums?.size)
        val album = albums!!.single()
        assertEquals(PlatformSearchType.PLAYLIST, album.type)
        assertEquals("0041WVfh2vtlJE", album.id)
        assertEquals("太阳之子", album.name)
        assertEquals("周杰伦", album.subtitle)
        assertEquals("2026-03-25", album.extras["publicTime"])
        assertTrue(album.coverUrl.orEmpty().contains("0041WVfh2vtlJE"))
        val body = requestBody(requests.single())
        assertTrue(body.contains("\"search_type\":2"))
        assertTrue(body.contains("\"page_num\":2"))
    }

    @Test
    fun `qq album tracks read the unsigned musicu module`() = runTest {
        replies += """
            {"code":0,"music.musichallAlbum.AlbumSongList":{"code":0,"data":{"albumMid":"0041WVfh2vtlJE","totalNum":2,"songList":[
              {"songInfo":{"mid":"m1","name":"西西里","interval":229,"singer":[{"mid":"0025NhlN2yWrP4","name":"周杰伦"}],"album":{"mid":"0041WVfh2vtlJE","name":"太阳之子"}}},
              {"songInfo":{"mid":"m2","name":"太阳之子","interval":240,"singer":[{"mid":"0025NhlN2yWrP4","name":"周杰伦"}],"album":{"mid":"0041WVfh2vtlJE","name":"太阳之子"}}}
            ]}}}
        """.trimIndent()

        val tracks = QqSearchDetailApi(client).albumTracks("0041WVfh2vtlJE", "太阳之子")

        assertEquals(listOf("西西里", "太阳之子"), tracks?.map { it.name })
        assertEquals("太阳之子", tracks!!.first().album)
        assertEquals(229_000L, tracks.first().durationMs)
        // 一页拿完就不再翻页；musicu 必须走 GET + data 查询参数（POST 会 500001）
        val request = requests.single()
        assertEquals("GET", request.method)
        assertTrue(request.url.encodedPath.contains("musicu.fcg"))
        assertTrue(request.url.queryParameter("data")?.contains("GetAlbumSongList") == true)
    }

    @Test
    fun `kugou album and singer tracks split the file name`() = runTest {
        replies += """{"status":1,"data":{"info":[{"filename":"周杰伦 - 龙战骑士","audio_id":"154262","hash":"abc","duration":271,"album_id":"960399"}]}}"""
        val album = KugouSearchDetailApi(client).collectionTracks("960399", "魔杰座")

        assertEquals(1, album?.size)
        assertEquals("龙战骑士", album!!.single().name)
        assertEquals("周杰伦", album.single().subtitle)
        assertEquals("154262", album.single().id)
        assertEquals("abc", album.single().extras["hash"])

        replies += """{"status":1,"data":{"info":[{"filename":"周杰伦 - 发如雪","audio_id":"339589","hash":"def","duration":299,"album_name":"十一月的萧邦"}]}}"""
        val singer = KugouSearchDetailApi(client).artistTracks("3520", "周杰伦", page = 1)

        assertEquals(1, singer?.size)
        assertEquals("发如雪", singer!!.single().name)
        assertEquals("十一月的萧邦", singer.single().album)
        assertEquals(2, requests.size)
        assertTrue(requests[0].url.encodedPath.endsWith("/album/song"))
        assertTrue(requests[1].url.encodedPath.endsWith("/singer/song"))
    }

    @Test
    fun `kugou artist songs page through the official endpoint`() = runTest {
        replies += """{"status":1,"data":{"total":1905,"info":[{"filename":"周杰伦 - 晴天","audio_id":"1","hash":"h1","duration":269}]}}"""

        val page2 = KugouSearchDetailApi(client).artistTracks("3520", "周杰伦", page = 2)

        assertEquals(1, page2?.size)
        val request = requests.single()
        assertEquals("2", request.url.queryParameter("page"))
        assertEquals("50", request.url.queryParameter("pagesize"))
    }

    @Test
    fun `kugou artist albums map the album fields`() = runTest {
        replies += """{"status":1,"data":{"total":49,"info":[
            {"albumid":"179652761","albumname":"太阳之子","singername":"周杰伦","songcount":13,"publishtime":"2026-03-25 00:00:00","imgurl":"http://imge.kugou.com/stdmusic/{size}/20260319/x.jpg"},
            {"albumid":"2","albumname":"别的专辑","singername":"别人","songcount":1,"imgurl":""}
        ]}}"""

        val albums = KugouSearchDetailApi(client).artistAlbums("3520", "周杰伦", page = 1)

        assertEquals(2, albums?.size)
        val first = albums!!.first()
        assertEquals("179652761", first.id)
        assertEquals("太阳之子", first.name)
        assertEquals(13L, first.extraCount)
        // 封面占位符要替换掉，否则会拿到带 {size} 的坏地址
        assertEquals("https://imge.kugou.com/stdmusic/400/20260319/x.jpg", first.coverUrl)
        assertEquals("2026-03-25 00:00:00", first.extras["publicTime"])
        assertNull(albums[1].coverUrl)
        assertTrue(requests.single().url.encodedPath.endsWith("/singer/album"))
    }

    @Test
    fun `kugou detail falls back to the backup cdn host`() = runTest {
        replies += """{"status":0,"error":"reset"}"""
        replies += """{"status":1,"data":{"info":[{"filename":"周杰伦 - 晴天","audio_id":"1","hash":"h1","duration":269}]}}"""

        val tracks = KugouSearchDetailApi(client).artistTracks("3520", "周杰伦", page = 1)

        assertEquals(listOf("晴天"), tracks?.map { it.name })
        assertEquals(2, requests.size)
        assertEquals("mobilecdnbj.kugou.com", requests[0].url.host)
        assertEquals("mobilecdn.kugou.com", requests[1].url.host)
    }

    @Test
    fun `kuwo artist reads the single quote literal while album by id stays unsupported`() = runTest {
        val api = KuwoSearchDetailApi(client)

        // 酷我专辑按 id 取曲目需要 csrf，匿名拿不到：必须明确不支持，改走关键词兜底
        assertFalse(api.supportsCollectionTracks)
        assertTrue(api.supportsKeywordCollectionTracks)
        assertFalse(api.supportsArtistAlbums)
        assertFalse(api.supportsAlbumTracks)
        // r.s 的 artistid 不支持翻页，界面不能显示「加载更多」
        assertFalse(api.supportsArtistTracksPaging)
        assertNull(api.collectionTracks("69918657", "即兴曲"))
        assertNull(api.albumTracks("69918657", "即兴曲"))
        assertEquals(0, requests.size)

        // 实测 artistid 返回体里 DC_TARGETID 是空数组，rid 只在 MUSICRID / MP3RID 里
        replies += "{'abslist':[{'DC_TARGETID':[],'MUSICRID':'MUSIC_166031326','MP3RID':'MP3_166031326','NAME':'烟花易冷','ARTIST':'周杰伦','ALBUM':'','DURATION':'24'}]}"
        val results = api.artistTracks("336", "周杰伦", page = 1)

        assertEquals(1, results?.size)
        assertEquals("166031326", results!!.single().id)
        assertEquals("烟花易冷", results.single().name)
        assertEquals(24_000L, results.single().durationMs)

        replies += "{'abslist':[{'MP3RID':'MP3_998877','NAME':'稻香','ARTIST':'周杰伦','DURATION':'223'}]}"
        val mp3RidFallback = api.artistTracks("336", "周杰伦", page = 1)
        assertEquals("998877", mp3RidFallback?.single()?.id)
    }

    @Test
    fun `kuwo album keyword fallback keeps only the artist songs and ranks album hits first`() = runTest {
        replies += """{'abslist':[
            {'DC_TARGETID':'1','NAME':'第51集&nbsp;魔杰座舰队','ARTIST':'有声书主播','ALBUM':'战舰时代','DURATION':'600'},
            {'DC_TARGETID':'2','NAME':'花海','ARTIST':'周杰伦','ALBUM':'','DURATION':'271'},
            {'DC_TARGETID':'3','NAME':'龙战骑士','ARTIST':'周杰伦','ALBUM':'魔杰座','DURATION':'244'},
            {'DC_TARGETID':'4','NAME':'别人的歌','ARTIST':'路人甲','ALBUM':'魔杰座','DURATION':'200'},
            {'DC_TARGETID':'5','NAME':'不该','ARTIST':'周杰伦\\\\u0026张惠妹','ALBUM':'','DURATION':'295'}
        ]}"""

        val results = KuwoSearchDetailApi(client).collectionTracksByKeyword("魔杰座", "周杰伦")

        // 有声书和别人的翻唱都要挡掉，专辑名对得上的排前面，合唱保留并还原转义
        assertEquals(listOf("龙战骑士", "花海", "不该"), results?.map { it.name })
        assertEquals("周杰伦&张惠妹", results!![2].subtitle)
        val request = requests.single()
        assertEquals("魔杰座 周杰伦", request.url.queryParameter("all"))
        assertEquals("music", request.url.queryParameter("ft"))
        // 第一页 50 条经常全是无关条目，必须多取一些
        assertEquals("100", request.url.queryParameter("rn"))
    }

    @Test
    fun `kuwo album keyword fallback caps the list`() = runTest {
        val items = (1..60).joinToString(",") { index ->
            "{'DC_TARGETID':'$index','NAME':'歌$index','ARTIST':'周杰伦','ALBUM':'','DURATION':'200'}"
        }
        replies += "{'abslist':[$items]}"

        val results = KuwoSearchDetailApi(client).collectionTracksByKeyword("魔杰座", "周杰伦")

        assertEquals(50, results?.size)
    }

    @Test
    fun `kuwo album keyword fallback gives up instead of showing unrelated results`() = runTest {
        val api = KuwoSearchDetailApi(client)

        // 没有歌手名就没法过滤，宁可不展开也不给一屏有声书
        assertNull(api.collectionTracksByKeyword("魔杰座", ""))
        assertEquals(0, requests.size)

        // 一条都对不上时返回 null，界面退回官方页面
        replies += "{'abslist':[{'DC_TARGETID':'1','NAME':'第51集&nbsp;魔杰座舰队','ARTIST':'有声书主播','ALBUM':'战舰时代','DURATION':'600'}]}"
        assertNull(api.collectionTracksByKeyword("魔杰座", "周杰伦"))
    }
}
