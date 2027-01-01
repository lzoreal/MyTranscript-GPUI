package com.myt.cover.theme.expressive

import com.myt.cover.AppViewModel
import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyrics
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioProgram
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioStation
import java.time.ZonedDateTime
import com.myt.cover.model.Alternate
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Person
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.WordTime
import com.myt.cover.playback.DayEpisodeUse
import com.myt.cover.playback.LastPlayed
import com.myt.cover.playback.ListenDayBar
import com.myt.cover.playback.ListenMonthCard
import com.myt.cover.playback.ListenOverview
import com.myt.cover.playback.ListeningSummary
import com.myt.cover.playback.LiveLine
import com.myt.cover.playback.ShowListening
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.TAG_AD
import com.myt.cover.reader.TAG_FILLER
import com.myt.cover.reader.TAG_PROMO
import com.myt.cover.reader.VocabItem
import com.myt.cover.reader.VocabStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 迁移映射层守门：领域模型 → 表现力主题状态的纯函数必须与 App 真实语义一致。 */
class ExpressiveMappingTest {

    private fun show(id: String, unread: Int = 0) = Show(
        id = id, slug = id, name = "节目 $id", host = "主播", freq = "每周一", cat = "科技",
        c1 = 0xFF164244, c2 = 0xFF082021, mono = "S$id", unread = unread,
    )

    private fun episode(id: String, showId: String, title: String = "第 $id 集", dur: Int = 600) = Episode(
        id = id, showId = showId, title = title, dateLabel = "2026/11/13",
        durationSec = dur, audioUrl = "https://example.invalid/$id.mp3",
        chapters = listOf(Chapter("开场", 0)),
    )

    /* ------------------------------------------------------------ 期号标签 */

    @Test
    fun episode_number_label_reads_hash_episode_and_leading_number_only() {
        assertEquals("#269", ExpressiveMapping.episodeNumberLabel("269. 为什么我们记不住名字"))
        assertEquals("#312", ExpressiveMapping.episodeNumberLabel("Episode 312: The Arrogance of Memory"))
        assertEquals("#714", ExpressiveMapping.episodeNumberLabel("#714 一个关于噪声的故事"))
        assertEquals("", ExpressiveMapping.episodeNumberLabel("第 7 期不算期号")) // 无匹配 → 空串，不误判
        assertEquals("", ExpressiveMapping.episodeNumberLabel("12345. 超出四位，不当作期号"))
        assertEquals("", ExpressiveMapping.episodeNumberLabel("没有编号的标题"))
        // 多命中取标题里最先出现的那个
        assertEquals("#12", ExpressiveMapping.episodeNumberLabel("Episode 34 与 #12"))
    }

    /* ------------------------------------------------------------ 条目映射 */

    @Test
    fun to_ex_episode_projects_real_fields_without_copying_them() {
        val sh = show("aspiring")
        val ep = episode("e1", "aspiring", title = "269. 测试单集", dur = 1830)
        val mapped = ExpressiveMapping.toExEpisode(sh, ep, isFavorite = true, isDownloaded = false, isNew = true)
        assertEquals("e1", mapped.id)
        assertEquals("#269", mapped.numberLabel)
        assertTrue(mapped.isNew)
        assertTrue(mapped.isFavorite)
        assertFalse(mapped.isDownloaded)
        assertEquals(1830_000L, mapped.durationMs)
        // 业务字段直接复用领域对象，不在主题里复制第二份
        assertTrue(mapped.episode === ep)
        assertTrue(mapped.show === sh)
        assertEquals(ep.chapters, mapped.chapters)

        // 缺省 isNew=false：不再读取静态 Show.unread 种子字段
        val stale = show("aspiring", unread = 9)
        val plain = ExpressiveMapping.toExEpisode(stale, ep, isFavorite = false, isDownloaded = true)
        assertFalse(plain.isNew)
        assertTrue(plain.isDownloaded)
    }

    @Test
    fun episodes_preserve_catalog_order_and_join_favorites_downloads_new_ids() {
        val shows = listOf(show("a"), show("b"), show("c"))
        val byShow = mapOf(
            "a" to listOf(episode("a1", "a"), episode("a2", "a")),
            "b" to listOf(episode("b1", "b")),
            "c" to emptyList(),
        )
        val list = ExpressiveMapping.episodes(
            shows = shows,
            episodesOf = { byShow.getValue(it) },
            favorites = setOf("a2", "b1"),
            downloaded = setOf("a1"),
            newIds = setOf("a1", "b1", "不存在的集"),
        )
        assertEquals(listOf("a1", "a2", "b1"), list.map { it.id })
        assertEquals("a", list[0].show.id)
        assertTrue(list[0].isNew && list[0].isDownloaded && !list[0].isFavorite)
        assertFalse(list[1].isNew || list[1].isDownloaded)
        assertTrue(list[1].isFavorite)
        assertTrue(list[2].isNew && list[2].isFavorite && !list[2].isDownloaded)
        // 空节目不产生任何条目
        assertTrue(list.none { it.show.id == "c" })
        // newIds 缺省 → 没有任何「新单集」
        assertTrue(ExpressiveMapping.episodes(shows, { byShow.getValue(it) }, emptySet(), emptySet()).none { it.isNew })
    }

    @Test
    fun mapped_episodes_drive_home_filter_counts() {
        val shows = listOf(show("a"), show("b"))
        val byShow = mapOf(
            "a" to listOf(episode("a1", "a"), episode("a2", "a")),
            "b" to listOf(episode("b1", "b")),
        )
        val state = ExUiState(
            episodes = ExpressiveMapping.episodes(
                shows, { byShow.getValue(it) }, favorites = setOf("b1"), downloaded = setOf("a2"), newIds = setOf("a1"),
            ),
        )
        assertEquals(3, state.count(ExHomeFilter.All))
        assertEquals(1, state.count(ExHomeFilter.New))
        assertEquals(1, state.count(ExHomeFilter.Favorites))
        assertEquals(1, state.count(ExHomeFilter.Downloaded))
        assertEquals(listOf("a1"), state.copy(homeFilter = ExHomeFilter.New).homeEpisodes.map { it.id })
        assertEquals(listOf("b1"), state.copy(homeFilter = ExHomeFilter.Favorites).homeEpisodes.map { it.id })
        assertEquals(listOf("a2"), state.copy(homeFilter = ExHomeFilter.Downloaded).homeEpisodes.map { it.id })
    }

    /* ------------------------------------------------------------ 睡眠 / 倍速档位 */

    @Test
    fun sleep_label_covers_every_real_app_sleep_key() {
        assertEquals("15 分钟", ExpressiveMapping.sleepLabelFromKey("15"))
        assertEquals("30 分钟", ExpressiveMapping.sleepLabelFromKey("30"))
        assertEquals("1 小时", ExpressiveMapping.sleepLabelFromKey("60"))
        assertEquals("播完本集", ExpressiveMapping.sleepLabelFromKey("end"))
        assertNull(ExpressiveMapping.sleepLabelFromKey("off"))
        assertNull(ExpressiveMapping.sleepLabelFromKey(""))
        assertNull(ExpressiveMapping.sleepLabelFromKey("bogus"))
    }

    @Test
    fun next_sleep_cycles_all_app_keys_off_15_30_60_end_and_folds_unknown_to_off() {
        assertEquals("15", ExpressiveMapping.nextSleepKey("off"))
        assertEquals("15", ExpressiveMapping.nextSleepKey(""))
        assertEquals("30", ExpressiveMapping.nextSleepKey("15"))
        assertEquals("60", ExpressiveMapping.nextSleepKey("30"))
        assertEquals("end", ExpressiveMapping.nextSleepKey("60"))
        assertEquals("off", ExpressiveMapping.nextSleepKey("end"))
        assertEquals("off", ExpressiveMapping.nextSleepKey("bogus"))
        // 走一整圈（5 档）回到原点
        var key = "off"
        repeat(5) { key = ExpressiveMapping.nextSleepKey(key) }
        assertEquals("off", key)
    }

    @Test
    fun queue_neighbor_walks_manual_queue_and_skips_unplayable_entries() {
        val ids = listOf("a", "b", "c", "d")
        val playable = setOf("a", "c", "d") // b 无音频
        // 正向：b 跳过 → c；c → d；d 到头 → null
        assertEquals("c", ExpressiveMapping.queueNeighbor(ids, "a", 1) { it in playable })
        assertEquals("d", ExpressiveMapping.queueNeighbor(ids, "c", 1) { it in playable })
        assertNull(ExpressiveMapping.queueNeighbor(ids, "d", 1) { it in playable })
        // 反向：d 跳过 b → c；a 到队首 → null
        assertEquals("c", ExpressiveMapping.queueNeighbor(ids, "d", -1) { it in playable })
        assertNull(ExpressiveMapping.queueNeighbor(ids, "a", -1) { it in playable })
        // 当前集不在队列 / 当前集为空 / 步长为 0 → null（调用方退回本节目内切集）
        assertNull(ExpressiveMapping.queueNeighbor(ids, "x", 1))
        assertNull(ExpressiveMapping.queueNeighbor(ids, null, 1))
        assertNull(ExpressiveMapping.queueNeighbor(ids, "a", 0))
        assertNull(ExpressiveMapping.queueNeighbor(emptyList(), "a", 1))
        // 队列里重复出现当前集时不会被当成下一集
        assertEquals("b", ExpressiveMapping.queueNeighbor(listOf("a", "a", "b"), "a", 1))
        // 默认 playable 全部可播
        assertEquals("b", ExpressiveMapping.queueNeighbor(ids, "a", 1))
    }

    @Test
    fun next_speed_cycles_through_the_app_speed_options() {
        val options = AppViewModel.SPEED_OPTIONS
        // 0.5×–3.0× 以 0.1 步进（5..30 / 10），覆盖播客常用慢速与 3 倍速。
        assertEquals((5..30).map { it / 10f }, options)
        var s = 1.0f
        val seen = mutableListOf(s)
        repeat(options.size) { s = ExpressiveMapping.nextSpeedIn(options, s); seen += s }
        assertEquals(1.0f, seen.first())
        assertEquals(1.1f, seen[1])
        assertEquals(3.0f, seen[20])
        assertEquals(0.5f, seen[21])
        assertEquals(1.0f, seen[options.size])
        // 浮点误差容差内仍命中当前档
        assertEquals(1.1f, ExpressiveMapping.nextSpeedIn(options, 1.0001f), 0f)
        // 不在档位表里的当前值（如旧版本存下的 1.25）回落到第一档
        assertEquals(0.5f, ExpressiveMapping.nextSpeedIn(options, 1.25f), 0f)
        // 空表原样返回，不抛异常
        assertEquals(1.5f, ExpressiveMapping.nextSpeedIn(emptyList(), 1.5f), 0f)
    }

    /* ------------------------------------------------------------ 文字稿 */

    @Test
    fun transcript_keeps_text_timings_words_and_leaves_missing_pinyin_empty() {
        val words = listOf(WordTime("Hello", 1.0, 1.4), WordTime("world", 1.4, 1.9))
        val raw = listOf(
            TranscriptLine(0, 0.0, 1.5, "Intro line", "开场白", emptyList()),
            TranscriptLine(1, 1.5, 3.25, "Hello world", "", words),
        )
        val mapped = ExpressiveMapping.transcript(raw)
        assertEquals(2, mapped.size)
        assertEquals(0.0, mapped[0].startSec, 0.0)
        assertEquals("开场白", mapped[0].zh)
        assertEquals("", mapped[0].ro) // 领域模型没有拼音字段 → UI 自动不渲染该行
        assertEquals(3.25, mapped[1].endSec, 0.0)
        assertEquals("Hello world", mapped[1].en)
        assertEquals(1500L, mapped[1].startMs) // 1.5s = 1500ms
        assertEquals(words, mapped[1].words)
        assertTrue(ExpressiveMapping.transcript(emptyList()).isEmpty())

        // 挂到当前集后，当前句下标跟随播放位置
        val sh = show("a")
        val ep = episode("a1", "a", dur = 10)
        val state = ExUiState(
            episodes = listOf(
                ExEpisode(show = sh, episode = ep, transcript = mapped),
            ),
            nowPlayingId = "a1",
            positionMs = 2000L,
        )
        assertEquals(1, state.currentLine)
        assertEquals(mapped, state.transcript)
        assertEquals(0, state.copy(positionMs = 500L).currentLine) // 还没到第二句起点
        assertEquals("文字稿为空的另一集不携带旧集的稿", emptyList<ExTranscriptLine>(), state.copy(nowPlayingId = null).transcript)
    }

    /* ------------------------------------------------------------ 收听历史 */

