package moe.ouom.neriplayer.testing

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimbreInstrumentationArgumentsTest {
    @Test
    fun additionalExclusionPreservesExistingFiltersAndOriginalArguments() {
        val original = Bundle().apply {
            putString("notClass", "example.ExternalLyricsTest")
            putString("neriplayerAdditionalExcludedClass", "example.RotationTest")
            putString("neriplayerAdditionalExcludedClass2", "example.GlassTest")
            putString("numShards", "2")
            putString("shardIndex", "1")
            putString("notAnnotation", "example.ManualTest")
        }

        val result = withAdditionalExcludedTestClass(original)

        assertEquals("example.ExternalLyricsTest,example.RotationTest,example.GlassTest", result.getString("notClass"))
        assertEquals("2", result.getString("numShards"))
        assertEquals("1", result.getString("shardIndex"))
        assertEquals("example.ManualTest", result.getString("notAnnotation"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass2"))
        assertEquals("example.ExternalLyricsTest", original.getString("notClass"))
        assertEquals("example.RotationTest", original.getString("neriplayerAdditionalExcludedClass"))
        assertEquals("example.GlassTest", original.getString("neriplayerAdditionalExcludedClass2"))
    }

    @Test
    fun thirdAndFourthAdditionalExclusionsMergeWithExistingFilters() {
        val original = Bundle().apply {
            putString("notClass", "example.ExternalLyricsTest")
            putString("neriplayerAdditionalExcludedClass", "example.RotationTest")
            putString("neriplayerAdditionalExcludedClass2", "example.GlassTest")
            putString("neriplayerAdditionalExcludedClass3", "example.LanguageTest")
            putString("neriplayerAdditionalExcludedClass4", "example.PlaybackLimitTest")
        }

        val result = withAdditionalExcludedTestClass(original)

        assertEquals(
            "example.ExternalLyricsTest,example.RotationTest,example.GlassTest," +
                "example.LanguageTest,example.PlaybackLimitTest",
            result.getString("notClass")
        )
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass3"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass4"))
        assertEquals("example.LanguageTest", original.getString("neriplayerAdditionalExcludedClass3"))
        assertEquals("example.PlaybackLimitTest", original.getString("neriplayerAdditionalExcludedClass4"))
    }

    @Test
    fun fifthAndSixthAdditionalExclusionsMergeWithExistingFilters() {
        val original = Bundle().apply {
            putString("notClass", "example.ExternalLyricsTest")
            putString("neriplayerAdditionalExcludedClass", "example.RotationTest")
            putString("neriplayerAdditionalExcludedClass2", "example.GlassTest")
            putString("neriplayerAdditionalExcludedClass3", "example.LanguageTest")
            putString("neriplayerAdditionalExcludedClass4", "example.PlaybackLimitTest")
            putString("neriplayerAdditionalExcludedClass5", "example.StartDestinationTest")
            putString("neriplayerAdditionalExcludedClass6", "example.ThemeRevealTest")
        }

        val result = withAdditionalExcludedTestClass(original)

        assertEquals(
            "example.ExternalLyricsTest,example.RotationTest,example.GlassTest," +
                "example.LanguageTest,example.PlaybackLimitTest," +
                "example.StartDestinationTest,example.ThemeRevealTest",
            result.getString("notClass")
        )
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass5"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass6"))
        assertEquals("example.StartDestinationTest", original.getString("neriplayerAdditionalExcludedClass5"))
        assertEquals("example.ThemeRevealTest", original.getString("neriplayerAdditionalExcludedClass6"))
    }

    @Test
    fun additionalExclusionWorksWithoutExistingExclusions() {
        val result = withAdditionalExcludedTestClass(Bundle().apply {
            putString("neriplayerAdditionalExcludedClass", "example.RotationTest")
        })

        assertEquals("example.RotationTest", result.getString("notClass"))
    }

    @Test
    fun secondAdditionalExclusionWorksWithoutTheFirstAdditionalExclusion() {
        val result = withAdditionalExcludedTestClass(Bundle().apply {
            putString("neriplayerAdditionalExcludedClass2", " example.GlassTest ")
        })

        assertEquals("example.GlassTest", result.getString("notClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass2"))
    }

    @Test
    fun duplicateExclusionIsNotAddedAgain() {
        val result = withAdditionalExcludedTestClass(Bundle().apply {
            putString("notClass", "example.ExternalLyricsTest,example.RotationTest")
            putString("neriplayerAdditionalExcludedClass", "example.RotationTest")
            putString("neriplayerAdditionalExcludedClass2", "example.RotationTest")
        })

        assertEquals("example.ExternalLyricsTest,example.RotationTest", result.getString("notClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass2"))
    }

    @Test
    fun absentOrBlankAdditionalExclusionPreservesDedicatedHostSelection() {
        assertTrue(withAdditionalExcludedTestClass(null).isEmpty)
        val original = Bundle().apply { putString("class", "example.RotationTest") }
        assertEquals("example.RotationTest", withAdditionalExcludedTestClass(original).getString("class"))
        original.putString("neriplayerAdditionalExcludedClass", " ")
        original.putString("neriplayerAdditionalExcludedClass2", " ")

        val result = withAdditionalExcludedTestClass(original)

        assertEquals("example.RotationTest", result.getString("class"))
        assertFalse(result.containsKey("notClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass"))
        assertFalse(result.containsKey("neriplayerAdditionalExcludedClass2"))
    }
}
