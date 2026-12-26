package moe.ouom.neriplayer.ui.screen.nowplaying

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxWidth
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.local.media.displayArtist
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.ui.component.playback.NowPlayingSongTitle

internal data class NowPlayingTrackDisplay(
    val name: String?,
    val artist: String?
)

internal fun resolveNowPlayingTrackDisplay(song: SongItem?): NowPlayingTrackDisplay =
    NowPlayingTrackDisplay(song?.displayName(), song?.displayArtist())

internal data class NowPlayingTrackIdentityPresentation(
    val titleStyle: TextStyle,
    val artistStyle: TextStyle,
    val horizontalAlignment: Alignment.Horizontal,
    val modifier: Modifier
)

internal enum class NowPlayingTrackIdentityLayout {
    Expanded,
    Compact,
    LargeCover
}

internal fun resolveNowPlayingTrackIdentityPresentation(
    layout: NowPlayingTrackIdentityLayout,
    typography: Typography
): NowPlayingTrackIdentityPresentation = when (layout) {
    // 三套播放页模板的标题一律居中：容器撑满宽度 + 居中对齐，
    // 长标题/长歌手名再叠加 textAlign=Center，避免溢出时又贴回左边。
    NowPlayingTrackIdentityLayout.Compact -> NowPlayingTrackIdentityPresentation(
        typography.titleLarge, typography.bodyMedium, Alignment.CenterHorizontally, Modifier.fillMaxWidth()
    )
    NowPlayingTrackIdentityLayout.Expanded -> NowPlayingTrackIdentityPresentation(
        typography.headlineSmall, typography.bodyLarge, Alignment.CenterHorizontally, Modifier.fillMaxWidth()
    )
    NowPlayingTrackIdentityLayout.LargeCover -> NowPlayingTrackIdentityPresentation(
        typography.headlineMedium,
        typography.titleMedium.copy(fontWeight = FontWeight.Normal),
        Alignment.CenterHorizontally,
        Modifier.fillMaxWidth()
    )
}

internal class NowPlayingTrackIdentityOwner {
    private data class CopyContext(val clipboard: Clipboard, val scope: CoroutineScope)

    private var copyContext: CopyContext? = null
    var showNameMenu by mutableStateOf(false)
        private set
    var showArtistMenu by mutableStateOf(false)
        private set

    val openArtistMenuAction: () -> Unit = { openArtistMenu() }
    val closeArtistMenuAction: () -> Unit = { closeArtistMenu() }

    fun bindCopyContext(clipboard: Clipboard, scope: CoroutineScope) {
        copyContext = CopyContext(clipboard, scope)
    }

    fun openNameMenu() { showNameMenu = true }
    fun closeNameMenu() { showNameMenu = false }
    fun openArtistMenu() { showArtistMenu = true }
    fun closeArtistMenu() { showArtistMenu = false }

    fun copyName(text: String?) {
        copyContext?.let { copyNowPlayingText(text, it.clipboard, it.scope) }
        closeNameMenu()
    }

    fun copyArtist(text: String?) {
        copyContext?.let { copyNowPlayingText(text, it.clipboard, it.scope) }
        closeArtistMenu()
    }

    fun artistCopyAction(text: String?): () -> Unit = { copyArtist(text) }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun NowPlayingTrackIdentity(
    display: NowPlayingTrackDisplay,
    visible: Boolean,
    marqueeEnabled: Boolean,
    titleColor: Color,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onArtistClick: () -> Unit,
    onTitleClick: () -> Unit,
    onSwitchPlatform: (() -> Unit)?,
    layout: NowPlayingTrackIdentityLayout
) {
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val owner = remember { NowPlayingTrackIdentityOwner() }
    owner.bindCopyContext(clipboard, clipboardScope)
    val presentation = resolveNowPlayingTrackIdentityPresentation(layout, MaterialTheme.typography)
    AnimatedVisibility(
        visible = visible,
        modifier = presentation.modifier,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 400, delayMillis = 150),
            initialOffsetY = { it / 4 }
        ) + fadeIn(animationSpec = tween(durationMillis = 400, delayMillis = 150))
    ) {
        Column(horizontalAlignment = presentation.horizontalAlignment) {
            NowPlayingTrackTitle(
                display.name, marqueeEnabled, titleColor, owner, presentation.titleStyle,
                onTitleClick, onSwitchPlatform
            )
            NowPlayingTrackArtist(
                display.artist, sharedTransitionScope, animatedVisibilityScope,
                onArtistClick, owner, presentation.artistStyle
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingTrackTitle(
    displayName: String?,
    marqueeEnabled: Boolean,
    titleColor: Color,
    owner: NowPlayingTrackIdentityOwner,
    titleStyle: TextStyle,
    onTitleClick: () -> Unit,
    onSwitchPlatform: (() -> Unit)?
) {
    BoxWithConstraints(contentAlignment = Alignment.Center) {
        MochiBlurCrossfade(
            targetState = displayName.orEmpty(),
            modifier = Modifier.widthIn(max = maxWidth),
            contentAlignment = Alignment.Center
        ) { title ->
            NowPlayingSongTitle(
                text = title,
                marqueeEnabled = marqueeEnabled,
                style = titleStyle,
                color = titleColor,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(max = maxWidth)
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(onClick = onTitleClick, onLongClick = owner::openNameMenu)
            )
        }
        DropdownMenu(
            expanded = owner.showNameMenu,
            onDismissRequest = owner::closeNameMenu
        ) {
            if (onSwitchPlatform != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(CoreCommonR.string.nowplaying_switch_platform_action)) },
                    onClick = {
                        owner.closeNameMenu()
                        onSwitchPlatform()
                    }
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(CoreCommonR.string.action_copy_song_name)) },
                onClick = { owner.copyName(displayName) }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun NowPlayingTrackArtist(
    displayArtist: String?,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onArtistClick: () -> Unit,
    owner: NowPlayingTrackIdentityOwner,
    artistStyle: TextStyle
) {
    Box(contentAlignment = Alignment.Center) {
        Text(
            text = displayArtist.orEmpty(),
            style = artistStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .nowPlayingArtistSharedModifier(sharedTransitionScope, animatedVisibilityScope)
                .clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = onArtistClick, onLongClick = owner.openArtistMenuAction)
        )
        NowPlayingArtistCopyMenu(displayArtist, owner)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.nowPlayingArtistSharedModifier(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope
): Modifier = with(sharedTransitionScope) {
    this@nowPlayingArtistSharedModifier.sharedElement(
        rememberSharedContentState(key = NowPlayingLyricsSharedTransitionElement.ARTIST.key),
        boundsTransform = LocalNowPlayingLyricsBoundsTransform.current,
        animatedVisibilityScope = animatedVisibilityScope
    )
}

@Composable
private fun NowPlayingArtistCopyMenu(
    displayArtist: String?,
    owner: NowPlayingTrackIdentityOwner
) {
    DropdownMenu(
        expanded = owner.showArtistMenu,
        onDismissRequest = owner.closeArtistMenuAction
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(CoreCommonR.string.action_copy_artist)) },
            onClick = owner.artistCopyAction(displayArtist)
        )
    }
}

private fun copyNowPlayingText(text: String?, clipboard: Clipboard, scope: CoroutineScope) {
    if (text == null) return
    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("text", text))) }
}
