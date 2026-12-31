package com.myt.cover.theme.expressive

import androidx.compose.ui.graphics.Color
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.ShareRules
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import com.myt.cover.ui.formatCacheSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 表现力主题纯 Kotlin 守门：色板角色对比度、低音包络纯函数、格式化与状态派生、演示控制器意图路由。 */
class ExpressiveThemeTest {

    /* ------------------------------------------------------------ 色板 */

    private val covers = listOf(
        0xFF164244L to 0xFF082021L, // 青绿
        0xFF682438L to 0xFF370E19L, // 酒红
        0xFF0F3F5DL to 0xFF051F2EL, // 深蓝
        0xFF433D0BL to 0xFF201D04L, // 赭黄
        0xFF6E1F28L to 0xFF3B0B10L, // 暗红
    )

    @Test
    fun palette_follows_cover_hue_and_falls_back_when_dynamic_off() {
        val tealDark = ExpressivePalettes.from(0xFF164244, 0xFF082021, dark = true)
        val tealLight = ExpressivePalettes.forShow(show("aspiring"), dark = false)
        assertTrue(tealDark.dark)
        assertFalse(tealLight.dark)
        assertTrue("hue=${tealDark.hue}", tealDark.hue in 150f..230f)
        assertNotEquals(tealDark.surface, tealLight.surface)

        // 关闭封面动态取色：不管封面是什么色相，都回退固定品牌冷蓝色相（而不是会发粉的暖红橙）
        val fixed = ExpressivePalettes.from(0xFF0F3F5D, 0xFF051F2E, dark = true, dynamic = false)
        assertEquals(ExpressivePalettes.FALLBACK_HUE, fixed.hue, 0.001f)
        assertTrue("fallback hue=${ExpressivePalettes.FALLBACK_HUE}", ExpressivePalettes.FALLBACK_HUE in 220f..280f)
        val primaryHue = ExpressiveColor.fromArgb(0xFF000000L or argb(fixed.primary)).h
        assertEquals(ExpressivePalettes.FALLBACK_HUE, primaryHue, 10f)
        val glowHue = ExpressiveColor.fromArgb(0xFF000000L or argb(fixed.glowB)).h
        assertEquals(ExpressivePalettes.FALLBACK_HUE, glowHue, 8f)
        // 亮色回退表面应是冷中性，不再带粉色偏色（R 不应明显高于 B）。
        val lightFixed = ExpressivePalettes.from(0xFF0F3F5D, 0xFF051F2E, dark = false, dynamic = false)
        val surfaceHue = ExpressiveColor.fromArgb(0xFF000000L or argb(lightFixed.surface)).h
        assertEquals(ExpressivePalettes.FALLBACK_HUE, surfaceHue, 12f)
    }

    @Test
    fun oklch_roundtrip_stays_within_one_step() {
        val samples = listOf(0xFF164244L, 0xFF682438L, 0xFF0F3F5DL, 0xFF433D0BL, 0xFFFFFFFFL, 0xFF000000L, 0xFF7FE5C6L)
        for (argb in samples) {
            val c = ExpressiveColor.fromArgb(argb)
            val back = ExpressiveColor.toArgb(c.l, c.c, c.h)
            for (shift in intArrayOf(16, 8, 0)) {
                val a = ((argb shr shift) and 0xFF).toInt()
                val b = ((back shr shift) and 0xFF).toInt()
                assertTrue("argb=${argb.toString(16)} roundtrip=$back shift=$shift", kotlin.math.abs(a - b) <= 2)
            }
        }
    }

    @Test
    fun dark_and_light_roles_hold_wcag_contrast_for_every_cover() {
        for ((c1, c2) in covers) {
            for (dark in listOf(true, false)) {
                val p = ExpressivePalettes.from(c1, c2, dark)
                val tag = "c1=${c1.toString(16)} dark=$dark"
                fun ratio(fg: Color, bg: Color) = ExpressiveColor.contrast(fg, bg)

                assertTrue("$tag onSurface/surface=${ratio(p.onSurface, p.surface)}", ratio(p.onSurface, p.surface) >= 7f)
                assertTrue("$tag onSurfaceVariant/surface=${ratio(p.onSurfaceVariant, p.surface)}", ratio(p.onSurfaceVariant, p.surface) >= 4.5f)
                assertTrue("$tag onSurfaceFaint/surface=${ratio(p.onSurfaceFaint, p.surface)}", ratio(p.onSurfaceFaint, p.surface) >= 3f)
                assertTrue("$tag onSurface/surfaceHigh=${ratio(p.onSurface, p.surfaceHigh)}", ratio(p.onSurface, p.surfaceHigh) >= 4.5f)
                assertTrue("$tag onSurfaceVariant/surfaceHigh=${ratio(p.onSurfaceVariant, p.surfaceHigh)}", ratio(p.onSurfaceVariant, p.surfaceHigh) >= 3.5f)
                assertTrue("$tag primary/surface=${ratio(p.primary, p.surface)}", ratio(p.primary, p.surface) >= 3f)
                assertTrue("$tag onPrimary/primary=${ratio(p.onPrimary, p.primary)}", ratio(p.onPrimary, p.primary) >= 3f)
                assertTrue(
                    "$tag onPrimaryContainer/primaryContainer=${ratio(p.onPrimaryContainer, p.primaryContainer)}",
                    ratio(p.onPrimaryContainer, p.primaryContainer) >= 4.5f,
                )
            }
        }
    }

    /* ------------------------------------------------------------ 低音包络 */

    @Test
    fun synthetic_bass_stays_in_range_and_peaks_on_the_beat() {
        val min = (0 until 2000).minOf { ExpressiveBass.synthetic(it * 0.007) }
        val max = (0 until 2000).maxOf { ExpressiveBass.synthetic(it * 0.007) }
        assertTrue("min=$min", min >= 0.08f)
        assertTrue("max=$max", max <= 1f)
        assertTrue("peak should be reasonably loud", max >= 0.7f)

        val beat = 60.0 / ExpressiveBass.BPM
        val onBeat = ExpressiveBass.synthetic(beat * 8)
        val offBeat = ExpressiveBass.synthetic(beat * 8 + beat * 0.30)
        assertTrue("onBeat=$onBeat offBeat=$offBeat", onBeat > offBeat)
        // 同一拍内相位一致：整拍落点稳定（不同乐句起伏允许小幅差异）
        assertEquals(ExpressiveBass.synthetic(beat * 4), ExpressiveBass.synthetic(beat * 8), 0.25f)
        // 每一拍拍头（避开相位回绕点 1ms 后）都比同拍偏拍处更响
        for (k in 1..16) {
            assertTrue("beat $k", ExpressiveBass.synthetic(beat * k + 0.01) > ExpressiveBass.synthetic(beat * k + beat * 0.30))
        }
    }

    @Test
    fun low_band_reads_only_low_bins_and_normalizes() {
        assertEquals(0f, ExpressiveBass.lowBand(ByteArray(0), 44100), 0f)
        assertEquals(0f, ExpressiveBass.lowBand(ByteArray(1024), 0), 0f)
        assertEquals(0f, ExpressiveBass.lowBand(ByteArray(1024), 44100), 1e-6f)

        // captureSize=1024 → 512 bins，44100Hz 下 binHz≈43Hz：bin 0..2 落在 20–120Hz
        val low = ByteArray(1024)
        for (i in 0..2) {
            low[i * 2] = 100
            low[i * 2 + 1] = 100
        }
        val lowEnergy = ExpressiveBass.lowBand(low, 44100)
        assertTrue("lowEnergy=$lowEnergy", lowEnergy >= 0.9f)

        // 高频只放能量：低频段应读不到
        val high = ByteArray(1024)
        for (i in 100..120) {
            high[i * 2] = 120
            high[i * 2 + 1] = 120
        }
        assertEquals(0f, ExpressiveBass.lowBand(high, 44100), 1e-6f)
    }

    @Test
    fun synthetic_source_uses_injected_clock() {
        val src = SyntheticBassSource { 8_000L }
        assertEquals(ExpressiveBass.synthetic(8.0), src.amplitude(), 1e-6f)
        assertTrue(ExpressiveBass.IDLE in 0f..1f)
    }

    /* ------------------------------------------------------------ 格式化 */

    @Test
    fun format_clock_remaining_and_speed() {
        assertEquals("28:12", ExFormat.clock(1692_000L))
        assertEquals("1:02:03", ExFormat.clock(3723_000L))
        assertEquals("0:00", ExFormat.clock(-5L))
        assertEquals("6:30", ExFormat.chapterClock(390))
        assertEquals("剩余 11:41", ExFormat.remaining(2393_000L - 1692_000L))

        assertEquals("1.0×", ExFormat.speedLabel(1f))
        assertEquals("1.25×", ExFormat.speedLabel(1.25f))
        assertEquals("0.75×", ExFormat.speedLabel(0.75f))
        assertEquals("1.50×", ExFormat.speedLabel(1.5f))

        var s = 1f
        val seen = mutableListOf(s)
        repeat(5) { s = ExFormat.nextSpeed(s); seen += s }
        assertEquals(listOf(1f, 1.25f, 1.5f, 2f, 0.75f, 1f), seen)

        var t: String? = null
        val sleeps = mutableListOf(t)
        repeat(4) { t = ExFormat.nextSleep(t); sleeps += t }
        assertEquals(listOf(null, "15 分钟", "30 分钟", "45 分钟", null), sleeps)

        assertEquals(listOf(-15, 30), ExFormat.SKIP_STEPS_SEC.toList())
    }

    /* ------------------------------------------------------------ 状态派生 */

    private fun show(id: String, c1: Long = 0xFF164244, c2: Long = 0xFF082021) = Show(
        id = id, slug = id, name = "Show $id", host = "Host", freq = "每周一", cat = "心理",
        c1 = c1, c2 = c2, mono = "S$id", unread = 0,
    )

    private fun episode(id: String, showId: String, dur: Int = 1000) = Episode(
        id = id, showId = showId, title = "Title $id", dateLabel = "2026/11/13",
        durationSec = dur, audioUrl = null, isSample = true,
        chapters = listOf(Chapter("开场", 0), Chapter("中段", 300)),
    )

    private fun demoState(): ExUiState {
        val sh = show("s1")
        val e1 = ExEpisode(
            show = sh, episode = episode("e1", sh.id, 1000),
            numberLabel = "#1", isNew = true, isFavorite = true, isDownloaded = false,
            chapters = listOf(Chapter("开场", 0), Chapter("中段", 300)),
            transcript = listOf(
                ExTranscriptLine(100.0, 110.0, "a", "甲", "a"),
                ExTranscriptLine(200.0, 210.0, "b", "乙", "e"),
                ExTranscriptLine(300.0, 310.0, "c", "丙", "bing"),
            ),
        )
        val e2 = ExEpisode(
            show = sh, episode = episode("e2", sh.id, 500),
            numberLabel = "#2", isNew = false, isFavorite = false, isDownloaded = true,
        )
        val e3 = ExEpisode(show = sh, episode = episode("e3", sh.id, 200), numberLabel = "#3", isNew = true, isFavorite = false, isDownloaded = true)
        return ExUiState(
            episodes = listOf(e1, e2, e3),
            queue = listOf(e1, e2, e3),
            nowPlayingId = "e1", heroId = "e1", positionMs = 305_000L, isPlaying = true,
            liked = true, searchQuery = "",
        )
    }

    @Test
    fun state_derivations_cover_filters_search_and_current_line() {
        val s = demoState()
        assertEquals(1000_000L, s.durationMs)
        assertEquals(695_000L, s.remainingMs)
        assertEquals(0.305f, s.progress, 1e-4f)
        assertEquals(2, s.currentLine) // 305s 在 300s 之后 → 第三条
        assertEquals(1, s.copy(positionMs = 250_000L).currentLine)
        assertEquals(0, s.copy(positionMs = 0L).currentLine) // 早于首句时停在 0
        assertTrue(s.copy(positionMs = 5000_000L).progress <= 1f)
        assertEquals(0f, s.copy(nowPlayingId = null).progress, 0f)

        assertEquals(3, s.count(ExHomeFilter.All))
        assertEquals(2, s.count(ExHomeFilter.New))
        assertEquals(1, s.count(ExHomeFilter.Favorites))
        assertEquals(2, s.count(ExHomeFilter.Downloaded))
        assertEquals(2, s.copy(homeFilter = ExHomeFilter.New).homeEpisodes.size)

        assertEquals(3, s.searchResults.size) // 空查询返回全部
        assertEquals(1, s.copy(searchQuery = "title e2").searchResults.size)
        assertEquals(0, s.copy(searchQuery = "不存在").searchResults.size)

        assertEquals(2, s.chapters.size)
        assertEquals("e1", s.hero?.id)
        assertEquals("e1", s.copy(heroId = null).hero?.id) // heroId 缺失退回 nowPlaying
        assertEquals(3, s.transcript.size)
        assertEquals(ExTranscriptLine(100.0, 110.0, "a", "甲", "a").startMs, 100_000L)
    }

    @Test
    fun dark_mode_follows_appearance_switch() {
        val s = demoState().copy(appearance = ExAppearance.System)
        assertTrue(s.copy(systemDark = true).dark)
        assertFalse(s.copy(systemDark = false).dark)
        assertTrue(s.copy(appearance = ExAppearance.Dark, systemDark = false).dark)
        assertFalse(s.copy(appearance = ExAppearance.Light, systemDark = true).dark)
    }

    /* ------------------------------------------------------------ 演示控制器（意图路由） */

    @Test
    fun duration_summary_rounds_to_minutes_and_omits_zero_parts() {
        assertEquals("", ExFormat.durationSummary(0L))
        assertEquals("", ExFormat.durationSummary(-5_000L))
        assertEquals("45 分钟", ExFormat.durationSummary(45 * 60_000L))
        // 59 分 45 秒四舍五入到 60 分 → 进位成「1 小时」而不是「60 分钟」
        assertEquals("1 小时", ExFormat.durationSummary(59 * 60_000L + 45_000L))
        assertEquals("2 小时 32 分钟", ExFormat.durationSummary(9_100_000L)) // 151.7 分 → 152 分
        // 119 分 31 秒 → 120 分 →「2 小时」
        assertEquals("2 小时", ExFormat.durationSummary(119 * 60_000L + 31_000L))
    }

    @Test
    fun demo_controller_routes_intents_like_the_real_adapter() {
        val c = ExpressiveDemoController(systemDark = { true })
        val start = c.state
        assertEquals(ExView.Home, start.view)
        assertEquals("ep-0", start.nowPlayingId)
        assertEquals(10, start.transcript.size)
        assertEquals(6, start.currentLine) // 1692s → 28:10 那句

        // 播放 / 暂停 / 快进 / 拖动
        c.send(ExIntent.TogglePlay)
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.TogglePlay)
        assertTrue(c.state.isPlaying)
        val p0 = c.state.positionMs
        c.send(ExIntent.SkipBy(30))
        assertEquals(p0 + 30_000L, c.state.positionMs)
        c.send(ExIntent.Seek(-100L))
        assertEquals(0L, c.state.positionMs)
        c.send(ExIntent.SkipBy(-15))
        assertEquals(0L, c.state.positionMs) // 下限钳制

        // 切换单集：重置到该集起始句，打开播放页
        c.send(ExIntent.PlayEpisode("ep-2"))
        assertEquals("ep-2", c.state.nowPlayingId)
        assertEquals(643_000L, c.state.positionMs)
        assertEquals(ExView.Player, c.state.view)
        assertTrue(c.state.isPlaying)

        // 队列上一集 / 下一集循环
        c.send(ExIntent.NextEpisode)
        assertEquals("ep-3", c.state.nowPlayingId)
        c.send(ExIntent.PrevEpisode)
        assertEquals("ep-2", c.state.nowPlayingId)
        c.send(ExIntent.PrevEpisode)
        assertEquals("ep-1", c.state.nowPlayingId)

        // 喜欢 / 下载写回当前集
        val likedBefore = c.state.liked
        c.send(ExIntent.ToggleLiked)
        assertEquals(!likedBefore, c.state.liked)
        assertEquals(!likedBefore, c.state.episode("ep-1")?.isFavorite)
        val dlBefore = c.state.episode("ep-1")?.isDownloaded
        c.send(ExIntent.ToggleDownload)
        assertEquals(dlBefore?.not(), c.state.episode("ep-1")?.isDownloaded)

        // 播放队列：当前集加入/移出切换、单行移出、清空（当前集 ep-1 初始在队列里）
        assertTrue(c.state.inQueue)
        c.send(ExIntent.ToggleQueue)
        assertFalse(c.state.inQueue)
        assertFalse(c.state.queue.any { it.id == "ep-1" })
        c.send(ExIntent.ToggleQueue)
        assertTrue(c.state.inQueue)
        assertEquals("ep-1", c.state.queue.last().id) // 重新加入排在队尾
        c.send(ExIntent.RemoveFromQueue("ep-3"))
        assertFalse(c.state.queue.any { it.id == "ep-3" })
        assertTrue(c.state.inQueue) // 移出别的集不影响当前集
        c.send(ExIntent.ClearQueue)
        assertTrue(c.state.queue.isEmpty())
        assertFalse(c.state.inQueue)
        c.send(ExIntent.NextEpisode) // 空队列时切集不动
        assertEquals("ep-1", c.state.nowPlayingId)

        // 倍速 / 睡眠定时循环
        c.send(ExIntent.CycleSpeed)
        assertEquals(1.25f, c.state.speed, 1e-4f)
        c.send(ExIntent.ToggleSleepTimer)
        assertEquals("15 分钟", c.state.sleepLabel)
        repeat(2) { c.send(ExIntent.ToggleSleepTimer) }
        assertEquals("45 分钟", c.state.sleepLabel)
        c.send(ExIntent.ToggleSleepTimer)
        assertNull(c.state.sleepLabel)

