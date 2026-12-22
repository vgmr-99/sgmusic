package moe.ouom.neriplayer.platform.auth

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 汽水音乐车机 OAuth 登录协议与凭据映射测试。 */
class QishuiProtocolTest {

    @Test
    fun `qishui cookie normalizer maps unprefixed aliases`() {
        val normalized = PlatformCookieNormalizers.qishui(
            mapOf(
                "ticket" to "T1",
                "guard_key" to "GK",
                "guard_cert" to "GC",
                "ts_sign" to "TS",
                "open_id" to "OPEN",
                "access_code" to "AC",
                "expires_at" to "123456"
            )
        )
        assertEquals("T1", normalized["qishui_ticket"])
        assertEquals("GK", normalized["qishui_guard_key"])
        assertEquals("GC", normalized["qishui_guard_cert"])
        assertEquals("TS", normalized["qishui_guard_ts_sign"])
        assertEquals("OPEN", normalized["qishui_open_id"])
        assertEquals("AC", normalized["qishui_access_code"])
        assertEquals("123456", normalized["qishui_expires_at"])
    }

    @Test
    fun `qishui cookie normalizer keeps explicit prefixed values`() {
        val normalized = PlatformCookieNormalizers.qishui(
            mapOf("ticket" to "OLD", "qishui_ticket" to "NEW")
        )
        assertEquals("NEW", normalized["qishui_ticket"])
    }

    @Test
    fun `qr params carry car client identity and customize params`() {
        val params = QishuiCarProtocol.qrParams().toMap()
        assertEquals("1128", params["aid"])
        assertEquals(QishuiCarProtocol.CLIENT_KEY, params["client_key"])
        assertEquals("android", params["device_platform"])
        assertEquals("native", params["jump_type"])
        assertEquals(32, params["app_identity"]!!.length)
        val customize = JSONObject(params["customize_params"]!!)
        assertEquals("pc_auth", customize.getString("source"))
        assertEquals("true", customize.getString("not_skip_confirm"))
    }

    @Test
    fun `platform params repeat device id in all device fields`() {
        val deviceId = "1234567890123456789"
        val params = QishuiCarProtocol.platformParams(deviceId).toMap()
        assertEquals("765213", params["aid"])
        assertEquals(deviceId, params["device_id"])
        assertEquals(deviceId, params["did"])
        assertEquals(deviceId, params["iid"])
        assertEquals("qishui-$deviceId", params["vehicle_id"])
        assertTrue(params["_timestamp"]!!.toLong() > 0L)
        assertTrue(params["_nonce"]!!.toLong() >= 0L)
    }

    @Test
    fun `generated device id is 19 digits without leading zero`() {
        val deviceId = QishuiCarProtocol.newDeviceId()
        assertTrue(deviceId, deviceId.matches(Regex("^[1-9]\\d{18}$")))
    }

    @Test
    fun `credential round trip through cookies preserves fields`() {
        val credential = QishuiCarProtocol.Credential(
            ticket = "TICKET",
            guardKeyB64 = "GUARD_KEY",
            guardCertB64 = "GUARD_CERT",
            guardTsSign = "TS_SIGN",
            openId = "OPEN_ID",
            accessCode = "ACCESS_CODE",
            expiresAt = 1_900_000_000_000L,
            deviceId = "1234567890123456789"
        )
        val cookies = QishuiCarProtocol.credentialToCookies(
            credential = credential,
            nickname = "昵称",
            avatarUrl = "https://example.com/a.jpg",
            uid = "UID"
        )
        val restored = QishuiCarProtocol.credentialFromCookies(cookies)
        assertNotNull(restored)
        assertEquals("TICKET", restored!!.ticket)
        assertEquals("GUARD_KEY", restored.guardKeyB64)
        assertEquals("GUARD_CERT", restored.guardCertB64)
        assertEquals("TS_SIGN", restored.guardTsSign)
        assertEquals("OPEN_ID", restored.openId)
        assertEquals(1_900_000_000_000L, restored.expiresAt)
        assertEquals("1234567890123456789", restored.deviceId)
        assertTrue(restored.usable)
        assertEquals("UID", QishuiCarProtocol.accountUserId(cookies))
        assertEquals("OPEN_ID", QishuiCarProtocol.accountUserId(mapOf("qishui_open_id" to "OPEN_ID")))
    }