    @Test
    fun history_mapping_marks_finished_and_keeps_log_only_entries() {
        val sh = show("a")
        val ep = episode("a1", "a", title = "目录里的标题", dur = 600)
        val entries = listOf(
            // 距结尾恰好 15s → 已听完；在库的集挂上 ExEpisode，节目名取目录、标题取日志
            LastPlayed("a1", "日志标题", "a", "旧节目名", positionMs = 585_000L, durationMs = 600_000L, atMs = 4L),
            // 目录里已没有的集：不给 ExEpisode（不可点），标题/节目名回落日志
            LastPlayed("gone", "日志标题", "x", "日志节目名", positionMs = 125_000L, durationMs = 600_000L, atMs = 3L),
            // 差 1ms 到「听完」阈值 → 仍在听；日志标题为空时回落目录标题
            LastPlayed("a1", " ", "a", "", positionMs = 584_999L, durationMs = 600_000L, atMs = 2L),
            // 时长未知（0）→ 不算听完；位置 0
            LastPlayed("a1", "日志标题", "a", "", positionMs = 0L, durationMs = 0L, atMs = 1L),
        )
        val mapped = ExpressiveMapping.history(
            entries = entries,
            episodeOf = { id -> if (id == "a1") ep else null },
            showOf = { id -> if (id == "a") sh else null },
            favorites = setOf("a1"),
            downloaded = emptySet(),
        )
        assertEquals(listOf("a1", "gone", "a1", "a1"), mapped.map { it.id }) // 保持日志顺序
        assertEquals(listOf(true, false, false, false), mapped.map { it.finished })
        assertEquals(listOf(585_000L, 125_000L, 584_999L, 0L), mapped.map { it.positionMs })

        val first = mapped[0]
        assertEquals("日志标题", first.title)
        assertEquals("节目 a", first.showName) // 目录里的节目名优先
        assertEquals("a1", first.episode?.id)
        assertEquals(sh, first.episode?.show)
        assertTrue(first.episode?.isFavorite == true)
        assertFalse(first.episode?.isDownloaded == true)

        val gone = mapped[1]
        assertNull(gone.episode)
        assertEquals("日志标题", gone.title)
        assertEquals("日志节目名", gone.showName)

        assertEquals("目录里的标题", mapped[2].title) // 日志标题空白 → 回落目录标题
        assertEquals("节目 a", mapped[2].showName) // 日志节目名空白 → 回落目录
        assertTrue(ExpressiveMapping.history(emptyList(), { null }, { null }, emptySet(), emptySet()).isEmpty())
    }

    /* ------------------------------------------------------------ 收件箱 */

    @Test
    fun inbox_mapping_marks_unread_from_read_ids_and_keeps_order() {
        val a = show("a")
        val b = show("b")
        val ea = episode("a1", "a", title = "A 节目最新一集", dur = 1000)
        val eb = episode("b1", "b", title = "B 节目最新一集", dur = 2000)
        val list = ExpressiveMapping.inbox(
            items = listOf(eb to b, ea to a),
            readIds = setOf("b1"),
            favorites = setOf("a1"),
            downloaded = emptySet(),
        )
        assertEquals(listOf("b1", "a1"), list.map { it.episode.id }) // 保留 VM 顺序
        assertEquals(listOf(false, true), list.map { it.unread }) // b1 已读、a1 未读
        // 主题条目的其它字段照常来自领域模型
        val first = list[1].episode
        assertEquals("A 节目最新一集", first.episode.title)
        assertEquals("a", first.show.id) // show 挂在条目上
        assertTrue(first.isFavorite)
        assertFalse(first.isDownloaded)
        assertTrue(first.isNew) // 未读 ⇔ 首页「新单集」标记
        assertFalse(list[0].episode.isNew)
        assertTrue(ExpressiveMapping.inbox(emptyList(), emptySet(), emptySet(), emptySet()).isEmpty())
    }

    /* ------------------------------------------------------------ 电台 */

    @Test
    fun station_mapping_builds_monogram_meta_and_flags() {
        // 首字标：取前两个字母数字汉字并大写；纯符号回落空串
        assertEquals("BB", ExpressiveMapping.stationMonogram("BBC Radio 1"))
        assertEquals("广州", ExpressiveMapping.stationMonogram("广州交通电台"))
        assertEquals("HT", ExpressiveMapping.stationMonogram("http://stream.example/radio"))
        assertEquals("", ExpressiveMapping.stationMonogram("  -  "))

        // 副标题：国家（空则城市）· 标签，去空去重
        assertEquals("美国 · jazz", ExpressiveMapping.stationMeta("美国", "纽约", "jazz"))
        assertEquals("北京", ExpressiveMapping.stationMeta("", "北京", " "))
        assertEquals("美国", ExpressiveMapping.stationMeta("美国", "纽约", "美国"))
        assertEquals("", ExpressiveMapping.stationMeta("", "", "  "))

        val bbc = RadioStation(
            id = "r1",
            name = "BBC Radio 4",
            url = "http://a.invalid/live",
            tags = "talk",
            country = "英国",
            city = "London",
            codec = "MP3",
            bitrate = 128,
            altUrls = listOf("http://b.invalid/live"),
            hq = true,
            favicon = "  https://cdn.example/bbc.png  ",
        )
        val ex = ExpressiveMapping.station(bbc, isFavorite = true, liveId = "r1")
        assertEquals("r1", ex.id)
        assertEquals("BBC Radio 4", ex.name)
        assertEquals("https://cdn.example/bbc.png", ex.artworkUrl)
        assertEquals("英国 · talk", ex.meta)
        assertTrue(ex.isFavorite)
        assertTrue(ex.isLive)
        // 目录元数据随电台行带到界面层（地区 / 标签 / 编码 / 码率 / 线路数 / 高音质）
        assertEquals("英国", ex.country)
        assertEquals("London", ex.city)
        assertEquals("talk", ex.tags)
        assertEquals("MP3", ex.codec)
        assertEquals(128, ex.bitrate)
        assertEquals(2, ex.streamCount)
        assertTrue(ex.hq)

        // 无台名（部分自建台只有地址）回落 URL；id 不同不标活动；无备用线路按 1 条计
        val unnamed = RadioStation(id = "r2", name = " ", url = "http://stream.example/live")
        val exUnnamed = ExpressiveMapping.station(unnamed, isFavorite = false, liveId = "r1")
        assertEquals("http://stream.example/live", exUnnamed.name)
        assertEquals("", exUnnamed.artworkUrl)
        assertFalse(exUnnamed.isFavorite)
        assertFalse(exUnnamed.isLive)
        assertEquals(1, exUnnamed.streamCount)
        assertEquals(0, exUnnamed.bitrate)
        assertFalse(exUnnamed.hq)

        val list = ExpressiveMapping.stations(listOf(bbc, unnamed), setOf("r1"), liveId = "r2")
        assertEquals(listOf(true, false), list.map { it.isFavorite })
        assertEquals(listOf(false, true), list.map { it.isLive })
        assertTrue(ExpressiveMapping.stations(emptyList(), emptySet()).isEmpty())
    }

    @Test
    fun station_detail_place_meta_and_homepage_validation() {
        assertEquals("英国 · 伦敦", ExpressiveMapping.stationPlace("英国", "伦敦"))
        assertEquals("伦敦", ExpressiveMapping.stationPlace(" ", "伦敦"))
        assertEquals("网络电台", ExpressiveMapping.stationPlace("", "  "))

        assertEquals("news · MP3 · 128 kbps", ExpressiveMapping.stationDetailMeta("news", "MP3", 128))
        assertEquals("news", ExpressiveMapping.stationDetailMeta("news", " ", 0))
        assertEquals("", ExpressiveMapping.stationDetailMeta("", "", 0))

        fun station(id: String = "r1", homepage: String = "") = RadioStation(
            id = id,
            name = "KEXP",
            url = "https://stream.example/live",
            tags = "indie",
            country = "美国",
            city = "旧金山",
            codec = "MP3",
            bitrate = 128,
            homepage = homepage,
        )
        val detail = ExpressiveMapping.stationDetail(
            station = station(homepage = "https://kexp.org/about"),
            isFavorite = true,
            liveId = "r1",
            isPlaying = true,
            nowPlaying = RadioNowPlaying(stationId = "r1", title = "So What", artist = "Miles Davis", album = "Kind of Blue", source = "SomaFM"),
            schedule = null,
            scheduleLoading = true,
            scheduleError = null,
            scheduleUnsupported = false,
            scheduleFromCache = false,
            nowMs = 0L,
        )
        assertEquals("美国 · 旧金山", detail.place)
        assertEquals("indie · MP3 · 128 kbps", detail.meta)
        assertFalse(detail.isCustom)
        assertTrue(detail.isLive)
        assertTrue(detail.isPlaying)
        assertEquals("https://kexp.org/about", detail.homepage)
        assertEquals("So What", detail.nowTitle)
        assertEquals("Miles Davis · Kind of Blue", detail.nowSecondary)
        assertEquals("SomaFM", detail.nowSource)
        assertTrue(detail.schedule.loading)

        // 非法主页地址不暴露入口；自建台标 isCustom；未活动台没有在播
        val custom = ExpressiveMapping.stationDetail(
            station = station(id = "custom:abc", homepage = "ftp://bad"),
            isFavorite = false,
            liveId = null,
            isPlaying = false,
            nowPlaying = null,
            schedule = null,
            scheduleLoading = false,
            scheduleError = null,
            scheduleUnsupported = true,
            scheduleFromCache = false,
            nowMs = 0L,
        )
        assertTrue(custom.isCustom)
        assertFalse(custom.isLive)
        assertFalse(custom.isPlaying)
        assertNull(custom.homepage)
        assertEquals("", custom.nowTitle)
        assertTrue(custom.schedule.unsupported)
    }

