package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「发现」界面验收：全部功能里的入口 / 搜索入口 / 分类芯片 / 排行榜卡（名次、名称、分类、订阅）/
 * 精选合集封面 / 本站目录行 / 榜单浮层四态（加载中、失败重试、空榜、榜单行）与关闭键。
 * 全部用例保持 isPlaying=false；真实榜单数据来自 VM，这里只验意图与呈现。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveDiscoverUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val shows = eps.map { it.show }.distinctBy { it.id }
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun discover(chip: String? = null, subscribed: Set<String> = emptySet()) = ExpressiveMapping.discover(
        shows = shows,
        episodesCount = { id -> eps.count { it.show.id == id } },
        subscribed = { it in subscribed },
        chip = chip,
    )

    /** 只落导航、芯片、榜单浮层这几类可观察状态；业务意图全部记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenDiscover -> s.copy(
            view = ExView.Discover, sheet = ExSheet.None, chartOpen = false, chartPreviewId = null,
            discover = discover(s.discoverChip), chartRegion = "美国", chartTab = "总榜",
            chartLoading = false, chartError = null,
            chartEntries = demoChartEntries(listOf("榜一", "榜二")),
        )
        is ExIntent.SetDiscoverChip -> s.copy(discoverChip = i.chip, discover = discover(i.chip))
        ExIntent.OpenSearch -> s.copy(view = ExView.Search)
        ExIntent.OpenChart -> s.copy(chartOpen = true, chartPreviewId = null, chartLoading = true, chartError = null, chartEntries = emptyList())
        is ExIntent.OpenChartEntry -> s.copy(
            chartOpen = false, chartPreviewId = i.appleId,
            chartPreviewDetail = ExChartPreviewDetail(i.appleId, loading = true),
        )
        is ExIntent.OpenChartPreview -> s.copy(
            chartPreviewId = i.appleId,
            chartPreviewDetail = ExChartPreviewDetail(i.appleId, loading = true),
        )
        ExIntent.CloseChartPreview -> s.copy(chartPreviewId = null, chartPreviewDetail = null)
        ExIntent.CloseChart -> s.copy(chartOpen = false, chartPreviewId = null, chartPreviewDetail = null)
        ExIntent.RefreshChart -> s.copy(chartLoading = true, chartError = null, chartEntries = emptyList())
        is ExIntent.SelectChartRegion -> s.copy(chartRegion = i.region)
        is ExIntent.SelectChartTab -> s.copy(chartTab = i.tab)
        ExIntent.Back -> s.copy(view = ExView.Home, chartOpen = false)
        else -> s
    }

    private fun launch(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        intents += intent
                        state = reduce(state, intent)
                    },
                )
            }
        }
    }

    @Test
    fun features_sheet_entry_opens_discover_sections_and_search() {
        launch(ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps, nowPlayingId = eps[0].id))
        // 底栏第三格也叫「发现」，浮层在根层后组合（取最后）
        compose.onAllNodesWithText("发现").onLast().performClick()
        assertEquals(ExIntent.OpenDiscover, intents.last())
        assertEquals(ExView.Discover, state.view)
        // 页头大标题已移除（只剩底栏「发现」标签），改为「我的」+「设置」圆钮；「全部节目」跳转入口不再出现
        compose.onAllNodesWithText("发现").assertCountEquals(1)
        compose.onNodeWithContentDescription("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        compose.onAllNodesWithContentDescription("全部节目").assertCountEquals(0)
        compose.onNodeWithText("搜索音乐、歌手、专辑、节目").assertExists()
        // 八个分类芯片全部在
        EX_DISC_CHIPS.forEach { compose.onAllNodesWithText(it).onFirst().assertExists() }
        // 三块：排行榜 / 精选合集 / 本站目录
        compose.onNodeWithText("排行榜").assertExists()
        compose.onNodeWithText("精选合集").assertExists()
        compose.onNodeWithText("本站目录").assertExists()
        // 真实在线榜单前两名：封面卡带名次无障碍描述，名称来自榜单而不是内置目录
        compose.onNodeWithContentDescription("排行榜第 1 名：榜一").assertExists()
        compose.onNodeWithContentDescription("排行榜第 2 名：榜二").assertExists()
        compose.onNodeWithTag("ex-chart-rank-apple-0").assertExists()
        compose.onNodeWithText("榜一").assertExists()
        compose.onNodeWithText("榜二").assertExists()
        // 精选合集：两个分类合集标题 + 节目数
        val cats = shows.groupBy { it.cat }.entries.sortedByDescending { it.value.size }.take(2)
        cats.forEach { compose.onNodeWithText("${it.key}精选").assertExists() }
        val countLabel = "${shows.groupBy { it.cat }[cats[0].key]!!.size} 个节目"
        compose.onAllNodesWithText(countLabel).onFirst().assertExists()

        // 搜索入口
        compose.onNodeWithText("搜索音乐、歌手、专辑、节目").performClick()
        assertEquals(ExIntent.OpenSearch, intents.last())
        assertEquals(ExView.Search, state.view)
    }

    @Test
    fun chip_filters_catalog_only_and_toggles_off() {
        launch(ExUiState(view = ExView.Discover, episodes = eps, discover = discover(), chartRegion = "美国", chartTab = "总榜"))
        val allCatalog = shows.take(4)
        // 未选芯片：本站目录前 4 个节目都在（排行卡 + 目录行各一次）；本站目录在长页底部，逐行滚到可见再断言
        allCatalog.forEach { assertCatalogRowVisible(it.name) }
        // 点分类芯片：下发分类，目录收窄到该分类
        val cat = shows.first().cat
        compose.onAllNodesWithText(cat).onFirst().performClick()
        assertEquals(ExIntent.SetDiscoverChip(cat), intents.last())
        compose.waitForIdle()
        assertEquals(cat, state.discoverChip)
        val expectCatalog = shows.filter { it.cat == cat }.take(4)
        assertEquals(expectCatalog.map { it.id }, state.discover.catalog.map { it.id })
        expectCatalog.forEach { assertCatalogRowVisible(it.name) }
        // 不在该分类的节目（若有）不再出现在本站目录
        val outside = shows.firstOrNull { it.cat != cat }
        if (outside != null) {
            assertTrue(state.discover.catalog.none { it.id == outside.id })
        }
        // 再点同一枚取消：目录恢复前 4
        compose.onAllNodesWithText(cat).onFirst().performClick()
        assertEquals(ExIntent.SetDiscoverChip(null), intents.last())
        compose.waitForIdle()
        assertEquals(null, state.discoverChip)
        expectCatalog.forEach { assertCatalogRowVisible(it.name) }
        allCatalog.forEach { assertCatalogRowVisible(it.name) }
    }

    /** 发现页是长列表：滚到该节目所在行可见并断言，然后回到顶部（后续点分类芯片不受影响）。 */
    private fun assertCatalogRowVisible(name: String) {
        compose.onNodeWithTag("ex-discover-list").performScrollToNode(hasText(name))
        compose.onAllNodesWithText(name).onFirst().assertExists()
        compose.onNodeWithTag("ex-discover-list").performScrollToIndex(0)
    }

    @Test
    fun rank_card_collection_cover_and_catalog_emit_open_and_subscribe() {
        val d = discover()
        val chartReady = demoChartEntries(listOf("榜一", "榜二", "榜三"))
        launch(
            ExUiState(
                view = ExView.Discover, episodes = eps, discover = d,
                chartRegion = "美国", chartTab = "总榜", chartEntries = chartReady,
            ),
        )
        // 排行榜卡来自真实在线榜单：点卡只弹该条目的站内预览，不连带叠出排行榜列表
        compose.onNodeWithTag("ex-discover-list").performScrollToNode(hasText("榜一"))
        compose.onNodeWithContentDescription("排行榜第 1 名：榜一").performClick()
        assertEquals(ExIntent.OpenChartEntry("apple-0"), intents.last())
        compose.waitForIdle()
        assertFalse(state.chartOpen)
        assertEquals("apple-0", state.chartPreviewId)
        compose.onNodeWithText("榜单节目").assertExists()
        compose.onNodeWithText("正在加载节目详情").assertExists()
        compose.onNodeWithContentDescription("关闭排行榜").assertDoesNotExist()
        compose.onNodeWithContentDescription("关闭节目预览").performClick()
        assertEquals(ExIntent.CloseChartPreview, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("榜单节目").assertCountEquals(0)
        assertFalse(state.chartOpen)
        assertNull(state.chartPreviewId)
        intents.clear()
        // 精选合集：封面带无障碍名，点了进节目详情
        val lead = d.collections[0].shows[0]
        compose.onNodeWithTag("ex-discover-list")
            .performScrollToNode(hasContentDescription("打开节目：${lead.name}"))
        compose.onNodeWithContentDescription("打开节目：${lead.name}").performClick()
        assertEquals(ExIntent.OpenShow(lead.id), intents.last())
        // 本站目录：点目录行（名称）进详情
        val cat0 = d.catalog[0]
        compose.onNodeWithTag("ex-discover-list").performScrollToNode(hasText(cat0.name))
        // 目录行滚到视口底边时仍压在悬浮底栏下：再上滑一段把它抬到底栏上方再点。
        compose.onNodeWithTag("ex-discover-list").performTouchInput {
            swipe(start = center, end = center + Offset(0f, -320f), durationMillis = 200)
        }
        compose.waitForIdle()
        compose.onAllNodesWithText(cat0.name).onLast().performClick()
        assertEquals(ExIntent.OpenShow(cat0.id), intents.last())
    }

    @Test
    fun chart_preview_renders_intro_episodes_and_view_show_action() {
        val ready = demoChartEntries(listOf("榜一", "榜二"))
        val subscribedShowId = eps.first().show.id
        launch(
            ExUiState(
                view = ExView.Discover, episodes = eps, discover = discover(),
                chartRegion = "美国", chartTab = "总榜", chartEntries = ready,
                chartOpen = true, chartPreviewId = "apple-0",
                chartPreviewDetail = ExChartPreviewDetail(
                    appleId = "apple-0",
                    feedUrl = "https://example.com/feed.xml",
                    loading = false,
                    description = "每周聊设计和独立开发。",
                    episodes = listOf(
                        ExChartEpisode("第一期：开场", "2026-12-20", 1800),
                        ExChartEpisode("第二期：留白", "2026-12-27", 1500),
                    ),
                    subscribedShowId = subscribedShowId,
                ),
            ),
        )
        compose.onNodeWithText("每周聊设计和独立开发。").assertExists()
        compose.onNodeWithText("最近单集").assertExists()
        compose.onNodeWithText("第一期：开场").assertExists()
        compose.onNodeWithText("第二期：留白").assertExists()
        compose.onNodeWithText("查看节目").assertExists()
        compose.onNodeWithTag("ex-chart-preview-view-show").performClick()
        assertEquals(ExIntent.OpenShow(subscribedShowId), intents.last())
    }

    @Test
    fun chart_sheet_shows_loading_rows_actions_and_emits() {
        val ready = demoChartEntries(listOf("甲节目", "乙节目", "丙节目"))
        launch(
            ExUiState(
                view = ExView.Discover, episodes = eps, discover = discover(),
                chartRegion = "美国", chartTab = "总榜", chartEntries = ready,
            ),
        )
        // 榜单入口显示当前地区 · 分类
        compose.onNodeWithText("美国 · 总榜").assertExists()
        compose.onNodeWithContentDescription("打开在线榜单").performClick()
        assertEquals(ExIntent.OpenChart, intents.last())
        compose.waitForIdle()
        assertTrue(state.chartOpen)
        // 浮层标题 + 页面分区标题各一处
        compose.onAllNodesWithText("排行榜").assertCountEquals(2)
        compose.onNodeWithTag("ex-skeleton", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Apple Podcasts 总榜 · 美国 · 前 50").assertExists()

        // 换成加载完成的榜单再验行与动作
        compose.runOnIdle {
            state = state.copy(
                chartLoading = false, chartError = null, chartEntries = ready,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("甲节目").assertExists()
        compose.onNodeWithText("乙节目").assertExists()
        compose.onNodeWithText("丙节目").assertExists()
        compose.onNodeWithText("科技 · 作者 0").assertExists()
        compose.onNodeWithText("已订阅").assertExists()
        compose.onNodeWithText("查询中").assertExists()
        // 行点击 → 站内节目预览，不强制跳外部链接
        compose.onNodeWithText("乙节目").performClick()
        assertEquals(ExIntent.OpenChartPreview("apple-1"), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("榜单节目").assertExists()
        compose.onNodeWithText("Apple Podcasts · 美国 · 第 2 名").assertExists()
        compose.onAllNodesWithText("科技 · 作者 1").assertCountEquals(2)
        compose.onNodeWithText("订阅中…").assertExists()
        assertTrue(intents.none { it is ExIntent.OpenChartLink })
        compose.onNodeWithContentDescription("关闭节目预览").performClick()
        assertEquals(ExIntent.CloseChartPreview, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("榜单节目").assertCountEquals(0)
        assertTrue(state.chartOpen)

        // 未订阅节目预览：可站内订阅，外部链接只是次级入口
        compose.onNodeWithText("丙节目").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Apple Podcasts · 美国 · 第 3 名").assertExists()
        compose.onNodeWithText("订阅节目").performClick()
        assertEquals(ExIntent.SubscribeChart("apple-2"), intents.last())
        compose.onNodeWithContentDescription("在 Apple Podcasts 打开").performClick()
        assertEquals(ExIntent.OpenChartLink("apple-2"), intents.last())
        compose.onNodeWithContentDescription("关闭节目预览").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("榜单节目").assertCountEquals(0)
        assertTrue(state.chartOpen)

        // 已订阅 / 查询中的按钮禁用：点了不发意图
        val beforeDisabled = intents.size
        compose.onNodeWithText("已订阅").performClick()
        compose.onNodeWithText("查询中").performClick()
        assertEquals(beforeDisabled, intents.size)
        // 第三行未订阅 → 发 SubscribeChart，成功后变已订阅
        compose.onAllNodesWithText("订阅").onLast().performClick()
        assertEquals(ExIntent.SubscribeChart("apple-2"), intents.last())
        // 刷新
        compose.onNodeWithText("刷新").performClick()
        assertEquals(ExIntent.RefreshChart, intents.last())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-skeleton", useUnmergedTree = true).assertExists()
        // 地区 / 分类芯片（取页面芯片里没有的词，避免歧义）
        compose.onNodeWithText("日本").performClick()
        assertEquals(ExIntent.SelectChartRegion("日本"), intents.last())
        compose.onNodeWithText("喜剧").performClick()
        assertEquals(ExIntent.SelectChartTab("喜剧"), intents.last())
        // 关闭键先收起浮层
        compose.onNodeWithContentDescription("关闭排行榜").performClick()
        assertEquals(ExIntent.CloseChart, intents.last())
        compose.waitForIdle()
        assertFalse(state.chartOpen)
        compose.onAllNodesWithText("排行榜").assertCountEquals(1)
    }

    @Test
    fun chart_sheet_error_retry_empty_and_scrim_close() {
        launch(
            ExUiState(
                view = ExView.Discover, episodes = eps, discover = discover(),
                chartRegion = "美国", chartTab = "总榜", chartOpen = true,
                chartLoading = false, chartError = "网络不通", chartEntries = emptyList(),
            ),
        )
        compose.onNodeWithText("榜单加载失败：网络不通").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RefreshChart, intents.last())
        // 空榜
        compose.runOnIdle { state = state.copy(chartLoading = false, chartError = null, chartEntries = emptyList()) }
        compose.waitForIdle()
        compose.onNodeWithText("该榜单暂时没有节目").assertExists()
        compose.onAllNodesWithText("重试").assertCountEquals(0)
        // 空目录：发现页三块都不画，只留空态
        compose.runOnIdle {
            state = state.copy(chartOpen = false, discover = ExDiscover())
        }
        compose.waitForIdle()
        compose.onNodeWithText("目录里还没有节目").assertExists()
        compose.onAllNodesWithText("精选合集").assertCountEquals(0)
    }

    @Test
    fun chart_overlay_sheet_dismisses_on_downward_swipe() {
        launch(
            ExUiState(
                view = ExView.Discover, episodes = eps, discover = discover(),
                chartRegion = "美国", chartTab = "总榜", chartOpen = true,
                chartEntries = demoChartEntries(listOf("榜一", "榜二")),
            ),
        )
        compose.onNodeWithTag("ex-overlay-sheet").performTouchInput {
            swipe(start = center, end = center + Offset(0f, 700f), durationMillis = 220)
        }
        compose.waitForIdle()
        assertEquals(ExIntent.CloseChart, intents.last())
        assertFalse(state.chartOpen)
    }
}