        // Sheet 与视图跳转
        c.send(ExIntent.OpenFeatures)
        assertEquals(ExSheet.Features, c.state.sheet)
        c.send(ExIntent.Back)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExView.Player, c.state.view) // 关 Sheet 不退出画面

        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        c.send(ExIntent.SetTrFocus(true))
        assertTrue(c.state.trFocus)
        c.send(ExIntent.Back) // 专注 → 普通
        assertFalse(c.state.trFocus)
        assertEquals(ExView.Transcript, c.state.view)
        c.send(ExIntent.Back) // 普通 → 播放页
        assertEquals(ExView.Player, c.state.view)

        c.send(ExIntent.OpenSettings)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.SetAppearance(ExAppearance.Light))
        assertFalse(c.state.dark)
        c.send(ExIntent.SetPlayerStyle(ExPlayerStyle.Immersive))
        assertEquals(ExPlayerStyle.Immersive, c.state.playerStyle)
        c.send(ExIntent.SetLyricStyle(ExLyricStyle.Classic))
        assertEquals(ExLyricStyle.Classic, c.state.lyricStyle)
        c.send(ExIntent.SetGlass(false))
        assertFalse(c.state.glass)
        c.send(ExIntent.SetGlassStrength(52))
        assertEquals(50, c.state.glassStrength)
        c.send(ExIntent.SetGlass(true))
        assertTrue(c.state.glass)
        assertEquals(50, c.state.glassStrength)
        c.send(ExIntent.SetMotion(false))
        assertFalse(c.state.motion)
        // 拟物动效默认关、不强制启用；只由用户显式打开
        assertFalse(c.state.matter)
        c.send(ExIntent.SetMatter(true))
        assertTrue(c.state.matter)
        c.send(ExIntent.SetMatter(false))
        assertFalse(c.state.matter)
        c.send(ExIntent.SetDynamicColor(false))
        assertFalse(c.state.dynamicColor)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)

        // 搜索页与返回
        c.send(ExIntent.OpenSearch)
        assertEquals(ExView.Search, c.state.view)
        c.send(ExIntent.SetSearchQuery("Light Brigade"))
        assertEquals(1, c.state.searchResults.size)
        assertEquals("ep-1", c.state.searchResults.first().id)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_local_files_import_link_record_batch_remove_and_back() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenLocalFiles)
        assertEquals(ExView.LocalFiles, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(2, c.state.localFiles.size)
        assertEquals("TE", c.state.localFiles.first().initials)
        assertEquals("42 分钟 · 已转写", c.state.localFiles.first().sub)
        assertEquals("18 分钟 · 待转写", c.state.localFiles.last().sub)

        // 导入方式浮层：选择 / 链接 / 录一段；返回键先收浮层不离开页面
        c.send(ExIntent.OpenLocalImportSheet)
        assertEquals(ExLocalSheet.Import, c.state.localSheet)
        c.send(ExIntent.Back)
        assertEquals(ExLocalSheet.None, c.state.localSheet)
        assertEquals(ExView.LocalFiles, c.state.view)

        // 链接导入：非法地址留着浮层并给错误；一改输入错误即散；合法地址收起浮层、清输入、加一条文件
        c.send(ExIntent.OpenLocalLinkSheet)
        assertEquals(ExLocalSheet.Link, c.state.localSheet)
        c.send(ExIntent.SetLocalLinkInput("ftp://example.invalid/a.mp3"))
        c.send(ExIntent.ImportLocalLink)
        assertEquals(ExLocalSheet.Link, c.state.localSheet)
        assertEquals("请输入有效的 http/https 音频直链", c.state.localLinkError)
        c.send(ExIntent.SetLocalLinkInput("https://example.invalid/a.mp3"))
        assertNull(c.state.localLinkError)
        c.send(ExIntent.ImportLocalLink)
        assertEquals(ExLocalSheet.None, c.state.localSheet)
        assertEquals("", c.state.localLinkInput)
        assertEquals(3, c.state.localFiles.size)

        // 选文件：关浮层（真正拉起系统选择器在宿主）
        c.send(ExIntent.OpenLocalImportSheet)
        c.send(ExIntent.PickLocalAudio)
        assertEquals(ExLocalSheet.None, c.state.localSheet)

        // 录一段：开录 → 浮层由录制状态撑起 → 停止并保存落成一条新文件
        c.send(ExIntent.OpenLocalImportSheet)
        c.send(ExIntent.StartRecording)
        assertEquals(ExLocalSheet.None, c.state.localSheet)
        assertTrue(c.state.localRecording)
        c.send(ExIntent.StopRecording)
        assertFalse(c.state.localRecording)
        assertFalse(c.state.localRecordSaving)
        assertEquals(4, c.state.localFiles.size)
        assertEquals("新录音", c.state.localFiles.last().name)

        // 取消录音：不留文件
        c.send(ExIntent.StartRecording)
        c.send(ExIntent.CancelRecording)
        assertFalse(c.state.localRecording)
        assertEquals(4, c.state.localFiles.size)

        // 批量转写 ↔ 取消
        c.send(ExIntent.ToggleBatchTranscribe)
        assertTrue(c.state.localBatchRunning)
        assertEquals(0.4f, c.state.localBatchFraction)
        assertTrue(c.state.localBatchStage.isNotBlank())
        c.send(ExIntent.ToggleBatchTranscribe)
        assertFalse(c.state.localBatchRunning)
        assertNull(c.state.localBatchFraction)
        assertEquals("", c.state.localBatchStage)

        // 移除单条
        val victim = c.state.localFiles.first().id
        c.send(ExIntent.RemoveLocalFile(victim))
        assertEquals(3, c.state.localFiles.size)
        assertTrue(c.state.localFiles.none { it.id == victim })

        // 无浮层时返回才回首页
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_notes_page_tabs_remove_clear_and_jump_into_transcript() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenFeatures)
        assertEquals(ExSheet.Features, c.state.sheet)
        c.send(ExIntent.OpenNotes)
        assertEquals(ExView.Notes, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExNoteTab.Excerpts, c.state.noteTab)
        assertEquals(2, c.state.excerpts.size)
        assertEquals(2, c.state.bookmarks.size)
        assertEquals(2, c.state.notes.size)

        // 分段切换：只换选中段，数据不动
        c.send(ExIntent.SetNoteTab(ExNoteTab.Bookmarks))
        assertEquals(ExNoteTab.Bookmarks, c.state.noteTab)
        c.send(ExIntent.SetNoteTab(ExNoteTab.Notes))
        assertEquals(ExNoteTab.Notes, c.state.noteTab)

        // 删单条：只掉这一条
        val firstId = c.state.excerpts.first().id
        c.send(ExIntent.RemoveExcerpt(firstId))
        assertEquals(1, c.state.excerpts.size)
        assertTrue(c.state.excerpts.none { it.id == firstId })

        // 清空：归零
        c.send(ExIntent.ClearExcerpts)
        assertTrue(c.state.excerpts.isEmpty())

        // 点摘录 / 书签 / 笔记：进入文字稿并带上集与定位
        c.send(ExIntent.OpenNotes)
        assertEquals(2, c.state.excerpts.size) // 重新进入时按本机数据重建（Demo 里重建样例）
        val ex = c.state.excerpts.first()
        c.send(ExIntent.OpenExcerpt(ex.id))
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ex.episodeId, c.state.nowPlayingId)
        assertEquals(ex.startSec, c.state.trJumpSec!!, 0.0)
        c.send(ExIntent.Back)
        assertEquals(ExView.Notes, c.state.view) // 从摘录跳进文字稿，返回回到摘录与笔记
        assertNull(c.state.trJumpSec)

        c.send(ExIntent.OpenNotes)
        val bk = c.state.bookmarks.first()
        c.send(ExIntent.OpenBookmark(bk.id))
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(bk.episodeId, c.state.nowPlayingId)
        assertEquals(bk.startSec, c.state.trJumpSec!!, 0.0)

        c.send(ExIntent.OpenNotes)
        val nt = c.state.notes.first()
        c.send(ExIntent.OpenNote(nt.episodeId, nt.at))
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(nt.episodeId, c.state.nowPlayingId)
        assertNull(c.state.trJumpSec)

        // 返回首页清干净
        c.send(ExIntent.Back)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertNull(c.state.trJumpSec)
    }

    @Test
    fun demo_stats_sections_day_pick_collapse_and_back() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenStats)
        assertEquals(ExView.Stats, c.state.view)
        val st = c.state.stats
        assertNotNull(st)
        assertEquals(7, st!!.weekBars.size)
        assertTrue(st.weekBars.last().today)
        assertEquals(12, st.yearMonths.size)
        assertTrue(st.yearMonths.last().current)
        assertEquals(-1, c.state.statsDay)
        assertTrue(c.state.statsDayDetail.isEmpty())

        // 点第 3 根柱（23 日）→ 选中并拉当天明细
        c.send(ExIntent.SelectStatDay(3, "2026-12-23"))
        assertEquals(3, c.state.statsDay)
        assertEquals("2026-12-23", c.state.statsDate)
        assertEquals(2, c.state.statsDayDetail.size)
        assertEquals(2_400_000L, c.state.statsDayDetail.first().totalMs)

        // 换选第 1 根 → 明细随之切换
        c.send(ExIntent.SelectStatDay(1, "2026-12-21"))
        assertEquals(1, c.state.statsDay)
        assertEquals("2026-12-21", c.state.statsDate)

        // 再点同一根 → 收起，明细清空
        c.send(ExIntent.SelectStatDay(1, "2026-12-21"))
        assertEquals(-1, c.state.statsDay)
        assertEquals("", c.state.statsDate)
        assertTrue(c.state.statsDayDetail.isEmpty())

        // 带着选中态返回首页 → 选中态清零，下次进来回默认
        c.send(ExIntent.SelectStatDay(2, "2026-12-22"))
        assertEquals(2, c.state.statsDay)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertEquals(-1, c.state.statsDay)
        assertTrue(c.state.statsDayDetail.isEmpty())
    }

    @Test
    fun demo_history_view_lists_log_entries_and_plays_catalog_episode() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenHistory)
        assertEquals(ExView.History, c.state.view)
        assertEquals(listOf("ep-0", "ep-1", "ep-gone"), c.state.history.map { it.id })
        assertTrue(c.state.history[0].episode != null)
        assertEquals("旧节目", c.state.history[2].showName)
        assertNull(c.state.history[2].episode) // 目录里已没有的集不可点

        // 历史里的在库单集走既有 PlayEpisode → 播放页
        c.send(ExIntent.PlayEpisode("ep-1", openPlayer = true))
        assertEquals(ExView.Player, c.state.view)
        assertEquals("ep-1", c.state.nowPlayingId)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_inbox_read_toggle_open_and_remove() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertEquals(4, c.state.inbox.size)
        assertEquals(2, c.state.inboxUnread)
        assertEquals(listOf(true, true, false, false), c.state.inbox.map { it.unread })

        c.send(ExIntent.OpenInbox)
        assertEquals(ExView.Inbox, c.state.view)

        // 标已读 / 标未读（ToggleInboxRead 双态切换），未读数同步
        c.send(ExIntent.ToggleInboxRead("ep-0"))
        assertFalse(c.state.inbox.first { it.episode.id == "ep-0" }.unread)
        assertEquals(1, c.state.inboxUnread)
        c.send(ExIntent.ToggleInboxRead("ep-0"))
        assertTrue(c.state.inbox.first { it.episode.id == "ep-0" }.unread)
        assertEquals(2, c.state.inboxUnread)

        // 移除一条：列表与未读数变化；移除不存在的 id 不动
        c.send(ExIntent.RemoveInboxItem("ep-1"))
        assertEquals(listOf("ep-0", "ep-2", "ep-3"), c.state.inbox.map { it.episode.id })
        assertEquals(1, c.state.inboxUnread)
        val snapshot = c.state
        c.send(ExIntent.RemoveInboxItem("no-such"))
        assertEquals(snapshot, c.state)

        // 点开未读条目：标已读并起播到播放页
        c.send(ExIntent.OpenInboxItem("ep-0"))
        assertEquals(ExView.Player, c.state.view)
        assertEquals("ep-0", c.state.nowPlayingId)
        assertTrue(c.state.isPlaying)
        assertFalse(c.state.inbox.first { it.episode.id == "ep-0" }.unread)
        assertEquals(0, c.state.inboxUnread)

        // 点开不存在的 id 不动
        c.send(ExIntent.ToggleInboxRead("no-such"))
        assertEquals(ExView.Player, c.state.view)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_radio_categories_favorites_and_playback() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenRadio)
        assertEquals(ExView.Radio, c.state.view)
        assertEquals(6, c.state.radioStations.size)
        assertTrue(c.state.radioStations.none { it.isLive })

        // 收藏分类只显示收藏台
        c.send(ExIntent.SetRadioCategory(ExRadioCat.Favorites.key))
        assertEquals(listOf("demo-news"), c.state.radioStations.map { it.id })
        c.send(ExIntent.SetRadioCategory(ExRadioCat.Music.key))
        assertEquals(6, c.state.radioStations.size)

        // 点台：起播并标记活动台
        c.send(ExIntent.PlayStation("demo-fip"))
        assertEquals("demo-fip", c.state.radioOnAir?.id)
        assertTrue(c.state.isPlaying)
        assertTrue(c.state.radioStations.first { it.id == "demo-fip" }.isLive)
        // 同台再点 → 暂停；在播卡片播放键 → 续播
        c.send(ExIntent.PlayStation("demo-fip"))
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.ToggleRadioPlay)
        assertTrue(c.state.isPlaying)

        // 收藏切换同时写回列表与在播卡片，切到收藏分类仍保留
        c.send(ExIntent.ToggleRadioFavorite("demo-fip"))
        assertTrue(c.state.radioOnAir?.isFavorite == true)
        assertTrue(c.state.radioStations.first { it.id == "demo-fip" }.isFavorite)
        c.send(ExIntent.SetRadioCategory(ExRadioCat.Favorites.key))
        assertEquals(setOf("demo-news", "demo-fip"), c.state.radioStations.map { it.id }.toSet())
        assertTrue(c.state.radioStations.first { it.id == "demo-fip" }.isLive)

        // 切到另一台：旧的 isLive 清掉
        c.send(ExIntent.SetRadioCategory(ExRadioCat.All.key))
        c.send(ExIntent.PlayStation("demo-bbc"))
        assertEquals("demo-bbc", c.state.radioOnAir?.id)
        assertTrue(c.state.radioStations.none { it.id == "demo-fip" && it.isLive })
        assertEquals(6, c.state.radioStations.size)

        c.send(ExIntent.RetryRadio)
        assertEquals("demo-bbc", c.state.radioOnAir?.id)
        // 起播新台会进电台直播播放页（playerReturn = 起播时所处的电台页）：第一次 Back 回电台页，再 Back 回首页
        assertEquals(ExView.Player, c.state.view)
        assertNotNull(c.state.radioPlayer)
        c.send(ExIntent.Back)
        assertEquals(ExView.Radio, c.state.view)
        // 回到电台页仍保留在播节目单摘要（供页头在播主卡展示），离开电台页才清掉
        val backSummary = c.state.radioPlayer
        assertNotNull(backSummary)
        assertEquals("demo-bbc", backSummary?.station?.id)
        assertTrue(backSummary?.scheduleCurrent.orEmpty().isNotBlank())
        assertTrue(
            backSummary?.scheduleLine.orEmpty().startsWith("还有 ") ||
                backSummary?.scheduleLine.orEmpty().startsWith("即将播出"),
        )
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertNull(c.state.radioPlayer)
    }

    @Test
    fun demo_radio_player_page_lyrics_sleep_and_more_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenRadio)
        c.send(ExIntent.PlayStation("demo-fip"))
        assertEquals(ExView.Player, c.state.view)
        val rp = c.state.radioPlayer
        assertNotNull(rp)
        requireNotNull(rp)
        // 在播歌曲 + 节目单摘要 + 多线路（演示台 2 条线路）
        assertEquals("demo-fip", rp.station.id)
        assertEquals("So What", rp.nowTitle)
        assertEquals("Miles Davis", rp.nowArtist)
        assertEquals("Miles Davis · Kind of Blue", rp.nowSecondary)
        assertEquals("SomaFM", rp.nowSource)
        assertEquals(2, rp.routeCount)
        assertTrue(rp.scheduleCurrent.isNotBlank())
        assertTrue(rp.scheduleLine.startsWith("还有 ") || rp.scheduleLine.startsWith("即将播出"))
        // 歌词懒加载：进入播放页即匹配到两版演示歌词（第 1 版为同步歌词）
        assertEquals("miles davis|so what", c.state.radioLyrics.key)
        assertTrue(c.state.radioLyrics.fetched)
        assertEquals(2, c.state.radioLyrics.versions.size)
        assertEquals(0, c.state.radioLyrics.index)
        assertTrue(c.state.radioLyrics.versions[0].synced)
        assertFalse(c.state.radioLyrics.versions[1].synced)
        assertEquals(4, c.state.radioLyrics.versions[0].lines.size)
        // 换一版：在 2 版之间循环
        c.send(ExIntent.NextRadioLyricVersion)
        assertEquals(1, c.state.radioLyrics.index)
        c.send(ExIntent.NextRadioLyricVersion)
        assertEquals(0, c.state.radioLyrics.index)

        // 睡眠浮层：选 30 分钟 → SetSleepKey + 收起
        c.send(ExIntent.OpenRadioSleep)
        assertEquals(ExSheet.RadioSleep, c.state.sheet)
        c.send(ExIntent.SetSleepKey("30"))
        assertEquals("30", c.state.sleepKey)
        c.send(ExIntent.CloseSheet)
        assertEquals(ExSheet.None, c.state.sheet)

        // 更多浮层：暂停 → 切换线路 → 重试 → 关闭
        c.send(ExIntent.OpenRadioMore)
        assertEquals(ExSheet.RadioMore, c.state.sheet)
        c.send(ExIntent.ToggleRadioPlay)
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.SwitchRadioRoute)
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.RetryRadioPlayback)
        c.send(ExIntent.CloseSheet)
        assertEquals(ExSheet.None, c.state.sheet)

        // 歌词浮层：打开搜歌词 → 输入关键字 → 提交（演示台不联网，用当前在播键生成演示两版并收起输入行）
        // 歌词页复用播客文字稿的整页（普通 + 专注），不再是独立底部浮层；返回回到电台播放页。
        c.send(ExIntent.OpenRadioLyrics)
        assertEquals(ExView.Transcript, c.state.view)
        assertTrue(c.state.trRadioLyrics)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExView.Player, c.state.trReturn)
        c.send(ExIntent.ToggleRadioLyricSearch)
        assertTrue(c.state.radioLyrics.searchOpen)
        c.send(ExIntent.SetRadioLyricQuery(" Autumn Leaves "))
        assertEquals(" Autumn Leaves ", c.state.radioLyrics.query)
        c.send(ExIntent.SubmitRadioLyricSearch)
        assertFalse(c.state.radioLyrics.searching)
        assertFalse(c.state.radioLyrics.miss)
        assertFalse(c.state.radioLyrics.searchOpen)
        assertTrue(c.state.radioLyrics.fetched)
        assertEquals("miles davis|so what", c.state.radioLyrics.key)
        assertEquals(2, c.state.radioLyrics.versions.size)
        assertEquals("演示歌词 · so what", c.state.radioLyrics.versions[0].title)
        assertEquals(0, c.state.radioLyrics.index)
        // 空关键字提交：不进入搜索、不动歌词版本
        c.send(ExIntent.ToggleRadioLyricSearch)
        c.send(ExIntent.SetRadioLyricQuery("   "))
        c.send(ExIntent.SubmitRadioLyricSearch)
        assertFalse(c.state.radioLyrics.searching)
        assertTrue(c.state.radioLyrics.searchOpen)
        assertEquals(2, c.state.radioLyrics.versions.size)

        // 退出歌词整页 → 回电台播放页；再收起播放页 → 回电台页；再打开播放页（OpenRadioPlayer）→ 再回电台页
        c.send(ExIntent.CloseTranscript)
        assertEquals(ExView.Player, c.state.view)
        assertFalse(c.state.trRadioLyrics)
        c.send(ExIntent.CloseRadioPlayer)
        assertEquals(ExView.Radio, c.state.view)
        // 电台页保留节目单摘要（在播主卡内嵌「正在播出 / 接下来」）
        val returnedSummary = c.state.radioPlayer
        assertNotNull(returnedSummary)
        assertEquals("demo-fip", returnedSummary?.station?.id)
        assertTrue(returnedSummary?.scheduleCurrent.orEmpty().isNotBlank())
        c.send(ExIntent.OpenRadioPlayer)
        assertEquals(ExView.Player, c.state.view)
        assertNotNull(c.state.radioPlayer)
        c.send(ExIntent.CloseRadioPlayer)
        assertEquals(ExView.Radio, c.state.view)
        // 从播放页打开电台库：直接落电台页并保留摘要
        c.send(ExIntent.OpenRadioPlayer)
        c.send(ExIntent.OpenRadioLibraryFromPlayer)
        assertEquals(ExView.Radio, c.state.view)
        val librarySummary = c.state.radioPlayer
        assertNotNull(librarySummary)
        assertEquals("demo-fip", librarySummary?.station?.id)
        assertTrue(librarySummary?.scheduleCurrent.orEmpty().isNotBlank())
        assertEquals(ExSheet.None, c.state.sheet)
    }

    @Test
    fun demo_transcript_search_long_press_and_time_bar_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        assertFalse(c.state.trSearchOpen)
        assertEquals(10, c.state.transcript.size)

        // 打开查找：自动退查词；输入关键词本地扫描（plates 命中两句英文：第 6 句 / 第 8 句）
        c.send(ExIntent.SetTrLookup(true))
        assertTrue(c.state.trLookup)
        c.send(ExIntent.OpenTrSearch)
        assertTrue(c.state.trSearchOpen)
        assertFalse(c.state.trLookup)
        c.send(ExIntent.SetTrSearchQuery("plates"))
        assertTrue(c.state.trSearchLive)
        assertEquals(2, c.state.trSearchHits.size)
        assertEquals(0, c.state.trSearchActive)
        assertEquals(5, c.state.trSearchCurrentHit?.lineIndex)
        assertEquals(SearchField.EN, c.state.trSearchCurrentHit?.field)
        assertEquals(1, c.state.trSearchRangesEn[7]?.size)
        assertTrue(c.state.trSearchRangesZh.isEmpty())
        c.send(ExIntent.TrSearchStep(1))
        assertEquals(1, c.state.trSearchActive)
        assertEquals(7, c.state.trSearchCurrentHit?.lineIndex)
        // 下一处循环回第一处；上一处循环回最后一处
        c.send(ExIntent.TrSearchStep(1))
        assertEquals(0, c.state.trSearchActive)
        c.send(ExIntent.TrSearchStep(-1))
        assertEquals(1, c.state.trSearchActive)

        // 中文关键词命中译文；无匹配 / 空白分别清空命中与取消查找生效
        c.send(ExIntent.SetTrSearchQuery("盘子"))
        assertEquals(1, c.state.trSearchHits.size)
        assertEquals(SearchField.ZH, c.state.trSearchCurrentHit?.field)
        assertEquals(7, c.state.trSearchCurrentHit?.lineIndex)
        assertEquals(0, c.state.trSearchActive)
        c.send(ExIntent.SetTrSearchQuery("zzzz"))
        assertTrue(c.state.trSearchHits.isEmpty())
        assertNull(c.state.trSearchCurrentHit)
        c.send(ExIntent.SetTrSearchQuery(""))
        assertFalse(c.state.trSearchLive)

        // 查找生效时开查词：自动收查找；开专注同理
        c.send(ExIntent.SetTrSearchQuery("plates"))
        c.send(ExIntent.SetTrLookup(true))
        assertTrue(c.state.trLookup)
        assertFalse(c.state.trSearchOpen)
        assertTrue(c.state.trSearchHits.isEmpty())
        c.send(ExIntent.SetTrLookup(false))
        c.send(ExIntent.OpenTrSearch)
        c.send(ExIntent.SetTrFocus(true))
        assertTrue(c.state.trFocus)
        assertFalse(c.state.trSearchOpen)
        c.send(ExIntent.SetTrFocus(false))

        // 长按句子：打开句子浮层并带出目标行（第 1 句，未加书签）
        c.send(ExIntent.TrLineLongPress(0))
        assertEquals(ExSheet.Line, c.state.sheet)
        val t = c.state.lineTarget!!
        assertEquals("ep-0", t.episodeId)
        assertEquals(0, t.index)
        assertEquals(c.state.transcript[0].en, t.en)
        assertEquals(c.state.transcript[0].zh, t.zh)
        assertEquals(c.state.transcript[0].startSec, t.startSec, 1e-6)
        assertFalse(t.bookmarked)
        c.send(ExIntent.CloseSheet)
        assertNull(c.state.lineTarget)
        assertEquals(ExSheet.None, c.state.sheet)
        // 越界索引不打开浮层
        c.send(ExIntent.TrLineLongPress(999))
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.lineTarget)

        // 时间条定位：限制在 0..总时长
        val dur = c.state.durationMs
        c.send(ExIntent.SeekReader(100_000L))
        assertEquals(100_000L, c.state.positionMs)
        c.send(ExIntent.SeekReader(-50L))
        assertEquals(0L, c.state.positionMs)
        c.send(ExIntent.SeekReader(dur + 999_999L))
        assertEquals(dur, c.state.positionMs)

        // 返回：查找开着时先收查找（保留页面），再按一次才退出字幕页
        c.send(ExIntent.OpenTranscript)
        c.send(ExIntent.OpenTrSearch)
        c.send(ExIntent.SetTrSearchQuery("plates"))
        assertTrue(c.state.trSearchLive)
        c.send(ExIntent.Back)
        assertEquals(ExView.Transcript, c.state.view)
        assertFalse(c.state.trSearchOpen)
        assertEquals("", c.state.trSearchQuery)
        assertEquals(0, c.state.trSearchActive)
        assertTrue(c.state.trSearchHits.isEmpty())
        // 字幕页是从首页（未经过播放页）进入的：返回回到进入前的页面（首页）
        assertTrue(!c.state.trSearchOpen)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_transcript_more_export_intensive_repeat_and_panels_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        assertNull(c.state.intensive)
        assertNull(c.state.repeat)
        assertNull(c.state.readerPanels)

        // 「更多」浮层：导出格式 / 复制全文 / 重新加载 都收起浮层
        c.send(ExIntent.OpenTrMore)
        assertEquals(ExSheet.ReaderMore, c.state.sheet)
        c.send(ExIntent.OpenTrExport)
        assertEquals(ExSheet.ReaderExport, c.state.sheet)
        c.send(ExIntent.ExportTranscript(true))
        assertEquals(ExSheet.None, c.state.sheet)
        c.send(ExIntent.ExportTranscript(false))
        assertEquals(ExSheet.None, c.state.sheet)
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.CopyTranscript)
        assertEquals(ExSheet.None, c.state.sheet)
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.ReloadTranscript)
        assertEquals(ExSheet.None, c.state.sheet)

        // 精听四步：开 → 第 1 步盲听 → 第 2 步看稿收盲听 → 第 4 步复述输入 → 存为笔记
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.ToggleIntensive)
        assertEquals(ExSheet.None, c.state.sheet)
        val on = c.state.intensive!!
        assertEquals(listOf(false, false, false, false), on.steps)
        assertFalse(on.blind)
        c.send(ExIntent.IntensiveStep(0))
        assertTrue(c.state.intensive!!.steps[0])
        assertTrue(c.state.intensive!!.blind)
        c.send(ExIntent.IntensiveStep(1))
        assertTrue(c.state.intensive!!.steps[1])
        assertFalse(c.state.intensive!!.blind)
        c.send(ExIntent.IntensiveStep(3))
        assertTrue(c.state.intensive!!.steps[3])
        val panelNotesBefore = c.state.intensive!!.episodeNotes
        c.send(ExIntent.SetIntensiveNote("盘子那一段是转折"))
        assertEquals("盘子那一段是转折", c.state.intensive!!.note)
        val notesBefore = c.state.notes.size
        c.send(ExIntent.SaveIntensiveNote)
        assertEquals(notesBefore + 1, c.state.notes.size)
        assertEquals("精听复述", c.state.notes.first().source)
        assertEquals("ep-0", c.state.notes.first().episodeId)
        assertEquals("盘子那一段是转折", c.state.notes.first().body)
        assertEquals("", c.state.intensive!!.note)
        assertEquals(panelNotesBefore + 1, c.state.intensive!!.episodeNotes)
        // 空白复述不存；重来清空步骤与盲听；收起移除面板
        c.send(ExIntent.SaveIntensiveNote)
        assertEquals(notesBefore + 1, c.state.notes.size)
        c.send(ExIntent.IntensiveStep(0))
        assertTrue(c.state.intensive!!.blind)
        c.send(ExIntent.ResetIntensive)
        assertEquals(listOf(false, false, false, false), c.state.intensive!!.steps)
        assertFalse(c.state.intensive!!.blind)
        c.send(ExIntent.CollapseIntensive)
        assertNull(c.state.intensive)
        // 从「更多」再开再收
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.ToggleIntensive)
        assertNotNull(c.state.intensive)
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.ToggleIntensive)
        assertNull(c.state.intensive)

        // 复读当前句：按当前播放位定位行 → 3 遍；再点即停；停止按钮清空
        val lineIdx = ExpressiveMapping.jumpLineIndex(c.state.transcript, c.state.positionMs / 1000.0)
        val line = c.state.transcript[lineIdx]
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.ToggleRepeat)
        assertEquals(ExSheet.None, c.state.sheet)
        val r = c.state.repeat!!
        assertEquals(line.startSec, r.startSec, 1e-6)
        assertEquals(line.endSec, r.endSec, 1e-6)
        assertEquals(3, r.left)
        c.send(ExIntent.ToggleRepeat)
        assertNull(c.state.repeat)
        c.send(ExIntent.ToggleRepeat)
        assertNotNull(c.state.repeat)
        c.send(ExIntent.StopRepeat)
        assertNull(c.state.repeat)

        // 摘录当前句：收起浮层（摘录本写入由正式桥接处理）
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.CaptureExcerpt)
        assertEquals(ExSheet.None, c.state.sheet)

        // 本集问答子浮层：打开即派生 readerPanels；输入问题刷新命中；Back 先收浮层再清 readerPanels
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.OpenTrAsk)
        assertEquals(ExSheet.ReaderAsk, c.state.sheet)
        assertNotNull(c.state.readerPanels?.ask)
        c.send(ExIntent.AskQueryChange("ep-0", "plates"))
        assertEquals("plates", c.state.readerPanels?.ask?.query)
        assertTrue(c.state.readerPanels?.ask?.hits?.isNotEmpty() == true)
        c.send(ExIntent.Back)
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.readerPanels)

        // 广告区间 / 离线转写子浮层同样由当前在播单集派生
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.OpenTrAd)
        assertEquals(ExSheet.ReaderAd, c.state.sheet)
        assertNotNull(c.state.readerPanels?.ad)
        c.send(ExIntent.Back)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.readerPanels)
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.OpenTrAsr)
        assertEquals(ExSheet.ReaderAsr, c.state.sheet)
        assertNotNull(c.state.readerPanels?.asr)
        c.send(ExIntent.Back)
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.readerPanels)

        // 打开摘录本：离开字幕页并收起浮层
        c.send(ExIntent.OpenTrMore)
        c.send(ExIntent.OpenNotesAt(ExNoteTab.Excerpts))
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExView.Notes, c.state.view)
        assertEquals(ExNoteTab.Excerpts, c.state.noteTab)
    }

    @Test
    fun demo_radio_station_detail_mine_and_add_station_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenRadio)
        // 详情浮层：打开已有台 → 节目单三档、位置 / 标签来自站点 meta，非自建台无移除入口
        c.send(ExIntent.OpenStation("demo-fip"))
        assertEquals(ExSheet.Station, c.state.sheet)
        assertEquals("demo-fip", c.state.radioDetailId)
        val detail = c.state.radioDetail!!
        assertEquals("demo-fip", detail.station.id)
        assertFalse(detail.isCustom)
        assertTrue(detail.place.isNotBlank())
        assertEquals(3, detail.schedule.programs.size)
        assertTrue(detail.schedule.currentTitle.isNotBlank())
        assertTrue(detail.schedule.currentRemaining.startsWith("还有 "))
        assertTrue(detail.schedule.programs.any { it.timing == 1 })

        // 详情里点收藏：列表 / 详情同步；重试节目单与打开主页在预览里是 no-op
        val wasFav = detail.station.isFavorite
        c.send(ExIntent.ToggleRadioFavorite("demo-fip"))
        assertEquals(!wasFav, c.state.radioDetail?.station?.isFavorite)
        assertEquals(!wasFav, c.state.radioStations.first { it.id == "demo-fip" }.isFavorite)
        c.send(ExIntent.RetryRadioSchedule)
        assertEquals(ExSheet.Station, c.state.sheet)
        c.send(ExIntent.OpenStationHomepage("https://example.com"))
        assertEquals(ExSheet.Station, c.state.sheet)
        c.send(ExIntent.CloseSheet)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.radioDetailId)

        // 「我的电台」起初为空；打开添加浮层 → 非法地址不提交（保留草稿）
        c.send(ExIntent.SetRadioCategory(ExRadioCat.Mine.key))
        assertTrue(c.state.radioStations.isEmpty())
        c.send(ExIntent.OpenAddStation)
        assertEquals(ExSheet.AddStation, c.state.sheet)
        c.send(ExIntent.SetStationAddName("我的电台"))
        c.send(ExIntent.SetStationAddUrl("ftp://bad"))
        c.send(ExIntent.SubmitAddStation)
        assertEquals(ExSheet.AddStation, c.state.sheet)
        assertEquals("ftp://bad", c.state.stationAddUrl)

        // 改成合法地址 → 提交成功：收起并清空草稿，「我的电台」列表出现自建台
        c.send(ExIntent.SetStationAddUrl("https://stream.example/live.m3u8"))
        c.send(ExIntent.SubmitAddStation)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals("", c.state.stationAddName)
        assertEquals("", c.state.stationAddUrl)
        assertEquals(1, c.state.radioStations.size)
        val customId = c.state.radioStations.first().id
        assertTrue(customId.startsWith("custom:"))

        // 打开自建台详情：可移除；起播后在播卡片挂上它；移除 → 浮层收起、列表清空、在播清掉
        c.send(ExIntent.OpenStation(customId))
        val customDetail = c.state.radioDetail!!
        assertTrue(customDetail.isCustom)
        assertEquals("我的电台", customDetail.station.name)
        assertEquals(3, customDetail.schedule.programs.size)
        c.send(ExIntent.CloseSheet)
        c.send(ExIntent.PlayStation(customId))
        assertEquals(customId, c.state.radioOnAir?.id)
        assertTrue(c.state.isPlaying)
        c.send(ExIntent.OpenStation(customId))
        assertTrue(c.state.radioDetail!!.isLive)
        assertTrue(c.state.radioDetail!!.isPlaying)
        c.send(ExIntent.RemoveCustomStation(customId))
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.radioDetailId)
        assertTrue(c.state.radioStations.isEmpty())
        assertNull(c.state.radioOnAir)
        assertFalse(c.state.isPlaying)
    }

    @Test
    fun demo_favorites_list_unfavorite_and_open_episode() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenFavorites)
        assertEquals(ExView.Favorites, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        // 目录顺序：ep-2 未收藏，其余五集都在
        assertEquals(listOf("ep-0", "ep-1", "ep-3", "ep-4", "ep-5"), c.state.favorites.map { it.id })
        assertTrue(c.state.favorites.all { it.isFavorite })
        assertEquals("The Aspiring Psychologist", c.state.favorites.first().show.name)

        // 取消收藏：行消失，原单集标记同步清掉；未知 id 不动
        c.send(ExIntent.Unfavorite("ep-1"))
        assertEquals(listOf("ep-0", "ep-3", "ep-4", "ep-5"), c.state.favorites.map { it.id })
        assertEquals(false, c.state.episodes.first { it.id == "ep-1" }.isFavorite)
        c.send(ExIntent.Unfavorite("missing"))
        assertEquals(4, c.state.favorites.size)

        // 点行：起播并进入播放页
        c.send(ExIntent.PlayEpisode("ep-3", openPlayer = true))
        assertEquals(ExView.Player, c.state.view)
        assertEquals("ep-3", c.state.nowPlayingId)
        assertTrue(c.state.liked)
        // 播放页取消喜欢：收藏列表同步移出（不靠再次进入页面重算）
        c.send(ExIntent.ToggleLiked)
        assertFalse(c.state.liked)
        assertEquals(listOf("ep-0", "ep-4", "ep-5"), c.state.favorites.map { it.id })

        // 再喜欢回来：重新进入收藏页按单集实时标记重算，回到四集
        c.send(ExIntent.ToggleLiked)
        c.send(ExIntent.OpenFavorites)
        assertEquals(listOf("ep-0", "ep-3", "ep-4", "ep-5"), c.state.favorites.map { it.id })

        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_downloads_list_progress_toggles_remove_clear_and_open() {
        val c = ExpressiveDemoController(systemDark = { true })
        val eps = c.state.episodes
        fun demoBytes(e: ExEpisode) = (e.durationMs / 1000L) * 16_000L
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenDownloads)
        assertEquals(ExView.Downloads, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        // 已下载 ep-0 / ep-3 / ep-4 + 下载中 ep-2，按 id 排序
        assertEquals(listOf("ep-0", "ep-2", "ep-3", "ep-4"), c.state.downloads.map { it.id })
        assertEquals(3, c.state.downloadCount)
        assertEquals(demoBytes(eps[0]) + demoBytes(eps[3]) + demoBytes(eps[4]), c.state.downloadTotalBytes)
        assertTrue(c.state.downloadCurrentEnabled)
        val doneRow = c.state.downloads[0]
        assertTrue(doneRow.done)
        assertFalse(doneRow.downloading)
        assertEquals("${ExFormat.bytes(demoBytes(eps[0]))} · ${eps[0].show.name}", doneRow.sub)
        val progRow = c.state.downloads[1]
        assertTrue(progRow.downloading)
        assertFalse(progRow.done)
        assertEquals(0.35f, progRow.fraction, 1e-6f)
        assertEquals("下载中 35% · ${eps[2].show.name}", progRow.sub)

        // 两个下载选项
        c.send(ExIntent.SetDownloadTranscript(true))
        assertTrue(c.state.downloadTranscript)
        c.send(ExIntent.SetWifiOnlyDownload(true))
        assertTrue(c.state.wifiOnlyDownload)
        c.send(ExIntent.SetDownloadTranscript(false))
        assertFalse(c.state.downloadTranscript)

        // 下载中的行不能打开；已完成的行进入播放页
        c.send(ExIntent.OpenDownload("ep-2"))
        assertEquals(ExView.Downloads, c.state.view)
        c.send(ExIntent.OpenDownload("ep-3"))
        assertEquals(ExView.Player, c.state.view)
        assertEquals("ep-3", c.state.nowPlayingId)

        // 下载当前单集：换成未下载也未在下载的 ep-5 后新增一条下载中（0%）
        c.send(ExIntent.PlayEpisode("ep-5", openPlayer = true))
        c.send(ExIntent.OpenDownloads)
        c.send(ExIntent.DownloadCurrent)
        assertEquals(listOf("ep-0", "ep-2", "ep-3", "ep-4", "ep-5"), c.state.downloads.map { it.id })
        assertEquals("下载中 0% · ${eps[5].show.name}", c.state.downloads.last().sub)
        assertEquals(3, c.state.downloadCount)
        // 已在下载 / 已下载的当前集再点一次不重复加行
        c.send(ExIntent.DownloadCurrent)
        assertEquals(5, c.state.downloads.size)

        // 取消下载中的行：直接消失（不留「未完成」）；未知 id 不动
        c.send(ExIntent.RemoveDownload("ep-2"))
        assertEquals(listOf("ep-0", "ep-3", "ep-4", "ep-5"), c.state.downloads.map { it.id })
        c.send(ExIntent.RemoveDownload("missing"))
        assertEquals(4, c.state.downloads.size)

        // 删除已下载的行：行消失、集标记清掉、集数减一
        c.send(ExIntent.RemoveDownload("ep-0"))
        assertEquals(listOf("ep-3", "ep-4", "ep-5"), c.state.downloads.map { it.id })
        assertEquals(2, c.state.downloadCount)
        assertFalse(c.state.episodes.first { it.id == "ep-0" }.isDownloaded)

        // 全部删除：列表清空、占用归零、所有单集标记清掉
        c.send(ExIntent.ClearDownloads)
        assertTrue(c.state.downloads.isEmpty())
        assertEquals(0, c.state.downloadCount)
        assertEquals(0L, c.state.downloadTotalBytes)
        assertTrue(c.state.episodes.none { it.isDownloaded })

        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }

    @Test
    fun demo_discover_chart_sheet_and_show_detail() {
        val c = ExpressiveDemoController(systemDark = { true })
        val eps = c.state.episodes
        val shows = eps.map { it.show }.distinctBy { it.id }
        fun count(id: String) = eps.count { it.show.id == id }
        val firstShowId = eps.first().show.id

        // 全部功能 → 发现
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenDiscover)
        assertEquals(ExView.Discover, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        val d = c.state.discover
        // 排行榜：按单集数降序、名次从 1 起；默认只有第一个节目已订阅
        assertEquals(shows.sortedByDescending { count(it.id) }.take(8).map { it.id }, d.ranked.map { it.id })
        assertEquals((1..d.ranked.size).toList(), d.ranked.map { it.rank })
        assertEquals(listOf(firstShowId), d.ranked.filter { it.subscribed }.map { it.id })
        // 精选合集：分类节目数前 2，各带前 3 个节目
        val catGroups = shows.groupBy { it.cat }.entries.sortedByDescending { it.value.size }.take(2)
        assertEquals(catGroups.map { it.key }, d.collections.map { it.category })
        assertEquals(catGroups[0].value.size, d.collections[0].count)
        assertEquals(catGroups[0].value.take(3).map { it.id }, d.collections[0].shows.map { it.id })
        // 本站目录：完整目录顺序（排除外部源）
        assertEquals(shows.filter { it.cat != "外部源" }.ifEmpty { shows }.map { it.id }, d.catalog.map { it.id })

        // 分类芯片：只收窄本站目录；再点同一枚取消
        val cat = eps.first().show.cat
        c.send(ExIntent.SetDiscoverChip(cat))
        assertEquals(cat, c.state.discoverChip)
        assertEquals(shows.filter { it.cat != "外部源" }.ifEmpty { shows }.filter { it.cat == cat }.ifEmpty { shows.filter { it.cat != "外部源" }.ifEmpty { shows } }.map { it.id }, c.state.discover.catalog.map { it.id })
        c.send(ExIntent.SetDiscoverChip(null))
        assertEquals(shows.filter { it.cat != "外部源" }.ifEmpty { shows }.map { it.id }, c.state.discover.catalog.map { it.id })

        // 榜单浮层：打开即补齐默认地区/分类与三行示例
        c.send(ExIntent.OpenChart)
        assertTrue(c.state.chartOpen)
        assertEquals("中国大陆", c.state.chartRegion)
        assertEquals("总榜", c.state.chartTab)
        assertEquals(3, c.state.chartEntries.size)
        assertEquals("中国大陆 · 总榜 第 1 名", c.state.chartEntries[0].name)
        assertEquals(listOf(true, false, false), c.state.chartEntries.map { it.subscribed })
        assertEquals(listOf(false, true, false), c.state.chartEntries.map { it.busy })
        // 订阅第二行：查询中 → 已订阅
        c.send(ExIntent.SubscribeChart(c.state.chartEntries[1].appleId))
        assertTrue(c.state.chartEntries[1].subscribed)
        assertFalse(c.state.chartEntries[1].busy)
        // 切地区 / 切分类会重新生成榜单行；同值再点不动
        c.send(ExIntent.SelectChartRegion("日本"))
        assertEquals("日本", c.state.chartRegion)
        assertEquals("日本 · 总榜 第 1 名", c.state.chartEntries[0].name)
        c.send(ExIntent.SelectChartTab("科技"))
        assertEquals("科技", c.state.chartTab)
        assertEquals("日本 · 科技 第 1 名", c.state.chartEntries[0].name)
        c.send(ExIntent.SelectChartRegion("日本"))
        c.send(ExIntent.RefreshChart)
        assertEquals("日本 · 科技 第 1 名", c.state.chartEntries[0].name)

        // 返回：先收榜单浮层，仍在发现页
        c.send(ExIntent.Back)
        assertFalse(c.state.chartOpen)
        assertEquals(ExView.Discover, c.state.view)

        // 点排行榜第一张卡 → 节目详情
        val target = d.ranked[0].id
        c.send(ExIntent.OpenShow(target))
        assertEquals(ExView.ShowDetail, c.state.view)
        assertEquals(target, c.state.showId)
        assertEquals(ExView.Discover, c.state.showReturn)
        assertEquals(ExShowTab.New, c.state.showTab)
        val det = c.state.showDetail!!
        assertEquals(target, det.id)
        assertEquals(shows.first { it.id == target }.name, det.show.name)
        assertEquals(target == firstShowId, det.subscribed) // 只有第一个节目默认已订阅
        assertTrue(det.meta.contains(" · "))
        val allOfShow = eps.filter { it.show.id == target }
        assertEquals(allOfShow.map { it.id }, det.episodes.map { it.id })
        assertEquals(allOfShow.first().id, det.latestId)
        assertTrue(det.episodes.all { it.meta.contains(" · ") })
        // ep-1 在预览进度里是听完的；ep-4 是进行中
        val ep1 = det.episodes.firstOrNull { it.id == "ep-1" }
        if (ep1 != null) assertTrue(ep1.finished)
        val ep4 = det.episodes.firstOrNull { it.id == "ep-4" }
        if (ep4 != null) {
            assertTrue(ep4.partial)
            assertEquals(0.42f, ep4.fraction, 1e-6f)
        }

        // 四枚筛选芯片
        c.send(ExIntent.SetShowTab(ExShowTab.Old))
        assertEquals(allOfShow.map { it.id }.reversed(), c.state.showDetail!!.episodes.map { it.id })
        c.send(ExIntent.SetShowTab(ExShowTab.Unheard))
        assertEquals(allOfShow.filterNot { it.id == "ep-1" }.map { it.id }, c.state.showDetail!!.episodes.map { it.id })
        c.send(ExIntent.SetShowTab(ExShowTab.Offline))
        assertEquals(allOfShow.filter { it.isDownloaded }.map { it.id }, c.state.showDetail!!.episodes.map { it.id })
        c.send(ExIntent.SetShowTab(ExShowTab.New))

        // 详情页订阅切换（切过去再切回来）
        val beforeSub = det.subscribed
        c.send(ExIntent.ToggleSubscribe(target))
        assertEquals(!beforeSub, c.state.showDetail!!.subscribed)
        c.send(ExIntent.ToggleSubscribe(target))
        assertEquals(beforeSub, c.state.showDetail!!.subscribed)

        // 返回：回到进来之前的发现页，详情持有清空
        c.send(ExIntent.Back)
        assertEquals(ExView.Discover, c.state.view)
        assertNull(c.state.showId)
        assertNull(c.state.showDetail)

        // 从首页进另一个节目 → 返回首页
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        val other = shows.first { it.id != target }
        c.send(ExIntent.OpenShow(other.id))
        assertEquals(ExView.Home, c.state.showReturn)
        assertEquals(other.id, c.state.showDetail!!.id)
        assertEquals(other.id == firstShowId, c.state.showDetail!!.subscribed)

        // 最新一集：起播目录里第一集并进入播放页
        val latestOfOther = eps.first { it.show.id == other.id }.id
        c.send(ExIntent.PlayShowLatest(other.id))
        assertEquals(ExView.Player, c.state.view)
        assertEquals(latestOfOther, c.state.nowPlayingId)
    }

    @Test
    fun demo_all_shows_page_lists_catalog_with_unread_and_returns_to_discover() {
        val c = ExpressiveDemoController(systemDark = { true })
        val eps = c.state.episodes
        val shows = eps.map { it.show }.distinctBy { it.id }
        val firstShowId = eps.first().show.id
        // 非全部节目页不持有列表
        assertTrue(c.state.allShows.isEmpty())

        // 发现 → 全部节目：整份目录按目录顺序，每行「主播 · 频率 · 分类」，未读数与收件箱未读同口径
        c.send(ExIntent.OpenDiscover)
        c.send(ExIntent.OpenAllShows)
        assertEquals(ExView.AllShows, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        val rows = c.state.allShows
        assertEquals(shows.map { it.id }, rows.map { it.id })
        assertEquals(shows.size, rows.size)
        val unreadByShow = c.state.inbox.filter { it.unread }.groupingBy { it.episode.show.id }.eachCount()
        rows.forEach { row -> assertEquals(unreadByShow[row.id] ?: 0, row.unread) }
        assertTrue(rows.any { it.unread > 0 }) // 预览收件箱前两条未读，至少一个节目带角标
        assertTrue(rows.filter { it.unread == 0 }.isNotEmpty()) // 同时有干净的 0 未读行
        rows.forEach { row ->
            val show = shows.first { it.id == row.id }
            assertEquals(show.name, row.name)
            assertEquals(listOf(show.host, show.freq, show.cat).filter { it.isNotBlank() }.joinToString(" · "), row.meta)
        }
        // 订阅态与预览订阅一致（只有第一个节目默认已订阅）
        assertEquals(listOf(firstShowId), rows.filter { it.subscribed }.map { it.id })

        // 点行 → 节目详情（来路记全部节目）；返回 → 回全部节目页，列表仍在
        val second = rows[1]
        c.send(ExIntent.OpenShow(second.id))
        assertEquals(ExView.ShowDetail, c.state.view)
        assertEquals(ExView.AllShows, c.state.showReturn)
        assertEquals(second.id, c.state.showDetail!!.id)
        c.send(ExIntent.Back)
        assertEquals(ExView.AllShows, c.state.view)
        assertNull(c.state.showId)
        assertNull(c.state.showDetail)
        assertEquals(shows.map { it.id }, c.state.allShows.map { it.id })

        // 订阅态变化（全部节目页里订阅 / 取消）：行上的 subscribed 同步刷新
        val other = rows.first { !it.subscribed }
        c.send(ExIntent.ToggleSubscribe(other.id))
        assertTrue(c.state.allShows.first { it.id == other.id }.subscribed)
        c.send(ExIntent.ToggleSubscribe(other.id))
        assertFalse(c.state.allShows.first { it.id == other.id }.subscribed)

        // 返回 → 回发现页，列表持有清空
        c.send(ExIntent.Back)
        assertEquals(ExView.Discover, c.state.view)
        assertTrue(c.state.allShows.isEmpty())

        // 全部功能的「全部节目」也能直达
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenAllShows)
        assertEquals(ExView.AllShows, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(shows.size, c.state.allShows.size)
    }

    @Test
    fun demo_library_page_lists_subscribed_shows_filters_searches_and_adds_feed() {
        val c = ExpressiveDemoController(systemDark = { true })
        val eps = c.state.episodes
        val shows = eps.map { it.show }.distinctBy { it.id }
        val first = shows.first()
        val unreadByShow = c.state.inbox.filter { it.unread }.groupingBy { it.episode.show.id }.eachCount()
        // 非我的播客页不持有列表
        assertTrue(c.state.library.isEmpty())

        // 进入我的播客：只列已订阅（预览默认只订阅第一个节目），芯片回「全部」、搜索词空
        c.send(ExIntent.OpenLibrary)
        assertEquals(ExView.Library, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExLibChip.All, c.state.libraryChip)
        assertEquals("", c.state.libraryQuery)
        assertEquals(listOf(first.id), c.state.library.map { it.id })
        val row = c.state.library.single()
        val firstEps = eps.count { it.show.id == first.id }
        assertEquals(listOf("$firstEps 集", first.freq).filter { it.isNotBlank() }.joinToString(" · "), row.meta)
        assertEquals(unreadByShow[first.id] ?: 0, row.unread)
        assertTrue(row.subscribed)

        // 订阅一个没有未读的节目：我的播客马上多一行（订阅节目库口径）
        val second = shows.first { it.id != first.id && (unreadByShow[it.id] ?: 0) == 0 }
        c.send(ExIntent.ToggleSubscribe(second.id))
        assertEquals(setOf(first.id, second.id), c.state.library.map { it.id }.toSet())

        // 有未读：只留收件箱里有未读的节目（第二个节目零未读 → 被筛掉）
        assertTrue((unreadByShow[first.id] ?: 0) > 0)
        c.send(ExIntent.SetLibraryChip(ExLibChip.Unread))
        assertEquals(ExLibChip.Unread, c.state.libraryChip)
        assertEquals(listOf(first.id), c.state.library.map { it.id })
        // 按分类：两档都还在（按分类 + 名称排）
        c.send(ExIntent.SetLibraryChip(ExLibChip.Cat))
        assertEquals(setOf(first.id, second.id), c.state.library.map { it.id }.toSet())

        // 搜索：按主播命中第二个节目；乱串 → 空；清空恢复
        c.send(ExIntent.SetLibraryChip(ExLibChip.All))
        c.send(ExIntent.SetLibraryQuery(second.host))
        assertEquals(listOf(second.id), c.state.library.map { it.id })
        c.send(ExIntent.SetLibraryQuery("没有这个节目 zzz"))
        assertTrue(c.state.library.isEmpty())
        c.send(ExIntent.SetLibraryQuery(""))
        assertEquals(setOf(first.id, second.id), c.state.library.map { it.id }.toSet())

        // 网格 / 列表切换
        assertFalse(c.state.libraryGrid)
        c.send(ExIntent.ToggleLibraryView)
        assertTrue(c.state.libraryGrid)
        c.send(ExIntent.ToggleLibraryView)
        assertFalse(c.state.libraryGrid)

        // 点行进节目详情（来路记我的播客）→ 在详情里取消订阅第二个 → 返回时列表已把它移除
        c.send(ExIntent.OpenShow(second.id))
        assertEquals(ExView.ShowDetail, c.state.view)
        assertEquals(ExView.Library, c.state.showReturn)
        c.send(ExIntent.ToggleSubscribe(second.id))
        c.send(ExIntent.Back)
        assertEquals(ExView.Library, c.state.view)
        assertEquals(listOf(first.id), c.state.library.map { it.id })

        // 添加订阅浮层：推荐订阅有预览目录里的 daily，输入变化保留状态
        c.send(ExIntent.OpenAddFeed)
        assertEquals(ExSheet.AddFeed, c.state.sheet)
        assertEquals("", c.state.feedInput)
        assertTrue(c.state.feedRecommended.any { it.id == "daily" })
        c.send(ExIntent.SetFeedInput("不是地址"))
        c.send(ExIntent.AddFeed("不是地址"))
        assertEquals(ExSheet.AddFeed, c.state.sheet) // 失败保留浮层与输入
        assertEquals("不是地址", c.state.feedInput)
        c.send(ExIntent.SetFeedInput("https://example.com/feed.xml"))
        c.send(ExIntent.AddFeed("https://example.com/feed.xml"))
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals("", c.state.feedInput)
        assertTrue(c.state.feedRecommended.isEmpty())

        // OPML 导入：收起浮层并清空输入
        c.send(ExIntent.OpenAddFeed)
        c.send(ExIntent.SetFeedInput("https://example.com/opml"))
        c.send(ExIntent.ImportOpml)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals("", c.state.feedInput)

        // 关闭浮层同样清空输入
        c.send(ExIntent.OpenAddFeed)
        c.send(ExIntent.SetFeedInput("草稿"))
        c.send(ExIntent.CloseSheet)
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals("", c.state.feedInput)

        // 返回：回首页并清空持有；再进来从「全部」重新开始
        c.send(ExIntent.SetLibraryChip(ExLibChip.Unread))
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertTrue(c.state.library.isEmpty())
        assertEquals(ExLibChip.All, c.state.libraryChip)
        assertEquals("", c.state.libraryQuery)
        c.send(ExIntent.OpenLibrary)
        assertEquals(ExView.Library, c.state.view)
        assertEquals(listOf(first.id), c.state.library.map { it.id })
    }

    @Test
    fun demo_settings_play_modules_and_refresh_toggles_round_trip() {
        // 初值与正式产品（VM 默认）对齐
        val first = ExpressiveDemoController(systemDark = { true })
        assertTrue(first.state.autoNext)
        assertFalse(first.state.gapless)
        assertFalse(first.state.skipIntro)
        assertEquals(1f, first.state.speed)
        assertEquals("off", first.state.sleepKey)
        assertNull(first.state.sleepLabel)
        assertEquals(15, first.state.seekBackSec)
        assertEquals(30, first.state.seekForwardSec)
        assertTrue(first.state.moduleTranscript)
        assertTrue(first.state.moduleNotes)
        assertTrue(first.state.moduleStats)
        assertTrue(first.state.moduleDiscover)
        assertTrue(first.state.moduleVideo)
        assertTrue(first.state.moduleLocal)
        assertEquals(0, first.state.refreshHours)
        assertTrue(first.state.autoInbox)
        assertFalse(first.state.inboxSubsOnly)
        assertFalse(first.state.autoDownloadLatest)

        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenSettings)
        assertEquals(ExView.Settings, c.state.view)

        // 播放偏好
        c.send(ExIntent.SetAutoNext(false))
        assertFalse(c.state.autoNext)
        c.send(ExIntent.SetGapless(true))
        assertTrue(c.state.gapless)
        c.send(ExIntent.SetSkipIntro(true))
        assertTrue(c.state.skipIntro)
        c.send(ExIntent.SetSpeed(1.5f))
        assertEquals(1.5f, c.state.speed)
        c.send(ExIntent.SetSleepKey("30"))
        assertEquals("30", c.state.sleepKey)
        assertEquals("30 分钟", c.state.sleepLabel)
        c.send(ExIntent.SetSleepKey("off"))
        assertNull(c.state.sleepLabel)
        c.send(ExIntent.SetSeekBack(30))
        assertEquals(30, c.state.seekBackSec)
        c.send(ExIntent.SetSeekForward(45))
        assertEquals(45, c.state.seekForwardSec)

        // 模块开关
        c.send(ExIntent.SetModuleTranscript(false))
        assertFalse(c.state.moduleTranscript)
        c.send(ExIntent.SetModuleNotes(false))
        assertFalse(c.state.moduleNotes)
        c.send(ExIntent.SetModuleStats(false))
        assertFalse(c.state.moduleStats)
        c.send(ExIntent.SetModuleDiscover(false))
        assertFalse(c.state.moduleDiscover)
        c.send(ExIntent.SetModuleVideo(false))
        assertFalse(c.state.moduleVideo)
        c.send(ExIntent.SetModuleLocal(false))
        assertFalse(c.state.moduleLocal)
        // 关闭后直达意图被拦下：仍停在设置页，不切去已关闭的模块
        c.send(ExIntent.OpenDiscover)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.OpenChart)
        assertEquals(ExView.Settings, c.state.view)
        assertFalse(c.state.chartOpen)
        c.send(ExIntent.OpenLocalFiles)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.OpenVideo(null))
        assertEquals(ExView.Settings, c.state.view)
        // 文字稿 / 笔记模块关闭后，直达意图与分段切换也被拦下，状态不变
        val noTranscriptOrNotes = c.state
        listOf(
            ExIntent.OpenTranscript,
            ExIntent.OpenNotes,
            ExIntent.OpenNotesAt(ExNoteTab.Notes),
            ExIntent.ReadEpisode("ep-0"),
            ExIntent.SetTrTab(ExTrTab.Notes),
            ExIntent.CaptureExcerpt,
        ).forEach { intent ->
            c.send(intent)
            assertEquals("关闭模块后意图不应改变状态：$intent", noTranscriptOrNotes, c.state)
        }
        // 学习卡片停用后，插件入口被拦下（卡片页本身保留停用态兜底）
        c.send(ExIntent.SetPluginCards(false))
        assertFalse(c.state.cardsEnabled)
        val noCards = c.state
        c.send(ExIntent.OpenPluginCards)
        assertEquals(noCards, c.state)

        // 自动刷新与收件箱
        c.send(ExIntent.SetRefreshHours(12))
        assertEquals(12, c.state.refreshHours)
        c.send(ExIntent.SetAutoInbox(false))
        assertFalse(c.state.autoInbox)
        c.send(ExIntent.SetInboxSubsOnly(true))
        assertTrue(c.state.inboxSubsOnly)
        c.send(ExIntent.SetAutoDownloadLatest(true))
        assertTrue(c.state.autoDownloadLatest)
        // 立即刷新在预览里是空动作：不改状态
        val before = c.state
        c.send(ExIntent.RefreshFeedsNow)
        assertEquals(before, c.state)

        // 选项表与经典设置面板同源
        assertEquals(listOf(0, 6, 12, 24), ExpressiveMapping.REFRESH_HOURS_OPTIONS.map { it.first })
        assertEquals(listOf("off", "15", "30", "60", "end"), ExpressiveMapping.SLEEP_OPTIONS.map { it.first })
        assertEquals(listOf(15, 30), ExpressiveMapping.SEEK_BACK_OPTIONS)
        assertEquals(listOf(30, 45), ExpressiveMapping.SEEK_FORWARD_OPTIONS)
    }

    @Test
    fun demo_settings_ai_key_model_and_connection_test_round_trip() {
        // 初值与正式产品（VM 默认）对齐
        val first = ExpressiveDemoController(systemDark = { true })
        assertFalse(first.state.aiConfigured)
        assertTrue(first.state.aiKeyInput.isEmpty())
        assertEquals("gemini-2.5-flash", first.state.aiModel)
        assertFalse(first.state.aiKeySaving)
        assertFalse(first.state.aiTesting)
        assertNull(first.state.aiTestMessage)

        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenSettings)

        // 未配置就点测试：只回与正式产品同口径的提示，不改已配置状态
        c.send(ExIntent.TestAiConnection)
        assertEquals("先保存 Gemini API Key", c.state.aiTestMessage)
        assertFalse(c.state.aiConfigured)

        // 非法 Key（太短 / 含空格）：保存被拒，草稿保留、仍为未配置
        c.send(ExIntent.SetAiKeyInput("short key"))
        assertEquals("short key", c.state.aiKeyInput)
        c.send(ExIntent.SaveAiKey)
        assertFalse(c.state.aiConfigured)
        assertEquals("short key", c.state.aiKeyInput)

        // 合法 Key：复用正式产品同一套 AiKeyRules 校验与掩码（只露末四位），草稿清空、旧测试结果清掉
        c.send(ExIntent.SetAiKeyInput("  AIzaSyDemoKey1234abcd  "))
        c.send(ExIntent.SaveAiKey)
        assertTrue(c.state.aiConfigured)
        assertEquals(AiKeyRules.mask("AIzaSyDemoKey1234abcd"), c.state.aiKeyMask)
        assertEquals("已配置 · …abcd", c.state.aiKeyMask)
        assertTrue(c.state.aiKeyInput.isEmpty())
        assertNull(c.state.aiTestMessage)

        // 切模型清测试结果；已配置时测试回执带当前模型名
        c.send(ExIntent.SetAiModel("gemini-2.5-pro"))
        assertEquals("gemini-2.5-pro", c.state.aiModel)
        assertNull(c.state.aiTestMessage)
        c.send(ExIntent.TestAiConnection)
        assertEquals("连接成功 · gemini-2.5-pro", c.state.aiTestMessage)
        assertFalse(c.state.aiTesting)

        // 清除：回未配置，输入 / 掩码 / 结果清空，模型选择保留
        c.send(ExIntent.ClearAiKey)
        assertFalse(c.state.aiConfigured)
        assertEquals(AiKeyRules.mask(null), c.state.aiKeyMask)
        assertTrue(c.state.aiKeyInput.isEmpty())
        assertNull(c.state.aiTestMessage)
        assertEquals("gemini-2.5-pro", c.state.aiModel)

        // 模型清单与经典 GeminiProtocol.MODELS 同源
        assertEquals(GeminiProtocol.MODELS, ExpressiveMapping.AI_MODELS)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"), ExpressiveMapping.AI_MODELS)
    }

    @Test
    fun demo_settings_cache_usage_shows_sample_bytes_and_clears() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertEquals(12, c.state.transcriptCacheFiles)
        assertEquals(3_481_600L, c.state.transcriptCacheBytes)
        assertEquals(48, c.state.coverCacheFiles)
        assertEquals(9_437_184L, c.state.coverCacheBytes)
        c.send(ExIntent.OpenSettings)
        c.send(ExIntent.ClearAllCaches)
        assertEquals(0, c.state.transcriptCacheFiles)
        assertEquals(0L, c.state.transcriptCacheBytes)
        assertEquals(0, c.state.coverCacheFiles)
        assertEquals(0L, c.state.coverCacheBytes)
        // 清空缓存不波及在线模型与其他设置
        assertEquals("gemini-2.5-flash", c.state.aiModel)
        assertTrue(c.state.autoNext)
    }

    @Test
    fun format_cache_size_matches_classic_cache_panel_units() {
        assertEquals("0 B", formatCacheSize(0L))
        assertEquals("0 B", formatCacheSize(-5L))
        assertEquals("512 B", formatCacheSize(512L))
        assertEquals("2.0 KB", formatCacheSize(2048L))
        assertEquals("3.3 MB", formatCacheSize(3_481_600L))
        assertEquals("9.0 MB", formatCacheSize(9_437_184L))
        assertEquals("1.50 GB", formatCacheSize(1024L * 1024L * 1024L * 3 / 2))
    }

    @Test
    fun demo_settings_float_module_and_ad_skip_shared_with_episode_panel() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 初值与正式产品一致：悬浮字幕关、自动跳过关、跳过级别 ads_promo
        assertFalse(c.state.moduleFloat)
        assertFalse(c.state.skipAds)
        assertEquals(SkipLevel.AdsPromo.key, c.state.skipLevelKey)

        c.send(ExIntent.OpenSettings)
        c.send(ExIntent.SetModuleFloat(true))
        assertTrue(c.state.moduleFloat)
        c.send(ExIntent.SetModuleFloat(false))
        assertFalse(c.state.moduleFloat)

        // 设置页改广告跳过 → 单集正文广告面板读同一份 skipAds / skipLevelKey
        c.send(ExIntent.SetSkipAds(true))
        assertTrue(c.state.skipAds)
        c.send(ExIntent.SetSkipLevel(SkipLevel.All))
        assertEquals(SkipLevel.All.key, c.state.skipLevelKey)
        val ep0 = c.state.episodes.first()
        c.send(ExIntent.OpenEpisodeDetail(ep0.id))
        assertEquals(ExView.EpisodeDetail, c.state.view)
        val ad = c.state.episodePanels!!.ad!!
        assertTrue(ad.autoSkip)
        assertEquals("广告 + 推广 + 寒暄", ad.levelLabel)

        // 单集面板里切级别 / 关自动跳过 → 设置页读到同一份状态（双向同源）
        c.send(ExIntent.CycleAdSkipLevel)
        assertEquals(SkipLevel.Ads.key, c.state.skipLevelKey)
        assertEquals("仅广告", c.state.episodePanels!!.ad!!.levelLabel)
        c.send(ExIntent.ToggleAdAutoSkip)
        assertFalse(c.state.skipAds)
        assertFalse(c.state.episodePanels!!.ad!!.autoSkip)

        // 跳过级别表与经典 SkipLevel 一致
        assertEquals(listOf("仅广告", "广告 + 推广", "广告 + 推广 + 寒暄"), SkipLevel.entries.map { it.label })
    }

    @Test
    fun demo_settings_data_export_counts_and_wipe_confirm_flow() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertTrue(c.state.exportProgressCount > 0)
        assertEquals(14, c.state.exportListenDays)
        assertEquals(ExpressiveDemoData.notes().size, c.state.exportNotesCount)
        assertEquals(ExpressiveDemoData.bookmarks().size, c.state.exportBookmarksCount)
        assertTrue(c.state.exportNotesCount > 0)
        assertTrue(c.state.exportBookmarksCount > 0)
        assertNull(c.state.wipeConfirm)

        c.send(ExIntent.OpenSettings)
        // 导出 / 导入在预览里不读写文件，不改状态
        val before = c.state
        c.send(ExIntent.ExportAllData)
        c.send(ExIntent.ExportListenCsv)
        c.send(ExIntent.ExportNotesMd)
        c.send(ExIntent.ImportData)
        assertEquals(before, c.state)

        // 清除收听记录：先进入确认态，取消不执行；确认后清历史，收藏 / 笔记保留
        c.send(ExIntent.RequestWipe("listen"))
        assertEquals("listen", c.state.wipeConfirm)
        c.send(ExIntent.CancelWipe)
        assertNull(c.state.wipeConfirm)
        assertTrue(c.state.history.isNotEmpty())
        c.send(ExIntent.RequestWipe("listen"))
        c.send(ExIntent.ConfirmWipe)
        assertNull(c.state.wipeConfirm)
        assertTrue(c.state.history.isEmpty())
        assertTrue(c.state.notes.isNotEmpty())

        // 清除全部数据：历史 / 收藏 / 摘录 / 笔记 / 书签 / 未读全清
        c.send(ExIntent.RequestWipe("all"))
        c.send(ExIntent.ConfirmWipe)
        assertNull(c.state.wipeConfirm)
        assertTrue(c.state.history.isEmpty())
        assertTrue(c.state.favorites.isEmpty())
        assertTrue(c.state.excerpts.isEmpty())
        assertTrue(c.state.notes.isEmpty())
        assertTrue(c.state.bookmarks.isEmpty())
        assertEquals(0, c.state.inboxUnread)
    }

    @Test
    fun demo_settings_backup_and_webdav_sync_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 初值与正式产品一致：自动备份关、同步关、WebDAV 未配置、从未同步
        assertFalse(c.state.autoBackup)
        assertFalse(c.state.syncEnabled)
        assertFalse(c.state.webDavConfigured)
        assertEquals("未配置", c.state.webDavLabel)
        assertFalse(c.state.webDavExpanded)
        assertNull(c.state.syncMessage)
        assertEquals("尚未同步", ExpressiveMapping.syncTimeLabel(c.state.lastSyncAt))

        c.send(ExIntent.OpenSettings)
        c.send(ExIntent.SetAutoBackup(true))
        assertTrue(c.state.autoBackup)

        // 未配置 WebDAV 时打开同步：开关保持关闭，展开配置区并给出提示（对齐 VM toast）
        c.send(ExIntent.SetSyncEnabled(true))
        assertFalse(c.state.syncEnabled)
        assertTrue(c.state.webDavExpanded)
        assertEquals("请先配置 WebDAV 地址与账号", c.state.syncMessage)

        // 地址无效（http / 空）：不落配置，给出与 VM 同口径的提示
        c.send(ExIntent.SetWebDavUrl("http://dav.example.com/backup"))
        c.send(ExIntent.SaveWebDavConfig)
        assertFalse(c.state.webDavConfigured)
        assertTrue(c.state.syncMessage!!.startsWith("WebDAV 地址无效"))

        // 合法地址 + 用户名 + 应用密码 → 配置成功：收起配置区，标签用主机名，密码只记已保存不回显
        c.send(ExIntent.SetWebDavUrl("https://dav.example.com/backup"))
        c.send(ExIntent.SetWebDavUser("yu"))
        c.send(ExIntent.SetWebDavPass("app-pass-1234"))
        c.send(ExIntent.SaveWebDavConfig)
        assertTrue(c.state.webDavConfigured)
        assertEquals("dav.example.com", c.state.webDavLabel)
        assertEquals("https://dav.example.com/backup/", c.state.webDavUrl)
        assertEquals("yu", c.state.webDavUser)
        assertTrue(c.state.webDavHasPassword)
        assertFalse(c.state.webDavExpanded)
        assertEquals("", c.state.webDavPassInput)
        assertNull(c.state.syncMessage)

        // 改地址却留空密码：清掉已保存标记，要求重新输入（对齐 BackupSyncController 分支）
        c.send(ExIntent.ToggleWebDavConfig)
        assertTrue(c.state.webDavExpanded)
        c.send(ExIntent.SetWebDavUrl("https://dav2.example.com/backup"))
        c.send(ExIntent.SaveWebDavConfig)
        assertFalse(c.state.webDavHasPassword)
        assertTrue(c.state.syncMessage!!.startsWith("WebDAV 地址或用户名已变更"))

        // 重新输入密码 → 保存成功；打开同步开关；立即同步写入同步消息与时间
        c.send(ExIntent.SetWebDavPass("new-pass-5678"))
        c.send(ExIntent.SaveWebDavConfig)
        assertTrue(c.state.webDavHasPassword)
        assertEquals("dav2.example.com", c.state.webDavLabel)
        c.send(ExIntent.SetSyncEnabled(true))
        assertTrue(c.state.syncEnabled)
        c.send(ExIntent.SyncNow)
        assertEquals("远端为空，已上传本机数据", c.state.syncMessage)
        assertEquals(1_798_248_600_000L, c.state.lastSyncAt)
        val label = ExpressiveMapping.syncTimeLabel(c.state.lastSyncAt)
        assertTrue(label.startsWith("上次同步："))
        assertEquals(5 + 11, label.length) // 「上次同步：」+「MM-dd HH:mm」
        // 再同步一次：已有上次同步时间 → 合并远端与本机
        c.send(ExIntent.SyncNow)
        assertEquals("已合并远端与本机数据并上传", c.state.syncMessage)

        // 关闭同步开关
        c.send(ExIntent.SetSyncEnabled(false))
        assertFalse(c.state.syncEnabled)
    }

    @Test
    fun feed_row_mapping_matches_classic_states() {
        // 名称回退主机名；状态与经典「订阅与 RSS」面板同口径（加载中… / 失败 / 已解析 / 无）
        val loading = ExpressiveMapping.feedRow("https://feeds.example.com/rss.xml", "", true, null, 0)
        assertEquals("feeds.example.com", loading.name)
        assertEquals("加载中…", loading.status)
        val parsed = ExpressiveMapping.feedRow("https://feeds.example.com/rss.xml", "示例节目", false, null, 5)
        assertEquals("示例节目", parsed.name)
        assertEquals("已解析", parsed.status)
        assertNull(parsed.error)
        val failed = ExpressiveMapping.feedRow("https://bad.example.com/x.xml", "", false, "timed out", 0)
        assertEquals("bad.example.com", failed.name)
        assertEquals("失败", failed.status)
        assertEquals("timed out", failed.error)
        val fresh = ExpressiveMapping.feedRow("https://new.example.com/feed.xml", "", false, null, 0)
        assertEquals("new.example.com", fresh.name)
        assertEquals("", fresh.status)
    }

    @Test
    fun demo_settings_subscriptions_and_net_route_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 初值：直连、未配置镜像、默认第一个节目已订阅
        assertEquals("direct", c.state.proxyMode)
        assertEquals("直连", c.state.proxyLabel)
        assertEquals("", c.state.mirrorInput)
        assertEquals(1, c.state.subscriptionsCount)
        assertTrue(c.state.builtInShows.isNotEmpty())
        assertEquals(1, c.state.builtInShows.count { it.subscribed })
        assertFalse(c.state.builtInShowsExpanded)

        c.send(ExIntent.OpenSettings)
        assertEquals(ExView.Settings, c.state.view)
        val builtIn = c.state.builtInShows
        c.send(ExIntent.ToggleBuiltInShows)
        assertTrue(c.state.builtInShowsExpanded)

        // 内置节目订阅：切未订阅项 → 订阅数、行状态、OPML 摘要计数同步；再切回
        val target = builtIn.first { !it.subscribed }
        c.send(ExIntent.ToggleSubscribe(target.id))
        assertEquals(2, c.state.subscriptionsCount)
        assertTrue(c.state.builtInShows.first { it.id == target.id }.subscribed)
        c.send(ExIntent.ToggleSubscribe(target.id))
        assertEquals(1, c.state.subscriptionsCount)
        assertFalse(c.state.builtInShows.first { it.id == target.id }.subscribed)

        // 导出 OPML 在预览里不写文件，不改状态
        val beforeExport = c.state
        c.send(ExIntent.ExportOpml)
        assertEquals(beforeExport, c.state)

        // 外部 RSS 源：添加 / 去重 / 刷新 / 移除；外部源计数同步
        assertTrue(c.state.externalFeeds.isEmpty())
        c.send(ExIntent.SetSettingsFeedInput("https://feeds.example.com/rss.xml"))
        assertEquals("https://feeds.example.com/rss.xml", c.state.settingsFeedInput)
        c.send(ExIntent.AddSettingsFeed)
        assertEquals(1, c.state.externalFeeds.size)
        assertEquals("feeds.example.com", c.state.externalFeeds.first().name)
        assertEquals("已解析", c.state.externalFeeds.first().status)
        assertEquals(1, c.state.externalFeedCount)
        assertEquals("", c.state.settingsFeedInput)
        c.send(ExIntent.SetSettingsFeedInput("https://feeds.example.com/rss.xml"))
        c.send(ExIntent.AddSettingsFeed)
        assertEquals(1, c.state.externalFeeds.size)
        assertEquals("", c.state.settingsFeedInput)
        c.send(ExIntent.RefreshFeed("https://feeds.example.com/rss.xml"))
        assertEquals("已解析", c.state.externalFeeds.first().status)
        assertNull(c.state.externalFeeds.first().error)
        c.send(ExIntent.RemoveFeed("https://feeds.example.com/rss.xml"))
        assertTrue(c.state.externalFeeds.isEmpty())
        assertEquals(0, c.state.externalFeedCount)

        // 网络路由：未配置镜像不能启用自建镜像（对齐 SettingsController.applyNetMode）
        c.send(ExIntent.SetNetMode("mirror"))
        assertEquals("direct", c.state.proxyMode)
        c.send(ExIntent.SetNetMode("system"))
        assertEquals("system", c.state.proxyMode)
        assertEquals("走系统代理", c.state.proxyLabel)
        // 保存镜像：无效地址不改状态；有效地址归一化并自动切到自建镜像（对齐 applyMirrorBase）
        c.send(ExIntent.SetMirrorInput("ftp://mirror.example.com"))
        c.send(ExIntent.SaveMirrorBase)
        assertEquals("", c.state.mirrorBase)
        assertEquals("system", c.state.proxyMode)
        c.send(ExIntent.SetMirrorInput("https://mirror.example.com/{url}/"))
        assertEquals("https://mirror.example.com/{url}/", c.state.mirrorInput)
        c.send(ExIntent.SaveMirrorBase)
        assertEquals("https://mirror.example.com/{url}", c.state.mirrorBase)
        assertEquals("https://mirror.example.com/{url}", c.state.mirrorInput)
        assertEquals("mirror", c.state.proxyMode)
        assertEquals("自建镜像", c.state.proxyLabel)
        c.send(ExIntent.SetNetMode("direct"))
        assertEquals("direct", c.state.proxyMode)
        assertEquals("直连", c.state.proxyLabel)
        c.send(ExIntent.SetNetMode("mirror"))
        assertEquals("mirror", c.state.proxyMode)
        // 再次进设置页：镜像输入回填已保存地址（对齐经典 remember(vm.mirrorBase)）
        c.send(ExIntent.SetMirrorInput("草稿未保存"))
        c.send(ExIntent.OpenSettings)
        assertEquals("https://mirror.example.com/{url}", c.state.mirrorInput)
    }

    @Test
    fun plugin_row_mapping_summarizes_host_capabilities() {
        val p = com.myt.cover.data.InstalledPlugin(
            id = "md-export",
            name = "文字稿 Markdown 导出",
            version = "1.2.0",
            capabilities = listOf("transcript.read", "notes.read"),
            enabled = false,
        )
        val row = ExpressiveMapping.pluginRow(p)
        assertEquals("md-export", row.id)
        assertEquals("文字稿 Markdown 导出", row.name)
        assertEquals("1.2.0", row.version)
        assertFalse(row.enabled)
        assertEquals("读取当前单集文字稿 / 读取笔记与书签", row.capabilities)
        // 未申请能力时与经典 PluginRules.capabilitySummary 同文案
        val bare = ExpressiveMapping.pluginRow(p.copy(capabilities = emptyList()))
        assertEquals("未申请宿主能力（仅展示清单信息）", bare.capabilities)
    }

    @Test
    fun demo_settings_plugin_card_builtin_sources_and_installed_controls() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 初值：预置一个已安装外部插件示例与三个内置音源（与预览初始状态一致）
        assertEquals(1, c.state.installedPlugins.size)
        assertEquals(3, c.state.extras.builtinAudioPlugins.size)
        val plugin = c.state.installedPlugins.first()
        assertTrue(plugin.enabled)
        assertTrue(plugin.capabilities.isNotBlank())

        c.send(ExIntent.OpenSettings)
        // 内置音源：开关只影响对应内置源
        c.send(ExIntent.SetBuiltinAudioSourceEnabled("openverse", false))
        assertFalse(c.state.extras.builtinAudioPlugins.first { it.id == "openverse" }.enabled)
        assertTrue(c.state.extras.builtinAudioPlugins.first { it.id == "librivox" }.enabled)
        c.send(ExIntent.SetBuiltinAudioSourceEnabled("openverse", true))
        assertTrue(c.state.extras.builtinAudioPlugins.first { it.id == "openverse" }.enabled)
        // 刷新插件平台音源在预览里不改状态
        val before = c.state
        c.send(ExIntent.RefreshAudioSources)
        assertEquals(before, c.state)
        // 已安装插件：开关与移除
        c.send(ExIntent.ToggleInstalledPlugin(plugin.id))
        assertFalse(c.state.installedPlugins.first().enabled)
        c.send(ExIntent.ToggleInstalledPlugin(plugin.id))
        assertTrue(c.state.installedPlugins.first().enabled)
        c.send(ExIntent.RemoveInstalledPlugin(plugin.id))
        assertTrue(c.state.installedPlugins.isEmpty())

        // 打开学习卡片：启用时进 Cards 且返回回设置页；停用时停在设置页（对齐 VM toast 不切页）
        assertTrue(c.state.cardsEnabled)
        c.send(ExIntent.OpenPluginCards)
        assertEquals(ExView.Cards, c.state.view)
        assertEquals(ExView.Settings, c.state.cardsReturn)
        c.send(ExIntent.Back)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.SetPluginCards(false))
        c.send(ExIntent.OpenPluginCards)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.EnablePluginCards)
        c.send(ExIntent.OpenPluginCards)
        assertEquals(ExView.Cards, c.state.view)
        c.send(ExIntent.Back)

        // 文字稿库：文字稿模块开启时进阅读页，返回回设置页；模块关闭时不切页
        assertTrue(c.state.moduleTranscript)
        c.send(ExIntent.OpenBuiltInReader)
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ExView.Settings, c.state.trReturn)
        c.send(ExIntent.CloseTranscript)
        assertEquals(ExView.Settings, c.state.view)
        c.send(ExIntent.SetModuleTranscript(false))
        c.send(ExIntent.OpenBuiltInReader)
        assertEquals(ExView.Settings, c.state.view)
    }

    @Test
    fun about_constants_match_classic_copy_and_demo_toggles_licenses() {
        // 版本 / 主页 / 许可文案与经典「关于 MyTranscript」「开源许可」面板逐字同源
        assertEquals("https://github.com/lzoreal/MyTranscript-GPUI", ExpressiveMapping.ABOUT_HOMEPAGE)
        assertTrue(ExpressiveMapping.ABOUT_LICENSE_MIT.startsWith("MIT License\n\nCopyright (c) 2026 MyTranscript"))
        assertTrue(ExpressiveMapping.ABOUT_LICENSE_MIT.contains("本软件按“原样”提供"))
        assertTrue(ExpressiveMapping.ABOUT_THIRD_PARTY.contains("· Vosk Android 离线语音识别（Apache-2.0）"))

        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenSettings)
        assertEquals("0.1.0", c.state.appVersion)
        assertFalse(c.state.licensesExpanded)
        c.send(ExIntent.ToggleLicenses)
        assertTrue(c.state.licensesExpanded)
        c.send(ExIntent.ToggleLicenses)
        assertFalse(c.state.licensesExpanded)
        // 项目主页在预览里不开浏览器，不改状态
        val before = c.state
        c.send(ExIntent.OpenProjectHomepage)
        assertEquals(before, c.state)

        // 应用更新（预览替身）：检查→已是最新；自动检查开关落状态
        assertEquals(ExUpdatePhase.Idle, c.state.appUpdate.phase)
        c.send(ExIntent.SetAppUpdateAutoCheck(false))
        assertFalse(c.state.appUpdate.autoCheck)
        c.send(ExIntent.SetAppUpdateAutoCheck(true))
        assertTrue(c.state.appUpdate.autoCheck)
        c.send(ExIntent.CheckAppUpdate)
        assertEquals(ExUpdatePhase.UpToDate, c.state.appUpdate.phase)
    }

    @Test
    fun app_update_status_wording_covers_every_phase() {
        assertEquals("未检查", ExpressiveMapping.appUpdateStatus(ExUpdateUi()))
        assertEquals("检查中…", ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Checking)))
        assertEquals("已是最新", ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.UpToDate)))
        assertEquals(
            "发现新版本",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Available, version = "0.2.0")),
        )
        assertEquals(
            "下载中 42%",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Downloading, version = "0.2.0", progress = 0.426f)),
        )
        // 非数进度按 0% 处理
        assertEquals(
            "下载中 0%",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Downloading, version = "0.2.0", progress = Float.NaN)),
        )
        assertEquals(
            "待安装",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.ReadyToInstall, version = "0.2.0")),
        )
        // 下载失败（保留版本号）与检查失败（无版本号）不同文案
        assertEquals(
            "下载失败，点击重试",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Failed, version = "0.2.0", error = "连接超时")),
        )
        assertEquals(
            "检查失败，点击重试",
            ExpressiveMapping.appUpdateStatus(ExUpdateUi(phase = ExUpdatePhase.Failed, error = "网络错误")),
        )
    }

    @Test
    fun asr_model_status_matches_classic_panel_wording() {
        // 已就绪 / 下载中（阶段 · 进度%）/ 失败原因 / 未下载
        assertEquals(
            "已就绪 · 42.0 MB",
            ExpressiveMapping.asrModelStatus(true, "42.0 MB", false, "", 0f, null),
        )
        assertEquals(
            "正在下载模型 · 42%",
            ExpressiveMapping.asrModelStatus(false, "", true, "正在下载模型", 0.426f, null),
        )
        // 空阶段回退默认文案；进度越界 / 非数按 0 处理
        assertEquals(
            "正在下载模型 · 0%",
            ExpressiveMapping.asrModelStatus(false, "", true, "", Float.NaN, null),
        )
        assertEquals(
            "正在下载模型 · 100%",
            ExpressiveMapping.asrModelStatus(false, "", true, "正在下载模型", 1.8f, null),
        )
        assertEquals(
            "上次下载失败：连接超时",
            ExpressiveMapping.asrModelStatus(false, "", false, "", 0f, "连接超时"),
        )
        assertEquals(
            "未下载 · 约 42 MB",
            ExpressiveMapping.asrModelStatus(false, "", false, "", 0f, null),
        )
    }

    @Test
    fun demo_settings_asr_model_download_cancel_and_delete_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 初值：模型未下载、非下载中、无错误
        assertFalse(c.state.asrModelReady)
        assertFalse(c.state.asrModelDownloading)
        assertEquals("", c.state.asrModelSizeLabel)
        assertNull(c.state.asrModelError)

        c.send(ExIntent.OpenSettings)
        // 下载 → 就绪（预览无网络，立即完成）：大小 42.0 MB，下载态收起
        c.send(ExIntent.DownloadAsrModel)
        assertTrue(c.state.asrModelReady)
        assertEquals("42.0 MB", c.state.asrModelSizeLabel)
        assertFalse(c.state.asrModelDownloading)
        assertNull(c.state.asrModelError)
        // 删除 → 回未下载，清掉大小与下载态
        c.send(ExIntent.DeleteAsrModel)
        assertFalse(c.state.asrModelReady)
        assertEquals("", c.state.asrModelSizeLabel)
        assertFalse(c.state.asrModelDownloading)
        // 取消下载：清掉下载态
        c.send(ExIntent.CancelAsrModelDownload)
        assertFalse(c.state.asrModelDownloading)
        assertEquals(0f, c.state.asrModelFraction)
    }

    @Test
    fun demo_settings_subtitle_style_round_trip_updates_reader_fields() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenSettings)
        c.send(ExIntent.SetReaderFont(24f))
        assertEquals(24f, c.state.readerFontSp)
        c.send(ExIntent.SetReaderLead(1.65f))
        assertEquals(1.65f, c.state.readerLead)
        c.send(ExIntent.SetBilingual(false))
        assertFalse(c.state.bilingual)
        val before = c.state.readerAutoScroll
        c.send(ExIntent.ToggleReaderAutoScroll)
        assertEquals(!before, c.state.readerAutoScroll)
    }

    @Test
    fun settings_search_matches_cards_by_keywords_case_insensitively() {
        // 空查询 / 纯空白：全部设置卡可见
        ExSettingsCard.entries.forEach { card ->
            assertTrue(ExpressiveMapping.settingsCardMatches(card, ""))
            assertTrue(ExpressiveMapping.settingsCardMatches(card, "   "))
        }
        // 按卡片标题命中
        assertEquals(
            listOf(ExSettingsCard.Sync),
            ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, "WebDAV") },
        )
        assertEquals(
            listOf(ExSettingsCard.Subtitle),
            ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, "字号") },
        )
        // 按卡内设置项标签命中（经典 SettingRow 的 keywords 口径）
        assertEquals(
            listOf(ExSettingsCard.AsrModel),
            ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, "离线语音转写") },
        )
        assertEquals(
            listOf(ExSettingsCard.Subs),
            ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, "OPML") },
        )
        assertEquals(
            listOf(ExSettingsCard.Refresh),
            ExSettingsCard.entries.filter { ExpressiveMapping.settingsCardMatches(it, "定时刷新订阅") },
        )
        // 英文大小写不敏感
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.AiModel, "gemini"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.AiModel, "GEMINI"))
        // 无命中
        assertTrue(ExSettingsCard.entries.none { ExpressiveMapping.settingsCardMatches(it, "zzz不存在") })
    }

    @Test
    fun sync_time_label_matches_classic_format() {
        assertEquals("尚未同步", ExpressiveMapping.syncTimeLabel(0L))
        assertEquals("尚未同步", ExpressiveMapping.syncTimeLabel(-1L))
        val formatted = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(1_798_248_600_000L))
        assertEquals("上次同步：$formatted", ExpressiveMapping.syncTimeLabel(1_798_248_600_000L))
    }

    @Test
    fun demo_episode_detail_from_player_actions_and_back() {
        val c = ExpressiveDemoController(systemDark = { true })
        val eps = c.state.episodes
        val hero = eps.first()
        // 播放页顶栏「单集详情」：进入当前在播集的详情，记下来路是播放页
        c.send(ExIntent.PlayEpisode(hero.id, openPlayer = true))
        assertEquals(ExView.Player, c.state.view)
        c.send(ExIntent.OpenEpisodeDetail(hero.id))
        assertEquals(ExView.EpisodeDetail, c.state.view)
        assertEquals(hero.id, c.state.episodeId)
        assertEquals(ExView.Player, c.state.episodeReturn)
        val d = c.state.episodeDetail!!
        assertEquals(hero.id, d.id)
        assertEquals(hero.show.name, d.showName)
        assertEquals(hero.episode.title, d.title)
        assertTrue(d.meta.contains(hero.episode.dateLabel))
        assertTrue(d.meta.contains("${hero.episode.chapters.size} 章"))
        // 正在播 → 主胶囊「暂停」且 partial（ep-0 预览进度为进行中）
        assertTrue(d.isCurrent)
        assertTrue(d.playing)
        assertEquals("暂停", d.playLabel)
        assertEquals("已下载", d.downloadLabel)
        assertEquals(hero.episode.chapters.size, d.chapters.size)
        // 当前章高亮：高亮章节就是播放进度所在的章（唯一一处）
        val pos = ExpressiveDemoData.starts.getValue(hero.id)
        val expectIdx = hero.episode.chapters.indexOfLast { pos >= it.startSec * 1000L }.coerceAtLeast(0)
        assertEquals(expectIdx, d.chapters.indexOfFirst { it.active })
        assertEquals(1, d.chapters.count { it.active })
        // 文字稿预览 + 说明
        assertEquals(3, d.lines.size)
        assertEquals(hero.transcript.first().en, d.lines.first().en)
        assertTrue(d.chaptersStateText.startsWith("章节 · "))

        // 主胶囊（当前集）：播放 ↔ 暂停
        c.send(ExIntent.PlayEpisodeAction(hero.id))
        assertFalse(c.state.isPlaying)
        assertEquals("继续播放", c.state.episodeDetail!!.playLabel)
        c.send(ExIntent.PlayEpisodeAction(hero.id))
        assertTrue(c.state.isPlaying)
        assertEquals("暂停", c.state.episodeDetail!!.playLabel)

        // 收藏切换：已收藏 → 收藏（详情与收藏列表同步移除）
        c.send(ExIntent.ToggleEpisodeFavorite(hero.id))
        assertFalse(c.state.episodeDetail!!.isFavorite)
        assertTrue(c.state.favorites.none { it.id == hero.id })
        c.send(ExIntent.ToggleEpisodeFavorite(hero.id))
        assertTrue(c.state.episodeDetail!!.isFavorite)

        // 加入队列（预览初始队列含全部示例单集，先清空；重复加入不叠两份）
        c.send(ExIntent.ClearQueue)
        assertTrue(c.state.queue.none { it.id == hero.id })
        c.send(ExIntent.AddEpisodeToQueue(hero.id))
        assertTrue(c.state.queue.any { it.id == hero.id })
        c.send(ExIntent.AddEpisodeToQueue(hero.id))
        assertEquals(1, c.state.queue.count { it.id == hero.id })

        // 点章节行：当前集 → 定位并回播放页
        val second = d.chapters[1]
        c.send(ExIntent.PlayChapter(hero.id, second.startSec))
        assertEquals(ExView.Player, c.state.view)
        assertEquals(second.startSec * 1000L, c.state.positionMs)
        assertNull(c.state.episodeDetail)

        // 从播放页再进：点文字稿某一行 → 进文字稿并记着来路是单集详情，返回回单集详情
        c.send(ExIntent.OpenEpisodeDetail(hero.id))
        val line = c.state.episodeDetail!!.lines[1]
        c.send(ExIntent.ReadEpisode(hero.id, line.startSec))
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(line.startSec, c.state.trJumpSec)
        assertEquals(ExView.EpisodeDetail, c.state.trReturn)
        c.send(ExIntent.Back)
        assertEquals(ExView.EpisodeDetail, c.state.view)
        assertEquals(ExView.Player, c.state.episodeReturn)

        // 点封面 → 节目详情；从节目详情返回 → 回到单集详情（单集持有还在）
        val showId = hero.show.id
        c.send(ExIntent.OpenShow(showId))
        assertEquals(ExView.ShowDetail, c.state.view)
        assertEquals(ExView.EpisodeDetail, c.state.showReturn)
        c.send(ExIntent.Back)
        assertEquals(ExView.EpisodeDetail, c.state.view)
        assertEquals(hero.id, c.state.episodeDetail!!.id)

        // 返回：回到播放页并清掉详情持有
        c.send(ExIntent.Back)
        assertEquals(ExView.Player, c.state.view)
        assertNull(c.state.episodeId)
        assertNull(c.state.episodeDetail)

        // 非当前集：播放键起播该集但不切页；下载键记入下载中
        val other = eps.first { it.id != hero.id && !it.isDownloaded }
        c.send(ExIntent.OpenEpisodeDetail(other.id))
        c.send(ExIntent.PlayEpisodeAction(other.id))
        assertEquals(other.id, c.state.nowPlayingId)
        assertEquals(ExView.EpisodeDetail, c.state.view)
        c.send(ExIntent.DownloadEpisode(other.id))
        assertEquals("下载中", c.state.episodeDetail!!.downloadLabel)
        assertTrue(c.state.episodeDetail!!.downloading)
    }

    @Test
    fun demo_me_counts_shortcut_to_notes_tab_and_back() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenFeatures)
        c.send(ExIntent.OpenMe)
        assertEquals(ExView.Me, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
        val me = c.state.me!!
        // 本月 9 小时 0 分、本周 3 时 30 分、听完 12 / 连续 5 / 读过 4
        assertEquals(9, me.monthHours)
        assertEquals(0, me.monthMinutes)
        assertEquals("3 小时 30 分钟", me.weekLabel)
        assertEquals(12, me.monthFinished)
        assertEquals(5, me.streakDays)
        assertEquals(4, me.monthRead)
        assertEquals(7, me.weekBars.size)
        assertTrue(me.weekBars.last().today)
        // 本机计数：收件箱未读 2、队列 6、历史 3、已下载 3、收藏 5、摘录 / 书签 / 笔记各 2
        assertEquals(2, me.inboxUnread)
        assertEquals(6, me.queueCount)
        assertEquals(3, me.historyCount)
        assertEquals(4, me.downloadCount)
        assertEquals(5, me.favoriteCount)
        assertEquals(2, me.excerptCount)
        assertEquals(2, me.bookmarkCount)
        assertEquals(2, me.noteCount)
        assertTrue(me.statsEnabled)

        // 摘录 / 书签 / 笔记各行直接落在对应分段
        c.send(ExIntent.OpenMe)
        c.send(ExIntent.OpenNotesAt(ExNoteTab.Bookmarks))
        assertEquals(ExView.Notes, c.state.view)
        assertEquals(ExNoteTab.Bookmarks, c.state.noteTab)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)

        // 清除摘录后回「我的」，摘录计数归零
        c.send(ExIntent.OpenNotes)
        c.send(ExIntent.ClearExcerpts)
        c.send(ExIntent.Back)
        c.send(ExIntent.OpenMe)
        assertEquals(0, c.state.me!!.excerptCount)
        assertEquals(2, c.state.me!!.bookmarkCount)
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
    }


    @Test
    fun demo_video_stage_reader_sheet_subtitle_line_sheets_and_back() {
        val c = ExpressiveDemoController(systemDark = { true })
        val ep0 = ExpressiveDemoData.episodes().first()
        c.send(ExIntent.OpenVideo(ep0.id))
        assertEquals(ExView.Video, c.state.view)
        assertEquals(ExView.Home, c.state.videoReturn)
        val v = c.state.video!!
        assertEquals(ep0.id, v.id)
        assertEquals(ep0.episode.title, v.title)
        assertTrue(v.hasVideo)
        assertTrue(v.playing)
        assertEquals(ep0.episode.durationSec * 1000L, v.durationMs)
        assertTrue(v.lines.isNotEmpty())
        assertEquals(1, v.lines.count { it.active })

        // 舞台播放键：暂停 → 播放态翻转
        c.send(ExIntent.VideoToggle)
        assertFalse(c.state.video!!.playing)
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.VideoToggle)
        assertTrue(c.state.video!!.playing)

        // 从头播放：进度归零并起播
        c.send(ExIntent.VideoPlayFromStart(ep0.id))
        assertEquals(0L, c.state.positionMs)
        assertEquals(0L, c.state.video!!.positionMs)
        assertTrue(c.state.video!!.playing)

        // 字幕样式浮层：双语关闭 → 字幕窗不再带中文；字号 / 行距 / 自动滚动落状态
        c.send(ExIntent.OpenReaderStyle)
        assertEquals(ExSheet.Reader, c.state.sheet)
        c.send(ExIntent.SetBilingual(false))
        assertTrue(c.state.video!!.lines.all { it.zh == null })
        c.send(ExIntent.SetReaderFont(24f))
        assertEquals(24f, c.state.readerFontSp, 0.001f)
        c.send(ExIntent.SetReaderLead(1.65f))
        assertEquals(1.65f, c.state.readerLead, 0.001f)
        c.send(ExIntent.ToggleReaderAutoScroll)
        assertFalse(c.state.readerAutoScroll)
        c.send(ExIntent.Back) // 收浮层，留在视频页
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals(ExView.Video, c.state.view)

        // 点字幕一句：跳到这一句并起播
        c.send(ExIntent.VideoLineClick(ep0.id, 90.0))
        assertEquals(90_000L, c.state.positionMs)
        assertEquals(90_000L, c.state.video!!.positionMs)
        assertTrue(c.state.isPlaying)

        // 长按一句：打开句子浮层 → 加书签 → 再长按显示「已收藏」目标 → 移除
        val targetLine = c.state.video!!.lines.first()
        c.send(ExIntent.VideoLineLongPress(targetLine.index))
        assertEquals(ExSheet.Line, c.state.sheet)
        assertEquals(targetLine.en, c.state.lineTarget!!.en)
        assertEquals(targetLine.startSec, c.state.lineTarget!!.startSec, 0.001)
        val bookmarksBefore = c.state.bookmarks.size
        c.send(ExIntent.LineBookmarkToggle)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.lineTarget)
        assertEquals(bookmarksBefore + 1, c.state.bookmarks.size)
        c.send(ExIntent.VideoLineLongPress(targetLine.index))
        assertTrue(c.state.lineTarget!!.bookmarked)
        c.send(ExIntent.LineBookmarkToggle)
        assertEquals(bookmarksBefore, c.state.bookmarks.size)

        // 记一条笔记：笔记 +1 并收起浮层
        val notesBefore = c.state.notes.size
        c.send(ExIntent.VideoLineLongPress(targetLine.index))
        c.send(ExIntent.LineNote)
        assertEquals(notesBefore + 1, c.state.notes.size)
        assertEquals(ExSheet.None, c.state.sheet)

        // 复制：收起浮层
        c.send(ExIntent.VideoLineLongPress(targetLine.index))
        c.send(ExIntent.LineCopy)
        assertEquals(ExSheet.None, c.state.sheet)

        // 从这一句朗读 / 跳到这一句：定位到句子并收起浮层
        c.send(ExIntent.VideoLineLongPress(targetLine.index))
        c.send(ExIntent.LineJump(play = true))
        assertEquals(ExSheet.None, c.state.sheet)
        assertEquals((targetLine.startSec * 1000).toLong(), c.state.positionMs)
        assertTrue(c.state.isPlaying)

        // 打开播放页：进 Player 并清掉视频舞台持有
        c.send(ExIntent.OpenPlayerFromVideo(ep0.id))
        assertEquals(ExView.Player, c.state.view)
        assertNull(c.state.videoId)
        assertNull(c.state.video)

        // 从播放页再进视频：返回回播放页
        c.send(ExIntent.OpenVideo(ep0.id))
        assertEquals(ExView.Video, c.state.view)
        assertEquals(ExView.Player, c.state.videoReturn)
        c.send(ExIntent.Back)
        assertEquals(ExView.Player, c.state.view)
        assertNull(c.state.videoId)

        // 全部功能入口（id=null）：取当前在播单集
        c.send(ExIntent.OpenVideo(null))
        assertEquals(ExView.Video, c.state.view)
        assertEquals(ep0.id, c.state.videoId)
    }

    @Test
    fun demo_episode_panels_cover_ads_ask_extras_and_asr() {
        val c = ExpressiveDemoController(systemDark = { true })
        val ep0 = ExpressiveDemoData.episodes().first()
        c.send(ExIntent.OpenEpisodeDetail(ep0.id))
        assertEquals(ExView.EpisodeDetail, c.state.view)
        // ---- ep-0 初始四面板：有广告区间 / 无 Podcasting 2.0（都空 → null）/ 问答空 / 模型未下载但本集已下载 ----
        val p0 = c.state.episodePanels!!
        val ad0 = p0.ad!!
        assertEquals(listOf("广告", "自我推广"), ad0.ranges.map { it.tagLabel })
        assertEquals(listOf(55, 1620), ad0.ranges.map { it.startSec })
        assertEquals(listOf(92, 1650), ad0.ranges.map { it.endSec })
        assertEquals("口播提及赞助商与优惠码", ad0.ranges[0].why)
        assertFalse(ad0.autoSkip)
        assertEquals("广告 + 推广", ad0.levelLabel)
        assertFalse(ad0.aiBusy)
        assertFalse(ad0.aiHasResult)
        assertTrue(ad0.aiConfigured)
        assertNull(ad0.markStartSec)
        assertTrue(ad0.enabled)
        assertNull(p0.extras)
        assertEquals("", p0.ask!!.query)
        assertFalse(p0.ask!!.searched)
        assertTrue(p0.ask!!.hits.isEmpty())
        assertTrue(p0.ask!!.hasLines)
        assertNull(p0.ask!!.ai)
        val asr0 = p0.asr!!
        assertFalse(asr0.modelReady)
        assertFalse(asr0.modelDownloading)
        assertEquals("42.0 MB", asr0.modelSizeLabel)
        assertTrue(asr0.local) // ep-0 初始已下载
        assertFalse(asr0.transcribing)
        assertNull(asr0.resultCount)
        assertFalse(asr0.hasCache)
        assertNull(asr0.downloadFraction)
        assertTrue(asr0.hasAudio)
        assertTrue(asr0.downloadedLabel.isNotBlank())

        // ---- 广告区间交互：自动跳过 / 级别轮换 / AI 扫描 / 听开头 / 跳过这段 / 忽略 / 手动标记起止 ----
        c.send(ExIntent.ToggleAdAutoSkip)
        assertTrue(c.state.episodePanels!!.ad!!.autoSkip)
        c.send(ExIntent.CycleAdSkipLevel)
        assertEquals("广告 + 推广 + 寒暄", c.state.episodePanels!!.ad!!.levelLabel)
        c.send(ExIntent.CycleAdSkipLevel)
        assertEquals("仅广告", c.state.episodePanels!!.ad!!.levelLabel)
        c.send(ExIntent.CycleAdSkipLevel)
        assertEquals("广告 + 推广", c.state.episodePanels!!.ad!!.levelLabel)
        c.send(ExIntent.AdScanWithAi(ep0.id))
        val adAi = c.state.episodePanels!!.ad!!
        assertTrue(adAi.aiHasResult)
        assertEquals(3, adAi.ranges.size)
        assertEquals(2365, adAi.ranges.last().startSec)
        assertEquals(2390, adAi.ranges.last().endSec)
        assertTrue(adAi.ranges.last().ai)
        assertTrue(adAi.ranges.last().strong)
        // 听开头：跳到广告开头前 1 秒并起播
        c.send(ExIntent.AdJumpRange(ep0.id, 0))
        assertEquals((55 - 1) * 1000L, c.state.positionMs)
        assertTrue(c.state.isPlaying)
        // 跳过这段：跳到结束 + 0.2 秒
        c.send(ExIntent.AdSkipRange(ep0.id, 1))
        assertEquals((1650 * 1000L) + 200L, c.state.positionMs)
        // 忽略：从列表移除该区间
        c.send(ExIntent.AdRemoveRange(ep0.id, 1))
        val adAfterRemove = c.state.episodePanels!!.ad!!
        assertEquals(listOf(55, 2365), adAfterRemove.ranges.map { it.startSec })

        // 手动标记：从当前时间记起点 → 播到结束处点「到此为止」→ 落成一段手动区间；取消则只清标记
        c.send(ExIntent.AdMarkBegin)
        assertEquals(1650, c.state.episodePanels!!.ad!!.markStartSec)
        c.send(ExIntent.Seek(1_700_000L))
        c.send(ExIntent.AdMarkFinish)
        val adManual = c.state.episodePanels!!.ad!!
        assertNull(adManual.markStartSec)
        assertEquals(3, adManual.ranges.size)
        val manual = adManual.ranges.single { it.startSec == 1650 }
        assertEquals(1700, manual.endSec)
        assertEquals("广告", manual.tagLabel)
        assertEquals("手动标记", manual.why)
        // 手动区间排在底表与 AI 区间之间，AI 那段仍在末尾
        assertTrue(adManual.ranges.last().ai)
        c.send(ExIntent.AdMarkBegin)
        assertEquals(1700, c.state.episodePanels!!.ad!!.markStartSec)
        c.send(ExIntent.AdMarkCancel)
        assertNull(c.state.episodePanels!!.ad!!.markStartSec)

        // ---- 本集问答：输入 → 本地检索命中原话（高亮词 + 时钟）→ AI 回答带引用 → 跳转 → 清空 ----
        c.send(ExIntent.AskQueryChange(ep0.id, "plate"))
        val ask1 = c.state.episodePanels!!.ask!!
        assertEquals("plate", ask1.query)
        assertTrue(ask1.searched)
        assertEquals(2, ask1.hits.size)
        assertEquals("28:07", ask1.hits[0].clock)
        assertEquals(28 * 60 + 7.0, ask1.hits[0].startSec, 0.001)
        assertTrue(ask1.hits.all { it.text.contains("plate", ignoreCase = true) })
        assertTrue(ask1.hits.all { it.zh.isNotBlank() })
        assertNull(ask1.ai)
        c.send(ExIntent.AskAiNow(ep0.id))
        val ai = c.state.episodePanels!!.ask!!.ai!!
        assertEquals("plate", ai.question)
        assertFalse(ai.loading)
        assertEquals("", ai.error)
        assertTrue(ai.answer.contains("plates"))
        assertEquals(listOf(ask1.hits[0].clock), ai.citations.map { it.label })
        assertEquals(ask1.hits[0].startSec, ai.citations[0].sec, 0.001)
        c.send(ExIntent.AskJump(ep0.id, 1687.0))
        assertEquals(1_687_000L, c.state.positionMs)
        assertTrue(c.state.isPlaying)
        // 清空输入：命中与检索态一并清掉（AI 回答仍留在本集）
        c.send(ExIntent.AskQueryChange(ep0.id, ""))
        val ask2 = c.state.episodePanels!!.ask!!
        assertEquals("", ask2.query)
        assertFalse(ask2.searched)
        assertTrue(ask2.hits.isEmpty())
        assertTrue(ask2.ai != null)
        // 空白输入点「检索原话」：已检索但没有命中
        c.send(ExIntent.AskSearchNow(ep0.id))
        assertTrue(c.state.episodePanels!!.ask!!.searched)
        assertTrue(c.state.episodePanels!!.ask!!.hits.isEmpty())

        // ---- 离线语音转写：下载模型 → 就绪；本集已下载 → 离线转写产出句数 ----
        c.send(ExIntent.DownloadAsrModel)
        assertTrue(c.state.episodePanels!!.asr!!.modelReady)
        c.send(ExIntent.CancelAsrModelDownload) // 无下载时无操作
        c.send(ExIntent.TranscribeOffline(ep0.id))
        val asr1 = c.state.episodePanels!!.asr!!
        assertEquals(ep0.transcript.size, asr1.resultCount)
        assertTrue(asr1.hasCache)
        assertFalse(asr1.transcribing)
        c.send(ExIntent.CancelTranscribe(ep0.id)) // 未在转写时无操作
        assertEquals(ep0.transcript.size, c.state.episodePanels!!.asr!!.resultCount)

        // ---- ep-1：Podcasting 2.0 人物 + 其他音源；本集未下载 → 离线转写无产物 ----
        c.send(ExIntent.OpenEpisodeDetail("ep-1"))
        val p1 = c.state.episodePanels!!
        val extras = p1.extras!!
        assertEquals(listOf("Tom Holland", "Dominic Sandbrook"), extras.persons.map { it.name })
        assertEquals("主持 · The Rest Is History", extras.persons[0].sub)
        assertEquals(listOf("Video edition", "Audio MP3"), extras.alternates.map { it.title })
        assertEquals("视频 · video/mp4 · 774.4 MB", extras.alternates[0].meta)
        assertEquals("音频 · audio/mpeg · 115.4 MB", extras.alternates[1].meta)
        assertEquals("https://example.invalid/demo/ep-1-video.mp4", extras.alternates[0].uri)
        // ep-1 只有一段 AI 之外的底表（空）：未发现区间
        assertTrue(p1.ad!!.ranges.isEmpty())
        assertFalse(p1.asr!!.local)
        assertNull(p1.asr!!.downloadFraction)
        c.send(ExIntent.TranscribeOffline("ep-1"))
        assertNull(c.state.episodePanels!!.asr!!.resultCount)
        // 非当前集：不显示当前集的问答与 AI 回答
        assertEquals("", p1.ask!!.query)
        assertNull(p1.ask!!.ai)
        // 复制直链不改变状态
        c.send(ExIntent.CopyAlternateLink(extras.alternates[0].uri, true))
        assertEquals(ExView.EpisodeDetail, c.state.view)

        // 返回上一页：详情与面板一并清掉
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertNull(c.state.episodeDetail)
        assertNull(c.state.episodePanels)
    }

    @Test
    fun demo_data_is_complete_and_consistent() {
        val eps = ExpressiveDemoData.episodes()
        assertEquals(6, eps.size)
        assertEquals(6, eps.map { it.id }.toSet().size)
        for (e in eps) {
            assertTrue("${e.id} chapters", e.chapters.isNotEmpty())
            assertTrue("${e.id} transcript", e.transcript.size >= 5)
            assertTrue("${e.id} duration", e.durationMs > 0L)
            // 起始播放位落在文字稿覆盖范围内
            val startMs = ExpressiveDemoData.starts.getValue(e.id)
            assertTrue("${e.id} start inside transcript", startMs >= e.transcript.first().startMs)
            assertTrue("${e.id} start before end", startMs < e.durationMs)
            // 文字稿时间严格递增，首尾相接
            e.transcript.zipWithNext().forEach { (a, b) -> assertTrue("${e.id} order", a.startSec < b.startSec) }
        }
        val ep0 = eps.first()
        assertEquals("ep-0", ep0.id)
        assertTrue(ep0.transcript.any { it.en.startsWith("Whereas") })
        // 封面资产：AssetCoverLoader 读 assets/covers/<show id>.jpg
        val coverDir = java.io.File("src/main/assets/covers")
        if (coverDir.isDirectory) {
            for (showId in eps.map { it.show.id }.toSet()) {
                assertTrue("missing cover $showId.jpg", java.io.File(coverDir, "$showId.jpg").isFile)
            }
        }
    }

    @Test
    fun demo_cards_page_covers_gate_pick_play_and_return() {
        val c = ExpressiveDemoController(systemDark = { true })
        val ep0 = ExpressiveDemoData.episodes().first()
        assertEquals(ExView.Home, c.state.view)
        assertNull(c.state.cards)

        // 进卡片页：ep-0 在播且文字稿就绪 → 4 句中英文卡片，时钟递增、不重复
        c.send(ExIntent.OpenCards)
        assertEquals(ExView.Cards, c.state.view)
        assertEquals(ExView.Home, c.state.cardsReturn)
        val cards = c.state.cards!!
        assertTrue(cards.enabled)
        assertEquals("ep-0", cards.episodeId)
        assertEquals(ep0.episode.title, cards.episodeTitle)
        assertEquals(ep0.show.name, cards.showName)
        assertEquals(4, cards.lines.size)
        assertEquals(4, cards.lines.map { it.index }.distinct().size)
        assertTrue(cards.lines.all { it.en.isNotBlank() && it.zh.isNotBlank() && it.clock.isNotBlank() })
        assertTrue(cards.lines.zipWithNext().all { (a, b) -> a.startSec < b.startSec })
        assertEquals(ExFormat.chapterClock(cards.lines.first().startSec.toInt()), cards.lines.first().clock)

        // 点「去听」：当前集 → 定位到该句起点、起播、进播放页、清卡片
        val target = cards.lines[2]
        c.send(ExIntent.PlayCard(cards.episodeId!!, target.startSec))
        assertEquals(ExView.Player, c.state.view)
        assertEquals((target.startSec * 1000.0).toLong(), c.state.positionMs)
        assertTrue(c.state.isPlaying)
        assertNull(c.state.cards)

        // 从播放页再进卡片页：返回去播放页
        c.send(ExIntent.OpenCards)
        assertEquals(ExView.Player, c.state.cardsReturn)
        assertEquals(4, c.state.cards!!.lines.size)

        // 设置页关掉插件：卡片页变停用态、不给卡片；一键重新启用后恢复 4 张卡
        c.send(ExIntent.SetPluginCards(false))
        assertFalse(c.state.cardsEnabled)
        assertFalse(c.state.cards!!.enabled)
        assertTrue(c.state.cards!!.lines.isEmpty())
        c.send(ExIntent.EnablePluginCards)
        assertTrue(c.state.cardsEnabled)
        assertTrue(c.state.cards!!.enabled)
        assertEquals(4, c.state.cards!!.lines.size)

        // 停用态下返回：回播放页并清卡片
        c.send(ExIntent.SetPluginCards(false))
        c.send(ExIntent.Back)
        assertEquals(ExView.Player, c.state.view)
        assertNull(c.state.cards)
        // 不在卡片页时重新打开开关：只改开关，不重算卡片
        c.send(ExIntent.EnablePluginCards)
        assertTrue(c.state.cardsEnabled)
        assertNull(c.state.cards)

        // 从非播放页（我的）进卡片页，换到不在播的另一集点「去听」：切集定位并进播放页
        c.send(ExIntent.OpenMe)
        assertEquals(ExView.Me, c.state.view)
        c.send(ExIntent.OpenCards)
        assertEquals(ExView.Me, c.state.cardsReturn)
        val ep1 = ExpressiveDemoData.episodes().first { it.id == "ep-1" }
        c.send(ExIntent.PlayCard(ep1.id, 12.5))
        assertEquals(ExView.Player, c.state.view)
        assertEquals("ep-1", c.state.nowPlayingId)
        assertEquals(12_500L, c.state.positionMs)
        assertNull(c.state.cards)

        // 关掉开关直接进卡片页：就是停用态（不只是设置页状态）
        c.send(ExIntent.OpenCards)
        assertTrue(c.state.cards!!.enabled)
        c.send(ExIntent.SetPluginCards(false))
        c.send(ExIntent.Back)
        c.send(ExIntent.OpenCards)
        assertEquals(ExView.Cards, c.state.view)
        assertFalse(c.state.cards!!.enabled)
    }

    @Test
    fun demo_live_asr_covers_toggle_lead_stop_module_gate_and_episode_switch() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertFalse(c.state.live.on)
        assertFalse(c.state.live.visible)
        assertEquals(60, c.state.live.leadSecs)
        assertTrue(c.state.live.moduleOn)

        // 开启：当前在播 ep-0，取文字稿前 3 句作为识别行，提前量 = 当前设置（60 秒）
        c.send(ExIntent.LiveToggle)
        val live = c.state.live
        assertTrue(live.on)
        assertTrue(live.visible)
        assertEquals("ep-0", live.episodeId)
        assertFalse(live.stream)
        assertFalse(live.err)
        assertEquals(3, live.lines.size)
        assertTrue(live.here("ep-0"))
        assertFalse(live.here("ep-1"))
        assertEquals(live.lines.last().text, live.text)
        assertEquals(60.0, live.aheadSec, 0.0001)
        assertEquals(0.42f, live.progress, 0.0001f)
        assertTrue(live.lines.all { it.clock.isNotBlank() && it.text.isNotBlank() })
        assertTrue(live.lines.zipWithNext().all { (a, b) -> a.atSec < b.atSec })

        // 改提前量：立即刷新提前量标签；跟随播放（0 秒）→ ahead 0；超出范围夹到 600
        c.send(ExIntent.SetAdvanceSecs(0))
        assertEquals(0, c.state.live.leadSecs)
        assertEquals(0.0, c.state.live.aheadSec, 0.0001)
        assertTrue(c.state.live.on)
        c.send(ExIntent.SetAdvanceSecs(30))
        assertEquals(30, c.state.live.leadSecs)
        assertEquals(30.0, c.state.live.aheadSec, 0.0001)
        c.send(ExIntent.SetAdvanceSecs(9999))
        assertEquals(600, c.state.live.leadSecs)

        // 复制不改状态；停止清会话但保留开关与提前量
        c.send(ExIntent.LiveCopy)
        assertTrue(c.state.live.on)
        c.send(ExIntent.LiveStop)
        assertFalse(c.state.live.on)
        assertFalse(c.state.live.visible)
        assertTrue(c.state.live.lines.isEmpty())
        assertEquals("", c.state.live.text)
        assertNull(c.state.live.episodeId)
        assertEquals(600, c.state.live.leadSecs)
        assertTrue(c.state.live.moduleOn)

        // 再开启 → 换到另一集：自动静默停止（保留提前量，不开着跑）
        c.send(ExIntent.LiveToggle)
        assertTrue(c.state.live.on)
        c.send(ExIntent.PlayEpisode("ep-1"))
        assertEquals("ep-1", c.state.nowPlayingId)
        assertFalse(c.state.live.on)
        assertNull(c.state.live.episodeId)
        assertTrue(c.state.live.lines.isEmpty())
        assertEquals(600, c.state.live.leadSecs)

        // 模块关闭：同时静默停止，且开关关闭时 LiveToggle 无效；重开后恢复
        c.send(ExIntent.LiveToggle)
        assertTrue(c.state.live.on)
        c.send(ExIntent.SetModuleLiveAsr(false))
        assertFalse(c.state.live.moduleOn)
        assertFalse(c.state.live.on)
        c.send(ExIntent.LiveToggle)
        assertFalse(c.state.live.on)
        c.send(ExIntent.SetModuleLiveAsr(true))
        assertTrue(c.state.live.moduleOn)
        c.send(ExIntent.LiveToggle)
        assertTrue(c.state.live.on)
        assertTrue(c.state.live.here(c.state.nowPlayingId))
    }

    @Test
    fun demo_radio_live_asr_targets_station_stream_and_stops_on_media_switch() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenRadio)
        assertNull(c.state.radioLiveId)
        c.send(ExIntent.PlayStation("demo-fip"))
        assertEquals("radio:demo-fip", c.state.radioLiveId)
        assertTrue(c.state.isPlaying)
        // 同台再点 = 暂停；暂停时开实时识别 → 先起播电台，会话挂在电台媒体 id 上，跟随直播、无提前量
        c.send(ExIntent.PlayStation("demo-fip"))
        assertFalse(c.state.isPlaying)
        c.send(ExIntent.LiveToggle)
        val live = c.state.live
        assertTrue(c.state.isPlaying)
        assertTrue(live.on)
        assertTrue(live.stream)
        assertFalse(live.err)
        assertEquals("radio:demo-fip", live.episodeId)
        assertTrue(live.here("radio:demo-fip"))
        assertFalse(live.here("ep-0"))
        assertEquals(3, live.lines.size)
        assertEquals(0.0, live.aheadSec, 0.0001)
        assertEquals(live.lines.last().text, live.text)
        assertTrue(live.lines.zipWithNext().all { (a, b) -> a.atSec < b.atSec })

        // 再点入口 = 停止（保留模块开关）
        c.send(ExIntent.LiveToggle)
        assertFalse(c.state.live.on)
        assertNull(c.state.live.episodeId)
        assertTrue(c.state.live.moduleOn)

        // 再开 → 换台：旧会话静默停止，radioLiveId 随活动台更新
        c.send(ExIntent.LiveToggle)
        assertTrue(c.state.live.on)
        c.send(ExIntent.PlayStation("demo-bbc"))
        assertEquals("radio:demo-bbc", c.state.radioLiveId)
        assertFalse(c.state.live.on)
        assertNull(c.state.live.episodeId)

        // 再开 → 点播单集：直播会话静默停止，活动台退出（对齐 RadioController.stopSession）
        c.send(ExIntent.LiveToggle)
        assertTrue(c.state.live.on)
        assertEquals("radio:demo-bbc", c.state.live.episodeId)
        c.send(ExIntent.PlayEpisode("ep-1"))
        assertFalse(c.state.live.on)
        assertNull(c.state.live.episodeId)
        assertNull(c.state.radioOnAir)
        assertNull(c.state.radioLiveId)
        assertTrue(c.state.radioStations.none { it.isLive })

        // 没有活动台时 LiveToggle 回到单集：会话挂在当前集上（非直播流）
        c.send(ExIntent.LiveToggle)
        assertEquals("ep-1", c.state.live.episodeId)
        assertFalse(c.state.live.stream)
        assertFalse(c.state.live.here("radio:demo-bbc"))

        // 停止后点台再开：LiveToggle 指向电台直播流
        c.send(ExIntent.LiveStop)
        c.send(ExIntent.OpenRadio)
        c.send(ExIntent.PlayStation("demo-kexp"))
        c.send(ExIntent.LiveToggle)
        assertEquals("radio:demo-kexp", c.state.live.episodeId)
        assertTrue(c.state.live.stream)
        assertTrue(c.state.isPlaying)

        // 停止后关模块：入口不再开启
        c.send(ExIntent.LiveStop)
        c.send(ExIntent.SetModuleLiveAsr(false))
        c.send(ExIntent.LiveToggle)
        assertFalse(c.state.live.on)
        assertFalse(c.state.live.visible)
    }

    /* ------------------------------------------------------------ 查词 */

    @Test
    fun demo_word_lookup_covers_mode_tap_save_update_known_remove_and_reset() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        assertFalse(c.state.trLookup)
        assertNull(c.state.word)

        // 查词模式开 / 关
        c.send(ExIntent.SetTrLookup(true))
        assertTrue(c.state.trLookup)

        // 点词：打开查词卡（未收录 → existingKnown=null、saved=false、无已存释义；带词形提示；预览可用 AI）
        val line = c.state.transcript.first()
        val word = ExpressiveMapping.wordAt(line.en, 1)!!
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals(ExSheet.Word, c.state.sheet)
        val fresh = c.state.word!!
        assertEquals(word, fresh.word)
        assertEquals("ep-0", fresh.episodeId)
        assertEquals(line.en, fresh.sentenceEn)
        assertEquals(line.zh, fresh.sentenceZh)
        assertEquals(line.startSec, fresh.startSec, 0.0001)
        assertNull(fresh.existingKnown)
        assertFalse(fresh.saved)
        assertEquals("", fresh.existingMeaning)
        assertEquals(VocabStore.fallbackMeaning(word), fresh.hint)
        assertTrue(fresh.aiConfigured)

        // 保存 → 关闭浮层；再点：已收录（学习中）带已存释义
        c.send(ExIntent.SaveWord(word, "ep-0", line.en, line.startSec, " 第一版释义 "))
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.word)
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals(false, c.state.word!!.existingKnown)
        assertTrue(c.state.word!!.saved)
        assertEquals("第一版释义", c.state.word!!.existingMeaning)

        // 标为已掌握 → 关闭；再点：已掌握
        c.send(ExIntent.ToggleWordKnown(word))
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.word)
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals(true, c.state.word!!.existingKnown)

        // 三态切换（对齐 Windows）：已忽略 → 面板不关、状态即时刷新；再切回已掌握
        c.send(ExIntent.SetWordStatus(word, VocabStatus.Ignored))
        assertEquals(ExSheet.Word, c.state.sheet)
        assertEquals(false, c.state.word!!.existingKnown)
        assertTrue(c.state.word!!.existingIgnored)
        assertEquals(VocabStatus.Ignored, c.state.word!!.existingStatus)
        assertTrue(c.state.vocab.first { it.word == word }.ignored)
        c.send(ExIntent.SetWordStatus(word, VocabStatus.Known))
        assertEquals(ExSheet.Word, c.state.sheet)
        assertEquals(true, c.state.word!!.existingKnown)
        assertFalse(c.state.word!!.existingIgnored)
        assertEquals(VocabStatus.Known, c.state.word!!.existingStatus)

        // 更新释义：保留已掌握状态；空释义不覆盖旧释义
        c.send(ExIntent.SaveWord(word, "ep-0", line.en, line.startSec, "第二版释义"))
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals("第二版释义", c.state.word!!.existingMeaning)
        assertEquals(true, c.state.word!!.existingKnown)
        c.send(ExIntent.SaveWord(word, "ep-0", line.en, line.startSec, "   "))
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals("第二版释义", c.state.word!!.existingMeaning)

        // 改回学习中
        c.send(ExIntent.ToggleWordKnown(word))
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertEquals(false, c.state.word!!.existingKnown)

        // 移出生词本：再点回到未收录
        c.send(ExIntent.RemoveWord(word))
        assertEquals(ExSheet.None, c.state.sheet)
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        assertNull(c.state.word!!.existingKnown)
        assertEquals("", c.state.word!!.existingMeaning)

        // 关闭查词卡：CloseWord 与系统返回都收起浮层并清空目标
        c.send(ExIntent.CloseWord)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.word)
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        c.send(ExIntent.Back)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.word)
        assertEquals(ExView.Transcript, c.state.view)
        assertTrue(c.state.trLookup)

        // 离开文字稿 / 换集：查词模式自动退出
        c.send(ExIntent.CloseTranscript)
        assertFalse(c.state.trLookup)
        c.send(ExIntent.OpenTranscript)
        c.send(ExIntent.SetTrLookup(true))
        c.send(ExIntent.WordTap(word, "ep-0", line.en, line.zh, line.startSec))
        c.send(ExIntent.PlayEpisode("ep-1"))
        assertEquals("ep-1", c.state.nowPlayingId)
        assertFalse(c.state.trLookup)
        assertNull(c.state.word)
        assertEquals(ExSheet.None, c.state.sheet)
    }

    /* ------------------------------------------------------------ 分享面板 */

    @Test
    fun demo_share_sheet_covers_open_position_links_close_and_row_actions() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertNull(c.state.share)
        assertNull(c.state.shareId)

        // 在播单集：位置取当前进度（125 秒 → 2:05），链接与带时间戳链接走 ShareRules
        c.send(ExIntent.PlayEpisode("ep-0"))
        c.send(ExIntent.Seek(125_000L))
        c.send(ExIntent.ShareEpisode("ep-0"))
        assertEquals(ExSheet.Share, c.state.sheet)
        assertEquals("ep-0", c.state.shareId)
        val ep = c.state.episode("ep-0")!!
        val sh = c.state.share!!
        assertEquals("ep-0", sh.episodeId)
        assertEquals("${ep.episode.title} — ${ep.show.name}", sh.title)
        assertEquals("2:05", sh.stamp)
        assertEquals(125, sh.positionSec)
        val link = ShareRules.episodeLink(ep.episode, ep.show)
        assertEquals(link, sh.link)
        assertEquals(ExpressiveMapping.shareShort(link), sh.linkShort)
        assertEquals(ShareRules.linkAt(ep.episode, ep.show, 125), sh.atLink)
        assertEquals(ExpressiveMapping.shareShort(sh.atLink), sh.atLinkShort)

        // 系统返回收起面板并清目标
        c.send(ExIntent.Back)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)
        assertNull(c.state.shareId)

        // 不在播的单集：位置 0（0:00），分享卡保留面板
        c.send(ExIntent.ShareEpisode("ep-1"))
        assertEquals("0:00", c.state.share!!.stamp)
        assertEquals(0, c.state.share!!.positionSec)
        c.send(ExIntent.ShareCard)
        assertEquals(ExSheet.Share, c.state.sheet)

        // 复制链接 / 复制时间戳链接 / 系统分享：各自收起并清目标
        c.send(ExIntent.ShareCopyLink)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)
        c.send(ExIntent.ShareEpisode("ep-0"))
        c.send(ExIntent.ShareCopyAt)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)
        c.send(ExIntent.ShareEpisode("ep-0"))
        c.send(ExIntent.ShareSystem)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)

        // 点遮罩关闭（CloseSheet）同样清目标；不存在的单集不打开面板
        c.send(ExIntent.ShareEpisode("ep-0"))
        c.send(ExIntent.CloseSheet)
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)
        assertNull(c.state.shareId)
        c.send(ExIntent.ShareEpisode("nope"))
        assertEquals(ExSheet.None, c.state.sheet)
        assertNull(c.state.share)
    }

    /* ------------------------------------------------------------ 搜索页（预览替身，对齐经典 SearchOverlay） */

    @Test
    fun demo_search_flow_matches_classic_search_overlay() {
        val c = ExpressiveDemoController(systemDark = { true })
        assertEquals(listOf("剧本", "排练", "地铁图"), c.state.searchRecent)

        // 打开搜索：清空上次关键词、范围回「全部」；空词时本地 / 在线命中都为空，推荐词过滤掉已在最近里的词
        c.send(ExIntent.OpenSearch)
        assertEquals(ExView.Search, c.state.view)
        assertEquals("", c.state.searchQuery)
        assertEquals(ExSearchScope.All, c.state.searchScope)
        assertEquals(listOf("记忆", "算法"), c.state.searchTries)
        assertTrue(c.state.searchShows.isEmpty())
        assertTrue(c.state.searchEpisodeHits!!.isEmpty())
        assertTrue(c.state.searchStations.isEmpty())
        assertTrue(c.state.searchOnlineHits.isEmpty())

        // 提交搜索：裁剪空白、记录最近（前置去重）、立即对齐在线检索、范围回「全部」
        c.send(ExIntent.SearchScope(ExSearchScope.Radio))
        assertEquals(ExSearchScope.Radio, c.state.searchScope)
        c.send(ExIntent.SubmitSearch("  Light  "))
        assertEquals("Light", c.state.searchQuery)
        assertEquals(ExSearchScope.All, c.state.searchScope)
        assertEquals(listOf("Light", "剧本", "排练", "地铁图"), c.state.searchRecent)
        assertTrue(c.state.searchOnlineMatched)
        assertFalse(c.state.searchOnlineWaiting)
        assertEquals(listOf("Light · 慢速电台", "关于「Light」的一切"), c.state.searchOnlineHits.map { it.name })
        assertFalse(c.state.searchOnlineHits[0].subscribed)
        // 本地命中：单集按标题；节目 / 电台无匹配
        assertEquals(listOf("ep-1"), c.state.searchEpisodeHits!!.map { it.id })
        assertTrue(c.state.searchShows.isEmpty())
        assertTrue(c.state.searchStations.isEmpty())
        // 空词提交无效：不写入最近搜索
        c.send(ExIntent.SubmitSearch("   "))
        assertEquals("Light", c.state.searchQuery)
        assertEquals(listOf("Light", "剧本", "排练", "地铁图"), c.state.searchRecent)

        // 节目命中：名称 + 「主播 · 分类」
        c.send(ExIntent.SubmitSearch("Rest"))
        assertEquals(listOf("rest"), c.state.searchShows.map { it.id })
        assertEquals("Goalhanger · 历史", c.state.searchShows[0].meta)
        // 电台命中：目录按名称 / 副信息
        c.send(ExIntent.SubmitSearch("Radio"))
        assertEquals(listOf("demo-r4", "demo-test"), c.state.searchStations.map { it.id })

        // 最近搜索：重复词前置去重、最多 8 条；被挤出的词回到「试试搜索」
        c.send(ExIntent.SubmitSearch("Rest"))
        assertEquals(listOf("Rest", "Radio", "Light", "剧本", "排练", "地铁图"), c.state.searchRecent)
        listOf("q1", "q2", "q3", "q4").forEach { c.send(ExIntent.SubmitSearch(it)) }
        assertEquals(listOf("q4", "q3", "q2", "q1", "Rest", "Radio", "Light", "剧本"), c.state.searchRecent)
        assertEquals(listOf("排练", "地铁图", "记忆", "算法"), c.state.searchTries)
        // 删除单条最近记录：不动当前关键词、不触发重新检索；被挤出的词（排练 / 地铁图）已在推荐词里
        c.send(ExIntent.DeleteRecentSearch("剧本"))
        assertEquals(7, c.state.searchRecent.size)
        assertFalse("剧本" in c.state.searchRecent)
        assertTrue("剧本" in c.state.searchTries)
        assertTrue("排练" in c.state.searchTries && "地铁图" in c.state.searchTries)
        assertEquals("q4", c.state.searchQuery)
        c.send(ExIntent.SubmitSearch("算法"))
        assertEquals(listOf("算法", "q4", "q3", "q2", "q1"), c.state.searchRecent.take(5))
        assertEquals("算法", c.state.searchQuery)
        assertTrue(c.state.searchOnlineMatched)
        assertTrue(c.state.searchOnlineWaiting.not())

        // 输入停顿后的在线检索（不写最近搜索）：对齐后出现两条在线命中
        c.send(ExIntent.SetSearchQuery("设计"))
        assertFalse(c.state.searchOnlineMatched)
        assertTrue(c.state.searchOnlineWaiting)
        assertTrue(c.state.searchOnlineHits.isEmpty())
        c.send(ExIntent.SearchOnline("设计"))
        assertTrue(c.state.searchOnlineMatched)
        assertFalse(c.state.searchOnlineWaiting)
        assertEquals(listOf("设计 · 慢速电台", "关于「设计」的一切"), c.state.searchOnlineHits.map { it.name })
        assertEquals("算法", c.state.searchRecent.first())

        // 订阅在线命中：只订不退；非法 / 不对齐的命中忽略
        c.send(ExIntent.SubscribeOnline("demo-online:slow"))
        assertTrue(c.state.searchOnlineHits[0].subscribed)
        assertFalse(c.state.searchOnlineHits[1].subscribed)
        c.send(ExIntent.SubscribeOnline("demo-online:nope"))
        assertTrue(c.state.searchOnlineHits[0].subscribed)
        c.send(ExIntent.SubscribeOnline("demo-online:slow"))
        assertEquals(listOf(true, false), c.state.searchOnlineHits.map { it.subscribed })

        // 退出搜索：搜索派生（本地三类命中 / 在线命中 / 在线已发关键词）全部清空
        c.send(ExIntent.Back)
        assertEquals(ExView.Home, c.state.view)
        assertTrue(c.state.searchShows.isEmpty())
        assertTrue(c.state.searchStations.isEmpty())
        assertTrue(c.state.searchOnlineHits.isEmpty())
        assertEquals("", c.state.searchOnlineQuery)
        assertTrue(c.state.searchEpisodeHits == null)
    }

    @Test
    fun demo_dock_menu_open_close_back_and_menu_actions() {
        val c = ExpressiveDemoController(systemDark = { true })
        // 长按菜单打开；返回键先收起菜单、不切页；关闭意图同样收起
        c.send(ExIntent.OpenDockMenu(ExDockMenu.Library))
        assertEquals(ExDockMenu.Library, c.state.dockMenu)
        c.send(ExIntent.Back)
        assertNull(c.state.dockMenu)
        assertEquals(ExView.Home, c.state.view)
        c.send(ExIntent.OpenDockMenu(ExDockMenu.Radio))
        c.send(ExIntent.CloseDockMenu)
        assertNull(c.state.dockMenu)

        // 搜索菜单「清空最近搜索」：最近搜索清空，推荐词恢复为完整清单（去重不再扣掉最近的词）
        c.send(ExIntent.OpenSearch)
        c.send(ExIntent.SubmitSearch("Light"))
        assertEquals(listOf("Light", "剧本", "排练", "地铁图"), c.state.searchRecent)
        c.send(ExIntent.OpenDockMenu(ExDockMenu.Search))
        c.send(ExIntent.ClearRecentSearch)
        assertTrue(c.state.searchRecent.isEmpty())
        assertEquals(ExpressiveMapping.SEARCH_TRIES, c.state.searchTries)

        // 菜单「排行榜」：从任意页（含长按菜单）都切到发现页并打开榜单浮层、顺手收起菜单
        c.send(ExIntent.OpenDockMenu(ExDockMenu.Radio))
        c.send(ExIntent.OpenChart)
        assertEquals(ExView.Discover, c.state.view)
        assertNull(c.state.dockMenu)
        assertTrue(c.state.chartOpen)
        assertTrue(c.state.chartEntries.isNotEmpty())

        // 菜单「看文字稿」：非播放页进入文字稿，返回回到原页（发现页）
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ExView.Discover, c.state.trReturn)
        c.send(ExIntent.CloseTranscript)
        assertEquals(ExView.Discover, c.state.view)

        // 从播放页看文字稿：返回仍回播放页（既有行为不变）
        c.send(ExIntent.PlayEpisode("ep-1", openPlayer = true))
        assertEquals(ExView.Player, c.state.view)
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExView.Transcript, c.state.view)
        assertEquals(ExView.Player, c.state.trReturn)
        c.send(ExIntent.CloseTranscript)
        assertEquals(ExView.Player, c.state.view)
    }

    @Test
    fun demo_transcript_tabs_and_vocab_book_round_trip() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExTrTab.Text, c.state.trTab)

        // 切到「生词」分段：预览生词本倒序（最新加入在前），含释义 / 状态 / 语境句
        c.send(ExIntent.SetTrTab(ExTrTab.Vocab))
        assertEquals(ExTrTab.Vocab, c.state.trTab)
        assertEquals(listOf("resonance", "curiosity"), c.state.vocab.map { it.word })
        assertEquals("共鸣；回声", c.state.vocab[0].meaning)
        assertFalse(c.state.vocab[0].known)
        assertTrue(c.state.vocab[1].known)
        assertTrue(c.state.vocab[0].context.isNotBlank())

        // 生词本管理：切换已掌握 / 移除
        c.send(ExIntent.ToggleWordKnown("resonance"))
        assertTrue(c.state.vocab.first { it.word == "resonance" }.known)
        c.send(ExIntent.SetWordStatus("resonance", VocabStatus.Ignored))
        val ignored = c.state.vocab.first { it.word == "resonance" }
        assertTrue(ignored.ignored)
        assertFalse(ignored.known)
        assertEquals(VocabStatus.Ignored, ignored.status)
        c.send(ExIntent.ToggleWordKnown("resonance"))
        val restored = c.state.vocab.first { it.word == "resonance" }
        assertFalse(restored.ignored)
        // Toggle 是 known 布尔取反：从已忽略（known=false）切回已掌握。
        assertTrue(restored.known)
        c.send(ExIntent.RemoveWord("resonance"))
        assertEquals(listOf("curiosity"), c.state.vocab.map { it.word })

        // 查词卡保存新词：写进生词本并排到最前（带语境句）
        c.send(ExIntent.SaveWord(word = "Plates", episodeId = "ep-0", context = "Two plates, one dishwasher.", startSec = 12.0, meaning = "盘子"))
        assertEquals("Plates", c.state.vocab.first().word)
        assertEquals("盘子", c.state.vocab.first().meaning)
        assertEquals("Two plates, one dishwasher.", c.state.vocab.first().context)
        assertEquals(2, c.state.vocab.size)

        // 切到非文字稿分段：收起本集内查找
        c.send(ExIntent.OpenTrSearch)
        assertTrue(c.state.trSearchOpen)
        c.send(ExIntent.SetTrTab(ExTrTab.Marks))
        assertEquals(ExTrTab.Marks, c.state.trTab)
        assertFalse(c.state.trSearchOpen)

        // 章节分段读当前集章节（演示首集四章）
        c.send(ExIntent.SetTrTab(ExTrTab.Series))
        assertEquals(listOf("开场", "两位临床心理学家", "受伤之后", "盘子与洗碗机"), c.state.chapters.map { it.title })

        // 离开字幕页回到首页：分段回到文字稿；生词保留供首页「复习生词」卡片/浮层使用，再次进入仍是文字稿
        c.send(ExIntent.CloseTranscript)
        assertEquals(ExTrTab.Text, c.state.trTab)
        assertEquals(2, c.state.vocab.size)
        c.send(ExIntent.OpenTranscript)
        assertEquals(ExTrTab.Text, c.state.trTab)
        assertEquals(2, c.state.vocab.size)
    }

    private fun argb(c: Color): Long {
        val r = (c.red * 255f + 0.5f).toInt().toLong()
        val g = (c.green * 255f + 0.5f).toInt().toLong()
        val b = (c.blue * 255f + 0.5f).toInt().toLong()
        return (r shl 16) or (g shl 8) or b
    }
}