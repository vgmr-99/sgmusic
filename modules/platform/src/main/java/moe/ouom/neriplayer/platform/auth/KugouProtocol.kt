package moe.ouom.neriplayer.platform.auth

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * 酷狗协议公共常量与纯算法：签名、设备身份、AES/RSA 封装、cookie 键。
 *
 * 关键点（社区实测）：
 * - token 与设备指纹绑定，出码前必须先通过 `r_register_dev` 拿到真实 dfid，
 *   否则扫码拿到的 token 在网关业务面会被 20017 / 20028 拒绝。
 * - 设备指纹 GUID → mid 是 39 位十进制大整数，必须用 BigInteger 转换（不能走 Double）。
 * - 三套签名盐不要混用：web 签名用于登录，android 签名用于网关/注册/资料。
 */
internal object KugouProtocol {
    const val WEB_SALT = "NVPh5oo715z5DIWAeQlhMDsWXXQV4hwt"
    const val ANDROID_SALT = "OIlwieks28dk2k092lksi2UIkp"

    const val APPID = 1005
    const val CLIENTVER = 20489
    const val SRCAPPID = 2919
    const val QR_APPID_CREATE = "1001"
    const val QR_APPID_CHECK = "1005"

    const val UA_ANDROID = "Android15-1070-11083-46-0-DiscoveryDRADProtocol-wifi"
    const val UA_WEB =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    const val GATEWAY_HOST = "https://gateway.kugou.com"

    // 设备身份持久化到登录 cookie 里的键
    const val KEY_GUID = "kg_guid"
    const val KEY_MID = "kg_mid"
    const val KEY_DFID = "kg_dfid"
    const val KEY_DEVICE_REGISTERED = "kg_device_registered"

    private const val RSA_PUBLIC_KEY_B64 =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HX" +
            "qTW6lQ7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5" +
            "GxoQGao1rmYWAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB"

    data class Device(
        val guid: String,
        val mid: String,
        val dfid: String
    )

    data class SealedBody(
        val seed: String,
        val cipherBase64: String
    )

