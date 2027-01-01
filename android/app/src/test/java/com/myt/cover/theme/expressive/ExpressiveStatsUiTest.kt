package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「收听统计」界面验收：首页入口（随统计模块开关显隐）/ 本月三瓦片 / 最近 7 天柱（分钟数、最高值、
 * 默认今天、选中摘要）/ 点柱展开当天明细、再点收起 / 本月听最多 / 累计 / 节目收听时长（含下架节目兜底）/
 * 年度回顾月卡 / 空数据。视口拉高到 2400dp，保证 LazyColumn 各段一次布局完、断言不依赖滚动位置。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h2400dp-xxhdpi")
class ExpressiveStatsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun sampleMe(statsEnabled: Boolean = true, inboxUnread: Int = 0, historyCount: Int = 0) = ExMe(
        monthHours = 0, monthMinutes = 0, weekBars = emptyList(), weekLabel = "0 分",
        monthFinished = 0, streakDays = 0, monthRead = 0,
        inboxUnread = inboxUnread, queueCount = 0, historyCount = historyCount, downloadCount = 0,
        favoriteCount = 0, excerptCount = 0, bookmarkCount = 0, noteCount = 0,
        statsEnabled = statsEnabled,
    )

    private fun week() = listOf(
        ExStatBar("2026-12-20", "日", 20, 0L, today = false),
        ExStatBar("2026-12-21", "一", 21, 600_000L, today = false), // 10 分钟
        ExStatBar("2026-12-22", "二", 22, 1_800_000L, today = false), // 30 分钟
        ExStatBar("2026-12-23", "三", 23, 3_600_000L, today = false), // 60 分钟
        ExStatBar("2026-12-24", "四", 24, 1_200_000L, today = false), // 20 分钟
        ExStatBar("2026-12-25", "五", 25, 0L, today = false),
        ExStatBar("2026-12-26", "六", 26, 5_400_000L, today = true), // 90 分钟
    )

    private fun stats() = ExStats(
        monthTotalMs = 9_000_000L, // 2.5 小时
        monthFinished = 12,
        monthRead = 4,
        streakDays = 5,
        weekBars = week(),
        monthTop = listOf(
            ExStatShow(eps[0].show, eps[0].show.id, eps[0].show.name, eps[0].show.cat, 5_400_000L, 3),
        ),
        totalMs = 11_700_000L, // 3 小时 15 分钟
        listenedCount = 42,
        finishedCount = 18,
        progressCount = 7,
        topShows = listOf(
            ExStatShow(eps[1].show, eps[1].show.id, eps[1].show.name, eps[1].show.cat, 3_600_000L, 2),
            ExStatShow(null, "gone", "旧节目", "", 600_000L, 1),
        ),
        year = 2026,
        yearMonths = (1..12).map { m ->
            when (m) {
                12 -> ExStatMonth(12, 9_000_000L, 12, 6, 1_500_000L, current = true)
                11 -> ExStatMonth(11, 18_000_000L, 6, 6, 3_000_000L, current = false)
                else -> ExStatMonth(m, 0L, 0, 0, 0L, current = false)
            }
        },
    )

    private fun emptyStats() = ExStats(
        monthTotalMs = 0L,
        monthFinished = 0,
        monthRead = 0,
        streakDays = 0,
        weekBars = week().map { it.copy(totalMs = 0L) },
        monthTop = emptyList(),
        totalMs = 0L,
        listenedCount = 0,
        finishedCount = 0,
        progressCount = 0,
        topShows = emptyList(),
        year = 0,
        yearMonths = emptyList(),
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.OpenStats -> s.copy(view = ExView.Stats, sheet = ExSheet.None, statsDay = -1, statsDate = "")
        is ExIntent.SelectStatDay -> if (s.statsDay == i.index) {
            s.copy(statsDay = -1, statsDate = "", statsDayDetail = emptyList())
        } else {
            s.copy(
                statsDay = i.index,
                statsDate = i.date,
                statsDayDetail = if (i.date == "2026-12-23") {
                    listOf(ExStatDayEpisode("第一集的那期", 600_000L))
                } else {
                    emptyList()
                },
            )
        }
        ExIntent.Back -> s.copy(view = ExView.Home, statsDay = -1, statsDate = "", statsDayDetail = emptyList())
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
    fun home_header_stats_entry_opens_stats_and_hides_when_module_off() {
        launch(ExUiState(episodes = eps, nowPlayingId = eps[0].id, me = sampleMe()))
        // SimpMusic 风页头：统计入口收进「我的」页「数据 › 收听统计」。
        compose.onNodeWithContentDescription("我的").performClick()
        assertEquals(ExIntent.OpenMe, intents.last())
        compose.onNodeWithText("收听统计").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())
        assertEquals(ExView.Stats, state.view)
        // 统计页页头标题只此一处；尚未拿到数据时只出页头，不出假数字
        compose.onAllNodesWithText("收听统计").assertCountEquals(1)
        compose.onAllNodesWithText("最近 7 天").assertCountEquals(0)
    }

    @Test
    fun home_hides_stats_entry_when_stats_module_disabled() {
        launch(ExUiState(episodes = eps, nowPlayingId = eps[0].id, statsEnabled = false, me = sampleMe(statsEnabled = false)))
        // 首页不再堆入口：顶栏只有「我的」头像、筛选胶囊与外观圆钮。
        compose.onAllNodesWithContentDescription("收听统计").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("收听历史").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("收件箱").assertCountEquals(0)
        // 进入「我的」：统计模块关闭时「数据 › 收听统计」整行不出现；历史 / 收件箱快捷方式照常。
        compose.onNodeWithContentDescription("我的").performClick()
        compose.onAllNodesWithText("收听统计").assertCountEquals(0)
        compose.onNodeWithText("历史").assertExists()
        compose.onNodeWithText("收件箱").assertExists()
    }

    @Test
    fun stats_renders_month_tiles_week_bars_top_shows_total_and_year() {
        launch(ExUiState(view = ExView.Stats, episodes = eps, nowPlayingId = eps[0].id, stats = stats()))
        compose.onAllNodesWithText("收听统计").assertCountEquals(1)

        // 本月三瓦片：时长与全站统一「X 小时 Y 分钟」；本月时长宽砖 + 听完 12 集 + 连续 5 天
        compose.onNodeWithText("本月时长").assertExists()
        compose.onAllNodesWithText("2 小时 30 分钟").assertCountEquals(2) // 本月时长瓦片 + 12 月卡
        compose.onNodeWithText("12").assertExists() // 听完 12 集
        compose.onNodeWithText("5").assertExists() // 连续 5 天
        compose.onNodeWithText("天").assertExists()

        // 最近 7 天：最高值统一时长格式、柱顶只标有值的天数（零值不再画 0 与圆点）、默认选中今天
        compose.onNodeWithText("最高 1 小时 30 分钟").assertExists()
        // 柱顶带分钟单位，避免裸数字不知道量纲
        for (label in listOf("90分", "60分", "30分", "20分", "10分")) compose.onNodeWithText(label).assertExists()
        compose.onAllNodesWithText("0分").assertCountEquals(0) // 零时长柱不显示「0 分」标签
        compose.onNodeWithText("26 日 · 1 小时 30 分钟").assertExists()
        compose.onAllNodesWithText("26 日明细").assertCountEquals(0)

        // 本月听最多的节目：副标题只留分类，右侧统一时长
        compose.onNodeWithText("本月听最多的节目").assertExists()
        compose.onAllNodesWithText(eps[0].show.name)[0].assertExists()
        compose.onNodeWithText("1 小时 30 分钟 · ${eps[0].show.cat}").assertDoesNotExist()
        compose.onAllNodesWithText("90 分").assertCountEquals(0)

        // 累计收听
        compose.onNodeWithText("累计收听").assertExists()
        compose.onNodeWithText("3 小时 15 分钟").assertExists()
        compose.onNodeWithText("听过单集").assertExists()
        compose.onNodeWithText("听完单集").assertExists()
        compose.onNodeWithText("有进度单集").assertExists()
        compose.onNodeWithText("42").assertExists()
        compose.onNodeWithText("18").assertExists()
        compose.onNodeWithText("7").assertExists()

        // 节目收听时长：副标题只留分类、右侧统一时长；下架节目无空分隔
        compose.onNodeWithText("节目收听时长").assertExists()
        compose.onNodeWithText(eps[1].show.name).assertExists()
        compose.onNodeWithText("1 小时 · ${eps[1].show.cat}").assertDoesNotExist()
        compose.onNodeWithText("旧节目").assertExists()
        compose.onNodeWithText("10 分钟").assertExists()
        compose.onAllNodesWithText("10 分").assertCountEquals(0)
        compose.onAllNodesWithText("10 分钟 · ").assertCountEquals(0)

        // 年度回顾：默认停在当前月与上一月（不再停在一月全零空卡）
        compose.onNodeWithText("年度回顾").assertExists()
        compose.onNodeWithText("2026").assertExists()
        compose.onNodeWithText("12 月").assertExists()
        compose.onNodeWithText("11 月").assertExists()
        compose.onNodeWithText("12 集 · 日均 25 分钟").assertExists()
        compose.onNodeWithText("6 集 · 日均 50 分钟").assertExists()
        // 横滑回一月：零收听月份仍照常排卡，只是显示「0 分钟」
        compose.onNodeWithTag("ex-stat-year-months").performScrollToIndex(0)
        compose.onNodeWithText("1 月").assertExists()
        compose.onAllNodesWithText("0 分钟").onFirst().assertExists()
        assertTrue(intents.isEmpty())
    }

    @Test
    fun stats_week_bar_click_expands_day_detail_and_second_tap_collapses() {
        launch(ExUiState(view = ExView.Stats, episodes = eps, stats = stats()))
        compose.onNodeWithText("三").performClick()
        assertEquals(ExIntent.SelectStatDay(3, "2026-12-23"), intents.last())
        compose.onNodeWithText("23 日 · 1 小时").assertExists()
        compose.onNodeWithText("23 日明细").assertExists()
        compose.onNodeWithText("没有明细").assertDoesNotExist()
        compose.onNodeWithText("第一集的那期").assertExists()
        compose.onAllNodesWithText("10 分钟").assertCountEquals(2) // 节目行副标题 + 当天明细行

        compose.onNodeWithText("收起").performClick()
        assertEquals(ExIntent.SelectStatDay(3, "2026-12-23"), intents.last())
        compose.onAllNodesWithText("23 日明细").assertCountEquals(0)
        compose.onAllNodesWithText("第一集的那期").assertCountEquals(0)
        compose.onNodeWithText("26 日 · 1 小时 30 分钟").assertExists()
    }

    @Test
    fun stats_selected_day_without_entries_shows_empty_detail_and_summary() {
        launch(
            ExUiState(
                view = ExView.Stats,
                episodes = eps,
                stats = stats(),
                statsDay = 1,
                statsDate = "2026-12-21",
                statsDayDetail = emptyList(),
            ),
        )
        // 非今天、非空柱：摘要按选中日算；明细为空时明说
        compose.onNodeWithText("21 日 · 10 分钟").assertExists()
        compose.onNodeWithText("21 日明细").assertExists()
        compose.onNodeWithText("没有明细").assertExists()
        compose.onNodeWithText("收起").performClick()
        assertEquals(ExIntent.SelectStatDay(1, "2026-12-21"), intents.last())
    }

    @Test
    fun stats_back_returns_home_and_empty_data_shows_zero_state() {
        launch(ExUiState(view = ExView.Stats, episodes = eps, stats = emptyStats()))
        // 本月没有任何时长：三瓦片与「本月听最多的节目」整块不出现
        compose.onAllNodesWithText("本月时长").assertCountEquals(0)
        compose.onAllNodesWithText("本月听最多的节目").assertCountEquals(0)
        // 7 天柱仍在，但无收听时明说暂无，不再显示「最高 0 分钟」；今天摘要为「没有收听」
        compose.onNodeWithText("最近 7 天").assertExists()
        compose.onNodeWithText("最近 7 天暂无收听").assertExists()
        compose.onNodeWithText("26 日 · 没有收听").assertExists()
        // 累计为零 / 节目列表空态 / 年度无数据不出年份
        compose.onNodeWithText("累计收听").assertExists()
        compose.onNodeWithText("0 分钟").assertExists()
        compose.onNodeWithText("还没有收听记录").assertExists()
        compose.onNodeWithText("年度回顾").assertExists()
        compose.onAllNodesWithText("2026").assertCountEquals(0)

        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }
}