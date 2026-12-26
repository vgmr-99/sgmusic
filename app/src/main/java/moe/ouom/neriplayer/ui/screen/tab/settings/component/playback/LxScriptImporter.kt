package moe.ouom.neriplayer.ui.screen.tab.settings.component.playback

/*
 * NeriPlayer - A unified Android player for streaming music and videos from multiple online platforms.
 * Copyright (C) 2025-2025 NeriPlayer developers
 * https://github.com/cwuom/NeriPlayer
 *
 * This software is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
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
 * File: moe.ouom.neriplayer.ui.screen.tab.settings.component.playback/LxScriptImporter
 * 拾光音乐：LX 脚本导入公共入口（设置页文件选择 + 外部“用拾光音乐打开” + 在线链接导入）
 */

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import moe.ouom.neriplayer.platform.lxsource.CurrentScriptInfo
import moe.ouom.neriplayer.platform.lxsource.LxHttpClient
import moe.ouom.neriplayer.platform.lxsource.LxScriptConverter
import moe.ouom.neriplayer.platform.lxsource.LxSourceItem
import moe.ouom.neriplayer.platform.lxsource.LxSourceRepository
import moe.ouom.neriplayer.platform.lxsource.LxSourceState
import org.json.JSONArray

/**
 * LX 脚本导入结果。
 * @param item 导入后的脚本条目（含 state / error）
 * @param replaced 是否覆盖了同名旧脚本
 */
data class LxScriptImportResult(
    val item: LxSourceItem,
    val replaced: Boolean,
) {
    val succeeded: Boolean get() = item.state == LxSourceState.OK
    val errorMessage: String? get() = item.error?.takeIf { it.isNotBlank() }
}

/**
 * 批量在线导入时单条链接的结果。
 * 成功时 [result] 非空，失败时 [error] 给出可直接展示给用户的原因。
 */
data class LxUrlImportOutcome(
    val url: String,
    val result: LxScriptImportResult? = null,
    val error: String? = null,
) {
    val succeeded: Boolean get() = error == null && result?.succeeded == true
}

/**
 * 读取脚本 URI 并导入 LX 仓库。
 *
 * 抽出来是为了让「设置页从文件导入」和「文件管理器里用拾光音乐打开 .js」走同一套逻辑：
 * 大小校验、文件名提取、同名覆盖策略只有一份实现。
 */
internal object LxScriptImporter {

    /** 2MB，防大文件卡死（与设置页原有上限一致）。 */
    const val MAX_SCRIPT_TEXT = 2 * 1024 * 1024

    /** 一次粘贴最多导入多少条链接，避免超长文本触发无意义的连续下载。 */
    private const val MAX_URLS_PER_IMPORT = 20

    /** 脚本名上限（超过就退回 @name 或通用名）。 */
    private const val MAX_NAME_LENGTH = 80

    private const val FALLBACK_NAME = "lx-source.js"

    private const val GITHUB_RAW_HOST = "raw.githubusercontent.com"

    private const val GITHUB_API_HOST = "api.github.com"

    /** GitHub 404 后按目录重找文件名：相似度门槛与相对第二名的领先幅度。 */
    private const val MIN_FUZZY_SCORE = 0.80
    private const val MIN_FUZZY_MARGIN = 0.08

    private val SCRIPT_HEADERS = mapOf(
        "Accept" to "text/javascript, application/javascript, */*"
    )

    /**
     * 从任意粘贴文本里提取 http(s) 链接。
     *
     * 社区分享的 TXT 常见写法是 `星海：https://gh-proxy.com/https://raw.../%E6%98%9F...js`：
     * 一行一条、带中文名称前缀、URL 本身已经百分号编码，也可能来自 Markdown 链接或尖括号。
     * 这里统一只认 `http://` / `https://` 开头到空白或中文标点为止的部分。
     */
    private val URL_PATTERN = Regex(
        """https?://[^\s<>"'　，。；、！？）】》」』]+""",
        RegexOption.IGNORE_CASE
    )

    /** 链接末尾常被粘进来的英文标点，不属于 URL 本体。 */
    private const val URL_TRAILING_CHARS = ".,;:!?\"'”’）)】]}>》"

    private val HEADER_NAME_PATTERN = Regex("""@name\s+([^\r\n*]+)""")
    private val HEADER_VERSION_PATTERN = Regex("""@version\s+([^\r\n*]+)""")

    private val JS_MIME_TYPES = setOf(
        "application/javascript",
        "text/javascript",
        "application/x-javascript",
        "text/x-javascript",
        "application/ecmascript",
        "text/ecmascript",
    )

