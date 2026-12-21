package moe.ouom.neriplayer.platform.auth

/*
 * Timbre - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 Timbre developers
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * File: moe.ouom.neriplayer.platform.auth/QishuiCarProtocol
 * Created: 2026/12/21
 */

import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Locale
import org.json.JSONObject

/**
 * 汽水音乐登录/账号协议（抖音开放平台车机 OAuth 通道）。
 *
 * 旧的 `api.qishui.com/passport/web/get_qrcode` 二维码内容指向已 404 的
 * `bff-pc.qishui.com/ucenter_web/app/sdk-next`，扫码无法完成授权；因此这里使用
 * 车机开放平台通道：
 *   get_qrcode → check_qrcode(confirmed, auth_code) → access/code/get(access_code)
 *   → get_access_ticket(ticket + guard 证书) → 带 guard 签名访问账号接口。
 * 登录凭证不是 sessionid cookie，而是一组 ticket/guard 字段，统一放进
 * [GenericCookieAuthRepository] 的 map 里加密保存。
 */
internal object QishuiCarProtocol {
    const val PREFIX = "/api/luna/v1/platform"
    const val OPEN_DOUYIN_HOST = "https://open.douyin.com"
    const val OPEN_QISHUI_HOST = "https://open.qishui.com"
    const val OPEN_CLIENT_HOST = "https://open-client.douyin.com"
    const val OPEN_SDK_UA = "LunaOpenSDK/1.0.10"
    const val CLIENT_KEY = "aw4bbxfujo741d09"
    private const val CAR_SIGNATURE = "cf9024ea72d9c71813238b13ea107a3d"

    // 凭据在 cookie map 中的字段名（同时兼容手工导入）
    const val KEY_TICKET = "qishui_ticket"
    const val KEY_GUARD_KEY = "qishui_guard_key"
    const val KEY_GUARD_CERT = "qishui_guard_cert"
    const val KEY_GUARD_TS_SIGN = "qishui_guard_ts_sign"
    const val KEY_OPEN_ID = "qishui_open_id"
    const val KEY_ACCESS_CODE = "qishui_access_code"
    const val KEY_EXPIRES_AT = "qishui_expires_at"
    const val KEY_DEVICE_ID = "qishui_device_id"
    const val KEY_NICKNAME = "qishui_nickname"
    const val KEY_AVATAR = "qishui_avatar"
    const val KEY_UID = "qishui_uid"

    data class Guard(
        val privateKeyB64: String,
        val csrB64: String
    )

    data class Credential(
        val ticket: String,
        val guardKeyB64: String,
        val guardCertB64: String,
        val guardTsSign: String,
        val openId: String,
        val accessCode: String,
        val expiresAt: Long,
        val deviceId: String
    ) {
        val usable: Boolean
            get() = ticket.isNotBlank() && guardKeyB64.isNotBlank() &&
                guardCertB64.isNotBlank() && guardTsSign.isNotBlank() && openId.isNotBlank()
    }

    fun credentialFromCookies(cookies: Map<String, String>): Credential? {
        val ticket = value(cookies, KEY_TICKET)
        val guardKey = value(cookies, KEY_GUARD_KEY)
        val guardCert = value(cookies, KEY_GUARD_CERT)
        val tsSign = value(cookies, KEY_GUARD_TS_SIGN)
        val openId = value(cookies, KEY_OPEN_ID)
        if (ticket.isBlank() || guardKey.isBlank() || guardCert.isBlank() ||
            tsSign.isBlank() || openId.isBlank()
        ) {
            return null
        }
        return Credential(
            ticket = ticket,
            guardKeyB64 = guardKey,
            guardCertB64 = guardCert,
            guardTsSign = tsSign,
            openId = openId,
            accessCode = value(cookies, KEY_ACCESS_CODE),
            expiresAt = value(cookies, KEY_EXPIRES_AT).toLongOrNull() ?: 0L,
            deviceId = resolveDeviceId(cookies, openId)
        )
    }

