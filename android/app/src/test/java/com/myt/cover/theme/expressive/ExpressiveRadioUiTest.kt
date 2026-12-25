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
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
 * 表现力主题「电台」界面验收：目录 / 分类 / 收藏 / 点台 / 在播卡片 / 电台胶囊 / 加载·错误·空态。
 * 所有用例保持 isPlaying=false（在播卡片显示「播放电台」），需要暂停态时单独置 isPlaying=true。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveRadioUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private val stations = listOf(
        ExStation(id = "s1", name = "BBC Radio 4", meta = "英国 · 谈话 · 文化"),
        ExStation(id = "s2", name = "KEXP 90.3 FM", meta = "美国 · 独立音乐"),
        ExStation(id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士", isLive = true),
    )

    private fun radioState() = ExUiState(
        view = ExView.Radio,
        isPlaying = false,
        radioStations = stations,
        radioOnAir = stations[2],
        radioNowLine = "Kind of Blue · Miles Davis",
    )

    /** 只落导航/分类/浮层这类界面态；业务意图（点台 / 收藏 / 播放 / 节目单）只记录，由断言核对。 */
    private fun baseDetail(id: String): ExStationDetail? {
        val st = stations.firstOrNull { it.id == id } ?: return null
        return ExStationDetail(station = st, place = st.meta, meta = "", isLive = st.isLive)
    }

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenRadio -> s.copy(view = ExView.Radio, sheet = ExSheet.None)
        is ExIntent.SetRadioCategory -> s.copy(
            radioCategory = i.key,
            radioStations = when (i.key) {
                ExRadioCat.Favorites.key -> stations.filter { it.isFavorite }
                ExRadioCat.Mine.key -> stations.filter { it.id.startsWith("custom:") }
                else -> stations
            },
        )
        is ExIntent.OpenStation -> s.copy(
            sheet = ExSheet.Station,
            radioDetailId = i.id,
            radioDetail = s.radioDetail?.takeIf { it.station.id == i.id } ?: baseDetail(i.id),
        )
        ExIntent.OpenAddStation -> s.copy(sheet = ExSheet.AddStation, stationAddName = "", stationAddUrl = "")
        is ExIntent.SetStationAddName -> s.copy(stationAddName = i.text)
        is ExIntent.SetStationAddUrl -> s.copy(stationAddUrl = i.text)
        ExIntent.SubmitAddStation -> if (s.stationAddName.isNotBlank() && s.stationAddUrl.startsWith("http")) {
            s.copy(sheet = ExSheet.None, stationAddName = "", stationAddUrl = "")
        } else {
            s
        }
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, radioDetailId = null, radioDetail = null)
        is ExIntent.RemoveCustomStation -> s.copy(sheet = ExSheet.None, radioDetailId = null, radioDetail = null)
        ExIntent.Back -> s.copy(view = ExView.Home)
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
    fun dock_has_radio_tab_and_home_radio_mini_bar_opens_radio_view() {
        // 首页有活动电台但无当前单集：底部出现电台胶囊（台名 + 在播行 + 播放键）
        launch(
            ExUiState(
                view = ExView.Home,
                radioStations = stations,
                radioOnAir = stations[2],
                radioNowLine = "Kind of Blue · Miles Davis",
            )
        )
        compose.onNodeWithText("FIP").assertExists()
        compose.onNodeWithText("Kind of Blue · Miles Davis").assertExists()
        compose.onNodeWithContentDescription("播放电台").assertExists() // 电台胶囊上的圆键

        // 点胶囊主体 → 回电台页；首页消失后胶囊不叠在电台页上（页内只有在播卡片这一个播放键）
        compose.onNodeWithText("FIP").performClick()
        assertEquals(ExIntent.OpenRadio, intents.last())
        compose.onAllNodesWithText("电台").assertCountEquals(2) // 页头大标题 + Dock 标签
        compose.onAllNodesWithContentDescription("播放电台").assertCountEquals(1)
        compose.onNodeWithText("新闻").assertExists() // 进入的是电台页（分类胶囊就位）
        compose.onNodeWithText("KEXP 90.3 FM").assertExists() // 目录列表也在
    }

    @Test
    fun radio_view_renders_header_chips_on_air_card_and_station_rows() {
        launch(radioState())
        compose.onAllNodesWithText("电台").assertCountEquals(2) // 页头大标题 + Dock 标签
        // 分类胶囊
        compose.onNodeWithText("全部").assertExists()
        compose.onNodeWithText("收藏").assertExists()
        compose.onNodeWithText("新闻").assertExists()
        compose.onNodeWithText("音乐").assertExists()
        // 在播卡片（活动台 FIP 同时出现在卡片与列表行）：台名 + 在播曲目 + 播放键
        compose.onAllNodesWithText("FIP").assertCountEquals(2)
        compose.onNodeWithText("Kind of Blue · Miles Davis").assertExists()
        compose.onNodeWithContentDescription("播放电台").assertExists()
        // 台列表：台名、副标题、播放圆键（对齐经典行：收藏改在详情浮层里）
        compose.onNodeWithText("BBC Radio 4").assertExists()
        compose.onNodeWithText("英国 · 谈话 · 文化").assertExists()
        compose.onNodeWithText("KEXP 90.3 FM").assertExists()
        compose.onNodeWithText("美国 · 独立音乐").assertExists()
        compose.onNodeWithContentDescription("播放 BBC Radio 4").assertExists()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").assertExists()
        // 刷新键
        compose.onNodeWithContentDescription("刷新电台目录").assertExists()
    }

    @Test
    fun radio_actions_dispatch_real_intents() {
        launch(radioState())
        // 切分类
        compose.onNodeWithText("音乐").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Music.key), intents.last())
        // 点行尾播放圆键 → 播放；点台一行（非播放键）→ 打开电台详情浮层
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
        compose.onNodeWithText("KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        assertEquals(ExSheet.Station, state.sheet)
        state = radioState() // 浮层关掉再测底层页的其它按钮
        // 在播卡片播放键
        compose.onNodeWithContentDescription("播放电台").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
        // 刷新
        compose.onNodeWithContentDescription("刷新电台目录").performClick()
        assertEquals(ExIntent.RetryRadio, intents.last())
    }

    @Test
    fun radio_on_air_card_shows_pause_when_playing() {
        launch(radioState().copy(isPlaying = true))
        compose.onNodeWithContentDescription("暂停电台").assertExists()
        compose.onNodeWithContentDescription("暂停电台").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
    }

    @Test
    fun radio_view_with_episode_now_playing_shows_episode_bar_not_radio_bar() {
        // 电台停在后台、当前在播单集：迷你胶囊归单集（上一集/播放/下一集），电台只在页内出现
        val ep = ExpressiveDemoData.episodes().first()
        launch(
            ExUiState(
                view = ExView.Home,
                episodes = listOf(ep),
                nowPlayingId = ep.id,
                radioStations = stations,
                radioOnAir = stations[2],
            )
        )
        compose.onAllNodesWithContentDescription("暂停电台").assertCountEquals(0)
        compose.onAllNodesWithText("Kind of Blue · Miles Davis").assertCountEquals(0)
        compose.onAllNodesWithText("FIP").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("播放电台").assertCountEquals(0)
    }

    @Test
    fun radio_loading_state_shows_status_text() {
        launch(radioState().copy(radioStations = emptyList(), radioOnAir = null, radioNowLine = "", radioLoading = true))
        compose.onNodeWithText("正在加载电台目录…").assertExists()
        compose.onAllNodesWithText("暂无电台").assertCountEquals(0)
    }

    @Test
    fun radio_error_state_shows_retry_and_dispatches_RetryRadio() {
        launch(
            radioState().copy(
                radioStations = emptyList(),
                radioOnAir = null,
                radioNowLine = "",
                radioError = "电台目录加载失败，请检查网络",
            )
        )
        compose.onNodeWithText("电台目录加载失败，请检查网络").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RetryRadio, intents.last())
    }

    @Test
    fun radio_empty_favorites_and_empty_catalog_have_distinct_labels() {
        launch(radioState().copy(radioStations = emptyList(), radioOnAir = null, radioNowLine = ""))
        compose.onNodeWithText("暂无电台").assertExists()
        // 切到收藏空态：文案改成「还没有收藏电台」
        compose.onNodeWithText("收藏").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Favorites.key), intents.last())
        compose.onNodeWithText("还没有收藏电台").assertExists()
    }

    @Test
    fun radio_on_air_live_asr_entry_bar_and_panel() {
        val liveId = "radio:s3"
        // 模块开 + 活动台：在播卡片有实时识别入口，点按发 LiveToggle；未识别时不显示停止键与识别面板
        launch(radioState().copy(radioLiveId = liveId))
        compose.onNodeWithContentDescription("实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)

        // 直播识别中：入口变「停止实时识别」（再点发 LiveToggle），页内出现识别条（跟随直播 + 最新文本 + 复制 / 停止）与识别行面板
        val lines = listOf(
            ExLiveLine(0.0, "0:00", "这里是 FIP，正在直播。"),
            ExLiveLine(4.0, "0:04", "接下来这首歌来自新专辑。"),
        )
        state = radioState().copy(
            radioLiveId = liveId,
            live = ExLiveAsr(on = true, episodeId = liveId, stream = true, text = lines.last().text, lines = lines),
        )
        compose.onNodeWithContentDescription("停止实时识别").assertExists().performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onNodeWithText("跟随直播").assertExists()
        compose.onNodeWithText(lines.last().text).assertExists() // 识别条最新文本
        compose.onAllNodesWithText(lines.first().text).assertCountEquals(1) // 识别行面板第一行
        compose.onNodeWithContentDescription("复制本次实时识别的全部行（带时间戳）").assertExists()
        compose.onNodeWithText("停止").assertExists()

        // 会话属于其它媒体（单集的实时识别）：电台页不显示识别条与识别行
        state = radioState().copy(
            radioLiveId = liveId,
            live = ExLiveAsr(
                on = true,
                episodeId = "ep-0",
                stream = false,
                text = "另一集的识别",
                lines = listOf(ExLiveLine(0.0, "0:00", "另一集的识别行")),
            ),
        )
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
        compose.onAllNodesWithText("另一集的识别行").assertCountEquals(0)
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)

        // 模块关闭：在播卡片不再给入口
        state = radioState().copy(radioLiveId = liveId, live = ExLiveAsr(moduleOn = false))
        compose.onAllNodesWithContentDescription("实时识别").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
    }

    @Test
    fun radio_mine_category_shows_add_action_and_empty_state() {
        launch(radioState().copy(radioStations = emptyList(), radioOnAir = null, radioNowLine = ""))
        compose.onNodeWithText("我的电台").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Mine.key), intents.last())
        assertEquals(ExRadioCat.Mine.key, state.radioCategory)
        // 空态文案 + 顶部「添加电台」入口；本机列表不显示目录刷新键
        compose.onNodeWithText("还没有自建电台").assertExists()
        compose.onAllNodesWithContentDescription("刷新电台目录").assertCountEquals(0)
        compose.onNodeWithContentDescription("添加电台").performClick()
        assertEquals(ExIntent.OpenAddStation, intents.last())
        assertEquals(ExSheet.AddStation, state.sheet)
    }

    @Test
    fun station_detail_sheet_shows_info_actions_now_playing_and_schedule() {
        val detail = ExStationDetail(
            station = stations[1].copy(isFavorite = false),
            place = "美国 · 旧金山",
            meta = "独立音乐 · MP3 · 128 kbps",
            isCustom = false,
            isLive = false,
            isPlaying = false,
            homepage = "https://kexp.org",
            schedule = ExRadioScheduleView(
                providerLine = "NPO Radio 1 · 荷兰时间 · 缓存",
                currentTitle = "文化访谈",
                currentPresenter = "主播乙",
                currentRemaining = "还有 90 分钟",
                programs = listOf(
                    ExProgramRow("08:00", "早间新闻", "主播甲", "已播出", 2),
                    ExProgramRow("10:00", "文化访谈", "主播乙", "正在播出", 1),
                ),
            ),
        )
        launch(radioState().copy(sheet = ExSheet.Station, radioDetailId = "s2", radioDetail = detail))
        // 台名标题 + 台信息
        compose.onNodeWithText("美国 · 旧金山").assertExists()
        compose.onNodeWithText("独立音乐 · MP3 · 128 kbps").assertExists()
        // 主行动：非活动台显示「收听直播」/「收藏」；自建台专属的移除不出现
        compose.onNodeWithText("收听直播").assertExists()
        compose.onAllNodesWithText("收藏").assertCountEquals(2) // 底层分类胶囊 + 浮层按钮
        compose.onAllNodesWithText("收藏").onLast().performClick()
        assertEquals(ExIntent.ToggleRadioFavorite("s2"), intents.last())
        compose.onAllNodesWithText("从我的电台移除").assertCountEquals(0)
        compose.onNodeWithText("打开电台主页").assertExists()
        // 节目单：来源行 + 正在播出卡 + 全天行
        compose.onNodeWithText("今天节目单").assertExists()
        compose.onNodeWithText("NPO Radio 1 · 荷兰时间 · 缓存").assertExists()
        compose.onAllNodesWithText("正在播出").assertCountEquals(2) // 正在播出卡 + 当前节目行状态
        compose.onNodeWithText("还有 90 分钟").assertExists()
        compose.onAllNodesWithText("文化访谈").assertCountEquals(2) // 正在播出卡 + 节目行
        compose.onNodeWithText("早间新闻").assertExists()
        compose.onNodeWithText("已播出").assertExists()

        // 操作派发（浮层在底层电台页之上：遍历顺序里浮层节点在前，取第一个）
        compose.onNodeWithText("打开电台主页").performClick()
        assertEquals(ExIntent.OpenStationHomepage("https://kexp.org"), intents.last())
        // 关闭键
        compose.onNodeWithContentDescription("关闭电台详情").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        assertEquals(ExSheet.None, state.sheet)

        // 重新打开：点「收听直播」→ 播放这个台并收起浮层
        state = radioState().copy(sheet = ExSheet.Station, radioDetailId = "s2", radioDetail = detail)
        compose.onNodeWithText("收听直播").performClick()
        assertEquals(listOf(ExIntent.PlayStation("s2"), ExIntent.CloseSheet), intents.takeLast(2))
        assertEquals(ExSheet.None, state.sheet)
    }

    @Test
    fun station_detail_live_playing_custom_and_schedule_error_variants() {
        val customStation = ExStation(id = "custom:1", name = "我的电台", meta = "https://stream.example/live")
        val liveDetail = ExStationDetail(
            station = customStation,
            place = "网络电台",
            meta = "",
            isCustom = true,
            isLive = true,
            isPlaying = true,
            homepage = null,
            nowTitle = "So What",
            nowSecondary = "Miles Davis · Kind of Blue",
            nowSource = "SomaFM",
            schedule = ExRadioScheduleView(error = "HTTP 500"),
        )
        launch(
            radioState().copy(
                radioStations = listOf(customStation),
                radioCategory = ExRadioCat.Mine.key,
                radioOnAir = customStation.copy(isLive = true),
                radioLiveId = "radio:custom:1",
                isPlaying = true,
                radioNowLine = "So What",
                sheet = ExSheet.Station,
                radioDetailId = "custom:1",
                radioDetail = liveDetail,
            )
        )
        // 活动且播放中：主按钮变「暂停直播」；自建台可移除；无主页
        compose.onNodeWithText("暂停直播").assertExists()
        compose.onNodeWithText("从我的电台移除").assertExists()
        compose.onAllNodesWithText("打开电台主页").assertCountEquals(0)
        // 在播元数据
        compose.onNodeWithText("正在播放").assertExists()
        compose.onNodeWithText("· SomaFM").assertExists()
        compose.onAllNodesWithText("So What").onFirst().assertExists() // 迷你胶囊 + 浮层在播块
        compose.onNodeWithText("Miles Davis · Kind of Blue").assertExists()
        // 节目单失败态：错误文案 + 重试
        compose.onNodeWithText("节目单获取失败：HTTP 500").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RetryRadioSchedule, intents.last())
        // 暂停直播 → ToggleRadioPlay
        compose.onNodeWithText("暂停直播").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
        // 移除自建台 → RemoveCustomStation 并收起浮层
        compose.onNodeWithText("从我的电台移除").performClick()
        assertEquals(ExIntent.RemoveCustomStation("custom:1"), intents.last())
        assertEquals(ExSheet.None, state.sheet)
        assertNull(state.radioDetail)

        // 活动但已暂停 → 「继续直播」；节目单加载中 → 状态文案
        state = radioState().copy(
            sheet = ExSheet.Station,
            radioDetailId = "s3",
            radioDetail = ExStationDetail(
                station = stations[2],
                place = "法国",
                isLive = true,
                isPlaying = false,
                schedule = ExRadioScheduleView(loading = true),
            ),
        )
        compose.onNodeWithText("继续直播").assertExists()
        compose.onNodeWithText("正在加载节目单…").assertExists()

        // 不支持节目单 → 「暂无节目单」
        state = radioState().copy(
            sheet = ExSheet.Station,
            radioDetailId = "s3",
            radioDetail = ExStationDetail(station = stations[2], place = "法国", schedule = ExRadioScheduleView(unsupported = true)),
        )
        compose.onNodeWithText("暂无节目单").assertExists()
        compose.onAllNodesWithText("正在加载节目单…").assertCountEquals(0)
    }

    @Test
    fun add_station_sheet_inputs_submit_and_cancel() {
        launch(radioState().copy(sheet = ExSheet.AddStation))
        // 标题 + 关闭键
        compose.onNodeWithText("添加电台").assertExists()
        compose.onNodeWithContentDescription("关闭添加电台").assertExists()
        // 输入名称：草稿落到状态；清空键发空串
        compose.onNodeWithContentDescription("电台名称").performClick()
        compose.onNodeWithContentDescription("电台名称").performTextInput("我的电台")
        assertEquals(ExIntent.SetStationAddName("我的电台"), intents.last())
        assertEquals("我的电台", state.stationAddName)
        compose.onNodeWithContentDescription("清空电台名称").performClick()
        assertEquals(ExIntent.SetStationAddName(""), intents.last())
        assertEquals("", state.stationAddName)
        // 再填名称与地址后提交 → 收起浮层并清空草稿
        compose.onNodeWithContentDescription("电台名称").performTextInput("我的电台")
        compose.onNodeWithContentDescription("https://… 直播流地址").performClick()
        compose.onNodeWithContentDescription("https://… 直播流地址").performTextInput("https://stream.example/live")
        assertEquals(ExIntent.SetStationAddUrl("https://stream.example/live"), intents.last())
        compose.onNodeWithText("添加").performClick()
        assertEquals(ExIntent.SubmitAddStation, intents.last())
        assertEquals(ExSheet.None, state.sheet)
        assertTrue(state.stationAddName.isEmpty() && state.stationAddUrl.isEmpty())

        // 取消 → CloseSheet
        state = radioState().copy(sheet = ExSheet.AddStation, stationAddName = "草稿")
        compose.onNodeWithText("取消").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        assertEquals(ExSheet.None, state.sheet)
        assertFalse(state.sheet == ExSheet.AddStation)
    }
}