    /**
     * 判断 Intent 里的 URI 是否可能是 LX 脚本。
     *
     * Android 没有 .js 的标准 MIME，多数文件管理器会给 text/plain 或
     * application/octet-stream，所以除了 MIME 还要看文件名后缀。
     */
    fun looksLikeScript(context: Context, uri: Uri, mimeType: String?): Boolean {
        if (mimeType?.lowercase() in JS_MIME_TYPES) return true
        val name = queryDisplayName(context, uri)
        return name?.lowercase()?.endsWith(".js") == true
    }

    /** 读取脚本文本与文件名；失败抛异常，由调用方决定怎么提示。 */
    fun readScript(context: Context, uri: Uri): Pair<String, String> {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("无法读取文件")
        if (bytes.isEmpty()) error("文件为空")
        if (bytes.size > MAX_SCRIPT_TEXT) error("脚本过大")
        val text = bytes.decodeToString().removePrefix("\uFEFF")
        if (text.isBlank()) error("文件为空")
        val name = queryDisplayName(context, uri) ?: "lx-source.js"
        return name to text
    }

    /**
     * 导入脚本。已有同名脚本时覆盖（复用其 id，保留启用状态）。
     */
    suspend fun import(
        repository: LxSourceRepository,
        name: String,
        scriptText: String,
    ): LxScriptImportResult {
        val replaced = repository.hasScriptNamed(name)
        // desktop/CeruMusic 风格脚本经 converter 包装后再存：补 CommonJS 环境、桥接
        // module.exports.musicUrl。原稿由 converter 保留：
        //  - 原生导出 musicUrl 的脚本直接返回原文，原文即原稿
        //  - 需要包装时原稿写进 adapter 的 __lx_original_source，随 scriptText 一起持久化
        // 这样不必改动 FileLxSourceStore 的 DTO，也不必给 import 增加 Context 参数。
        val wrapped = LxScriptConverter.convert(scriptText, CurrentScriptInfo(name = name))
        val item = repository.importScriptReplacingSameName(name = name, scriptText = wrapped)
        return LxScriptImportResult(item = item, replaced = replaced)
    }

    /**
     * 从在线地址拉取脚本再导入。
     *
     * 社区音源大多托管在 GitHub/jsDelivr 这类地址，粘贴链接就能接上，
     * 比手动找文件再导入顺手得多。
     */
    suspend fun importFromUrl(
        repository: LxSourceRepository,
        url: String,
        http: LxHttpClient,
    ): LxScriptImportResult {
        val normalized = url.trim()
        if (normalized.isEmpty()) error("链接不能为空")
        if (!normalized.startsWith("http://", ignoreCase = true) &&
            !normalized.startsWith("https://", ignoreCase = true)
        ) {
            error("链接必须以 http:// 或 https:// 开头")
        }
        val downloaded = downloadScript(http, normalized)
        // 链接里可能是百分号编码的中文文件名（%E6%98%9F...js），先解码再作为脚本名；
        // 解码后仍不可用（例如链接末尾不是 .js）时退回脚本头部的 @name。
        val urlName = scriptNameFromUrl(downloaded.url)
        val name = if (urlName != FALLBACK_NAME) {
            urlName
        } else {
            scriptNameFromCode(downloaded.text) ?: urlName
        }
        return import(repository, name = name, scriptText = downloaded.text)
    }

    /**
     * 批量导入：从整段粘贴文本（TXT 多行、带「名称：」前缀、Markdown 链接等）中提取全部链接，
     * 逐条下载并导入。单条失败不影响其余链接，结果按输入顺序返回。
     */
    suspend fun importFromUrls(
        repository: LxSourceRepository,
        input: String,
        http: LxHttpClient,
    ): List<LxUrlImportOutcome> {
        val urls = extractUrls(input)
        if (urls.isEmpty()) {
            error("未找到有效链接，请粘贴以 http:// 或 https:// 开头的脚本地址")
        }
        return urls.map { url ->
            try {
                LxUrlImportOutcome(url = url, result = importFromUrl(repository, url, http))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Throwable) {
                LxUrlImportOutcome(url = url, error = failure.message ?: "导入失败")
            }
        }
    }

    /** 提取文本里的所有链接，去重并保持出现顺序。 */
    fun extractUrls(text: String): List<String> {
        val found = LinkedHashSet<String>()
        for (match in URL_PATTERN.findAll(text)) {
            val cleaned = trimUrlTail(match.value)
            if (cleaned.length > "https://".length) found += cleaned
            if (found.size >= MAX_URLS_PER_IMPORT) break
        }
        return found.toList()
    }

