package moe.ouom.neriplayer.platform.account

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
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
import org.junit.Assert.assertTrue
import org.junit.Test

/** 汽水直链解析（h5/seo_track 匿名取 higher 档 m4a）与 QQ vkey 直链。 */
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
        val resolved = resolver.resolve("qishui", "7580937225443166244", "一点归鸿", loggedIn = true)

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
        val resolved = resolver.resolve("qishui", "7671108032546818048", "一点归鸿", loggedIn = true)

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
            resolver.resolve("qishui", "7580937225443166244", "一点归鸿", loggedIn = true)?.url
        )

        responseBody = "{}"
        assertNull(resolver.resolve("qishui", "7580937225443166244", "一点归鸿", loggedIn = true))
    }

    @Test
    fun `account direct is skipped for every platform when not logged in`() = runTest {
        // 未登录时四个平台一律返回 null，且不能发出任何取流请求：
        // 尤其汽水的 seo_track 是匿名接口，必须被门禁挡住，不能抢赢竞速。
        responseBody = """{"track_player":{"video_model":"{\"video_list\":[{\"main_url\":\"https://v3-luna.douyinvod.com/audio.m4a\"}]}"}}"""
        val resolver = AccountDirectSourceResolver(client, null, null, null)
        for (channel in listOf("qq", "kugou", "kuwo", "qishui")) {
            assertNull(resolver.resolve(channel, "some-id", "歌", loggedIn = false))
        }
        assertTrue("未登录不应发出任何直连请求", requests.isEmpty())
    }

    @Test
    fun `hasLogin is false when no cookie repository is available`() = runTest {
        val resolver = AccountDirectSourceResolver(client, null, null, null)
        for (channel in listOf("qq", "kugou", "kuwo", "qishui", "netease")) {
            org.junit.Assert.assertFalse(resolver.hasLogin(channel))
        }
    }

    // ---------- QQ ----------

    private class QQFixture {
        val requests = CopyOnWriteArrayList<Request>()
        /** filename 前缀 -> purl；空字符串表示返回空 purl */
        val purls = mutableMapOf(
            "RS02" to "/bad.flac",
            "F000" to "",
            "M800" to "/good.mp3"
        )
        /** 命中这些 purl 的 Range 探活返回 404，其余返回 206 */
        val notFoundPurls = mutableSetOf("/bad.flac")
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val response = if (request.url.encodedPath.contains("musicu.fcg")) {
                val data = JSONObject(request.url.queryParameter("data").orEmpty())
                val filename = data.optJSONObject("req_1")
                    ?.optJSONObject("param")
                    ?.optJSONArray("filename")
                    ?.optString(0)
                    .orEmpty()
                val prefix = filename.take(4)
                val purl = purls[prefix].orEmpty()
                val body = JSONObject()
                    .put("code", 0)
                    .put(
                        "req_1",
                        JSONObject()
                            .put("code", 0)
                            .put(
                                "data",
                                JSONObject()
                                    .put("sip", JSONArray().put("http://aqqmusic.tc.qq.com/"))
                                    .put(
                                        "midurlinfo",
                                        JSONArray().put(
                                            JSONObject()
                                                .put("filename", filename)
                                                .put("purl", purl)
                                        )
                                    )
                            )
                    )
                    .toString()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("fixture")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            } else {
                val notFound = notFoundPurls.any { request.url.encodedPath.endsWith(it) }
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (notFound) 404 else 206)
                    .message("fixture")
                    .body(
                        (if (notFound) "" else "audio")
                            .toResponseBody(if (notFound) null else "audio/mpeg".toMediaType())
                    )
                    .build()
            }
            response
        }.build()

        fun close() {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    @Test
    fun `qq direct requests one quality at a time via GET and skips unplayable purl`() = runTest {
        val fixture = QQFixture()
        try {
            val resolver = AccountDirectSourceResolver(fixture.client, null, null, null)
            val resolved = resolver.resolveQQ(
                songmid = "0039MnYb0qxYhV",
                name = "晴天",
                cookies = mapOf("uin" to "12345", "qm_keyst" to "key")
            )

            // RS02 返回了 purl 但探活 404，必须跳过；F000 空 purl 跳过；M800 探活 206 选中
            assertEquals("http://aqqmusic.tc.qq.com/good.mp3", resolved?.url)
            assertEquals("320k", resolved?.qualityKey)
            assertEquals("audio/mpeg", resolved?.mimeType)
            assertEquals(320, resolved?.bitrateKbps)

            val vkeyRequests = fixture.requests.filter { it.url.encodedPath.contains("musicu.fcg") }
            // F000 返回空 purl，一共发出 3 次 vkey 请求；每次都只带一个 filename
            assertEquals(3, vkeyRequests.size)
            val filenames = vkeyRequests.map { request ->
                assertEquals("GET", request.method)
                assertTrue(request.url.queryParameter("data").orEmpty().contains("\"filename\""))
                val param = JSONObject(request.url.queryParameter("data").orEmpty())
                    .getJSONObject("req_1")
                    .getJSONObject("param")
                val names = param.getJSONArray("filename")
                assertEquals(1, names.length())
                names.getString(0)
            }
            assertEquals(
                listOf("RS020039MnYb0qxYhV.flac", "F0000039MnYb0qxYhV.flac", "M8000039MnYb0qxYhV.mp3"),
                filenames
            )
            val probeRequests = fixture.requests.filter { it.header("Range") != null }
            // 只有非空 purl 才探活：bad.flac 和 good.mp3
            assertEquals(2, probeRequests.size)
            assertTrue(probeRequests.all { it.url.encodedPath.endsWith(".flac") || it.url.encodedPath.endsWith(".mp3") })
        } finally {
            fixture.close()
        }
    }

    @Test
    fun `qq direct returns null when all purls are empty or unplayable`() = runTest {
        val fixture = QQFixture()
        try {
            fixture.purls["M800"] = "/bad.mp3"
            fixture.notFoundPurls += "/bad.mp3"
            val resolver = AccountDirectSourceResolver(fixture.client, null, null, null)
            val resolved = resolver.resolveQQ(
                songmid = "0039MnYb0qxYhV",
                name = "晴天",
                cookies = mapOf("uin" to "12345", "qm_keyst" to "key")
            )
            assertNull(resolved)
        } finally {
            fixture.close()
        }
    }
}
