package moe.ouom.neriplayer.ui.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.core.content.FileProvider
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.ouom.neriplayer.data.local.media.displayArtist
import moe.ouom.neriplayer.data.local.media.displayName
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.ui.feedback.startActivityOrShowUnavailable

/**
 * 生成分享视频 MP4 并调起系统分享（批次 C4）。
 * 画面：封面缓慢放大（Ken Burns）+ 歌名/歌手/歌词行 + 进度条动画，720x1280 竖屏。
 * 音频：仅当歌曲是本地文件且音轨为 AAC 时复制 10 秒片段；否则无声。
 * 任何失败回退到图片分享卡片，保证分享动作不落空。
 */
internal suspend fun shareSongShareVideo(
    context: Context,
    song: SongItem,
    coverUrl: String?,
    shareUrl: String?,
    lyricLine: String? = null
): Result<Unit> {
    return try {
        val file = createSongShareVideoFile(context, song, coverUrl, lyricLine)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = buildImageShareIntent(
            context = context,
            uri = uri,
            fileName = file.name,
            title = song.displayName(),
            mimeType = "video/mp4"
        )
        context.startActivityOrShowUnavailable(Intent.createChooser(sendIntent, null))
        Result.success(Unit)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        // 编码器在部分机型上不可用：回退图片卡片
        shareSongShareCard(context, song, coverUrl, shareUrl)
    }
}

internal suspend fun createSongShareVideoFile(
    context: Context,
    song: SongItem,
    coverUrl: String?,
    lyricLine: String? = null
): File = withContext(Dispatchers.IO) {
    val appContext = context.applicationContext
    val dir = File(appContext.cacheDir, "song_share_videos").apply {
        if (!exists()) mkdirs()
    }
    val safeId = song.id.toString()
        .map { ch -> if (ch.isLetterOrDigit() || ch == '-' || ch == '_') ch else '_' }
        .joinToString("").take(48).ifBlank { "song" }
    val outputFile = File(dir, "neriplayer-song-$safeId-${System.currentTimeMillis()}.mp4")
    val coverBitmap = loadShareCardCoverBitmap(appContext, coverUrl)
    try {
        encodeShareVideo(
            outputFile = outputFile,
            song = song,
            coverBitmap = coverBitmap,
            lyricLine = ShareVideoPolicy.displayLyricLine(
                lyricLine ?: song.matchedLyric?.lineSequence()?.firstOrNull { it.isNotBlank() }
            )
        )
    } finally {
        coverBitmap?.recycle()
    }
    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)
        ?.forEach { it.delete() }
    outputFile
}

private fun encodeShareVideo(
    outputFile: File,
    song: SongItem,
    coverBitmap: Bitmap?,
    lyricLine: String
) {
    val width = ShareVideoPolicy.WIDTH
    val height = ShareVideoPolicy.HEIGHT
    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
    format.setInteger(
        MediaFormat.KEY_COLOR_FORMAT,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
    )
    format.setInteger(MediaFormat.KEY_BIT_RATE, ShareVideoPolicy.BIT_RATE)
    format.setInteger(MediaFormat.KEY_FRAME_RATE, ShareVideoPolicy.FRAME_RATE)
    format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)

    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    val inputSurface = codec.createInputSurface()
    codec.start()

    val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var videoTrackIndex = -1
    var audioTrackIndex = -1
    var muxerStarted = false

    // 本地 AAC 音轨预备（失败就无声，不影响视频）
    val audioSource = prepareLocalAudioTrack(song)
    val bufferInfo = MediaCodec.BufferInfo()
    try {
        val totalFrames = ShareVideoPolicy.frameCount()
        val frameDurationUs = 1_000_000L / ShareVideoPolicy.FRAME_RATE
        for (frame in 0 until totalFrames) {
            val canvas = inputSurface.lockCanvas(null)
            try {
                drawShareVideoFrame(
                    canvas = canvas,
                    song = song,
                    coverBitmap = coverBitmap,
                    lyricLine = lyricLine,
                    progress = frame.toFloat() / totalFrames
                )
            } finally {
                inputSurface.unlockCanvasAndPost(canvas)
            }
            drainEncoder(
                codec = codec,
                bufferInfo = bufferInfo,
                muxer = muxer,
                videoTrackIndex = { videoTrackIndex },
                onFormatChanged = { newFormat ->
                    videoTrackIndex = muxer.addTrack(newFormat)
                    audioSource?.let { source ->
                        audioTrackIndex = muxer.addTrack(source.format)
                    }
                    muxer.start()
                    muxerStarted = true
                },
                endOfStream = false,
                muxerStarted = { muxerStarted }
            )
            // 按帧率节流，避免编码器队列堆积
            Thread.sleep(frameDurationUs / 1000)
        }
        codec.signalEndOfInputStream()
        drainEncoder(
            codec = codec,
            bufferInfo = bufferInfo,
            muxer = muxer,
            videoTrackIndex = { videoTrackIndex },
            onFormatChanged = { newFormat ->
                if (!muxerStarted) {
                    videoTrackIndex = muxer.addTrack(newFormat)
                    audioSource?.let { source ->
                        audioTrackIndex = muxer.addTrack(source.format)
                    }
                    muxer.start()
                    muxerStarted = true
                }
            },
            endOfStream = true,
            muxerStarted = { muxerStarted }
        )
        if (muxerStarted && audioSource != null && audioTrackIndex >= 0) {
            copyAudioClip(audioSource, muxer, audioTrackIndex, song)
        }
    } finally {
        runCatching { codec.stop() }
        codec.release()
        inputSurface.release()
        audioSource?.extractor?.release()
        if (muxerStarted) runCatching { muxer.stop() }
        muxer.release()
    }
    check(outputFile.length() > 0L) { "share video encode produced empty file" }
}

