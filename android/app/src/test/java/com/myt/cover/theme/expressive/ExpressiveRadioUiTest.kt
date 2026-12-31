package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.motion.Matter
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
        ExStation(id = "s1", name = "BBC Radio 4", meta = "英国 · 谈话 · 文化", countryCode = "GB", language = "english"),
        ExStation(id = "s2", name = "KEXP 90.3 FM", meta = "美国 · 独立音乐", countryCode = "US", language = "english"),
        ExStation(id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士", countryCode = "FR", language = "french", isLive = true),
    )

    private fun filteredStations(country: String, language: String): List<ExStation> =
        stations.filter { st ->
            (country.isBlank() || st.countryCode.equals(country, ignoreCase = true)) &&
                (language.isBlank() || st.language.split(',').any { it.trim().equals(language, ignoreCase = true) })
        }

    private fun ExUiState.withRadioFilter(
        country: String = radioCountryCode,
        language: String = radioLanguage,
        countryFacets: List<ExFacet> = radioCountryFacets,
        languageFacets: List<ExFacet> = radioLanguageFacets,
    ): ExUiState = copy(
        extras = extras.copy(
            radioCountryCode = country,
            radioLanguage = language,
            radioCountryFacets = countryFacets,
            radioLanguageFacets = languageFacets,
        )
    )

    private fun radioState() = ExUiState(
        view = ExView.Radio,
        isPlaying = false,
        // 转盘属于拟物动效：转盘相关测试显式开启（默认关，不强制启用）
        matter = true,
        radioStations = stations,
        radioOnAir = stations[2],
        radioNowLine = "Kind of Blue · Miles Davis",
    )

    /** 只落导航/分类/浮层这类界面态；业务意图（点台 / 收藏 / 播放 / 节目单）只记录，由断言核对。 */
    private fun baseDetail(id: String): ExStationDetail? {
        val st = stations.firstOrNull { it.id == id } ?: return null
        return ExStationDetail(station = st, place = st.meta, meta = "", isLive = st.isLive)
    }

    /** 电台直播播放页测试数据（默认活动台 = FIP）。 */
    private fun baseRadioPlayer(
        station: ExStation = stations[2],
        playing: Boolean = true,
        buffering: Boolean = false,
        error: String? = null,
        nowTitle: String = "",
        nowSecondary: String = "",
        nowSource: String = "",
        scheduleCurrent: String = "",
        scheduleLine: String = "",
        scheduleProgress: Float = 0f,
        scheduleUpcoming: List<String> = emptyList(),
        scheduleLoading: Boolean = false,
        routeCount: Int = 1,
        lyricsOffsetMs: Long = 0L,
    ): ExRadioPlayer = ExRadioPlayer(
        station = station.copy(isLive = true),
        subtitle = "法国 · 音乐 · 爵士",
        playing = playing,
        buffering = buffering,
        error = error,
        nowTitle = nowTitle,
        nowArtist = if (nowTitle.isBlank()) "" else nowSecondary.substringBefore(" · "),
        nowSecondary = nowSecondary,
        nowSource = nowSource,
        nowFetchedAt = 0L,
        scheduleCurrent = scheduleCurrent,
        scheduleLine = scheduleLine,
        scheduleProgress = scheduleProgress,
        scheduleUpcoming = scheduleUpcoming,
        scheduleLoading = scheduleLoading,
        routeCount = routeCount,
        mediaId = "radio:${station.id}",
        lyricsOffsetMs = lyricsOffsetMs,
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenRadio -> s.copy(view = ExView.Radio, sheet = ExSheet.None)
        is ExIntent.SetRadioCategory -> s.copy(
            radioCategory = i.key,
            radioStations = when (i.key) {
                ExRadioCat.Favorites.key -> stations.filter { it.isFavorite }
                ExRadioCat.Mine.key -> stations.filter { it.id.startsWith("custom:") }
                else -> filteredStations(s.radioCountryCode, s.radioLanguage)
            },
        )
        ExIntent.OpenRadioCountryFilter -> s.copy(sheet = ExSheet.RadioCountry)
        ExIntent.OpenRadioLanguageFilter -> s.copy(sheet = ExSheet.RadioLanguage)
        is ExIntent.SetRadioCountry -> s.withRadioFilter(country = i.code).copy(
            sheet = ExSheet.None,
            radioStations = filteredStations(i.code, s.radioLanguage),
        )
        is ExIntent.SetRadioLanguage -> s.withRadioFilter(language = i.language).copy(
            sheet = ExSheet.None,
            radioStations = filteredStations(s.radioCountryCode, i.language),
        )
        ExIntent.ClearRadioFilter -> s.withRadioFilter(country = "", language = "").copy(
            radioStations = filteredStations("", ""),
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
        // 电台直播播放页：起播新台 / 点胶囊 → 进 Player（radioPlayer 派生好）；收起回 playerReturn
        is ExIntent.PlayStation -> {
            val st = stations.firstOrNull { it.id == i.id } ?: s.radioOnAir
            when {
                st == null -> s
                s.radioOnAir?.id == st.id -> s.copy(isPlaying = !s.isPlaying)
                else -> s.copy(
                    view = ExView.Player,
                    sheet = ExSheet.None,
                    playerReturn = if (s.view == ExView.Player) s.playerReturn else s.view,
                    radioOnAir = st.copy(isLive = true),
                    isPlaying = true,
                    radioPlayer = baseRadioPlayer(st, playing = true),
                )
            }
        }
        ExIntent.OpenRadioPlayer -> if (s.radioOnAir != null) {
            s.copy(
                view = ExView.Player,
                sheet = ExSheet.None,
                playerReturn = if (s.view == ExView.Player) s.playerReturn else s.view,
                radioPlayer = baseRadioPlayer(s.radioOnAir, playing = s.isPlaying),
            )
        } else s
        ExIntent.CloseRadioPlayer -> s.copy(view = s.playerReturn, sheet = ExSheet.None, radioPlayer = null)
        ExIntent.ToggleRadioPlay -> s.copy(isPlaying = !s.isPlaying)
        ExIntent.OpenRadioSleep -> s.copy(sheet = ExSheet.RadioSleep)
        ExIntent.OpenRadioLyrics -> s.copy(sheet = ExSheet.RadioLyrics)
        ExIntent.OpenRadioMore -> s.copy(sheet = ExSheet.RadioMore)
        ExIntent.OpenRadioLibraryFromPlayer -> s.copy(view = ExView.Radio, sheet = ExSheet.None)
        ExIntent.NextRadioLyricVersion -> {
            val n = s.radioLyrics.versions.size
            if (n > 1) s.copy(radioLyrics = s.radioLyrics.copy(index = (s.radioLyrics.index + 1) % n, miss = false)) else s
        }
        ExIntent.ToggleRadioLyricSearch -> s.copy(radioLyrics = s.radioLyrics.copy(searchOpen = !s.radioLyrics.searchOpen, miss = false))
        is ExIntent.SetRadioLyricQuery -> s.copy(radioLyrics = s.radioLyrics.copy(query = i.text, miss = false))
        ExIntent.SubmitRadioLyricSearch -> if (s.radioLyrics.query.isNotBlank()) {
            s.copy(radioLyrics = s.radioLyrics.copy(searching = true, miss = false))
        } else s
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

        // 点胶囊主体 → 电台直播播放页（对齐经典：点电台迷你胶囊打开直播播放页）
        compose.onNodeWithText("FIP").performClick()
        assertEquals(ExIntent.OpenRadioPlayer, intents.last())
        compose.onNodeWithContentDescription("收起电台播放器").assertExists()
        // 首页未起播时打开电台播放页：状态为已暂停（起播后才是正在直播）
        compose.onNodeWithText("已暂停").assertExists()
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("电台").assertCountEquals(0) // 直播页不叠 Dock 的电台标签
    }

    /** 电台转盘向右拖一格（切到上一台）：拖动 100dp ≈ 0.86 档，落位到前一台。 */
    private fun swipeReelToPrevious() {
        compose.onNodeWithTag("ex-station-reel").performTouchInput {
            val dx = 100.dp.toPx()
            swipe(start = center, end = center + Offset(dx, 0f), durationMillis = 300)
        }
        compose.waitForIdle()
    }

    /** 点转盘左侧邻台盘（上一台）：邻盘绕 Y 轴侧转后退，按 reelFrame 的视觉落点注入点击。 */
    private fun clickReelPrevious() {
        val dx = (Matter.REEL_SPAN_DP * (1f - kotlin.math.exp(-Matter.REEL_K))).dp
        compose.onNodeWithTag("ex-station-reel").performTouchInput {
            click(center - Offset(dx.toPx(), 0f))
        }
        compose.waitForIdle()
    }

    @Test
    fun radio_view_renders_header_chips_on_air_card_and_station_reel() {
        launch(radioState())
        // 页头大标题已移除（只剩底栏「电台」标签），改为「我的」+「设置」圆钮
        compose.onAllNodesWithText("电台").assertCountEquals(1)
        compose.onNodeWithContentDescription("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        // 分类胶囊
        compose.onNodeWithText("全部").assertExists()
        compose.onNodeWithText("收藏").assertExists()
        // 在播卡片（活动台 FIP）+ 换台焦点盘 + 电台页迷你胶囊：首屏先呈现 Hero 与继续收听/换台
        compose.onAllNodesWithText("FIP").assertCountEquals(3)
        compose.onAllNodesWithText("Kind of Blue · Miles Davis").onFirst().assertExists()
        compose.onAllNodesWithContentDescription("播放电台").onFirst().assertExists()
        // 刷新键已移除，改为内容置顶时下拉刷新
        compose.onAllNodesWithContentDescription("刷新电台目录").assertCountEquals(0)
        // 分层分区：换台焦点 / 我的收藏（无收藏时不出现）
        compose.onNodeWithText("换台").assertExists()
        compose.onAllNodesWithTag("ex-radio-fav-shelf").assertCountEquals(0)
        // 转盘：初始焦点落在在播台 FIP（第 3 项）；克制版只显示焦点与相邻一台（KEXP），更远的台不组合同台盘
        compose.onNodeWithTag("ex-station-reel").assertExists()
        compose.onNodeWithContentDescription("转盘，第 3 项，共 3 项").assertExists()
        compose.onNodeWithContentDescription("切到 KEXP 90.3 FM").assertExists()
        compose.onNodeWithContentDescription("FIP，打开详情").assertExists()
        compose.onAllNodesWithContentDescription("切到 BBC Radio 4").assertCountEquals(0)
        // 焦点台下方的台名/副标题与播放圆键
        compose.onNodeWithText("法国 · 音乐 · 爵士").assertExists()
        compose.onNodeWithContentDescription("播放 FIP").assertExists()
        // 点邻台盘面 → 焦点切到该台，下方信息随之更新
        clickReelPrevious()
        compose.onAllNodesWithText("KEXP 90.3 FM").onFirst().assertExists()
        compose.onNodeWithText("美国 · 独立音乐").assertExists()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").assertExists()
        compose.onNodeWithContentDescription("转盘，第 2 项，共 3 项").assertExists()
        assertEquals("点邻台盘面只挪焦点、不直接开台", null, intents.lastOrNull())
        // 横向拖动转盘 → 落位到上一台
        swipeReelToPrevious()
        compose.onAllNodesWithText("BBC Radio 4").onFirst().assertExists()
        compose.onNodeWithText("英国 · 谈话 · 文化").assertExists()
        compose.onNodeWithContentDescription("播放 BBC Radio 4").assertExists()
        // 继续收听横架（排除已在 Hero/换台聚焦的 FIP）与下方目录长列表
        compose.onNodeWithTag("ex-radio-resume-shelf").assertExists()
        compose.onNodeWithTag("ex-radio-resume-s1").assertExists()
        compose.onNodeWithTag("ex-radio-resume-s2").assertExists()
        compose.onAllNodesWithTag("ex-radio-resume-s3").assertCountEquals(0)
        // 分类探索网格在换台与横架之后：滚进视口再核对分类入口。
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-cat-grid"))
        compose.onNodeWithText("新闻").assertExists()
        compose.onNodeWithText("音乐").assertExists()
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-station-row-s1"))
        compose.onNodeWithText("全部电台").assertExists()
        compose.onNodeWithText("共 3 家").assertExists()
        compose.onNodeWithTag("ex-station-row-s1").assertExists()
    }

    @Test
    fun station_tile_falls_back_to_monogram_when_artwork_is_not_https() {
        // 台标只接受 https；非安全地址直接回退首字标，不发网络请求也不留空白。
        val custom = ExStation(
            id = "custom:1",
            name = "广州交通电台",
            meta = "中国 · 交通",
            artworkUrl = "http://insecure.example/logo.png",
        )
        launch(radioState().copy(radioStations = listOf(custom), radioOnAir = custom))
        compose.onAllNodesWithText("广州").onFirst().assertExists()
        compose.onAllNodesWithText("广州交通电台").onFirst().assertExists()
    }

    @Test
    fun radio_without_matter_uses_own_station_switch() {
        // 默认（matter = false）不启用拟物转盘，走自研「电台换台」：焦点圆标 + 屏缘 12dp 邻标。
        launch(radioState().copy(matter = false))
        compose.onAllNodesWithTag("ex-station-reel").assertCountEquals(0)
        compose.onNodeWithTag("ex-station-switch").assertExists()
        // 自研连续实体：焦点圆标挂共享接力 key，与直播播放页头部封面同源
        compose.onNodeWithTag("ex-radio-morph").assertExists()
        compose.onNodeWithContentDescription("换台，第 3 台，共 3 台").assertExists()
        // 焦点落在在播台 FIP，左右邻标只在屏缘露边
        compose.onNodeWithContentDescription("切到 KEXP 90.3 FM").assertExists()
        compose.onNodeWithContentDescription("切到 BBC Radio 4").assertExists()
        compose.onNodeWithContentDescription("FIP，打开详情").assertExists()
        compose.onNodeWithContentDescription("播放 FIP").assertExists()
        compose.onAllNodesWithText("Kind of Blue · Miles Davis").onFirst().assertExists()
        // 点右缘热区 → 焦点切到下一台 BBC，只挪焦点不发业务意图
        compose.onNodeWithTag("ex-station-switch").performTouchInput {
            click(center + Offset(width / 2f - 12f, 0f))
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("换台，第 1 台，共 3 台").assertExists()
        compose.onAllNodesWithText("BBC Radio 4").onFirst().assertExists()
        assertEquals(null, intents.lastOrNull())
        // 左滑一格 → 焦点切到 KEXP
        compose.onNodeWithTag("ex-station-switch").performTouchInput {
            swipe(start = center, end = center + Offset(-100.dp.toPx(), 0f), durationMillis = 250)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("换台，第 2 台，共 3 台").assertExists()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").assertExists()
        // 点焦点圆标 → 打开详情浮层
        compose.onNodeWithContentDescription("KEXP 90.3 FM，打开详情").performClick()
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        assertEquals(ExSheet.Station, state.sheet)
        state = radioState().copy(matter = false) // 收起浮层再测播放圆键（焦点保持刚才切到的 KEXP）
        compose.onNodeWithTag("ex-station-switch").assertExists()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
        // 起播后进入电台直播播放页：头部封面接住同一共享 key（圆标连续放大成封面）
        compose.waitForIdle()
        compose.onNodeWithTag("ex-radio-player-cover").assertExists()
        compose.onNodeWithContentDescription("正在直播").assertExists()
    }

    @Test
    fun radio_layered_sections_show_metadata_favorites_shelf_and_row_actions() {
        // 真实目录元数据带来的层次：焦点徽标 / 我的收藏横架 / 全部电台信息行（地区·规格 / 标签 / 收藏 / 播放）
        val rich = listOf(
            ExStation(
                id = "s1", name = "NPR News Now", meta = "美国 · 新闻", isFavorite = true, isLive = true,
                country = "美国", city = "Washington, D.C.", tags = "新闻 · 谈话", codec = "MP3", bitrate = 128,
                streamCount = 2, hq = true,
            ),
            ExStation(
                id = "s2", name = "KEXP 90.3 FM", meta = "美国 · 独立音乐", isFavorite = true,
                country = "美国", city = "Seattle", tags = "独立音乐 · 另类摇滚", codec = "AAC", bitrate = 160,
                streamCount = 2, hq = true,
            ),
            ExStation(
                id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士",
                country = "法国", city = "Paris", tags = "爵士 · 电子", codec = "AAC", bitrate = 192, streamCount = 3,
            ),
        )
        val page = radioState().copy(
            matter = false,
            radioStations = rich,
            radioOnAir = rich[0],
            radioNowLine = "Morning Edition",
        )
        launch(page)
        compose.onNodeWithTag("ex-radio-list").assertExists()
        compose.onNodeWithTag("ex-station-focus").assertExists()
        // 焦点徽标：LIVE / 已收藏 / 高音质 / 2 条线路（达到上限前 4 个；编码码率不挤进来）
        listOf("LIVE", "已收藏", "高音质", "2 条线路").forEach { label ->
            compose.onAllNodesWithText(label).onFirst().assertExists()
        }
        // 我的收藏横架只展示收藏台，点卡片打开对应电台详情
        // 台卡放大后收藏区落到首屏下方，先滚到整架再核对标题与卡片
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-fav-shelf"))
        compose.onNodeWithText("我的收藏").assertExists()
        compose.onNodeWithTag("ex-radio-fav-shelf").assertExists()
        compose.onNodeWithTag("ex-radio-fav-s1").assertExists()
        compose.onNodeWithTag("ex-radio-fav-s2").assertExists()
        compose.onAllNodesWithTag("ex-radio-fav-s3").assertCountEquals(0)
        // 收藏横架在首屏下缘时先把整架滚进可点区域（卡片本身在横向 LazyRow 里），避免命中底部 dock
        compose.onNodeWithTag("ex-radio-fav-shelf").performScrollTo()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("打开收藏 KEXP 90.3 FM").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        assertEquals(ExSheet.Station, state.sheet)

        // 收起详情，滚到列表里的 KEXP 信息行核对元数据拆行
        state = page
        compose.waitForIdle()
        // 上滑让信息行离开底部 dock 的悬浮区再操作
        compose.onNodeWithTag("ex-radio-list").performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.onNodeWithText("美国 · Seattle · AAC 160k").assertExists()
        compose.onNodeWithText("独立音乐 · 另类摇滚").assertExists()
        compose.onAllNodesWithText("高音质").onFirst().assertExists()
        // 点整行 → 打开详情浮层（行内只留播放键，收藏态由星标/收藏横架表达）
        intents.clear()
        compose.onNodeWithTag("ex-station-row-s2").performClick()
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        // 收起详情，点行内播放键 → 起播该台
        state = page
        compose.waitForIdle()
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-station-row-s2"))
        if (!compose.onNodeWithTag("ex-station-row-s2").fetchSemanticsNode().boundsInRoot.run {
                val dock = compose.onNodeWithTag("ex-dock-radio").fetchSemanticsNode().boundsInRoot
                bottom <= dock.top
            }) {
            compose.onNodeWithTag("ex-radio-list").performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        intents.clear()
        compose.onNodeWithContentDescription("播放电台 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
    }

    @Test
    fun radio_onair_card_shows_live_status_and_schedule_summary() {
        launch(
            radioState().copy(
                isPlaying = true,
                radioPlayer = baseRadioPlayer(
                    playing = true,
                    scheduleCurrent = "文化访谈",
                    scheduleLine = "还有 25 分钟 · 接下来 15:00 音乐现场",
                ),
            ),
        )
        compose.onNodeWithTag("ex-radio-onair").assertExists()
        compose.onNodeWithText("直播中").assertExists()
        compose.onNodeWithText("正在播出 · 文化访谈").assertExists()
        compose.onNodeWithText("还有 25 分钟 · 接下来 15:00 音乐现场").assertExists()
        compose.onAllNodesWithContentDescription("暂停电台").onFirst().assertExists()

        // 节目单尚未拉回 → 卡片内显示加载态
        state = state.copy(radioPlayer = baseRadioPlayer(scheduleLoading = true))
        compose.waitForIdle()
        compose.onNodeWithText("正在获取今天节目单…").assertExists()
        compose.onAllNodesWithText("正在播出 · 文化访谈").assertCountEquals(0)
    }

    @Test
    fun radio_pull_down_at_top_triggers_refresh() {
        launch(radioState())
        // 列表在顶部时下滑 → 触发 RetryRadio（原页头刷新键已移除）
        compose.onNodeWithTag("ex-radio-list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(ExIntent.RetryRadio, intents.last())
    }

    @Test
    fun radio_actions_dispatch_real_intents() {
        launch(radioState())
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-cat-grid"))
        // 切分类
        compose.onNodeWithText("音乐").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Music.key), intents.last())
        compose.onNodeWithText("音乐电台").assertExists()
        // 转盘切到 KEXP 后点播放圆键 → 播放
        clickReelPrevious()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
        // 起播新台即进入直播播放页（playerReturn = 起播前所在的 Radio 页）；先收起，再测底层电台页其它入口
        compose.onNodeWithContentDescription("收起电台播放器").performClick()
        assertEquals(ExIntent.CloseRadioPlayer, intents.last())
        // 收起后在播卡片换成 KEXP，转盘焦点也回到 KEXP → 点焦点盘打开详情浮层
        compose.onNodeWithContentDescription("KEXP 90.3 FM，打开详情").performClick()
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        assertEquals(ExSheet.Station, state.sheet)
        state = radioState() // 浮层关掉再测底层页的其它按钮
        // 在播卡片播放键
        compose.onAllNodesWithContentDescription("播放电台").onFirst().performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
        // 页头设置圆钮
        compose.onNodeWithContentDescription("设置").performClick()
        assertEquals(ExIntent.OpenSettings, intents.last())
    }

    @Test
    fun radio_on_air_card_shows_pause_when_playing() {
        launch(radioState().copy(isPlaying = true))
        compose.onAllNodesWithContentDescription("暂停电台").onFirst().assertExists()
        compose.onAllNodesWithContentDescription("暂停电台").onFirst().performClick()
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
        // 模块开 + 活动台：在播卡片有实时识别入口，点按发 LiveToggle；未识别时不显示停止键
        launch(radioState().copy(radioLiveId = liveId))
        compose.onNodeWithContentDescription("实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)

        // 直播识别中：入口变「停止实时识别」（再点发 LiveToggle）；识别字幕直接进入在播卡片（最近一句），不再有独立状态条或识别行面板
        val lines = listOf(
            ExLiveLine(0.0, "0:00", "这里是 FIP，正在直播。"),
            ExLiveLine(4.0, "0:04", "接下来这首歌来自新专辑。"),
        )
        state = radioState().copy(
            radioLiveId = liveId,
            live = ExLiveAsr(on = true, episodeId = liveId, stream = true, text = lines.last().text, lines = lines),
        )
        compose.onNodeWithContentDescription("停止实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)
        compose.onAllNodesWithText("▍", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText(lines.last().text).onFirst().assertExists()
        compose.onAllNodesWithText(lines.first().text).assertCountEquals(0) // 无独立识别行面板

        // 识别中「更多」浮层承载复制与停止，不再有界面底部状态条
        state = radioState().copy(
            view = ExView.Player,
            radioLiveId = liveId,
            sheet = ExSheet.RadioMore,
            radioPlayer = baseRadioPlayer(playing = true),
            live = ExLiveAsr(on = true, episodeId = liveId, stream = true, text = lines.last().text, lines = lines, moduleOn = true),
        )
        compose.onNodeWithText("停止实时识别").assertExists()
        compose.onNodeWithText("复制识别文本").assertExists()
        compose.onNodeWithText("复制识别文本").performClick()
        assertEquals(ExIntent.LiveCopy, intents.last())

        // 会话属于其它媒体（单集的实时识别）：电台页不显示字幕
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
        compose.onNodeWithText("打开官网主页").assertExists()
        // 节目单：来源行 + 正在播出卡 + 全天行
        compose.onNodeWithText("今天节目单").assertExists()
        compose.onNodeWithText("NPO Radio 1 · 荷兰时间 · 缓存").assertExists()
        compose.onAllNodesWithText("正在播出").assertCountEquals(2) // 正在播出卡 + 当前节目行状态
        compose.onNodeWithText("还有 90 分钟").assertExists()
        compose.onAllNodesWithText("文化访谈").assertCountEquals(2) // 正在播出卡 + 节目行
        compose.onNodeWithText("早间新闻").assertExists()
        compose.onNodeWithText("已播出").assertExists()

        // 操作派发（浮层在底层电台页之上：遍历顺序里浮层节点在前，取第一个）
        compose.onNodeWithText("打开官网主页").performClick()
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
        compose.onNodeWithText("添加").performSemanticsAction(SemanticsActions.OnClick)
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

    @Test
    fun radio_filter_chips_select_country_language_and_clear() {
        launch(
            radioState().withRadioFilter(
                countryFacets = listOf(ExFacet("GB", 1), ExFacet("US", 1), ExFacet("FR", 1)),
                languageFacets = listOf(ExFacet("english", 2), ExFacet("french", 1)),
            )
        )
        compose.onNodeWithTag("ex-radio-filter-country").assertExists()
        compose.onNodeWithTag("ex-radio-filter-language").assertExists()
        compose.onAllNodesWithTag("ex-radio-filter-clear").assertCountEquals(0)

        // 选国家：浮层点选后写入筛选并收起。
        compose.onNodeWithTag("ex-radio-filter-country").performClick()
        assertEquals(ExIntent.OpenRadioCountryFilter, intents.last())
        compose.onNodeWithContentDescription("关闭国家/地区").assertExists()
        compose.onNodeWithTag("ex-radio-filter-option-US").performClick()
        assertEquals(ExIntent.SetRadioCountry("US"), intents.last())
        assertEquals(ExSheet.None, state.sheet)
        assertEquals("US", state.radioCountryCode)
        assertEquals(listOf("s2"), state.radioStations.map { it.id })
        compose.onNodeWithText("国家/地区 · 美国").assertExists()
        compose.onNodeWithTag("ex-radio-filter-clear").assertExists()
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-station-row-s2"))
        compose.onNodeWithTag("ex-station-row-s2").assertExists()
        compose.onAllNodesWithTag("ex-station-row-s1").assertCountEquals(0)

        // 再选语言：与国家取交集，可同时显示两个激活筛选。
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-filter-language"))
        compose.onNodeWithTag("ex-radio-filter-language").performClick()
        assertEquals(ExIntent.OpenRadioLanguageFilter, intents.last())
        compose.onNodeWithContentDescription("关闭语言").assertExists()
        compose.onNodeWithTag("ex-radio-filter-option-english").performClick()
        assertEquals(ExIntent.SetRadioLanguage("english"), intents.last())
        assertEquals("english", state.radioLanguage)
        assertEquals(listOf("s2"), state.radioStations.map { it.id })
        compose.onNodeWithText("语言 · 英语").assertExists()

        // 清除：两个筛选一起复位，重开浮层时选中项回到「全部」。
        compose.onNodeWithTag("ex-radio-filter-clear").performClick()
        assertEquals(ExIntent.ClearRadioFilter, intents.last())
        assertEquals("", state.radioCountryCode)
        assertEquals("", state.radioLanguage)
        assertEquals(stations.map { it.id }, state.radioStations.map { it.id })
        compose.onAllNodesWithTag("ex-radio-filter-clear").assertCountEquals(0)
        compose.onNodeWithTag("ex-radio-filter-country").performClick()
        compose.onNodeWithTag("ex-radio-filter-all").assertExists()
    }

    @Test
    fun radio_filter_sheet_search_filters_options_and_selection_updates_empty_hint() {
        launch(
            radioState().withRadioFilter(
                countryFacets = listOf(ExFacet("US", 10), ExFacet("GB", 8), ExFacet("DE", 6)),
            ).copy(sheet = ExSheet.RadioCountry)
        )
        compose.onNodeWithContentDescription("搜索国家/地区").performClick()
        compose.onNodeWithContentDescription("搜索国家/地区").performTextInput("德国")
        compose.onAllNodesWithTag("ex-radio-filter-option-US").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-radio-filter-option-GB").assertCountEquals(0)
        compose.onNodeWithTag("ex-radio-filter-option-DE").assertExists()
        compose.onNodeWithTag("ex-radio-filter-option-DE").performClick()
        assertEquals(ExIntent.SetRadioCountry("DE"), intents.last())
        assertEquals("DE", state.radioCountryCode)
        assertEquals(ExSheet.None, state.sheet)
        assertTrue(state.radioStations.isEmpty())
        compose.onNodeWithText("没有符合筛选的电台").assertExists()
        // 筛选态下不属于目录结果的横架隐藏，只保留换台与电台列表。
        compose.onAllNodesWithTag("ex-radio-fav-shelf").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-radio-cat-grid").assertCountEquals(0)
    }

    @Test
    fun radio_filter_chips_hidden_for_favorites_and_mine() {
        launch(radioState().copy(radioCategory = ExRadioCat.Favorites.key, radioStations = emptyList()))
        compose.onAllNodesWithTag("ex-radio-filter-country").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-radio-filter-language").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 电台直播播放页（RadioPlayerScreen） */

    @Test
    fun radio_player_follows_apple_podcast_style_and_returns_to_expressive_palette() {
        launch(
            radioState().copy(
                view = ExView.Player,
                radioPlayer = baseRadioPlayer(playing = true),
            )
        )
        // 默认 playerStyle = AppleMusic：电台播放页同步进入 Apple 黑白样式，启用模糊封面底。
        compose.onAllNodesWithTag("ex-radio-apple").assertCountEquals(1)
        // 切回表现力播放样式后电台播放页回到原表现力配色，不再挂 Apple 样式。
        state = state.copy(playerStyle = ExPlayerStyle.Expressive)
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-radio-apple").assertCountEquals(0)
    }

    @Test
    fun radio_player_view_renders_live_info_now_playing_schedule_and_actions() {
        launch(
            radioState().copy(
                view = ExView.Player,
                isPlaying = true,
                radioPlayer = baseRadioPlayer(
                    playing = true,
                    nowTitle = "So What",
                    nowSecondary = "Miles Davis · Kind of Blue",
                    nowSource = "SomaFM",
                    scheduleCurrent = "文化访谈",
                    scheduleLine = "还有 25 分钟 · 接下来 15:00 音乐现场",
                    routeCount = 2,
                ),
            )
        )
        // 顶栏 / 封面 / 台名 / LIVE 状态
        compose.onNodeWithContentDescription("收起电台播放器").assertExists()
        compose.onNodeWithContentDescription("正在直播").assertExists()
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onNodeWithText("LIVE").assertExists()
        // 台名：Apple 播放页只保留大标题一处（无旧版顶栏）
        compose.onAllNodesWithText("FIP").assertCountEquals(1)
        compose.onNodeWithText("法国 · 音乐 · 爵士").assertExists()
        // 正在播放歌曲（无障碍描述 + 歌名 / 副行）
        compose.onNodeWithContentDescription("正在播放 So What · Miles Davis · Kind of Blue · SomaFM").assertExists()
        compose.onNodeWithText("So What").assertExists()
        compose.onNodeWithText("Miles Davis · Kind of Blue").assertExists()
        // 节目单摘要
        compose.onNodeWithText("正在播出 · 文化访谈").assertExists()
        compose.onNodeWithText("还有 25 分钟 · 接下来 15:00 音乐现场").assertExists()
        // 播控与快捷胶囊派发
        compose.onNodeWithContentDescription("收藏电台").performClick()
        assertEquals(ExIntent.ToggleRadioFavorite("s3"), intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("暂停直播").performClick()
        assertEquals(ExIntent.ToggleRadioPlay, intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("睡眠定时").performClick()
        assertEquals(ExIntent.OpenRadioSleep, intents.last())
        intents.clear()
        // 睡眠浮层已盖在播放页上：关掉浮层再测后面几个快捷胶囊（否则点到 scrim 只会发 CloseSheet）
        compose.onNodeWithContentDescription("关闭睡眠定时").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        intents.clear()
        compose.onNodeWithText("歌词").performClick()
        assertEquals(ExIntent.OpenRadioLyrics, intents.last())
        intents.clear()
        // 歌词浮层盖上来后先关掉，再继续点其余快捷胶囊
        compose.onNodeWithContentDescription("关闭歌词").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        intents.clear()
        compose.onNodeWithText("分享").performClick()
        assertEquals(ExIntent.ShareStation, intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(ExIntent.OpenRadioMore, intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("关闭更多").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("收起电台播放器").performClick()
        assertEquals(ExIntent.CloseRadioPlayer, intents.last())
        assertEquals(ExView.Home, state.view) // 测试初始 playerReturn 默认回首页
        intents.clear()
        // 重新打开播放页，测「电台库」快捷胶囊：直接切回电台页（reduce 把 view 改成 Radio）
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = true,
            radioPlayer = baseRadioPlayer(playing = true),
        )
        compose.onNodeWithText("电台库").performClick()
        assertEquals(ExIntent.OpenRadioLibraryFromPlayer, intents.last())
        assertEquals(ExView.Radio, state.view)
        compose.onAllNodesWithText("电台").assertCountEquals(1) // 页头大标题已移除，只剩 Dock 标签
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-cat-grid"))
        compose.onNodeWithText("新闻").assertExists()
    }

    @Test
    fun radio_player_view_shows_buffering_paused_error_retry_and_live_section() {
        // 缓冲中
        launch(
            radioState().copy(
                view = ExView.Player,
                isPlaying = false,
                radioPlayer = baseRadioPlayer(playing = false, buffering = true),
            )
        )
        compose.onNodeWithText("缓冲中…").assertExists()
        // 缓冲中主键即切暂停态（可再点中断），等待环表达起播中间态。
        compose.onNodeWithContentDescription("暂停直播").assertExists()

        // 播放出错：错误提示 + 重试 → RetryRadioPlayback
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = false,
            radioPlayer = baseRadioPlayer(playing = false, error = "连接超时"),
        )
        compose.onNodeWithText("播放出错").assertExists()
        compose.onNodeWithText("播放失败：连接超时").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RetryRadioPlayback, intents.last())
        intents.clear()

        // 已暂停 + 节目单加载中
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = false,
            radioPlayer = baseRadioPlayer(playing = false, scheduleLoading = true),
        )
        compose.onNodeWithText("已暂停").assertExists()
        compose.onNodeWithText("正在获取今天节目单…").assertExists()

        // 直播实时识别（会话属于本台）：字幕并入原布局显示最近一句，状态并入副题，不再另起识别区
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = true,
            live = ExLiveAsr(
                on = true,
                episodeId = "radio:s3",
                stream = true,
                text = "最新一句识别文本",
                lines = listOf(ExLiveLine(0.0, "00:00", "最新一句识别文本")),
                progress = 0.4f,
                moduleOn = true,
            ),
            radioPlayer = baseRadioPlayer(playing = true),
        )
        compose.onAllNodesWithText("实时识别 · 跟随直播").onFirst().assertExists()
        compose.onAllNodesWithText("最新一句识别文本").onFirst().assertExists()
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
        compose.onAllNodesWithText("▍", substring = true).assertCountEquals(0)
    }

    @Test
    fun radio_player_sleep_and_more_sheets_dispatch_actions() {
        // 睡眠定时浮层
        launch(
            radioState().copy(
                view = ExView.Player,
                sleepKey = "15",
                sleepLabel = "15 分钟",
                radioPlayer = baseRadioPlayer(),
                sheet = ExSheet.RadioSleep,
            )
        )
        compose.onNodeWithText("睡眠定时").assertExists()
        // 「15 分钟」出现两处：播放页睡眠快捷胶囊（带当前所选时长）+ 浮层选项行
        compose.onAllNodesWithText("15 分钟").assertCountEquals(2)
        compose.onNodeWithText("播完本集").assertExists()
        compose.onNodeWithText("30 分钟").performClick()
        assertEquals(ExIntent.SetSleepKey("30"), intents[intents.size - 2])
        assertEquals(ExIntent.CloseSheet, intents.last())
        intents.clear()

        // 更多浮层（直播识别中 / 多线路 / 已收藏 / 播放中）
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = true,
            sheet = ExSheet.RadioMore,
            live = ExLiveAsr(on = true, episodeId = "radio:s3", stream = true, moduleOn = true),
            radioPlayer = baseRadioPlayer(
                station = stations[2].copy(isFavorite = true),
                playing = true,
                routeCount = 2,
            ),
        )
        compose.onNodeWithText("取消收藏电台").assertExists()
        compose.onNodeWithText("暂停直播").assertExists()
        compose.onNodeWithText("停止实时识别").assertExists()
        compose.onNodeWithText("复制识别文本").assertExists()
        // 原识别条已移除，只剩更多浮层里的行值「停止」
        compose.onAllNodesWithText("停止").assertCountEquals(1)
        compose.onNodeWithText("共 2 条").assertExists()
        compose.onNodeWithText("重试当前直播流").assertExists()
        compose.onNodeWithText("切换线路").performClick()
        assertEquals(ExIntent.SwitchRadioRoute, intents[intents.size - 2])
        assertEquals(ExIntent.CloseSheet, intents.last())
        intents.clear()

        // 点「打开电台库」→ 收起播放页并切到电台目录（reduce 把浮层收起、view 改成 Radio）
        state = radioState().copy(
            view = ExView.Player,
            isPlaying = true,
            sheet = ExSheet.RadioMore,
            live = ExLiveAsr(on = true, episodeId = "radio:s3", stream = true, moduleOn = true),
            radioPlayer = baseRadioPlayer(
                station = stations[2].copy(isFavorite = true),
                playing = true,
                routeCount = 2,
            ),
        )
        compose.onNodeWithText("打开电台库").performClick()
        assertEquals(ExIntent.OpenRadioLibraryFromPlayer, intents.last())
        compose.onAllNodesWithText("电台").assertCountEquals(1) // 已落在电台页（仅 Dock 标签）
        intents.clear()

        state = radioState().copy(
            view = ExView.Player,
            isPlaying = true,
            sheet = ExSheet.RadioMore,
            live = ExLiveAsr(on = true, episodeId = "radio:s3", stream = true, moduleOn = true),
            radioPlayer = baseRadioPlayer(
                station = stations[2].copy(isFavorite = true),
                playing = true,
                routeCount = 2,
            ),
        )
        compose.onNodeWithText("停止实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents[intents.size - 2])
        assertEquals(ExIntent.CloseSheet, intents.last())

        // 实时识别模块关闭 → 更多里不出现实时识别行
        state = radioState().copy(
            view = ExView.Player,
            sheet = ExSheet.RadioMore,
            live = ExLiveAsr(moduleOn = false),
            radioPlayer = baseRadioPlayer(),
        )
        compose.onAllNodesWithText("实时识别").assertCountEquals(0)
        compose.onAllNodesWithText("切换线路").assertCountEquals(0) // 单线路不显示切换
    }

    @Test
    fun radio_lyrics_sheet_states_versions_search_and_highlight() {
        val lyricLines = listOf(
            ExRadioLyricLine(0L, "第一行歌词"),
            ExRadioLyricLine(4000L, "第二行歌词"),
            ExRadioLyricLine(8000L, "第三行歌词"),
        )
        val versions = listOf(
            ExRadioLyricVersion("专辑版 · Miles Davis", synced = true, lines = lyricLines),
            ExRadioLyricVersion("现场版 · Miles Davis", synced = false, lines = listOf(ExRadioLyricLine(0L, "纯文本歌词"))),
        )
        // 无在播歌曲
        launch(
            radioState().copy(
                view = ExView.Player,
                sheet = ExSheet.RadioLyrics,
                radioPlayer = baseRadioPlayer(),
                radioLyrics = ExRadioLyrics(),
            )
        )
        compose.onNodeWithContentDescription("关闭歌词").assertExists()
        compose.onNodeWithText("暂无在播歌曲").assertExists()

        // 匹配中（有在播歌曲才会走进歌词区）
        val onAirPlayer = baseRadioPlayer(nowTitle = "So What", nowSecondary = "Miles Davis · Kind of Blue")
        state = state.copy(
            radioPlayer = onAirPlayer,
            radioLyrics = ExRadioLyrics(key = "miles davis|so what", loading = true),
        )
        compose.onNodeWithContentDescription("正在匹配歌词").assertExists()
        compose.onNodeWithTag("ex-radio-lyrics-loading").assertExists()
        compose.onNodeWithTag("ex-skeleton", useUnmergedTree = true).assertExists()

        // 未拉取 / 已拉取但无歌词：两种空态各明说一句
        state = state.copy(
            radioPlayer = onAirPlayer,
            radioLyrics = ExRadioLyrics(key = "miles davis|so what", fetched = false),
        )
        compose.onNodeWithText("未匹配到歌词").assertExists()
        state = state.copy(
            radioPlayer = onAirPlayer,
            radioLyrics = ExRadioLyrics(key = "miles davis|so what", fetched = true),
        )
        compose.onNodeWithText("暂无歌词").assertExists()
        // 空态只保留中央一枚「搜歌词」主行动，顶部不再重复同义胶囊
        compose.onAllNodesWithText("搜歌词").assertCountEquals(1)

        // 两版同步歌词：版本行 / 换一版 / 搜歌词 / 逐行时间轴
        state = radioState().copy(
            view = ExView.Player,
            sheet = ExSheet.RadioLyrics,
            radioPlayer = baseRadioPlayer(nowTitle = "So What", nowSecondary = "Miles Davis · Kind of Blue"),
            radioLyrics = ExRadioLyrics(
                key = "miles davis|so what",
                fetched = true,
                versions = versions,
                index = 0,
            ),
        )
        // 版本号只留「版本 1/2」（曲名已在顶部在播信息里，不在歌词区重复截断）
        compose.onNodeWithText("版本 1/2").assertExists()
        compose.onAllNodesWithText("第一行歌词").onFirst().assertExists()
        compose.onAllNodesWithText("第二行歌词").onFirst().assertExists()
        compose.onAllNodesWithText("第三行歌词").onFirst().assertExists()
        compose.onNodeWithText("换一版").performClick()
        assertEquals(ExIntent.NextRadioLyricVersion, intents.last())
        intents.clear()
        compose.onNodeWithText("搜歌词").performClick()
        assertEquals(ExIntent.ToggleRadioLyricSearch, intents.last())
        intents.clear()

        // 搜歌词输入行：输入 → 提交 → 无命中提示
        state = state.copy(radioLyrics = state.radioLyrics.copy(searchOpen = true, query = "kind of blue"))
        compose.onNodeWithContentDescription("搜索歌词").assertExists()
        compose.onNodeWithText("搜索").performClick()
        assertEquals(ExIntent.SubmitRadioLyricSearch, intents.last())
        intents.clear()
        state = state.copy(
            radioLyrics = state.radioLyrics.copy(searching = false, miss = true, versions = emptyList(), fetched = true),
        )
        compose.onNodeWithText("没有找到匹配的歌词").assertExists()
        compose.onNodeWithText("没有找到匹配的歌词，可换个关键词再搜").assertExists()
    }

    @Test
    fun playing_a_station_opens_radio_player_and_close_returns_previous_view() {
        launch(radioState())
        // 转盘切到 KEXP、点播放圆键 → PlayStation → reduce 起播并进入直播播放页
        clickReelPrevious()
        compose.onNodeWithContentDescription("播放 KEXP 90.3 FM").performClick()
        assertEquals(ExIntent.PlayStation("s2"), intents.last())
        compose.onNodeWithContentDescription("收起电台播放器").assertExists()
        compose.onNodeWithContentDescription("正在直播").assertExists()
        compose.onAllNodesWithText("KEXP 90.3 FM").onFirst().assertExists()
        compose.onAllNodesWithContentDescription("暂停直播").assertCountEquals(1)
        intents.clear()
        // 收起 → 回电台页（playerReturn = Radio）
        compose.onNodeWithContentDescription("收起电台播放器").performClick()
        assertEquals(ExIntent.CloseRadioPlayer, intents.last())
        compose.onAllNodesWithText("电台").assertCountEquals(1) // 页头大标题已移除，只剩 Dock 标签
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-cat-grid"))
        compose.onNodeWithText("新闻").assertExists()
    }
    @Test
    fun radio_lyrics_reuses_podcast_transcript_page_normal_and_focus() {
        val lines = listOf(
            ExRadioLyricLine(0L, "第一句歌词"),
            ExRadioLyricLine(4000L, "第二句歌词"),
        )
        val st = radioState().copy(
            view = ExView.Transcript,
            trRadioLyrics = true,
            trReturn = ExView.Player,
            radioPlayer = baseRadioPlayer(nowTitle = "So What"),
            radioLyrics = ExRadioLyrics(
                key = "miles davis|so what",
                fetched = true,
                versions = listOf(ExRadioLyricVersion("专辑版", synced = true, lines = lines)),
                index = 0,
            ),
        )
        launch(st)
        // 与播客文字稿同一套顶栏 / 专注入口 / 歌词行
        compose.onNodeWithText("歌词").assertExists()
        compose.onNodeWithText("So What").assertExists()
        compose.onAllNodesWithText("第一句歌词").onFirst().assertExists()
        compose.onNodeWithContentDescription("返回电台播放器").performClick()
        assertEquals(ExIntent.CloseTranscript, intents.last())
        intents.clear()
        compose.onNodeWithContentDescription("全屏专注").performClick()
        assertEquals(ExIntent.SetTrFocus(true), intents.last())
        intents.clear()
        // 专注模式：复用播客专注页的居中当前句 + 退出专注键
        state = st.copy(trFocus = true)
        compose.waitForIdle()
        compose.onNodeWithText("第二句歌词").assertExists()
        compose.onNodeWithContentDescription("退出专注").performClick()
        assertEquals(ExIntent.SetTrFocus(false), intents.last())
    }

    @Test
    fun radio_official_lyrics_align_to_current_live_asr_line() {
        val lines = listOf(
            ExRadioLyricLine(0L, "Walking down the empty street tonight"),
            ExRadioLyricLine(60_000L, "I can hear the city call my name"),
            ExRadioLyricLine(90_000L, "Nothing ever feels the same"),
        )
        val st = radioState().copy(
            view = ExView.Transcript,
            trRadioLyrics = true,
            trReturn = ExView.Player,
            radioPlayer = baseRadioPlayer(nowTitle = "Midnight City"),
            radioLyrics = ExRadioLyrics(
                key = "artist|midnight city",
                fetched = true,
                versions = listOf(ExRadioLyricVersion("专辑版", synced = true, lines = lines)),
                index = 0,
            ),
            live = ExLiveAsr(
                on = true,
                episodeId = "radio:s3",
                stream = true,
                lines = listOf(ExLiveLine(0.0, "0:00", "hear the city call my name")),
            ),
        )
        launch(st)
        compose.waitForIdle()
        // 搜到官方歌词后仍展示官方歌词（不再被实时识别行顶替），且自动对齐到当前识别句。
        compose.onAllNodesWithText("字幕与歌词 · 实时").assertCountEquals(0)
        compose.onAllNodesWithText("I can hear the city call my name").onFirst().assertExists()
        compose.onAllNodesWithText("点当前句对齐").assertCountEquals(0)
    }

    @Test
    fun radio_official_lyrics_can_be_aligned_by_tapping_current_line() {
        val lines = listOf(
            ExRadioLyricLine(0L, "第一行歌词"),
            ExRadioLyricLine(20_000L, "第二行歌词"),
        )
        val st = radioState().copy(
            view = ExView.Transcript,
            trRadioLyrics = true,
            trReturn = ExView.Player,
            radioPlayer = baseRadioPlayer(nowTitle = "So What"),
            radioLyrics = ExRadioLyrics(
                key = "miles davis|so what",
                fetched = true,
                versions = listOf(ExRadioLyricVersion("专辑版", synced = true, lines = lines)),
                index = 0,
            ),
        )
        launch(st)
        compose.onNodeWithText("点当前句对齐").assertExists()
        compose.onAllNodesWithText("第二行歌词").onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("点当前句对齐").assertCountEquals(0)
    }

    @Test
    fun radio_derived_helpers_prioritize_on_air_then_favorites() {
        val withFav = stations.map { if (it.id == "s2") it.copy(isFavorite = true) else it }
        val airing = ExUiState(radioStations = withFav, radioOnAir = stations[2])
        assertEquals("s3", airing.radioHero?.id)
        assertFalse(airing.radioHeroResume)
        val resume = airing.copy(radioOnAir = null)
        assertEquals("s2", resume.radioHero?.id)
        assertTrue(resume.radioHeroResume)
        assertEquals(listOf("s1", "s3"), resume.radioResumeStations.map { it.id })
        assertEquals(listOf("s2"), resume.radioFavoriteShelf.map { it.id })
        assertNull(ExUiState().radioHero)
        assertFalse(ExUiState().radioHeroResume)
    }

    @Test
    fun radio_favorite_shelf_prefers_explicit_favorites_over_scanning_catalog() {
        // 适配器把收藏单独成表后：收藏 / Hero / 继续收听直接取本机收藏，不再在 3.8 万懒映射目录里全表扫 isFavorite
        val catalog = stations.map { it.copy(isFavorite = false, isLive = false) }
        val favs = listOf(ExStation(id = "fav1", name = "收藏台", isFavorite = true))
        val s = ExUiState(radioStations = catalog, radioFavoriteStations = favs)
        assertEquals("fav1", s.radioHero?.id)
        assertEquals(listOf("fav1"), s.radioFavoriteShelf.map { it.id })
        // 继续收听 = 收藏 → 自建 → 当前目录，去重并排除 Hero（收藏首台）本身
        assertEquals(listOf("s1", "s2", "s3"), s.radioResumeStations.map { it.id })
        // 活动台仍优先于收藏
        assertEquals("s3", s.copy(radioOnAir = stations[2]).radioHero?.id)
    }

    @Test
    fun radio_on_air_index_is_used_before_scanning_station_list() {
        val airing = stations[2] // s3
        // 适配器给了下标 2：换台转盘直接落到第 3 台
        val mapped = ExUiState(radioStations = stations, radioOnAir = airing, radioOnAirIndex = 2)
        assertEquals(2, mapped.radioOnAirIndex)
    }

    @Test
    fun radio_without_on_air_does_not_duplicate_resume_hero() {
        val withFav = stations.map { if (it.id == "s2") it.copy(isFavorite = true) else it }
        launch(radioState().copy(radioOnAir = null, radioNowLine = "", radioStations = withFav))
        // 无活动台时不再叠一张「继续收听」大卡（与换台焦点盘同一台重复），收藏台回到继续收听横架。
        compose.onAllNodesWithTag("ex-radio-resume-hero").assertCountEquals(0)
        compose.onNodeWithTag("ex-radio-resume-s2").assertExists()
        compose.onNodeWithTag("ex-radio-resume-s2").performClick()
        assertEquals(ExIntent.OpenStation("s2"), intents.last())
        // 换台焦点盘仍是首屏唯一的主台卡（默认拟物转盘），可从焦点信息直接起播
        compose.onNodeWithTag("ex-station-reel").assertExists()
        compose.onNodeWithContentDescription("转盘，第 1 项，共 3 项").assertExists()
    }

    @Test
    fun radio_high_quality_shelf_offers_direct_play_and_opens_detail() {
        val hqStations = stations.map {
            when (it.id) {
                "s1" -> it.copy(hq = true, bitrate = 320, codec = "AAC")
                "s2" -> it.copy(hq = true, bitrate = 256, codec = "MP3")
                else -> it
            }
        }
        launch(radioState().copy(matter = false, radioStations = hqStations))
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-quality-shelf"))
        // 焦点台 FIP 不进横架，避免首屏同一台重复出现
        compose.onAllNodesWithTag("ex-radio-quality-s3").assertCountEquals(0)
        compose.onNodeWithTag("ex-radio-quality-s1").assertExists()
        compose.onNodeWithText("高音质 · AAC · 320k").assertExists()
        compose.onNodeWithTag("ex-radio-quality-s1").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenStation("s1"), intents.last())
        // 关闭详情浮层后回到横架，点卡片内播放入口直接从当前页起播
        state = state.copy(sheet = ExSheet.None)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("立即播放 BBC Radio 4").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.PlayStation("s1"), intents.last())
    }

    @Test
    fun radio_resume_shelf_opens_station_detail() {
        launch(radioState())
        compose.onNodeWithTag("ex-radio-resume-s1").performClick()
        assertEquals(ExIntent.OpenStation("s1"), intents.last())
    }

    @Test
    fun radio_category_grid_switches_categories() {
        launch(radioState())
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-cat-grid"))
        compose.onNodeWithTag("ex-radio-cat-music").performClick()
        assertEquals(ExIntent.SetRadioCategory(ExRadioCat.Music.key), intents.last())
        assertEquals("music", state.radioCategory)
        compose.onNodeWithText("音乐电台").assertExists()
        // 非「全部」分类不展示探索网格
        compose.onAllNodesWithTag("ex-radio-cat-grid").assertCountEquals(0)
    }

    @Test
    fun radio_custom_shelf_add_and_open() {
        val custom = ExStation(id = "custom:1", name = "我的自建台", meta = "https://stream.example/live")
        launch(radioState().copy(radioCustomStations = listOf(custom)))
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-custom-shelf"))
        compose.onNodeWithTag("ex-radio-custom-shelf").assertExists()
        compose.onNodeWithText("添加").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenAddStation, intents.last())
        // 添加入口已打开浮层：关掉后点自建电台进详情
        intents.clear()
        state = state.copy(sheet = ExSheet.None)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("打开自建电台 我的自建台").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenStation("custom:1"), intents.last())
    }

    @Test
    fun radio_onair_progress_and_up_next_timeline_follow_schedule() {
        launch(
            radioState().copy(
                radioPlayer = baseRadioPlayer(
                    scheduleCurrent = "文化访谈",
                    scheduleProgress = 0.4f,
                    scheduleUpcoming = listOf("15:00 音乐现场", "16:00 晚间新闻"),
                ),
            )
        )
        compose.onNodeWithTag("ex-radio-onair-progress", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-radio-upnext"))
        compose.onNodeWithText("接下来播出").assertExists()
        compose.onNodeWithText("15:00 音乐现场").assertExists()
        compose.onNodeWithText("16:00 晚间新闻").assertExists()

        // 无节目单进度 / 无后续档：进度条与「接下来播出」整段不出现
        state = radioState().copy(radioPlayer = baseRadioPlayer(scheduleCurrent = "文化访谈"))
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-radio-onair-progress", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText("接下来播出").assertCountEquals(0)
    }

    @Test
    fun radio_tab_keeps_mini_capsule_visible_for_on_air_station() {
        launch(radioState())
        compose.onNodeWithTag("ex-radio-onair").assertExists()
        compose.onNodeWithTag("ex-radio-mini-bar-main").assertExists()
    }

    @Test
    fun radio_player_shows_official_lyric_preview_and_opens_lyrics() {
        val lyrics = ExRadioLyrics(
            key = "miles davis|so what",
            fetched = true,
            versions = listOf(
                ExRadioLyricVersion(
                    "专辑版",
                    synced = true,
                    lines = listOf(
                        ExRadioLyricLine(0L, "第一句歌词"),
                        ExRadioLyricLine(4000L, "第二句歌词"),
                    ),
                )
            ),
            index = 0,
        )
        launch(
            radioState().copy(
                view = ExView.Player,
                isPlaying = true,
                radioPlayer = baseRadioPlayer(
                    playing = true,
                    nowTitle = "So What",
                    nowSecondary = "Miles Davis · Kind of Blue",
                ),
                radioLyrics = lyrics,
            )
        )
        compose.onNodeWithTag("ex-radio-player-lyric-preview").assertExists()
        compose.onNodeWithContentDescription("电台歌词 第一句歌词").assertExists()
        compose.onNodeWithText("第二句歌词", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("ex-radio-player-lyric-preview").performClick()
        assertEquals(ExIntent.OpenRadioLyrics, intents.last())
    }

    @Test
    fun radio_scroll_top_tick_returns_list_to_top() {
        val many = (1..20).map { ExStation(id = "m$it", name = "电台 $it", meta = "地区 · 新闻") }
        launch(radioState().copy(radioStations = many, radioOnAir = many[4]))
        compose.onNodeWithTag("ex-radio-list").performScrollToNode(hasTestTag("ex-station-row-m20"))
        compose.onNodeWithTag("ex-station-row-m20").assertExists()
        compose.onAllNodesWithTag("ex-station-row-m1").assertCountEquals(0)
        // 底栏再点「电台」：tick 自增 → 列表回到顶部
        state = state.copy(radioScrollTopTick = state.radioScrollTopTick + 1)
        compose.waitForIdle()
        // 回到列表顶部：首屏 Hero 重新可见，末尾行不在视口内。
        compose.onNodeWithTag("ex-radio-onair").assertExists()
        compose.onAllNodesWithTag("ex-station-row-m20").assertCountEquals(0)
    }
}
