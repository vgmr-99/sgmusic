package moe.ouom.neriplayer.platform.search.api.client

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import moe.ouom.neriplayer.platform.search.api.PlatformSearchType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 搜索端点 fallback 测试：主端点返回空时，必须自动切到备用端点拿到结果。
 * 这样才不会在真机上出现"歌单有、歌曲空"的半残状态。
 */
class SearchFallbackTest {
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

    @Test
    fun `qq song search falls back to secondary cgi when primary returns empty`() = runTest {
        // 签名聚合接口空结果 -> 旧端点主路径空 -> 备用端点有歌
        replies += """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"song":{"list":[]}}}}}"""
        replies += """{"code":0,"data":{"song":{"list":[]}}}"""
        replies += """
            {"code":0,"data":{"song":{"list":[
              {"songmid":"mid-1","songname":"\u6674\u5929","interval":269,
               "albumname":"\u53f6\u60c0\u7f8e","albummid":"alb",
               "singer":[{"name":"\u5468\u6770\u4f26"}]}
            ]}}}
        """.trimIndent()

        val results = QQPlatformSearchApi(client).search("晴天", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        assertEquals("mid-1", results.single().id)
        assertEquals("晴天", results.single().name)
        assertEquals(3, requests.size)
        assertEquals("/cgi-bin/musics.fcg", requests[0].url.encodedPath)
        assertEquals("/soso/fcgi-bin/client_search_cp", requests[1].url.encodedPath)
        assertEquals("/soso/fcgi-bin/search_for_qq_cp", requests[2].url.encodedPath)
    }

    @Test
    fun `qq song search stops at primary when it has results`() = runTest {
        // 签名聚合接口拿到结果后不再发后续请求
        replies += """{"code":0,"music.search.SearchCgiService":{"code":0,"data":{"body":{"song":{"list":[
              {"mid":"mid-1","name":"\u6674\u5929","interval":269,
               "album":{"mid":"alb","name":"\u53f6\u60c0\u7f8e"},
               "singer":[{"name":"\u5468\u6770\u4f26"}]}
            ]}}}}}"""

        val results = QQPlatformSearchApi(client).search("晴天", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        assertEquals("mid-1", results.single().id)
        assertEquals(1, requests.size)
        assertEquals("/cgi-bin/musics.fcg", requests.single().url.encodedPath)
    }

    @Test
    fun `kugou song search falls back to mobilecdn when primary returns empty`() = runTest {
        // 主端点 total=0，备用端点有歌
        replies += """{"status":1,"data":{"total":0,"lists":[]}}"""
        replies += """
            {"status":1,"data":{"total":1,"info":[
              {"hash":"abc123","songname":"\u6674\u5929","singername":"\u5468\u6770\u4f26",
               "album_name":"\u53f6\u60c0\u7f8e","duration":269,"audio_id":"339589","album_id":"958909"}
            ]}}
        """.trimIndent()

        val results = KugouSearchApi(client).search("晴天", PlatformSearchType.SONG, 1)

        assertEquals(1, results.size)
        val song = results.single()
        assertEquals("339589", song.id)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.subtitle)
        assertEquals(269000L, song.durationMs)
        assertTrue(song.coverUrl!!.contains("abc123"))
        assertEquals("abc123", song.extras["hash"])
        assertEquals(2, requests.size)
        assertEquals("/song_search_v2", requests[0].url.encodedPath)
        assertEquals("/api/v3/search/song", requests[1].url.encodedPath)
    }
}
