package moe.ouom.neriplayer.platform.scrobble

import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Last.fm / ListenBrainz 提交客户端（批次 C3）。
 * 凭据由用户在设置里自填（Last.fm 需自备 api_key/secret 并完成授权拿到 session key；
 * ListenBrainz 只需 user token）。所有失败只返回 false，不抛异常、不打扰播放。
 */
class ScrobbleClient(
    private val httpClient: OkHttpClient = OkHttpClient()
) {

    suspend fun updateNowPlaying(
        credentials: ScrobbleCredentials,
        track: ScrobbleTrack
    ): Boolean {
        var ok = true
        if (credentials.lastFmReady) {
            ok = lastFmCall(
                credentials,
                mapOf(
                    "method" to "track.updateNowPlaying",
                    "artist" to track.artist,
                    "track" to track.title,
                    "album" to track.album,
                    "duration" to (track.durationMs / 1000).toString()
                )
            ) && ok
        }
        if (credentials.listenBrainzReady) {
            ok = listenBrainzSubmit(credentials, track, playingNow = true) && ok
        }
        return ok
    }

    suspend fun scrobble(
        credentials: ScrobbleCredentials,
        track: ScrobbleTrack
    ): Boolean {
        var ok = true
        if (credentials.lastFmReady) {
            ok = lastFmCall(
                credentials,
                mapOf(
                    "method" to "track.scrobble",
                    "artist" to track.artist,
                    "track" to track.title,
                    "album" to track.album,
                    "timestamp" to track.startedAtEpochSec.toString(),
                    "duration" to (track.durationMs / 1000).toString()
                )
            ) && ok
        }
        if (credentials.listenBrainzReady) {
            ok = listenBrainzSubmit(credentials, track, playingNow = false) && ok
        }
        return ok
    }

    private suspend fun lastFmCall(
        credentials: ScrobbleCredentials,
        params: Map<String, String>
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val signed = params.filterValues { it.isNotBlank() } + mapOf(
                "api_key" to credentials.lastFmApiKey.trim(),
                "sk" to credentials.lastFmSessionKey.trim()
            )
            val body = FormBody.Builder().apply {
                signed.forEach { (key, value) -> add(key, value) }
                add("api_sig", lastFmSignature(signed, credentials.lastFmApiSecret.trim()))
                add("format", "json")
            }.build()
            val request = Request.Builder()
                .url("https://ws.audioscrobbler.com/2.0/")
                .post(body)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching false
                val text = response.body.string()
                // Last.fm 错误也可能 200 + {"error":...}
                !text.contains("\"error\"")
            }
        }.getOrDefault(false)
    }

    private suspend fun listenBrainzSubmit(
        credentials: ScrobbleCredentials,
        track: ScrobbleTrack,
        playingNow: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val metadata = JSONObject()
                .put("artist_name", track.artist)
                .put("track_name", track.title)
                .apply {
                    if (track.album.isNotBlank()) put("release_name", track.album)
                    if (track.durationMs > 0) {
                        put(
                            "additional_info",
                            JSONObject().put("duration_ms", track.durationMs)
                        )
                    }
                }
            val payload = JSONArray().put(
                JSONObject()
                    .put("track_metadata", metadata)
                    .apply {
                        if (!playingNow) put("listened_at", track.startedAtEpochSec)
                    }
            )
            val body = JSONObject()
                .put("listen_type", if (playingNow) "playing_now" else "single")
                .put("payload", payload)
                .toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("https://api.listenbrainz.org/1/submit-listens")
                .header("Authorization", "Token ${credentials.listenBrainzToken.trim()}")
                .post(body)
                .build()
            httpClient.newCall(request).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    companion object {
        /** Last.fm 签名：参数按 key 排序拼 key+value，尾加 secret，MD5 十六进制。 */
        fun lastFmSignature(params: Map<String, String>, apiSecret: String): String {
            val raw = params.entries
                .sortedBy { it.key }
                .joinToString("") { "${it.key}${it.value}" } + apiSecret
            val digest = MessageDigest.getInstance("MD5")
                .digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
