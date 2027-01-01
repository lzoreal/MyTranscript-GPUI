package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
 * 表现力主题「搜索页」界面验收（对齐经典 SearchOverlay）：
 * - 空词：最近搜索（点按即搜 / 单条删除 / 空态）+ 试试搜索（去重后的推荐词）；
 * - 顶栏：占位「搜索音乐、歌手、专辑、节目」、清除按钮、「搜索」主色胶囊（空词禁用、有词提交）；
 * - 范围芯片：全部 / 音乐 / 歌手 / 专辑 / 节目 / 单集 / 电台 / 在线，按范围只显示对应分组；
 * - 本地三类命中（节目 / 单集 / 电台）文案与点击意图；音乐命中起播意图；在线命中「在线节目」+ 订阅态胶囊与订阅意图；
 * - 在线 / 音乐等待 / 失败 / 未命中空态；输入停顿后防抖发起在线与音乐检索。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveSearchUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private val showA = ExShowCard(
        id = eps[0].show.id,
        show = eps[0].show,
        name = eps[0].show.name,
        meta = "${eps[0].show.host} · ${eps[0].show.cat}",
        cat = eps[0].show.cat,
        subscribed = true,
    )
    private val epHit = eps[1]
    private val stationHit = ExStation(id = "demo-bbc", name = "BBC World Service", meta = "英国 · 新闻 · 谈话")
    private val onlineA = ExOnlineHit(feedUrl = "feed:a", name = "慢速电台", artist = "Slow Radio")
    private val onlineB = ExOnlineHit(feedUrl = "feed:b", name = "每日新闻", artist = "Daily Show", subscribed = true)
    private val onlineBusy = ExOnlineHit(feedUrl = "feed:c", name = "订阅中节目", artist = "Busy Show", busy = true)
    private val musicA = ExMediaHit(key = "netease:1", provider = "netease", title = "蓝色列车", artist = "林间", album = "夜行", duration = 215)
    private val musicB = ExMediaHit(key = "archive:rain", provider = "archive", title = "Rain Study", artist = "Field Notes")
    private val artistA = ExMediaArtist(
        provider = "netease",
        id = "6452",
        name = "周杰伦",
        alias = "Jay Chou",
        trackCount = 591,
        albumCount = 46,
    )
    private val albumA = ExMediaAlbum(
        provider = "qq",
        id = "000I5jJB3blWeN",
        name = "范特西",
        artist = "周杰伦",
        trackCount = 10,
        publishYear = 2001,
    )

    private fun base(
        query: String = "",
        scope: ExSearchScope = ExSearchScope.All,
        recent: List<String> = listOf("剧本", "排练", "地铁图"),
        shows: List<ExShowCard> = emptyList(),
        episodes: List<ExEpisode> = emptyList(),
        stations: List<ExStation> = emptyList(),
        onlineQuery: String = "",
        onlineHits: List<ExOnlineHit> = emptyList(),
        onlineLoading: Boolean = false,
        onlineError: String? = null,
        musicQuery: String = query,
        musicHits: List<ExMediaHit> = emptyList(),
        musicArtists: List<ExMediaArtist> = emptyList(),
        musicAlbums: List<ExMediaAlbum> = emptyList(),
        mediaDetail: ExMediaCollectionDetail? = null,
        musicLoading: Boolean = false,
        musicError: String? = null,
        mediaAvailable: Boolean = true,
    ) = ExUiState(
        view = ExView.Search,
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        searchQuery = query,
        searchScope = scope,
        searchRecent = recent,
        searchShows = shows,
        searchEpisodeHits = episodes,
        searchStations = stations,
        extras = ExUiExtras(mediaHomeAvailable = mediaAvailable),
        searchOnline = ExSearchOnlineState(
            query = onlineQuery,
            hits = onlineHits,
            loading = onlineLoading,
            error = onlineError,
        ),
        searchMedia = ExSearchMediaState(
            query = musicQuery,
            hits = musicHits,
            artists = musicArtists,
            albums = musicAlbums,
            loading = musicLoading,
            error = musicError,
            detail = mediaDetail,
        ),
    )

    /** 只落与界面显示相关的搜索态（范围 / 输入 / 删除记录 / 在线与音乐对齐），业务跳转意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetSearchQuery -> s.copy(searchQuery = i.query)
        is ExIntent.SearchScope -> s.copy(searchScope = i.scope)
        is ExIntent.SearchOnline -> s.copy(searchOnline = s.searchOnline.copy(query = i.query.trim()))
        is ExIntent.SearchMedia -> s.copy(searchMedia = s.searchMedia.copy(query = i.query.trim(), detail = null))
        is ExIntent.CloseMediaDetail -> s.copy(searchMedia = s.searchMedia.copy(detail = null))
        is ExIntent.SubmitSearch -> {
            val q = i.query.trim()
            if (q.isEmpty()) s else s.copy(
                searchQuery = q,
                searchScope = ExSearchScope.All,
                searchOnline = s.searchOnline.copy(query = q),
                searchMedia = s.searchMedia.copy(query = q),
                searchRecent = (listOf(q) + s.searchRecent.filter { it != q }).take(8),
            )
        }
        is ExIntent.DeleteRecentSearch -> s.copy(searchRecent = s.searchRecent.filter { it != i.term })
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
    fun empty_query_shows_recent_and_tries_and_clicking_recent_submits() {
        launch(base())
        compose.onNodeWithText("最近搜索").assertExists()
        compose.onNodeWithText("试试搜索").assertExists()
        // 最近 3 条在列；「剧本」已在最近里，不再出现在推荐词中（只出现 1 次）
        compose.onAllNodesWithText("剧本").assertCountEquals(1)
        compose.onNodeWithText("排练").assertExists()
        compose.onNodeWithText("地铁图").assertExists()
        // 推荐词 = SEARCH_TRIES 去掉已在最近的「剧本」
        compose.onNodeWithText("记忆").assertExists()
        compose.onNodeWithText("算法").assertExists()
        // 占位文案（空输入时的提示）
        compose.onNodeWithText("搜索音乐、歌手、专辑、节目").assertExists()

        compose.onNodeWithText("排练").performClick()
        assertEquals(ExIntent.SubmitSearch("排练"), intents.last())
        assertEquals("排练", state.searchQuery)
    }

    @Test
    fun delete_recent_removes_row_and_keeps_term_in_tries() {
        launch(base())
        compose.onAllNodesWithContentDescription("删除搜索记录").assertCountEquals(3)
        compose.onAllNodesWithContentDescription("删除搜索记录")[0].performClick()
        assertEquals(ExIntent.DeleteRecentSearch("剧本"), intents.last())
        // 删掉后不再占最近记录；「剧本」回到推荐词里（只剩 1 处）
        compose.onAllNodesWithContentDescription("删除搜索记录").assertCountEquals(2)
        compose.onAllNodesWithText("剧本").assertCountEquals(1)

        compose.onNodeWithText("剧本").performClick()
        assertEquals(ExIntent.SubmitSearch("剧本"), intents.last())
    }

    @Test
    fun empty_recent_shows_status_and_tries_chips_submit() {
        launch(base(recent = emptyList(), shows = listOf(showA)))
        compose.onNodeWithText("还没有搜索记录").assertExists()
        compose.onNodeWithText("试试搜索").assertExists()
        listOf("剧本", "排练", "地铁图", "记忆", "算法").forEach { term ->
            compose.onNodeWithText(term).assertExists()
        }
        compose.onNodeWithText("算法").performClick()
        assertEquals(ExIntent.SubmitSearch("算法"), intents.last())
    }

    @Test
    fun typing_clear_pill_and_debounced_online_search() {
        launch(base(recent = emptyList()))
        compose.onNodeWithTag("ex-search-pill").assertIsNotEnabled()
        assertTrue(intents.none { it is ExIntent.SubmitSearch })

        compose.onNode(hasSetTextAction()).performTextInput("算法")
        assertEquals(ExIntent.SetSearchQuery("算法"), intents.last())
        // 停顿后（防抖 420ms）自动发起在线与音乐检索
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertTrue(intents.contains(ExIntent.SearchOnline("算法")))
        assertTrue(intents.contains(ExIntent.SearchMedia("算法")))
        assertTrue(state.searchOnlineMatched)
        assertTrue(state.searchMediaMatched)

        // 有词后「搜索」胶囊可点 → 提交并记录最近搜索
        compose.onNodeWithTag("ex-search-pill").assertIsEnabled()
        compose.onNodeWithTag("ex-search-pill").performClick()
        assertEquals(ExIntent.SubmitSearch("算法"), intents.last())
        assertEquals(listOf("算法"), state.searchRecent)
        // 本地无命中、在线无命中 → 未命中空态
        compose.onNodeWithText("没有匹配「算法」的结果").assertExists()

        // 清除关键词 → 回到最近搜索
        compose.onNodeWithContentDescription("清除搜索").performClick()
        assertEquals(ExIntent.SetSearchQuery(""), intents.last())
        assertEquals("", state.searchQuery)
        compose.onNodeWithText("最近搜索").assertExists()
    }

    @Test
    fun local_hits_render_tags_and_click_intents() {
        launch(
            base(
                query = "astro",
                shows = listOf(showA),
                episodes = listOf(epHit),
                stations = listOf(stationHit),
            ),
        )
        // 节目命中：名称 + 「主播 · 分类」+ 类型标签
        compose.onAllNodesWithText(showA.name)[0].assertExists()
        compose.onNodeWithText(showA.meta).assertExists()
        // 单集命中：标题 + 「节目 · 日期 · 时长」+ 类型标签
        compose.onNodeWithText(epHit.episode.title, substring = true).assertExists()
        val epMeta = "${epHit.show.name} · ${epHit.episode.dateLabel} · ${ExFormat.clock(epHit.durationMs)}"
        compose.onNodeWithText(epMeta).assertExists()
        // 电台命中：名称 + 副信息
        compose.onNodeWithText(stationHit.name).assertExists()
        compose.onNodeWithText(stationHit.meta).assertExists()

        compose.onAllNodesWithText(showA.name)[0].performClick()
        assertEquals(ExIntent.OpenShow(showA.id), intents.last())
        compose.onNodeWithText(epHit.episode.title, substring = true).performClick()
        assertEquals(ExIntent.OpenEpisodeDetail(epHit.id), intents.last())
        compose.onNodeWithText(stationHit.name).performClick()
        assertEquals(ExIntent.PlayStation(stationHit.id), intents.last())
    }

    @Test
    fun scope_chips_filter_groups_and_dispatch_scope() {
        launch(
            base(
                query = "astro",
                shows = listOf(showA),
                episodes = listOf(epHit),
                stations = listOf(stationHit),
                onlineQuery = "astro",
                onlineHits = listOf(onlineA),
            ),
        )
        // 全部：三类本地 + 在线都在
        compose.onAllNodesWithText(showA.name)[0].assertExists()
        compose.onNodeWithText(epHit.episode.title, substring = true).assertExists()
        compose.onNodeWithText(stationHit.name).assertExists()
        compose.onNodeWithText("在线节目").assertExists()
        compose.onNodeWithText(onlineA.name).assertExists()

        compose.onNodeWithTag("ex-search-scope-episodes").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Episodes), intents.last())
        compose.onNodeWithText(epHit.episode.title, substring = true).assertExists()
        compose.onNodeWithText(showA.meta).assertDoesNotExist()
        compose.onAllNodesWithText(stationHit.name).assertCountEquals(0)
        compose.onAllNodesWithText(onlineA.name).assertCountEquals(0)

        compose.onNodeWithTag("ex-search-scope-podcasts").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Podcasts), intents.last())
        compose.onAllNodesWithText(showA.name)[0].assertExists()
        compose.onAllNodesWithText(epHit.episode.title, substring = true).assertCountEquals(0)
        compose.onAllNodesWithText(stationHit.name).assertCountEquals(0)

        compose.onNodeWithTag("ex-search-scope-radio").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Radio), intents.last())
        compose.onNodeWithText(stationHit.name).assertExists()
        compose.onNodeWithText(showA.meta).assertDoesNotExist()
        compose.onAllNodesWithText(epHit.episode.title, substring = true).assertCountEquals(0)

        compose.onNodeWithTag("ex-search-scope-online").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Online), intents.last())
        compose.onNodeWithText("在线节目").assertExists()
        compose.onNodeWithText(onlineA.name).assertExists()
        compose.onNodeWithText(showA.meta).assertDoesNotExist()
        compose.onAllNodesWithText(stationHit.name).assertCountEquals(0)
        compose.onAllNodesWithText(epHit.episode.title, substring = true).assertCountEquals(0)
    }

    @Test
    fun online_hits_render_subscribe_states_and_dispatch_subscribe() {
        launch(
            base(
                query = "jazz",
                onlineQuery = "jazz",
                onlineHits = listOf(onlineA, onlineB, onlineBusy),
            ),
        )
        compose.onNodeWithText("在线节目").assertExists()
        // 命中行：名称 + 作者大写
        compose.onNodeWithText(onlineA.name).assertExists()
        compose.onNodeWithText("SLOW RADIO").assertExists()
        // 三种订阅态：可订阅（可点）/ 已订阅（文本）/ 订阅中（禁用）
        compose.onNode(hasText("订阅") and isEnabled()).assertExists()
        compose.onNodeWithText("已订阅").assertExists()
        compose.onNodeWithText("订阅中").assertExists()
        compose.onNode(hasText("订阅中节目")).assertIsNotEnabled()

        // 点胶囊 → 订阅（「已订阅」与「订阅中」行不可点）
        compose.onNode(hasText("订阅") and isEnabled()).performClick()
        assertEquals(ExIntent.SubscribeOnline("feed:a"), intents.last())
        // 点整行等同订阅
        compose.onNodeWithText("慢速电台").performClick()
        assertEquals(ExIntent.SubscribeOnline("feed:a"), intents.last())
    }

    @Test
    fun online_loading_error_and_empty_copy() {
        launch(base(query = "jazz", onlineQuery = "jazz", onlineLoading = true))
        compose.onNodeWithText("正在检索在线目录「jazz」…").assertExists()
        compose.onAllNodesWithText("没有匹配「jazz」的结果").assertCountEquals(0)
    }

    @Test
    fun online_error_copy_when_local_empty() {
        launch(base(query = "jazz", onlineQuery = "jazz", onlineError = "网络不可用"))
        compose.onNodeWithText("在线检索失败：网络不可用").assertExists()
        compose.onAllNodesWithText("没有匹配「jazz」的结果").assertCountEquals(0)
    }

    @Test
    fun empty_result_copy_in_all_and_each_scope() {
        launch(base(query = "zzz", onlineQuery = "zzz"))
        compose.onNodeWithText("没有匹配「zzz」的结果").assertExists()

        compose.onNodeWithTag("ex-search-scope-online").performClick()
        compose.onNodeWithText("没有匹配「zzz」的结果").assertExists()

        compose.onNodeWithTag("ex-search-scope-podcasts").performClick()
        compose.onNodeWithText("没有匹配「zzz」的结果").assertExists()
    }

    @Test
    fun music_hits_render_provider_label_and_click_plays() {
        launch(
            base(
                query = "rain",
                shows = listOf(showA),
                musicHits = listOf(musicA, musicB),
            ),
        )
        compose.onNodeWithTag("ex-search-scope-music").assertExists()
        compose.onNodeWithText("蓝色列车").assertExists()
        compose.onNodeWithText("林间 · 夜行 · 3:35").assertExists()
        compose.onNodeWithText("网易云").assertExists()
        compose.onNodeWithText("Rain Study").assertExists()
        compose.onNodeWithText("免费音频").assertExists()
        compose.onNodeWithText("蓝色列车").performClick()
        assertEquals(ExIntent.PlayMediaSearchHit("netease:1"), intents.last())

        // 切换「音乐」范围：只显示音乐命中
        compose.onNodeWithTag("ex-search-scope-music").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Music), intents.last())
        compose.onNodeWithText("Rain Study").assertExists()
        compose.onNodeWithText(showA.meta).assertDoesNotExist()
    }

    @Test
    fun music_loading_and_error_copy_in_music_scope() {
        launch(base(query = "rain", musicQuery = "rain", musicLoading = true, scope = ExSearchScope.Music))
        compose.onNodeWithText("正在搜索音乐…").assertExists()
        compose.onAllNodesWithText("没有匹配「rain」的结果").assertCountEquals(0)

        state = base(query = "rain", musicQuery = "rain", musicError = "网络不可用，请检查网络后重试", scope = ExSearchScope.Music)
        compose.onNodeWithText("网络不可用，请检查网络后重试").assertExists()
    }

    @Test
    fun music_plugin_disabled_hides_music_scopes_results_and_copy() {
        launch(
            base(
                query = "rain",
                scope = ExSearchScope.Music,
                musicQuery = "rain",
                musicHits = listOf(musicA),
                musicArtists = listOf(artistA),
                musicAlbums = listOf(albumA),
                musicError = "音乐检索失败，请稍后重试",
                mediaAvailable = false,
            ),
        )
        // 范围芯片不出现音乐/歌手/专辑，残留结果与错误文案也不渲染。
        compose.onAllNodesWithTag("ex-search-scope-music").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-search-scope-artists").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-search-scope-albums").assertCountEquals(0)
        compose.onAllNodesWithText("蓝色列车").assertCountEquals(0)
        compose.onAllNodesWithText("周杰伦").assertCountEquals(0)
        compose.onAllNodesWithText("音乐检索失败，请稍后重试").assertCountEquals(0)

        compose.runOnIdle { state = base(query = "", mediaAvailable = false) }
        compose.onNodeWithText("搜索节目、单集、电台").assertExists()
        compose.onAllNodesWithText("搜索音乐、歌手、专辑、节目").assertCountEquals(0)
        compose.onAllNodesWithText("歌手").assertCountEquals(0)
        compose.onAllNodesWithText("专辑").assertCountEquals(0)
    }

    @Test
    fun artists_and_albums_render_sections_filter_and_dispatch_open() {
        launch(
            base(
                query = "周杰伦",
                musicArtists = listOf(artistA),
                musicAlbums = listOf(albumA),
                musicHits = listOf(musicA),
            ),
        )
        compose.onAllNodesWithText("歌手").assertCountEquals(2)
        compose.onNodeWithTag("ex-music-artist-netease:6452").assertExists()
        compose.onAllNodesWithText("专辑").assertCountEquals(2)
        compose.onNodeWithTag("ex-music-album-qq:000I5jJB3blWeN").assertExists()
        compose.onNodeWithText("周杰伦 · 2001 · 10 首 · 专辑").assertExists()

        compose.onNodeWithTag("ex-music-artist-netease:6452").performClick()
        assertEquals(
            ExIntent.OpenMediaArtist(
                provider = "netease",
                id = "6452",
                name = "周杰伦",
                coverUrl = "",
                subtitle = "歌手 · Jay Chou · 591 首 · 46 张专辑",
            ),
            intents.last(),
        )
        compose.onNodeWithTag("ex-music-album-qq:000I5jJB3blWeN").performClick()
        assertEquals(
            ExIntent.OpenMediaAlbum(
                provider = "qq",
                id = "000I5jJB3blWeN",
                name = "范特西",
                coverUrl = "",
                subtitle = "周杰伦 · 2001 · 10 首 · 专辑",
            ),
            intents.last(),
        )

        // 歌手 / 专辑范围芯片：分别只显示对应结果。
        compose.onNodeWithTag("ex-search-scope-artists").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Artists), intents.last())
        compose.onNodeWithTag("ex-music-artist-netease:6452").assertExists()
        compose.onNodeWithTag("ex-music-album-qq:000I5jJB3blWeN").assertDoesNotExist()
        compose.onNodeWithText("蓝色列车").assertDoesNotExist()

        compose.onNodeWithTag("ex-search-scope-albums").performClick()
        assertEquals(ExIntent.SearchScope(ExSearchScope.Albums), intents.last())
        compose.onNodeWithTag("ex-music-album-qq:000I5jJB3blWeN").assertExists()
        compose.onNodeWithTag("ex-music-artist-netease:6452").assertDoesNotExist()
    }

    @Test
    fun collection_detail_renders_tracks_and_back() {
        val detail = ExMediaCollectionDetail(
            kind = "artist",
            provider = "netease",
            id = "6452",
            name = "周杰伦",
            subtitle = "歌手 · Jay Chou · 591 首 · 46 张专辑",
            tracks = listOf(musicA, musicB),
            loading = false,
        )
        launch(base(query = "周杰伦", musicQuery = "周杰伦", mediaDetail = detail))
        compose.onNodeWithTag("ex-music-detail").assertExists()
        compose.onNodeWithText("热门歌曲").assertExists()
        compose.onNodeWithText("蓝色列车").assertExists()
        compose.onNodeWithText("Rain Study").assertExists()

        compose.onNodeWithText("蓝色列车").performClick()
        assertEquals(ExIntent.PlayMediaDetailTrack("netease:1"), intents.last())

        compose.onNodeWithContentDescription("返回搜索结果").performClick()
        assertEquals(ExIntent.CloseMediaDetail, intents.last())
        compose.onAllNodesWithText("热门歌曲").assertCountEquals(0)

        // 加载 / 失败态
        state = base(
            query = "周杰伦",
            mediaDetail = detail.copy(tracks = emptyList(), loading = true),
        )
        compose.onNodeWithText("正在加载歌曲…").assertExists()
        state = base(
            query = "周杰伦",
            mediaDetail = detail.copy(tracks = emptyList(), loading = false, error = "加载失败，请稍后重试"),
        )
        compose.onNodeWithText("加载失败，请稍后重试").assertExists()
    }
}