    @Test
    fun radio_schedule_view_maps_current_next_programs_and_states() {
        val zone = ZoneId.of("Europe/Amsterdam")
        fun at(hour: Int, minute: Int): Long =
            ZonedDateTime.of(2026, 12, 26, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

        val schedule = RadioSchedule(
            providerId = "NPO1",
            providerLabel = "NPO Radio 1",
            zoneId = zone.id,
            day = "2026-12-26",
            programs = listOf(
                RadioProgram(480, 600, "早间新闻", "主播甲"),
                RadioProgram(600, 720, "文化访谈", "主播乙"),
            ),
            fetchedAt = 0L,
        )

        // 正在播出第二档：第一档「已播出」，第二档「正在播出」并带剩余分钟
        val live = ExpressiveMapping.radioScheduleView(schedule, false, null, false, true, at(10, 30))
        assertEquals("NPO Radio 1 · 荷兰时间 · 缓存", live.providerLine)
        assertEquals("文化访谈", live.currentTitle)
        assertEquals("主播乙", live.currentPresenter)
        assertEquals("还有 90 分钟", live.currentRemaining)
        assertEquals("", live.nextLine)
        assertEquals(listOf("08:00", "10:00"), live.programs.map { it.time })
        assertEquals(listOf("已播出", "正在播出"), live.programs.map { it.status })
        assertEquals(listOf(2, 1), live.programs.map { it.timing })
        assertEquals("主播甲", live.programs[0].presenter)

        // 正在播出第一档：第二档显示「– HH:mm」
        val first = ExpressiveMapping.radioScheduleView(schedule, true, null, false, false, at(8, 20))
        assertEquals("NPO Radio 1 · 荷兰时间 · 刷新中…", first.providerLine)
        assertTrue(first.refreshing)
        assertEquals("早间新闻", first.currentTitle)
        assertEquals("还有 100 分钟", first.currentRemaining)
        assertEquals("– 12:00", first.programs[1].status)
        assertEquals(0, first.programs[1].timing)

        // 今天第一档还没开始：没有当前节目 → 「即将播出」行
        val before = ExpressiveMapping.radioScheduleView(schedule, false, null, false, false, at(7, 0))
        assertEquals("", before.currentTitle)
        assertEquals("即将播出 · 08:00 · 早间新闻", before.nextLine)

        // 空数据三态：不支持 / 加载中 / 失败
        val unsupported = ExpressiveMapping.radioScheduleView(null, false, null, true, false, 0L)
        assertTrue(unsupported.unsupported)
        val loading = ExpressiveMapping.radioScheduleView(null, true, null, false, false, 0L)
        assertTrue(loading.loading)
        val failed = ExpressiveMapping.radioScheduleView(null, false, "HTTP 500", false, false, 0L)
        assertEquals("HTTP 500", failed.error)
        assertTrue(failed.programs.isEmpty())
    }

    @Test
    fun now_playing_line_drops_blanks_and_dedupes_album() {
        assertEquals("Kind of Blue", ExpressiveMapping.nowPlayingLine("Kind of Blue", "", ""))
        assertEquals(
            "Kind of Blue · Miles Davis",
            ExpressiveMapping.nowPlayingLine(" Kind of Blue ", "Miles Davis", "kind of blue"),
        )
        assertEquals("", ExpressiveMapping.nowPlayingLine(" ", null, null))
        assertEquals("午间新闻 · 新闻综合", ExpressiveMapping.nowPlayingLine("午间新闻", "新闻综合", ""))
    }

    /* ------------------------------------------------------------ 收听统计 */

    @Test
    fun stats_mapping_keeps_domain_numbers_and_attaches_catalog_shows() {
        val s1 = show("s1")
        val overview = ListenOverview(
            monthTotalMs = 9_000_000L,
            monthFinished = 12,
            monthRead = 4,
            streakDays = 5,
            weekBars = listOf(
                ListenDayBar("2026-12-25", "五", 25, 0L, on = false, today = false),
                ListenDayBar("2026-12-26", "六", 26, 5_400_000L, on = true, today = true),
            ),
            topShows = listOf(
                ShowListening("s1", "节目 s1", 5_400_000L, 3),
                ShowListening("gone", "旧节目", 600_000L, 1),
            ),
            year = 2026,
            yearMonths = listOf(
                ListenMonthCard(1, 0L, 0, 0, 0L, current = false),
                ListenMonthCard(12, 9_000_000L, 12, 6, 1_500_000L, current = true),
            ),
        )
        val summary = ListeningSummary(
            totalMs = 11_700_000L,
            listenedCount = 42,
            finishedCount = 18,
            topShows = listOf(ShowListening("s1", "节目 s1", 12_600_000L, 6)),
        )
        val st = ExpressiveMapping.stats(
            overview = overview,
            summary = summary,
            progressCount = 7,
            showOf = { id -> if (id == "s1") s1 else null },
        )
        assertEquals(9_000_000L, st.monthTotalMs)
        assertEquals(12, st.monthFinished)
        assertEquals(4, st.monthRead)
        assertEquals(5, st.streakDays)
        assertEquals(listOf("2026-12-25", "2026-12-26"), st.weekBars.map { it.date })
        assertEquals(listOf("五", "六"), st.weekBars.map { it.label })
        assertEquals(listOf(25, 26), st.weekBars.map { it.dayOfMonth })
        assertEquals(listOf(false, true), st.weekBars.map { it.today })
        assertEquals(listOf(0L, 5_400_000L), st.weekBars.map { it.totalMs })
        // 目录里有的节目挂上 Show 与分类；已下架的节目保留名字、show 为空、分类空
        assertEquals(s1, st.monthTop[0].show)
        assertEquals("科技", st.monthTop[0].cat)
        assertEquals(3, st.monthTop[0].episodesListened)
        assertNull(st.monthTop[1].show)
        assertEquals("旧节目", st.monthTop[1].name)
        assertEquals("", st.monthTop[1].cat)
        assertEquals(11_700_000L, st.totalMs)
        assertEquals(42, st.listenedCount)
        assertEquals(18, st.finishedCount)
        assertEquals(7, st.progressCount)
        assertEquals(12_600_000L, st.topShows.single().listenedMs)
        assertEquals(2026, st.year)
        assertEquals(listOf(1, 12), st.yearMonths.map { it.month })
        assertEquals(listOf(false, true), st.yearMonths.map { it.current })
        assertEquals(1_500_000L, st.yearMonths[1].averageDailyMs)

        // 某天明细：逐集毫秒原样保留，标题交给 App 解析（解析不到给兜底文案）
        val detail = ExpressiveMapping.statDayDetail(
            listOf(DayEpisodeUse("e1", 2_400_000L), DayEpisodeUse("x", 60_000L)),
        ) { id -> if (id == "e1") "第 e1 集" else "已不在目录" }
        assertEquals(listOf("第 e1 集", "已不在目录"), detail.map { it.title })
        assertEquals(listOf(2_400_000L, 60_000L), detail.map { it.totalMs })
        assertTrue(ExpressiveMapping.statDayDetail(emptyList()) { "" }.isEmpty())
    }

    /* ------------------------------------------------------------ 收藏单集 */

    @Test
    fun favorites_mapping_keeps_catalog_order_and_only_favorited_episodes() {
        val s1 = show("aspiring")
        val s2 = show("rest")
        val catalog = mapOf(
            "aspiring" to listOf(episode("e1", "aspiring", "269. 第一集"), episode("e2", "aspiring", "270. 第二集")),
            "rest" to listOf(episode("e3", "rest", "723. 骑兵冲锋"), episode("e4", "rest", "724. 别集")),
        )
        // 收藏集合乱序：输出仍按目录（节目 → 单集）顺序，且每项都标 isFavorite
        val out = ExpressiveMapping.favorites(
            shows = listOf(s1, s2),
            episodesOf = { catalog[it].orEmpty() },
            favorites = setOf("e4", "e1", "missing"),
            downloaded = setOf("e4"),
        )
        assertEquals(listOf("e1", "e4"), out.map { it.id })
        assertEquals(listOf("e1", "e4"), out.map { it.episode.id })
        assertEquals(listOf("节目 aspiring", "节目 rest"), out.map { it.show.name })
        assertEquals(listOf("#269", "#724"), out.map { it.numberLabel }) // 前导序号「724. 别集」也读成期号
        assertTrue(out.all { it.isFavorite })
        assertEquals(listOf(false, true), out.map { it.isDownloaded })
        // 没有收藏 → 空表
        assertTrue(ExpressiveMapping.favorites(listOf(s1, s2), { catalog[it].orEmpty() }, emptySet()).isEmpty())
    }

    /* ------------------------------------------------------------ 发现 */

    @Test
    fun discover_mapping_ranks_collections_catalog_and_chip_filter() {
        fun s(id: String, cat: String) = show(id).copy(cat = cat)
        val shows = listOf(s("a", "科技"), s("b", "科技"), s("c", "历史"), s("d", "外部源"), s("e", "科技"))
        val counts = mapOf("a" to 2, "b" to 1, "c" to 3, "d" to 5, "e" to 0)
        val subscribed = setOf("a", "c")

        val d = ExpressiveMapping.discover(shows, { counts[it] ?: 0 }, { it in subscribed }, chip = null)
        // 排行榜：排除「外部源」，按单集数降序（同数保持目录顺序），名次从 1 起
        assertEquals(listOf("c", "a", "b", "e"), d.ranked.map { it.id })
        assertEquals(listOf(1, 2, 3, 4), d.ranked.map { it.rank })
        assertEquals(listOf(true, true, false, false), d.ranked.map { it.subscribed })
        assertEquals("节目 c", d.ranked.first().name)
        assertEquals("主播 · 历史", d.ranked.first().meta)
        // 精选合集：按分类节目数取前 2，各带前 3 个节目
        assertEquals(listOf("科技", "历史"), d.collections.map { it.category })
        assertEquals(listOf(3, 1), d.collections.map { it.count })
        assertEquals(listOf("a", "b", "e"), d.collections[0].shows.map { it.id })
        assertEquals(listOf("c"), d.collections[1].shows.map { it.id })
        // 本站目录：未选芯片 = 全部（排除外部源）整表列出，不再截前 4
        assertEquals(listOf("a", "b", "c", "e"), d.catalog.map { it.id })
        assertEquals(listOf(true, false, true, false), d.catalog.map { it.subscribed })
        assertEquals(listOf(0, 0, 0, 0), d.catalog.map { it.rank })

        // 选分类芯片：排行榜 / 精选合集 / 本站目录三块一起收窄到该分类（首屏立刻有反馈，不再只改末尾目录）
        val hist = ExpressiveMapping.discover(shows, { counts[it] ?: 0 }, { it in subscribed }, chip = "历史")
        assertEquals(listOf("c"), hist.catalog.map { it.id })
        assertEquals(listOf("c"), hist.ranked.map { it.id })
        assertEquals(listOf(1), hist.ranked.map { it.rank })
        assertEquals(listOf("历史"), hist.collections.map { it.category })
        assertEquals(listOf(1), hist.collections.map { it.count })
        // 芯片无匹配 → 三块全空（界面显示「该分类暂未收录节目」+ 清除筛选），不再悄悄回退全部
        val none = ExpressiveMapping.discover(shows, { counts[it] ?: 0 }, { it in subscribed }, chip = "不存在")
        assertTrue(none.catalog.isEmpty())
        assertTrue(none.ranked.isEmpty())
        assertTrue(none.collections.isEmpty())
        // 全部节目都是外部源 → 回退整表（不能变成空页）
        val onlyExt = ExpressiveMapping.discover(listOf(s("d", "外部源")), { 1 }, { false }, chip = null)
        assertEquals(listOf("d"), onlyExt.ranked.map { it.id })
        assertEquals(listOf("d"), onlyExt.catalog.map { it.id })
        assertEquals(listOf("外部源"), onlyExt.collections.map { it.category })
    }

    @Test
    fun discover_catalog_lists_entire_local_catalog_not_just_four() {
        val shows = (1..14).map { show("s$it").copy(cat = "科技") }
        val d = ExpressiveMapping.discover(shows, { 0 }, { false }, chip = null)
        assertEquals(14, d.catalog.size)
        assertEquals(shows.map { it.id }, d.catalog.map { it.id })
    }

    @Test
    fun show_row_mapping_builds_meta_subscribed_and_unread() {
        val base = show("a").copy(host = "主播", freq = "每周一", cat = "科技")
        val full = ExpressiveMapping.showRow(base, unread = 3, subscribed = true)
        assertEquals("a", full.id)
        assertEquals(base, full.show)
        assertEquals("节目 a", full.name)
        // 「主播 · 频率 · 分类」三段都在
        assertEquals("主播 · 每周一 · 科技", full.meta)
        assertEquals("科技", full.cat)
        assertTrue(full.subscribed)
        assertEquals(3, full.unread)
        // 未订阅、零未读：照常展示，不带角标
        val plain = ExpressiveMapping.showRow(base.copy(cat = "历史"), unread = 0, subscribed = false)
        assertEquals("主播 · 每周一 · 历史", plain.meta)
        assertFalse(plain.subscribed)
        assertEquals(0, plain.unread)
        assertEquals(0, plain.rank)
        // 空字段自动省略（只留主播）
        val sparse = ExpressiveMapping.showRow(base.copy(host = "只主播", freq = "", cat = ""), unread = -2, subscribed = false)
        assertEquals("只主播", sparse.meta)
        assertEquals(0, sparse.unread) // 负值夹到 0
        // 全部空白 → 空串，不出现孤立的「 · 」
        assertEquals("", ExpressiveMapping.showRow(base.copy(host = " ", freq = "", cat = ""), unread = 0, subscribed = false).meta)
    }

    @Test
    fun library_row_mapping_builds_episode_count_freq_and_unread() {
        val base = show("a").copy(freq = "每周一")
        val full = ExpressiveMapping.libraryRow(base, episodeCount = 12, unread = 4, subscribed = true)
        assertEquals("a", full.id)
        assertEquals(base, full.show)
        assertEquals("节目 a", full.name)
        // 「N 集 · 频率」两段都在
        assertEquals("12 集 · 每周一", full.meta)
        assertTrue(full.subscribed)
        assertEquals(4, full.unread)
        assertEquals(0, full.rank)
        // 没有频率 → 只留集数，不出现孤立的「 · 」
        assertEquals("3 集", ExpressiveMapping.libraryRow(base.copy(freq = ""), episodeCount = 3, unread = 0, subscribed = true).meta)
        // 负值夹到 0
        val clamped = ExpressiveMapping.libraryRow(base, episodeCount = -1, unread = -5, subscribed = true)
        assertEquals("0 集 · 每周一", clamped.meta)
        assertEquals(0, clamped.unread)
    }

    @Test
    fun chart_entries_mapping_meta_subscribed_and_busy() {
        val e1 = com.myt.cover.data.ChartEntry("1", "硬核 Podcast", "硬件茶谈", "科技", "", "https://apple/1")
        val e2 = com.myt.cover.data.ChartEntry("2", "无名节目", "某作者", "", "", "https://apple/2")
        val out = ExpressiveMapping.chartEntries(listOf(e1, e2), { it.appleId == "1" }, busyId = "2")
        assertEquals(listOf("1", "2"), out.map { it.appleId })
        assertEquals("硬核 Podcast", out[0].name)
        assertEquals("硬件茶谈 · 科技", out[0].meta)
        assertEquals("https://apple/1", out[0].link)
        assertTrue(out[0].subscribed)
        assertFalse(out[0].busy) // 已订阅且不在查询中
        // 分类为空时只留作者，不留孤立分隔符
        assertEquals("某作者", out[1].meta)
        assertFalse(out[1].subscribed)
        assertTrue(out[1].busy)
        // 没有查询中条目时 busy 全为 false
        assertTrue(ExpressiveMapping.chartEntries(listOf(e1), { false }, busyId = null).none { it.busy || it.subscribed })
        assertTrue(ExpressiveMapping.chartEntries(emptyList(), { false }, busyId = null).isEmpty())
    }

    /* ------------------------------------------------------------ 节目详情 */

    @Test
    fun show_detail_mapping_tabs_meta_flags_and_empty_texts() {
        val s = show("rest").copy(cat = "历史")
        val e1 = episode("e1", "rest", "第一集", dur = 600)
        val e2 = episode("e2", "rest", "第二集", dur = 5400).copy(transcriptUrl = "https://example.invalid/t.json")
        val e3 = episode("e3", "rest", "第三集", dur = 3599)
        val flags = mapOf(
            "e1" to ExEpisodeFlags(finished = true, fraction = 1f, downloaded = true),
            "e2" to ExEpisodeFlags(isCurrent = true, playing = true, partial = true, fraction = 0.4f),
            "e3" to ExEpisodeFlags(downloaded = true, fraction = 0.2f),
        )

        val fresh = ExpressiveMapping.showDetail(s, listOf(e1, e2, e3), ExShowTab.New, subscribed = true, latestId = "e1") { flags.getValue(it.id) }
        assertEquals("rest", fresh.id)
        assertEquals("历史", fresh.cat)
        assertEquals("主播 · 每周一", fresh.meta)
        assertTrue(fresh.subscribed)
        assertEquals("e1", fresh.latestId)
        assertEquals(ExShowTab.New, fresh.tab)
        assertEquals(listOf("e1", "e2", "e3"), fresh.episodes.map { it.id })
        // 行：月份日期 + 时长文案
        assertEquals("2026/11/13 · 10 分钟", fresh.episodes[0].meta)
        assertEquals("2026/11/13 · 1 小时 30 分钟", fresh.episodes[1].meta)
        assertEquals("2026/11/13 · 1 小时", fresh.episodes[2].meta)
        assertFalse(fresh.episodes[0].hasTranscript)
        assertTrue(fresh.episodes[1].hasTranscript)
        assertTrue(fresh.episodes[0].finished)
        assertFalse(fresh.episodes[1].finished)
        assertTrue(fresh.episodes[1].partial)
        assertEquals(0.4f, fresh.episodes[1].fraction, 1e-6f)
        assertTrue(fresh.episodes[1].isCurrent)
        assertTrue(fresh.episodes[1].playing)

        // 最早：倒序
        val old = ExpressiveMapping.showDetail(s, listOf(e1, e2, e3), ExShowTab.Old, false, "e1") { flags.getValue(it.id) }
        assertEquals(listOf("e3", "e2", "e1"), old.episodes.map { it.id })
        // 未听：进度分数 < 0.999
        val unheard = ExpressiveMapping.showDetail(s, listOf(e1, e2, e3), ExShowTab.Unheard, false, "e1") { flags.getValue(it.id) }
        assertEquals(listOf("e2", "e3"), unheard.episodes.map { it.id })
        assertEquals("没有未听完的单集", unheard.emptyText)
        // 已下载：只留 downloaded
        val offline = ExpressiveMapping.showDetail(s, listOf(e1, e2, e3), ExShowTab.Offline, false, "e1") { flags.getValue(it.id) }
        assertEquals(listOf("e1", "e3"), offline.episodes.map { it.id })
        assertEquals("还没有下载这一集的音频", offline.emptyText)
        // 空节目
        val blank = ExpressiveMapping.showDetail(s, emptyList(), ExShowTab.New, false, latestId = null)
        assertTrue(blank.episodes.isEmpty())
        assertEquals("这个节目还没有单集", blank.emptyText)
        assertNull(blank.latestId)
    }

    @Test
    fun show_detail_paginates_and_sorts_ascending_and_descending() {
        val s = show("long")
        val all = (1..45).map { episode("e$it", "long", "第${it}集") }
        val first = ExpressiveMapping.showDetail(
            s, all, ExShowTab.New, subscribed = false, latestId = "e1", limit = EX_SHOW_PAGE_SIZE,
            feedLoading = true, feedError = "timeout",
        )
        assertEquals(20, first.episodes.size)
        assertEquals(45, first.totalCount)
        assertTrue(first.hasMore)
        assertTrue(first.feedLoading)
        assertEquals("timeout", first.feedError)

        val more = ExpressiveMapping.showDetail(s, all, ExShowTab.New, false, "e1", limit = 40)
        assertEquals(40, more.episodes.size)
        assertTrue(more.hasMore)

        val asc = ExpressiveMapping.showDetail(s, all, ExShowTab.Old, false, "e1", limit = 20)
        assertEquals((45 downTo 26).map { "e$it" }, asc.episodes.map { it.id })
        assertEquals(45, asc.totalCount)
        assertTrue(asc.hasMore)

        val tail = ExpressiveMapping.showDetail(s, all, ExShowTab.Old, false, "e1", limit = 60)
        assertEquals("e1", tail.episodes.last().id)
        assertFalse(tail.hasMore)
    }

    @Test
    fun duration_label_rounds_to_minutes_and_splits_hours() {
        assertEquals("0 分钟", ExFormat.durationLabel(0))
        assertEquals("0 分钟", ExFormat.durationLabel(-5))
        assertEquals("1 分钟", ExFormat.durationLabel(30)) // 30 秒进位到 1 分钟
        assertEquals("10 分钟", ExFormat.durationLabel(600))
        assertEquals("1 小时", ExFormat.durationLabel(3599))
        assertEquals("1 小时 30 分钟", ExFormat.durationLabel(5400))
        assertEquals("2 小时", ExFormat.durationLabel(7200))
    }

    /* ------------------------------------------------------------ 下载管理 */

    @Test
    fun downloads_mapping_labels_progress_bytes_and_skips_missing() {
        val s1 = show("s1")
        val e1 = episode("e1", "s1", "第一集")
        val e2 = episode("e2", "s1", "第二集")
        val e3 = episode("e3", "s1", "第三集")
        val orphan = episode("e4", "no-such-show", "孤儿集")
        val eps = mapOf("e1" to e1, "e2" to e2, "e3" to e3, "e4" to orphan)

        // id 集合：已下载 ∪ 下载中，去重排序
        assertEquals(listOf("a", "b", "c"), ExpressiveMapping.downloadIds(setOf("b", "a"), setOf("a", "c")))
        assertTrue(ExpressiveMapping.downloadIds(emptySet(), emptySet()).isEmpty())

        val rows = ExpressiveMapping.downloads(
            ids = listOf("e1", "e2", "e3", "missing", "e4"),
            episodeOf = { eps[it] },
            showOf = { if (it == "s1") s1 else null },
            progress = mapOf("e2" to 0.356f, "missing" to 0.5f),
            downloaded = setOf("e1"),
            bytesOf = { if (it == "e1") 44_351_078L else 0L },
        )
        // 目录里找不到的单集 / 节目被跳过
        assertEquals(listOf("e1", "e2", "e3"), rows.map { it.id })
        // 已完成：体积 · 节目名（一位小数 MB）
        assertEquals("42.3 MB · 节目 s1", rows[0].sub)
        assertEquals(s1, rows[0].show)
        assertEquals("第一集", rows[0].title)
        assertTrue(rows[0].done)
        assertFalse(rows[0].downloading)
        assertEquals(0f, rows[0].fraction, 0f)
        // 下载中：百分比向下取整（0.356 → 35%），进度分数原样
        assertEquals("下载中 35% · 节目 s1", rows[1].sub)
        assertTrue(rows[1].downloading)
        assertFalse(rows[1].done)
        assertEquals(0.356f, rows[1].fraction, 1e-6f)
        // 其余：未完成
        assertEquals("未完成 · 节目 s1", rows[2].sub)
        assertFalse(rows[2].downloading)
        assertFalse(rows[2].done)

        // 进度分数越界钳到 0..1；体积文案与经典 formatBytes 同口径
        val clamped = ExpressiveMapping.downloads(
            ids = listOf("e1"), episodeOf = { eps[it] }, showOf = { s1 },
            progress = mapOf("e1" to 1.7f), downloaded = emptySet(), bytesOf = { 0L },
        )
        assertEquals(1f, clamped.single().fraction, 0f)
        assertEquals("下载中 100% · 节目 s1", clamped.single().sub)
        assertEquals("0 MB", ExFormat.bytes(0L))
        assertEquals("0 MB", ExFormat.bytes(-5L))
        assertEquals("1.5 MB", ExFormat.bytes(1_572_864L))
        assertEquals("1023.0 MB", ExFormat.bytes(1023L * 1024 * 1024))
        assertEquals("2.00 GB", ExFormat.bytes(2L * 1024 * 1024 * 1024))
    }

    /* ------------------------------------------------------------ 本地文件 */

    @Test
    fun local_files_mapping_initials_and_transcribe_state() {
        // 首两字母封面：去空白、转大写；单字母保留；空名兜底 AU
        assertEquals("TE", ExpressiveMapping.localFileInitials("  ted talk.mp3 "))
        assertEquals("A", ExpressiveMapping.localFileInitials("a"))
        assertEquals("AU", ExpressiveMapping.localFileInitials("   "))
        assertEquals("AI", ExpressiveMapping.localFileInitials("ai 访谈.m4a"))

        val f1 = com.myt.cover.data.LocalAudio("local-1", "TED.mp3", "/p/ted.mp3", 2_520_000L, done = true)
        val f2 = com.myt.cover.data.LocalAudio("local-2", "ai.m4a", "/p/ai.m4a", 1_080_000L, done = false)
        val f3 = com.myt.cover.data.LocalAudio("local-3", " noise.wav ", "/p/n.wav", 0L, done = false)

        // 批量转写进行中：只有 activeId 那一行是「转写中…」，其余保持各自状态
        val running = ExpressiveMapping.localFiles(listOf(f1, f2, f3), batchRunning = true, activeId = "local-2")
        assertEquals(listOf("local-1", "local-2", "local-3"), running.map { it.id })
        assertEquals(listOf("TE", "AI", "NO"), running.map { it.initials }) // 只取名称前两字符，不剥扩展名
        assertEquals(listOf("TED.mp3", "ai.m4a", " noise.wav "), running.map { it.name })
        assertEquals(listOf("42 分钟 · 已转写", "18 分钟 · 转写中…", "0 分钟 · 待转写"), running.map { it.sub })
        assertEquals(listOf(false, true, false), running.map { it.active })
        assertEquals(listOf(true, false, false), running.map { it.done })

        // 未在批量转写：activeId 不生效，全部按 done 落到 已转写 / 待转写
        val idle = ExpressiveMapping.localFiles(listOf(f2), batchRunning = false, activeId = "local-2")
        assertEquals("18 分钟 · 待转写", idle.single().sub)
        assertFalse(idle.single().active)
        assertTrue(ExpressiveMapping.localFiles(emptyList(), batchRunning = true, activeId = "x").isEmpty())
    }

    /* ------------------------------------------------------------ 摘录与笔记 */

    @Test
    fun excerpts_bookmarks_notes_mapping_matches_classic_wording() {
        // 摘录：区间用时钟格式；出处「标题 · 节目」缺省兜底「未知单集」
        val ex = ExpressiveMapping.excerpts(
            listOf(
                Excerpt("a", "ep1", "第一期", "节目一", 12.0, 28.0, "正文一", 1L),
                Excerpt("b", "ep2", " ", "", 245.9, 259.2, "正文二", 2L),
            ),
        )
        assertEquals(listOf("a", "b"), ex.map { it.id })
        assertEquals("0:12–0:28", ex[0].range)
        assertEquals("第一期 · 节目一", ex[0].source)
        assertEquals(12.0, ex[0].startSec, 0.0)
        assertEquals("4:05–4:19", ex[1].range)
        assertEquals("未知单集", ex[1].source)
        assertTrue(ExpressiveMapping.excerpts(emptyList()).isEmpty())

        // 书签：原句加引号并去空白；译文去空白（空则空串）；出处「节目 · 第 N 秒」
        val bk = ExpressiveMapping.bookmarks(
            listOf(
                BookmarkItem("k1", "ep1", "第一期", "节目一", "  Hello world.  ", " 你好，世界。 ", 12.4, 1L),
                BookmarkItem("k2", "ep2", "", "  ", "Bye.", "   ", -3.0, 2L),
            ),
        )
        assertEquals("“Hello world.”", bk[0].quote)
        assertEquals("你好，世界。", bk[0].line)
        assertEquals("节目一 · 第 12 秒", bk[0].source)
        assertEquals("“Bye.”", bk[1].quote)
        assertEquals("", bk[1].line)
        assertEquals("未知节目 · 第 0 秒", bk[1].source)

        // 笔记：引用句加引号 + 正文去空白 + 出处「节目 · M月d日 HH:mm」；节目名解析不到时只留时间
        val zone = ZoneId.of("UTC")
        val at1 = 1_798_200_000_000L
        val at2 = 1_798_286_400_000L
        val fmt = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.getDefault())
        val d1 = Instant.ofEpochMilli(at1).atZone(zone).format(fmt)
        val d2 = Instant.ofEpochMilli(at2).atZone(zone).format(fmt)
        val nt = ExpressiveMapping.notes(
            listOf(
                NoteItem("ep1", "  一句话  ", "  笔记正文  ", at1),
                NoteItem("local:abc", "标题", "  ", at2),
            ),
            zone = zone,
        ) { id -> if (id == "ep1") "节目一" else "" }
        assertEquals("ep1:$at1", nt[0].key)
        assertEquals(at1, nt[0].at)
        assertEquals("“一句话”", nt[0].quote)
        assertEquals("笔记正文", nt[0].body)
        assertEquals("节目一 · $d1", nt[0].source)
        assertEquals("local:abc:$at2", nt[1].key)
        assertEquals("", nt[1].body)
        assertEquals(d2, nt[1].source)

        // 文字稿定位：最后一条 start <= sec 的行；早于首句或空表落 0
        val lines = listOf(0.0, 8.0, 16.0, 24.0).map { ExTranscriptLine(it, it + 8.0, "line $it") }
        assertEquals(0, ExpressiveMapping.jumpLineIndex(lines, -1.0))
        assertEquals(0, ExpressiveMapping.jumpLineIndex(lines, 0.0))
        assertEquals(1, ExpressiveMapping.jumpLineIndex(lines, 10.0))
        assertEquals(2, ExpressiveMapping.jumpLineIndex(lines, 16.0))
        assertEquals(3, ExpressiveMapping.jumpLineIndex(lines, 600.0))
        assertEquals(0, ExpressiveMapping.jumpLineIndex(emptyList(), 10.0))
    }

