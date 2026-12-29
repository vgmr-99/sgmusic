package moe.ouom.neriplayer.data.model.settings.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeStyleTest {

    @Test
    fun storageValuesRoundTrip() {
        HomeStyle.entries.forEach { style ->
            assertEquals(style, HomeStyle.fromStorage(style.storageValue))
        }
        assertEquals("hero", HomeStyle.Hero.storageValue)
        assertEquals("compact_grid", HomeStyle.CompactGrid.storageValue)
        assertEquals("big_cards", HomeStyle.BigCards.storageValue)
    }

    @Test
    fun defaultIsCompactGrid() {
        assertEquals("compact_grid", HomeStyle.DEFAULT_STORAGE_VALUE)
        assertEquals(HomeStyle.CompactGrid, HomeStyle.fromStorage(HomeStyle.DEFAULT_STORAGE_VALUE))
    }

    @Test
    fun unknownOrBlankStorageFallsBackToCompactGrid() {
        assertEquals(HomeStyle.CompactGrid, HomeStyle.fromStorage(null))
        assertEquals(HomeStyle.CompactGrid, HomeStyle.fromStorage(""))
        assertEquals(HomeStyle.CompactGrid, HomeStyle.fromStorage("unknown"))
    }

    @Test
    fun storageParsingTrimsAndIgnoresCase() {
        assertEquals(HomeStyle.Hero, HomeStyle.fromStorage(" Hero "))
        assertEquals(HomeStyle.BigCards, HomeStyle.fromStorage("BIG_CARDS"))
    }
}
