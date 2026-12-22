package moe.ouom.neriplayer.activity.auth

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
 * File: moe.ouom.neriplayer.activity.auth/PlatformQrLoginActivity
 * Created: 2026/12/19
 */

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.auth.KugouQrLoginClient
import moe.ouom.neriplayer.platform.auth.PlatformQrResult
import moe.ouom.neriplayer.platform.auth.PlatformQrSession
import moe.ouom.neriplayer.platform.auth.PlatformQrStatus
import moe.ouom.neriplayer.platform.auth.QishuiQrLoginClient
import moe.ouom.neriplayer.platform.auth.QqQrLoginClient
import moe.ouom.neriplayer.ui.theme.NeriTheme
import moe.ouom.neriplayer.util.platform.lockPortraitIfPhone
import org.json.JSONObject

/**
 * QQ 音乐 / 酷狗 / 汽水音乐的扫码登录页。
 * 通过 EXTRA_PLATFORM 传 "qq" / "kugou" / "qishui"；成功返回 RESULT_COOKIE（cookie JSON）。
 */
class PlatformQrLoginActivity : ComponentActivity() {

    companion object {
        const val EXTRA_PLATFORM = "qr_platform"
        const val RESULT_COOKIE = "qr_cookie"
        private const val LOG_TAG = "NERI-PlatformQrLogin"
    }

    private var returned = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockPortraitIfPhone()
        val platform = intent.getStringExtra(EXTRA_PLATFORM).orEmpty()
        val client: Any = when (platform) {
            "qq" -> QqQrLoginClient()
            "kugou" -> KugouQrLoginClient()
            "qishui" -> QishuiQrLoginClient()
            else -> {
                NPLogger.w(LOG_TAG, "unknown platform=$platform")
                finish()
                return
            }
        }

        setContent {
            NeriTheme(
                followSystemDark = true,
                forceDark = false,
                dynamicColor = false,
                seedColorHex = "6750A4"
            ) {
                QrLoginScreen(
                    platform = platform,
                    onCreateSession = { createSession(client) },
                    onPoll = { key -> poll(client, key) },
                    onSuccess = { cookies -> finishWithCookies(cookies) },
                    onCancel = { finish() }
                )
            }
        }
    }

    private fun createSession(client: Any): PlatformQrSession? = runCatching {
        when (client) {
            is QqQrLoginClient -> client.createSession(QqQrLoginClient.LoginType.QQ)
            is KugouQrLoginClient -> client.createSession()
            is QishuiQrLoginClient -> client.createSession()
            else -> null
        }
    }.onFailure { NPLogger.w(LOG_TAG, "createSession error: ${it.message}") }.getOrNull()

    private suspend fun poll(client: Any, key: String): PlatformQrResult = withContext(Dispatchers.IO) {
        runCatching {
            when (client) {
                is QqQrLoginClient -> client.check(key)
                is KugouQrLoginClient -> client.check(key)
                is QishuiQrLoginClient -> client.check(key)
                else -> PlatformQrResult(PlatformQrStatus.FAILED, "unsupported")
            }
        }.getOrElse { PlatformQrResult(PlatformQrStatus.FAILED, it.message.orEmpty()) }
    }

    private fun finishWithCookies(cookies: Map<String, String>) {
        if (returned) return
        returned = true
        NPLogger.d(LOG_TAG, "finishWithCookies: keys=${cookies.keys.joinToString()}")
        val json = JSONObject().apply { cookies.forEach { (k, v) -> put(k, v) } }.toString()
        setResult(RESULT_OK, Intent().putExtra(RESULT_COOKIE, json))
        finish()
    }
}

private const val POLL_INTERVAL_MS = 1_500L

@Composable
private fun QrLoginScreen(
    platform: String,
    onCreateSession: () -> PlatformQrSession?,
    onPoll: suspend (String) -> PlatformQrResult,
    onSuccess: (Map<String, String>) -> Unit,
    onCancel: () -> Unit
) {
    var session by remember { mutableStateOf<PlatformQrSession?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("正在生成二维码…") }
    var error by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableStateOf(0) }
    val platformName = when (platform) {
        "qq" -> "QQ 音乐"
        "qishui" -> "汽水音乐"
        else -> "酷狗音乐"
    }

    LaunchedEffect(retryTrigger) {
        error = null
        statusText = "正在生成二维码…"
        val result = withContext(Dispatchers.IO) { onCreateSession() }
        if (result == null) {
            error = "二维码生成失败，请检查网络后重试"
            statusText = ""
            return@LaunchedEffect
        }
        session = result
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val base64 = result.qrContent.substringAfter("base64,", result.qrContent)
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
        }
        statusText = "请用手机扫码授权"
    }

    LaunchedEffect(session?.key) {
        val current = session ?: return@LaunchedEffect
        while (isActive) {
            delay(POLL_INTERVAL_MS)
            if (System.currentTimeMillis() > current.expiresAtMs) {
                statusText = "二维码已过期，请刷新"
                error = "二维码已过期"
                break
            }
            val result = onPoll(current.key)
            when (result.status) {
                PlatformQrStatus.SUCCESS -> {
                    statusText = "登录成功"
                    onSuccess(result.cookies)
                    break
                }
                PlatformQrStatus.WAITING -> statusText = "请用手机扫码授权"
                PlatformQrStatus.SCANNED -> statusText = "已扫码，请在手机上确认"
                PlatformQrStatus.EXPIRED -> {
                    statusText = "二维码已过期，请刷新"
                    error = "二维码已过期"
                    break
                }
                PlatformQrStatus.FAILED -> statusText = result.message.ifBlank { "等待扫码…" }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
    ) {
        Text("$platformName 扫码登录", style = MaterialTheme.typography.headlineSmall)
        Box(
            modifier = Modifier
                .size(240.dp)
                .clip(RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            val qrBitmap = bitmap
            if (qrBitmap != null) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "登录二维码",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            } else if (error == null) {
                CircularProgressIndicator()
            }
        }
        Text(
            text = statusText,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        if (error != null) {
            Button(onClick = { retryTrigger++ }) { Text("刷新二维码") }
        }
        TextButton(onClick = onCancel) { Text("取消") }
    }
}
