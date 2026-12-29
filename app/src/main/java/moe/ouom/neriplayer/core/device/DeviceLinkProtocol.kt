package moe.ouom.neriplayer.core.device

import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 设备关联 MVP 协议（纯逻辑，可单测）。
 *
 * 局域网内两台手机：一台开启「可被遥控」后 UDP 广播发现包并监听 TCP；
 * 另一台发现后输入对方屏幕上的 6 位配对码，配对成功拿到随机令牌，
 * 之后凭令牌连接遥控播放并同步一小部分设置。令牌只存本机，
 * 配对码 5 分钟过期且最多试 5 次，错误即计数、超限作废。
 *
 * 线格式为一行一条、竖线分隔、字段 URL 编码，避免引入 JSON 依赖
 * 到纯逻辑层。所有解析都对未知/畸形输入返回 null，不抛异常。
 */
object DeviceLinkProtocol {
    const val DISCOVERY_PORT = 47_231
    const val DISCOVERY_MAGIC = "SGMUSIC-DEVICE-V1"
    const val PAIRING_CODE_LENGTH = 6
    const val PAIRING_CODE_TTL_MS = 5 * 60 * 1000L
    const val PAIRING_MAX_ATTEMPTS = 5
    const val TOKEN_BYTES = 24

    /** 允许同步的设置子集：只放无副作用的播放偏好开关 */
    val SYNCABLE_SETTING_KEYS = setOf(
        "playback_fade_in",
        "playback_crossfade_next",
        "playback_silence_skip"
    )

    enum class Command {
        PLAY, PAUSE, TOGGLE, NEXT, PREVIOUS, VOLUME_UP, VOLUME_DOWN
    }

    data class Discovery(
        val deviceName: String,
        val tcpPort: Int
    )

    data class PlaybackState(
        val isPlaying: Boolean,
        val title: String,
        val artist: String,
        val positionMs: Long,
        val durationMs: Long,
        val volumePercent: Int
    )

    sealed interface Message {
        data class PairRequest(val code: String, val deviceName: String) : Message
        data class PairAccepted(val token: String, val deviceName: String) : Message
        data class Auth(val token: String, val deviceName: String) : Message
        data class RemoteCommand(val command: Command) : Message
        data class VolumeSet(val percent: Int) : Message
        data class State(val state: PlaybackState) : Message
        data class SettingsSync(val values: Map<String, Boolean>) : Message
        data class Error(val reason: String) : Message
        data object Ok : Message
    }

    fun encodeDiscovery(deviceName: String, tcpPort: Int): String =
        listOf(DISCOVERY_MAGIC, enc(deviceName), tcpPort.toString()).joinToString("|")

