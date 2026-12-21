package moe.ouom.neriplayer.platform.account

import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.platform.auth.KugouGateway
import moe.ouom.neriplayer.platform.auth.KugouProtocol
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

internal data class KugouPlaylistRow(
    val id: String,
    val name: String,
    val coverUrl: String,
    val trackCount: Int,
    /** 云歌单里的「我喜欢」系统歌单（is_def=2） */
    val isFavorite: Boolean,
    /** 收藏的他人歌单（type=1） */
    val isCollected: Boolean,
    /** 收藏歌单读取曲目时需要的 global_collection_id */
    val creatorGid: String,
    val creatorName: String
)

internal data class KugouTrackRow(
    val hash: String,
    val name: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverUrl: String?
)

internal data class KugouProfileRow(
    val id: String,
    val nickname: String,
    val avatarUrl: String?
)

internal class KugouApiException(
    val code: Int,
    override val message: String
) : Exception(message)

/**
 * 酷狗账号接口（网关 android 签名 + 设备指纹）：
 * - 我的歌单 `/v7/get_all_list`（type=2 一次返回自建 + 收藏 + 我喜欢）
 * - 自建/我喜欢曲目 `/v4/get_list_all_file`
 * - 收藏歌单曲目 `/pubsongs/v2/get_other_list_file_nofilt`（传 list_create_gid）
 * - 用户资料 `relation.user.kugou.com/v1/get_my_userinfo`
 */