    fun credentialToCookies(
        credential: Credential,
        nickname: String = "",
        avatarUrl: String = "",
        uid: String = ""
    ): Map<String, String> = buildMap {
        put(KEY_TICKET, credential.ticket)
        put(KEY_GUARD_KEY, credential.guardKeyB64)
        put(KEY_GUARD_CERT, credential.guardCertB64)
        put(KEY_GUARD_TS_SIGN, credential.guardTsSign)
        put(KEY_OPEN_ID, credential.openId)
        put(KEY_ACCESS_CODE, credential.accessCode)
        put(KEY_EXPIRES_AT, credential.expiresAt.toString())
        put(KEY_DEVICE_ID, credential.deviceId)
        if (nickname.isNotBlank()) put(KEY_NICKNAME, nickname)
        if (avatarUrl.isNotBlank()) put(KEY_AVATAR, avatarUrl)
        if (uid.isNotBlank()) put(KEY_UID, uid)
    }

    /** 当前账号在业务接口里用的 user_id（优先资料 id，退回 open_id）。 */
    fun accountUserId(cookies: Map<String, String>): String {
        val uid = value(cookies, KEY_UID)
        if (uid.isNotBlank()) return uid
        return value(cookies, KEY_OPEN_ID)
    }

    fun resolveDeviceId(cookies: Map<String, String>, openId: String): String {
        val existing = value(cookies, KEY_DEVICE_ID)
        if (existing.matches(Regex("^\\d{19}$"))) return existing
        return deterministicDeviceId(openId)
    }

    fun newDeviceId(): String {
        val random = java.security.SecureRandom()
        val first = 1 + random.nextInt(9)
        return buildString {
            append(first)
            repeat(18) { append(random.nextInt(10)) }
        }
    }

