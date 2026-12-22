package moe.ouom.neriplayer.platform.auth

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 3 of the License, or
 * (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this software. If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.platform.auth/PlatformCookieNormalizers
 * Created: 2026/12/19
 */

/**
 * 各平台 cookie 归一化：把不同登录来源（扫码 / 官网网页登录 / 手工粘贴）的
 * 不同键名对齐成统一的登录凭证键，避免「已经登录但状态判定未登录」。
 */
object PlatformCookieNormalizers {

    /** QQ 音乐：兼容 qm_keystore/musickey 等别名，统一补出 qqmusic_key 与 qm_keyst。 */
    fun qq(cookies: Map<String, String>): Map<String, String> {
        if (cookies.isEmpty()) return cookies
        val result = LinkedHashMap(cookies)
        val musicKey = firstValue(result, "qqmusic_key", "qm_keyst", "qm_keystore", "musickey", "music_key")
        if (musicKey.isNotBlank()) {
            putIfAbsent(result, "qqmusic_key", musicKey)
            putIfAbsent(result, "qm_keyst", musicKey)
        }
        val uin = firstValue(result, "musicid", "uin", "ptui_loginuin", "superuin", "p_uin")
        if (uin.isNotBlank()) putIfAbsent(result, "uin", normalizeUin(uin))
        return result
    }

    /**
     * 酷狗：扫码登录直接是 token + userid；
     * 官网网页登录的 token 常叫 `t`，账号信息可能只在复合字段 `KuGoo`（KugooID=...&...）里。
     */
    fun kugou(cookies: Map<String, String>): Map<String, String> {
        if (cookies.isEmpty()) return cookies
        val result = LinkedHashMap(cookies)
        val composite = getIgnoreCase(result, "KuGoo")
        if (composite.isNotBlank()) {
            // KuGoo=KugooID=123&KugooPwd=xxx&NickName=...&Pic=...
            composite.split('&', ';').forEach { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@forEach
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (value.isBlank()) return@forEach
                when {
                    key.equals("KugooID", true) || key.equals("userid", true) ->
                        putIfAbsent(result, "userid", value)
                    key.equals("t", true) || key.equals("token", true) ->
                        putIfAbsent(result, "token", value)
                    key.equals("vip_type", true) ->
                        putIfAbsent(result, "vip_type", value)
                    key.equals("vip_token", true) ->
                        putIfAbsent(result, "vip_token", value)
                }
            }
        }
        if (getIgnoreCase(result, "token").isBlank()) {
            val t = getIgnoreCase(result, "t")
            if (t.isNotBlank()) result["token"] = t
        }
        return result
    }

    /** 酷我：网页登录的主凭证是 userid，兼容旧的 uid / kuwo_id 字段。 */
    fun kuwo(cookies: Map<String, String>): Map<String, String> {
        if (cookies.isEmpty()) return cookies
        val result = LinkedHashMap(cookies)
        val userid = listOf("userid", "uid", "kuwo_id")
            .map { getIgnoreCase(result, it) }
            .firstOrNull { it.isNotBlank() && it != "0" }
            .orEmpty()
        if (userid.isNotBlank()) putIfAbsent(result, "userid", userid)
        return result
    }

    /**
     * 汽水音乐：扫码登录保存车机 OAuth 凭据（qishui_ticket 等），
     * 手工导入时兼容不带前缀的 ticket/guard_key/guard_cert/ts_sign/open_id 别名。
     */
    fun qishui(cookies: Map<String, String>): Map<String, String> {
        if (cookies.isEmpty()) return cookies
        val result = LinkedHashMap(cookies)
        val aliases = listOf(
            "ticket" to "qishui_ticket",
            "guard_key" to "qishui_guard_key",
            "guard_cert" to "qishui_guard_cert",
            "ts_sign" to "qishui_guard_ts_sign",
            "open_id" to "qishui_open_id",
            "access_code" to "qishui_access_code",
            "expires_at" to "qishui_expires_at"
        )
        for ((alias, target) in aliases) {
            if (getIgnoreCase(result, target).isBlank()) {
                val value = getIgnoreCase(result, alias)
                if (value.isNotBlank()) result[target] = value
            }
        }
        return result
    }

    private fun normalizeUin(raw: String): String {
        val value = raw.trim()
        if (value.length > 1 && (value[0] == 'o' || value[0] == 'O') && value.substring(1).all { it.isDigit() }) {
            return value.substring(1)
        }
        return value
    }

    private fun firstValue(cookies: Map<String, String>, vararg keys: String): String {
        for (key in keys) {
            val value = getIgnoreCase(cookies, key)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun getIgnoreCase(cookies: Map<String, String>, name: String): String =
        cookies.entries.firstOrNull { it.key.equals(name, true) }?.value.orEmpty().trim()

    private fun putIfAbsent(target: MutableMap<String, String>, key: String, value: String) {
        if (value.isBlank()) return
        val exists = target.entries.any { it.key.equals(key, true) && it.value.isNotBlank() }
        if (!exists) target[key] = value
    }
}