internal class KugouAccountClient(
    private val http: OkHttpClient,
    private val cookieProvider: () -> Map<String, String>,
    private val onCookiesUpdated: (Map<String, String>) -> Unit = {}
) {
    @Volatile
    private var playlistsCache: List<KugouPlaylistRow>? = null

    @Volatile
    private var playlistsCachedAt: Long = 0L

    @Volatile
    var lastErrorHint: String? = null
        private set

    private data class Session(
        val device: KugouProtocol.Device,
        val token: String,
        val userid: String
    )

    private fun session(): Session? {
        val cookies = cookieProvider()
        val token = KugouProtocol.cookieValue(cookies, "token")
        val userid = KugouProtocol.cookieValue(cookies, "userid")
        if (token.isBlank() || userid.isBlank()) return null
        var device = KugouProtocol.deviceFromCookies(cookies)
        var registered = KugouProtocol.isDeviceRegistered(cookies)
        val needsRegister = device == null || !registered || device.dfid.isBlank() || device.dfid == "-"
        if (needsRegister) {
            val base = device ?: KugouProtocol.createDeviceIdentity()
            val updated = KugouGateway.registerDevice(http, base, token, userid)
            if (updated != null) {
                device = updated
                registered = true
                onCookiesUpdated(KugouProtocol.deviceToCookies(updated, registered = true))
            } else if (device == null) {
                device = base
            }
        }
        val resolved = device ?: return null
        return Session(device = resolved, token = token, userid = userid)
    }

    suspend fun playlists(forceRefresh: Boolean = false): List<KugouPlaylistRow>? {
        val cached = playlistsCache
        if (!forceRefresh && cached != null &&
            System.currentTimeMillis() - playlistsCachedAt < PLAYLIST_CACHE_TTL_MS
        ) {
            return cached
        }
        val session = session() ?: return null
        return withContext(Dispatchers.IO) {
            lastErrorHint = null
            try {
                fetchPlaylistRows(session).also {
                    playlistsCache = it
                    playlistsCachedAt = System.currentTimeMillis()
                }
            } catch (error: KugouApiException) {
                lastErrorHint = error.message
                NPLogger.w(TAG, "playlists failed: ${error.message}")
                null
            } catch (error: Exception) {
                lastErrorHint = error.message
                NPLogger.w(TAG, "playlists failed: ${error.message}")
                null
            }
        }
    }

    suspend fun playlistTracks(playlistId: String): List<KugouTrackRow>? {
        val session = session() ?: return null
        return withContext(Dispatchers.IO) {
            lastErrorHint = null
            try {
                val meta = playlists().orEmpty().firstOrNull { it.id == playlistId }
                val gid = meta?.creatorGid.orEmpty()
                val readAsCollected = (meta?.isCollected == true && gid.isNotBlank()) ||
                    playlistId.startsWith("collection_")
                if (readAsCollected) {
                    fetchCollectedTracks(session, gid.ifBlank { playlistId })
                } else {
                    fetchOwnTracks(session, playlistId)
                }
            } catch (error: KugouApiException) {
                lastErrorHint = error.message
                NPLogger.w(TAG, "playlist tracks failed: ${error.message}")
                null
            } catch (error: Exception) {
                lastErrorHint = error.message
                NPLogger.w(TAG, "playlist tracks failed: ${error.message}")
                null
            }
        }
    }

    suspend fun profile(): KugouProfileRow? {
        val session = session() ?: return null
        return withContext(Dispatchers.IO) {
            val data = KugouGateway.fetchProfile(http, session.device, session.token, session.userid)
                ?: return@withContext null
            val nickname = data.optString("nickname").trim()
            if (nickname.isBlank()) return@withContext null
            val pic = data.optString("pic").trim()
            val uid = data.optString("userid").trim().ifBlank { session.userid }
            onCookiesUpdated(buildMap {
                put("nickname", nickname)
                if (pic.isNotBlank()) put("pic", pic)
            })
            KugouProfileRow(
                id = uid,
                nickname = nickname,
                avatarUrl = pic.takeIf { it.isNotBlank() }
            )
        }
    }

    private fun fetchPlaylistRows(session: Session): List<KugouPlaylistRow> {
        val collected = ArrayList<KugouPlaylistRow>()
        var page = 1
        while (page <= MAX_PLAYLIST_PAGES) {
            val body = JSONObject().apply {
                put("userid", session.userid)
                put("token", session.token)
                put("total_ver", 979)
                put("type", 2)
                put("page", page)
                put("pagesize", PLAYLIST_PAGE_SIZE)
            }.toString()
            val response = KugouGateway.request(
                http = http,
                path = "/v7/get_all_list",
                params = mapOf(
                    "plat" to "1",
                    "userid" to session.userid,
                    "token" to session.token
                ),
                device = session.device,
                token = session.token,
                userid = session.userid,
                method = "POST",
                bodyText = body,
                router = "cloudlist.service.kugou.com"
            )
            val json = requireSuccess(response)
            val info = json.optJSONObject("data")?.optJSONArray("info")
            val rows = KugouAccountParsing.parsePlaylists(info)
            collected += rows
            if (info == null || info.length() < PLAYLIST_PAGE_SIZE || rows.isEmpty()) break
            page++
        }
        return collected.distinctBy { it.id }
    }

    private fun fetchOwnTracks(session: Session, playlistId: String): List<KugouTrackRow> {
        val out = ArrayList<KugouTrackRow>()
        var page = 1
        while (page <= MAX_TRACK_PAGES) {
            val body = JSONObject().apply {
                put("listid", playlistId)
                put("userid", session.userid)
                put("area_code", 1)
                put("show_relate_goods", 1)
                put("pagesize", TRACK_PAGE_SIZE)
                put("allplatform", 1)
                put("show_cover", 1)
                put("type", 0)
                put("token", session.token)
                put("page", page)
            }.toString()
            val response = KugouGateway.request(
                http = http,
                path = "/v4/get_list_all_file",
                params = mapOf(
                    "plat" to "1",
                    "userid" to session.userid,
                    "token" to session.token
                ),
                device = session.device,
                token = session.token,
                userid = session.userid,
                method = "POST",
                bodyText = body,
                router = "cloudlist.service.kugou.com"
            )
            val json = requireSuccess(response)
            val info = json.optJSONObject("data")?.optJSONArray("info")
            val rows = KugouAccountParsing.parseOwnTracks(json)
            out += rows
            if (info == null || info.length() < TRACK_PAGE_SIZE || rows.isEmpty()) break
            page++
        }
        return out
    }

    private fun fetchCollectedTracks(session: Session, gid: String): List<KugouTrackRow> {
        val out = ArrayList<KugouTrackRow>()
        var offset = 0
        var page = 1
        while (page <= MAX_TRACK_PAGES) {
            val response = KugouGateway.request(
                http = http,
                path = "/pubsongs/v2/get_other_list_file_nofilt",
                params = mapOf(
                    "area_code" to "1",
                    "begin_idx" to offset.toString(),
                    "plat" to "1",
                    "type" to "1",
                    "mode" to "1",
                    "personal_switch" to "1",
                    "extend_fields" to "abtags,hot_cmt,popularization",
                    "pagesize" to TRACK_PAGE_SIZE.toString(),
                    "global_collection_id" to gid
                ),
                device = session.device,
                token = session.token,
                userid = session.userid,
                method = "GET"
            )
            val json = requireSuccess(response)
            val songs = json.optJSONObject("data")?.optJSONArray("songs")
            val rows = KugouAccountParsing.parseCollectedTracks(json)
            out += rows
            if (songs == null || songs.length() < TRACK_PAGE_SIZE || rows.isEmpty()) break
            offset += TRACK_PAGE_SIZE
            page++
        }
        return out
    }

    private fun requireSuccess(response: KugouGateway.Response): JSONObject {
        val json = response.json
        if (json == null || json.optInt("status", 0) != 1 || json.optJSONObject("data") == null) {
            throw KugouApiException(
                KugouProtocol.errorCode(json),
                KugouProtocol.explainError(json, response.status)
            )
        }
        return json
    }

    private companion object {
        const val TAG = "NERI-KugouAccount"
        const val PLAYLIST_PAGE_SIZE = 100
        const val MAX_PLAYLIST_PAGES = 10
        const val TRACK_PAGE_SIZE = 300
        const val MAX_TRACK_PAGES = 20
        const val PLAYLIST_CACHE_TTL_MS = 60_000L
    }
}