    @Test
    fun `credential requires ticket guard fields and open id`() {
        assertTrue(QishuiCarProtocol.credentialFromCookies(mapOf("qishui_ticket" to "T")) == null)
        val complete = mapOf(
            "qishui_ticket" to "T",
            "qishui_guard_key" to "GK",
            "qishui_guard_cert" to "GC",
            "qishui_guard_ts_sign" to "TS",
            "qishui_open_id" to "OPEN"
        )
        assertNotNull(QishuiCarProtocol.credentialFromCookies(complete))
        assertTrue(QishuiCarProtocol.credentialFromCookies(complete - "qishui_open_id") == null)
    }

    @Test
    fun `device id resolution is stable for same open id`() {
        val first = QishuiCarProtocol.resolveDeviceId(emptyMap(), "open-id-sample")
        val second = QishuiCarProtocol.resolveDeviceId(emptyMap(), "open-id-sample")
        assertEquals(first, second)
        assertTrue(first.matches(Regex("^[1-9]\\d{18}$")))
        val stored = QishuiCarProtocol.resolveDeviceId(
            mapOf("qishui_device_id" to "9876543210987654321"),
            "open-id-sample"
        )
        assertEquals("9876543210987654321", stored)
    }

    @Test
    fun `create guard emits pem csr and usable private key`() {
        val guard = QishuiCarProtocol.createGuard()
        val pem = String(Base64.getDecoder().decode(guard.csrB64), Charsets.UTF_8)
        assertTrue(pem.startsWith("-----BEGIN CERTIFICATE REQUEST-----\n"))
        assertTrue(pem.trim().endsWith("-----END CERTIFICATE REQUEST-----"))
        val body = pem.lines()
            .filterNot { it.startsWith("-----") }
            .joinToString("")
        val der = Base64.getDecoder().decode(body)
        assertEquals(0x30.toByte(), der[0])
        assertTrue(Base64.getDecoder().decode(guard.privateKeyB64).isNotEmpty())
    }

    @Test
    fun `guard headers sign request with ticket and path`() {
        val guard = QishuiCarProtocol.createGuard()
        val credential = QishuiCarProtocol.Credential(
            ticket = "TICKET",
            guardKeyB64 = guard.privateKeyB64,
            guardCertB64 = "CERT",
            guardTsSign = "TS",
            openId = "OPEN",
            accessCode = "",
            expiresAt = 0L,
            deviceId = "1234567890123456789"
        )
        val headers = QishuiCarProtocol.guardHeaders(credential, "/me/info/")
        assertEquals("TICKET", headers["access-token"])
        assertEquals("1", headers["bd-ticket-guard-version"])
        assertEquals("CERT", headers["bd-ticket-guard-client-cert"])
        val data = QishuiCarProtocol.decodeBase64Json(headers["bd-ticket-guard-client-data"]!!)
        assertNotNull(data)
        assertEquals("TS", data!!.getString("ts_sign"))
        assertEquals("ticket,path,timestamp", data.getString("req_content"))
        assertTrue(data.getString("req_sign").isNotBlank())
        assertTrue(data.getLong("timestamp") > 0L)
    }

    @Test
    fun `base64 json and cert normalization helpers handle raw values`() {
        val encoded = Base64.getEncoder()
            .encodeToString("""{"ticket":"T","ts_sign":"S"}""".toByteArray())
        assertEquals("T", QishuiCarProtocol.decodeBase64Json(encoded)!!.getString("ticket"))
        assertTrue(QishuiCarProtocol.decodeBase64Json("not-base64!!") == null)
        assertEquals("CERT", QishuiCarProtocol.normalizeCertBase64(" CERT "))
        val pemCert = "-----BEGIN CERTIFICATE-----\nAAA\n-----END CERTIFICATE-----"
        val normalized = QishuiCarProtocol.normalizeCertBase64(pemCert)
        assertFalse(normalized.contains("BEGIN CERTIFICATE"))
        assertEquals(pemCert, String(Base64.getDecoder().decode(normalized)))
    }

    @Test
    fun `expires time accepts seconds millis and relative durations`() {
        assertEquals(1_700_000_000_000L, QishuiCarProtocol.parseExpiresAt(1_700_000_000L))
        assertEquals(1_700_000_000_000L, QishuiCarProtocol.parseExpiresAt(1_700_000_000_000L))
        val relative = QishuiCarProtocol.parseExpiresAt(3600L)
        val now = System.currentTimeMillis()
        assertTrue(relative in (now + 3_500_000L)..(now + 3_700_000L))
        val fallback = QishuiCarProtocol.parseExpiresAt(null)
        assertTrue(fallback in (now + 6 * 3_600_000L - 60_000L)..(now + 6 * 3_600_000L + 60_000L))
    }
}
