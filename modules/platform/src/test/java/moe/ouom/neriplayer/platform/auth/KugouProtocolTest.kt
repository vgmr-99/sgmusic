package moe.ouom.neriplayer.platform.auth

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 酷狗协议纯算法测试：设备身份、签名、cookie 映射与 AES 封装。 */
class KugouProtocolTest {

    @Test
    fun `computeMid converts md5 hex to decimal without precision loss`() {
        val guid = "11111111-2222-3333-4444-555555555555"
        assertEquals(
            "263532016860764485652245578172622776215",
            KugouProtocol.computeMid(guid)
        )
    }

    @Test
    fun `device identity derives mid from guid`() {
        val device = KugouProtocol.createDeviceIdentity()
        val expectedMid = KugouProtocol.computeMid(device.guid)
        assertEquals(expectedMid, device.mid)
        assertTrue(device.mid.all { it.isDigit() })
        // MD5 是 128 位整数，十进制至多 39 位；高位较小时可短于 38 位
        // （约 2.9%），BigInteger.toString() 不补零且首位非零。
        assertTrue(device.mid.length in 1..39)
        assertFalse(device.mid.startsWith("0"))
        assertEquals(24, device.dfid.length)
        assertTrue(device.dfid.matches(Regex("[0-9A-F]{24}")))
    }

    @Test
    fun `web signature matches reference vector`() {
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
        assertEquals("27de48f75b8a2e13d4209ccc6a0b6cdb", KugouProtocol.webSignature(params))
        assertEquals(KugouProtocol.webSignature(params), KugouQrLoginClient.webSignature(params))
    }

    @Test
    fun `android signature matches reference vector`() {
        val params = linkedMapOf(
            "dfid" to "-", "mid" to "undefined", "uuid" to "-",
            "appid" to "1005", "clientver" to "20489", "clienttime" to "1766123456",
            "plat" to "1", "userid" to "123", "token" to "abc"
        )
        val body = """{"userid":123,"token":"abc","total_ver":979,"type":2,"page":1,"pagesize":30}"""
        assertEquals(
            "cca0ea92a4e9fe43527093d6b49eb149",
            KugouProtocol.androidSignature(params, body)
        )
    }

    @Test
    fun `device cookies round trip and registration marker`() {
        val device = KugouProtocol.Device(guid = "g", mid = "123456789012345678901234567890123456789", dfid = "ABCDEF0123456789ABCDEF01")
        val cookies = KugouProtocol.deviceToCookies(device, registered = true)
        val restored = KugouProtocol.deviceFromCookies(cookies)
        assertEquals(device, restored)
        assertTrue(KugouProtocol.isDeviceRegistered(cookies))
        assertFalse(KugouProtocol.isDeviceRegistered(KugouProtocol.deviceToCookies(device, registered = false)))
    }

    @Test
    fun `registration payload aes seal can be unsealed`() {
        val device = KugouProtocol.createDeviceIdentity()
        val sealed = KugouProtocol.registrationPayload(device.guid)
        val raw = Base64.getDecoder().decode(sealed.cipherBase64)
        val plain = KugouProtocol.aesUnseal(sealed.seed, raw)
        val json = JSONObject(plain)
        assertEquals(device.guid, json.getString("imei"))
        assertEquals(device.guid, json.getString("uuid"))
        assertEquals("Xiaomi", json.getString("manufacturer"))
    }

    @Test
    fun `rsa wrap produces uppercase hex payload`() {
        val wrapped = KugouProtocol.rsaWrap(JSONObject().put("aes", "abcdef").put("uid", "1"))
        assertNotNull(wrapped)
        assertTrue(wrapped.isNotEmpty())
        assertTrue(wrapped.matches(Regex("[0-9A-F]+")))
    }

    @Test
    fun `error hints distinguish device mismatch and risk control`() {
        val mismatch = JSONObject().put("status", 0).put("error_code", 20017)
        assertTrue(KugouProtocol.explainError(mismatch, 200).contains("设备不匹配"))
        val risk = JSONObject().put("status", 0).put("error_code", 20028)
        assertTrue(KugouProtocol.explainError(risk, 200).contains("安全验证"))
        val limited = JSONObject().put("status", 0).put("error_code", 1002)
        assertTrue(KugouProtocol.explainError(limited, 200).contains("过于频繁"))
    }
}
