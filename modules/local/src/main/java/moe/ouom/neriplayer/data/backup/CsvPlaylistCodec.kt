package moe.ouom.neriplayer.data.backup

import java.security.MessageDigest
import java.util.Locale
import moe.ouom.neriplayer.data.model.SongItem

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
 * File: moe.ouom.neriplayer.data.backup/CsvPlaylistCodec
 * Created: 2026/12/29
 */

/**
 * CSV 歌单交换格式编解码。
 *
 * 导出带 UTF-8 BOM，Excel 直接打开不乱码；导入容忍中英文表头别名、
 * 引号字段、逗号/分号/制表符分隔与无表头的固定列序。
 * 只写稳定的来源身份（source + id），不写会过期的取流地址。
 */
object CsvPlaylistCodec {

    const val EXTENSION = ".csv"
    private const val BOM = "\uFEFF"
    private const val LOCAL_ALBUM_IDENTITY = "__local_files__"
    private val HEADER = listOf(
        "title", "artist", "album", "duration_ms", "duration",
        "source", "id", "url", "cover_url", "platform_hash"
    )

    /** 把歌单编码成带 BOM 的 CSV 文本（CRLF 行尾，兼容 Excel）。 */
    fun encode(songs: List<SongItem>): String = buildString {
        append(BOM)
        appendRow(HEADER)
        songs.forEach { song -> appendRow(song.toCsvFields()) }
    }

    /** 解析 CSV 文本；无法识别的行计入 skippedRows，不静默丢弃。 */
    fun decode(text: String): CsvParseResult {
        val rows = parseRows(text.removePrefix(BOM))
        val first = rows.firstOrNull() ?: return CsvParseResult(emptyList(), 0, 0)
        val columns = mapHeader(first)
        val dataRows = if (columns != null) rows.drop(1) else rows
        val mapping = columns ?: positionalMapping()
        val entries = mutableListOf<CsvEntry>()
        var skipped = 0
        dataRows.forEach { row ->
            if (row.all { it.isBlank() }) return@forEach
            val entry = row.toEntry(mapping)
            if (entry == null) skipped++ else entries += entry
        }
        return CsvParseResult(entries, skipped, entries.size + skipped)
    }

    /** 首行带可识别的歌名表头时才算 CSV 歌单。 */
    fun looksLikeCsv(text: String): Boolean {
        val first = parseRows(text.removePrefix(BOM)).firstOrNull() ?: return false
        return mapHeader(first)?.containsKey(CsvColumn.TITLE) == true
    }

    private fun StringBuilder.appendRow(fields: List<String>) {
        append(fields.joinToString(",") { escapeField(it) })
        append("\r\n")
    }

    private fun SongItem.toCsvFields(): List<String> {
        val source = exportSource()
        return listOf(
            formulaSafe(customName ?: name),
            formulaSafe(customArtist ?: artist),
            formulaSafe(exportAlbum(source)),
            durationMs.takeIf { it > 0L }?.toString().orEmpty(),
            formatDuration(durationMs),
            source,
            audioId?.takeIf { it.isNotBlank() } ?: id.takeIf { it != 0L }?.toString().orEmpty(),
            formulaSafe(mediaUri?.takeIf { it.isNotBlank() } ?: localFilePath.orEmpty()),
            formulaSafe(customCoverUrl ?: coverUrl.orEmpty()),
            platformHash.orEmpty()
        )
    }

    private fun SongItem.exportSource(): String {
        channelId?.trim()?.takeIf { it.isNotEmpty() }?.let { return normalizeSource(it) }
        if (album == LOCAL_ALBUM_IDENTITY) return "local"
        return if (normalizeSource(album) in KNOWN_SOURCES) normalizeSource(album) else ""
    }

    private fun SongItem.exportAlbum(source: String): String {
        if (album == LOCAL_ALBUM_IDENTITY || album.equals(source, ignoreCase = true)) return ""
        return if (normalizeSource(album) in KNOWN_SOURCES) "" else album
    }
}

/** CSV 中的一条记录。 */
data class CsvEntry(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long? = null,
    val source: String = "",
    val id: String = "",
    val url: String = "",
    val coverUrl: String = "",
    val platformHash: String = ""
) {
    /** 去重键：来源身份优先，其次地址，最后歌名+歌手。 */
    fun dedupeKey(): String = when {
        source.isNotBlank() && id.isNotBlank() -> "src:${source.lowercase()}:$id"
        url.isNotBlank() -> "url:${url.lowercase()}"
        else -> "meta:${normalizeMeta(title)}|${normalizeMeta(artist)}"
    }
}

