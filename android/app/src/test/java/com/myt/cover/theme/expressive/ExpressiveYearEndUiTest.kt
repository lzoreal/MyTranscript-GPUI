package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.feature.yearend.YearEndEntry
import com.myt.cover.feature.yearend.YearEndList
import com.myt.cover.feature.yearend.YearEndSection
import com.myt.cover.feature.yearend.YearEndShow
import com.myt.cover.ui.LocalCoverLoader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力「年度榜单档案」界面验收：年份/类型/语言筛选、纯文字榜单索引、单榜头与名次、
 * 仅当前页 10 条分页、全部年份目录与节目详情浮层（订阅 / 查看节目）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveYearEndUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun entry(rank: Int?, name: String, showId: String?) = JSONObject().apply {
        if (rank != null) put("rank", rank)
        put("name", name)
        if (showId != null) put("showId", showId)
    }

    private fun yearEndArchive(): YearEndArchive {
        val longEntries = JSONArray()
        for (i in 1..12) {
            val showId = when (i) {
                1 -> "s0"
                2 -> "s1"
                3 -> "s2"
                else -> "missing-$i"
            }
            if (i == 4) {
                longEntries.put(entry(i, "作品 4", null).put("entryType", "episode"))
            } else {
                longEntries.put(entry(i, "节目 $i", showId))
            }
        }
        val lists = JSONArray()
            .put(
                JSONObject()
                    .put("id", "long")
                    .put("outlet", "The New York Times")
                    .put("year", 2025)
                    .put("title", "年度十二佳")
                    .put("url", "https://www.nytimes.com/2025/podcasts")
                    .put("language", "en")
                    .put("kind", "ranked")
                    .put("sourceType", "editorial")
                    .put("completeness", "complete")
                    .put("coverage", JSONObject().put("collected", 12).put("total", 12))
                    .put(
                        "sections",
                        JSONArray().put(
                            JSONObject()
                                .put("name", "overall")
                                .put("title", "")
                                .put("ranked", true)
                                .put("entries", longEntries)
                        )
                    )
            )
            .put(
                JSONObject()
                    .put("id", "other")
                    .put("outlet", "Platform")
                    .put("year", 2025)
                    .put("title", "平台年度精选")
                    .put("url", "https://platform.example.com/picks")
                    .put("language", "zh")
                    .put("kind", "alphabetical")
                    .put("sourceType", "platform_chart")
                    .put("completeness", "complete")
                    .put("coverage", JSONObject().put("collected", 1).put("total", 1))
                    .put(
                        "sections",
                        JSONArray().put(
                            JSONObject()
                                .put("name", "overall")
                                .put("title", "")
                                .put("ranked", false)
                                .put("entries", JSONArray().put(entry(null, "平台节目", "s0")))
                        )
                    )
            )
            .put(
                JSONObject()
                    .put("id", "award")
                    .put("outlet", "Awards")
                    .put("year", 2024)
                    .put("title", "2024 行业奖")
                    .put("url", "https://awards.example.com/2024")
                    .put("language", "zh")
                    .put("kind", "unranked")
                    .put("sourceType", "industry_award")
                    .put("completeness", "complete")
                    .put("coverage", JSONObject().put("collected", 2).put("total", 2))
                    .put(
                        "sections",
                        JSONArray().put(
                            JSONObject()
                                .put("name", "overall")
                                .put("title", "")
                                .put("ranked", false)
                                .put(
                                    "entries",
                                    JSONArray()
                                        .put(entry(null, "奖项 A", "s0"))
                                        .put(entry(null, "奖项 B", "s1"))
                                )
                        )
                    )
            )
            .put(
                JSONObject()
                    .put("id", "channel")
                    .put("outlet", "Apple Podcasts")
                    .put("year", 2025)
                    .put("title", "2025 热门频道")
                    .put("url", "https://podcasts.apple.com/cn/charts")
                    .put("language", "zh")
                    .put("kind", "ranked")
                    .put("sourceType", "platform_chart")
                    .put("subject", "channel")
                    .put("completeness", "complete")
                    .put("coverage", JSONObject().put("collected", 1).put("total", 1))
                    .put(
                        "sections",
                        JSONArray().put(
                            JSONObject()
                                .put("name", "overall")
                                .put("title", "")
                                .put("ranked", true)
                                .put(
                                    "entries",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("rank", 1)
                                            .put("name", "频道甲")
                                            .put("subtitle", "制作方")
                                    )
                                )
                        )
                    )
            )
        val shows = JSONArray()
            .put(
                JSONObject()
                    .put("id", "s0")
                    .put("name", "Show 0")
                    .put("language", "en")
                    .put("feedUrl", "https://example.com/a.xml")
                    .put("author", "主播甲")
                    .put("genre", "科技")
                    .put("episodeCount", 10)
            )
            .put(
                JSONObject()
                    .put("id", "s1")
                    .put("name", "Show 1")
                    .put("language", "en")
                    .put("feedUrl", JSONObject.NULL)
                    .put("author", "主播乙")
                    .put("feedStatus", "platform_only")
            )
            .put(
                JSONObject()
                    .put("id", "s2")
                    .put("name", "Show 2")
                    .put("language", "en")
                    .put("feedUrl", "https://example.com/c.xml")
            )
        return requireNotNull(
            YearEndArchive.parse(
                JSONObject()
                    .put("schemaVersion", 1)
                    .put("generatedAt", "2026-12-25T10:00:00Z")
                    .put("lists", lists)
                    .put("shows", shows)
                    .toString()
            )
        )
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

    /** 只落年度档案的选择/筛选/分页状态；订阅、外链、打开节目等外部动作只记录意图。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.SelectYearEndAll -> s.copy(
            yeAllYears = true, yeYear = 0, yeListId = "", yeSection = 0, yePage = 0,
        )
        is ExIntent.SelectYearEndYear -> s.copy(
            yeAllYears = false, yeYear = i.year, yeListId = "", yeSection = 0, yePage = 0,
        )
        is ExIntent.SelectYearEndList -> {
            val list = s.yearEndArchive?.lists?.firstOrNull { it.id == i.id }
            if (list == null) s else s.copy(
                yeAllYears = false, yeYear = list.year, yeListId = list.id, yeSection = 0, yePage = 0,
            )
        }
        is ExIntent.SelectYearEndSection -> s.copy(yeSection = i.index.coerceAtLeast(0), yePage = 0)
        is ExIntent.SelectYearEndPage -> s.copy(yePage = i.page)
        is ExIntent.SetYearEndLanguage -> s.copy(yeLanguage = i.language, yeSection = 0, yePage = 0)
        is ExIntent.SetYearEndSource -> s.copy(yeSourceType = i.sourceType, yeSection = 0, yePage = 0)
        is ExIntent.SetYearEndSubject -> s.copy(
            extras = s.extras.copy(yeSubject = i.subject),
            yeListId = "", yeSection = 0, yePage = 0,
        )
        ExIntent.OpenYearEnd -> s.copy(view = ExView.YearEnd)
        ExIntent.CloseYearEndShow -> s.copy(yearPreview = null)
        else -> s
    }

    @Test
    fun year_end_view_focus_shows_masthead_filters_rail_and_first_page_of_ten() {
        launch(ExUiState(view = ExView.YearEnd, yearEndArchive = yearEndArchive()))
        // 报头与统计（「提及」为统计标签唯一文案）
        compose.onNodeWithText("年度档案").assertExists()
        compose.onNodeWithText("2024—2025").assertExists()
        compose.onNodeWithText("提及").assertExists()
        compose.onAllNodesWithText("原榜").onFirst().assertExists()
        // 年份、类型、语言筛选条
        compose.onNodeWithTag("ye-year-all").assertExists()
        compose.onNodeWithTag("ye-year-2025").assertExists()
        compose.onNodeWithTag("ye-year-2024").assertExists()
        compose.onNodeWithTag("ye-source-all").assertExists()
        compose.onNodeWithTag("ye-source-editorial").assertExists()
        compose.onNodeWithTag("ye-source-platform_chart").assertExists()
        compose.onNodeWithTag("ye-subject-show").assertExists()
        compose.onNodeWithTag("ye-subject-episode").assertExists()
        compose.onNodeWithTag("ye-subject-channel").assertExists()
        compose.onNodeWithTag("ye-lang-all").assertExists()
        compose.onNodeWithTag("ye-lang-zh").assertExists()
        // 默认聚焦最新年第一份榜：纯文字索引 + 标题 + 口径
        compose.onNodeWithTag("ye-rail").assertExists()
        // 标题同时出现在纯文字索引卡与聚焦区头部
        compose.onAllNodesWithText("年度十二佳").assertCountEquals(2)
        compose.onNodeWithText("原榜 nytimes.com ↗").assertExists()
        compose.onNodeWithText("收录 12 / 12").assertExists()
        compose.onNodeWithText("01 / 02").assertExists()
        // 第 1 页 10 条（01..12 中仅前 10 条进入当前页，卡片下标 0..9）
        compose.onNodeWithTag("ye-cards").assertExists()
        compose.onAllNodesWithTag("ye-card-0").assertCountEquals(1)
        compose.onAllNodesWithTag("ye-card-9").assertCountEquals(1)
        compose.onAllNodesWithTag("ye-card-10").assertCountEquals(0)
        compose.onNodeWithTag("ex-year-end").performScrollToNode(hasTestTag("ye-pager-label"))
        compose.onNodeWithTag("ye-pager-label").assertExists()
        compose.onNodeWithText("第 1/2 页 · 共 12 条").assertExists()
        compose.onNodeWithTag("ex-year-end").performScrollToNode(hasTestTag("ye-card-0"))
        // 节目资料文案
        compose.onAllNodesWithText("科技 · 10 集 · 主播甲").onFirst().assertExists()
        // 订阅 / 平台限定 / 待匹配 / 作品条目四态（默认 yeOnFeeds 为空：s0 与 s2 可订阅，s1、缺失 show 与作品条目只读）
        compose.onAllNodesWithText("已订阅").assertCountEquals(0)
        compose.onAllNodesWithText("平台限定").assertCountEquals(1)
        compose.onAllNodesWithText("待匹配").assertCountEquals(6)
        compose.onAllNodesWithText("单集作品").assertCountEquals(1)
        compose.onAllNodesWithText("未关联节目档案").assertCountEquals(7)
        compose.onNodeWithTag("ye-subscribe-0").assertExists()
        compose.onNodeWithTag("ye-subscribe-2").assertExists()
        compose.onAllNodesWithTag("ye-subscribe-1").assertCountEquals(0)
    }

    @Test
    fun subscribed_feed_shows_subscribed_state_from_on_feeds() {
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yeOnFeeds = setOf("https://example.com/a.xml"),
            )
        )
        // 规范化后的 s0 feed 命中 yeOnFeeds → 已订阅；s2 仍是订阅按钮
        compose.onAllNodesWithText("已订阅").assertCountEquals(1)
        compose.onNodeWithText("已订阅").assertExists()
        compose.onNodeWithTag("ye-subscribe-0").assertDoesNotExist()
        compose.onNodeWithTag("ye-subscribe-2").assertExists()
    }

    @Test
    fun filters_and_rail_stepping_emit_intents() {
        launch(ExUiState(view = ExView.YearEnd, yearEndArchive = yearEndArchive()))
        compose.onNodeWithTag("ye-source-link").performClick()
        assertEquals(ExIntent.OpenYearEndLink("https://www.nytimes.com/2025/podcasts"), intents.last())

        // 下一榜 → other，再上一榜 → long（状态随意图更新，按钮启用态跟着变化）
        compose.onNodeWithTag("ye-next-list").performClick()
        assertEquals(ExIntent.SelectYearEndList("other"), intents.last())
        assertEquals("other", state.yeListId)
        compose.onNodeWithTag("ye-prev-list").performClick()
        assertEquals(ExIntent.SelectYearEndList("long"), intents.last())
        assertEquals("long", state.yeListId)

        compose.onNodeWithTag("ye-year-2024").performClick()
        assertEquals(ExIntent.SelectYearEndYear(2024), intents.last())
        assertEquals(2024, state.yeYear)
        compose.onNodeWithTag("ye-year-all").performClick()
        assertEquals(ExIntent.SelectYearEndAll, intents.last())
        assertTrue(state.yeAllYears)
        compose.onNodeWithTag("ye-source-editorial").performClick()
        assertEquals(ExIntent.SetYearEndSource("editorial"), intents.last())
        compose.onNodeWithTag("ye-source-all").performClick()
        assertEquals(ExIntent.SetYearEndSource(""), intents.last())
        compose.onNodeWithTag("ye-lang-zh").performClick()
        assertEquals(ExIntent.SetYearEndLanguage("zh"), intents.last())
        compose.onNodeWithTag("ye-lang-all").performClick()
        assertEquals(ExIntent.SetYearEndLanguage(""), intents.last())
        compose.onNodeWithTag("ye-subject-channel").performClick()
        assertEquals(ExIntent.SetYearEndSubject("channel"), intents.last())
        assertEquals("channel", state.yeSubject)
        compose.onNodeWithTag("ye-subject-show").performClick()
        assertEquals(ExIntent.SetYearEndSubject("show"), intents.last())
        assertEquals("show", state.yeSubject)
    }

    @Test
    fun second_page_shows_remaining_entries_and_pager_emits_navigation() {
        launch(ExUiState(view = ExView.YearEnd, yearEndArchive = yearEndArchive(), yePage = 1))
        compose.onNodeWithTag("ye-card-10").assertExists()
        compose.onNodeWithTag("ye-card-11").assertExists()
        compose.onAllNodesWithTag("ye-card-0").assertCountEquals(0)
        compose.onNodeWithText("第 2/2 页 · 共 12 条").assertExists()
        compose.onNodeWithTag("ex-year-end").performScrollToNode(hasTestTag("ye-pager-next"))
        // 已是末页：「下一页」禁用不派发
        var before = intents.size
        compose.onNodeWithTag("ye-pager-next").performClick()
        assertEquals(before, intents.size)
        // 上一页回第 1 页：状态 yePage 归零，卡片换回 01..10、分页口径更新
        compose.onNodeWithTag("ye-pager-prev").performClick()
        assertEquals(ExIntent.SelectYearEndPage(0), intents.last())
        assertEquals(0, state.yePage)
        compose.onNodeWithTag("ex-year-end").performScrollToNode(hasTestTag("ye-pager-next"))
        compose.onNodeWithText("第 1/2 页 · 共 12 条").assertExists()
        compose.onNodeWithTag("ye-card-0").assertExists()
        compose.onAllNodesWithTag("ye-card-10").assertCountEquals(0)
        before = intents.size
        compose.onNodeWithTag("ye-pager-next").performClick()
        assertEquals(ExIntent.SelectYearEndPage(1), intents.last())
        assertTrue(intents.size > before)
    }

    @Test
    fun all_years_directory_lists_text_rows_without_covers_and_emits_select() {
        launch(ExUiState(view = ExView.YearEnd, yearEndArchive = yearEndArchive(), yeAllYears = true))
        compose.onNodeWithTag("ye-dir-long").assertExists()
        compose.onNodeWithTag("ye-dir-other").assertExists()
        compose.onNodeWithTag("ye-dir-award").assertExists()
        compose.onAllNodesWithTag("ye-card-0").assertCountEquals(0)
        compose.onAllNodesWithTag("ye-rail").assertCountEquals(0)
        compose.onAllNodesWithText("2025").onFirst().assertExists()
        compose.onAllNodesWithText("2024").onFirst().assertExists()
        compose.onNodeWithTag("ex-year-end").performScrollToNode(hasTestTag("ye-dir-award"))
        compose.onNodeWithTag("ye-dir-award").performClick()
        assertEquals(ExIntent.SelectYearEndList("award"), intents.last())
    }

    @Test
    fun channel_subject_renders_read_only_channel_rows_and_keeps_filters() {
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                extras = ExUiExtras(yeSubject = "channel"),
            )
        )
        compose.onAllNodesWithText("2025 热门频道").onFirst().assertExists()
        compose.onNodeWithText("频道甲").assertExists()
        compose.onNodeWithText("制作方").assertExists()
        compose.onAllNodesWithText("平台限定").assertCountEquals(0)
        compose.onAllNodesWithText("待匹配").assertCountEquals(0)
        compose.onAllNodesWithTag("ye-subscribe-0").assertCountEquals(0)
        compose.onAllNodesWithText("频道").onFirst().assertExists()
        compose.onNodeWithTag("ye-subject-channel").performClick()
        assertEquals(ExIntent.SetYearEndSubject("channel"), intents.last())
    }

    @Test
    fun empty_filter_result_shows_empty_hint() {
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yeAllYears = false,
                yeYear = 2025,
                yeLanguage = "zh",
                yeSourceType = "industry_award",
            )
        )
        compose.onNodeWithText("该筛选下暂无原榜").assertExists()
    }

    @Test
    fun preview_sheet_shows_ranks_episodes_and_subscribe_action() {
        val preview = ExYearPreview(
            showId = "s0",
            feedUrl = "https://example.com/a.xml",
            loading = false,
            episodes = listOf(
                ExYearEpisode("最新一集", "2025-01-02", 125),
                ExYearEpisode("上一集", "2024-12-26", 0),
            ),
        )
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yearPreview = preview,
            )
        )
        compose.onNodeWithTag("ye-preview").assertExists()
        compose.onNodeWithText("Show 0").assertExists()
        compose.onAllNodesWithText("科技").onFirst().assertExists()
        compose.onAllNodesWithText("10 集").onFirst().assertExists()
        compose.onAllNodesWithText("主播甲").onFirst().assertExists()
        compose.onAllNodesWithText("The New York Times 2025 · 第 1 名").onFirst().assertExists()
        compose.onNodeWithText("最近单集").assertExists()
        compose.onNodeWithText("最新一集").assertExists()
        compose.onNodeWithText("2025-01-02  ·  2:05").assertExists()
        compose.onNodeWithText("上一集").assertExists()

        compose.onNodeWithTag("ye-subscribe").performClick()
        assertEquals(
            ExIntent.SubscribeYearEndShow("https://example.com/a.xml", "Show 0"),
            intents.last(),
        )
        // 点浮层外遮罩（顶部空白区域）关闭预览
        compose.onNodeWithTag("ye-preview-scrim").performTouchInput { click(Offset(40f, 200f)) }
        assertEquals(ExIntent.CloseYearEndShow, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithTag("ye-preview").assertCountEquals(0)
    }

    @Test
    fun preview_close_button_dismisses_sheet() {
        val preview = ExYearPreview(
            showId = "s0",
            feedUrl = "https://example.com/a.xml",
            loading = true,
        )
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yearPreview = preview,
            )
        )
        compose.onNodeWithContentDescription("关闭节目预览").performClick()
        assertEquals(ExIntent.CloseYearEndShow, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithTag("ye-preview").assertCountEquals(0)
    }

    @Test
    fun preview_sheet_switches_to_view_show_when_subscribed_and_handles_pending_and_no_feed() {
        val subscribed = ExYearPreview(
            showId = "s0",
            feedUrl = "https://example.com/a.xml",
            subscribedShowId = "s0",
        )
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yearPreview = subscribed,
            )
        )
        compose.onNodeWithTag("ye-view-show").performClick()
        assertEquals(ExIntent.OpenShow("s0"), intents.last())
    }

    @Test
    fun preview_sheet_pending_and_unsubscribable_states_are_read_only() {
        val pending = ExYearPreview(
            showId = "s0",
            feedUrl = "https://example.com/a.xml",
            pending = true,
        )
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yearPreview = pending,
            )
        )
        compose.onNodeWithText("正在订阅…").assertExists()
        compose.onAllNodesWithTag("ye-subscribe").assertCountEquals(0)
        compose.onAllNodesWithTag("ye-view-show").assertCountEquals(0)

        // 无公开源节目：只读提示，无主操作
        state = state.copy(
            yearPreview = ExYearPreview(
                showId = "s1",
                feedUrl = "",
            )
        )
        compose.waitForIdle()
        compose.onAllNodesWithText("平台限定").onFirst().assertExists()
        compose.onAllNodesWithTag("ye-subscribe").assertCountEquals(0)
    }

    @Test
    fun preview_sheet_loading_error_and_empty_episode_states() {
        val loading = ExYearPreview(showId = "s0", feedUrl = "https://example.com/a.xml", loading = true)
        launch(
            ExUiState(
                view = ExView.YearEnd,
                yearEndArchive = yearEndArchive(),
                yearPreview = loading,
            )
        )
        compose.onNodeWithText("正在获取最近单集…").assertExists()
        state = state.copy(yearPreview = loading.copy(loading = false, error = "无法获取最近单集"))
        compose.waitForIdle()
        compose.onNodeWithText("无法获取最近单集").assertExists()
        state = state.copy(yearPreview = loading.copy(loading = false, episodes = emptyList()))
        compose.waitForIdle()
        compose.onNodeWithText("暂无单集").assertExists()
    }

    @Test
    fun loading_state_uses_animated_skeleton_until_archive_arrives() {
        launch(ExUiState(view = ExView.YearEnd, yearEndArchive = null))
        compose.onNodeWithTag("ye-loading").assertExists()
        compose.onNodeWithTag("ex-skeleton").assertExists()
        compose.onAllNodesWithText("正在加载年度档案…").assertCountEquals(0)
        state = state.copy(yearEndArchive = yearEndArchive())
        compose.waitForIdle()
        compose.onNodeWithTag("ye-loading").assertDoesNotExist()
        compose.onNodeWithTag("ex-skeleton").assertDoesNotExist()
        compose.onNodeWithText("年度档案").assertExists()
    }

    @Test
    fun discover_year_end_strip_shows_selected_random_podcasts_and_opens_preview() {
        val archive = YearEndArchive(
            lists = listOf(
                YearEndList(
                    id = "best",
                    outlet = "Test Radio",
                    year = 2025,
                    title = "Best Podcasts",
                    language = "en",
                    kind = "ranked",
                    sourceType = "editorial",
                    sections = listOf(
                        YearEndSection(
                            name = "overall",
                            ranked = true,
                            entries = listOf(
                                YearEndEntry(rank = 1, name = "Alpha Pod", showId = "a"),
                                YearEndEntry(rank = 2, name = "Beta Pod", showId = "b"),
                                YearEndEntry(rank = 3, name = "Gamma Pod", showId = "c"),
                            ),
                        )
                    ),
                )
            ),
            shows = listOf(
                YearEndShow(id = "a", name = "Alpha Pod", language = "en", artwork = "https://example.invalid/a.jpg"),
                YearEndShow(id = "b", name = "Beta Pod", language = "en", artwork = "https://example.invalid/b.jpg"),
                YearEndShow(id = "c", name = "Gamma Pod", language = "en", artwork = "https://example.invalid/c.jpg"),
            ),
        )
        launch(
            ExUiState(
                view = ExView.Discover,
                yearEndArchive = archive,
                discoverRandomShows = listOf("a", "b"),
                discover = ExpressiveMapping.discover(
                    shows = emptyList(),
                    episodesCount = { 0 },
                    subscribed = { false },
                    chip = null,
                ),
            )
        )
        compose.onNodeWithTag("ye-discover-random-row").assertExists()
        compose.onNodeWithTag("ye-random-card-a").assertExists()
        compose.onNodeWithTag("ye-random-card-b").assertExists()
        compose.onNodeWithTag("ye-random-card-c").assertDoesNotExist()
        compose.onNodeWithText("Alpha Pod").assertExists()
        compose.onNodeWithText("Test Radio 2025 · 第 1 名").assertExists()
        compose.onNodeWithContentDescription("年度榜单节目：Alpha Pod").performClick()
        assertTrue(intents.lastOrNull() == ExIntent.OpenYearEndShow("a"))
        // 状态里换一批随机 id，界面立即换成新的节目卡（每次进入发现页由 VM 重新抽取）。
        state = state.copy(discoverRandomShows = listOf("c"))
        compose.waitForIdle()
        compose.onNodeWithTag("ye-random-card-a").assertDoesNotExist()
        compose.onNodeWithTag("ye-random-card-b").assertDoesNotExist()
        compose.onNodeWithTag("ye-random-card-c").assertExists()
        compose.onNodeWithText("Gamma Pod").assertExists()
    }

    @Test
    fun discover_entry_opens_year_end() {
        launch(
            ExUiState(
                view = ExView.Discover,
                yearEndArchive = yearEndArchive(),
                discover = ExpressiveMapping.discover(
                    shows = emptyList(),
                    episodesCount = { 0 },
                    subscribed = { false },
                    chip = null,
                ),
            )
        )
        compose.onNodeWithContentDescription("年度榜单").performClick()
        assertTrue(intents.lastOrNull() == ExIntent.OpenYearEnd)
    }
}