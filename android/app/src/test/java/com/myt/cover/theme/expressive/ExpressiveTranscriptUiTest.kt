package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.myt.cover.model.WordTime
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.TranscriptSearch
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
 * 表现力主题「字幕与文字稿」界面验收（对应经典 ReaderScreen）：
 * - 本集内查找：查找栏（输入 / 清除 / 取消）、状态行（占位 / 无匹配 / 命中计数）、上一处 / 下一处（循环步进）、命中行内高亮；
 * - 长按句子 → 句子操作浮层（复制 / 记一条笔记 / 书签 / 从这一句朗读 / 跳到这一句）；
 * - 底部时间条（当前时间 · 粗圆角进度轨 · 总时长 · 右侧小播放键，点按定位；无音频不可拖）；
 * - 实时识别占用正文时隐藏查找入口与时间条；
 * - 查词与查找互斥（由 reducer 规则落盘）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveTranscriptUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun base(
        sheets: ExSheet = ExSheet.None,
        lineTarget: ExLineTarget? = null,
        trLookup: Boolean = false,
        trFocus: Boolean = false,
        trWordMode: Boolean = true,
        trLang: ExTrLang = ExTrLang.En,
        trSearchOpen: Boolean = false,
        trSearchQuery: String = "",
        trSearchActive: Int = 0,
        trSearchHits: List<SearchHit> = emptyList(),
        positionMs: Long = 28_000L,
        episodes: List<ExEpisode> = eps,
        nowPlayingId: String? = "ep-0",
        isPlaying: Boolean = false,
    ) = ExUiState(
        view = ExView.Transcript,
        sheet = sheets,
        episodes = episodes,
        queue = episodes.take(3),
        nowPlayingId = nowPlayingId,
        positionMs = positionMs,
        isPlaying = isPlaying,
        dateLabel = "12月26日 星期六",
        trFocus = trFocus,
        trWordMode = trWordMode,
        trLang = trLang,
        trLookup = trLookup,
        trSearchOpen = trSearchOpen,
        trSearchQuery = trSearchQuery,
        trSearchActive = trSearchActive,
        trSearchHits = trSearchHits,
        lineTarget = lineTarget,
    )

    /** 与预览/正式产品同口径的本地扫描（英文原文 + 中文译文，大小写不敏感，按出现顺序）。 */
    private fun scan(lines: List<ExTranscriptLine>, query: String): List<SearchHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<SearchHit>()
        lines.forEachIndexed { i, l ->
            var at = l.en.indexOf(q, 0, ignoreCase = true)
            while (at >= 0) {
                out += SearchHit(i, SearchField.EN, at until at + q.length)
                at = l.en.indexOf(q, at + q.length, ignoreCase = true)
            }
            var zhAt = l.zh.indexOf(q, 0, ignoreCase = true)
            while (zhAt >= 0) {
                out += SearchHit(i, SearchField.ZH, zhAt until zhAt + q.length)
                zhAt = l.zh.indexOf(q, zhAt + q.length, ignoreCase = true)
            }
        }
        return out
    }

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetTrLookup -> if (i.on) {
            s.copy(trLookup = true, trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
        } else {
            s.copy(trLookup = false)
        }
        ExIntent.OpenTrSearch -> s.copy(trSearchOpen = true, trLookup = false)
        ExIntent.CloseTrSearch -> s.copy(trSearchOpen = false, trSearchQuery = "", trSearchActive = 0, trSearchHits = emptyList())
        is ExIntent.SetTrSearchQuery -> s.copy(trSearchQuery = i.text, trSearchActive = 0, trSearchHits = scan(s.transcript, i.text))
        is ExIntent.TrSearchStep -> if (s.trSearchHits.isEmpty()) s else s.copy(
            trSearchActive = TranscriptSearch.step(s.trSearchActive, s.trSearchHits.size, i.delta),
        )
        is ExIntent.TrLineLongPress -> {
            val line = s.transcript.getOrNull(i.index) ?: return s
            s.copy(
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget(
                    episodeId = s.nowPlayingId.orEmpty(),
                    index = i.index,
                    en = line.en,
                    zh = line.zh,
                    startSec = line.startSec,
                    bookmarked = false,
                ),
            )
        }
        is ExIntent.SeekReader -> s.copy(positionMs = i.positionMs.coerceIn(0L, s.durationMs.coerceAtLeast(1L)))
        is ExIntent.LineBookmarkToggle -> s.copy(lineTarget = s.lineTarget?.let { it.copy(bookmarked = !it.bookmarked) })
        is ExIntent.LineJump -> s.copy(sheet = ExSheet.None, lineTarget = null)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, lineTarget = null)
        is ExIntent.SetTrWordMode -> s.copy(trWordMode = i.on)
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

    private fun swap(next: ExUiState) {
        intents.clear()
        state = next
    }

    /* ------------------------------------------------------------ 顶栏分段栏展开 / 收起 */

    @Test
    fun header_toggle_collapses_and_expands_segment_track() {
        launch(base())
        // 初次进入默认收起分段栏，把阅读面积留给正文。
        compose.onAllNodesWithContentDescription("文字稿").assertCountEquals(0)
        compose.onNodeWithTag("ex-tr-tabs-track").assertDoesNotExist()
        compose.onNodeWithContentDescription("展开分段栏").assertExists().performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("文字稿").assertExists()
        // 展开后的分段轨道应铺满标题起点到右缘，与首行形成完整顶栏，而不是悬浮小胶囊。
        val track = compose.onNodeWithTag("ex-tr-tabs-track").getUnclippedBoundsInRoot()
        assertTrue("分段轨道应接近整行宽度，实际 ${track.right - track.left}", track.right - track.left >= 290.dp)
        compose.onNodeWithContentDescription("收起分段栏").assertExists().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("文字稿").assertCountEquals(0)
        compose.onNodeWithTag("ex-tr-tabs-track").assertDoesNotExist()
        compose.onNodeWithContentDescription("展开分段栏").assertExists()
    }

    /* ------------------------------------------------------------ 本集内查找 */

    @Test
    fun search_bar_opens_from_more_sheet_runs_query_steps_and_cancels() {
        launch(base())
        // 一级顶栏只留返回 / 语言 / 更多 / 专注；查找、查词、逐词入口不再占据头部
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查找").assertCountEquals(0)
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
        compose.onAllNodesWithText("在这一集里查找").assertCountEquals(0)
        compose.onNodeWithContentDescription("在本集里查找").assertDoesNotExist()
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(ExIntent.OpenTrMore, intents.last())

        swap(base(sheets = ExSheet.ReaderMore))
        compose.onNodeWithText("本集内查找").performClick()
        assertEquals(listOf(ExIntent.CloseSheet, ExIntent.OpenTrSearch), intents.toList())
        compose.waitForIdle()
        compose.onNodeWithContentDescription("在本集里查找").assertExists()
        compose.onNodeWithText("在这一集里查找").assertExists()
        // 空关键词：不渲染状态行；头部文字入口始终隐藏
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)

        // 输入关键词：命中 2 处（第 6 句 dinner plates / 第 8 句 a few plates）
        val field = compose.onNodeWithContentDescription("在本集里查找")
        field.performTextInput("plates")
        assertEquals(ExIntent.SetTrSearchQuery("plates"), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("共 2 处匹配 · 第 1 处").assertExists()

        // 下一处 → 第 2 处；再下一处循环回第 1 处；上一处循环回第 2 处
        compose.onNodeWithContentDescription("下一处").performClick()
        assertEquals(ExIntent.TrSearchStep(1), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("共 2 处匹配 · 第 2 处").assertExists()
        compose.onNodeWithContentDescription("下一处").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 2 处匹配 · 第 1 处").assertExists()
        compose.onNodeWithContentDescription("上一处").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("共 2 处匹配 · 第 2 处").assertExists()
        assertEquals(ExIntent.TrSearchStep(-1), intents.last())

        // 清除：回到占位、状态行收回
        compose.onNodeWithContentDescription("清除搜索").performClick()
        assertEquals(ExIntent.SetTrSearchQuery(""), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("在这一集里查找").assertExists()
        compose.onAllNodesWithText("共", substring = true).assertCountEquals(0)

        // 取消：收查找栏；头部仍保持精简（更多入口在，文字入口不回来）
        compose.onNodeWithText("取消").performClick()
        assertEquals(ExIntent.CloseTrSearch, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("在本集里查找").assertCountEquals(0)
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)
    }

    @Test
    fun search_status_reports_no_match_and_steps_are_disabled() {
        launch(base(trSearchOpen = true, trSearchQuery = "zzzz", trSearchActive = 0, trSearchHits = scan(eps[0].transcript, "zzzz")))
        compose.onNodeWithText("没有匹配「zzzz」").assertExists()
        compose.onNodeWithContentDescription("下一处").assertExists()
        compose.onNodeWithContentDescription("上一处").assertExists()
        // 无命中时步进钮禁用：点按不发意图，也不出现命中计数行
        compose.onNodeWithContentDescription("下一处").performClick()
        compose.onNodeWithContentDescription("上一处").performClick()
        assertTrue(intents.none { it is ExIntent.TrSearchStep })
        compose.onAllNodesWithText("处匹配", substring = true).assertCountEquals(0)
    }

    @Test
    fun search_hits_chinese_lines_and_highlights_active_line_text() {
        // 中文关键词「盘子」只命中第 8 句译文
        val hits = scan(eps[0].transcript, "盘子")
        assertEquals(1, hits.size)
        assertEquals(SearchField.ZH, hits[0].field)
        launch(base(trSearchOpen = true, trSearchQuery = "盘子", trSearchHits = hits, trLang = ExTrLang.Zh))
        compose.onNodeWithText("共 1 处匹配 · 第 1 处").assertExists()
        // 中文译文仍完整渲染（高亮只铺底色，不改文案）
        compose.onNodeWithText("我习惯了每次端好几个盘子。").assertExists()
        // 状态派生：中文命中只进 zh 区间表，英文区间表为空
        val s = state
        assertTrue(s.trSearchLive)
        assertEquals(emptyMap<Int, List<IntRange>>(), s.trSearchRangesEn)
        assertEquals(1, s.trSearchRangesZh[7]?.size)
        assertEquals(7, s.trSearchCurrentHit?.lineIndex)
        assertEquals(SearchField.ZH, s.trSearchCurrentHit?.field)
    }

    /* ------------------------------------------------------------ 长按句子 → 句子操作浮层 */

    @Test
    fun long_press_line_opens_line_sheet_and_dispatches_actions() {
        launch(base())
        val firstLine = eps[0].transcript[0].en
        compose.onNodeWithText(firstLine).performTouchInput { longClick() }
        assertEquals(ExIntent.TrLineLongPress(0), intents.last())
        compose.waitForIdle()

        // 浮层：标题 + 引用（英中）+ 复制 / 记一条笔记 / 书签 / 朗读 / 跳转
        compose.onNodeWithText("第 27:31 这句").assertExists()
        compose.onAllNodesWithText(firstLine).assertCountEquals(2)
        compose.onNodeWithText(eps[0].transcript[0].zh).assertExists()
        compose.onNodeWithText("复制这一句").assertExists()
        compose.onNodeWithText("记一条笔记").assertExists()
        compose.onNodeWithText("加为书签").assertExists()
        compose.onNodeWithText("从这一句朗读").assertExists()
        compose.onNodeWithText("跳到这一句").assertExists()

        // 书签：切换为「移除书签」
        compose.onNodeWithText("加为书签").performClick()
        assertEquals(ExIntent.LineBookmarkToggle, intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("移除书签").assertExists()

        // 复制 / 笔记发出各自意图
        compose.onNodeWithText("复制这一句").performClick()
        assertEquals(ExIntent.LineCopy, intents.last())
        compose.onNodeWithText("记一条笔记").performClick()
        assertEquals(ExIntent.LineNote, intents.last())

        // 从这一句朗读 / 跳到这一句
        compose.onNodeWithText("从这一句朗读").performClick()
        assertEquals(ExIntent.LineJump(true), intents.last())
        swap(base(sheets = ExSheet.Line, lineTarget = ExLineTarget("ep-0", 0, firstLine, eps[0].transcript[0].zh, 1651.0, false)))
        compose.onNodeWithText("跳到这一句").performClick()
        assertEquals(ExIntent.LineJump(false), intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("跳到这一句").assertCountEquals(0)

        // 关闭句子操作
        swap(base(sheets = ExSheet.Line, lineTarget = ExLineTarget("ep-0", 0, firstLine, eps[0].transcript[0].zh, 1651.0, false)))
        compose.onNodeWithContentDescription("关闭句子操作").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("复制这一句").assertCountEquals(0)
    }

    @Test
    fun long_press_works_in_lookup_mode_and_lookup_chip_stays_exclusive_with_search() {
        launch(base(trLookup = true))
        compose.onNodeWithText("退出查词").assertExists()
        // 查词模式：点单词仍发 WordTap
        compose.onNodeWithText(eps[0].transcript[0].en).assertExists()
        compose.onNodeWithText("退出查词").performClick()
        assertEquals(ExIntent.SetTrLookup(false), intents.last())

        swap(base(trLookup = true, trSearchOpen = true))
        // 查找开启时不渲染查词入口（互斥）
        compose.onAllNodesWithText("退出查词").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 底部时间条 */

    @Test
    fun time_bar_shows_clock_and_total_and_tap_seeks() {
        launch(base(positionMs = 28_000L))
        compose.onNodeWithContentDescription("播放进度").assertExists()
        // 底部只剩进度条 + 右侧小播放键：时间已在正文左侧时间列逐句给出，不再重复时钟读数
        compose.onAllNodesWithText("0:28").assertCountEquals(0)
        compose.onAllNodesWithText("39:53").assertCountEquals(0)
        compose.onAllNodesWithText("−39:25").assertCountEquals(0)

        compose.onNodeWithContentDescription("播放进度").performTouchInput { click(center) }
        compose.waitForIdle()
        val seek = intents.lastOrNull()
        assertTrue("期望 SeekReader，实际 $seek", seek is ExIntent.SeekReader)
        val ms = (seek as ExIntent.SeekReader).positionMs
        assertTrue("点按中点应落在时长中段附近，实际 $ms", ms in 1_150_000L..1_250_000L)
        // 本地 reducer 落盘后时间读数更新
        compose.onAllNodesWithText("0:28").assertCountEquals(0)
    }

    @Test
    fun footer_replaces_mini_capsule_with_play_key_and_clock() {
        launch(base(positionMs = 28_000L))
        // 原悬浮迷你胶囊会再渲染一份节目名；现在页头标题是唯一一份
        compose.onAllNodesWithText(eps[0].show.name).assertCountEquals(1)
        compose.onNodeWithTag("ex-tr-play").assertExists()
        // 小号图标键：保持紧凑尺寸，不再是大号实心圆按钮；进度条占满其余宽度。
        val keyBounds = compose.onNodeWithTag("ex-tr-play").getUnclippedBoundsInRoot()
        val keyW = keyBounds.right - keyBounds.left
        val keyH = keyBounds.bottom - keyBounds.top
        assertTrue("小播放键应保持紧凑，实际 ${keyW}x${keyH}", keyW <= 36.dp && keyH <= 36.dp)
        val barBounds = compose.onNodeWithContentDescription("播放进度").getUnclippedBoundsInRoot()
        assertTrue("进度条应占满主宽度，实际 ${barBounds.right - barBounds.left}",
            barBounds.right - barBounds.left >= 300.dp)
        compose.onNodeWithContentDescription("播放").assertExists()
        compose.onNodeWithTag("ex-tr-play").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())

        swap(base(positionMs = 28_000L, isPlaying = true))
        compose.onNodeWithContentDescription("暂停").assertExists()
        compose.onAllNodesWithContentDescription("播放").assertCountEquals(0)
        compose.onNodeWithTag("ex-tr-play").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
    }

    @Test
    fun time_bar_drag_moves_thumb_preview_and_seeks_on_release() {
        launch(base(positionMs = 28_000L))
        val bar = compose.onNodeWithContentDescription("播放进度")
        bar.performTouchInput {
            down(Offset(width * 0.25f, height / 2f))
            moveTo(Offset(width * 0.75f, height / 2f))
            moveTo(Offset(width * 0.80f, height / 2f))
            up()
        }
        compose.waitForIdle()
        val seek = intents.lastOrNull()
        assertTrue("期望拖动松手发 SeekReader，实际 $seek", seek is ExIntent.SeekReader)
        val ms = (seek as ExIntent.SeekReader).positionMs
        assertTrue("拖到约 80% 应落在 1.85M~1.98M ms，实际 $ms", ms in 1_850_000L..1_980_000L)
    }

    @Test
    fun transcript_error_shows_retry_and_reload_intent() {
        val noLines = eps[0].copy(transcript = emptyList())
        launch(
            base(episodes = listOf(noLines, eps[1], eps[2]))
                .copy(transcriptError = "文字稿加载失败")
        )
        compose.onNodeWithText("文字稿加载失败").assertExists()
        compose.onAllNodesWithText("暂无文字稿").assertCountEquals(0)
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.ReloadTranscript, intents.last())
    }

    @Test
    fun transcript_without_source_shows_empty_without_retry() {
        val noLines = eps[0].copy(transcript = emptyList())
        launch(base(episodes = listOf(noLines, eps[1], eps[2])))
        compose.onNodeWithText("暂无文字稿").assertExists()
        compose.onAllNodesWithText("重试").assertCountEquals(0)
        compose.onNodeWithTag("ex-tr-play").assertExists()
    }

    @Test
    fun time_bar_is_not_draggable_without_audio() {
        val silent = eps[0].copy(episode = eps[0].episode.copy(audioUrl = null, videoUrl = null))
        launch(base(positionMs = 28_000L, episodes = listOf(silent, eps[1], eps[2]), nowPlayingId = "ep-0"))
        compose.onNodeWithContentDescription("播放进度").assertExists()
        compose.onNodeWithContentDescription("播放进度").performTouchInput { click(center) }
        compose.waitForIdle()
        assertTrue(intents.none { it is ExIntent.SeekReader })
    }

    /* ------------------------------------------------------------ 查找 / 查词入口在专注与实时识别下让位 */

    @Test
    fun search_bar_and_time_bar_hidden_in_live_asr_and_focus_mode() {
        val liveOn = ExLiveAsr(
            on = true,
            episodeId = "ep-0",
            text = "live line",
            lines = listOf(ExLiveLine(0.0, "0:00", "live line")),
        )
        launch(base(trSearchOpen = true, trSearchQuery = "plates", trSearchHits = scan(eps[0].transcript, "plates")).copy(live = liveOn))
        compose.onAllNodesWithContentDescription("在本集里查找").assertCountEquals(0)
        // 实时识别沿用原文字稿界面：查找栏隐藏，但播放时间条保留
        compose.onNodeWithContentDescription("播放进度").assertExists()
        compose.onAllNodesWithText("查找").assertCountEquals(0)

        // 专注模式：正文独占，不渲染查找栏、查词胶囊与时间条
        swap(base(trFocus = true, trSearchOpen = true, trSearchQuery = "plates", trSearchHits = scan(eps[0].transcript, "plates")))
        compose.onAllNodesWithContentDescription("在本集里查找").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("播放进度").assertCountEquals(0)
        compose.onNodeWithContentDescription("退出专注").assertExists()
    }

    /* ------------------------------------------------------------ 逐词高亮行 / 逐词·逐句开关 */

    @Test
    fun word_mode_chip_toggles_and_word_timed_line_renders_joined_words() {
        val wordLines = listOf(
            ExTranscriptLine(
                startSec = 0.0,
                endSec = 2.0,
                en = "Hello brave world",
                zh = "你好，勇敢的世界",
                words = listOf(
                    WordTime("Hello", 0.0, 0.4),
                    WordTime("brave", 0.4, 1.0),
                    WordTime("world", 1.0, 1.6),
                ),
            ),
            ExTranscriptLine(startSec = 2.5, endSec = 4.0, en = "Second line", zh = "第二句"),
        )
        val ep = eps[0].copy(transcript = wordLines)
        val linesState = base(positionMs = 200L, episodes = listOf(ep, eps[1]), nowPlayingId = ep.id, trWordMode = true)
        launch(linesState)
        // 词级时间拼出的整行文本（单空格）；一级页面不再有逐词/逐句芯片
        compose.onNodeWithText("Hello brave world").assertExists()
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
        compose.onAllNodesWithText("逐句").assertCountEquals(0)

        // 切逐句：从「更多」浮层点逐词高亮 → 发 SetTrWordMode(false) 并关闭浮层
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(ExIntent.OpenTrMore, intents.last())
        swap(linesState.copy(sheet = ExSheet.ReaderMore))
        compose.onNodeWithText("逐词高亮").assertExists()
        compose.onNodeWithText("逐词").assertExists()
        compose.onNodeWithText("逐词高亮").performScrollTo().performClick()
        assertEquals(listOf(ExIntent.SetTrWordMode(false), ExIntent.CloseSheet), intents.toList())
        assertEquals(false, state.trWordMode)
        compose.waitForIdle()
        compose.onNodeWithText("Hello brave world").assertExists()
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
        compose.onAllNodesWithText("逐句").assertCountEquals(0)

        // 再切回逐词
        swap(base(sheets = ExSheet.ReaderMore, positionMs = 200L, episodes = listOf(ep, eps[1]), nowPlayingId = ep.id, trWordMode = false))
        compose.onNodeWithText("逐句").assertExists()
        compose.onNodeWithText("逐词高亮").performScrollTo().performClick()
        assertEquals(listOf(ExIntent.SetTrWordMode(true), ExIntent.CloseSheet), intents.toList())
        assertEquals(true, state.trWordMode)
        compose.waitForIdle()
        compose.onNodeWithText("Hello brave world").assertExists()
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
    }

    @Test
    fun transcript_and_focus_follow_apple_podcast_style_and_leave_on_expressive_style() {
        launch(base(positionMs = 28_000L, trFocus = false))
        // 默认 playerStyle = AppleMusic：字幕页与播客播放页共用 Apple 黑白样式与模糊封面底。
        compose.onAllNodesWithTag("ex-tr-apple").assertCountEquals(1)
        swap(state.copy(trFocus = true))
        compose.onAllNodesWithTag("ex-tr-apple").assertCountEquals(1)
        // 切回表现力样式后不再挂 Apple 样式。
        swap(state.copy(trFocus = false, playerStyle = ExPlayerStyle.Expressive))
        compose.onAllNodesWithTag("ex-tr-apple").assertCountEquals(0)
    }

    @Test
    fun word_mode_falls_back_to_split_words_when_line_has_no_word_timings() {
        val plainLines = listOf(
            ExTranscriptLine(startSec = 0.0, endSec = 2.0, en = "Plain words fallback", zh = "无词级时间的兜底"),
            ExTranscriptLine(startSec = 2.5, endSec = 4.0, en = "Second line", zh = "第二句"),
        )
        val ep = eps[0].copy(transcript = plainLines)
        launch(base(positionMs = 500L, episodes = listOf(ep, eps[1]), nowPlayingId = ep.id, trWordMode = true))
        // 逐词模式下文本正常；入口收进更多浮层，一级页面不出现逐词/逐句芯片
        compose.onNodeWithText("Plain words fallback").assertExists()
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
        // 浮层里切逐句后同一行文本保持一致，不因模式切换而丢字或变样
        swap(base(sheets = ExSheet.ReaderMore, positionMs = 500L, episodes = listOf(ep, eps[1]), nowPlayingId = ep.id, trWordMode = true))
        compose.onNodeWithText("逐词高亮").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(false, state.trWordMode)
        compose.onNodeWithText("Plain words fallback").assertExists()
    }

    @Test
    fun word_mode_toggle_hidden_in_focus_and_word_line_still_renders_without_toggle() {
        val wordLines = listOf(
            ExTranscriptLine(
                startSec = 0.0,
                endSec = 2.0,
                en = "Focus words here",
                words = listOf(
                    WordTime("Focus", 0.0, 0.5),
                    WordTime("words", 0.5, 1.0),
                    WordTime("here", 1.0, 1.5),
                ),
            ),
        )
        val ep = eps[0].copy(transcript = wordLines)
        launch(base(positionMs = 600L, episodes = listOf(ep), nowPlayingId = ep.id, trFocus = true, trWordMode = true))
        // 专注模式无顶栏/芯片行，但逐词行正常呈现
        compose.onAllNodesWithText("逐词").assertCountEquals(0)
        compose.onAllNodesWithText("逐句").assertCountEquals(0)
        compose.onAllNodesWithText("Focus words here").assertCountEquals(1)
        compose.onNodeWithContentDescription("退出专注").assertExists()
    }

    @Test
    fun focus_keeps_last_spoken_line_during_silence_gap() {
        val lines = listOf(
            ExTranscriptLine(startSec = 0.0, endSec = 1.0, en = "First spoken line", zh = "第一句"),
            ExTranscriptLine(startSec = 5.0, endSec = 6.0, en = "Second spoken line", zh = "第二句"),
        )
        val ep = eps[0].copy(transcript = lines)
        launch(base(positionMs = 400L, episodes = listOf(ep), nowPlayingId = ep.id, trFocus = true))
        compose.onNodeWithContentDescription("当前句：First spoken line").assertExists()
        // 句间静音：当前句仍停留在刚读完的上一句，下一句作为低对比上下文存在
        swap(base(positionMs = 3000L, episodes = listOf(ep), nowPlayingId = ep.id, trFocus = true))
        compose.onNodeWithContentDescription("当前句：First spoken line").assertExists()
        compose.onNodeWithText("Second spoken line").assertExists()
        // 下一句开始后切到新句
        swap(base(positionMs = 5200L, episodes = listOf(ep), nowPlayingId = ep.id, trFocus = true))
        compose.onNodeWithContentDescription("当前句：Second spoken line").assertExists()
    }

@Test
    fun subtitle_style_font_and_lead_actually_change_transcript_and_focus_layout() {
        val small = base(positionMs = 0L, trWordMode = false).copy(readerFontSp = 16f, readerLead = 1.3f)
        launch(small)
        compose.waitForIdle()
        val smallHeight = compose.onNodeWithTag("ex-tr-line-0").fetchSemanticsNode().boundsInRoot.height
        val activeEn = small.transcript[0].en
        swap(small.copy(trFocus = true))
        compose.waitForIdle()
        val smallFocusHeight = compose.onNodeWithContentDescription("当前句：$activeEn")
            .fetchSemanticsNode().boundsInRoot.height

        val large = small.copy(readerFontSp = 28f, readerLead = 1.65f, trFocus = false)
        swap(large)
        compose.waitForIdle()
        val largeHeight = compose.onNodeWithTag("ex-tr-line-0").fetchSemanticsNode().boundsInRoot.height
        swap(large.copy(trFocus = true))
        compose.waitForIdle()
        val largeFocusHeight = compose.onNodeWithContentDescription("当前句：$activeEn")
            .fetchSemanticsNode().boundsInRoot.height

        assertTrue("字号/行距变大后字幕行应明显变高：$smallHeight → $largeHeight", largeHeight > smallHeight * 1.25f)
        assertTrue("专注模式当前句也应跟随字幕样式：$smallFocusHeight → $largeFocusHeight", largeFocusHeight > smallFocusHeight * 1.25f)
    }

    @Test
    fun bilingual_switch_controls_chinese_in_transcript_cache() {
        val zhState = base(trLang = ExTrLang.Zh)
        val activeIndex = zhState.transcriptActiveLine.coerceAtLeast(0)
        val line = zhState.transcript[activeIndex]
        val zhText = line.zh
        assertTrue("示例字幕需要有中文译文", zhText.isNotBlank())

        launch(zhState)
        compose.onNodeWithText(zhText).assertExists()

        // 关闭设置里的「双语」：即使顶栏语言停在简中，也只显示英文原文。
        swap(zhState.copy(bilingual = false))
        compose.waitForIdle()
        compose.onAllNodesWithText(zhText).assertCountEquals(0)
        compose.onAllNodesWithText(line.en).onFirst().assertExists()
    }

    @Test
    fun auto_scroll_switch_controls_following_playback_position() {
        val many = (0 until 40).map { i ->
            ExTranscriptLine(
                startSec = i * 5.0,
                endSec = (i + 1) * 5.0,
                en = "Row $i unique words",
                zh = "第 $i 行",
            )
        }
        val ep = eps[0].copy(transcript = many)
        val initial = base(positionMs = 0L, episodes = listOf(ep), nowPlayingId = ep.id, trWordMode = false)
            .copy(readerAutoScroll = false)
        launch(initial)
        compose.waitForIdle()

        // 手动滚到第 30 行后，播放位置推进到第 2 行：关闭自动滚动时视口不能被拉走。
        compose.onNodeWithTag("ex-tr-list").performScrollToIndex(30)
        compose.waitForIdle()
        compose.onNodeWithText("Row 30 unique words").assertExists()
        swap(initial.copy(positionMs = 10_000L))
        compose.waitForIdle()
        compose.onNodeWithText("Row 30 unique words").assertExists()
        compose.onAllNodesWithText("Row 2 unique words").assertCountEquals(0)

        // 打开自动滚动后立即跟回当前句。
        swap(initial.copy(positionMs = 10_000L, readerAutoScroll = true))
        compose.waitForIdle()
        compose.onNodeWithText("Row 2 unique words").assertExists()
        compose.onAllNodesWithText("Row 30 unique words").assertCountEquals(0)
    }

    @Test
    fun active_line_keeps_same_eye_line_across_short_and_long_sentences() {
        val lines = (0 until 12).map { i ->
            val text = if (i == 3) "Long sentence wraps several lines ".repeat(16) else "Row $i short sentence"
            ExTranscriptLine(
                startSec = i * 5.0,
                endSec = (i + 1) * 5.0,
                en = text,
                zh = "第 $i 行",
            )
        }
        val ep = eps[0].copy(transcript = lines)
        val s = base(positionMs = 10_000L, episodes = listOf(ep), nowPlayingId = ep.id, trWordMode = false)
            .copy(readerAutoScroll = true)
        assertEquals(2, s.transcriptActiveLine)
        assertTrue(s.readerAutoScroll)
        launch(s)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val listBounds = compose.onNodeWithTag("ex-tr-list").fetchSemanticsNode().boundsInRoot
        val expectedTop = listBounds.top + listBounds.height * 0.34f
        val tolerance = with(compose.density) { 32.dp.toPx() }

        val shortLineTop = compose.onNodeWithTag("ex-tr-line-2").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "短句首行应停在 34% 视线锚点附近：line=$shortLineTop expected=$expectedTop list=$listBounds",
            kotlin.math.abs(shortLineTop - expectedTop) < tolerance,
        )

        // 切到会折成多行的长句：首行顶边仍应落在同一条视线水平线，而不是按整块高度重新居中。
        swap(s.copy(positionMs = 15_000L))
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val longLineNode = compose.onNodeWithTag("ex-tr-line-3").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "长句首行视线应与短句一致：long=${longLineNode.top} short=$shortLineTop expected=$expectedTop",
            kotlin.math.abs(longLineNode.top - expectedTop) < tolerance,
        )
    }

    @Test
    fun opens_anchored_to_current_line_even_during_silence_gap() {
        // 真实文字稿带词级时间：一句读完后到下一句开始前存在静音空档，
        // transcriptActiveLine 会返回 -1（高亮熄灭），但打开文字稿仍必须定位到正在播放/刚读完的这一句。
        val lines = (0 until 24).map { i ->
            ExTranscriptLine(
                startSec = i * 5.0,
                endSec = (i + 1) * 5.0,
                en = "Row $i sentence",
                zh = "第 $i 行",
                words = listOf(WordTime("Row", i * 5.0, i * 5.0 + 1.5)),
            )
        }
        val ep = eps[0].copy(transcript = lines)
        val s = base(positionMs = 84_000L, episodes = listOf(ep), nowPlayingId = ep.id, trWordMode = false)
            .copy(readerAutoScroll = true)
        assertEquals(-1, s.transcriptActiveLine)
        assertEquals(16, s.currentLine)
        launch(s)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val listBounds = compose.onNodeWithTag("ex-tr-list").fetchSemanticsNode().boundsInRoot
        val expectedTop = listBounds.top + listBounds.height * 0.34f
        val tolerance = with(compose.density) { 32.dp.toPx() }
        val lineTop = compose.onNodeWithTag("ex-tr-line-16").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "句间静音空档打开文字稿也应把当前句定位到 34% 视线锚点：line=$lineTop expected=$expectedTop list=$listBounds",
            kotlin.math.abs(lineTop - expectedTop) < tolerance,
        )
    }

    /* ------------------------------------------------------------ 自研动效母题：书签落页 / 时间投影 / 句带换气 */

    @Test
    fun bookmark_pin_drops_on_marked_line_and_disappears_when_removed() {
        val lines = listOf(
            ExTranscriptLine(startSec = 0.0, endSec = 4.0, en = "First line to read"),
            ExTranscriptLine(startSec = 4.0, endSec = 8.0, en = "Second line to bookmark"),
            ExTranscriptLine(startSec = 8.0, endSec = 12.0, en = "Third line to read"),
        )
        val ep = eps[0].copy(transcript = lines)
        launch(base(episodes = listOf(ep), nowPlayingId = ep.id))
        compose.onAllNodesWithTag("ex-bookmark-pin", useUnmergedTree = true).assertCountEquals(0)
        // 加为书签：书签标落在被标记句的时间戳下方（书签落页落定后停在该行）
        val mark = ExBookmarkItem(
            id = "mark-1",
            episodeId = ep.id,
            quote = "\"${lines[1].en}\"",
            line = lines[1].en,
            source = "${ep.show.name} · 0:04",
            startSec = lines[1].startSec,
        )
        swap(state.copy(bookmarks = listOf(mark)))
        compose.waitForIdle()
        compose.onNode(
            hasTestTag("ex-bookmark-pin") and hasAnyAncestor(hasTestTag("ex-tr-line-1")),
            useUnmergedTree = true,
        ).assertExists()
        // 取消书签：立即移除
        swap(state.copy(bookmarks = emptyList()))
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-bookmark-pin", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun time_projection_marks_corresponding_line_while_dragging_time_bar() {
        val d = eps[0].episode.durationSec.toDouble()
        val lines = listOf(0.0, 0.2, 0.4, 0.6, 0.8).mapIndexed { i, f ->
            ExTranscriptLine(
                startSec = d * f,
                endSec = d * (f + 0.2),
                en = "Projected line $i",
            )
        }
        val ep = eps[0].copy(transcript = lines)
        launch(base(episodes = listOf(ep), nowPlayingId = ep.id, positionMs = 0L))
        compose.onAllNodesWithTag("ex-time-projection", useUnmergedTree = true).assertCountEquals(0)
        // 按住时间条中点（时长 50%）：时间投影落到第 3 句（起点 40% 那句），且未松手前不提交 Seek
        compose.onNodeWithContentDescription("播放进度").performTouchInput { down(center) }
        compose.waitForIdle()
        compose.onNode(
            hasTestTag("ex-time-projection") and hasAnyAncestor(hasTestTag("ex-tr-line-wrap-2")),
            useUnmergedTree = true,
        ).assertExists()
        assertTrue("拖动中不应提前提交 SeekReader", intents.none { it is ExIntent.SeekReader })
    }

    @Test
    fun time_bar_release_commits_seek_and_clears_projection() {
        val d = eps[0].episode.durationSec.toDouble()
        val lines = listOf(0.0, 0.2, 0.4, 0.6, 0.8).mapIndexed { i, f ->
            ExTranscriptLine(
                startSec = d * f,
                endSec = d * (f + 0.2),
                en = "Projected line $i",
            )
        }
        val ep = eps[0].copy(transcript = lines)
        launch(base(episodes = listOf(ep), nowPlayingId = ep.id, positionMs = 0L))
        // 拖动后松手：提交定位，时间投影交线消失
        compose.onNodeWithContentDescription("播放进度").performTouchInput {
            down(center)
            advanceEventTime(16)
            moveBy(androidx.compose.ui.geometry.Offset(8f, 0f))
            advanceEventTime(16)
            up()
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-time-projection", useUnmergedTree = true).assertCountEquals(0)
        assertTrue("松手应提交 SeekReader", intents.any { it is ExIntent.SeekReader })
    }
}