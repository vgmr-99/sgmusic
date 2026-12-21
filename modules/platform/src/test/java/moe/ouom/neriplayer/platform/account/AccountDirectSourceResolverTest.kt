package moe.ouom.neriplayer.platform.account

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 汽水直链解析（h5/seo_track 匿名取 higher 档 m4a）。 */
class AccountDirectSourceResolverTest {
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
    fun `qishui direct reads main url and quality from seo track`() = runTest {
        val model = JSONObject()
            .put("video_list", JSONArray().put(
                JSONObject()
                    .put("main_url", "https://v3-luna.douyinvod.com/audio.m4a")
                    .put("backup_url", "https://v26-luna.douyinvod.com/audio.m4a")
                    .put("video_meta", JSONObject().put("vtype", "m4a").put("quality", "higher").put("bitrate", 129445))
            ))
        responseBody = JSONObject()
            .put("track_player", JSONObject().put("video_model", model.toString()))
            .toString()

        val resolver = AccountDirectSourceResolver(client, null, null, null)
        val resolved = resolver.resolve("qishui", "7580937225443166244", "一点归鸿")

        assertEquals("https://v3-luna.douyinvod.com/audio.m4a", resolved?.url)
        assertEquals("audio/mp4", resolved?.mimeType)
        assertEquals("higher", resolved?.qualityKey)
        assertEquals(129, resolved?.bitrateKbps)
        val request = requests.single()
        assertEquals("api.qishui.com", request.url.host)
        assertEquals("/luna/h5/seo_track", request.url.encodedPath)
        assertEquals("7580937225443166244", request.url.queryParameter("track_id"))
        assertEquals("web", request.url.queryParameter("device_platform"))
    }

    @Test
    fun `qishui direct skips encrypted variants and picks the highest bitrate`() = runTest {
        val variants = JSONArray()
            .put(
                JSONObject()
                    .put("main_url", "https://v3-luna.douyinvod.com/encrypted.m4a")
                    .put("spade_a", "abc")
                    .put("video_meta", JSONObject().put("vtype", "m4a").put("quality", "highest").put("bitrate", 999999))
            )
            .put(
                JSONObject()
                    .put("main_url", "https://v3-luna.douyinvod.com/medium.m4a")
                    .put("video_meta", JSONObject().put("vtype", "m4a").put("quality", "medium").put("bitrate", 65437))
            )
            .put(
                JSONObject()
                    .put("main_url", "https://v3-luna.douyinvod.com/higher.m4a")
                    .put("play_auth", "enc")
                    .put("video_meta", JSONObject().put("vtype", "m4a").put("quality", "higher").put("bitrate", 129445))
            )
        val model = JSONObject().put("video_list", variants)
        responseBody = JSONObject()
            .put("track_player", JSONObject().put("video_model", model.toString()))
            .toString()

        val resolver = AccountDirectSourceResolver(client, null, null, null)
        val resolved = resolver.resolve("qishui", "7671108032546818048", "一点归鸿")

        assertEquals("https://v3-luna.douyinvod.com/medium.m4a", resolved?.url)
        assertEquals("medium", resolved?.qualityKey)
        assertEquals(65, resolved?.bitrateKbps)
    }

    @Test
    fun `qishui direct falls back to backup url and tolerates missing player`() = runTest {
        val model = JSONObject().put("video_list", JSONArray().put(
            JSONObject().put("backup_url", "https://v26-luna.douyinvod.com/backup.m4a")
        ))
        responseBody = JSONObject()
            .put("track_player", JSONObject().put("video_model", model.toString()))
            .toString()

        val resolver = AccountDirectSourceResolver(client, null, null, null)
        assertEquals(
            "https://v26-luna.douyinvod.com/backup.m4a",
            resolver.resolve("qishui", "7580937225443166244", "一点归鸿")?.url
        )

        responseBody = "{}"
        assertNull(resolver.resolve("qishui", "7580937225443166244", "一点归鸿"))
    }
}