    fun md5Hex(text: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }
    }

    /** web 签名：MD5(盐 + 按排序 key=value 串 + 盐)。 */
    fun webSignature(params: Map<String, String>): String {
        val joined = params.entries
            .sortedBy { it.key }
            .joinToString("") { "${it.key}=${it.value}" }
        return md5Hex(WEB_SALT + joined + WEB_SALT)
    }

    /** android 签名：MD5(盐 + 按键排序 key=value 串 + body 原文 + 盐)。 */
    fun androidSignature(params: Map<String, String>, body: String): String {
        val joined = params.entries
            .sortedBy { it.key }
            .joinToString("") { "${it.key}=${it.value}" }
        return md5Hex(ANDROID_SALT + joined + body + ANDROID_SALT)
    }

    /** signParamsKey：MD5(appid + android 盐 + clientver + clienttime)。 */
    fun signParamsKey(clienttime: String): String =
        md5Hex("$APPID$ANDROID_SALT$CLIENTVER$clienttime")

    /** GUID → 39 位十进制 mid。 */
    fun computeMid(guid: String): String =
        BigInteger(md5Hex(guid), 16).toString()

    fun createDeviceIdentity(random: SecureRandom = SecureRandom()): Device {
        val guid = UUID.randomUUID().toString()
        val seedBytes = ByteArray(12).also(random::nextBytes)
        val seedHex = seedBytes.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }
        val dfid = md5Hex(seedHex).uppercase(Locale.US).take(24)
        return Device(guid = guid, mid = computeMid(guid), dfid = dfid)
    }

    fun deviceFromCookies(cookies: Map<String, String>): Device? {
        val guid = cookieValue(cookies, KEY_GUID)
        val mid = cookieValue(cookies, KEY_MID).ifBlank {
            guid.takeIf { it.isNotBlank() }?.let(::computeMid).orEmpty()
        }
        if (mid.isBlank()) return null
        val dfid = cookieValue(cookies, KEY_DFID).ifBlank { cookieValue(cookies, "dfid") }.ifBlank { "-" }
        return Device(guid = guid, mid = mid, dfid = dfid)
    }

    fun isDeviceRegistered(cookies: Map<String, String>): Boolean =
        cookieValue(cookies, KEY_DEVICE_REGISTERED) == "1" &&
            cookieValue(cookies, KEY_DFID).isNotBlank() &&
            cookieValue(cookies, KEY_DFID) != "-"

    fun deviceToCookies(device: Device, registered: Boolean = false): Map<String, String> = buildMap {
        put(KEY_GUID, device.guid)
        put(KEY_MID, device.mid)
        put(KEY_DFID, device.dfid)
        if (registered) put(KEY_DEVICE_REGISTERED, "1")
    }

    fun cookieValue(cookies: Map<String, String>, key: String): String =
        cookies.entries.firstOrNull { it.key.equals(key, true) }?.value?.trim().orEmpty()

    fun gatewayDefaults(
        device: Device,
        token: String,
        userid: String,
        clientTime: String
    ): LinkedHashMap<String, String> = linkedMapOf(
        "dfid" to device.dfid,
        "mid" to device.mid,
        "uuid" to "-",
        "appid" to APPID.toString(),
        "clientver" to CLIENTVER.toString(),
        "clienttime" to clientTime
    ).apply {
        if (token.isNotBlank()) put("token", token)
        if (userid.isNotBlank() && userid != "0") put("userid", userid)
    }

    fun gatewayHeaders(device: Device, clientTime: String): Map<String, String> = linkedMapOf(
        "User-Agent" to UA_ANDROID,
        "dfid" to device.dfid,
        "mid" to device.mid,
        "clienttime" to clientTime,
        "kg-rc" to "1",
        "kg-thash" to "5d816a0",
        "kg-rec" to "1",
        "kg-rf" to "B9EDA08A64250DEFFBCADDEE00F8F25F"
    )

    fun registrationPayload(guid: String): SealedBody {
        val fields = JSONObject().apply {
            put("availableRamSize", 4983533568L)
            put("availableRomSize", 48114719L)
            put("availableSDSize", 48114717L)
            put("basebandVer", "")
            put("batteryLevel", 100)
            put("batteryStatus", 3)
            put("brand", "Redmi")
            put("buildSerial", "unknown")
            put("device", "marble")
            put("imei", guid)
            put("imsi", "")
            put("manufacturer", "Xiaomi")
            put("uuid", guid)
            listOf(
                "accelerometer", "accelerometerValue", "gravity", "gravityValue",
                "gyroscope", "gyroscopeValue", "light", "lightValue", "magnetic",
                "magneticValue", "orientation", "orientationValue", "pressure",
                "pressureValue", "step_counter", "step_counterValue", "temperature",
                "temperatureValue"
            ).forEach { key ->
                put(key, if (key.endsWith("Value")) "" else false)
            }
        }
        return aesSeal(fields)
    }

    fun aesSeal(obj: JSONObject, random: SecureRandom = SecureRandom()): SealedBody {
        val alphabet = "abcdefghijklmnopqrstuvwxyz0123456789"
        val bytes = ByteArray(6).also(random::nextBytes)
        val seed = buildString(6) {
            bytes.forEach { append(alphabet[(it.toInt() and 0xff) % alphabet.length]) }
        }
        val digest = md5Hex(seed)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(digest.substring(0, 16).toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(digest.substring(16, 32).toByteArray(Charsets.UTF_8))
        )
        val encrypted = cipher.doFinal(obj.toString().toByteArray(Charsets.UTF_8))
        return SealedBody(seed = seed, cipherBase64 = Base64.getEncoder().encodeToString(encrypted))
    }

    fun aesUnseal(seed: String, raw: ByteArray): String {
        val digest = md5Hex(seed)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(digest.substring(0, 16).toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(digest.substring(16, 32).toByteArray(Charsets.UTF_8))
        )
        return String(cipher.doFinal(raw), Charsets.UTF_8)
    }

    fun rsaWrap(payload: JSONObject): String {
        val keyBytes = Base64.getDecoder().decode(RSA_PUBLIC_KEY_B64)
        val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val encrypted = cipher.doFinal(payload.toString().toByteArray(Charsets.UTF_8))
        return encrypted.joinToString("") { "%02X".format(Locale.US, it.toInt() and 0xff) }
    }

    fun explainError(json: JSONObject?, httpStatus: Int): String {
        val code = json?.let { root ->
            when {
                root.has("error_code") -> root.optInt("error_code", 0)
                root.has("errcode") -> root.optInt("errcode", 0)
                else -> 0
            }
        } ?: 0
        val message = json?.optString("error").orEmpty().ifBlank { json?.optString("message").orEmpty() }
        return when {
            code == 20017 || code == 20018 ->
                "登录态与设备不匹配（$code），请退出登录后重新扫码"
            code == 20028 || message.contains("需要验证") ->
                "触发酷狗安全验证，请稍后重试；若持续出现请重新扫码登录"
            code == 1002 ->
                "操作过于频繁（风控限流），请稍后再试"
            else -> "${message.ifBlank { "error_code=$code" }}（HTTP $httpStatus）"
        }
    }

    fun errorCode(json: JSONObject?): Int {
        if (json == null) return -1
        return when {
            json.has("error_code") -> json.optInt("error_code", -1)
            json.has("errcode") -> json.optInt("errcode", -1)
            else -> -1
        }
    }
}