    @Test
    fun episode_detail_mapping_meta_labels_chapters_lines_and_states() {
        val s = show("rest")
        val lines = (0..4).map { ExTranscriptLine(it * 10.0, it * 10.0 + 9.0, "line $it", "行 $it") }
        val chs = listOf(Chapter("开场", 0), Chapter("中段", 120), Chapter("收尾", 600))
        val ep = episode("ep1", "rest", title = "第一集", dur = 1800).copy(
            chapters = chs, chaptersOrigin = "Gemini", description = "节目说明正文",
        )
        // AI 章节 + 当前播放进行到第二章：元信息拼章数，主胶囊「暂停」，下载键「下载中」，章节高亮第 2 章
        val d = ExpressiveMapping.episodeDetail(
            show = s, ep = ep, favorite = true, downloaded = false, downloading = true,
            isCurrent = true, playing = true, progressMs = 150_000L,
            chaptersLoading = false, chaptersChecked = true, chapterError = null,
            aiBusy = false, aiError = null, lines = lines, bilingual = true, activeChapter = 1,
        )
        assertEquals("ep1", d.id)
        assertEquals("节目 rest", d.showName)
        assertEquals("第一集", d.title)
        assertEquals("2026/11/13 · 30 分钟 · 3 章", d.meta)
        assertTrue(d.hasAudio)
        assertTrue(d.isFavorite)
        assertFalse(d.downloaded)
        assertTrue(d.downloading)
        assertEquals("下载中", d.downloadLabel)
        assertTrue(d.isCurrent)
        assertTrue(d.playing)
        assertTrue(d.partial)
        assertEquals("暂停", d.playLabel)
        assertTrue(d.aiOrigin)
        assertFalse(d.chaptersEmptyChecked)
        assertEquals("AI 章节 · 3 段", d.chaptersStateText)
        assertEquals(listOf(1, 2, 3), d.chapters.map { it.index })
        assertEquals(listOf("开场", "中段", "收尾"), d.chapters.map { it.title })
        assertEquals(listOf(0, 120, 600), d.chapters.map { it.startSec })
        assertEquals(listOf("0:00", "2:00", "10:00"), d.chapters.map { it.clock })
        assertEquals(listOf(false, true, false), d.chapters.map { it.active })
        assertEquals(3, d.lines.size) // 只预览前三行
        assertEquals("行 0", d.lines[0].zh)
        assertEquals("节目说明正文", d.description)

        // 非当前集 / 未播放 / 进度 4 秒：主胶囊「继续播放」；没有章节且已检查 → 空态行；下载键「已下载」
        val ep2 = episode("ep2", "rest").copy(chapters = emptyList())
        val d2 = ExpressiveMapping.episodeDetail(
            show = s, ep = ep2, favorite = false, downloaded = true, downloading = false,
            isCurrent = false, playing = false, progressMs = 4_000L,
            chaptersLoading = false, chaptersChecked = true, chapterError = null,
            aiBusy = false, aiError = null, lines = emptyList(), bilingual = false, activeChapter = 1,
        )
        assertEquals("2026/11/13 · 10 分钟", d2.meta)
        assertEquals("已下载", d2.downloadLabel)
        assertTrue(d2.partial)
        assertEquals("继续播放", d2.playLabel)
        assertFalse(d2.aiOrigin)
        assertTrue(d2.chaptersEmptyChecked)
        assertEquals("尚未加载章节", d2.chaptersStateText)
        assertTrue(d2.chapters.isEmpty())
        assertTrue(d2.lines.isEmpty())

        // 进度不足 3 秒：主胶囊「播放」；下载键「下载」；无音频追加「无在线音频」；AI 忙碌状态行 + 两条错误各自保留
        val ep3 = episode("ep3", "rest").copy(audioUrl = "", chapters = chs)
        val d3 = ExpressiveMapping.episodeDetail(
            show = s, ep = ep3, favorite = false, downloaded = false, downloading = false,
            isCurrent = false, playing = false, progressMs = 2_000L,
            chaptersLoading = false, chaptersChecked = true, chapterError = "超时",
            aiBusy = true, aiError = "配额不足", lines = emptyList(), bilingual = false,
        )
        assertEquals("下载", d3.downloadLabel)
        assertEquals("播放", d3.playLabel)
        assertFalse(d3.partial)
        assertFalse(d3.hasAudio)
        assertEquals("2026/11/13 · 10 分钟 · 3 章 · 无在线音频", d3.meta)
        assertEquals("正在用 AI 生成章节…", d3.chaptersStateText)
        assertEquals("超时", d3.chapterError)
        assertEquals("配额不足", d3.aiError)
        assertEquals("正在加载章节…", ExpressiveMapping.chaptersStateText(false, true, 3, false))
        assertEquals("章节 · 3 段", ExpressiveMapping.chaptersStateText(false, false, 3, false))
        assertEquals("尚未加载章节", ExpressiveMapping.chaptersStateText(false, false, 0, false))
    }

