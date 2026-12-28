package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 已订阅播客「更新日历」：
 * 月历网格（实心点已更新 / 空心环预计更新，只标未超期 / 今天浅主色圆 / 选中日实心主色圆）→ 选中日明细 →
 *「即将更新」+「已超期」两个预测列表；预测口径由 [ReleaseCalendarRules] 覆盖，这里验证映射与页面交互
 *（选日、翻月、回今天、空态、入口、点击意图）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveCalendarUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone: ZoneId = ZoneId.systemDefault()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun at(y: Int, m: Int, d: Int, h: Int = 10): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private fun day(y: Int, m: Int, d: Int): Long =
        LocalDateTime.of(y, m, d, 0, 0).atZone(zone).toInstant().toEpochMilli()

    private fun show(id: String, name: String) = Show(
        id = id, slug = id, name = name, host = "", freq = "", cat = "", c1 = 0xFF336699, c2 = 0xFF114477,
        mono = name.take(1), unread = 0,
    )

    private fun ep(id: String, showId: String, pub: Long?) = Episode(
        id = id, showId = showId, title = "第 $id 集", dateLabel = "", durationSec = 1800,
        audioUrl = null, isSample = true, pubDateMs = pub,
    )

    // 2026-12-28 是周一。甲：每周一更，下集预计今天；乙：双周更（平均 14 天一更），今天已发 b3，下集 2027-01-11；
    // 丙：每周二更但上一集 12-15（预计 12-22 已过 → 超期 6 天，不回填今天）；丁：只有一集 → 不可预测。
    private val shows = listOf(show("a", "节目甲"), show("b", "节目乙"), show("c", "节目丙"), show("d", "节目丁"))
    private val epsByShow = mapOf(
        "a" to listOf(ep("a1", "a", at(2026, 12, 7)), ep("a2", "a", at(2026, 12, 14)), ep("a3", "a", at(2026, 12, 21))),
        "b" to listOf(ep("b1", "b", at(2026, 11, 30)), ep("b2", "b", at(2026, 12, 14)), ep("b3", "b", at(2026, 12, 28))),
        "c" to listOf(ep("c1", "c", at(2026, 12, 1)), ep("c2", "c", at(2026, 12, 8)), ep("c3", "c", at(2026, 12, 15))),
        "d" to listOf(ep("d1", "d", at(2026, 12, 20))),
    )

    private fun fixtureCalendar(): ExCalendar = ExpressiveMapping.calendar(
        shows = shows,
        subscribedIds = shows.map { it.id }.toSet(),
        episodesOf = { epsByShow[it].orEmpty() },
        favorites = setOf("a3"),
        downloaded = setOf("b3"),
        newIds = setOf("a2"),
        nowMs = at(2026, 12, 28),
    )

    private fun meFixture() = ExMe(
        monthHours = 0, monthMinutes = 0, weekBars = emptyList(), weekLabel = "0 分",
        monthFinished = 0, streakDays = 0, monthRead = 0, inboxUnread = 0, queueCount = 0,
        historyCount = 0, downloadCount = 0, favoriteCount = 0, excerptCount = 0, bookmarkCount = 0,
        noteCount = 0, statsEnabled = true,
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetCalendarMonth -> s.copy(calendarMonth = i.month, calendarDayMs = -1L)
        is ExIntent.SelectCalendarDay -> s.copy(calendarDayMs = i.dayMs)
        ExIntent.CalendarToday -> s.copy(calendarMonth = -1, calendarDayMs = -1L)
        is ExIntent.OpenLibrary -> s.copy(view = ExView.Library)
        is ExIntent.OpenCalendar -> s.copy(view = ExView.Calendar, calendarMonth = -1, calendarDayMs = -1L)
        else -> s
    }

    private fun launch(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intent ->
                    intents += intent
                    state = reduce(state, intent)
                })
            }
        }
    }

    private fun texts(text: String): Int =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun calendarState() = ExUiState(
        view = ExView.Calendar,
        dateLabel = "12月28日 星期一",
        calendar = fixtureCalendar(),
    )

    @Test
    fun mapping_builds_released_days_and_predictions() {
        val cal = fixtureCalendar()
        assertEquals(day(2026, 12, 28), cal.todayMs)
        assertEquals(4, cal.subscribed)
        assertEquals(1, cal.unpredicted)
        // 按预计日期升序：丙（预计 12-22，超期 6 天）、甲（今天 12-28）、乙（2027-01-11）
        assertEquals(listOf("c", "a", "b"), cal.predictions.map { it.show.id })
        val c = cal.predictions[0]
        assertEquals(day(2026, 12, 22), c.dueDayMs)
        assertEquals(6, c.overdueDays)
        assertEquals("每周二更新", c.scheduleLabel)
        assertEquals(day(2026, 12, 15), c.lastDayMs)
        val a = cal.predictions[1]
        assertEquals(day(2026, 12, 28), a.dueDayMs)
        assertEquals(0, a.overdueDays)
        assertEquals("每周一更新", a.scheduleLabel)
        val b = cal.predictions[2]
        assertEquals(day(2027, 1, 11), b.dueDayMs)
        assertEquals(0, b.overdueDays)
        assertEquals("平均 14 天一更", b.scheduleLabel)
        // 已发布单集（映射回 ExEpisode 并保留收藏 / 下载 / 新集标记）
        val dec14 = cal.releasedByDay[day(2026, 12, 14)].orEmpty()
        assertEquals(listOf("a2", "b2"), dec14.map { it.id })
        assertTrue(dec14[0].isNew)
        val today = cal.releasedByDay[day(2026, 12, 28)].orEmpty()
        assertEquals(listOf("b3"), today.map { it.id })
        assertTrue(today[0].isDownloaded)
        assertNotNull(cal.releasedByDay[day(2026, 12, 20)])
    }

    @Test
    fun grid_marks_today_released_and_only_upcoming_predictions() {
        launch(calendarState())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-cal-month").assertExists()
        compose.onNodeWithText("2026年12月").assertExists()
        // 今天：1 集更新 + 1 个预计（甲）；超期的丙不落到今天的格子里
        compose.onNodeWithTag("ex-cal-day-2026-12-28")
            .assert(hasContentDescription("12月28日，今天，更新 1 集，预计更新 1 个", substring = true))
        // 12-22：丙的预计日已经过去（超期）→ 不在网格上标预计
        compose.onNodeWithTag("ex-cal-day-2026-12-22")
            .assert(!hasContentDescription("预计更新", substring = true))
        // 12-14：甲、乙各一集
        compose.onNodeWithTag("ex-cal-day-2026-12-14")
            .assert(hasContentDescription("更新 2 集", substring = true))
        // 12-20：丁单独一集，无预测
        compose.onNodeWithTag("ex-cal-day-2026-12-20")
            .assert(hasContentDescription("更新 1 集", substring = true))
            .assert(!hasContentDescription("预计更新", substring = true))
        // 选中日（默认今天）明细：已更新 b3 + 预计节目甲（今天）；超期的丙不混进今天的明细
        compose.onNodeWithText("今天 · 12月28日 周一").assertExists()
        compose.onNodeWithText("1 集更新").assertExists()
        compose.onNodeWithTag("ex-cal-ep-b3").assertExists()
        compose.onNodeWithTag("ex-cal-pred-day-a")
            .assert(hasText("节目甲", substring = true))
            .assert(hasText("上次 12月21日 · 每周一更新", substring = true))
            .assert(hasText("今天", substring = true))
        compose.onNodeWithTag("ex-cal-pred-day-c").assertDoesNotExist()
        assertTrue(texts("第 b3 集") >= 1)
        // 「即将更新」整表：2 个节目（甲、乙）；乙排最后，预计 1月11日，平均 14 天一更，上次 12月28日
        compose.onNodeWithTag("ex-calendar").performScrollToNode(hasText("即将更新"))
        compose.onNodeWithText("2 个节目").assertExists()
        compose.onNodeWithTag("ex-calendar").performScrollToNode(hasTestTag("ex-cal-pred-up-b"))
        compose.onNodeWithTag("ex-cal-pred-up-b")
            .assert(hasText("上次 12月28日 · 平均 14 天一更", substring = true))
            .assert(hasText("1月11日", substring = true))
        // 「已超期」列表：1 个节目（丙），显示超期天数与原预计日
        compose.onNodeWithTag("ex-calendar").performScrollToNode(hasTestTag("ex-cal-pred-up-c"))
        compose.onNodeWithText("已超期").assertExists()
        compose.onNodeWithText("1 个节目").assertExists()
        compose.onNodeWithTag("ex-cal-pred-up-c")
            .assert(hasText("上次 12月15日 · 每周二更新", substring = true))
            .assert(hasText("超期 6 天", substring = true))
            .assert(hasText("预计 12月22日", substring = true))
    }

    @Test
    fun selecting_a_day_switches_the_day_detail() {
        launch(calendarState())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-cal-day-2026-12-14").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("12月14日 周一").assertExists()
        compose.onNodeWithText("2 集更新").assertExists()
        compose.onNodeWithTag("ex-cal-ep-a2").assertExists()
        compose.onNodeWithTag("ex-cal-ep-b2").assertExists()
        // 没有更新的日子给出空提示
        compose.onNodeWithTag("ex-cal-day-2026-12-10").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("12月10日 周四").assertExists()
        compose.onNodeWithText("这一天没有节目更新").assertExists()
    }

    @Test
    fun month_arrows_switch_month_and_today_button_resets() {
        launch(calendarState())
        compose.waitForIdle()
        compose.onNodeWithContentDescription("下个月").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2027年1月").assertExists()
        // 非本月且未选日：不显示选中日明细；本月 12-28 只作为 1 月网格开头的补位格出现
        assertTrue(compose.onAllNodesWithText("今天 · ", substring = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("ex-cal-day-2026-12-28").assertExists()
        // 1 月网格里 2027-01-11 标出乙的预计更新（空心环）
        compose.onNodeWithTag("ex-cal-day-2027-1-11")
            .assert(hasContentDescription("预计更新 1 个", substring = true))
        // 点补位格（12-28）：切回 2026 年 12 月并选中当天
        compose.onNodeWithTag("ex-cal-day-2026-12-28").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2026年12月").assertExists()
        compose.onNodeWithText("今天 · 12月28日 周一").assertExists()
        // 回今天：不在本月时也能一键回到今天所在月并选中今天
        compose.onNodeWithContentDescription("下个月").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2027年1月").assertExists()
        compose.onNodeWithContentDescription("回到今天").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2026年12月").assertExists()
        compose.onNodeWithText("今天 · 12月28日 周一").assertExists()
        // 往前翻两个月
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2026年10月").assertExists()
    }

    @Test
    fun taps_send_play_and_open_show_intents() {
        launch(calendarState())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-cal-ep-b3").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.PlayEpisode("b3", openPlayer = true)), intents)
        intents.clear()
        compose.onNodeWithTag("ex-cal-pred-day-a").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenShow("a")), intents)
        intents.clear()
        compose.onNodeWithTag("ex-calendar").performScrollToNode(hasTestTag("ex-cal-pred-up-b"))
        // 滚到视口最低处时该行会落在悬浮底栏之下（底栏在页面转场之外叠放）；这里直接触发语义点击验证意图。
        compose.onNodeWithTag("ex-cal-pred-up-b").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf<ExIntent>(ExIntent.OpenShow("b")), intents)
        intents.clear()
        compose.onNodeWithTag("ex-calendar").performScrollToNode(hasTestTag("ex-cal-pred-up-c"))
        compose.onNodeWithTag("ex-cal-pred-up-c").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf<ExIntent>(ExIntent.OpenShow("c")), intents)
    }

    @Test
    fun empty_state_without_subscriptions_links_to_library() {
        launch(ExUiState(view = ExView.Calendar, calendar = ExCalendar()))
        compose.waitForIdle()
        compose.onNodeWithText("还没有订阅节目").assertExists()
        compose.onNodeWithText("去我的播客").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenLibrary), intents)
    }

    @Test
    fun library_header_exposes_calendar_entry() {
        launch(ExUiState(view = ExView.Library, dateLabel = "12月28日 星期一"))
        compose.waitForIdle()
        compose.onNodeWithContentDescription("更新日历").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenCalendar), intents)
    }

    @Test
    fun me_page_exposes_calendar_entry() {
        launch(ExUiState(view = ExView.Me, me = meFixture(), dateLabel = "12月28日 星期一"))
        compose.waitForIdle()
        compose.onNodeWithTag("ex-me-list").performScrollToNode(hasText("更新日历"))
        compose.onNodeWithText("更新日历").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenCalendar), intents)
    }
}