/** CSV 解析结果，skippedRows 为有内容但无法识别的行数。 */
data class CsvParseResult(
    val entries: List<CsvEntry>,
    val skippedRows: Int,
    val totalRows: Int
)

/**
 * 把 CSV 条目解析成可播放歌曲。
 *
 * 顺序：本地精确命中（地址或来源身份）→ 按 source+id 重构在线歌曲
 * （走既有取流链路）→ 本地歌名+歌手匹配 → 计入未匹配，不静默丢弃。
 */
object CsvPlaylistResolver {

    data class Result(
        val songs: List<SongItem>,
        val duplicateCount: Int,
        val unmatchedCount: Int
    )

    fun resolve(entries: List<CsvEntry>, localSongs: List<SongItem>): Result {
        val seenEntries = mutableSetOf<String>()
        val seenSongs = mutableSetOf<String>()
        val songs = mutableListOf<SongItem>()
        var duplicates = 0
        var unmatched = 0
        entries.forEach { entry ->
            if (!seenEntries.add(entry.dedupeKey())) {
                duplicates++
                return@forEach
            }
            val song = resolveOne(entry, localSongs)
            when {
                song == null -> unmatched++
                !seenSongs.add(songIdentityKey(song)) -> duplicates++
                else -> songs += song
            }
        }
        return Result(songs, duplicates, unmatched)
    }

    private fun resolveOne(entry: CsvEntry, localSongs: List<SongItem>): SongItem? =
        matchLocalExact(entry, localSongs)
            ?: reconstructRemote(entry)
            ?: matchLocalMeta(entry, localSongs)

    private fun matchLocalExact(entry: CsvEntry, localSongs: List<SongItem>): SongItem? =
        localSongs.firstOrNull { song -> matchesExact(entry, song) }

    private fun matchesExact(entry: CsvEntry, song: SongItem): Boolean {
        if (entry.url.isNotBlank() && matchesUrl(entry.url, song)) return true
        if (entry.source.isBlank() || entry.id.isBlank()) return false
        return song.channelId.equals(entry.source, ignoreCase = true) &&
            song.audioId == entry.id
    }

    private fun matchesUrl(url: String, song: SongItem): Boolean =
        song.localFilePath.equals(url, ignoreCase = true) ||
            song.mediaUri.equals(url, ignoreCase = true)

    private fun matchLocalMeta(entry: CsvEntry, localSongs: List<SongItem>): SongItem? =
        localSongs.firstOrNull { song -> matchesMeta(entry, song) }

    private fun matchesMeta(entry: CsvEntry, song: SongItem): Boolean {
        val title = normalizeMeta(song.customName ?: song.name)
        if (title != normalizeMeta(entry.title)) return false
        if (entry.artist.isBlank()) return true
        val artist = normalizeMeta(song.customArtist ?: song.artist)
        val wanted = normalizeMeta(entry.artist)
        return artist.contains(wanted) || wanted.contains(artist)
    }

    private fun reconstructRemote(entry: CsvEntry): SongItem? {
        val source = normalizeSource(entry.source)
        if (source !in REMOTE_SOURCES || entry.id.isBlank()) return null
        if (source == "subsonic" && entry.url.isBlank()) return null
        return SongItem(
            id = remoteSongId(source, entry.id),
            name = entry.title,
            artist = entry.artist,
            album = entry.album,
            albumId = 0L,
            durationMs = entry.durationMs ?: 0L,
            coverUrl = entry.coverUrl.takeIf { it.isNotBlank() },
            mediaUri = entry.url.takeIf { isDirectMediaUrl(it) },
            channelId = source,
            audioId = entry.id,
            platformHash = entry.platformHash.takeIf { it.isNotBlank() }
        )
    }

    private fun remoteSongId(source: String, rawId: String): Long {
        if (source == "netease" || source == "bilibili") {
            rawId.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        }
        return stableHashId("$source:$rawId")
    }

    private fun songIdentityKey(song: SongItem): String = when {
        !song.channelId.isNullOrBlank() && !song.audioId.isNullOrBlank() ->
            "src:${song.channelId.orEmpty().lowercase()}:${song.audioId}"
        !song.mediaUri.isNullOrBlank() -> "url:${song.mediaUri.orEmpty().lowercase()}"
        else -> "id:${song.id}:${normalizeMeta(song.name)}"
    }
}

private enum class CsvColumn { TITLE, ARTIST, ALBUM, DURATION_MS, DURATION, SOURCE, ID, URL, COVER, HASH }