    @Test
    fun me_mapping_month_buckets_week_bars_week_label_and_counts() {
        val m = ExpressiveMapping.me(
            stats = ExpressiveDemoData.stats(),
            inboxUnread = 2, queueCount = 6, historyCount = 3, downloadCount = 1,
            favoriteCount = 4, excerptCount = 2, bookmarkCount = 3, noteCount = 1,
            statsEnabled = true,
        )
        // 9 小时 0 分
        assertEquals(9, m.monthHours)
        assertEquals(0, m.monthMinutes)
        // 7 日脉冲：当天（周六 5.4M）最高 = 1f，零时长平凡日 = 0f，其余按比例
        assertEquals(7, m.weekBars.size)
        assertEquals(listOf(false, false, false, false, false, false, true), m.weekBars.map { it.today })
        assertEquals(1f, m.weekBars.last().fraction, 0.0001f)
        assertEquals(0f, m.weekBars[0].fraction, 0.0001f)
        assertEquals(600_000f / 5_400_000f, m.weekBars[1].fraction, 0.0001f)
        assertEquals("3 小时 30 分钟", m.weekLabel)
        assertEquals(12, m.monthFinished)
        assertEquals(5, m.streakDays)
        assertEquals(4, m.monthRead)
        // 本机计数直传
        assertEquals(2, m.inboxUnread)
        assertEquals(6, m.queueCount)
        assertEquals(3, m.historyCount)
        assertEquals(1, m.downloadCount)
        assertEquals(4, m.favoriteCount)
        assertEquals(2, m.excerptCount)
        assertEquals(3, m.bookmarkCount)
        assertEquals(1, m.noteCount)
        assertTrue(m.statsEnabled)

        // 不足一小时：分钟四舍五入进位；本周合计不足一小时 → 「N 分」；全零周 → 0f；模块关闭
        val small = ExpressiveDemoData.stats().copy(
            monthTotalMs = 125_000L,
            weekBars = listOf(
                ExStatBar("a", "一", 1, 0L, today = false),
                ExStatBar("b", "二", 2, 125_000L, today = true),
            ),
        )
        val m2 = ExpressiveMapping.me(small, 0, 0, 0, 0, 0, 0, 0, 0, statsEnabled = false)
        assertEquals(0, m2.monthHours)
        assertEquals(2, m2.monthMinutes)
        assertEquals(0f, m2.weekBars[0].fraction, 0.0001f)
        assertEquals(1f, m2.weekBars[1].fraction, 0.0001f)
        assertEquals("2 分钟", m2.weekLabel)
        assertFalse(m2.statsEnabled)
    }


    @Test
    fun video_mapping_stage_labels_subtitle_window_and_bilingual() {
        val show0 = ExpressiveDemoData.episodes().first().show
        val lines = (0..7).map { i ->
            ExTranscriptLine(i * 10.0, i * 10.0 + 8.0, "Line $i", if (i % 2 == 0) "行 $i" else "")
        }
        val v = ExpressiveMapping.video(
            id = "ep-0", show = show0, title = "标题", showName = "节目", dateLabel = "2026/11/13",
            durationSec = 600, hasVideo = true, hasAudio = true, downloaded = false, downloadFraction = 0.42f,
            videoActive = true, isPlaying = true, buffering = false, error = null,
            positionMs = 35_000L, durationMs = 600_000L,
            transcriptLoading = false, transcriptError = null, transcriptReady = true,
            lines = lines, bilingual = true, isCurrent = true,
        )
        assertEquals("节目 · 2026/11/13 · 10 分钟", v.meta)
        assertTrue(v.hasVideo)
        assertTrue(v.playing)
        assertTrue(v.downloading)
        assertEquals("下载中 42%", v.downloadLabel)
        assertFalse(v.transcriptEmpty)
        assertFalse(v.buffering)
        // 当前句 = 第 3 句（30s..40s）；窗口 = 当前句前后 4 行：2..5
        assertEquals(listOf(2, 3, 4, 5), v.lines.map { it.index })
        assertEquals(listOf(false, true, false, false), v.lines.map { it.active })
        // 双语：偶数句有中文，奇数句中文为空 → 只显示英文
        assertEquals("行 2", v.lines[0].zh)
        assertEquals(null, v.lines[1].zh)
        assertEquals("行 4", v.lines[2].zh)
        assertEquals(null, v.lines[3].zh)

        // 已下载 + 双语关闭 + 非当前集 + 无字幕数据（加载失败）：进度夹到时长；字幕窗为空；不标空态
        val v2 = ExpressiveMapping.video(
            id = "ep-1", show = show0, title = "T", showName = "节目", dateLabel = "", durationSec = 100,
            hasVideo = false, hasAudio = false, downloaded = true, downloadFraction = null,
            videoActive = false, isPlaying = false, buffering = true, error = null,
            positionMs = 400_000L, durationMs = 100_000L,
            transcriptLoading = false, transcriptError = "超时", transcriptReady = false,
            lines = lines, bilingual = false, isCurrent = false,
        )
        assertEquals("已下载", v2.downloadLabel)
        assertFalse(v2.downloading)
        assertTrue(v2.meta.startsWith("节目"))
        assertFalse(v2.meta.contains("2026/11/13"))
        assertEquals(100_000L, v2.positionMs)
        assertEquals(100_000L, v2.durationMs)
        assertFalse(v2.playing)
        assertTrue(v2.lines.isEmpty())
        assertFalse(v2.transcriptEmpty)
        assertEquals("超时", v2.transcriptError)
        assertTrue(v2.buffering)

        // 下载本集 + 双语关闭时中文全部隐藏；Ready 且无行 → transcriptEmpty
        val v3 = ExpressiveMapping.video(
            id = "ep-2", show = show0, title = "T", showName = "节目", dateLabel = "", durationSec = 100,
            hasVideo = true, hasAudio = true, downloaded = false, downloadFraction = null,
            videoActive = false, isPlaying = false, buffering = false, error = "解码失败",
            positionMs = 0L, durationMs = 100_000L,
            transcriptLoading = false, transcriptError = null, transcriptReady = true,
            lines = lines, bilingual = false, isCurrent = false,
        )
        assertEquals("下载本集", v3.downloadLabel)
        assertFalse(v3.downloading)
        assertTrue(v3.lines.isNotEmpty())
        assertTrue(v3.lines.all { it.zh == null })
        assertTrue(v3.lines.none { it.active }) // 非当前集不高亮
        assertEquals("解码失败", v3.error)
        val v4 = ExpressiveMapping.video(
            id = "ep-3", show = show0, title = "T", showName = "节目", dateLabel = "", durationSec = 100,
            hasVideo = true, hasAudio = true, downloaded = false, downloadFraction = null,
            videoActive = false, isPlaying = false, buffering = false, error = null,
            positionMs = 0L, durationMs = 0L,
            transcriptLoading = true, transcriptError = null, transcriptReady = false,
            lines = emptyList(), bilingual = true, isCurrent = false,
        )
        assertTrue(v4.transcriptLoading)
        assertEquals(1L, v4.durationMs)
        // Ready + 空行列表：空态
        val empty = ExpressiveMapping.video(
            id = "ep-4", show = show0, title = "T", showName = "节目", dateLabel = "", durationSec = 100,
            hasVideo = true, hasAudio = true, downloaded = false, downloadFraction = null,
            videoActive = false, isPlaying = false, buffering = false, error = null,
            positionMs = 0L, durationMs = 100_000L,
            transcriptLoading = false, transcriptError = null, transcriptReady = true,
            lines = emptyList(), bilingual = true, isCurrent = false,
        )
        assertTrue(empty.transcriptEmpty)
        assertTrue(empty.lines.isEmpty())

        // 句子时间 m:ss
        assertEquals("0:12", exLineClock(12.4))
        assertEquals("12:05", exLineClock(725.0))
        assertEquals("0:00", exLineClock(-3.0))
    }

