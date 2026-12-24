package moe.ouom.neriplayer.platform.search.api.client

import moe.ouom.neriplayer.platform.search.api.client.chart.KugouChartApi

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.common.format.normalizeKugouCoverUrl
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 免登录搜索与浏览的解析测试。
 */
class PlatformSearchApiTest {
    private val requests = CopyOnWriteArrayList<Request>()
    private var responseBody = "{}"
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        requests += chain.request()
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("fixture")
            .body(responseBody.toResponseBody())
            .build()
    }.build()

    @After
    fun closeClient() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    @Test
    fun `qq song search maps the id, artist and cover`() = runTest {
        responseBody = """
            {"code":0,"data":{"song":{"list":[
              {"songmid":"003OUlho2HcRHC","songname":"晴天","interval":269,
               "albumname":"叶惠美","albummid":"002rODniR2x1ez",
               "singer":[{"name":"周杰伦"},{"name":"费玉清"}]}
            ]}}}
        """.trimIndent()

        val results = QQPlatformSearchApi(client).search("晴天", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        val song = results.single()
        assertEquals(PlatformSearchType.SONG, song.type)
        assertEquals("003OUlho2HcRHC", song.id)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦/费玉清", song.subtitle)
        assertEquals("叶惠美", song.album)
        assertEquals(269000L, song.durationMs)
        assertEquals(
            "https://y.qq.com/music/photo_new/T002R800x800M000002rODniR2x1ez.jpg",
            song.coverUrl
        )
        assertEquals("https://y.qq.com/n/ryqq/songDetail/003OUlho2HcRHC", song.webUrl)
        // 歌曲优先走签名聚合接口，失败回退旧 soso 端点：mock 只认旧端点结构，
        // 所以最后命中的请求是 client_search_cp
        assertEquals(
            "/soso/fcgi-bin/client_search_cp",
            requests.last().url.encodedPath
        )
    }

    @Test
    fun `qq exposes song playlist and artist categories`() {
        assertEquals(
            setOf(
                PlatformSearchType.SONG,
                PlatformSearchType.PLAYLIST,
                PlatformSearchType.ARTIST
            ),
            QQPlatformSearchApi(client).supportedTypes
        )
    }

    @Test
    fun `qq playlist search reads diss id name owner and count`() = runTest {
        responseBody = """
            {"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"songlist":[
              {"dissid":"7039749142","dissname":"百听不厌的周杰伦","songnum":128,
               "imgurl":"http://qpic.y.qq.com/cover.jpg","creator":{"name":"今晚月色很美"}}
            ]}}}}
        """.trimIndent()

        val results = QQPlatformSearchApi(client).search("周杰伦", PlatformSearchType.PLAYLIST, 1)

        assertEquals(1, results.size)
        val playlist = results.single()
        assertEquals(PlatformSearchType.PLAYLIST, playlist.type)
        assertEquals("7039749142", playlist.id)
        assertEquals("百听不厌的周杰伦", playlist.name)
        assertEquals("今晚月色很美", playlist.subtitle)
        assertEquals(128L, playlist.extraCount)
        assertEquals("https://qpic.y.qq.com/cover.jpg", playlist.coverUrl)
        assertEquals("https://y.qq.com/n/ryqq/playlist/7039749142", playlist.webUrl)
        assertEquals("/cgi-bin/musics.fcg", requests.single().url.encodedPath)
    }

    @Test
    fun `qq artist search reads singer mid name and counts`() = runTest {
        responseBody = """
            {"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"singer":[
              {"singerMID":"0025NhlN2yWrP4","singerName":"周杰伦","songNum":1012,"albumNum":43,
               "singerPic":"http://y.gtimg.cn/photo.jpg"}
            ]}}}}
        """.trimIndent()

        val results = QQPlatformSearchApi(client).search("周杰伦", PlatformSearchType.ARTIST, 1)

        assertEquals(1, results.size)
        val artist = results.single()
        assertEquals(PlatformSearchType.ARTIST, artist.type)
        assertEquals("0025NhlN2yWrP4", artist.id)
        assertEquals("周杰伦", artist.name)
        assertEquals("1012 首歌曲 · 43 张专辑", artist.subtitle)
        assertEquals("https://y.gtimg.cn/photo.jpg", artist.coverUrl)
        assertEquals("https://y.qq.com/n/ryqq/singer/0025NhlN2yWrP4", artist.webUrl)
    }

    @Test
    fun `zzc signature matches the reference vector`() {
        // 参考值由实测可用的签名实现生成，确保 Base64 + 异或 + 字符抽取没有偏差
        assertEquals(
            "zzcf67a85bjizk48l4jg8r1xefyh9b6o3048f3db619",
            qqZzcSign("""{"test":"payload"}""")
        )
        val sign = qqZzcSign("test-payload")
        assertTrue(sign.startsWith("zzc"))
        assertEquals(sign, sign.lowercase())
        assertEquals(sign, qqZzcSign("test-payload"))
    }

    @Test
    fun `kugou song search reads the audio id and duration`() = runTest {
        responseBody = """
            {"status":1,"data":{"lists":[
              {"Audioid":"1B56126A8A03924F1DD066259C095CBC","SongName":"晴天",
               "SingerName":"周杰伦","AlbumName":"叶惠美","Duration":269,
               "Image":"http://imge.kugou.com/stdmusic/{size}/20210812/20210812225644733646.jpg"}
            ]}}
        """.trimIndent()

        val results = KugouSearchApi(client).search("晴天", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        val song = results.single()
        assertEquals("1B56126A8A03924F1DD066259C095CBC", song.id)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.subtitle)
        assertEquals(269000L, song.durationMs)
        // v2 搜索的 Image 是带 {size} 占位符的模板，必须展开并升级为 https，否则封面加载失败
        assertEquals(
            "https://imge.kugou.com/stdmusic/500/20210812/20210812225644733646.jpg",
            song.coverUrl
        )
        assertEquals("/song_search_v2", requests.single().url.encodedPath)
    }

    @Test
    fun `kugou cover template normalizer fills size and upgrades scheme`() {
        assertEquals(
            "https://imge.kugou.com/stdmusic/500/20210812/x.jpg",
            normalizeKugouCoverUrl(" http://imge.kugou.com/stdmusic/{size}/20210812/x.jpg ")
        )
        assertEquals(
            "https://imge.kugou.com/240/x.jpg",
            normalizeKugouCoverUrl("http://imge.kugou.com/{size}/x.jpg", size = 240)
        )
        assertNull(normalizeKugouCoverUrl("   "))
        assertNull(normalizeKugouCoverUrl(null))
    }

    @Test
    fun `kugou cover uses union_cover template and falls back to hash`() {
        // 真实搜索结果：trans_param.union_cover 带 {size} 占位，旧的 hash 拼法已 404
        val withTemplate = org.json.JSONObject(
            """{"hash":"9687b811f36b32ef52e25026eb2ce7f0","trans_param":{"union_cover":"http://imge.kugou.com/stdmusic/{size}/20210812/20210812225644733646.jpg"}}"""
        )
        assertEquals(
            "https://imge.kugou.com/stdmusic/500/20210812/20210812225644733646.jpg",
            kugouSongCoverUrl(withTemplate)
        )
        // 没有 union_cover 时退回旧 hash 拼法（兼容老响应）
        val legacy = org.json.JSONObject("""{"hash":"abc123"}""")
        assertEquals("https://imge.kugou.com/500/500/abc123.jpg", kugouSongCoverUrl(legacy))
        // 什么都没有时返回 null，不编造 URL
        assertNull(kugouSongCoverUrl(org.json.JSONObject("{}")))
    }

    @Test
    fun `kugou playlist category maps albums`() = runTest {
        responseBody = """
            {"status":1,"data":{"lists":[
              {"albumid":"966846","albumname":"叶惠美","singer":"周杰伦",
               "img":"http://imge.kugou.com/stdmusic/{size}/20230810/2.jpg","songcount":11}
            ]}}
        """.trimIndent()

        val results = KugouSearchApi(client).search("晴天", PlatformSearchType.PLAYLIST, 1)

        assertEquals(1, results.size)
        val album = results.single()
        assertEquals(PlatformSearchType.PLAYLIST, album.type)
        assertEquals("966846", album.id)
        assertEquals("叶惠美", album.name)
        assertEquals("周杰伦", album.subtitle)
        assertEquals(11L, album.extraCount)
        assertEquals(
            "https://imge.kugou.com/stdmusic/500/20230810/2.jpg",
            album.coverUrl
        )
        assertEquals("https://www.kugou.com/yy/album/966846/", album.webUrl)
        assertEquals("/album_search", requests.single().url.encodedPath)
    }

    @Test
    fun `kugou artist category maps singers`() = runTest {
        responseBody = """{"status":1,"data":[{"singername":"周杰伦","singerid":3520}]}"""

        val results = KugouSearchApi(client).search("周杰伦", PlatformSearchType.ARTIST, 1)

        assertEquals(1, results.size)
        val artist = results.single()
        assertEquals(PlatformSearchType.ARTIST, artist.type)
        assertEquals("3520", artist.id)
        assertEquals("周杰伦", artist.name)
        assertEquals("https://www.kugou.com/yy/singer/3520/", artist.webUrl)
        assertEquals("/api/v3/search/singer", requests.single().url.encodedPath)
    }

    @Test
    fun `qishui song search uses the public aggregated endpoint and maps fields`() = runTest {
        responseBody = """
            {"data":{"list":[
              {"item_id":"7580937225443166244","title":"一点归鸿","media_type":"music",
               "source":"qishui","author_info":{"name":"吴晓柯"},
               "cover_url":"https:/p3-luna.douyinpic.com/img/abc~tplv-x-qishui:0:360.image",
               "duration":179,"collection_name":null}
            ]}}
        """.trimIndent()

        val results = QishuiSearchApi(client).search("一点归鸿", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        val track = results.single()
        assertEquals("7580937225443166244", track.id)
        assertEquals("一点归鸿", track.name)
        assertEquals("吴晓柯", track.subtitle)
        assertEquals(179000L, track.durationMs)
        assertEquals(
            "https://p3-luna.douyinpic.com/img/abc~tplv-x-qishui:0:360.image",
            track.coverUrl
        )
        assertEquals("https://www.qishui.com/track/7580937225443166244", track.webUrl)
        val request = requests.single()
        assertEquals("api-vehicle.volcengine.com", request.url.host)
        assertEquals("/v2/search/type", request.url.encodedPath)
        assertEquals("一点归鸿", request.url.queryParameter("keyword"))
        assertEquals("music", request.url.queryParameter("search_type"))
        assertEquals("qishui", request.url.queryParameter("search_source"))
    }

    @Test
    fun `qishui song search does not paginate beyond the first page`() = runTest {
        responseBody = """{"data":{"list":[]}}"""

        assertTrue(QishuiSearchApi(client).search("一点归鸿", PlatformSearchType.SONG, 2).isEmpty())
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `qishui song search falls back to the unsigned PC all search`() = runTest {
        val seen = CopyOnWriteArrayList<Request>()
        val fallbackClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            seen += request
            val body = if (request.url.encodedPath == "/luna/pc/search/all") {
                """
                    {"result_groups":[{"id":"tracks","data":[{"meta":{"item_type":"track"},
                     "entity":{"track":{"id":"7671108032546818048","name":"一点归鸿","duration":129294,
                       "artists":[{"name":"沈听澜"}],
                       "album":{"name":"人海旧年","url_cover":{"uri":"tos-cn-v-1/abc","template_prefix":"tplv-x"}}}}}]}]}
                """.trimIndent()
            } else {
                """{"data":{"list":[]}}"""
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("fixture").body(body.toResponseBody()).build()
        }.build()
        try {
            val results = QishuiSearchApi(fallbackClient).search("一点归鸿", PlatformSearchType.SONG, 1)

            assertEquals(1, results.size)
            val track = results.single()
            assertEquals("7671108032546818048", track.id)
            assertEquals("一点归鸿", track.name)
            assertEquals("沈听澜", track.subtitle)
            assertEquals("人海旧年", track.album)
            assertEquals(129294L, track.durationMs)
            // 只有 uri 没有 urls 时走抖音 aweme 免签名直链
            assertEquals("https://p3.douyinpic.com/aweme/720x720/tos-cn-v-1/abc.jpeg", track.coverUrl)
            assertEquals("https://www.qishui.com/track/7671108032546818048", track.webUrl)
            assertEquals(
                listOf("/v2/search/type", "/luna/pc/search/all"),
                seen.map { it.url.encodedPath }
            )
            val allRequest = seen.last()
            assertEquals("386088", allRequest.url.queryParameter("aid"))
            assertEquals("web", allRequest.url.queryParameter("device_platform"))
            assertEquals("pc_web", allRequest.url.queryParameter("channel"))
            assertEquals("一点归鸿", allRequest.url.queryParameter("q"))
        } finally {
            fallbackClient.dispatcher.executorService.shutdown()
            fallbackClient.connectionPool.evictAll()
        }
    }

    @Test
    fun `qishui playlist and artist search use the unsigned PC endpoints`() = runTest {
        responseBody = """
            {"result_groups":[{"id":"playlists","data":[{"meta":{"item_type":"playlist"},
             "entity":{"playlist":{"id":"7624726859628183552","title":"晴天歌单",
               "owner":{"nickname":"某用户"},"count_tracks":30,
               "url_cover":{"uri":"u1","urls":["https://p3-luna.douyinpic.com/img/"],"template_prefix":"tplv-x"}}}}]}]}
        """.trimIndent()

        val playlists = QishuiSearchApi(client).search("晴天", PlatformSearchType.PLAYLIST, 1)

        assertEquals(1, playlists.size)
        assertEquals("7624726859628183552", playlists.single().id)
        assertEquals("某用户", playlists.single().subtitle)
        assertEquals(30L, playlists.single().extraCount)
        assertEquals(
            "https://www.qishui.com/playlist/7624726859628183552",
            playlists.single().webUrl
        )
        assertEquals("/luna/pc/search/playlist", requests[0].url.encodedPath)
        assertEquals("0", requests[0].url.queryParameter("cursor"))

        responseBody = """
            {"result_groups":[{"id":"artists","data":[{"meta":{"item_type":"artist"},
             "entity":{"artist":{"id":"6681166129722824706","name":"周杰伦","count_tracks":10,
               "url_avatar":{"uri":"a1","urls":["https://p3-luna.douyinpic.com/img/"],"template_prefix":"tplv-x"}}}}]}]}
        """.trimIndent()

        val artists = QishuiSearchApi(client).search("周杰伦", PlatformSearchType.ARTIST, 2)

        assertEquals(1, artists.size)
        assertEquals("6681166129722824706", artists.single().id)
        assertEquals("周杰伦", artists.single().name)
        assertEquals(
            "https://p3-luna.douyinpic.com/img/a1~tplv-x-image.image",
            artists.single().coverUrl
        )
        assertEquals("https://www.qishui.com/artist/6681166129722824706", artists.single().webUrl)
        assertEquals("/luna/pc/search/artist", requests[1].url.encodedPath)
        assertEquals("20", requests[1].url.queryParameter("cursor"))
    }

    @Test
    fun `platform search tolerates an empty payload`() = runTest {
        responseBody = """{"result_groups":[]}"""

        assertTrue(QishuiSearchApi(client).search("晴天", PlatformSearchType.PLAYLIST, 1).isEmpty())

        responseBody = ""
        assertTrue(QishuiSearchApi(client).search("晴天", PlatformSearchType.SONG, 1).isEmpty())
    }

    @Test
    fun `kugou chart maps the rank entries`() = runTest {
        responseBody = """
            {"data":{"info":[
              {"songname":"慌啥子嘛","authors":[{"name":"村口吴老二"}],"rank_count":17,
               "hash":"D0F928C394C175BC0F4CAD8B9C3B5E9E"}
            ]}}
        """.trimIndent()

        val entries = KugouChartApi(client).hotSearch()

        assertEquals(1, entries.size)
        assertEquals("慌啥子嘛", entries.single().title)
        assertEquals("村口吴老二", entries.single().subtitle)
        assertEquals(17L, entries.single().score)
        assertEquals(moe.ouom.neriplayer.platform.search.api.ChartProvider.KUGOU, entries.single().source)
        assertEquals("/api/v5/rank/song", requests.single().url.encodedPath)
    }

    @Test
    fun `kugou chart tolerates a payload without rank info`() = runTest {
        responseBody = """{"data":{}}"""

        assertTrue(KugouChartApi(client).hotSearch().isEmpty())
        assertEquals("8888", requests.single().url.queryParameter("rankid"))
    }
}
