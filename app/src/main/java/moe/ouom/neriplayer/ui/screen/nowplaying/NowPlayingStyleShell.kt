package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.settings.appearance.NowPlayingBackdropStyle
import moe.ouom.neriplayer.data.model.settings.appearance.NowPlayingStyle
import moe.ouom.neriplayer.ui.theme.LocalNeriTargetColorScheme
import moe.ouom.neriplayer.ui.theme.NeriDesign

/**
 * 播放页视觉外壳，按 [NowPlayingStyle] 渲染不同的背景与配色。
 *
 * Classic 跟随应用主题；Expressive 用强调色铺一层渐变；AppleMusic 使用深色渐变 + 动态取色背景。
 * 背景风格为「沉浸取色」时，上述底色全部让位给不透明的预模糊封面与上下边缘色彩延伸，
 * 保证两种背景风格在肉眼上有明确区别。
 */
@Composable
internal fun NowPlayingStyleShell(
    style: NowPlayingStyle,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit
) {
    val colorScheme = LocalNeriTargetColorScheme.current
    val backdropStyle by AppContainer.settingsRepo.nowPlayingBackdropStyleFlow
        .collectAsStateWithLifecycle(initialValue = NowPlayingBackdropStyle.SOFT_GRADIENT)
    val coverBitmap = LocalNowPlayingCoverBitmap.current
    val immersive = backdropStyle == NowPlayingBackdropStyle.IMMERSIVE_BLEED
    val backdrop = remember(coverBitmap, immersive) {
        if (immersive) coverBitmap?.toImmersiveBackdrop() else null
    }
    val coverAverageColor = remember(coverBitmap, immersive) {
        if (immersive) null else coverBitmap?.toArgbPaletteColor()
    }
    when (style) {
        NowPlayingStyle.Flagship -> ClassicNowPlayingShell(
            modifier = modifier,
            backdrop = backdrop,
            content = content,
            overlay = overlay
        )
        NowPlayingStyle.Turntable -> ExpressiveNowPlayingShell(
            modifier = modifier,
            accentColor = colorScheme.primary,
            coverAverageColor = coverAverageColor,
            backdrop = backdrop,
            content = content,
            overlay = overlay
        )
        NowPlayingStyle.Lyrics -> AppleMusicNowPlayingShell(
            modifier = modifier,
            accentColor = colorScheme.primary,
            coverAverageColor = coverAverageColor,
            backdrop = backdrop,
            content = content,
            overlay = overlay
        )
        NowPlayingStyle.Poster -> PosterNowPlayingShell(
            modifier = modifier,
            coverAverageColor = coverAverageColor,
            backdrop = backdrop,
            content = content,
            overlay = overlay
        )
        NowPlayingStyle.Timeline -> TimelineNowPlayingShell(modifier, colorScheme.primary, backdrop, overlay, content)
        NowPlayingStyle.Video, NowPlayingStyle.Ipod, NowPlayingStyle.Bedside,
        NowPlayingStyle.BedsideTiles, NowPlayingStyle.Module ->
            MochyAlignedShell(style, modifier, colorScheme.primary, backdrop, overlay, content)
    }
}

/** 沉浸背景下的深色打底，避免封面尚未解码时露出浅色页面。 */
private val ImmersiveBaseColor = Color(0xFF08080C)

/** 传统布局：完全跟随应用主题，不额外覆盖背景；沉浸取色时改为预模糊封面铺底。 */
@Composable
private fun ClassicNowPlayingShell(
    modifier: Modifier,
    backdrop: ImmersiveBackdrop?,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (backdrop != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ImmersiveBaseColor)
            )
            ImmersiveBackdropLayer(backdrop)
        } else if (!NeriDesign.isClean) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            )
        }
        Box(modifier = Modifier.fillMaxSize()) {
            content()
            overlay()
        }
    }
}

