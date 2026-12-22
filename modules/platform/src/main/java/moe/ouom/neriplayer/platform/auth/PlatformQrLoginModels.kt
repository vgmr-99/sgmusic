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
 * File: moe.ouom.neriplayer.platform.auth/PlatformQrLoginModels
 * Created: 2026/12/19
 */

/** 扫码登录会话：qrContent 是可直接编码成二维码的文本/链接。 */
data class PlatformQrSession(
    val key: String,
    val qrContent: String,
    val expiresAtMs: Long
)

/** 扫码轮询结果。status 用统一的枚举，cookies 仅在 Success 时非空。 */
data class PlatformQrResult(
    val status: PlatformQrStatus,
    val message: String = "",
    val cookies: Map<String, String> = emptyMap()
)

enum class PlatformQrStatus {
    WAITING,    // 等待扫码
    SCANNED,    // 已扫码待确认
    SUCCESS,    // 授权成功
    EXPIRED,    // 二维码过期
    FAILED      // 其它失败
}