    @Test
    fun panels_mapping_covers_ad_ask_extras_and_asr() {
        // ---- 广告区间 ----
        val ad = ExpressiveMapping.adPanel(
            ranges = listOf(
                AdRange(start = 55.7f, end = 92.2f, why = "口播提及赞助商", tag = TAG_AD),
                AdRange(start = 1620f, end = 1650f, why = "订阅推广", tag = TAG_PROMO),
                AdRange(start = 2000f, end = 2010f, why = "开场寒暄", tag = TAG_FILLER),
                AdRange(start = -3f, end = -1f, why = "脏数据", ai = true, strong = true),
            ),
            autoSkip = true, levelLabel = "广告 + 推广", aiBusy = false, aiError = "  ",
            aiHasResult = true, aiConfigured = true, markStartSec = 61, enabled = true,
        )
        assertEquals(listOf("广告", "自我推广", "寒暄", "广告"), ad.ranges.map { it.tagLabel })
        // 起止按秒向下取整，终点不早于起点
        assertEquals(listOf(55, 1620, 2000, 0), ad.ranges.map { it.startSec })
        assertEquals(listOf(92, 1650, 2010, 0), ad.ranges.map { it.endSec })
        assertEquals(listOf(false, false, false, true), ad.ranges.map { it.ai })
        assertEquals(listOf(false, false, false, true), ad.ranges.map { it.strong })
        assertEquals("口播提及赞助商", ad.ranges[0].why)
        assertTrue(ad.autoSkip)
        assertEquals("广告 + 推广", ad.levelLabel)
        assertEquals(61, ad.markStartSec)
        assertNull(ad.aiError) // 空白错误按无处理
        val adIdle = ExpressiveMapping.adPanel(
            ranges = emptyList(), autoSkip = false, levelLabel = "仅广告", aiBusy = true, aiError = "配额不足",
            aiHasResult = false, aiConfigured = false, markStartSec = -5, enabled = false,
        )
        assertTrue(adIdle.ranges.isEmpty())
        assertTrue(adIdle.aiBusy)
        assertEquals("配额不足", adIdle.aiError)
        assertFalse(adIdle.autoSkip)
        assertEquals(0, adIdle.markStartSec)
        assertFalse(adIdle.enabled)

        // ---- 本集问答 ----
        val hits = listOf(
            AskHit(index = 3, start = 65.4, end = 72.0, text = "The order was given.", zh = "命令下达。", score = 120),
            AskHit(index = 5, start = 3725.0, end = 3730.0, text = "Another line.", zh = "", score = 40),
        )
        val ask = ExpressiveMapping.askPanel(
            query = "order", searched = true, hits = hits, hasLines = true, aiConfigured = true,
            ai = AiAnswerState(
                episodeId = "ep-0", question = "谁下了命令？", loading = false,
                answer = "是上级指挥官下达的命令 [1:05]，骑兵旅随后前进 [1:02:05]。另有 [注] 这类非时间方括号忽略。",
            ),
        )
        assertEquals("order", ask.query)
        assertTrue(ask.searched)
        assertEquals(2, ask.hits.size)
        assertEquals(65.4, ask.hits[0].startSec, 0.0001)
        assertEquals("1:05", ask.hits[0].clock)
        assertEquals("命令下达。", ask.hits[0].zh)
        assertEquals("1:02:05", ask.hits[1].clock)
        val ai = ask.ai!!
        assertEquals("谁下了命令？", ai.question)
        assertFalse(ai.loading)
        assertEquals("", ai.error)
        // 引用去重（[1:05] 出现两次只留一条），解析不出时间的 [x] 丢弃
        assertEquals(listOf("1:05", "1:02:05"), ai.citations.map { it.label })
        assertEquals(65.0, ai.citations[0].sec, 0.0001)
        assertEquals(3725.0, ai.citations[1].sec, 0.0001)
        // 没有 AI 回答 / 行数不足 / 未配置
        val ask2 = ExpressiveMapping.askPanel("", false, emptyList(), hasLines = false, aiConfigured = false, ai = null)
        assertNull(ask2.ai)
        assertFalse(ask2.searched)
        assertTrue(ask2.hits.isEmpty())
        assertFalse(ask2.hasLines)
        assertFalse(ask2.aiConfigured)

        // ---- Podcasting 2.0 ----
        assertNull(ExpressiveMapping.extras(emptyList(), emptyList()))
        // 只有人物没有音源也算扩展块（都空才返回 null）
        assertEquals(1, ExpressiveMapping.extras(listOf(Person(name = "  ")), emptyList())!!.persons.size)
        val extras = ExpressiveMapping.extras(
            persons = listOf(
                Person(name = "Tom Holland", role = "主持", group = "The Rest Is History"),
                Person(name = "", role = "", group = ""),
            ),
            alternates = listOf(
                Alternate(video = true, title = "Video edition", kind = "video/mp4", bytes = 812_000_000L, uri = "https://example.invalid/v.mp4"),
                Alternate(video = false, title = "", kind = "audio/mpeg", bytes = 500_000L, uri = "https://example.invalid/a.mp3"),
                Alternate(video = false, title = "", kind = "", bytes = 0L, uri = ""),
            ),
        )!!
        assertEquals(listOf("Tom Holland", "未具名"), extras.persons.map { it.name })
        assertEquals("主持 · The Rest Is History", extras.persons[0].sub)
        assertEquals("", extras.persons[1].sub)
        assertEquals(listOf("Video edition", "audio/mpeg", "未命名音源"), extras.alternates.map { it.title })
        assertEquals("视频 · video/mp4 · 774.4 MB", extras.alternates[0].meta)
        assertEquals("音频 · audio/mpeg · 488 KB", extras.alternates[1].meta)
        assertEquals("音频", extras.alternates[2].meta)
        assertEquals("https://example.invalid/v.mp4", extras.alternates[0].uri)

        // ---- 离线语音转写 ----
        val asr = ExpressiveMapping.asrPanel(
            modelReady = false, modelError = "网络超时", modelStage = "正在解压模型", modelFraction = 0.4f,
            modelSizeLabel = "42.0 MB", local = false, transcribing = false, stage = "离线转写中",
            fraction = null, resultCount = null, hasCache = false, error = "识别失败",
            downloadFraction = null, downloadedLabel = "0 MB", hasAudio = true,
        )
        assertFalse(asr.modelReady)
        assertTrue(asr.modelDownloading)
        assertEquals("正在解压模型", asr.modelStage)
        assertEquals(0.4f, asr.modelFraction, 0.0001f)
        assertEquals("网络超时", asr.modelError)
        assertEquals("识别失败", asr.error)
        assertEquals("42.0 MB", asr.modelSizeLabel)
        // 就绪 + 本机音频 + 转写中：不显示模型下载态；进度越界夹到 0..1
        val asr2 = ExpressiveMapping.asrPanel(
            modelReady = true, modelError = "", modelStage = "", modelFraction = 0.9f,
            modelSizeLabel = "42.0 MB", local = true, transcribing = true, stage = "正在识别第 2 段",
            fraction = 1.6f, resultCount = null, hasCache = false, error = null,
            downloadFraction = 0.35f, downloadedLabel = "38.1 MB", hasAudio = true,
        )
        assertFalse(asr2.modelDownloading)
        assertEquals(0f, asr2.modelFraction, 0.0001f)
        assertNull(asr2.modelError)
        assertTrue(asr2.local)
        assertTrue(asr2.transcribing)
        assertEquals("正在识别第 2 段", asr2.stage)
        assertEquals(1f, asr2.fraction, 0.0001f)
        assertEquals(0.35f, asr2.downloadFraction!!, 0.0001f)
        // 空阶段文案走默认；结果句数 / 缓存透传
        val asr3 = ExpressiveMapping.asrPanel(
            modelReady = true, modelError = null, modelStage = "", modelFraction = null,
            modelSizeLabel = "42.0 MB", local = true, transcribing = false, stage = "",
            fraction = null, resultCount = 12, hasCache = true, error = null,
            downloadFraction = null, downloadedLabel = "38.1 MB", hasAudio = false,
        )
        assertEquals("离线转写中", asr3.stage)
        assertEquals(0f, asr3.fraction, 0.0001f)
        assertEquals(12, asr3.resultCount)
        assertTrue(asr3.hasCache)
        assertNull(asr3.downloadFraction)
        assertFalse(asr3.hasAudio)

        // ---- 汇总 ----
        val panels = ExpressiveMapping.episodePanels(ad = ad, ask = ask, extras = extras, asr = asr)
        assertEquals(ad, panels.ad)
        assertEquals(ask, panels.ask)
        assertEquals(extras, panels.extras)
        assertEquals(asr, panels.asr)
        val bare = ExpressiveMapping.episodePanels(ad = null, ask = ask2, extras = null, asr = asr3)
        assertNull(bare.ad)
        assertNull(bare.extras)
    }

    /* ------------------------------------------------------------ 实时识别 */

    @Test
    fun live_asr_mapping_covers_lines_paused_clamps_and_labels() {
        assertEquals("跟随播放", ExpressiveMapping.advanceLabel(0))
        assertEquals("15 秒", ExpressiveMapping.advanceLabel(15))
        assertEquals("1 分钟", ExpressiveMapping.advanceLabel(60))
        assertEquals("5 分钟", ExpressiveMapping.advanceLabel(300))
        assertEquals("45 秒", ExpressiveMapping.advanceLabel(45))
        assertEquals(listOf(0, 15, 30, 60, 120, 300), ExpressiveMapping.ADVANCE_OPTIONS.map { it.first })

        // 单集实时识别（stream=false）：行带 m:ss 时钟；提前量保留；进度夹紧；直播暂停判定不生效
        val running = ExpressiveMapping.liveAsr(
            on = true, episodeId = "ep-0", stream = false, err = false,
            text = "So the question is whether…",
            lines = listOf(
                LiveLine(atSec = 0.0, text = "First line."),
                LiveLine(atSec = 65.4, text = "Second line."),
                LiveLine(atSec = 3725.0, text = "Third line."),
            ),
            aheadSec = 60.0, progress = 1.4f, playbackStalledPaused = true,
            leadSecs = 60, moduleOn = true,
        )
        assertTrue(running.on)
        assertTrue(running.visible)
        assertFalse(running.err)
        assertFalse(running.paused) // 非直播流不标「已暂停」
        assertEquals(listOf("0:00", "1:05", "62:05"), running.lines.map { it.clock })
        assertEquals(listOf(0.0, 65.4, 3725.0), running.lines.map { it.atSec })
        assertEquals("Third line.", running.lines.last().text)
        assertEquals(60.0, running.aheadSec, 0.0001)
        assertEquals(1f, running.progress, 0.0001f)
        assertEquals(60, running.leadSecs)
        assertTrue(running.here("ep-0"))
        assertFalse(running.here("ep-1"))
        assertFalse(running.here(null))

        // 直播流 + 普通暂停 → paused；提前量负数夹到 0；进度负数夹到 0
        val streamPaused = ExpressiveMapping.liveAsr(
            on = true, episodeId = "radio:r1", stream = true, err = false, text = "",
            lines = emptyList(), aheadSec = -3.0, progress = -0.2f, playbackStalledPaused = true,
            leadSecs = 9999, moduleOn = true,
        )
        assertTrue(streamPaused.stream)
        assertTrue(streamPaused.paused)
        assertEquals(0.0, streamPaused.aheadSec, 0.0001)
        assertEquals(0f, streamPaused.progress, 0.0001f)
        assertEquals(600, streamPaused.leadSecs)
        assertTrue(streamPaused.here("radio:r1"))
        assertFalse(
            ExpressiveMapping.liveAsr(
                on = true, episodeId = "radio:r1", stream = true, err = false, text = "",
                lines = emptyList(), aheadSec = 0.0, progress = 0.5f, playbackStalledPaused = false,
                leadSecs = 0, moduleOn = true,
            ).paused
        )

        // 错误态：进度归零、不可见判定为 true（出错但会话仍在时条要出现）；停止且无错 → 不可见
        val failed = ExpressiveMapping.liveAsr(
            on = true, episodeId = "ep-0", stream = false, err = true, text = "模型文件缺失",
            lines = emptyList(), aheadSec = 10.0, progress = 0.8f, playbackStalledPaused = false,
            leadSecs = 30, moduleOn = true,
        )
        assertTrue(failed.visible)
        assertEquals(0f, failed.progress, 0.0001f)
        assertTrue(failed.here("ep-0")) // 出错但会话仍在（on=true）：与经典 live-on 同口径，仍接管文字稿区

        val idle = ExpressiveMapping.liveAsr(
            on = false, episodeId = null, stream = false, err = false, text = "",
            lines = emptyList(), aheadSec = 0.0, progress = 0f, playbackStalledPaused = false,
            leadSecs = 60, moduleOn = false,
        )
        assertFalse(idle.visible)
        assertFalse(idle.moduleOn)
    }

