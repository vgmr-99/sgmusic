package moe.ouom.neriplayer.ui.screen.nowplaying.ipod

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.playback.queue.PlayerQueueDisplayItem

internal const val IpodBrowseListTag = "ipod_browse_list"
internal const val IpodClickWheelTag = "ipod_click_wheel"
internal const val IpodWheelCenterTag = "ipod_wheel_center"
internal const val IpodWheelMenuTag = "ipod_wheel_menu"
internal const val IpodBrowsePillTag = "ipod_browse_pill"

/**
 * iPod 样式的点击转盘浏览：上方队列列表 + 下方转盘。
 * 沿转盘环形拖动（旋转）滚动选中项，中心键播放选中歌曲，
 * MENU 返回播放页（收起为小药丸，点按重新展开），左右/下为上一首/下一首/播放暂停。
 */
@Composable
internal fun IpodClickWheelBrowse(
    items: List<PlayerQueueDisplayItem>,
    currentDisplayIndex: Int,
    isPlaying: Boolean,
    onPlayQueueIndex: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(true) }
    var selection by remember {
        mutableIntStateOf(initialClickWheelSelection(currentDisplayIndex, items.size))
    }
    LaunchedEffect(items.size) {
        selection = initialClickWheelSelection(selection, items.size)
    }
    if (!expanded) {
        IpodBrowsePill(onClick = { expanded = true }, modifier = modifier)
        return
    }
    Column(
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IpodBrowseList(items, selection, currentDisplayIndex) { index ->
            selection = index
            items.getOrNull(index)?.let { onPlayQueueIndex(it.queueIndex) }
        }
        Spacer(Modifier.height(14.dp))
        ClickWheel(
            isPlaying = isPlaying,
            onRotateSteps = { steps ->
                selection = moveClickWheelSelection(selection, steps, items.size)
            },
            onCenterSelect = {
                items.getOrNull(selection)?.let { onPlayQueueIndex(it.queueIndex) }
            },
            onMenuBack = { expanded = false },
            onPrevious = onPrevious,
            onNext = onNext,
            onTogglePlayPause = onTogglePlayPause
        )
    }
}

@Composable
private fun IpodBrowsePill(onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier = modifier
            .padding(bottom = 20.dp)
            .shadow(6.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.92f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .testTag(IpodBrowsePillTag)
    ) {
        Text(
            text = stringResource(CoreCommonR.string.ipod_browse_open),
            color = Color(0xFF3A3D46),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun IpodBrowseList(
    items: List<PlayerQueueDisplayItem>,
    selection: Int,
    currentDisplayIndex: Int,
    onItemClick: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selection) {
        if (selection in items.indices) listState.animateScrollToItem(selection)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(8.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF7F7F9))
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = stringResource(CoreCommonR.string.ipod_browse_title),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            color = Color(0xFF3A3D46),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        if (items.isEmpty()) {
            Text(
                text = stringResource(CoreCommonR.string.ipod_browse_empty),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = Color(0xFF7A7E8A),
                style = MaterialTheme.typography.bodyMedium
            )
            return@Column
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 216.dp)
                .testTag(IpodBrowseListTag)
        ) {
            itemsIndexed(items, key = { _, item -> item.queueIndex }) { index, item ->
                IpodBrowseRow(
                    title = item.song.name,
                    artist = item.song.artist,
                    selected = index == selection,
                    playing = index == currentDisplayIndex,
                    onClick = { onItemClick(index) }
                )
            }
        }
    }
}

@Composable
private fun IpodBrowseRow(
    title: String,
    artist: String,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) Color(0xFF2F6FDE) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (playing) "▶" else "",
            color = if (selected) Color.White else Color(0xFF2F6FDE),
            style = MaterialTheme.typography.labelMedium
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (selected) Color.White else Color(0xFF23252B),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (artist.isNotBlank()) {
                Text(
                    text = artist,
                    color = if (selected) Color.White.copy(alpha = 0.8f) else Color(0xFF7A7E8A),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ClickWheel(
    isPlaying: Boolean,
    onRotateSteps: (Int) -> Unit,
    onCenterSelect: () -> Unit,
    onMenuBack: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onTogglePlayPause: () -> Unit
) {
    val accumulator = remember { ClickWheelAccumulator() }
    Box(
        modifier = Modifier
            .size(232.dp)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.94f))
            .pointerInput(Unit) {
                var lastAngle: Float? = null
                detectDragGestures(
                    onDragStart = { offset ->
                        accumulator.reset()
                        lastAngle = clickWheelAngleDegrees(
                            offset.x, offset.y, size.width / 2f, size.height / 2f
                        )
                    },
                    onDragEnd = { lastAngle = null },
                    onDragCancel = { lastAngle = null }
                ) { change, _ ->
                    val angle = clickWheelAngleDegrees(
                        change.position.x, change.position.y, size.width / 2f, size.height / 2f
                    )
                    lastAngle?.let { previous ->
                        val steps = accumulator.accumulate(
                            clickWheelAngleDeltaDegrees(previous, angle)
                        )
                        if (steps != 0) onRotateSteps(steps)
                    }
                    lastAngle = angle
                    change.consume()
                }
            }
            .testTag(IpodClickWheelTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(CoreCommonR.string.ipod_wheel_menu),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onMenuBack)
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag(IpodWheelMenuTag),
            color = Color(0xFF7A7E8A),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        Icon(
            imageVector = Icons.Filled.SkipPrevious,
            contentDescription = stringResource(CoreCommonR.string.lyrics_previous),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 16.dp)
                .clip(CircleShape)
                .clickable(onClick = onPrevious)
                .padding(8.dp),
            tint = Color(0xFF7A7E8A)
        )
        Icon(
            imageVector = Icons.Filled.SkipNext,
            contentDescription = stringResource(CoreCommonR.string.lyrics_next),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .clip(CircleShape)
                .clickable(onClick = onNext)
                .padding(8.dp),
            tint = Color(0xFF7A7E8A)
        )
        Icon(
            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(
                if (isPlaying) CoreCommonR.string.lyrics_pause else CoreCommonR.string.lyrics_play
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .clip(CircleShape)
                .clickable(onClick = onTogglePlayPause)
                .padding(8.dp),
            tint = Color(0xFF7A7E8A)
        )
        Box(
            modifier = Modifier
                .size(92.dp)
                .clip(CircleShape)
                .background(Color(0xFFD7DAE0))
                .clickable(onClick = onCenterSelect)
                .testTag(IpodWheelCenterTag)
        )
    }
}