    private fun deterministicDeviceId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        val builder = StringBuilder("1")
        for (byte in digest) {
            builder.append(((byte.toInt() and 0xFF) % 10))
            if (builder.length >= 19) break
        }
        while (builder.length < 19) builder.append('0')
        return builder.toString()
    }

    private fun value(cookies: Map<String, String>, key: String): String =
        cookies.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.trim().orEmpty()

    /** 出码/查码固定参数（车机客户端标识）。 */
    fun qrParams(): List<Pair<String, String>> = listOf(
        "aid" to "1128",
        "client_key" to CLIENT_KEY,
        "scope" to "user_info,luna.openapi.platform.interaction,luna.openapi.platform.me_tab,luna.commerce.openapi_platform.vip_info",
        "state" to "",
        "next" to "",
        "jump_type" to "native",
        "optional_scope_check" to "",
        "optional_scope_uncheck" to "",
        "customize_params" to """{"source":"pc_auth","not_skip_confirm":"true"}""",
        "source_from" to "native",
        "device_platform" to "android",
        "app_identity" to md5Hex("com.luna.music.car"),
        "signature" to CAR_SIGNATURE
    )

    /** 业务接口与换票接口共用参数。deviceId 为 19 位数字。 */
    fun platformParams(deviceId: String): List<Pair<String, String>> = listOf(
        "aid" to "765213",
        "app_id" to "765213",
        "app_name" to "byte_autoservice_lite",
        "version_code" to "100010",
        "version_name" to "1.0.10",
        "channel" to "bydSong",
        "sdk_aid" to "753999",
        "caller_name" to "luna_open_sdk",
        "sdk_version_code" to "100000100",
        "sdk_version_name" to "0.0.1",
        "sdk_channel" to "Test",
        "vehicle_type" to "BYD",
        "device_brand" to "BYD",
        "device_type" to "BYD",
        "device_platform" to "android",
        "resolution" to "1920x1080",
        "os_version" to "13",
        "ac" to "wifi",
        "device_id" to deviceId,
        "did" to deviceId,
        "iid" to deviceId,
        "vehicle_id" to "qishui-$deviceId",
        "_timestamp" to (System.currentTimeMillis() / 1000L).toString(),
        "_nonce" to ((System.nanoTime() ushr 8) and 0xFFFF).toString()
    )

    /** 生成一次性 P-256 密钥对与 PKCS#10 CSR（Subject=CN=bd-ticket-guard）。 */
    fun createGuard(): Guard {
        val generator = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }
        val keyPair = generator.generateKeyPair()
        val privateB64 = Base64.getEncoder().encodeToString(keyPair.private.encoded)
        val csrDer = buildCsr(keyPair)
        val csrB64Der = Base64.getEncoder().encodeToString(csrDer)
        val pem = buildString {
            append("-----BEGIN CERTIFICATE REQUEST-----\n")
            append(csrB64Der.chunked(64).joinToString("\n"))
            append("\n-----END CERTIFICATE REQUEST-----\n")
        }
        val csrPemB64 = Base64.getEncoder().encodeToString(pem.toByteArray(Charsets.UTF_8))
        return Guard(privateKeyB64 = privateB64, csrB64 = csrPemB64)
    }

    /** 业务请求签名头：req_sign 覆盖 `ticket=..&path=..&timestamp=..`。 */
    fun guardHeaders(credential: Credential, path: String): Map<String, String> {
        val timestamp = System.currentTimeMillis() / 1000L
        val content = "ticket=${credential.ticket}&path=$PREFIX$path&timestamp=$timestamp"
        val key = KeyFactory.getInstance("EC").generatePrivate(
            PKCS8EncodedKeySpec(Base64.getDecoder().decode(credential.guardKeyB64))
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(content.toByteArray(Charsets.UTF_8))
            sign()
        }
        val data = JSONObject()
            .put("ts_sign", credential.guardTsSign)
            .put("req_content", "ticket,path,timestamp")
            .put("req_sign", Base64.getEncoder().encodeToString(signature))
            .put("timestamp", timestamp)
        return mapOf(
            "access-token" to credential.ticket,
            "bd-ticket-guard-version" to "1",
            "bd-ticket-guard-client-cert" to credential.guardCertB64,
            "bd-ticket-guard-client-data" to Base64.getEncoder()
                .encodeToString(data.toString().toByteArray(Charsets.UTF_8))
        )
    }

    fun parseExpiresAt(raw: Any?): Long {
        val value = (raw as? Number)?.toLong() ?: (raw as? String)?.toLongOrNull() ?: 0L
        return when {
            value > 1_000_000_000_000L -> value
            value > 1_000_000_000L -> value * 1000L
            value > 0 -> System.currentTimeMillis() + value * 1000L
            else -> System.currentTimeMillis() + 6 * 3_600_000L
        }
    }

    fun normalizeCertBase64(raw: String): String {
        val text = raw.trim()
        return if (text.contains("-----BEGIN")) {
            Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        } else {
            text
        }
    }

    fun decodeBase64Json(raw: String): JSONObject? = runCatching {
        val decoded = Base64.getDecoder().decode(raw.trim())
        JSONObject(String(decoded, Charsets.UTF_8))
    }.getOrNull()

    private fun md5Hex(text: String): String = MessageDigest.getInstance("MD5")
        .digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }

    private fun buildCsr(keyPair: java.security.KeyPair): ByteArray {
        fun der(tag: Int, vararg values: ByteArray): ByteArray {
            val value = if (values.isEmpty()) ByteArray(0) else values.reduce { a, b -> a + b }
            val length = when {
                value.size < 128 -> byteArrayOf(value.size.toByte())
                value.size < 256 -> byteArrayOf(0x81.toByte(), value.size.toByte())
                else -> byteArrayOf(0x82.toByte(), (value.size shr 8).toByte(), (value.size and 0xFF).toByte())
            }
            return byteArrayOf(tag.toByte()) + length + value
        }
        fun rdn(oidId: Int, value: String): ByteArray = der(
            0x31,
            der(0x30, der(0x06, byteArrayOf(0x55, 0x04, oidId.toByte())), der(0x0C, value.toByteArray()))
        )
        val subject = der(0x30, rdn(3, "bd-ticket-guard"), rdn(11, ""), rdn(10, ""))
        val info = der(
            0x30,
            der(0x02, byteArrayOf(0)),
            subject,
            keyPair.public.encoded,
            der(0xA0)
        )
        // 1.2.840.10045.4.3.2 = ecdsa-with-SHA256
        val algorithm = der(
            0x30,
            der(0x06, byteArrayOf(0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x04, 0x03, 0x02))
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(keyPair.private)
            update(info)
            sign()
        }
        return der(0x30, info, algorithm, der(0x03, byteArrayOf(0) + signature))
    }
}