/** 强调风格：顶部铺一层强调色渐变，底部保持中性，封面与控件形成更强对比。 */
@Composable
private fun ExpressiveNowPlayingShell(
    modifier: Modifier,
    accentColor: Color,
    coverAverageColor: Int?,
    backdrop: ImmersiveBackdrop?,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (backdrop != null) {
            // 沉浸取色：直接用预模糊封面铺满，不再叠加平均色渐变，避免冲淡封面色彩结构
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ImmersiveBaseColor)
            )
            ImmersiveBackdropLayer(backdrop)
        } else {
            val gradient = Brush.linearGradient(
                colors = listOf(
                    accentColor.copy(alpha = 0.22f),
                    accentColor.copy(alpha = 0.08f),
                    Color.Transparent
                ),
                start = Offset.Zero,
                end = Offset(400f, 1200f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gradient)
            )
            // 封面取色叠加，让底色跟随当前歌曲变化
            NowPlayingCoverGradientBackground(coverAverageColor = coverAverageColor)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            content()
            overlay()
        }
    }
}

/** Apple Music 风格：深色渐变底，歌词与封面成为唯一视觉焦点。 */
@Composable
private fun AppleMusicNowPlayingShell(
    modifier: Modifier,
    accentColor: Color,
    coverAverageColor: Int?,
    backdrop: ImmersiveBackdrop?,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (backdrop != null) {
            // 沉浸取色：预模糊封面作为主背景，替换掉原本的深色渐变与平均色叠加
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ImmersiveBaseColor)
            )
            ImmersiveBackdropLayer(backdrop)
        } else {
            val gradient = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF0B0B0F),
                    accentColor.copy(alpha = 0.22f),
                    Color(0xFF08080C)
                ),
                start = Offset.Zero,
                end = Offset(600f, 1400f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gradient)
            )
            // 封面取色叠加，让底色跟随当前歌曲变化
            NowPlayingCoverGradientBackground(coverAverageColor = coverAverageColor)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            content()
            overlay()
        }
    }
}

/** 海报风格：封面色深底 + 底部压暗，封面本身成为整页海报。 */
@Composable
private fun PosterNowPlayingShell(
    modifier: Modifier,
    coverAverageColor: Int?,
    backdrop: ImmersiveBackdrop?,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (backdrop != null) {
            Box(Modifier.fillMaxSize().background(ImmersiveBaseColor))
            ImmersiveBackdropLayer(backdrop)
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF101014), Color(0xFF050507))
                    )
                )
            )
            NowPlayingCoverGradientBackground(coverAverageColor = coverAverageColor)
        }
        Box(modifier = Modifier.fillMaxSize()) { content(); overlay() }
    }
}

/** 时间线风格：中性底 + 左侧强调色细轨，呼应时间轴排布。 */
@Composable
private fun TimelineNowPlayingShell(
    modifier: Modifier,
    accentColor: Color,
    backdrop: ImmersiveBackdrop?,
    overlay: @Composable BoxScope.() -> Unit,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (backdrop != null) {
            Box(Modifier.fillMaxSize().background(ImmersiveBaseColor))
            ImmersiveBackdropLayer(backdrop)
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        colors = listOf(accentColor.copy(alpha = 0.14f), Color.Transparent),
                        start = Offset.Zero,
                        end = Offset(240f, 0f)
                    )
                )
            )
        }
        Box(modifier = Modifier.fillMaxSize()) { content(); overlay() }
    }
}

/**
 * 沉浸背景层：不透明预模糊封面铺满整屏，保留封面的大块色彩结构；
 * 上下边缘色向标题与底部控制区延伸，再叠一层上深下深的渐变遮罩保证文字可读。
 */