private val KNOWN_SOURCES = setOf(
    "netease", "qq", "kugou", "kw", "mg", "qishui", "bilibili", "youtubeMusic", "subsonic", "local"
)

private val REMOTE_SOURCES = KNOWN_SOURCES - "local"

private val SOURCE_ALIASES = mapOf(
    "网易云" to "netease", "网易" to "netease", "cloudmusic" to "netease", "wy" to "netease",
    "qq音乐" to "qq", "qqmusic" to "qq", "tx" to "qq",
    "酷狗" to "kugou", "kg" to "kugou",
    "酷我" to "kw", "kuwo" to "kw",
    "咪咕" to "mg", "migu" to "mg",
    "汽水" to "qishui", "汽水音乐" to "qishui",
    "b站" to "bilibili", "bili" to "bilibili", "哔哩哔哩" to "bilibili",
    "youtube" to "youtubeMusic", "youtubemusic" to "youtubeMusic", "ytmusic" to "youtubeMusic",
    "本地" to "local", "本地文件" to "local"
)

internal fun normalizeSource(raw: String): String {
    val key = raw.trim().lowercase(Locale.ROOT).replace(" ", "").replace("_", "")
    SOURCE_ALIASES[key]?.let { return it }
    return if (key in KNOWN_SOURCES) key else raw.trim()
}

private val HEADER_ALIASES: Map<String, CsvColumn> = buildMap {
    fun alias(column: CsvColumn, vararg names: String) = names.forEach { put(it, column) }
    alias(CsvColumn.TITLE, "title", "name", "song", "songname", "track", "trackname",
        "歌名", "歌曲", "歌曲名", "标题", "曲名", "名称")
    alias(CsvColumn.ARTIST, "artist", "artists", "singer", "author",
        "歌手", "艺人", "演唱", "演唱者", "作者")
    alias(CsvColumn.ALBUM, "album", "albumname", "专辑", "专辑名", "唱片")
    alias(CsvColumn.DURATION_MS, "durationms", "durationmillis", "时长毫秒")
    alias(CsvColumn.DURATION, "duration", "length", "time", "时长", "长度", "时间")
    alias(CsvColumn.SOURCE, "source", "platform", "channel", "channelid", "provider",
        "来源", "平台", "渠道", "音源")
    alias(CsvColumn.ID, "id", "songid", "trackid", "audioid", "歌曲id", "编号")
    alias(CsvColumn.URL, "url", "link", "uri", "path", "location", "file", "filepath",
        "链接", "地址", "路径", "文件路径")
    alias(CsvColumn.COVER, "cover", "coverurl", "artwork", "封面", "封面链接")
    alias(CsvColumn.HASH, "platformhash", "hash", "哈希")
}

private fun normalizeHeader(raw: String): String =
    raw.trim().lowercase(Locale.ROOT).replace(" ", "").replace("_", "").replace("-", "")

private fun mapHeader(row: List<String>): Map<CsvColumn, Int>? {
    val mapping = mutableMapOf<CsvColumn, Int>()
    row.forEachIndexed { index, cell ->
        HEADER_ALIASES[normalizeHeader(cell)]?.let { column ->
            if (column !in mapping) mapping[column] = index
        }
    }
    return mapping.takeIf { CsvColumn.TITLE in it }
}

private fun positionalMapping(): Map<CsvColumn, Int> = mapOf(
    CsvColumn.TITLE to 0, CsvColumn.ARTIST to 1, CsvColumn.ALBUM to 2,
    CsvColumn.DURATION to 3, CsvColumn.SOURCE to 4, CsvColumn.ID to 5, CsvColumn.URL to 6
)

private fun List<String>.toEntry(mapping: Map<CsvColumn, Int>): CsvEntry? {
    fun cell(column: CsvColumn): String =
        mapping[column]?.let { getOrNull(it) }?.trim()?.let(::formulaUnsafe).orEmpty()
    val url = cell(CsvColumn.URL)
    val title = cell(CsvColumn.TITLE).ifBlank { titleFromUrl(url) }
    if (title.isBlank()) return null
    return CsvEntry(
        title = title,
        artist = cell(CsvColumn.ARTIST),
        album = cell(CsvColumn.ALBUM),
        durationMs = parseDurationMs(cell(CsvColumn.DURATION_MS), cell(CsvColumn.DURATION)),
        source = normalizeSource(cell(CsvColumn.SOURCE)),
        id = cell(CsvColumn.ID),
        url = url,
        coverUrl = cell(CsvColumn.COVER),
        platformHash = cell(CsvColumn.HASH)
    )
}

