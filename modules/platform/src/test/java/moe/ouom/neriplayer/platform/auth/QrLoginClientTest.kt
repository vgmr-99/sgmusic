package moe.ouom.neriplayer.platform.auth

import org.junit.Assert.assertEquals
import org.junit.Test

/** 扫码登录协议核心算法测试：与实测参考值比对，防止移植时算法走样。 */
class QrLoginClientTest {

    @Test
    fun `qq hash33 matches reference implementation`() {
        // 参考 implementation：h += (h << 5) + char; return h & 0x7fffffff
        assertEquals(0, QqQrLoginClient.hash33(""))
        assertEquals(97, QqQrLoginClient.hash33("a"))
        assertEquals(1079117749, QqQrLoginClient.hash33("qrsig-sample"))
        // 相同输入必须稳定
        assertEquals(QqQrLoginClient.hash33("abc"), QqQrLoginClient.hash33("abc"))
    }

    @Test
    fun `qq gtk33 matches reference implementation`() {
        // g_tk = 5381 初值，用于 OAuth authorize；与 ptqrtoken 的 hash33 不同
        assertEquals(5381, QqQrLoginClient.gtk33(""))
        assertEquals(1603511817, QqQrLoginClient.gtk33("@samplePskey123"))
    }

    @Test
    fun `qq hash33 is bounded to 31 bits`() {
        val value = QqQrLoginClient.hash33("a-very-long-qrsig-value-with-many-characters-1234567890")
        assert(value >= 0)
        assert(value <= Int.MAX_VALUE)
    }

    @Test
    fun `qq cookie normalizer aligns qm_keyst aliases`() {
        val normalized = PlatformCookieNormalizers.qq(
            mapOf("musicid" to "123456", "qm_keystore" to "KEY")
        )
        assertEquals("123456", normalized["uin"])
        assertEquals("KEY", normalized["qqmusic_key"])
        assertEquals("KEY", normalized["qm_keyst"])
    }

    @Test
    fun `kugou cookie normalizer maps web login t and KuGoo`() {
        val normalized = PlatformCookieNormalizers.kugou(
            mapOf(
                "t" to "abc123token",
                "KuGoo" to "KugooID=2040405241&KugooPwd=xxxx&NickName=name&Pic=http%3A%2F%2Fimg"
            )
        )
        assertEquals("abc123token", normalized["token"])
        assertEquals("2040405241", normalized["userid"])
    }

    @Test
    fun `kugou cookie normalizer keeps qr token and userid`() {
        val normalized = PlatformCookieNormalizers.kugou(
            mapOf("token" to "qr-token", "userid" to "10001")
        )
        assertEquals("qr-token", normalized["token"])
        assertEquals("10001", normalized["userid"])
    }

    @Test
    fun `kuwo cookie normalizer keeps userid and maps legacy uid`() {
        assertEquals("123456", PlatformCookieNormalizers.kuwo(mapOf("userid" to "123456"))["userid"])
        assertEquals("654321", PlatformCookieNormalizers.kuwo(mapOf("uid" to "654321"))["userid"])
        assertEquals("888888", PlatformCookieNormalizers.kuwo(mapOf("kuwo_id" to "888888"))["userid"])
        assert(!PlatformCookieNormalizers.kuwo(mapOf("uid" to "0")).containsKey("userid"))
    }

    @Test
    fun `kugou web signature matches reference`() {
        // 用 Python 实测相同参数算出的 MD5 值
        val params = linkedMapOf(
            "dfid" to "-",
            "mid" to "undefined",
            "uuid" to "-",
            "appid" to "1005",
            "clientver" to "20489",
            "clienttime" to "1766123456",
            "plat" to "4",
            "qrcode" to "5537445c763e72bd61dd39403e6aa5d21001"
        )
        val sign = KugouQrLoginClient.webSignature(params)
        assertEquals("27de48f75b8a2e13d4209ccc6a0b6cdb", sign)
    }

    @Test
    fun `kugou web signature is order independent`() {
        val a = linkedMapOf("b" to "2", "a" to "1")
        val b = linkedMapOf("a" to "1", "b" to "2")
        assertEquals(KugouQrLoginClient.webSignature(a), KugouQrLoginClient.webSignature(b))
    }

    @Test
    fun `kugou web signature is deterministic`() {
        val params = mapOf("appid" to "1005", "type" to "1")
        assertEquals(KugouQrLoginClient.webSignature(params), KugouQrLoginClient.webSignature(params))
        assert(KugouQrLoginClient.webSignature(params) != KugouQrLoginClient.webSignature(mapOf("appid" to "1006", "type" to "1")))
    }

    @Test
    fun `kugou android signature matches reference`() {
        val params = linkedMapOf(
            "dfid" to "-", "mid" to "undefined", "uuid" to "-",
            "appid" to "1005", "clientver" to "20489", "clienttime" to "1766123456",
            "plat" to "1", "userid" to "123", "token" to "abc"
        )
        val body = "{\"userid\":123,\"token\":\"abc\",\"total_ver\":979,\"type\":2,\"page\":1,\"pagesize\":30}"
        assertEquals(
            "cca0ea92a4e9fe43527093d6b49eb149",
            moe.ouom.neriplayer.platform.account.AccountPlaylistApi.kugouAndroidSignature(params, body)
        )
    }
}