@Composable
private fun ImmersiveBackdropLayer(backdrop: ImmersiveBackdrop) {
    val blurredBitmap = remember(backdrop) {
        android.graphics.Bitmap.createBitmap(
            backdrop.blurredPixels,
            backdrop.width,
            backdrop.height,
            android.graphics.Bitmap.Config.ARGB_8888
        ).asImageBitmap()
    }
    val topColor = Color(backdrop.palette.topColor)
    val bottomColor = Color(backdrop.palette.bottomColor)
    val edgeBleed = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to topColor.copy(alpha = 0.58f),
            0.22f to Color.Transparent,
            0.70f to Color.Transparent,
            1.0f to bottomColor.copy(alpha = 0.56f)
        )
    )
    val scrim = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to Color.Black.copy(alpha = 0.40f),
            0.30f to Color.Black.copy(alpha = 0.08f),
            0.62f to Color.Black.copy(alpha = 0.14f),
            1.0f to Color.Black.copy(alpha = 0.58f)
        )
    )
    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = BitmapPainter(blurredBitmap),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(edgeBleed)
                .background(scrim)
        )
    }
}

/** Mochy 对齐样式外壳：独立重写的整页氛围层，内容与手势仍走拾光播放页。 */
@Composable
private fun MochyAlignedShell(style: NowPlayingStyle, modifier: Modifier, accentColor: Color, backdrop: ImmersiveBackdrop?, overlay: @Composable BoxScope.() -> Unit, content: @Composable () -> Unit) {
    val base = when(style){
        NowPlayingStyle.Video -> Brush.verticalGradient(listOf(Color.Black, Color(0xFF111827), Color.Black))
        NowPlayingStyle.Ipod -> Brush.verticalGradient(listOf(Color(0xFFF4F4F6), Color(0xFFC9CCD4), Color(0xFFE8E9ED)))
        NowPlayingStyle.Bedside, NowPlayingStyle.BedsideTiles -> Brush.verticalGradient(listOf(Color.Black, Color(0xFF09090B)))
        else -> Brush.linearGradient(listOf(accentColor.copy(.20f), Color.Transparent, accentColor.copy(.10f)))
    }
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(base))
        if (backdrop != null && style != NowPlayingStyle.Ipod) { Box(Modifier.fillMaxSize().background(ImmersiveBaseColor.copy(.55f))); ImmersiveBackdropLayer(backdrop) }
        when(style){
            NowPlayingStyle.Video -> Box(Modifier.align(Alignment.TopCenter).padding(top=72.dp).fillMaxWidth(.92f).height(210.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(.45f)))
            NowPlayingStyle.Ipod -> {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=54.dp).size(190.dp).clip(CircleShape).background(Color.White.copy(.72f)))
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom=118.dp).size(62.dp).clip(CircleShape).background(Color(0xFFD7DAE0)))
            }
            NowPlayingStyle.Bedside -> BedsideClock(Modifier.align(Alignment.TopCenter).padding(top=54.dp))
            NowPlayingStyle.BedsideTiles -> {
                Box(Modifier.align(Alignment.CenterStart).padding(start=14.dp).fillMaxWidth(.44f).height(430.dp).clip(RoundedCornerShape(28.dp)).background(Color.White.copy(.07f)))
                Box(Modifier.align(Alignment.CenterEnd).padding(end=14.dp).fillMaxWidth(.44f).height(430.dp).clip(RoundedCornerShape(28.dp)).background(accentColor.copy(.16f)))
                BedsideClock(Modifier.align(Alignment.TopCenter).padding(top=42.dp))
            }
            NowPlayingStyle.Module -> repeat(3){ i -> Box(Modifier.align(Alignment.TopCenter).offset(y=(86+i*150).dp).fillMaxWidth(.90f).height(128.dp).clip(RoundedCornerShape(26.dp)).background(Color.White.copy(.08f))) }
            else -> Unit
        }
        Box(Modifier.fillMaxSize()){ content(); overlay() }
    }
}
@Composable private fun BedsideClock(modifier: Modifier){
    var now by remember{mutableStateOf(Date())}
    LaunchedEffect(Unit){ while(true){ delay(1000); now=Date() } }
    Text(SimpleDateFormat("HH:mm",Locale.getDefault()).format(now),modifier=modifier,color=Color.White,fontSize=64.sp,fontWeight=FontWeight.Light)
}