    fun decodeDiscovery(raw: String): Discovery? {
        val parts = raw.trim().split("|")
        if (parts.size != 3 || parts[0] != DISCOVERY_MAGIC) return null
        val port = parts[2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        return Discovery(dec(parts[1]), port)
    }

    fun encode(message: Message): String = when (message) {
        is Message.PairRequest ->
            listOf("PAIR", enc(message.code), enc(message.deviceName)).joinToString("|")
        is Message.PairAccepted ->
            listOf("PAIRED", enc(message.token), enc(message.deviceName)).joinToString("|")
        is Message.Auth ->
            listOf("AUTH", enc(message.token), enc(message.deviceName)).joinToString("|")
        is Message.RemoteCommand -> "CMD|${message.command.name}"
        is Message.VolumeSet -> "VOLUME|${message.percent.coerceIn(0, 100)}"
        is Message.State -> listOf(
            "STATE",
            if (message.state.isPlaying) "1" else "0",
            enc(message.state.title),
            enc(message.state.artist),
            message.state.positionMs.coerceAtLeast(0L).toString(),
            message.state.durationMs.coerceAtLeast(0L).toString(),
            message.state.volumePercent.coerceIn(0, 100).toString()
        ).joinToString("|")
        is Message.SettingsSync -> {
            val entries = message.values
                .filterKeys { it in SYNCABLE_SETTING_KEYS }
                .entries.sortedBy { it.key }
                .joinToString(";") { "${it.key}=${if (it.value) 1 else 0}" }
            "SETTINGS|${enc(entries)}"
        }
        is Message.Error -> "ERROR|${enc(message.reason)}"
        Message.Ok -> "OK"
    }

    fun decode(raw: String): Message? {
        val parts = raw.trim().split("|")
        return when (parts.firstOrNull()) {
            "PAIR" -> if (parts.size == 3) {
                Message.PairRequest(dec(parts[1]), dec(parts[2]))
            } else null
            "PAIRED" -> if (parts.size == 3) {
                Message.PairAccepted(dec(parts[1]), dec(parts[2]))
            } else null
            "AUTH" -> if (parts.size == 3) {
                Message.Auth(dec(parts[1]), dec(parts[2]))
            } else null
            "CMD" -> parts.getOrNull(1)
                ?.let { name -> Command.entries.firstOrNull { it.name == name } }
                ?.let { Message.RemoteCommand(it) }
            "VOLUME" -> parts.getOrNull(1)?.toIntOrNull()
                ?.let { Message.VolumeSet(it.coerceIn(0, 100)) }
            "STATE" -> decodeState(parts)
            "SETTINGS" -> parts.getOrNull(1)?.let { decodeSettings(dec(it)) }
            "ERROR" -> Message.Error(dec(parts.getOrElse(1) { "" }))
            "OK" -> Message.Ok
            else -> null
        }
    }

    private fun decodeState(parts: List<String>): Message? {
        if (parts.size != 7) return null
        val position = parts[4].toLongOrNull() ?: return null
        val duration = parts[5].toLongOrNull() ?: return null
        val volume = parts[6].toIntOrNull() ?: return null
        return Message.State(
            PlaybackState(
                isPlaying = parts[1] == "1",
                title = dec(parts[2]),
                artist = dec(parts[3]),
                positionMs = position.coerceAtLeast(0L),
                durationMs = duration.coerceAtLeast(0L),
                volumePercent = volume.coerceIn(0, 100)
            )
        )
    }

    private fun decodeSettings(entries: String): Message.SettingsSync {
        val values = entries.split(";")
            .mapNotNull { entry ->
                val kv = entry.split("=", limit = 2)
                if (kv.size != 2 || kv[0] !in SYNCABLE_SETTING_KEYS) return@mapNotNull null
                kv[0] to (kv[1] == "1")
            }
            .toMap()
        return Message.SettingsSync(values)
    }

    fun generatePairingCode(random: SecureRandom = SecureRandom()): String =
        (0 until PAIRING_CODE_LENGTH)
            .joinToString("") { random.nextInt(10).toString() }

    fun generateToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(TOKEN_BYTES).also { random.nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** 常量时间比较，避免令牌/配对码被逐字试探 */
    fun secretsEqual(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private fun enc(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun dec(value: String): String =
        runCatching { URLDecoder.decode(value, Charsets.UTF_8.name()) }.getOrDefault(value)
}

/** 配对码会话：过期或试错超限后作废，成功一次即失效 */
class PairingSession(
    val code: String,
    private val issuedAtMs: Long,
    private val ttlMs: Long = DeviceLinkProtocol.PAIRING_CODE_TTL_MS,
    private val maxAttempts: Int = DeviceLinkProtocol.PAIRING_MAX_ATTEMPTS
) {
    private var attempts = 0
    private var consumed = false

    fun isActive(nowMs: Long): Boolean =
        !consumed && attempts < maxAttempts && nowMs - issuedAtMs in 0..ttlMs

    /** 返回 true 表示配对成功；失败计数，超限后会话作废 */
    fun tryPair(candidate: String, nowMs: Long): Boolean {
        if (!isActive(nowMs)) return false
        if (DeviceLinkProtocol.secretsEqual(candidate.trim(), code)) {
            consumed = true
            return true
        }
        attempts++
        return false
    }
}
