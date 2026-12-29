package moe.ouom.neriplayer.ui.share

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.data.model.SongItem
import moe.ouom.neriplayer.data.model.settings.appearance.ShareCardStyle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SongShareCardTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun tearDown() {
        File(context.cacheDir, SongShareCardCacheDirName).deleteRecursively()
    }

    private fun song(
        album: String = "Album",
        durationMs: Long = 225_000L
    ) = SongItem(
        id = 42L,
        name = "Share Song",
        artist = "Share Artist",
        album = album,
        albumId = 0L,
        durationMs = durationMs,
        coverUrl = null
    )

    private fun content(url: String? = "https://music.163.com/#/song?id=42") = SongShareCardContent(
        title = "Share Song",
        artist = "Share Artist",
        meta = "Album · 3:45",
        brand = "Timbre",
        shareUrl = url,
        scanHint = "Scan to listen"
    )

    @Test
    fun `duration formats minutes and hours`() {
        assertEquals("", formatSongShareDuration(0L))
        assertEquals("0:05", formatSongShareDuration(5_000L))
        assertEquals("3:45", formatSongShareDuration(225_000L))
        assertEquals("1:02:03", formatSongShareDuration(3_723_000L))
    }

    @Test
    fun `content builder gathers title artist meta and localized brand`() {
        val built = buildSongShareCardContent(
            context = context,
            song = song(),
            shareUrl = " https://music.163.com/#/song?id=42 "
        )

        assertEquals("Share Song", built.title)
        assertEquals("Share Artist", built.artist)
        assertEquals("Album · 3:45", built.meta)
        assertEquals("https://music.163.com/#/song?id=42", built.shareUrl)
        assertEquals(context.getString(CoreCommonR.string.app_name), built.brand)
        assertEquals(context.getString(CoreCommonR.string.song_share_scan_hint), built.scanHint)
    }

    @Test
    fun `content builder omits missing album duration and blank link`() {
        val built = buildSongShareCardContent(
            context = context,
            song = song(album = " ", durationMs = 0L),
            shareUrl = "   "
        )

        assertTrue(built.meta.isEmpty())
        assertNull(built.shareUrl)
    }

    @Test
    fun `card renders full size with and without cover and link`() {
        val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 40, 90))
        }
        try {
            for (coverBitmap in listOf(cover, null)) {
                for (url in listOf("https://music.163.com/#/song?id=42", null)) {
                    val card = drawSongShareCard(content(url), coverBitmap, null)
                    try {
                        assertEquals(SongShareCardWidthPx, card.width)
                        assertEquals(SongShareCardHeightPx, card.height)
                        val sampled = mutableSetOf<Int>()
                        var opaque = false
                        var y = 0
                        while (y < card.height) {
                            var x = 0
                            while (x < card.width) {
                                val pixel = card.getPixel(x, y)
                                if (Color.alpha(pixel) == 255) opaque = true
                                sampled += pixel
                                x += 17
                            }
                            y += 17
                        }
                        assertTrue("card must be opaque", opaque)
                        assertTrue("card must not be a flat color", sampled.size > 8)
                    } finally {
                        recycleBitmap(card)
                    }
                }
            }
        } finally {
            cover.recycle()
        }
    }

    @Test
    fun `each style uses its own scan hint and renders differently`() {
        val hints = ShareCardStyle.entries.associateWith { style ->
            buildSongShareCardContent(context, song(), shareUrl = null, style = style).scanHint
        }
        assertEquals(ShareCardStyle.entries.size, hints.values.toSet().size)
        assertEquals(context.getString(CoreCommonR.string.song_share_scan_hint), hints[ShareCardStyle.COVER])

        val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 40, 90))
        }
        try {
            val samples = ShareCardStyle.entries.associateWith { style ->
                val card = drawSongShareCard(
                    content = content("https://music.163.com/#/song?id=42").copy(
                        scanHint = hints.getValue(style)
                    ),
                    coverBitmap = cover,
                    appIconBitmap = null,
                    style = style
                )
                try {
                    assertEquals(SongShareCardWidthPx, card.width)
                    assertEquals(SongShareCardHeightPx, card.height)
                    listOf(
                        card.getPixel(540, 40),
                        card.getPixel(540, 200),
                        card.getPixel(540, 1300)
                    )
                } finally {
                    recycleBitmap(card)
                }
            }
            assertEquals(
                "every style should tint its backdrop differently",
                ShareCardStyle.entries.size,
                samples.values.toSet().size
            )
        } finally {
            cover.recycle()
        }
    }

    @Test
    fun `style storage round trips and falls back to cover`() {
        ShareCardStyle.entries.forEach { style ->
            assertEquals(style, ShareCardStyle.fromStorage(style.storageValue))
        }
        assertEquals(ShareCardStyle.COVER, ShareCardStyle.fromStorage(null))
        assertEquals(ShareCardStyle.COVER, ShareCardStyle.fromStorage("unknown"))
    }

    @Test
    fun `qr bitmap contains dark modules and rejects blank input`() {
        assertNull(renderQrCodeBitmap("   "))

        val qr = renderQrCodeBitmap("https://music.163.com/#/song?id=42", 256)
        assertNotNull(qr)
        qr!!
        val pixels = IntArray(qr.width * qr.height)
        qr.getPixels(pixels, 0, qr.width, 0, 0, qr.width, qr.height)
        assertTrue(pixels.any { it == Color.BLACK })
        assertTrue(pixels.any { it == Color.WHITE })
    }

    @Test
    fun `song card file is written into the share cache directory`() = runBlocking {
        val file = createSongShareCardFile(
            context = context,
            song = song(),
            coverUrl = null,
            shareUrl = "https://music.163.com/#/song?id=42"
        )

        assertTrue(file.exists())
        assertEquals(SongShareCardCacheDirName, file.parentFile?.name)
        assertEquals("png", file.extension)
        assertTrue(file.length() > 0L)
    }

    @Test
    fun `cache pruning removes only old files beyond retention count`() {
        val files = listOf(
            file("new", 10_000L),
            file("kept", 9_500L),
            file("old", 1_000L)
        )

        try {
            val deleted = songShareCardFilesToDelete(
                files = files,
                nowMs = 10_000L,
                maxFiles = 2,
                minAgeMs = 2_000L
            )

            assertEquals(listOf(files[2]), deleted)
        } finally {
            files.forEach(File::delete)
        }
    }

    @Test
    fun `cache pruning skips files that may still be referenced`() {
        val files = listOf(
            file("new", 10_000L),
            file("recent", 9_900L),
            file("newer", 9_500L)
        )

        try {
            val deleted = songShareCardFilesToDelete(
                files = files,
                nowMs = 10_000L,
                maxFiles = 2,
                minAgeMs = 2_000L
            )

            assertEquals(emptyList<File>(), deleted)
        } finally {
            files.forEach(File::delete)
        }
    }

    private fun file(name: String, modifiedAt: Long): File {
        return File.createTempFile("song-$name-", ".png").apply {
            check(setLastModified(modifiedAt))
        }
    }
}