    /** 从链接里猜脚本名：优先路径末段的 .js 文件名（先解码百分号编码），退回通用名。 */
    fun scriptNameFromUrl(url: String): String {
        val segment = url.substringBefore('?').substringBefore('#').substringAfterLast('/', "")
        val decoded = decodeUrlSegment(segment)
            .trim()
            .replace(Regex("\\s+"), " ")
        return if (decoded.length in 1..MAX_NAME_LENGTH && decoded.endsWith(".js", ignoreCase = true)) {
            decoded
        } else {
            FALLBACK_NAME
        }
    }

    /** 从脚本头部注释的 @name / @version 猜显示名；没有则返回 null。 */
    internal fun scriptNameFromCode(code: String): String? {
        val header = code.take(4096)
        val name = HEADER_NAME_PATTERN.find(header)?.groupValues?.get(1)?.trim().orEmpty()
        if (name.isEmpty()) return null
        val version = HEADER_VERSION_PATTERN.find(header)?.groupValues?.get(1)?.trim().orEmpty()
        val label = if (version.isEmpty() || name.contains(version, ignoreCase = true)) {
            name
        } else {
            "$name $version"
        }
        val clipped = label.take(MAX_NAME_LENGTH - 3).trim()
        return if (clipped.endsWith(".js", ignoreCase = true)) clipped else "$clipped.js"
    }

    /**
     * 下载脚本正文。
     *
     * GitHub raw（含 gh-proxy.com 这类反代前缀）上的脚本被改名后原链接会 404，
     * 常见于 TXT 分享页抄错文件名（例如「星尘音乐源」实际文件叫「星尘音源」）。
     * 此时去同目录的文件列表里找唯一最相似的文件再下载一次。
     */
    private suspend fun downloadScript(http: LxHttpClient, url: String): DownloadedScript {
        val response = http.request(method = "GET", url = url, headers = SCRIPT_HEADERS)
        if (response.statusCode in 200..299) {
            return DownloadedScript(text = readScriptBody(response), url = url)
        }
        if (response.statusCode == 404) {
            val resolvedUrl = resolveRenamedGithubRawUrl(http, url)
            if (resolvedUrl != null) {
                val retry = http.request(method = "GET", url = resolvedUrl, headers = SCRIPT_HEADERS)
                if (retry.statusCode in 200..299) {
                    return DownloadedScript(text = readScriptBody(retry), url = resolvedUrl)
                }
            }
        }
        if (response.statusCode == 0) {
            error("下载失败：${response.error ?: "网络不可用"}")
        }
        error("下载失败（HTTP ${response.statusCode}）")
    }

    private fun readScriptBody(response: LxHttpClient.Result): String {
        val bytes = response.body?.toByteArray(Charsets.UTF_8) ?: error("下载内容为空")
        if (bytes.isEmpty()) error("下载内容为空")
        if (bytes.size > MAX_SCRIPT_TEXT) error("脚本过大")
        val text = bytes.decodeToString().removePrefix("\uFEFF")
        if (text.isBlank()) error("下载内容为空")
        return text
    }

    private data class DownloadedScript(val text: String, val url: String)

    /**
     * 针对 `[代理前缀/]raw.githubusercontent.com/{owner}/{repo}/{branch}/{dir...}/{file}` 形式的链接，
     * 文件 404 时通过 GitHub contents API 列目录，按文件名相似度找回改名后的实际文件。
     * 只有唯一最相似且超过阈值时才采用，避免误下别的音源脚本。
     */
    private suspend fun resolveRenamedGithubRawUrl(http: LxHttpClient, url: String): String? {
        val rawIndex = url.indexOf("$GITHUB_RAW_HOST/", ignoreCase = true)
        if (rawIndex < 0) return null
        // 保留原有代理前缀（如 "https://gh-proxy.com/https://"），没有前缀时是 "https://"
        val prefix = url.substring(0, rawIndex)
        val rest = url.substring(rawIndex + GITHUB_RAW_HOST.length + 1)
            .substringBefore('?')
            .substringBefore('#')
        val segments = rest.split('/').filter { it.isNotEmpty() }
        if (segments.size < 4) return null
        val owner = segments[0]
        val repo = segments[1]
        val tail = segments.drop(2) // [branch..., dir..., file]
        if (tail.size < 2) return null
        val requestedName = decodeUrlSegment(tail.last())

        // 分支名可能是单段（main/master），也可能带斜杠；最多试前两段
        val maxBranchLength = minOf(2, tail.size - 2)
        if (maxBranchLength < 1) return null
        for (branchLength in 1..maxBranchLength) {
            val branchSegments = tail.take(branchLength)
            val dirSegments = tail.subList(branchLength, tail.size - 1)
            val files = fetchGithubDirectoryFiles(http, prefix, owner, repo, branchSegments, dirSegments)
                ?: continue
            val match = bestGithubFileMatch(requestedName, files) ?: continue
            return buildString {
                append(prefix)
                append(GITHUB_RAW_HOST).append('/')
                append(owner).append('/').append(repo).append('/')
                append(branchSegments.joinToString("/")).append('/')
                if (dirSegments.isNotEmpty()) append(dirSegments.joinToString("/")).append('/')
                append(encodeUrlSegment(match))
            }
        }
        return null
    }