/** 酷狗响应解析（纯函数，便于单测）。 */
internal object KugouAccountParsing {
    private val HIGHLIGHT = Regex("""(?i)</?em\b[^>]*>""")

    fun parsePlaylists(info: JSONArray?): List<KugouPlaylistRow> {
        if (info == null) return emptyList()
        return buildList {
            for (i in 0 until info.length()) {
                val item = info.optJSONObject(i) ?: continue
                val id = item.optString("listid").ifBlank { item.optString("id") }.trim()
                val name = cleanText(item.optString("name")).trim()
                if (id.isBlank() || name.isBlank()) continue
                val type = item.optInt("type", 0)
                val isDef = item.optInt("is_def", 0)
                val isCollected = type == 1
                val rawCover = item.optString("pic")
                    .ifBlank { item.optString("imgurl") }
                    .ifBlank { item.optString("cover") }
                add(
                    KugouPlaylistRow(
                        id = id,
                        name = name,
                        coverUrl = normalizeCover(rawCover),
                        trackCount = item.optInt("count", item.optInt("source_count", 0)),
                        isFavorite = isDef == 2,
                        isCollected = isCollected,
                        creatorGid = if (isCollected) {
                            item.optString("list_create_gid")
                                .ifBlank { item.optString("global_collection_id") }
                                .trim()
                        } else "",
                        creatorName = if (isCollected) {
                            cleanText(
                                item.optString("list_create_username")
                                    .ifBlank { item.optString("creator_name") }
                                    .ifBlank { item.optString("nickname") }
                            ).trim()
                        } else ""
                    )
                )
            }
        }
    }

    fun parseOwnTracks(root: JSONObject): List<KugouTrackRow> {
        val list = root.optJSONObject("data")?.optJSONArray("info") ?: return emptyList()
        return parseTrackArray(list)
    }

    fun parseCollectedTracks(root: JSONObject): List<KugouTrackRow> {
        val list = root.optJSONObject("data")?.optJSONArray("songs") ?: return emptyList()
        return parseTrackArray(list)
    }

    private fun parseTrackArray(list: JSONArray): List<KugouTrackRow> = buildList {
        for (i in 0 until list.length()) {
            list.optJSONObject(i)?.let(::parseTrack)?.let(::add)
        }
    }

    private fun parseTrack(o: JSONObject): KugouTrackRow? {
        val hash = o.optString("hash").trim().lowercase(Locale.US)
        if (hash.isBlank()) return null
        val fileName = o.optString("filename").ifBlank { o.optString("name") }
        val (fileTitle, fileArtists) = splitFileName(fileName)
        val title = cleanText(o.optString("songname")).trim().ifBlank { fileTitle }
        val singers = ArrayList<String>()
        val singerInfo = o.optJSONArray("singerinfo")
        if (singerInfo != null) {
            for (s in 0 until singerInfo.length()) {
                val singer = cleanText(singerInfo.optJSONObject(s)?.optString("name").orEmpty()).trim()
                if (singer.isNotEmpty()) singers += singer
            }
        }
        if (singers.isEmpty()) {
            val raw = o.optString("singername").ifBlank { o.optString("author") }
            if (raw.isNotBlank()) {
                singers += cleanText(raw).split('/', '、', ',').map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
        if (singers.isEmpty()) singers += fileArtists
        val timelen = o.optLong("timelen", 0L)
        val durationMs = if (timelen > 0L) timelen else o.optLong("duration", 0L) * 1000L
        val trans = o.optJSONObject("trans_param")
        val cover = o.optString("cover")
            .ifBlank { trans?.optString("union_cover").orEmpty() }
            .ifBlank { o.optString("Image") }
        return KugouTrackRow(
            hash = hash,
            name = title.ifBlank { fileTitle },
            artist = singers.joinToString("/"),
            album = cleanText(o.optString("albumname").ifBlank { o.optString("album_name") }).trim(),
            durationMs = durationMs,
            coverUrl = normalizeCover(cover).takeIf { it.isNotBlank() }
        )
    }

    /** 从 "歌手 - 标题.mp3" 拆出标题与歌手。 */
    fun splitFileName(fileName: String): Pair<String, List<String>> {
        val text = cleanText(fileName)
            .replace(Regex("""\.(mp3|flac|m4a|ogg|ape|wav)$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val index = text.indexOf(" - ")
        if (index <= 0) return text to emptyList()
        val artist = text.substring(0, index).trim()
        val title = text.substring(index + 3).trim()
        if (title.isBlank()) return text to emptyList()
        return title to listOfNotNull(artist.takeIf { it.isNotBlank() })
    }

    fun normalizeCover(raw: String): String {
        val text = cleanText(raw).trim()
            .replace("{size}", "240")
        if (text.isBlank()) return ""
        return if (text.startsWith("http://")) "https://${text.removePrefix("http://")}" else text
    }

    private fun cleanText(raw: String): String = raw
        .replace(HIGHLIGHT, "")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}
