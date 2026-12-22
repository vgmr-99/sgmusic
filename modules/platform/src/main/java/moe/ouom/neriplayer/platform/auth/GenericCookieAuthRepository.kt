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
 * File: moe.ouom.neriplayer.platform.auth/GenericCookieAuthRepository
 * Created: 2026/12/14
 */

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.data.model.auth.SavedCookieAuthHealth
import moe.ouom.neriplayer.data.model.auth.SavedCookieAuthState
import org.json.JSONObject

/**
 * 通用账号登录 cookie 仓库，供 QQ 音乐 / 酷狗 / 酷我这类"网页登录后存 cookie"
 * 的平台复用：加密存储 + 状态流 + 简单健康评估（按关键登录 cookie 是否齐全）。
 *
 * 每个平台用自己的 prefName 隔离存储，loginCookieKeys 里任意一个命中即视为已登录
 * （网页登录与客户端登录的 cookie 键不同，用"任一命中"兼容两种来源）。
 */
class GenericCookieAuthRepository(
    context: Context,
    private val prefName: String,
    private val loginCookieKeys: List<String>,
    private val logTag: String,
    private val normalizer: (Map<String, String>) -> Map<String, String> = { it }
) {
    data class Bundle(
        val cookies: Map<String, String> = emptyMap(),
        val savedAt: Long = 0L
    ) {
        fun toJson(): String = JSONObject()
            .put("savedAt", savedAt)
            .put(
                "cookies",
                JSONObject().apply { cookies.forEach { (k, v) -> put(k, v) } }
            )
            .toString()

        companion object {
            fun fromJson(raw: String?): Bundle {
                if (raw.isNullOrBlank()) return Bundle()
                return runCatching {
                    val obj = JSONObject(raw)
                    val cookies = obj.optJSONObject("cookies") ?: JSONObject()
                    Bundle(
                        cookies = buildMap {
                            for (key in cookies.keys()) {
                                put(key, cookies.optString(key))
                            }
                        },
                        savedAt = obj.optLong("savedAt", 0L)
                    )
                }.getOrDefault(Bundle())
            }
        }
    }

    private var encryptedPrefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            prefName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (error: Exception) {
        NPLogger.w(logTag, "Encrypted prefs unavailable (${error.message}); falling back to plain prefs")
        context.getSharedPreferences("$prefName.compat", Context.MODE_PRIVATE)
    }

    private val writeLock = Any()
    private val _bundleFlow = MutableStateFlow(loadBundle())
    val bundleFlow: StateFlow<Bundle> get() = _bundleFlow.asStateFlow()


    val hasSavedCookies: Boolean
        get() = hasRequiredLoginCookies(_bundleFlow.value.cookies)

    /** 判定一组 cookie 是否满足登录要求（供 UI 直接用 flow 里的 bundle 计算）。 */
    fun hasRequiredCookies(cookies: Map<String, String>): Boolean =
        hasRequiredLoginCookies(cookies)

    val savedAt: Long
        get() = _bundleFlow.value.savedAt

    val requiresCompatibilityStorageWarning: Boolean
        get() = encryptedPrefs.javaClass.simpleName.contains("Compat") ||
            encryptedPrefs.javaClass.simpleName.contains("SharedPreferencesImpl")

    val isAuthStoragePersistent: Boolean
        get() = !requiresCompatibilityStorageWarning

    private fun loadBundle(): Bundle {
        val bundle = Bundle.fromJson(encryptedPrefs.getString(KEY_BUNDLE, null))
        // 历史版本可能存了旧键名（如酷狗 t / 酷我 uid），加载时归一化一次即可恢复登录态
        val normalized = normalizer(bundle.cookies)
        return if (normalized == bundle.cookies) bundle else bundle.copy(cookies = normalized)
    }

    private fun hasRequiredLoginCookies(cookies: Map<String, String>): Boolean {
        val normalized = normalizer(cookies)
        return loginCookieKeys.any { key ->
            normalized.entries.any { (name, value) ->
                name.equals(key, ignoreCase = true) && value.isNotBlank() && value != "0"
            }
        }
    }

    fun getCookiesOnce(): Map<String, String> = _bundleFlow.value.cookies

    fun getBundleOnce(): Bundle = _bundleFlow.value

    fun getAuthHealth(): SavedCookieAuthHealth {
        val bundle = _bundleFlow.value
        val valid = hasRequiredLoginCookies(bundle.cookies)
        val presentKeys = loginCookieKeys.filter { key ->
            bundle.cookies.keys.any { it.equals(key, ignoreCase = true) }
        }
        return SavedCookieAuthHealth(
            state = when {
                !valid -> SavedCookieAuthState.Missing
                else -> SavedCookieAuthState.Valid
            },
            savedAt = bundle.savedAt,
            checkedAt = bundle.savedAt,
            ageMs = if (bundle.savedAt > 0) System.currentTimeMillis() - bundle.savedAt else Long.MAX_VALUE,
            loginCookieKeys = presentKeys
        )
    }

    fun mergeCookies(newCookies: Map<String, String>, savedAt: Long = System.currentTimeMillis()) =
        synchronized(writeLock) {
            val merged = _bundleFlow.value.cookies + newCookies
            saveCookies(merged, savedAt)
        }

    fun saveCookies(cookies: Map<String, String>, savedAt: Long = System.currentTimeMillis()) =
        synchronized(writeLock) {
            val normalized = normalizer(cookies)
            val bundle = Bundle(cookies = normalized, savedAt = savedAt)
            encryptedPrefs.edit().putString(KEY_BUNDLE, bundle.toJson()).apply()
            _bundleFlow.value = bundle
            NPLogger.d(logTag, "Saved cookies: keys=${normalized.keys.joinToString()}")
        }

    fun clear() = synchronized(writeLock) {
        encryptedPrefs.edit().remove(KEY_BUNDLE).apply()
        _bundleFlow.value = Bundle()
        NPLogger.d(logTag, "Cleared cookies")
    }

    private companion object {
        const val KEY_BUNDLE = "auth_bundle"
    }
}
