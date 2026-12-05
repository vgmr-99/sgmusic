package moe.ouom.neriplayer.ui.screen.tab.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import moe.ouom.neriplayer.common.R as CoreCommonR

/**
 * 媒体库「歌单导入」弹窗：粘贴各大平台歌单链接。
 *
 * [onImport] 返回导入成功的歌曲数；失败时抛异常，弹窗内展示错误信息。
 * [onImported] 导入成功后回调（关闭弹窗 + 切到本地歌单分类 + 提示）。
 */
@Composable
internal fun PlaylistImportDialog(
    onDismiss: () -> Unit,
    onImport: suspend (String) -> Int,
    onImported: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    var linkText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val failedHint = stringResource(CoreCommonR.string.link_playlist_import_failed, "")

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(stringResource(CoreCommonR.string.link_playlist_import_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(CoreCommonR.string.link_playlist_import_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = linkText,
                    onValueChange = { linkText = it; errorText = null },
                    label = { Text(stringResource(CoreCommonR.string.explore_link_input_label)) },
                    placeholder = { Text(stringResource(CoreCommonR.string.link_playlist_import_hint)) },
                    singleLine = false,
                    maxLines = 4,
                    enabled = !loading,
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )
                errorText?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (loading) {
                    Text(
                        text = stringResource(CoreCommonR.string.link_playlist_import_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    CircularProgressIndicator()
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !loading && linkText.isNotBlank(),
                onClick = {
                    loading = true
                    errorText = null
                    val input = linkText
                    scope.launch {
                        try {
                            val count = onImport(input)
                            loading = false
                            onImported(count)
                        } catch (e: Exception) {
                            loading = false
                            errorText = e.message ?: failedHint
                        }
                    }
                }
            ) {
                Text(stringResource(CoreCommonR.string.link_playlist_import_action))
            }
        },
        dismissButton = {
            TextButton(enabled = !loading, onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