    /* ------------------------------------------------------------ 学习卡片 */

    @Test
    fun cards_mapping_covers_gate_no_episode_transcript_states_and_pick() {
        val s = show("s1")
        val e = episode("e1", "s1", title = "记忆的傲慢")
        fun line(i: Int, start: Double, en: String = "Sentence $i.", zh: String = "第 $i 句。") =
            TranscriptLine(index = i, startSec = start, endSec = start + 5.0, en = en, zh = zh, words = emptyList())

        // 插件停用：只给停用态，不带单集信息
        val off = ExpressiveMapping.cards(
            enabled = false, ep = e, show = s, transcriptReady = true, transcriptError = null, transcriptLines = emptyList(),
        )
        assertFalse(off.enabled)
        assertNull(off.episodeId)
        assertTrue(off.lines.isEmpty())

        // 没有选中的单集：不带旧错误 / 加载态
        val none = ExpressiveMapping.cards(
            enabled = true, ep = null, show = null, transcriptReady = false, transcriptError = "旧错误", transcriptLines = emptyList(),
        )
        assertTrue(none.enabled)
        assertNull(none.episodeId)
        assertFalse(none.loading)
        assertNull(none.error)
        val noShow = ExpressiveMapping.cards(
            enabled = true, ep = e, show = null, transcriptReady = true, transcriptError = null, transcriptLines = emptyList(),
        )
        assertNull(noShow.episodeId)

        // 文字稿加载中 / 失败 / 就绪
        val loading = ExpressiveMapping.cards(
            enabled = true, ep = e, show = s, transcriptReady = false, transcriptError = null, transcriptLines = emptyList(),
        )
        assertEquals("e1", loading.episodeId)
        assertEquals("记忆的傲慢", loading.episodeTitle)
        assertEquals("节目 s1", loading.showName)
        assertTrue(loading.loading)
        assertNull(loading.error)
        assertFalse(loading.ready)
        assertEquals(s, loading.show)

        val failed = ExpressiveMapping.cards(
            enabled = true, ep = e, show = s, transcriptReady = false, transcriptError = " 网络出错 ", transcriptLines = emptyList(),
        )
        assertFalse(failed.loading)
        assertEquals(" 网络出错 ", failed.error)
        assertTrue(ExpressiveMapping.cards(
            enabled = true, ep = e, show = s, transcriptReady = false, transcriptError = "   ", transcriptLines = emptyList(),
        ).loading)

        val lines = listOf(
            line(0, 0.0),
            line(1, 65.0),
            line(2, 130.0, en = "", zh = "只有中文"),
            line(3, 195.0),
            line(4, 260.0),
            line(5, 325.0),
            line(6, 1687.0),
        )
        val ready = ExpressiveMapping.cards(
            enabled = true, ep = e, show = s, transcriptReady = true, transcriptError = "忽略", transcriptLines = lines,
        )
        assertTrue(ready.ready)
        assertFalse(ready.loading)
        assertNull(ready.error)
        assertEquals(4, ready.lines.size)
        assertEquals(4, ready.lines.map { it.index }.distinct().size)
        assertFalse(ready.lines.any { it.index == 2 })
        assertEquals("0:00", ready.lines.first().clock)
        assertTrue(ready.lines.all { it.en.isNotBlank() && it.zh.isNotBlank() })
        assertTrue(ready.lines.zipWithNext().all { (a, b) -> a.startSec < b.startSec })
        assertEquals(ready.lines.map { it.index }, ready.lines.map { l -> l.index }.sorted())

        // 就绪但没有中英文完整的句子
        val empty = ExpressiveMapping.cards(
            enabled = true, ep = e, show = s, transcriptReady = true, transcriptError = null,
            transcriptLines = listOf(line(0, 0.0, en = "", zh = "只有中文"), line(1, 10.0, en = "Only English.", zh = "  ")),
        )
        assertTrue(empty.ready)
        assertTrue(empty.lines.isEmpty())
    }

    /* ------------------------------------------------------------ 查词 */

    @Test
    fun word_lookup_mapping_extracts_words_and_builds_card() {
        val text = "The plates are shifting, don't they?"
        // 单词中间 / 单词首字母 → 同一个词
        assertEquals("plates", ExpressiveMapping.wordAt(text, text.indexOf("pl")))
        assertEquals("plates", ExpressiveMapping.wordAt(text, text.indexOf("es")))
        // 落在词尾标点上 → 回退到前一个字母所在的词
        assertEquals("shifting", ExpressiveMapping.wordAt(text, text.indexOf(",")))
        assertEquals("they", ExpressiveMapping.wordAt(text, text.indexOf("?")))
        // 词内撇号保留
        assertEquals("don't", ExpressiveMapping.wordAt(text, text.indexOf("n'")))
        assertEquals("don't", ExpressiveMapping.wordAt(text, text.indexOf("'t")))
        // 首尾引号被去掉
        assertEquals("hello", ExpressiveMapping.wordAt("'hello' world", 1))
        assertEquals("world", ExpressiveMapping.wordAt("'hello' world", 10))
        // 当前位置是标点：回退到前一个字母所在的词
        assertEquals("plates", ExpressiveMapping.wordAt("plates.x", 6))
        // 越界下标夹到有效范围
        assertEquals("they", ExpressiveMapping.wordAt(text, 999))
        assertEquals("The", ExpressiveMapping.wordAt(text, -5))
        // 没有字母 → null；空串 → null
        assertNull(ExpressiveMapping.wordAt("", 0))
        assertNull(ExpressiveMapping.wordAt(" — 123 ?", 3))
        assertNull(ExpressiveMapping.wordRangeAt("", 0))
        assertEquals("plates", "The plates are shifting, don't they?".substring(
            ExpressiveMapping.wordRangeAt(text, text.indexOf("pl"))!!.first,
            ExpressiveMapping.wordRangeAt(text, text.indexOf("pl"))!!.last + 1,
        ))

        // 查词卡：未收录 → existingKnown=null、saved=false、无已存释义
        val fresh = ExpressiveMapping.wordCard(
            word = "plates", episodeId = "ep-0", sentenceEn = "The plates are shifting.",
            sentenceZh = "板块正在移动。", startSec = 28.7, existingKnown = null, existingMeaning = "",
            hint = "疑似复数或第三人称单数形式", aiConfigured = false,
        )
        assertEquals("plates", fresh.word)
        assertEquals("ep-0", fresh.episodeId)
        assertEquals("The plates are shifting.", fresh.sentenceEn)
        assertEquals("板块正在移动。", fresh.sentenceZh)
        assertEquals(28.7, fresh.startSec, 0.0001)
        assertNull(fresh.existingKnown)
        assertFalse(fresh.saved)
        assertEquals("", fresh.existingMeaning)
        assertEquals("疑似复数或第三人称单数形式", fresh.hint)
        assertFalse(fresh.aiConfigured)

        // 已收录（学习中 / 已掌握）：saved=true，带已存释义与状态
        val learning = ExpressiveMapping.wordCard(
            word = "plates", episodeId = "ep-0", sentenceEn = "The plates are shifting.",
            sentenceZh = "", startSec = 28.7, existingKnown = false, existingMeaning = "板块",
            hint = "", aiConfigured = true,
        )
        assertTrue(learning.saved)
        assertEquals(false, learning.existingKnown)
        assertEquals("板块", learning.existingMeaning)
        assertTrue(learning.aiConfigured)

        val known = ExpressiveMapping.wordCard(
            word = "plates", episodeId = "ep-0", sentenceEn = "The plates are shifting.",
            sentenceZh = "", startSec = 28.7, existingKnown = true, existingMeaning = "板块",
            hint = "", aiConfigured = true,
        )
        assertTrue(known.saved)
        assertEquals(true, known.existingKnown)

        // 三态：已忽略仍算已收录，但 status=Ignored、existingKnown=false
        val ignored = ExpressiveMapping.wordCard(
            word = "plates", episodeId = "ep-0", sentenceEn = "The plates are shifting.",
            sentenceZh = "", startSec = 28.7, existingKnown = false, existingMeaning = "板块",
            hint = "", aiConfigured = true, existingIgnored = true,
        )
        assertTrue(ignored.saved)
        assertEquals(false, ignored.existingKnown)
        assertEquals(VocabStatus.Ignored, ignored.existingStatus)
        assertEquals(VocabStatus.Learning, learning.existingStatus)
        assertEquals(VocabStatus.Known, known.existingStatus)
        assertNull(fresh.existingStatus)
    }

    /* ------------------------------------------------------------ 分享面板 */

    @Test
    fun share_mapping_builds_title_stamp_links_and_shortens() {
        val sh = show("s1").copy(feedUrl = "https://example.invalid/feed.xml")
        val ep = episode("e1", "s1", title = "记忆的傲慢", dur = 600)
        val a = ExpressiveMapping.share("e1", sh, ep, 125)
        assertEquals("e1", a.episodeId)
        assertEquals("记忆的傲慢 — 节目 s1", a.title)
        assertEquals("2:05", a.stamp)
        // 音频直链优先
        assertEquals("https://example.invalid/e1.mp3", a.link)
        assertEquals(a.link, a.linkShort)
        assertEquals("https://example.invalid/e1.mp3?t=125", a.atLink)
        assertEquals(a.atLink, a.atLinkShort)
        assertEquals(125, a.positionSec)
        assertTrue(a.episode === ep)
        assertTrue(a.show === sh)

        // 当前位置夹到 [0, 时长]；负数归 0
        val over = ExpressiveMapping.share("e1", sh, ep, 9999)
        assertEquals(600, over.positionSec)
        assertEquals("10:00", over.stamp)
        assertEquals("https://example.invalid/e1.mp3?t=600", over.atLink)
        assertEquals(0, ExpressiveMapping.share("e1", sh, ep, -8).positionSec)

        // 没有音频直链 → 退回节目 feed
        val noAudio = episode("e2", "s1", title = "无音频", dur = 600).copy(audioUrl = null)
        val feedOnly = ExpressiveMapping.share("e2", sh, noAudio, 61)
        assertEquals("https://example.invalid/feed.xml", feedOnly.link)
        assertEquals("https://example.invalid/feed.xml?t=61", feedOnly.atLink)

        // 链接短显：≤50 原样；>50 截 47 + …
        assertEquals("x".repeat(50), ExpressiveMapping.shareShort("x".repeat(50)))
        val long = "https://example.invalid/" + "a".repeat(60)
        assertEquals(48, ExpressiveMapping.shareShort(long).length)
        assertEquals(long.take(47) + "…", ExpressiveMapping.shareShort(long))

        // 无任何 URL：链接退回纯文本「节目 — 标题」，带时间戳后缀 · m:ss
        val bareShow = show("s2").copy(name = "孤岛")
        val bareEp = episode("e3", "s2", title = "一期", dur = 300).copy(audioUrl = null)
        val bare = ExpressiveMapping.share("e3", bareShow, bareEp, 65)
        assertEquals("孤岛 — 一期", bare.link)
        assertEquals("孤岛 — 一期 · 1:05", bare.atLink)
        assertEquals("一期 — 孤岛", bare.title)
        assertEquals("1:05", bare.stamp)
    }

    /* ------------------------------------------------------------ 电台直播播放页 / 歌词 */