private class LocalAudioSource(
    val extractor: MediaExtractor,
    val format: MediaFormat,
    val trackIndex: Int
)

private fun prepareLocalAudioTrack(song: SongItem): LocalAudioSource? {
    val path = song.localFilePath?.takeIf { it.isNotBlank() } ?: return null
    val file = File(path)
    if (!file.exists()) return null
    return runCatching {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        var found: LocalAudioSource? = null
        for (index in 0 until extractor.trackCount) {
            val trackFormat = extractor.getTrackFormat(index)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
            if (ShareVideoPolicy.canMuxAudioMime(mime)) {
                extractor.selectTrack(index)
                found = LocalAudioSource(extractor, trackFormat, index)
                break
            }
        }
        if (found == null) extractor.release()
        found
    }.getOrNull()
}

private fun copyAudioClip(
    source: LocalAudioSource,
    muxer: MediaMuxer,
    muxerTrackIndex: Int,
    song: SongItem
) {
    runCatching {
        val startMs = ShareVideoPolicy.clipStartMs(song.durationMs)
        source.extractor.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buffer = ByteBuffer.allocate(256 * 1024)
        val info = MediaCodec.BufferInfo()
        val endUs = (startMs + ShareVideoPolicy.DURATION_MS) * 1000
        while (true) {
            val sampleTimeUs = source.extractor.sampleTime
            if (sampleTimeUs < 0 || sampleTimeUs > endUs) break
            buffer.clear()
            val size = source.extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = (sampleTimeUs - startMs * 1000).coerceAtLeast(0L)
            info.flags = if (source.extractor.sampleFlags and
                MediaExtractor.SAMPLE_FLAG_SYNC != 0
            ) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
            muxer.writeSampleData(muxerTrackIndex, buffer, info)
            if (!source.extractor.advance()) break
        }
    }
}

private fun drainEncoder(
    codec: MediaCodec,
    bufferInfo: MediaCodec.BufferInfo,
    muxer: MediaMuxer,
    videoTrackIndex: () -> Int,
    onFormatChanged: (MediaFormat) -> Unit,
    endOfStream: Boolean,
    muxerStarted: () -> Boolean
) {
    while (true) {
        val outputIndex = codec.dequeueOutputBuffer(
            bufferInfo,
            if (endOfStream) 10_000L else 0L
        )
        when {
            outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                if (!endOfStream) return
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                onFormatChanged(codec.outputFormat)
            }
            outputIndex >= 0 -> {
                val encodedData = codec.getOutputBuffer(outputIndex)
                if (encodedData != null && muxerStarted() &&
                    bufferInfo.size > 0 &&
                    bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                ) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    muxer.writeSampleData(videoTrackIndex(), encodedData, bufferInfo)
                }
                val isEos = bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(outputIndex, false)
                if (isEos) return
                if (!endOfStream) return
            }
            else -> return
        }
    }
}

private fun drawShareVideoFrame(
    canvas: Canvas,
    song: SongItem,
    coverBitmap: Bitmap?,
    lyricLine: String,
    progress: Float
) {
    val width = ShareVideoPolicy.WIDTH.toFloat()
    val height = ShareVideoPolicy.HEIGHT.toFloat()
    canvas.drawColor(Color.rgb(18, 18, 22))

    // 封面：居中正方形，缓慢放大
    val coverSize = width * 0.82f * (1f + 0.06f * progress)
    val coverLeft = (width - coverSize) / 2f
    val coverTop = height * 0.14f
    val coverRect = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
    if (coverBitmap != null) {
        val srcSize = minOf(coverBitmap.width, coverBitmap.height)
        val src = Rect(
            (coverBitmap.width - srcSize) / 2,
            (coverBitmap.height - srcSize) / 2,
            (coverBitmap.width + srcSize) / 2,
            (coverBitmap.height + srcSize) / 2
        )
        canvas.drawBitmap(coverBitmap, src, coverRect, Paint(Paint.FILTER_BITMAP_FLAG))
    } else {
        val paint = Paint().apply { color = Color.rgb(52, 52, 64) }
        canvas.drawRoundRect(coverRect, 24f, 24f, paint)
    }

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
    }
    textPaint.textSize = 52f
    textPaint.isFakeBoldText = true
    canvas.drawText(
        ellipsize(song.displayName(), 18),
        width / 2f,
        coverTop + coverSize + 110f,
        textPaint
    )
    textPaint.textSize = 38f
    textPaint.isFakeBoldText = false
    textPaint.color = Color.rgb(190, 190, 200)
    canvas.drawText(
        ellipsize(song.displayArtist(), 24),
        width / 2f,
        coverTop + coverSize + 170f,
        textPaint
    )
    if (lyricLine.isNotBlank()) {
        textPaint.textSize = 40f
        textPaint.color = Color.rgb(240, 220, 160)
        canvas.drawText(
            lyricLine,
            width / 2f,
            coverTop + coverSize + 260f,
            textPaint
        )
    }

    // 进度条
    val barLeft = width * 0.1f
    val barRight = width * 0.9f
    val barY = height * 0.92f
    val trackPaint = Paint().apply { color = Color.rgb(70, 70, 82) }
    canvas.drawRoundRect(RectF(barLeft, barY, barRight, barY + 8f), 4f, 4f, trackPaint)
    val fillPaint = Paint().apply { color = Color.WHITE }
    canvas.drawRoundRect(
        RectF(barLeft, barY, barLeft + (barRight - barLeft) * progress, barY + 8f),
        4f, 4f, fillPaint
    )
}

private fun ellipsize(text: String, maxChars: Int): String =
    if (text.length <= maxChars) text else text.take(maxChars - 1) + "…"
