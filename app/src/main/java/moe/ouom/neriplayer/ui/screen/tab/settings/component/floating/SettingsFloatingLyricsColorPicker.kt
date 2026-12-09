package moe.ouom.neriplayer.ui.screen.tab.settings.component.floating

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.ExpandLess
import moe.ouom.neriplayer.ui.settings.FloatingLyricsRowHue
import moe.ouom.neriplayer.ui.settings.SettingRowIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.ui.component.settings.ThemeColorPicker

private data class FloatingLyricsColorOption(
    val hex: String,
    val labelRes: Int,
    val color: Color
)

private val FloatingLyricsColorOptions = listOf(
    FloatingLyricsColorOption("FFFFFF", CoreCommonR.string.settings_floating_lyrics_color_white, Color(0xFFFFFFFF)),
    FloatingLyricsColorOption("000000", CoreCommonR.string.settings_floating_lyrics_color_black, Color(0xFF000000)),
    FloatingLyricsColorOption("FF5A64", CoreCommonR.string.settings_floating_lyrics_color_red, Color(0xFFFF5A64)),
    FloatingLyricsColorOption("FF9F1C", CoreCommonR.string.settings_floating_lyrics_color_orange, Color(0xFFFF9F1C)),
    FloatingLyricsColorOption("FFE566", CoreCommonR.string.settings_floating_lyrics_color_yellow, Color(0xFFFFE566)),
    FloatingLyricsColorOption("57C46A", CoreCommonR.string.settings_floating_lyrics_color_green, Color(0xFF57C46A)),
    FloatingLyricsColorOption("24C6DC", CoreCommonR.string.settings_floating_lyrics_color_cyan, Color(0xFF24C6DC)),
    FloatingLyricsColorOption("4C9BFF", CoreCommonR.string.settings_floating_lyrics_color_blue, Color(0xFF4C9BFF)),
    FloatingLyricsColorOption("A66CFF", CoreCommonR.string.settings_floating_lyrics_color_purple, Color(0xFFA66CFF)),
    FloatingLyricsColorOption("FF6CA8", CoreCommonR.string.settings_floating_lyrics_color_pink, Color(0xFFFF6CA8))
)

private val CustomSwatchRingColors = listOf(
    Color(0xFFFF5A64),
    Color(0xFFFF9F1C),
    Color(0xFFFFE566),
    Color(0xFF57C46A),
    Color(0xFF24C6DC),
    Color(0xFF4C9BFF),
    Color(0xFFA66CFF),
    Color(0xFFFF6CA8)
)

/**
 * 只做格式归一，不做默认值回退。
 *
 * 阴影/描边色的默认值不是白色，用带默认值的归一函数会把用户设置悄悄改掉，
 * 所以这里非法值直接返回 null，由调用方决定怎么处理。
 */
private fun normalizeLyricsColorHex(value: String?): String? {
    val normalized = value
        ?.trim()
        ?.removePrefix("#")
        ?.uppercase(Locale.ROOT)
        .orEmpty()
    return normalized.takeIf { candidate ->
        candidate.length == 6 && candidate.all { ch -> ch.isDigit() || ch in 'A'..'F' }
    }
}

private fun lyricsHexToColor(hex: String): Color = Color(
    red = hex.substring(0, 2).toInt(16) / 255f,
    green = hex.substring(2, 4).toInt(16) / 255f,
    blue = hex.substring(4, 6).toInt(16) / 255f
)

/**
 * 歌词颜色选择器：预设色板 + 自定义调色盘。
 *
 * 悬浮歌词的「歌词颜色」「阴影/描边颜色」和外部歌词（小米超级小岛）的「自定义颜色」
 * 都复用这一个组件，所以调色盘加在这里，三处同时生效。
 */
@Composable
internal fun FloatingLyricsColorPicker(
    titleRes: Int,
    icon: ImageVector,
    selectedColorHex: String,
    onColorSelected: (String) -> Unit
) {
    val title = stringResource(titleRes)
    val normalizedSelected = normalizeLyricsColorHex(selectedColorHex)
    var paletteExpanded by remember { mutableStateOf(false) }
    // 打开调色盘时锁定初始色：之后外部偏好变化不再回灌，
    // 否则拖动滑块时 ThemeColorPicker 的 remember(initialHex) 会把状态重置。
    var paletteInitialHex by remember { mutableStateOf("FFFFFF") }
    ListItem(
        leadingContent = {
            SettingRowIcon(
                key = null,
                fallbackHue = FloatingLyricsRowHue,
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.onSurface
            )
        },
        headlineContent = { Text(title) },
        supportingContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FloatingLyricsColorOptions.chunked(5).forEach { rowOptions ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowOptions.forEach { option ->
                            FloatingLyricsColorSwatch(
                                option = option,
                                selected = normalizedSelected == option.hex,
                                onClick = { onColorSelected(option.hex) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                FloatingLyricsCustomColorRow(
                    selectedHex = normalizedSelected,
                    expanded = paletteExpanded,
                    onToggle = {
                        if (!paletteExpanded) {
                            paletteInitialHex = normalizedSelected ?: "FFFFFF"
                        }
                        paletteExpanded = !paletteExpanded
                    }
                )
                if (paletteExpanded) {
                    ThemeColorPicker(
                        onColorChanged = { hex ->
                            normalizeLyricsColorHex(hex)?.let(onColorSelected)
                        },
                        initialHex = paletteInitialHex
                    )
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
    )
}

@Composable
private fun FloatingLyricsCustomColorRow(
    selectedHex: String?,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val isPreset = FloatingLyricsColorOptions.any { it.hex == selectedHex }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    Brush.sweepGradient(CustomSwatchRingColors + CustomSwatchRingColors.first())
                )
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(
                        selectedHex?.let { lyricsHexToColor(it) }
                            ?: MaterialTheme.colorScheme.surfaceVariant
                    )
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(CoreCommonR.string.settings_floating_lyrics_custom_color),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (selectedHex != null && !isPreset) {
                    "#$selectedHex"
                } else {
                    stringResource(CoreCommonR.string.settings_floating_lyrics_custom_palette)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.Colorize,
            contentDescription = stringResource(CoreCommonR.string.settings_floating_lyrics_custom_palette),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FloatingLyricsColorSwatch(
    option: FloatingLyricsColorOption,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(option.color)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = borderColor,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Text(
                    text = "✓",
                    color = if (option.hex == "000000") Color.White else Color.Black,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Text(
            text = stringResource(option.labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
