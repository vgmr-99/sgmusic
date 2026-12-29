package moe.ouom.neriplayer.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 构建纯图片分享 Intent。
 *
 * 不再附带 [Intent.EXTRA_TEXT]：微信等接收方在同时收到图片与文本时可能只取文本，
 * 导致用户看到分享出去的内容只有几行字。文字内容请走独立的文本分享入口。
 */
internal fun buildImageShareIntent(
    context: Context,
    uri: Uri,
    fileName: String,
    title: String? = null,
    mimeType: String = "image/png"
): Intent = Intent(Intent.ACTION_SEND).apply {
    type = mimeType
    putExtra(Intent.EXTRA_STREAM, uri)
    if (!title.isNullOrBlank()) {
        putExtra(Intent.EXTRA_TITLE, title)
    }
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    clipData = ClipData.newUri(context.contentResolver, fileName, uri)
}
