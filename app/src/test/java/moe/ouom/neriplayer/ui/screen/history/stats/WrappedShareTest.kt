package moe.ouom.neriplayer.ui.screen.history.stats

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import moe.ouom.neriplayer.ui.share.buildImageShareIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import moe.ouom.neriplayer.R as AppR

@RunWith(AndroidJUnit4::class)
class WrappedShareTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `wrapped card cache directory is configured for the file provider`() {
        val parser = context.resources.getXml(AppR.xml.file_paths)
        val roots = mutableListOf<Triple<String, String, String>>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                roots += Triple(
                    parser.name,
                    parser.getAttributeValue(null, "name").orEmpty(),
                    parser.getAttributeValue(null, "path").orEmpty()
                )
            }
            event = parser.next()
        }

        assertTrue(
            "wrapped_share_cards must be exposed through FileProvider",
            Triple("cache-path", "wrapped_share_cards", "wrapped_share_cards/") in roots
        )
        assertTrue(
            "lyric_share_cards must stay exposed through FileProvider",
            Triple("cache-path", "lyric_share_cards", "lyric_share_cards/") in roots
        )
    }

    @Test
    fun `image share intent carries only the image stream`() {
        val uri = Uri.parse("content://moe.ouom.neriplayer.fileprovider/wrapped_share_cards/card.png")
        val intent = buildImageShareIntent(
            context = context,
            uri = uri,
            fileName = "card.png",
            title = "Listening Recap"
        )

        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("image/png", intent.type)
        @Suppress("DEPRECATION")
        assertEquals(uri, intent.getParcelableExtra(Intent.EXTRA_STREAM))
        assertNull(intent.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("Listening Recap", intent.getStringExtra(Intent.EXTRA_TITLE))
        assertNotNull(intent.clipData)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun `wrapped card cache pruning only removes old files beyond retention`() {
        val files = listOf(
            file("new", 10_000L),
            file("kept", 9_500L),
            file("old", 1_000L)
        )
        try {
            val deleted = wrappedShareCardFilesToDelete(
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
    fun `wrapped card cache pruning skips recent files that may still be shared`() {
        val files = listOf(
            file("new", 10_000L),
            file("recent", 9_900L),
            file("newer", 9_500L)
        )
        try {
            val deleted = wrappedShareCardFilesToDelete(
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
        return File.createTempFile("wrapped-$name-", ".png").apply {
            check(setLastModified(modifiedAt))
        }
    }
}