private fun titleFromUrl(url: String): String =
    url.substringAfterLast('/').substringBeforeLast('.').trim()

/** duration_ms 优先；duration 接受毫秒数、秒数、m:ss、h:mm:ss 与「3分20秒」。 */
internal fun parseDurationMs(durationMs: String, duration: String): Long? {
    durationMs.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
    val text = duration.trim()
    if (text.isEmpty()) return null
    parseClockDuration(text)?.let { return it }
    parseChineseDuration(text)?.let { return it }
    val seconds = text.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
    return if (seconds >= 10_000.0) seconds.toLong() else (seconds * 1000).toLong()
}

private fun parseClockDuration(text: String): Long? {
    if (!text.contains(':')) return null
    val parts = text.split(':').map { it.trim().toLongOrNull() ?: return null }
    if (parts.size !in 2..3 || parts.any { it < 0L }) return null
    return parts.fold(0L) { acc, part -> acc * 60L + part } * 1000L
}

private fun parseChineseDuration(text: String): Long? {
    val match = Regex("""(?:(\d+)\s*分)?\s*(?:(\d+)\s*秒)?""").matchEntire(text) ?: return null
    val minutes = match.groupValues[1].toLongOrNull()
    val seconds = match.groupValues[2].toLongOrNull()
    if (minutes == null && seconds == null) return null
    return ((minutes ?: 0L) * 60L + (seconds ?: 0L)) * 1000L
}

internal fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1000L
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    val minutes = totalSeconds / 60L
    if (minutes < 60L) return "$minutes:$seconds"
    val restMinutes = (minutes % 60L).toString().padStart(2, '0')
    return "${minutes / 60L}:$restMinutes:$seconds"
}

/** Excel 公式注入防护：以 = + - @ 开头的文本前加单引号，导入时还原。 */
private fun formulaSafe(value: String): String =
    if (value.firstOrNull() in setOf('=', '+', '-', '@')) "'$value" else value

private fun formulaUnsafe(value: String): String =
    if (value.length > 1 && value[0] == '\'' && value[1] in setOf('=', '+', '-', '@')) {
        value.drop(1)
    } else {
        value
    }

private fun escapeField(value: String): String {
    val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' } ||
        value != value.trim()
    return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
}

internal fun normalizeMeta(value: String): String =
    value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

private fun isDirectMediaUrl(url: String): Boolean =
    url.startsWith("/") || url.startsWith("content://") || url.startsWith("file://") ||
        url.startsWith("neri-server://")

private fun stableHashId(key: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
    var result = 0L
    digest.take(8).forEach { byte -> result = (result shl 8) or (byte.toLong() and 0xffL) }
    return if (result == 0L) 1L else result
}

/** RFC 4180 行解析：引号内可含分隔符、换行与双写引号；分隔符按首行探测。 */
private fun parseRows(text: String): List<List<String>> {
    if (text.isBlank()) return emptyList()
    return CsvRowParser(detectDelimiter(text)).parse(text)
}

private class CsvRowParser(private val delimiter: Char) {
    private val rows = mutableListOf<List<String>>()
    private var row = mutableListOf<String>()
    private val field = StringBuilder()
    private var inQuotes = false

    fun parse(text: String): List<List<String>> {
        var index = 0
        while (index < text.length) {
            if (step(text[index], text.getOrNull(index + 1))) index++
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    /** 处理一个字符，返回 true 表示下一个字符已被消费（双写引号）。 */
    private fun step(char: Char, next: Char?): Boolean {
        if (inQuotes) return stepQuoted(char, next)
        stepPlain(char)
        return false
    }

    private fun stepQuoted(char: Char, next: Char?): Boolean = when {
        char == '"' && next == '"' -> {
            field.append('"')
            true
        }
        char == '"' -> {
            inQuotes = false
            false
        }
        else -> {
            field.append(char)
            false
        }
    }

    private fun stepPlain(char: Char) {
        when {
            char == '"' && field.isBlank() -> {
                field.clear()
                inQuotes = true
            }
            char == delimiter -> endField()
            char == '\n' -> endRow()
            char != '\r' -> field.append(char)
        }
    }

    private fun endField() {
        row += field.toString()
        field.clear()
    }

    private fun endRow() {
        endField()
        rows += row
        row = mutableListOf()
    }
}

private fun detectDelimiter(text: String): Char {
    val firstLine = text.lineSequence().firstOrNull().orEmpty()
    return listOf(',', ';', '\t').maxByOrNull { candidate ->
        firstLine.count { it == candidate }
    } ?: ','
}