    @Test
    fun radio_player_maps_subtitle_now_playing_schedule_and_route_count() {
        val zone = ZoneId.of("Europe/Amsterdam")
        fun at(hour: Int, minute: Int): Long =
            ZonedDateTime.of(2026, 12, 26, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
        val station = RadioStation(
            id = "fip",
            name = "FIP",
            url = "https://ice.example/fip",
            tags = "音乐 · 爵士",
            country = "法国",
            city = "巴黎",
            altUrls = listOf("https://alt1.example/fip", "https://alt2.example/fip"),
            lyricsOffsetMs = -1500,
        )
        val schedule = RadioSchedule(
            providerId = "p",
            providerLabel = "P",
            zoneId = zone.id,
            day = "2026-12-26",
            programs = listOf(
                RadioProgram(480, 600, "早间新闻", "主播甲"),
                RadioProgram(600, 720, "文化访谈", "主播乙"),
            ),
            fetchedAt = 0L,
        )
        val now = RadioNowPlaying(
            stationId = "fip",
            title = "So What",
            artist = "Miles Davis",
            album = "Kind of Blue",
            source = "SomaFM",
            fetchedAt = 123456L,
        )
        val rp = ExpressiveMapping.radioPlayer(
            station = station,
            isFavorite = true,
            playing = true,
            buffering = false,
            error = null,
            nowPlaying = now,
            schedule = schedule,
            scheduleLoading = true,
            mediaId = "radio:fip",
            nowMs = at(10, 30),
        )
        assertEquals("fip", rp.station.id)
        assertTrue(rp.station.isLive)
        assertTrue(rp.station.isFavorite)
        assertEquals("法国 · 巴黎 · 音乐 · 爵士", rp.subtitle)
        assertEquals("So What", rp.nowTitle)
        assertEquals("Miles Davis", rp.nowArtist)
        assertEquals("Miles Davis · Kind of Blue", rp.nowSecondary)
        assertEquals("SomaFM", rp.nowSource)
        assertEquals(123456L, rp.nowFetchedAt)
        assertEquals("文化访谈", rp.scheduleCurrent)
        assertEquals("还有 90 分钟", rp.scheduleLine)
        assertEquals("", rp.scheduleNext)
        assertEquals(0.25f, rp.scheduleProgress, 0.001f)
        assertTrue(rp.scheduleUpcoming.isEmpty())
        assertFalse(rp.scheduleLoading) // 已有节目单时不再显示加载态
        assertEquals(3, rp.routeCount) // 主线路 + 2 条备用线路
        assertEquals("radio:fip", rp.mediaId)
        assertEquals(-1500L, rp.lyricsOffsetMs)
        assertTrue(rp.playing)
        assertFalse(rp.buffering)
        assertNull(rp.error)

        // 无节目单 + 加载中 → scheduleLoading；无在播元数据 → 空串；无备用线路 → 1 条；副标题兜底「网络电台」
        val bare = RadioStation(id = "x", name = "X", url = "https://x.example/live")
        val loading = ExpressiveMapping.radioPlayer(
            station = bare,
            isFavorite = false,
            playing = false,
            buffering = true,
            error = "连接超时",
            nowPlaying = null,
            schedule = null,
            scheduleLoading = true,
            mediaId = "radio:x",
            nowMs = at(10, 30),
        )
        assertEquals("网络电台", loading.subtitle)
        assertTrue(loading.scheduleLoading)
        assertEquals("", loading.scheduleCurrent)
        assertEquals("", loading.scheduleLine)
        assertEquals(0f, loading.scheduleProgress)
        assertTrue(loading.scheduleUpcoming.isEmpty())
        assertEquals("", loading.scheduleNext)
        assertEquals("", loading.nowTitle)
        assertEquals("", loading.nowSecondary)
        assertEquals(0L, loading.nowFetchedAt)
        assertEquals(1, loading.routeCount)
        assertEquals("连接超时", loading.error)
        assertTrue(loading.buffering)

        // 只有下一档节目（第一档还没开始）→ scheduleNext「即将播出 · HH:mm · 标题」
        val upcoming = ExpressiveMapping.radioPlayer(
            station = bare,
            isFavorite = false,
            playing = true,
            buffering = false,
            error = null,
            nowPlaying = null,
            schedule = schedule,
            scheduleLoading = false,
            mediaId = "radio:x",
            nowMs = at(7, 0),
        )
        assertEquals("", upcoming.scheduleCurrent)
        assertEquals("", upcoming.scheduleLine)
        assertEquals("即将播出 · 08:00 · 早间新闻", upcoming.scheduleNext)
        assertEquals(0f, upcoming.scheduleProgress)
        assertEquals(listOf("08:00 早间新闻", "10:00 文化访谈"), upcoming.scheduleUpcoming)
    }

    @Test
    fun radio_schedule_summary_handles_current_with_next_upcoming_only_and_empty() {
        val zone = ZoneId.of("Europe/Amsterdam")
        fun at(hour: Int, minute: Int): Long =
            ZonedDateTime.of(2026, 12, 26, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
        val schedule = RadioSchedule(
            providerId = "p",
            providerLabel = "P",
            zoneId = zone.id,
            day = "2026-12-26",
            programs = listOf(
                RadioProgram(480, 600, "早间新闻", "主播甲"),
                RadioProgram(600, 720, "文化访谈", "主播乙"),
            ),
            fetchedAt = 0L,
        )
        // 正在播出第一档 + 下一档：剩余分钟 + 「接下来 HH:mm 标题」
        assertEquals(
            Triple("早间新闻", "还有 100 分钟 · 接下来 10:00 文化访谈", ""),
            ExpressiveMapping.radioScheduleSummary(schedule, at(8, 20)),
        )
        // 节目进度 = 已播分钟 / 本档时长（08:20 在 08:00–10:00 里 = 20/120）
        assertEquals(20f / 120f, ExpressiveMapping.radioScheduleProgress(schedule, at(8, 20)), 0.001f)
        // 接下来几档只取当前档之后的节目，带 HH:mm
        assertEquals(listOf("10:00 文化访谈"), ExpressiveMapping.radioScheduleUpcoming(schedule, at(8, 20)))
        assertEquals(0.25f, ExpressiveMapping.radioScheduleProgress(schedule, at(10, 30)), 0.001f)
        assertTrue(ExpressiveMapping.radioScheduleUpcoming(schedule, at(10, 30)).isEmpty())
        assertEquals(0f, ExpressiveMapping.radioScheduleProgress(schedule, at(7, 0)))
        assertEquals(listOf("08:00 早间新闻", "10:00 文化访谈"), ExpressiveMapping.radioScheduleUpcoming(schedule, at(7, 0)))
        assertEquals(0f, ExpressiveMapping.radioScheduleProgress(null, at(10, 30)))
        assertTrue(ExpressiveMapping.radioScheduleUpcoming(null, at(10, 30)).isEmpty())
        // 正在播最后一档：没有下一档，只剩剩余分钟
        assertEquals(
            Triple("文化访谈", "还有 90 分钟", ""),
            ExpressiveMapping.radioScheduleSummary(schedule, at(10, 30)),
        )
        // 第一档未开始：只有「即将播出」
        assertEquals(
            Triple("", "", "即将播出 · 08:00 · 早间新闻"),
            ExpressiveMapping.radioScheduleSummary(schedule, at(7, 0)),
        )
        // 全部播完：三段空
        assertEquals(Triple("", "", ""), ExpressiveMapping.radioScheduleSummary(schedule, at(13, 0)))
        // 无节目单：三段空
        assertEquals(Triple("", "", ""), ExpressiveMapping.radioScheduleSummary(null, at(10, 30)))
    }

    @Test
    fun radio_lyric_key_versions_active_index_and_preferred() {
        // 匹配键：艺人|歌名转小写并裁空白；无歌名 → 空串；无艺人 → 前导竖线
        assertEquals("miles davis|so what", ExpressiveMapping.radioLyricKey("Miles Davis", " So What "))
        assertEquals("|so what", ExpressiveMapping.radioLyricKey(null, "So What"))
        assertEquals("", ExpressiveMapping.radioLyricKey("Miles Davis", "   "))
        assertEquals("", ExpressiveMapping.radioLyricKey("Miles Davis", null))

        val synced = RadioLyricsVersion(
            id = "1",
            trackName = "So What",
            artistName = "Miles Davis",
            albumName = "Kind of Blue",
            durationSec = 562L,
            lyrics = RadioLyrics(true, listOf(RadioLyricLine(0L, "a"), RadioLyricLine(2500L, "b"))),
        )
        val plain = RadioLyricsVersion(
            id = "2",
            trackName = "So What",
            artistName = "Miles Davis",
            albumName = "",
            durationSec = 562L,
            lyrics = RadioLyrics(false, listOf(RadioLyricLine(0L, "a"))),
        )
        val emptyMeta = RadioLyricsVersion(
            id = "3",
            trackName = " ",
            artistName = "",
            albumName = "",
            durationSec = 0L,
            lyrics = RadioLyrics(false, emptyList()),
        )
        // 版本标题 / 同步标记 / 行映射
        val mapped = ExpressiveMapping.radioLyricVersions(listOf(plain, synced, emptyMeta))
        assertEquals(
            listOf("So What · Miles Davis", "So What · Miles Davis · Kind of Blue", "歌词版本"),
            mapped.map { it.title },
        )
        assertEquals(listOf(false, true, false), mapped.map { it.synced })
        assertEquals(listOf("a"), mapped[0].lines.map { it.text })
        assertEquals(listOf(0L, 2500L), mapped[1].lines.map { it.timeMs })
        assertTrue(mapped[2].lines.isEmpty())

        // 默认版本：优先同步版（即使不在 0 位）；无同步版取第 0 条；无版本 -1
        assertEquals(1, ExpressiveMapping.preferredLyricIndex(listOf(plain, synced)))
        assertEquals(0, ExpressiveMapping.preferredLyricIndex(listOf(plain, emptyMeta)))
        assertEquals(-1, ExpressiveMapping.preferredLyricIndex(emptyList()))

        // 逐行时间轴当前高亮：最后一条 timeMs ≤ posMs；都在后面为 -1；空列表 -1
        val lines = mapped[1].lines
        assertEquals(-1, ExpressiveMapping.activeLyricIndex(lines, -1L))
        assertEquals(0, ExpressiveMapping.activeLyricIndex(lines, 0L))
        assertEquals(0, ExpressiveMapping.activeLyricIndex(lines, 2499L))
        assertEquals(1, ExpressiveMapping.activeLyricIndex(lines, 2500L))
        assertEquals(1, ExpressiveMapping.activeLyricIndex(lines, 999_999L))
        assertEquals(-1, ExpressiveMapping.activeLyricIndex(emptyList(), 5000L))
    }

    @Test
    fun vocab_sorted_newest_first_and_fields_trimmed() {
        val mapped = ExpressiveMapping.vocab(
            listOf(
                VocabItem(" old ", " 旧释义 ", "ep1", " ctx ", 1.0, known = true, at = 100L),
                VocabItem("new", "", "ep2", "", 0.0, known = false, at = 300L),
                VocabItem(" mid ", "  ", "ep3", "  ", 0.0, known = false, at = 200L),
                VocabItem("skip", "跳过", "ep4", "", 0.0, known = false, at = 50L, ignored = true),
            ),
        )
        // 按加入时间倒序（最新在前）
        assertEquals(listOf("new", "mid", "old", "skip"), mapped.map { it.word })
        assertEquals(listOf(300L, 200L, 100L, 50L), mapped.map { it.at })

        // 字段去首尾空白；释义空保留空串（界面显示占位）；已掌握 / 语境句带出
        assertEquals("", mapped[0].meaning)
        assertEquals("old", mapped[2].word)
        assertEquals("旧释义", mapped[2].meaning)
        assertTrue(mapped[2].known)
        assertEquals("ctx", mapped[2].context)
        assertEquals("mid", mapped[1].word)
        assertEquals("", mapped[1].meaning)
        assertEquals("", mapped[1].context)
        // 已忽略态映射与三态索引（正文下划线/降透明用）
        val ignored = mapped[3]
        assertTrue(ignored.ignored)
        assertFalse(ignored.known)
        assertEquals(VocabStatus.Ignored, ignored.status)
        val marks = ExpressiveMapping.vocabMarks(
            listOf(
                VocabItem("Old", "", "", "", 0.0, known = true, at = 1L),
                VocabItem("new", "", "", "", 0.0, known = false, at = 2L),
                VocabItem("skip", "", "", "", 0.0, known = false, at = 3L, ignored = true),
            )
        )
        assertEquals(VocabStatus.Known, marks["old"])
        assertEquals(VocabStatus.Learning, marks["new"])
        assertEquals(VocabStatus.Ignored, marks["skip"])

        assertTrue(ExpressiveMapping.vocab(emptyList()).isEmpty())
    }

    @Test
    fun vocab_marks_index_maps_trimmed_lowercase_keys() {
        // 正文逐词查表用的小写 key；空列表返回空表（不发散内存）
        assertTrue(ExpressiveMapping.vocabMarks(emptyList()).isEmpty())
        val marks = ExpressiveMapping.vocabMarks(
            listOf(VocabItem("  Resilience ", "", "", "", 0.0, known = false, at = 1L)),
        )
        assertEquals(setOf("resilience"), marks.keys)
        assertEquals(VocabStatus.Learning, marks["resilience"])
    }

    @Test
    fun stationsLazy_keeps_small_lists_eager_and_maps_large_catalogs_on_demand() {
        val small = listOf(RadioStation(id = "a", name = "A", url = "https://a"))
        val eager = ExpressiveMapping.stationsLazy({ small }, setOf("a"), null)
        assertEquals(1, eager.size)
        assertTrue(eager[0].isFavorite)

        // 大目录（> 256）：返回 O(1) 懒视图，get 时才映射，不预生成 3.8 万个 ExStation
        val big = List(300) { i -> RadioStation(id = "s$i", name = " S$i ", url = "https://x/$i", country = "US", tags = "jazz") }
        val lazyList = ExpressiveMapping.stationsLazy({ big }, emptySet(), "s1")
        assertEquals(300, lazyList.size)
        assertEquals("S1", lazyList[1].name)
        assertTrue(lazyList[1].isLive)
        assertFalse(lazyList[2].isLive)
        assertNotNull(lazyList[1].meta)
        // 按需映射：每次 get 现算，而不是缓存了 300 个对象
        assertNotSame(lazyList[1], lazyList[1])
        // 身份相等：两个状态实例比较时不逐项映射整份目录
        val other = ExpressiveMapping.stationsLazy({ big }, emptySet(), "s1")
        assertFalse(lazyList == other)

        // 释放目录后懒视图自动变空：取值器不钉住旧列表
        var current = big
        val live = ExpressiveMapping.stationsLazy({ current }, emptySet(), null)
        assertEquals(300, live.size)
        current = emptyList()
        assertEquals(0, live.size)
    }
}