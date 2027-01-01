package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「单集详情」界面验收：hero、主胶囊（播放 / 暂停 / 继续播放）、读文字稿、四个次级动作、
 * 章节四态（正常 / 空态 / 错误 / AI 忙碌）、当前章高亮样式入口、文字稿预览点行定位、单集简介与返回。
 * 全部用例保持 isPlaying=false。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveEpisodeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val show0 = ExpressiveDemoData.episodes().first().show
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun detail(
        playLabel: String = "播放",
        playing: Boolean = false,
        partial: Boolean = false,
        isCurrent: Boolean = false,
        isFavorite: Boolean = false,
        downloaded: Boolean = false,
        downloading: Boolean = false,
        downloadLabel: String = "下载",
        chapters: List<ExEpisodeChapter> = listOf(
            ExEpisodeChapter(1, "开场", 0, "0:00", false),
            ExEpisodeChapter(2, "中段", 120, "2:00", false),
        ),
        chaptersEmptyChecked: Boolean = false,
        chaptersStateText: String = "章节 · 2 段",
        chapterError: String? = null,
        aiBusy: Boolean = false,
        aiError: String? = null,
        aiOrigin: Boolean = false,
        lines: List<ExTranscriptLine> = listOf(
            ExTranscriptLine(0.0, 4.0, "Hello world.", "你好，世界。"),
            ExTranscriptLine(8.0, 12.0, "Second line.", "第二行。"),
        ),
        description: String = "节目说明正文",
        hasVideo: Boolean = true,
    ) = ExEpisodeDetail(
        id = "ep-x", show = show0, showName = show0.name, title = "第一集：开场",
        meta = "2026/11/13 · 10 分钟 · 2 章", hasAudio = true, hasVideo = hasVideo, isFavorite = isFavorite,
        downloaded = downloaded, downloading = downloading, downloadLabel = downloadLabel,
        isCurrent = isCurrent, playing = playing, partial = partial, playLabel = playLabel,
        chaptersLoading = false, chaptersEmptyChecked = chaptersEmptyChecked,
        chaptersStateText = chaptersStateText, chapterError = chapterError, aiBusy = aiBusy,
        aiError = aiError, aiOrigin = aiOrigin, chapters = chapters, lines = lines,
        bilingual = true, description = description,
    )

    /** 只落返回导航；其余意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.Back -> s.copy(view = s.episodeReturn, episodeId = null, episodeDetail = null)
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
    fun hero_actions_chapters_transcript_and_description_emit() {
        launch(
            ExUiState(
                view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
                episodeReturn = ExView.Player, episodeDetail = detail(),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        // hero：节目名大写 + 标题 + 「日期 · 时长 · 章数」
        compose.onNodeWithText(show0.name.uppercase()).assertExists()
        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText("2026/11/13 · 10 分钟 · 2 章").assertExists()
        // 主胶囊（未听 → 「播放」）与「读文字稿」
        compose.onNodeWithText("播放").performClick()
        assertEquals(ExIntent.PlayEpisodeAction("ep-x"), intents.last())
        compose.onNodeWithText("读文字稿").performClick()
        assertEquals(ExIntent.ReadEpisode("ep-x", null), intents.last())
        // 四个次级动作
        compose.onNodeWithText("加入队列").performClick()
        assertEquals(ExIntent.AddEpisodeToQueue("ep-x"), intents.last())
        compose.onNodeWithText("下载").performClick()
        assertEquals(ExIntent.DownloadEpisode("ep-x"), intents.last())
        compose.onNodeWithText("收藏").performClick()
        assertEquals(ExIntent.ToggleEpisodeFavorite("ep-x"), intents.last())
        compose.onNodeWithText("分享").performClick()
        assertEquals(ExIntent.ShareEpisode("ep-x"), intents.last())
        // 有视频流的单集才给「视频」入口，点了进视频播放页
        compose.onNodeWithText("视频").performClick()
        assertEquals(ExIntent.OpenVideo("ep-x"), intents.last())
        // 章节：状态行 + 两行 + 右侧「刷新 / AI 生成」；点行跳章节起点
        compose.onNodeWithText("章节 · 2 段").assertExists()
        compose.onNodeWithText("开场").assertExists()
        compose.onNodeWithText("2:00").assertExists()
        compose.onNodeWithText("中段").performClick()
        assertEquals(ExIntent.PlayChapter("ep-x", 120), intents.last())
        compose.onNodeWithText("刷新").performClick()
        assertEquals(ExIntent.RefreshEpisodeChapters("ep-x"), intents.last())
        compose.onNodeWithText("AI 生成").performClick()
        assertEquals(ExIntent.GenerateEpisodeChapters("ep-x"), intents.last())
        // 文字稿预览：英 + 中；读全文 / 点行带秒数
        compose.onNodeWithText("Hello world.").assertExists()
        compose.onNodeWithText("你好，世界。").assertExists()
        compose.onNodeWithText("读全文").performClick()
        assertEquals(ExIntent.ReadEpisode("ep-x", null), intents.last())
        compose.onNodeWithText("Second line.").performClick()
        assertEquals(ExIntent.ReadEpisode("ep-x", 8.0), intents.last())
        // 单集简介
        compose.onNodeWithText("单集简介").assertExists()
        compose.onNodeWithText("节目说明正文").assertExists()
        // 返回：回到进来之前那一页
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Player, state.view)
    }

    @Test
    fun playing_partial_downloading_and_ai_chapter_labels() {
        launch(
            ExUiState(
                view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
                episodeReturn = ExView.Player,
                episodeDetail = detail(
                    playLabel = "暂停", playing = true, partial = true, isCurrent = true,
                    isFavorite = true, downloading = true, downloadLabel = "下载中",
                    aiOrigin = true, chaptersStateText = "AI 章节 · 2 段",
                    chapters = listOf(
                        ExEpisodeChapter(1, "开场", 0, "0:00", true),
                        ExEpisodeChapter(2, "中段", 120, "2:00", false),
                    ),
                ),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        // 正在播 → 主胶囊「暂停」
        compose.onNodeWithText("暂停").performClick()
        assertEquals(ExIntent.PlayEpisodeAction("ep-x"), intents.last())
        // 已收藏 / 下载中 文案
        compose.onNodeWithText("已收藏").assertExists()
        compose.onNodeWithText("下载中").assertExists()
        // AI 章节：标题行按钮变「恢复 RSS / AI 重新生成」，状态行写「AI 章节」
        compose.onNodeWithText("AI 章节 · 2 段").assertExists()
        compose.onNodeWithText("恢复 RSS").performClick()
        assertEquals(ExIntent.RefreshEpisodeChapters("ep-x"), intents.last())
        compose.onNodeWithText("AI 重新生成").performClick()
        assertEquals(ExIntent.GenerateEpisodeChapters("ep-x"), intents.last())
        compose.onAllNodesWithText("刷新").assertCountEquals(0)
    }

    @Test
    fun empty_chapters_and_error_actions() {
        launch(
            ExUiState(
                view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
                episodeReturn = ExView.Home,
                episodeDetail = detail(
                    chapters = emptyList(), chaptersEmptyChecked = true,
                    chaptersStateText = "尚未加载章节", partial = true, playLabel = "继续播放",
                    downloaded = true, downloadLabel = "已下载",
                    lines = emptyList(), description = "",
                ),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        // 主胶囊：进行中 → 「继续播放」；下载键：已下载
        compose.onNodeWithText("继续播放").performClick()
        assertEquals(ExIntent.PlayEpisodeAction("ep-x"), intents.last())
        compose.onNodeWithText("已下载").assertExists()
        // 章节空态行：一句状态 + 「AI 生成章节」；标题行只留文字键「重新检查」
        compose.onNodeWithText("这一集没有章节").assertExists()
        compose.onNodeWithText("AI 生成章节").performClick()
        assertEquals(ExIntent.GenerateEpisodeChapters("ep-x"), intents.last())
        compose.onNodeWithText("重新检查").performClick()
        assertEquals(ExIntent.RefreshEpisodeChapters("ep-x"), intents.last())
        compose.onAllNodesWithText("刷新").assertCountEquals(0)
        // 没有文字稿预览与单集简介：两段整段不占位
        compose.onAllNodesWithText("读全文").assertCountEquals(0)
        compose.onAllNodesWithText("单集简介").assertCountEquals(0)
        // 返回首页
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExView.Home, state.view)
    }

    @Test
    fun chapter_error_and_ai_busy_rows() {
        launch(
            ExUiState(
                view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
                episodeReturn = ExView.Player,
                episodeDetail = detail(
                    chapterError = "超时", aiBusy = true, aiError = "配额不足",
                    chapters = emptyList(), chaptersStateText = "正在用 AI 生成章节…",
                ),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        // AI 生成中：状态行 + 两条错误合并成一行状态句；标题行右侧不放任何按钮
        compose.onNodeWithText("正在用 AI 生成章节…").assertExists()
        compose.onNodeWithText("生成章节失败：配额不足；章节加载失败：超时").assertExists()
        compose.onAllNodesWithText("生成章节失败：配额不足").assertCountEquals(0)
        compose.onAllNodesWithText("章节加载失败：超时").assertCountEquals(0)
        compose.onAllNodesWithText("重试").assertCountEquals(0)
        compose.onAllNodesWithText("AI 生成章节").assertCountEquals(0)
        compose.onAllNodesWithText("刷新").assertCountEquals(0)
    }

    @Test
    fun chapter_error_without_busy_offers_retry_and_generate() {
        launch(
            ExUiState(
                view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
                episodeReturn = ExView.Player,
                episodeDetail = detail(chapterError = "超时", chapters = emptyList(), chaptersStateText = "尚未加载章节"),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        compose.onNodeWithText("章节加载失败：超时").assertExists()
        compose.onNodeWithText("重试").performClick()
        assertEquals(ExIntent.RefreshEpisodeChapters("ep-x"), intents.last())
        compose.onNodeWithText("AI 生成章节").performClick()
        assertEquals(ExIntent.GenerateEpisodeChapters("ep-x"), intents.last())
    }
}