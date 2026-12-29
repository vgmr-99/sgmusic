package moe.ouom.neriplayer.ui.screen.nowplaying.video

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.settings.appearance.VideoStageSource

private sealed interface VideoStageState {
    data object Searching : VideoStageState
    data class Found(val match: VideoStageMatch) : VideoStageState
    data object Unavailable : VideoStageState
}

/**
 * 视频样式舞台：16:9 官方嵌入播放器（YouTube IFrame API / B站 player.html），
 * 静音跟随主播放器进度与播放状态；搜索中/未命中/来源关闭时回退封面。
 *
 * 合规边界：不抓取、不直连视频流，不遮挡官方播放器界面与品牌标识；
 * YouTube 用 IFrame API 的 mute/seekTo/playVideo/pauseVideo 同步，
 * B站嵌入无公开 JS 控制 API，暂停与大漂移靠带 t/autoplay 参数重载校时。
 */
@Composable
internal fun VideoStagePanel(
    song: SongItem?,
    source: VideoStageSource,
    isPlaying: Boolean,
    playbackSpeed: Float,
    positionFlow: StateFlow<Long>,
    modifier: Modifier = Modifier,
    fallbackCover: @Composable () -> Unit
) {
    var state by remember(song?.stableKeyForVideoStage(), source) {
        mutableStateOf<VideoStageState>(VideoStageState.Searching)
    }
    LaunchedEffect(song?.stableKeyForVideoStage(), source) {
        state = when {
            song == null || source == VideoStageSource.Off -> VideoStageState.Unavailable
            else -> {
                state = VideoStageState.Searching
                VideoStageResolver.resolve(song, source)
                    ?.let { VideoStageState.Found(it) }
                    ?: VideoStageState.Unavailable
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
    ) {
        when (val current = state) {
            is VideoStageState.Found -> VideoStageWebView(
                match = current.match,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                positionFlow = positionFlow,
                onError = { state = VideoStageState.Unavailable }
            )

            VideoStageState.Searching -> {
                fallbackCover()
                VideoStageBadge(stringResource(CoreCommonR.string.video_stage_searching))
            }

            VideoStageState.Unavailable -> {
                fallbackCover()
                if (source != VideoStageSource.Off) {
                    VideoStageBadge(stringResource(CoreCommonR.string.video_stage_unavailable))
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.VideoStageBadge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(10.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

private fun SongItem.stableKeyForVideoStage(): String =
    listOf(id.toString(), name, artist, album, mediaUri.orEmpty()).joinToString("|")

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun VideoStageWebView(
    match: VideoStageMatch,
    isPlaying: Boolean,
    playbackSpeed: Float,
    positionFlow: StateFlow<Long>,
    onError: () -> Unit
) {
    val webViewHolder = remember(match.platform, match.videoId) { arrayOfNulls<WebView>(1) }
    // B站重载校时的估算锚点：上次加载时的主进度与墙钟
    var biliAnchor by remember(match.platform, match.videoId) {
        mutableStateOf<Pair<Long, Long>?>(null)
    }
    var biliLoadedPlaying by remember(match.platform, match.videoId) { mutableStateOf<Boolean?>(null) }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(AndroidColor.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) onError()
                    }
                }
                webViewHolder[0] = this
                loadVideoStage(match, positionFlow.value, isPlaying)
                if (match.platform == VideoStagePlatform.Bilibili) {
                    biliAnchor = positionFlow.value to System.currentTimeMillis()
                    biliLoadedPlaying = isPlaying
                }
            }
        },
        update = { webViewHolder[0] = it }
    )

    DisposableEffect(match.platform, match.videoId) {
        onDispose {
            webViewHolder[0]?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
            webViewHolder[0] = null
        }
    }

    // 同步循环：每秒对齐一次。YouTube 走 IFrame API 精确校时；
    // B站估算嵌入进度，播放状态变化或漂移超 4 秒才重载（且至少间隔 10 秒）。
    LaunchedEffect(match.platform, match.videoId, isPlaying, playbackSpeed) {
        var lastBiliReloadAt = 0L
        while (true) {
            val webView = webViewHolder[0]
            val mainPositionMs = positionFlow.value
            if (webView != null) {
                when (match.platform) {
                    VideoStagePlatform.YouTube -> webView.evaluateJavascript(
                        youtubeSyncScript(mainPositionMs, isPlaying, playbackSpeed),
                        null
                    )

                    VideoStagePlatform.Bilibili -> {
                        val now = System.currentTimeMillis()
                        val anchor = biliAnchor
                        val estimatedMs = when {
                            anchor == null -> mainPositionMs
                            biliLoadedPlaying == true ->
                                anchor.first + (now - anchor.second)
                            else -> anchor.first
                        }
                        val stateChanged = biliLoadedPlaying != null && biliLoadedPlaying != isPlaying
                        val drifted = shouldResyncVideoStage(mainPositionMs, estimatedMs, 4_000)
                        if ((stateChanged || drifted) && now - lastBiliReloadAt > 10_000) {
                            webView.loadUrl(
                                bilibiliEmbedUrl(match.videoId, mainPositionMs / 1_000, isPlaying)
                            )
                            biliAnchor = mainPositionMs to now
                            biliLoadedPlaying = isPlaying
                            lastBiliReloadAt = now
                        }
                    }
                }
            }
            delay(1_000)
        }
    }
}

private fun WebView.loadVideoStage(match: VideoStageMatch, positionMs: Long, isPlaying: Boolean) {
    when (match.platform) {
        VideoStagePlatform.YouTube -> loadDataWithBaseURL(
            "https://www.youtube.com",
            youtubeEmbedHtml(match.videoId, positionMs / 1_000.0, isPlaying),
            "text/html",
            "utf-8",
            null
        )

        VideoStagePlatform.Bilibili -> loadUrl(
            bilibiliEmbedUrl(match.videoId, positionMs / 1_000, isPlaying)
        )
    }
}

/**
 * YouTube 官方 IFrame API 嵌入页：播放器界面与品牌标识完整保留，
 * ready 后立即静音并跳到主播放进度；同步函数供外层每秒调用。
 */
private fun youtubeEmbedHtml(videoId: String, startSeconds: Double, autoplay: Boolean): String = """
    <!DOCTYPE html>
    <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
    <style>html,body{margin:0;padding:0;background:#000;height:100%}#player{width:100%;height:100%}</style>
    </head><body><div id="player"></div>
    <script src="https://www.youtube.com/iframe_api"></script>
    <script>
      var player = null;
      function onYouTubeIframeAPIReady() {
        player = new YT.Player('player', {
          videoId: '$videoId',
          playerVars: { playsinline: 1, rel: 0, autoplay: ${if (autoplay) 1 else 0} },
          events: { onReady: function(e) {
            e.target.mute();
            e.target.seekTo($startSeconds, true);
            ${if (autoplay) "e.target.playVideo();" else "e.target.pauseVideo();"}
          } }
        });
      }
      function syncVideoStage(positionSeconds, playing, rate) {
        if (!player || !player.getCurrentTime) return;
        player.mute();
        if (Math.abs(player.getCurrentTime() - positionSeconds) > 1.5) {
          player.seekTo(positionSeconds, true);
        }
        if (player.getPlaybackRate && Math.abs(player.getPlaybackRate() - rate) > 0.01) {
          player.setPlaybackRate(rate);
        }
        var state = player.getPlayerState();
        if (playing && state !== 1 && state !== 3) player.playVideo();
        if (!playing && state === 1) player.pauseVideo();
      }
    </script></body></html>
""".trimIndent()

private fun youtubeSyncScript(positionMs: Long, isPlaying: Boolean, speed: Float): String =
    "syncVideoStage(${positionMs / 1_000.0}, ${if (isPlaying) "true" else "false"}, $speed)"

/** 视频样式主列：舞台 → 标题 → 内嵌歌词 → 进度/控件/工具栏。 */
@Composable
internal fun ColumnScope.VideoStageColumnContent(
    beforeSpacing: Dp,
    afterSpacing: Dp,
    panel: @Composable () -> Unit,
    identity: @Composable () -> Unit,
    lyrics: @Composable ColumnScope.() -> Unit,
    progress: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    toolbar: @Composable () -> Unit
) {
    Spacer(Modifier.height(beforeSpacing))
    panel()
    Spacer(Modifier.height(afterSpacing))
    identity()
    Spacer(modifier = Modifier.weight(1f))
    lyrics()
    progress()
    controls()
    toolbar()
}
