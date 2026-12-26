package moe.ouom.neriplayer.data.local.media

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
 * along with this software.
 * If not, see <https://www.gnu.org/licenses/>.
 *
 * File: moe.ouom.neriplayer.data.local.media/LocalSongSupport
 * Updated: 2026/3/23
 */

import android.content.Context
import androidx.core.net.toUri
import moe.ouom.neriplayer.data.local.playlist.system.LocalFilesPlaylist
import moe.ouom.neriplayer.data.model.SongItem
import java.io.File
import java.util.Locale

object LocalSongSupport {
    const val LOCAL_ALBUM_IDENTITY = "__local_files__"

    /** “本地文件”这类兜底专辑只用于显示，持久化、命名和校验都按无专辑处理 */
    fun isPlaceholderAlbum(album: String?): Boolean {
        val normalized = album?.trim()
        return normalized.isNullOrBlank() ||
            normalized == LOCAL_ALBUM_IDENTITY ||
            LocalFilesPlaylist.matches(normalized)
    }

    fun isLocalSong(song: SongItem, context: Context? = null): Boolean {
        return !song.localFilePath.isNullOrBlank() ||
            isLocalMediaUri(song.mediaUri) ||
            isLikelyLegacyLocalSong(song, context)
    }

    fun isLocalSong(
        album: String?,
        mediaUri: String?,
        albumId: Long? = null,
        context: Context? = null
    ): Boolean {
        return isLocalMediaUri(mediaUri) ||
            (
                mediaUri.isNullOrBlank() &&
                    albumId == 0L &&
                    isLocalAlbumPlaceholder(album, context)
            )
    }

    internal fun isLocalSong(
        album: String?,
        mediaUri: String?,
        albumId: Long?,
        localAlbumNames: Set<String>
    ): Boolean = isLocalMediaUri(mediaUri) ||
        (isUnaddressedLegacySong(mediaUri, albumId) && isKnownLocalAlbum(album, localAlbumNames))

    private fun isUnaddressedLegacySong(mediaUri: String?, albumId: Long?): Boolean =
        mediaUri.isNullOrBlank() && albumId == 0L

    private fun isKnownLocalAlbum(album: String?, localAlbumNames: Set<String>): Boolean {
        if (album.isNullOrBlank()) return false
        return album == LOCAL_ALBUM_IDENTITY || localAlbumNames.any { it.equals(album, ignoreCase = true) }
    }

    fun isLocalMediaUri(mediaUri: String?): Boolean =
        moe.ouom.neriplayer.data.sync.policy.isLocalMediaUri(mediaUri)

    fun validExplicitLocalSourceReference(song: SongItem): String? = validExplicitLocalSourceReference(
        song.localFilePath, song.mediaUri, song.explicitLocalSourceReference
    )

    fun validExplicitLocalSourceReference(
        localFilePath: String?,
        mediaUri: String?,
        explicitReference: String?
    ): String? = explicitReference?.takeIf {
        isLocalMediaUri(it) && preferredLocalMediaReference(localFilePath, mediaUri) == it
    }

    fun sanitizeMediaUriForSync(mediaUri: String?): String? {
        return mediaUri?.takeUnless { isLocalMediaUri(it) }
    }

    fun identityMediaReference(song: SongItem): String? {
        val preferred = preferredLocalMediaReference(
            localFilePath = song.localFilePath,
            mediaUri = song.mediaUri
        )
        return normalizedLocalReference(preferred)
            ?: normalizedLocalReference(song.localFilePath)
            ?: normalizedLocalReference(song.mediaUri)
            ?: preferred
            ?: song.localFilePath
            ?: song.mediaUri
    }

    // Android 媒体回收站把文件改名为 .trashed-<时间戳>-<原名> 后仍留在原目录,
    // SAF/MediaStore 扫描会把它当普通音频; 这类条目已失效, 不能参与去重或补全
    private val TRASHED_DOCUMENT_NAME_PATTERN = Regex("""^\.trashed-\d+-(.+)$""", RegexOption.IGNORE_CASE)

    fun isTrashedDocumentName(name: String?): Boolean {
        val fileName = name?.trim()?.substringAfterLast('/')?.substringAfterLast('\\') ?: return false
        return TRASHED_DOCUMENT_NAME_PATTERN.matches(fileName)
    }

    /** 回收站改名前的原文件名, 非回收站命名返回 null */
    fun trashedOriginalFileName(name: String?): String? {
        val fileName = name?.trim()?.substringAfterLast('/')?.substringAfterLast('\\') ?: return null
        return TRASHED_DOCUMENT_NAME_PATTERN.matchEntire(fileName)?.groupValues?.get(1)
            ?.takeIf(String::isNotBlank)
    }

    fun isTrashedLocalReference(reference: String?): Boolean {
        val raw = reference?.trim()?.takeIf(String::isNotBlank) ?: return false
        // SAF document id 把路径分隔符编码为 %2F, 先解码再取末段文件名
        val decoded = percentDecodeReference(raw.substringBefore('?').substringBefore('#'))
        return isTrashedDocumentName(decoded.substringAfterLast(':'))
    }

