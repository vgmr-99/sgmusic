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
 * File: moe.ouom.neriplayer.activity.auth/GenericWebLoginActivity
 * Created: 2026/12/14
 */

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContract
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.R
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.common.logging.NPLogger
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.platform.auth.GenericCookieAuthRepository
import moe.ouom.neriplayer.util.platform.lockPortraitIfPhone

/**
 * 通用网页登录：加载平台站点，用户在 WebView 内完成登录后点「完成登录」，
 * 收集目标域的全部 cookie 写库并返回成功。QQ 音乐 / 酷狗 / 酷我共用。
 *
 * 各平台的自动检测不可靠（酷狗未登录也会种设备 cookie、QQ 网页登录入口在页内），
 * 所以以手动「完成登录」为准，cookie 导入（Sheet 的粘贴 tab）兜底。
 */
class GenericWebLoginActivity : ComponentActivity() {

    enum class Platform(
        val labelRes: Int,
        val loginUrl: String,
        val cookieDomains: List<String>,
        val hintRes: Int,
        val cookieHintRes: Int
    ) {
        QQ(
            CoreCommonR.string.settings_qq_music,
            "https://y.qq.com/",
            listOf("https://y.qq.com", "https://graph.qq.com", "https://ptlogin2.qq.com", "https://i.y.qq.com"),
            CoreCommonR.string.login_generic_qq_hint,
            CoreCommonR.string.login_generic_qq_cookie_hint
        ),
        KUGOU(
            CoreCommonR.string.platform_kugou,
            "https://www.kugou.com/",
            listOf("https://m.kugou.com", "https://www.kugou.com", "https://passports.kugou.com", "https://login.kugou.com"),
            CoreCommonR.string.login_generic_kugou_hint,
            CoreCommonR.string.login_generic_kugou_cookie_hint
        ),
        KUWO(
            CoreCommonR.string.platform_kuwo,
            "https://m.kuwo.cn/newh5app/",
            listOf("https://m.kuwo.cn", "https://www.kuwo.cn", "https://passport.kuwo.cn"),
            CoreCommonR.string.login_generic_kuwo_hint,
            CoreCommonR.string.login_generic_kuwo_cookie_hint
        )
    }

    companion object {
        const val EXTRA_PLATFORM = "extra_platform"
        const val RESULT_SUCCESS = "result_success"

        /** 桌面 Chrome UA：登录入口只在桌面版页面完整存在 */
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        /** 注册 launcher 用的契约：传平台，返回是否登录成功。 */
        val contract = object : ActivityResultContract<Platform, Boolean>() {
            override fun createIntent(context: Context, input: Platform): Intent =
                Intent(context, GenericWebLoginActivity::class.java).putExtra(EXTRA_PLATFORM, input.name)

            override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
                resultCode == RESULT_OK && intent?.getBooleanExtra(RESULT_SUCCESS, false) == true
        }
    }

    private var platform = Platform.QQ
    private var submitted = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockPortraitIfPhone()
        platform = intent.getStringExtra(EXTRA_PLATFORM)
            ?.let { runCatching { Platform.valueOf(it) }.getOrNull() }
            ?: Platform.QQ
        setResult(RESULT_OK, Intent().putExtra(RESULT_SUCCESS, false))

        val root = CoordinatorLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.WHITE)
            )
        }
        val appBar = AppBarLayout(this).apply {
            layoutParams = CoordinatorLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setBackgroundColor(
                MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.WHITE)
            )
        }
        val toolbar = MaterialToolbar(this).apply {
            title = getString(platform.labelRes)
            setNavigationIcon(R.drawable.ic_arrow_back_24)
            setNavigationOnClickListener { finish() }
            menu.add(getString(CoreCommonR.string.login_generic_finish))
                .setShowAsActionFlags(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
                .setOnMenuItemClickListener {
                    submitCookies()
                    true
                }
        }
        appBar.addView(toolbar)

        val webView = WebView(this).apply {
            layoutParams = CoordinatorLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply {
                behavior = AppBarLayout.ScrollingViewBehavior()
            }
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                allowFileAccess = false
                allowContentAccess = false
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                // 桌面 UA：避免站点自动跳转到没有登录入口的移动版页面
                userAgentString = DESKTOP_USER_AGENT
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : android.webkit.WebChromeClient() {
                // 站点登录按钮常用 window.open 弹窗，把新窗口转回当前 WebView 加载
                override fun onCreateWindow(
                    view: WebView,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message
                ): Boolean {
                    val transport = resultMsg.obj as? android.webkit.WebView.WebViewTransport ?: return false
                    transport.setWebView(view)
                    resultMsg.sendToTarget()
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    // 登录过程可能唤起外部应用协议，拦在 WebView 内
                    return request.url.scheme !in setOf("http", "https")
                }
            }
        }

        root.addView(webView)
        root.addView(appBar)
        appBar.bringToFront()
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val status = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            appBar.updatePadding(top = status.top)
            webView.updatePadding(bottom = nav.bottom)
            insets
        }

        webView.loadUrl(platform.loginUrl)
    }

    /** 收集目标域的全部 cookie 写库并返回成功；没有任何 cookie 时仅记录不关闭。 */
    private fun submitCookies() {
        if (submitted) return
        val manager = CookieManager.getInstance()
        val collected = mutableMapOf<String, String>()
        for (domain in platform.cookieDomains) {
            val raw = runCatching { manager.getCookie(domain) }.getOrNull() ?: continue
            for (pair in raw.split(";")) {
                val idx = pair.indexOf('=')
                if (idx <= 0) continue
                val key = pair.substring(0, idx).trim()
                val value = pair.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) collected.putIfAbsent(key, value)
            }
        }
        if (collected.isEmpty()) {
            NPLogger.d("NERI-WebLogin", "${platform.name} submit with no cookies")
            return
        }
        val repository = repo()
        // 未登录浏览也会种设备 cookie，必须校验关键登录凭证，避免「提示成功但仍是未登录」
        if (repository == null || !repository.hasRequiredCookies(collected)) {
            NPLogger.d(
                "NERI-WebLogin",
                "${platform.name} submit without login credential, keys=${collected.keys}"
            )
            android.widget.Toast.makeText(
                this,
                "未检测到登录凭证，请先完成登录后再点「完成登录」",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        submitted = true
        lifecycleScope.launch {
            repository.mergeCookies(collected)
            NPLogger.d("NERI-WebLogin", "${platform.name} saved cookieKeys=${collected.keys}")
            setResult(RESULT_OK, Intent().putExtra(RESULT_SUCCESS, true))
            finish()
        }
    }

    private fun repo(): GenericCookieAuthRepository? = when (platform) {
        Platform.QQ -> AppContainer.qqCookieRepo
        Platform.KUGOU -> AppContainer.kugouCookieRepo
        Platform.KUWO -> AppContainer.kuwoCookieRepo
    }

}
