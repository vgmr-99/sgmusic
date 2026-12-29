package moe.ouom.neriplayer.ui.screen.tab.home

import androidx.compose.ui.unit.dp
import moe.ouom.neriplayer.data.model.settings.home.HomeMajorSectionIds
import moe.ouom.neriplayer.data.model.settings.home.HomeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStyleLayoutTest {

    @Test
    fun `big cards enlarge phone grid without forcing two columns`() {
        val metrics = resolveHomeGridMetrics(
            style = HomeStyle.BigCards,
            isTabletLayout = false,
            cleanStyle = true
        )
        assertEquals(240.dp, metrics.minCellSize)
        assertEquals(18.dp, metrics.spacing)
        assertFalse(metrics.forceTwoColumns)
    }

    @Test
    fun `big cards enlarge tablet grid without forcing two columns`() {
        val metrics = resolveHomeGridMetrics(
            style = HomeStyle.BigCards,
            isTabletLayout = true,
            cleanStyle = false
        )
        assertEquals(260.dp, metrics.minCellSize)
        assertEquals(22.dp, metrics.spacing)
        assertFalse(metrics.forceTwoColumns)
    }

    @Test
    fun `compact grid keeps historical metrics`() {
        val cleanPhone = resolveHomeGridMetrics(HomeStyle.CompactGrid, false, true)
        assertEquals(150.dp, cleanPhone.minCellSize)
        assertEquals(14.dp, cleanPhone.spacing)
        assertTrue(cleanPhone.forceTwoColumns)

        val plainPhone = resolveHomeGridMetrics(HomeStyle.CompactGrid, false, false)
        assertEquals(120.dp, plainPhone.minCellSize)
        assertEquals(10.dp, plainPhone.spacing)
        assertFalse(plainPhone.forceTwoColumns)

        val cleanTablet = resolveHomeGridMetrics(HomeStyle.CompactGrid, true, true)
        assertEquals(172.dp, cleanTablet.minCellSize)
        assertEquals(18.dp, cleanTablet.spacing)
        assertFalse(cleanTablet.forceTwoColumns)

        val plainTablet = resolveHomeGridMetrics(HomeStyle.CompactGrid, true, false)
        assertEquals(156.dp, plainTablet.minCellSize)
        assertEquals(14.dp, plainTablet.spacing)
        assertFalse(plainTablet.forceTwoColumns)
    }

    @Test
    fun `hero keeps compact grid metrics`() {
        assertEquals(
            resolveHomeGridMetrics(HomeStyle.CompactGrid, false, true),
            resolveHomeGridMetrics(HomeStyle.Hero, false, true)
        )
        assertEquals(
            resolveHomeGridMetrics(HomeStyle.CompactGrid, true, false),
            resolveHomeGridMetrics(HomeStyle.Hero, true, false)
        )
    }

    @Test
    fun `hero moves continue first and keeps the rest in user order`() {
        val order = listOf(
            HomeMajorSectionIds.TRENDING,
            HomeMajorSectionIds.RECOMMENDED,
            HomeMajorSectionIds.CONTINUE,
            HomeMajorSectionIds.RADAR,
            HomeMajorSectionIds.BILIBILI
        )
        assertEquals(
            listOf(
                HomeMajorSectionIds.CONTINUE,
                HomeMajorSectionIds.TRENDING,
                HomeMajorSectionIds.RECOMMENDED,
                HomeMajorSectionIds.RADAR,
                HomeMajorSectionIds.BILIBILI
            ),
            resolveHomeMajorOrder(order, internationalEnabled = false, style = HomeStyle.Hero)
        )
    }

    @Test
    fun `hero order still drops bilibili when international`() {
        val resolved = resolveHomeMajorOrder(
            order = listOf(HomeMajorSectionIds.BILIBILI, HomeMajorSectionIds.TRENDING),
            internationalEnabled = true,
            style = HomeStyle.Hero
        )
        assertEquals(HomeMajorSectionIds.CONTINUE, resolved.first())
        assertFalse(HomeMajorSectionIds.BILIBILI in resolved)
    }

    @Test
    fun `non hero styles keep user order`() {
        val order = listOf(
            HomeMajorSectionIds.TRENDING,
            HomeMajorSectionIds.CONTINUE,
            HomeMajorSectionIds.RADAR,
            HomeMajorSectionIds.BILIBILI,
            HomeMajorSectionIds.RECOMMENDED
        )
        assertEquals(
            order,
            resolveHomeMajorOrder(order, false, HomeStyle.CompactGrid)
        )
        assertEquals(
            order,
            resolveHomeMajorOrder(order, false, HomeStyle.BigCards)
        )
        assertEquals(order, resolveHomeMajorOrder(order, false))
    }
}