    private suspend fun fetchGithubDirectoryFiles(
        http: LxHttpClient,
        prefix: String,
        owner: String,
        repo: String,
        branchSegments: List<String>,
        dirSegments: List<String>,
    ): List<String>? {
        val ref = branchSegments.joinToString("/") { encodeUrlSegment(decodeUrlSegment(it)) }
        val dirPath = dirSegments.joinToString("/") { encodeUrlSegment(decodeUrlSegment(it)) }
        val apiPath = buildString {
            append("repos/").append(owner).append('/').append(repo).append("/contents")
            if (dirPath.isNotEmpty()) append('/').append(dirPath)
            append("?ref=").append(ref)
        }
        // 原链接走反代时，GitHub API 同样优先走反代（部分地区直连 api.github.com 不可用）
        val apiUrls = buildList {
            if (prefix.isNotEmpty() && prefix.contains("//")) add(prefix + GITHUB_API_HOST + '/' + apiPath)
            add("https://$GITHUB_API_HOST/$apiPath")
        }.distinct()
        for (apiUrl in apiUrls) {
            val response = http.request(
                method = "GET",
                url = apiUrl,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "X-GitHub-Api-Version" to "2022-11-28"
                ),
                timeoutMs = 8000L
            )
            if (response.statusCode !in 200..299) continue
            val files = parseGithubDirectoryFileNames(response.body ?: continue) ?: continue
            return files
        }
        return null
    }

    /** 解析 GitHub contents API 返回的数组，只保留 .js 文件名。 */
    private fun parseGithubDirectoryFileNames(body: String): List<String>? {
        val trimmed = body.trimStart()
        if (!trimmed.startsWith("[")) return null
        val array = runCatching { JSONArray(trimmed) }.getOrNull() ?: return null
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (item.optString("type") != "file") continue
                val name = item.optString("name")
                if (name.endsWith(".js", ignoreCase = true)) add(name)
            }
        }
    }

    /**
     * 在一组候选文件名里找与 [requested] 最相似且唯一的一个。
     * 例如「星尘音乐源 V1.1.0.js」能匹配到实际存在的「星尘音源 V1.1.0.js」。
     */
    internal fun bestGithubFileMatch(requested: String, candidates: List<String>): String? {
        val target = normalizeScriptFileName(requested)
        if (target.isEmpty()) return null
        val scored = candidates
            .filter { it.endsWith(".js", ignoreCase = true) }
            .map { it to nameSimilarity(target, normalizeScriptFileName(it)) }
            .sortedByDescending { it.second }
        val best = scored.firstOrNull() ?: return null
        val runnerUp = scored.getOrNull(1)?.second ?: 0.0
        return if (best.second >= MIN_FUZZY_SCORE && best.second - runnerUp >= MIN_FUZZY_MARGIN) {
            best.first
        } else {
            null
        }
    }

    /** 文件名归一化：解码百分号、转小写、去掉空格与标点，只留文字与数字。 */
    internal fun normalizeScriptFileName(name: String): String =
        decodeUrlSegment(name).lowercase().filter { it.isLetterOrDigit() }

    /** 归一化后的编辑距离相似度（0..1）。 */
    internal fun nameSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val maxLength = maxOf(a.length, b.length)
        if (maxLength == 0) return 1.0
        return (1.0 - levenshtein(a, b).toDouble() / maxLength).coerceIn(0.0, 1.0)
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    current[j - 1] + 1,
                    previous[j] + 1,
                    previous[j - 1] + cost
                )
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }

    private fun trimUrlTail(url: String): String {
        var end = url.length
        while (end > 0 && url[end - 1] in URL_TRAILING_CHARS) end--
        return url.substring(0, end)
    }

    /** URL 路径段百分号解码；`+` 在路径里是普通字符，不能被解成空格。 */
    internal fun decodeUrlSegment(segment: String): String =
        runCatching {
            URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(segment)

    private fun encodeUrlSegment(segment: String): String =
        URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
}
