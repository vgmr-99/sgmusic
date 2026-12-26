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
 * File: moe.ouom.neriplayer.ui.screen.tab.settings.component.playback/LxScriptLinkImportTest
 */

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 在线链接导入对社区 TXT 分享格式（名称前缀、gh-proxy 反代、百分号编码中文文件名、多行）的契约测试。
 */
class LxScriptLinkImportTest {

    private val xinghaiUrl =
        "https://gh-proxy.com/https://raw.githubusercontent.com/sowahsun/lxmusic-/main/" +
            "V120609-%E5%AE%89%E5%8D%936%E5%85%BC%E5%AE%B9/%E4%BC%98%E8%B4%A8/" +
            "%E6%98%9F%E6%B5%B7%E9%9F%B3%E4%B9%90%E6%BA%90%20v3.2.23.js"

    private val xingchenUrl =
        "https://gh-proxy.com/https://raw.githubusercontent.com/sowahsun/lxmusic-/main/" +
            "V120609-%E5%AE%89%E5%8D%936%E5%85%BC%E5%AE%B9/%E4%BC%98%E8%B4%A8/" +
            "%E6%98%9F%E5%B0%98%E9%9F%B3%E4%B9%90%E6%BA%90%20V1.1.0.js"

    @Test
    fun extractUrls_acceptsLabeledMultilineTxt() {
        val txt = "星海：$xinghaiUrl\n星尘：$xingchenUrl"
        assertEquals(listOf(xinghaiUrl, xingchenUrl), LxScriptImporter.extractUrls(txt))
    }

    @Test
    fun extractUrls_stripsMarkdownAndTrailingPunctuation() {
        val text = "[星海]($xinghaiUrl)。\n<https://example.com/a.js>，\n见 $xingchenUrl;"
        assertEquals(
            listOf(xinghaiUrl, "https://example.com/a.js", xingchenUrl),
            LxScriptImporter.extractUrls(text)
        )
    }

    @Test
    fun extractUrls_deduplicatesAndKeepsOrder() {
        val text = "$xinghaiUrl\n$xingchenUrl\n$xinghaiUrl"
        assertEquals(listOf(xinghaiUrl, xingchenUrl), LxScriptImporter.extractUrls(text))
    }

    @Test
    fun extractUrls_returnsEmptyWhenNoLinkPresent() {
        assertEquals(emptyList<String>(), LxScriptImporter.extractUrls("星海：暂无链接\n直接贴纯文本"))
    }

    @Test
    fun scriptNameFromUrl_decodesPercentEncodedChineseFileName() {
        assertEquals("星海音乐源 v3.2.23.js", LxScriptImporter.scriptNameFromUrl(xinghaiUrl))
        assertEquals("星尘音乐源 V1.1.0.js", LxScriptImporter.scriptNameFromUrl(xingchenUrl))
    }

    @Test
    fun scriptNameFromUrl_ignoresQueryAndKeepsPlusLiteral() {
        assertEquals(
            "a+b.js",
            LxScriptImporter.scriptNameFromUrl("https://example.com/dir/a+b.js?raw=1#frag")
        )
    }

    @Test
    fun scriptNameFromUrl_fallsBackWhenPathIsNotJsFile() {
        assertEquals("lx-source.js", LxScriptImporter.scriptNameFromUrl("https://example.com/"))
        assertEquals("lx-source.js", LxScriptImporter.scriptNameFromUrl("https://example.com/api?url=x"))
    }

    @Test
    fun scriptNameFromCode_usesHeaderNameAndVersion() {
        val code = "/**\n * @name         星海音乐源\n * @version      v3.2.23\n * @author       someone\n */\n"
        assertEquals("星海音乐源 v3.2.23.js", LxScriptImporter.scriptNameFromCode(code))
    }

    @Test
    fun scriptNameFromCode_returnsNullWithoutHeaderName() {
        assertNull(LxScriptImporter.scriptNameFromCode("console.log('no header')"))
    }

    @Test
    fun bestGithubFileMatch_recoversRenamedScriptInRealRepoListing() {
        val repoFiles = listOf(
            "HYWmusic_公益版-lx_v1.3.0（QQ音乐修复中）.js",
            "HelloWorld音源(中秋快乐).js",
            "回避聚合V0.0.1.js",
            "墨澜音乐源v2.4.0.js",
            "安妮独家音源 v7.01 洛雪兼容版.js",
            "星尘音源 V1.1.0.js",
            "星海音乐源 v3.2.23.js",
            "杰翔聚合音源V2.3.0.js",
            "栖弦Dev1.1.2蛊.js",
            "椰子音源 春·清明.js",
            "独家音源-v8.js",
            "裤佬SVIP音源(二改整合版) v3.1.0.js",
        )
        // TXT 里的链接把「星尘音源」写成了「星尘音乐源」，真实仓库只有「星尘音源 V1.1.0.js」
        assertEquals(
            "星尘音源 V1.1.0.js",
            LxScriptImporter.bestGithubFileMatch("星尘音乐源 V1.1.0.js", repoFiles)
        )
        assertEquals(
            "星海音乐源 v3.2.23.js",
            LxScriptImporter.bestGithubFileMatch("星海音乐源 v3.2.23.js", repoFiles)
        )
    }

    @Test
    fun bestGithubFileMatch_rejectsUnknownOrAmbiguousNames() {
        val candidates = listOf("星海音乐源 v3.2.23.js", "星尘音源 V1.1.0.js")
        assertNull(LxScriptImporter.bestGithubFileMatch("完全无关的脚本.js", candidates))
        // 两个候选同样相近时不做冒险选择
        assertNull(
            LxScriptImporter.bestGithubFileMatch(
                "星尘音源 V1.1.0.js",
                listOf("星尘音源 V1.1.0.js", "星尘音源 V1.1.0.js")
            )
        )
    }
}