    /**
     * 条目的本地引用指向回收站文件即为失效条目; 另有可直接寻址的真实路径时不算失效
     * MediaStore 的 content URI 不带文件名, 只能靠 localFileName 判断, 不能当作真实引用
     */
    fun isTrashedLocalSong(song: SongItem): Boolean {
        val references = listOf(song.localFilePath, song.mediaUri, song.explicitLocalSourceReference)
        val hasTrashedReference = isTrashedDocumentName(song.localFileName) ||
            references.any(::isTrashedLocalReference)
        if (!hasTrashedReference) return false
        return references.none { reference ->
            val raw = reference?.trim().orEmpty()
            (raw.startsWith("/") || raw.startsWith("file:", ignoreCase = true)) &&
                !isTrashedLocalReference(raw)
        }
    }

    private fun percentDecodeReference(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var index = 0
        while (index < value.length) {
            val hex = if (value[index] == '%' && index + 2 < value.length) {
                value.substring(index + 1, index + 3).toIntOrNull(16)
            } else {
                null
            }
            if (hex != null) {
                bytes.write(hex)
                index += 3
            } else {
                bytes.write(value[index].toString().toByteArray(Charsets.UTF_8))
                index++
            }
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    fun localDuplicateKeys(
        song: SongItem,
        includeMetadataFallback: Boolean = false
    ): Set<String> {
        if (!isLocalSong(song, null) || isTrashedLocalSong(song)) {
            return emptySet()
        }

        return buildSet {
            normalizedLocalReference(song.localFilePath)?.let { add("ref:$it") }
            normalizedLocalReference(song.mediaUri)?.let { add("ref:$it") }
            localAudioId(song)?.let { add("audio:$it") }
            song.sourceStableKey.trimmedOrNull()?.let { add("source:$it") }

            // 元信息只能识别历史上丢失来源引用的条目, 不能把两个真实文件合并
            if (includeMetadataFallback && isEmpty()) {
                addMetadataFallbackKeys(song)
            }
        }
    }

    fun hasSameLocalSource(
        first: SongItem,
        second: SongItem,
        includeMetadataFallback: Boolean = false
    ): Boolean {
        val firstKeys = localDuplicateKeys(first, includeMetadataFallback)
        if (firstKeys.isEmpty()) {
            return false
        }
        return localDuplicateKeys(second, includeMetadataFallback).any(firstKeys::contains)
    }

    /**
     * 失效回收站条目与重新扫描到的真实文件之间的匹配键: 引用本身必然不同,
     * 只能靠 audioId/sourceStableKey、还原出的原文件名+时长、标题歌手+时长认亲
     */
    internal fun trashedRepairMatchKeys(song: SongItem): Set<String> = buildSet {
        localAudioId(song)?.let { add("audio:$it") }
        song.sourceStableKey.trimmedOrNull()?.let { add("source:$it") }
        if (song.durationMs > 0L) {
            val fileName = trashedOriginalFileName(localFileName(song)) ?: localFileName(song)
            fileName?.let(::metadataToken)?.let { add("file:$it|${song.durationMs}") }
            metadataKey(song)?.let { add("meta:$it|${song.durationMs}") }
        }
    }

    /** 把失效条目的引用换成扫描到的真实文件, 保留成员时间与用户字段; 不匹配返回 null */
    fun repairTrashedLocalSong(deadSong: SongItem, scannedSong: SongItem): SongItem? {
        if (!isTrashedLocalSong(deadSong) || isTrashedLocalSong(scannedSong)) return null
        if (!isLocalSong(scannedSong, null)) return null
        val deadKeys = trashedRepairMatchKeys(deadSong)
        if (deadKeys.isEmpty() || trashedRepairMatchKeys(scannedSong).none(deadKeys::contains)) {
            return null
        }
        return deadSong.copy(
            id = scannedSong.id,
            mediaUri = scannedSong.mediaUri,
            localFileName = scannedSong.localFileName,
            localFilePath = scannedSong.localFilePath,
            channelId = scannedSong.channelId ?: deadSong.channelId,
            audioId = scannedSong.audioId ?: deadSong.audioId,
            sourceStableKey = scannedSong.sourceStableKey ?: deadSong.sourceStableKey,
            explicitLocalSourceReference = validExplicitLocalSourceReference(scannedSong),
            coverUrl = deadSong.coverUrl ?: scannedSong.coverUrl,
            originalCoverUrl = deadSong.originalCoverUrl ?: scannedSong.originalCoverUrl,
            matchedLyric = deadSong.matchedLyric ?: scannedSong.matchedLyric,
            matchedTranslatedLyric = deadSong.matchedTranslatedLyric
                ?: scannedSong.matchedTranslatedLyric,
            matchedRomanizedLyric = deadSong.matchedRomanizedLyric
                ?: scannedSong.matchedRomanizedLyric,
            originalLyric = deadSong.originalLyric ?: scannedSong.originalLyric,
            originalTranslatedLyric = deadSong.originalTranslatedLyric
                ?: scannedSong.originalTranslatedLyric,
            originalRomanizedLyric = deadSong.originalRomanizedLyric
                ?: scannedSong.originalRomanizedLyric
        )
    }

    /** 导入时先修复已有失效条目, 修复后的条目随即通过正常去重挡住重复添加 */
    fun repairTrashedLocalEntries(
        existingSongs: List<SongItem>,
        scannedSongs: List<SongItem>
    ): List<SongItem> {
        if (existingSongs.none(::isTrashedLocalSong)) return existingSongs
        val scannedByKey = HashMap<String, SongItem>()
        scannedSongs.filterNot(::isTrashedLocalSong).forEach { scanned ->
            trashedRepairMatchKeys(scanned).forEach { key -> scannedByKey.putIfAbsent(key, scanned) }
        }
        if (scannedByKey.isEmpty()) return existingSongs
        val claimedScanned = HashSet<SongItem>()
        return existingSongs.map { existing ->
            if (!isTrashedLocalSong(existing)) return@map existing
            val match = trashedRepairMatchKeys(existing)
                .firstNotNullOfOrNull(scannedByKey::get)
                ?.takeIf { claimedScanned.add(it) }
            match?.let { repairTrashedLocalSong(existing, it) } ?: existing
        }
    }

    private fun isLikelyLegacyLocalSong(song: SongItem, context: Context?): Boolean {
        return song.mediaUri.isNullOrBlank() &&
            song.albumId == 0L &&
            isLocalAlbumPlaceholder(song.album, context)
    }

    private fun isLocalAlbumPlaceholder(album: String?, context: Context?): Boolean {
        if (album.isNullOrBlank()) return false
        return album == LOCAL_ALBUM_IDENTITY || LocalFilesPlaylist.matches(album, context)
    }

    internal fun identityAlbumKey(song: SongItem): String {
        return if (isLocalSong(song, null)) LOCAL_ALBUM_IDENTITY else song.album
    }

    private fun localAudioId(song: SongItem): String? =
        song.audioId?.trim()?.takeIf { it.isNotBlank() && song.channelId.equals("local", ignoreCase = true) }

    private fun MutableSet<String>.addMetadataFallbackKeys(song: SongItem) {
        if (song.durationMs <= 0L) return
        localFileName(song)?.let(::metadataToken)?.let { add("file:$it|${song.durationMs}") }
        metadataKey(song)?.let { add("meta:$it|${song.durationMs}") }
    }

    private fun metadataKey(song: SongItem): String? {
        val title = metadataToken(song.originalName ?: song.name) ?: return null
        val artist = metadataToken(song.originalArtist ?: song.artist) ?: return null
        return "$title|$artist"
    }

    private fun metadataToken(value: String): String? =
        value.trim().lowercase(Locale.ROOT).takeIf(String::isNotBlank)

    private fun localFileName(song: SongItem): String? =
        song.localFileName.nonBlankOrNull()
            ?: song.localFilePath.nonBlankOrNull()?.let { File(it).name }
            ?: song.mediaUri.nonBlankOrNull()?.let(::mediaFileName)

    private fun mediaFileName(mediaUri: String): String? =
        if (mediaUri.startsWith("/")) {
            File(mediaUri).name
        } else {
            runCatching { mediaUri.toUri().lastPathSegment }.getOrNull()
        }

    private fun normalizedLocalReference(reference: String?): String? {
        val raw = reference.trimmedOrNull() ?: return null
        return when {
            raw.startsWith("/") -> File(raw).absolutePath
            raw.startsWith("content://", ignoreCase = true) ||
                raw.startsWith("android.resource://", ignoreCase = true) -> raw
            else -> fileUriPath(raw)?.let { File(it).absolutePath } ?: parsedLocalReference(raw)
        }
    }

    private fun fileUriPath(raw: String): String? {
        if (!raw.startsWith("file://", ignoreCase = true)) return null
        return runCatching { java.net.URI(raw).path }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private fun parsedLocalReference(raw: String): String? {
        val uri = runCatching { raw.toUri() }.getOrNull() ?: return null
        val scheme = uri.scheme.orEmpty().lowercase(Locale.ROOT)
        if (scheme in LOCAL_URI_SCHEMES) return uri.toString()
        val path = uri.path.orEmpty()
        return if (isLocalFilePath(scheme, path)) File(path).absolutePath else null
    }

    private fun isLocalFilePath(scheme: String, path: String): Boolean =
        if (scheme.isEmpty()) path.startsWith("/") else scheme == "file" && path.isNotBlank()

    private fun String?.nonBlankOrNull(): String? = this?.takeIf(String::isNotBlank)

    private fun String?.trimmedOrNull(): String? = this?.trim()?.nonBlankOrNull()

    private val LOCAL_URI_SCHEMES = setOf("content", "android.resource")
}
