package moe.ouom.neriplayer.ui.screen.artist

import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties.HorizontalScrollAxisRange
import androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAncestors
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import moe.ouom.neriplayer.common.R as CoreCommonR
import moe.ouom.neriplayer.core.di.AppContainer
import moe.ouom.neriplayer.data.model.youtube.cache.CachedYouTubeMusicPlaylistDetail
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorDetail
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorHeader
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorItem
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorItemType
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorSection
import moe.ouom.neriplayer.data.model.youtube.music.YouTubeMusicCreatorSummary
import moe.ouom.neriplayer.data.playlist.favorite.FAVORITE_SOURCE_YOUTUBE_ARTIST
import moe.ouom.neriplayer.data.playlist.favorite.FavoritePlaylistRepository
import moe.ouom.neriplayer.platform.youtube.api.transport.stableYouTubeMusicId
import moe.ouom.neriplayer.testutil.assumeComposeHostAvailable
import moe.ouom.neriplayer.ui.screen.host.LibraryHostScreen
import moe.ouom.neriplayer.ui.theme.NeriTheme
import moe.ouom.neriplayer.ui.viewmodel.artist.YouTubeMusicCreatorDetailViewModel
import moe.ouom.neriplayer.ui.viewmodel.tab.YouTubeMusicPlaylist
import moe.ouom.neriplayer.ui.viewmodel.youtube.YouTubeMusicLibraryGateway
import moe.ouom.neriplayer.ui.viewmodel.youtube.YouTubeMusicPlaylistDetail
import moe.ouom.neriplayer.ui.viewmodel.youtube.YouTubeMusicUiDependencies
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryYouTubeCreatorScrollStateTest {
    @get:Rule
    val compose = createComposeRule()

    private val context by lazy {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        target.createConfigurationContext(Configuration(target.resources.configuration).apply {
            setLocale(Locale.SIMPLIFIED_CHINESE)
        })
    }

    @Before
    fun requireUnlockedEmulator() {
        assumeComposeHostAvailable()
    }

    @Test
    fun realLibraryRoundTripRestoresBothAxesAndKeepsCreatorsIndependent() {
        val nonce = System.nanoTime().toString()
        val creators = listOf("A", "B").map { name ->
            YouTubeMusicCreatorSummary(
                browseId = "UCui_scroll_${nonce}_$name",
                title = "Scroll creator $name",
                subtitle = "Synthetic creator",
                coverUrl = ""
            )
        }
        val repository = FavoritePlaylistRepository.getInstance(context)
        val factory = LibraryCreatorFixtureFactory(creators, nonce)
        val gateway = EmptyScrollPlaylistGateway(nonce)
        val previousGateway = YouTubeMusicUiDependencies.libraryGateway
        val cacheRepository = AppContainer.youtubeMusicPlaylistCacheRepo
        val childBrowseId = "VLui_scroll_playlist_${nonce}_B_section_11"
        val childCache = CachedYouTubeMusicPlaylistDetail(
            browseId = childBrowseId,
            playlistId = childBrowseId.removePrefix("VL"),
            title = SCROLL_CHILD_PLAYLIST_TITLE,
            subtitle = "Synthetic child playlist",
            creatorName = creators[1].title,
            coverUrl = "",
            trackCount = 0,
            firstPageSignature = "",
            tracks = emptyList()
        )
        try {
            cacheRepository.save(childCache)
            assertEquals("脱机往返前应已保存完整的子歌单缓存", childCache, cacheRepository.read(childBrowseId))
            runBlocking {
                check(repository.awaitInitialized())
                creators.forEach { creator ->
                    repository.addFavorite(
                        id = stableYouTubeMusicId(creator.browseId),
                        name = creator.title,
                        coverUrl = null,
                        trackCount = 0,
                        source = FAVORITE_SOURCE_YOUTUBE_ARTIST,
                        browseId = creator.browseId,
                        subtitle = creator.subtitle,
                        songs = emptyList()
                    )
                }
            }
            YouTubeMusicUiDependencies.libraryGateway = gateway
            compose.setContent {
                val owner = checkNotNull(LocalViewModelStoreOwner.current)
                val models = remember(owner) {
                    val provider = ViewModelProvider(owner, factory)
                    creators.map { creator ->
                        creator to provider.get(
                            youtubeMusicCreatorDetailViewModelKey(creator.browseId),
                            YouTubeMusicCreatorDetailViewModel::class.java
                        )
                    }
                }
                LaunchedEffect(models) {
                    models.forEach { (creator, viewModel) -> viewModel.start(creator) }
                }
                CompositionLocalProvider(
                    LocalContext provides context,
                    LocalConfiguration provides context.resources.configuration
                ) {
                    NeriTheme(
                        followSystemDark = false,
                        forceDark = false,
                        dynamicColor = false,
                        seedColorHex = "7D5260"
                    ) {
                        Surface {
                            LibraryHostScreen(onOpenRecent = {}, offlineMode = true)
                        }
                    }
                }
            }
            compose.waitUntil(SCROLL_TIMEOUT_MS) {
                factory.models.size == 2 && factory.models.all {
                    it.uiState.value.detail != null
                }
            }
            clickText(context.getString(CoreCommonR.string.library_tab_favorite))
            clickText(context.getString(CoreCommonR.string.library_favorite_tab_artists))
            clickText(creators[0].title, scrollIntoView = true)
            waitForText("A horizontal item 0")

            compose.onNodeWithText("A horizontal item 0")
                .onAncestors().filterToOne(horizontalList).performScrollToIndex(8)
            compose.waitUntil(SCROLL_TIMEOUT_MS) { horizontalOffset() > 0f }
            val savedHorizontalOffset = horizontalOffset()
            // 不用 performScrollTo（会改动待验证的滚动 offset）：滚到 index 12
            // 等目标放置入窗、动画停稳后再采样 savedVerticalOffset 并点击
            scrollToCreatorSection(12, "Related creator B")
            val savedVerticalOffset = verticalOffset()
            clickNode(hasText("Related creator B"), "Related creator B")

            waitForText("B horizontal item 0")
            assertVerticalOffset(0f)
            assertHorizontalOffset(0f)
            compose.onNodeWithText("B horizontal item 0")
                .onAncestors().filterToOne(horizontalList).performScrollToIndex(10)
            compose.waitUntil(SCROLL_TIMEOUT_MS) { horizontalOffset() > 0f }
            val savedBHorizontalOffset = horizontalOffset()
            scrollToCreatorSection(12, "B section playlist 11")
            val savedBVerticalOffset = verticalOffset()
            clickNode(hasText("B section playlist 11"), "B section playlist 11")

            waitForText(SCROLL_CHILD_PLAYLIST_TITLE)
            assertEquals(0, gateway.requests.get())
            goBack()
            assertVerticalOffset(savedBVerticalOffset)
            compose.onNode(verticalList).performScrollToIndex(0)
            assertHorizontalOffset(savedBHorizontalOffset)
            compose.onNode(verticalList).performScrollToIndex(12)
            assertVerticalOffset(savedBVerticalOffset)
            goBack()

            assertVerticalOffset(savedVerticalOffset)
            compose.onNode(verticalList).performScrollToIndex(0)
            assertHorizontalOffset(savedHorizontalOffset)

            compose.onNode(verticalList).performScrollToIndex(12)
            assertVerticalOffset(savedVerticalOffset)
            goBack()
            waitForText(creators[1].title)
            clickText(creators[1].title, scrollIntoView = true)
            assertVerticalOffset(savedBVerticalOffset)
            compose.onNode(verticalList).performScrollToIndex(0)
            assertHorizontalOffset(savedBHorizontalOffset)
            goBack()

            waitForText(creators[0].title)
            clickText(creators[0].title, scrollIntoView = true)
            assertVerticalOffset(savedVerticalOffset)
            compose.onNode(verticalList).performScrollToIndex(0)
            assertHorizontalOffset(savedHorizontalOffset)
            creators.forEach { creator ->
                assertEquals(1, factory.loads.getValue(creator.browseId).get())
            }
            assertEquals(0, gateway.requests.get())
        } finally {
            YouTubeMusicUiDependencies.libraryGateway = previousGateway
            cacheRepository.clear(childBrowseId)
            runBlocking {
                creators.forEach { creator ->
                    repository.removeFavorite(
                        stableYouTubeMusicId(creator.browseId), FAVORITE_SOURCE_YOUTUBE_ARTIST
                    )
                }
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(SCROLL_TIMEOUT_MS) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    /**
     * 等唯一匹配节点的中心点进入窗口再返回：页面转场/滚动动画期间可能与上一页
     * 同名节点并存，此时 performClick 会点到正在退出的页面，故仍要求唯一。
     * 不能要求 bounds 完全入窗：scrollToIndex 后目标行可能贴着底栏/迷你播放器
     * 只露出一部分且不再滚动，完全入窗永远不满足（5s 超时即此）；performClick
     * 点的正是中心点，中心入窗即可保证注入点在窗口内。只等待、不滚动，
     * 不改变待验证的滚动 offset。
     */
    private fun awaitFullyDisplayed(matcher: SemanticsMatcher, label: String = "") {
        try {
            awaitFullyDisplayedInner(matcher)
        } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
            val nodes = compose.onAllNodes(matcher).fetchSemanticsNodes()
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            throw AssertionError(
                "awaitFullyDisplayed timeout: label=$label matcher=$matcher count=${nodes.size} " +
                    "bounds=${nodes.map { it.boundsInRoot }} " +
                    "placed=${nodes.map { it.layoutInfo.isPlaced }} " +
                    "size=${nodes.map { it.size }} root=$root",
                error
            )
        }
    }

    private fun awaitFullyDisplayedInner(matcher: SemanticsMatcher) {
        compose.waitUntil(SCROLL_TIMEOUT_MS) { isCenterDisplayed(matcher) }
        compose.waitForIdle()
    }

    private fun isCenterDisplayed(matcher: SemanticsMatcher): Boolean {
        val node = compose.onAllNodes(matcher).fetchSemanticsNodes().singleOrNull()
            ?: return false
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val bounds = node.boundsInRoot
        return bounds.width > 0f && bounds.height > 0f &&
            bounds.center.x >= root.left && bounds.center.x <= root.right &&
            bounds.center.y >= root.top && bounds.center.y <= root.bottom
    }

    /**
     * performScrollToIndex 的 animateScrollToItem 偶发在到达目标前停稳，目标
     * section 停在 LazyColumn 预取位：已组合、语义存在但未放置，bounds 全零，
     * 只等不滚永远等不到。重发同一 index 自愈；正常路径第一遍即放置成功、
     * 零额外滚动，采样 offset 的语义不变。
     */
    private fun scrollToCreatorSection(index: Int, text: String) {
        val matcher = hasText(text)
        fun awaitPlaced(): Boolean = try {
            compose.waitUntil(SCROLL_TIMEOUT_MS) { isCenterDisplayed(matcher) }
            compose.waitForIdle()
            true
        } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
            false
        }
        // 1) 正常路径：纵向滚到目标 index 等放置入窗
        compose.onNode(verticalList).performScrollToIndex(index)
        if (awaitPlaced()) return
        // 2) 目标卡可能在 0 宽约束下测量（placed 但 width=0）：目标行横向归零
        //    （祖先链保证是目标 section 的行，不碰已采样 offset 的首行）再纵向重滚
        runCatching {
            compose.onNodeWithText(text).onAncestors().filterToOne(horizontalList)
                .performScrollToIndex(0)
        }
        compose.waitForIdle()
        compose.onNode(verticalList).performScrollToIndex(index)
        if (awaitPlaced()) return
        // 3) 离开再回来：迫使 section 重新进入可见区、嵌套行按真实约束重测；
        //    最终仍停在 index 的停稳位置，offset 采样语义不变。CI 实测单轮
        //    离开/回来后仍是 0 宽放置，故多轮交替并在每轮后横向归零重测
        repeat(3) {
            compose.onNode(verticalList).performScrollToIndex(index - 1)
            compose.waitForIdle()
            runCatching {
                compose.onNodeWithText(text).onAncestors().filterToOne(horizontalList)
                    .performScrollToIndex(0)
            }
            compose.waitForIdle()
            compose.onNode(verticalList).performScrollToIndex(index)
            if (awaitPlaced()) return
        }
        // 4) performScrollTo 按可滚动祖先最小滚动把目标带入窗；采样在其后，
        //    保存/恢复比较的仍是同一停稳 offset
        runCatching { compose.onNodeWithText(text).performScrollTo() }
        compose.waitForIdle()
        if (awaitPlaced()) return
        awaitFullyDisplayed(matcher, text)
    }

    /**
     * 目标节点已组合但 0 宽放置时（CI 实测收藏 tab size=0x159、bounds 全零，
     * 等待/重滚均不自愈），坐标点击无处落点；改走语义 OnClick（无障碍点击
     * 路径），仍触发同一 onSelected 回调。本用例验证的是滚动状态往返，
     * tab 布局本身由布局类用例覆盖。
     */
    private fun clickNode(matcher: SemanticsMatcher, label: String) {
        val displayed = try {
            compose.waitUntil(SCROLL_TIMEOUT_MS) { isCenterDisplayed(matcher) }
            true
        } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {
            false
        }
        if (displayed) {
            compose.onNode(matcher).performClick()
        } else {
            val nodes = compose.onAllNodes(matcher).fetchSemanticsNodes()
            check(nodes.size == 1 && SemanticsActions.OnClick in nodes.single().config) {
                "clickNode fallback unavailable: label=$label count=${nodes.size} " +
                    "bounds=${nodes.map { it.boundsInRoot }} size=${nodes.map { it.size }}"
            }
            compose.onNode(matcher).performSemanticsAction(SemanticsActions.OnClick)
        }
        compose.waitForIdle()
    }

    private fun clickText(text: String, scrollIntoView: Boolean = false) {
        if (scrollIntoView) {
            try {
                compose.waitUntil(CLICK_TIMEOUT_MS) {
                    compose.onAllNodesWithText(text).fetchSemanticsNodes().size == 1
                }
            } catch (error: androidx.compose.ui.test.ComposeTimeoutException) {
                val nodes = compose.onAllNodesWithText(text).fetchSemanticsNodes()
                val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
                throw AssertionError(
                    "clickText unique-node timeout: text=$text count=${nodes.size} " +
                        "bounds=${nodes.map { it.boundsInRoot }} root=$root",
                    error
                )
            }
            compose.onNodeWithText(text).performScrollTo()
            compose.waitForIdle()
            // 0 宽放置时 performScrollTo 不自愈：再滚一次迫使按真实约束重测
            if (!isCenterDisplayed(hasText(text))) {
                runCatching { compose.onNodeWithText(text).performScrollTo() }
                compose.waitForIdle()
            }
        }
        clickNode(hasText(text), text)
    }

    private fun goBack() {
        val back = hasContentDescription(context.getString(CoreCommonR.string.cd_back))
        clickNode(back, "back")
        compose.waitForIdle()
    }

    private fun assertVerticalOffset(expected: Float) {
        compose.waitUntil(SCROLL_TIMEOUT_MS) { verticalOffset() == expected }
        assertEquals(expected, verticalOffset(), 0f)
    }

    private fun assertHorizontalOffset(expected: Float) {
        compose.waitUntil(SCROLL_TIMEOUT_MS) { horizontalOffset() == expected }
        assertEquals(expected, horizontalOffset(), 0f)
    }

    private fun verticalOffset(): Float = compose.onAllNodes(verticalList)
        .fetchSemanticsNodes().single().config[VerticalScrollAxisRange].value()

    private fun horizontalOffset(): Float = compose.onAllNodes(horizontalList)
        .fetchSemanticsNodes().maxOf { it.config[HorizontalScrollAxisRange].value() }
}

private const val SCROLL_TIMEOUT_MS = 5_000L

// 点击前等待要跨页面转场（同名节点并存到旧页退出）+ 滚动动画，
// 与同类仪器测试的 15s 等待一致；滚动 offset 断言仍用上面的 5s。
private const val CLICK_TIMEOUT_MS = 15_000L
private const val SCROLL_CHILD_PLAYLIST_TITLE = "Scroll child playlist"

private val verticalList = hasScrollToIndexAction().and(
    SemanticsMatcher.keyIsDefined(VerticalScrollAxisRange)
)
private val horizontalList = hasScrollToIndexAction().and(
    SemanticsMatcher.keyIsDefined(HorizontalScrollAxisRange)
)

private class LibraryCreatorFixtureFactory(
    creators: List<YouTubeMusicCreatorSummary>,
    private val nonce: String
) : ViewModelProvider.Factory {
    val models = CopyOnWriteArrayList<YouTubeMusicCreatorDetailViewModel>()
    val loads = creators.associate { it.browseId to AtomicInteger() }
    private val relatedCreator = creators[1]

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        val application = extras[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
            ?: error("application is required")
        val viewModel = YouTubeMusicCreatorDetailViewModel(
            application = application,
            loadDetail = { creator ->
                loads.getValue(creator.browseId).incrementAndGet()
                libraryCreatorDetail(creator, nonce, relatedCreator)
            }
        )
        models.add(viewModel)
        return requireNotNull(modelClass.cast(viewModel))
    }
}

private class EmptyScrollPlaylistGateway(private val nonce: String) : YouTubeMusicLibraryGateway {
    val requests = AtomicInteger()

    override suspend fun getLibraryPlaylists(): List<YouTubeMusicPlaylist> {
        requests.incrementAndGet()
        error("offline scroll fixture must not request library playlists")
    }

    override suspend fun getPlaylistDetail(browseId: String): YouTubeMusicPlaylistDetail {
        requests.incrementAndGet()
        check(browseId.startsWith("VLui_scroll_playlist_${nonce}_"))
        error("offline scroll fixture must not request playlist detail")
    }

    override suspend fun getPlaylistDetailPreview(browseId: String): YouTubeMusicPlaylistDetail =
        getPlaylistDetail(browseId)
}

private fun libraryCreatorDetail(
    creator: YouTubeMusicCreatorSummary,
    nonce: String,
    relatedCreator: YouTubeMusicCreatorSummary
): YouTubeMusicCreatorDetail {
    val name = creator.title.takeLast(1)
    fun playlistItem(label: String, id: String) = YouTubeMusicCreatorItem(
        type = YouTubeMusicCreatorItemType.Playlist,
        title = "$name $label",
        subtitle = creator.title,
        coverUrl = "",
        browseId = "VLui_scroll_playlist_${nonce}_${name}_$id"
    )
    return YouTubeMusicCreatorDetail(
        header = YouTubeMusicCreatorHeader(
            browseId = creator.browseId,
            title = creator.title,
            subtitle = creator.subtitle,
            coverUrl = ""
        ),
        sections = listOf(
            YouTubeMusicCreatorSection(
                title = "$name horizontal section",
                items = (0..30).map { playlistItem("horizontal item $it", "horizontal_$it") }
            )
        ) + (1..31).map { index ->
            YouTubeMusicCreatorSection(
                title = "$name section $index",
                items = listOf(
                    if (name == "A" && index == 11) {
                        YouTubeMusicCreatorItem(
                            type = YouTubeMusicCreatorItemType.Creator,
                            title = "Related creator B",
                            subtitle = relatedCreator.subtitle,
                            coverUrl = "",
                            browseId = relatedCreator.browseId
                        )
                    } else {
                        playlistItem("section playlist $index", "section_$index")
                    }
                )
            )
        }
    )
}
