package com.myt.cover.theme.expressive

import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.ChartParsing
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.OnlinePodcastHit
import com.myt.cover.data.ProgramTiming
import com.myt.cover.data.RadioLyricsRules
import com.myt.cover.data.RadioLyricsVersion
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleRules
import com.myt.cover.data.RadioStation
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.data.ShareRules
import com.myt.cover.model.Alternate
import com.myt.cover.model.Episode
import com.myt.cover.model.Person
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine
import com.myt.cover.playback.DayEpisodeUse
import com.myt.cover.playback.LastPlayed
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenOverview
import com.myt.cover.playback.ListeningSummary
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.playback.LiveLine
import com.myt.cover.playback.ShowListening
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.Excerpt
import kotlin.math.roundToInt
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.PodcastExtras
import com.myt.cover.reader.StudyCards
import com.myt.cover.reader.VocabItem
import com.myt.cover.reader.VocabStatus
import com.myt.cover.reader.VocabStore
import com.myt.cover.ui.WordSelection
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 单集收听标记（节目详情行用）：由 VM 的进度 / 播放态派生，纯数据便于单测。 */
data class ExEpisodeFlags(
    val isCurrent: Boolean = false,
    val playing: Boolean = false,
    val finished: Boolean = false,
    val partial: Boolean = false,
    val fraction: Float = 0f,
    val downloaded: Boolean = false,
)

/**
 * 领域模型 → 表现力主题状态 的纯映射（桥接层与单测共用；不碰 Android、不碰 ViewModel）。
 * 迁移时这一层决定"既有数据如何变成主题要的形状"：全部是纯函数，可单测、可回退。
 */
object ExpressiveMapping {
    private val HASH_NO = Regex("""#(\d{1,4})""")
    private val EPISODE_NO = Regex("""Episode\s+(\d{1,4})""", RegexOption.IGNORE_CASE)
    private val LEAD_NO = Regex("""^(\d{1,4})\.\s""")

    /** 「试试搜索」推荐词（同经典 SearchOverlay 的 SEARCH_TRIES）；已在最近搜索里的词由状态层过滤掉。 */
    val SEARCH_TRIES: List<String> = listOf("剧本", "排练", "地铁图", "记忆", "算法")

    /** 搜索命中的节目行：名称 + 「主播 · 分类」（同经典 SearchShowRow 的 meta）。 */
    fun searchShowRow(show: Show, subscribed: Boolean): ExShowCard = ExShowCard(
        id = show.id,
        show = show,
        name = show.name,
        meta = listOf(show.host, show.cat).filter { it.isNotBlank() }.joinToString(" · "),
        cat = show.cat,
        subscribed = subscribed,
    )

    /** 在线目录命中映射：订阅态 + 该行是否正在订阅（对齐经典 SearchOnlineRow）。 */
    fun onlineHits(
        hits: List<OnlinePodcastHit>,
        subscribed: (OnlinePodcastHit) -> Boolean,
        busyKey: String?,
    ): List<ExOnlineHit> = hits.map { h ->
        ExOnlineHit(
            feedUrl = h.feedUrl,
            name = h.name,
            artist = h.artist,
            artworkUrl = h.artworkUrl,
            subscribed = subscribed(h),
            busy = busyKey == h.feedUrl,
        )
    }

    /** 期号标签：`#269` / `Episode 312` / `723. 标题` → `#312` / `#723`；无期号返回空串。 */
    fun episodeNumberLabel(title: String): String {
        HASH_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        EPISODE_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        LEAD_NO.find(title)?.groupValues?.get(1)?.let { return "#$it" }
        return ""
    }

    /**
     * 单集 → 主题条目。
     * `isNew`：该集是收件箱里的未读新单集（与首页「新」角标同源，取 `AppViewModel.inboxItems()` − `inboxReadIds`），
     * 不再是静态 `Show.unread` 种子字段。
     */
    fun toExEpisode(
        show: Show,
        episode: Episode,
        isFavorite: Boolean,
        isDownloaded: Boolean,
        isNew: Boolean = false,
    ): ExEpisode = ExEpisode(
        show = show,
        episode = episode,
        numberLabel = episodeNumberLabel(episode.title),
        isNew = isNew,
        isFavorite = isFavorite,
        isDownloaded = isDownloaded,
        chapters = episode.chapters,
    )

    /** 全部节目 × 全部单集 → 主题条目列表（保持原顺序；收藏 / 下载 / 未读新集取自主设置里的实时集合）。 */
    fun episodes(
        shows: List<Show>,
        episodesOf: (String) -> List<Episode>,
        favorites: Set<String>,
        downloaded: Set<String>,
        newIds: Set<String> = emptySet(),
    ): List<ExEpisode> = shows.flatMap { show ->
        episodesOf(show.id).map { ep ->
            toExEpisode(show, ep, ep.id in favorites, ep.id in downloaded, ep.id in newIds)
        }
    }

    /**
     * 已订阅播客的更新日历：规则计算交给 [ReleaseCalendarRules.snapshot]（优先星期排期，拟合不上按平均间隔），
     * 这里只把结果翻译成主题状态——已发布单集走 [toExEpisode]（保留收藏 / 下载 / 新集标记）。
     */
    fun calendar(
        shows: List<Show>,
        subscribedIds: Set<String>,
        episodesOf: (String) -> List<Episode>,
        favorites: Set<String>,
        downloaded: Set<String>,
        newIds: Set<String>,
        nowMs: Long,
        hiddenShowIds: Set<String> = emptySet(),
    ): ExCalendar {
        val allSubscribed = shows.filter { it.id in subscribedIds }
        val visible = allSubscribed.filter { it.id !in hiddenShowIds }
        val snap = ReleaseCalendarRules.snapshot(visible, episodesOf, nowMs)
        val byId = allSubscribed.associateBy { it.id }
        val released = snap.releasedByDay.mapValues { (_, eps) ->
            eps.mapNotNull { e ->
                val show = byId[e.showId] ?: return@mapNotNull null
                toExEpisode(show, e, e.id in favorites, e.id in downloaded, e.id in newIds)
            }
        }
        val predictions = snap.predictions.mapNotNull { p ->
            val show = byId[p.showId] ?: return@mapNotNull null
            ExShowPrediction(
                show = show,
                dueDayMs = p.dueDayMs,
                lastDayMs = p.lastDayMs,
                overdueDays = p.overdueDays,
                scheduleLabel = p.scheduleLabel,
                gapCount = p.gapCount,
            )
        }
        return ExCalendar(
            todayMs = snap.todayMs,
            releasedByDay = released,
            predictions = predictions,
            subscribed = allSubscribed.size,
            shown = visible.size,
            unpredicted = snap.unpredicted,
            filter = allSubscribed.map { ExCalendarShowOption(it, it.id !in hiddenShowIds) },
        )
    }

    /** App 的睡眠 key（off / 15 / 30 / 60 / end）→ 主题显示文案；`off` 与未知值返回 null（未开启）。 */
    fun sleepLabelFromKey(key: String): String? = when (key) {
        "15" -> "15 分钟"
        "30" -> "30 分钟"
        "60" -> "1 小时"
        "end" -> "播完本集"
        else -> null
    }

    /** 主题的「睡眠定时」按钮按 App 真实档位循环：off → 15 → 30 → 60 → end → off。 */
    fun nextSleepKey(current: String): String = when (current) {
        "off", "" -> "15"
        "15" -> "30"
        "30" -> "60"
        "60" -> "end"
        else -> "off"
    }

    /**
     * 队列里的相邻可播集：当前集在 [ids] 中时，沿 [delta]（+1 下一集 / -1 上一集）找最近一个 [playable] 的条目；
     * 当前集不在队列里、队列到头或方向上没有可播条目时返回 null（调用方退回本节目内切集）。
     */
    fun queueNeighbor(
        ids: List<String>,
        currentId: String?,
        delta: Int,
        playable: (String) -> Boolean = { true },
    ): String? {
        if (currentId == null || delta == 0) return null
        val start = ids.indexOf(currentId)
        if (start < 0) return null
        var i = start + delta
        while (i in ids.indices) {
            val id = ids[i]
            if (id != currentId && playable(id)) return id
            i += delta
        }
        return null
    }

    /** 倍速在 App 的档位表里循环，当前值不在表内时回落到第一档。 */
    fun nextSpeedIn(options: List<Float>, current: Float): Float {
        if (options.isEmpty()) return current
        val i = options.indexOfFirst { kotlin.math.abs(it - current) < 0.005f }
        return options[(i + 1) % options.size]
    }

    /** 节目收听行：目录里还找得到节目就挂上（出封面 + 分类），否则只用汇总里的节目名。 */
    private fun statShow(item: ShowListening, showOf: (String) -> Show?): ExStatShow {
        val show = showOf(item.showId)
        return ExStatShow(
            show = show,
            showId = item.showId,
            name = show?.name ?: item.showName,
            cat = show?.cat.orEmpty(),
            listenedMs = item.listenedMs,
            episodesListened = item.episodesListened,
        )
    }

    /**
     * 收听统计：App 的 `listenOverview()`（本月/本周/年度）+ `listeningSummary()`（累计/节目时长）→ 主题统计页。
     * 数值口径全程沿用领域层，主题只做形状转换。
     */
    fun stats(
        overview: ListenOverview,
        summary: ListeningSummary,
        progressCount: Int,
        showOf: (String) -> Show?,
        /** date(yyyy-MM-dd) -> 当天真实收听毫秒；用于最近 18 周热力图，缺省按全 0 生成。 */
        dayTotals: Map<String, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ExStats {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val heat = (HEATMAP_DAYS - 1 downTo 0).map { back ->
            val day = today.minusDays(back.toLong()).toString()
            ExStatHeat(date = day, totalMs = dayTotals[day] ?: 0L, today = back == 0)
        }
        return ExStats(
            monthTotalMs = overview.monthTotalMs,
            monthFinished = overview.monthFinished,
            monthRead = overview.monthRead,
            streakDays = overview.streakDays,
            weekBars = overview.weekBars.map { ExStatBar(it.date, it.label, it.dayOfMonth, it.totalMs, it.today) },
            monthTop = overview.topShows.map { statShow(it, showOf) },
            totalMs = summary.totalMs,
            listenedCount = summary.listenedCount,
            finishedCount = summary.finishedCount,
            progressCount = progressCount,
            topShows = summary.topShows.map { statShow(it, showOf) },
            year = overview.year,
            yearMonths = overview.yearMonths.map {
                ExStatMonth(it.month, it.totalMs, it.episodes, it.activeDays, it.averageDailyMs, it.current)
            },
            heatDays = heat,
        )
    }

    /** 首页「收听日历」热力图覆盖天数（18 周）。 */
    const val HEATMAP_DAYS: Int = 18 * 7

    /** 某天明细：App 的 DayEpisodeUse（逐集毫秒）→ 主题行（标题由 App 的 listenDayEpisodeTitle 解析）。 */
    fun statDayDetail(uses: List<DayEpisodeUse>, titleOf: (String) -> String): List<ExStatDayEpisode> =
        uses.map { ExStatDayEpisode(title = titleOf(it.episodeId), totalMs = it.totalMs) }

    /* ------------------------------------------------------------ 摘录与笔记 */

    private val NOTE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.getDefault())

    /** 摘录本：时间区间用主题时钟格式（0:12–0:28），出处「标题 · 节目」都缺省时「未知单集」。 */
    fun excerpts(items: List<Excerpt>): List<ExExcerptItem> = items.map { e ->
        ExExcerptItem(
            id = e.id,
            episodeId = e.episodeId,
            range = "${ExFormat.clock((e.start * 1000.0).toLong())}–${ExFormat.clock((e.end * 1000.0).toLong())}",
            text = e.text,
            source = listOf(e.title.trim(), e.showName.trim()).filter { it.isNotEmpty() }.joinToString(" · ").ifBlank { "未知单集" },
            startSec = e.start,
            endSec = e.end,
            episodeTitle = e.title.trim(),
            showName = e.showName.trim(),
        )
    }

    /** 书签：原句带引号；译文空则省略；出处「节目 · 第 N 秒」，节目名空时「未知节目」。 */
    fun bookmarks(items: List<BookmarkItem>): List<ExBookmarkItem> = items.map { b ->
        ExBookmarkItem(
            id = b.id,
            episodeId = b.episodeId,
            quote = "“${b.en.trim()}”",
            line = b.zh.trim(),
            source = "${b.showName.ifBlank { "未知节目" }} · 第 ${b.startSec.toInt().coerceAtLeast(0)} 秒",
            startSec = b.startSec,
            title = b.title.trim(),
        )
    }

    /**
     * 笔记：引用句带引号 + 正文 + 出处「节目 · M月d日 HH:mm」。
     * 节目名按经典笔记卡片同口径解析：目录里这集所属节目 → 回落 id 冒号前段（本地文件等）；
     * 解析不到时出处只剩时间。
     */
    fun notes(
        items: List<NoteItem>,
        zone: ZoneId = ZoneId.systemDefault(),
        showNameOf: (String) -> String,
    ): List<ExNoteItem> = items.map { n ->
        val date = Instant.ofEpochMilli(n.at).atZone(zone).format(NOTE_DATE)
        ExNoteItem(
            key = "${n.episodeId}:${n.at}",
            episodeId = n.episodeId,
            at = n.at,
            quote = "“${n.title.trim()}”",
            body = n.body.trim(),
            source = listOf(showNameOf(n.episodeId).trim(), date).filter { it.isNotEmpty() }.joinToString(" · "),
        )
    }

    /**
     * 生词本：按加入时间倒序（同经典 ReaderExtraPanel 的 vocab 分段）；释义空时保留空串由界面显示占位。
     * 单词 / 语境句去首尾空白，已掌握态原样带出。
     */
    fun vocab(items: List<VocabItem>): List<ExVocabItem> = items
        .sortedByDescending { it.at }
        .map { v ->
            ExVocabItem(
                word = v.word.trim(),
                meaning = v.meaning.trim(),
                known = v.known,
                context = v.context.trim(),
                at = v.at,
                ignored = v.ignored,
            )
        }

    /** 生词三态索引：正文按词形（小写去空白）查下划线/忽略态。 */
    fun vocabMarks(items: List<VocabItem>): Map<String, VocabStatus> =
        items.associate { VocabStore.keyOf(it.word) to it.status }

    /**
     * 收藏单集：遍历目录里的节目 × 单集，只留主设置 `favorites` 里的集（保持目录顺序，与经典收藏页同口径）。
     * 每项都带 `isFavorite = true`，下载标记取实时集合。
     */
    fun favorites(
        shows: List<Show>,
        episodesOf: (String) -> List<Episode>,
        favorites: Set<String>,
        downloaded: Set<String> = emptySet(),
    ): List<ExEpisode> = shows.flatMap { show ->
        episodesOf(show.id).filter { it.id in favorites }.map { ep ->
            toExEpisode(show, ep, isFavorite = true, isDownloaded = ep.id in downloaded)
        }
    }

    /**
     * 下载列表：`ids`（已下载 ∪ 下载中，已排序）→ 主题行。
     * 目录里已找不到的单集或节目跳过（与经典 `DownloadRow` 提前 return 同口径）。
     * 副标题：下载中「下载中 N% · 节目名」→ 已完成「42.3 MB · 节目名」→ 其余「未完成 · 节目名」。
     */
    fun downloads(
        ids: List<String>,
        episodeOf: (String) -> Episode?,
        showOf: (String) -> Show?,
        progress: Map<String, Float>,
        downloaded: Set<String>,
        bytesOf: (String) -> Long,
    ): List<ExDownloadItem> = ids.mapNotNull { id ->
        val ep = episodeOf(id) ?: return@mapNotNull null
        val show = showOf(ep.showId) ?: return@mapNotNull null
        val frac = progress[id]
        val downloading = frac != null
        val done = id in downloaded
        val fraction = (frac ?: 0f).coerceIn(0f, 1f)
        val label = when {
            downloading -> "下载中 ${(fraction * 100).toInt()}%"
            done -> ExFormat.bytes(bytesOf(id))
            else -> "未完成"
        }
        ExDownloadItem(
            id = id,
            show = show,
            title = ep.title,
            sub = "$label · ${show.name}",
            downloading = downloading,
            fraction = fraction,
            done = done,
        )
    }

    /**
     * 发现页派生（对应经典 DiscoverScreen）：
     * - 池子排除「外部源」节目；若全被排除则回退整表；
     * - 选中分类芯片后，排行榜 / 精选合集 / 本站目录全部按该分类派生（首屏立刻有反馈，而不是只有末尾的目录在变）；
     * - 排行榜：全部节目按单集数降序取前 8（同数保持目录顺序）；
     * - 精选合集：按分类节目数取前 2 个分类，各带前 3 个节目；
     * - 本站目录：分类芯片过滤后列出整份节目目录。
     */
    fun discover(
        shows: List<Show>,
        episodesCount: (String) -> Int,
        subscribed: (String) -> Boolean,
        chip: String?,
        featured: Int = 8,
        collectionLimit: Int = 2,
    ): ExDiscover {
        val all = shows.filter { it.cat != "外部源" }.ifEmpty { shows }
        val filtered = if (chip == null) all else all.filter { it.cat == chip }
        val pool = if (chip == null) all else filtered
        // 单集数每个节目只查一次：sortedByDescending 的比较器会对同一节目重复取值 O(log n) 次，
        // 而 episodesCount 要穿过 VM/Resolver 读快照状态，整本目录（数百档）时会在首帧吃掉可观的主线程时间。
        val countById = HashMap<String, Int>(pool.size * 2)
        for (show in pool) countById[show.id] = episodesCount(show.id)
        val ranked = pool.sortedByDescending { countById[it.id] ?: 0 }.take(featured).mapIndexed { index, show ->
            ExShowCard(
                id = show.id, show = show, name = show.name,
                meta = listOf(show.host, show.cat).filter { it.isNotBlank() }.joinToString(" · "),
                cat = show.cat, subscribed = subscribed(show.id), rank = index + 1,
            )
        }
        val collections = pool.groupBy { it.cat }.entries.sortedByDescending { it.value.size }.take(collectionLimit).map { entry ->
            ExCollection(category = entry.key, count = entry.value.size, shows = entry.value.take(3))
        }
        val catalog = pool.map { show ->
            ExShowCard(
                id = show.id, show = show, name = show.name,
                meta = listOf(show.host, show.cat).filter { it.isNotBlank() }.joinToString(" · "),
                cat = show.cat, subscribed = subscribed(show.id),
            )
        }
        return ExDiscover(ranked = ranked, collections = collections, catalog = catalog)
    }

    /**
     * 全部节目一行（对应经典封面墙「全部」分段的 HostRow）：
     * 名称 + 「主播 · 频率 · 分类」（空字段自动省略）+ 订阅态 + 该节目未读新单集数。
     */
    fun showRow(show: Show, unread: Int, subscribed: Boolean): ExShowCard = ExShowCard(
        id = show.id,
        show = show,
        name = show.name,
        meta = listOf(show.host, show.freq, show.cat).filter { it.isNotBlank() }.joinToString(" · "),
        cat = show.cat,
        subscribed = subscribed,
        unread = unread.coerceAtLeast(0),
    )

    /**
     * 我的播客（订阅节目）一行（对应经典 LibraryListRow / LibraryGridCell）：
     * 名称 + 「N 集 · 频率」+ 未读计数；行集合由经典同一份 LibraryRules 过滤 / 排序。
     */
    fun libraryRow(show: Show, episodeCount: Int, unread: Int, subscribed: Boolean): ExShowCard = ExShowCard(
        id = show.id,
        show = show,
        name = show.name,
        meta = listOf("${episodeCount.coerceAtLeast(0)} 集", show.freq).filter { it.isNotBlank() }.joinToString(" · "),
        cat = show.cat,
        subscribed = subscribed,
        unread = unread.coerceAtLeast(0),
    )

/** 榜单条目映射：按 Windows 桌面端顺序拼「作者 · 分类 · N 集 · 源站」，并带订阅态与查询中标记。 */
    fun chartEntries(
        entries: List<ChartEntry>,
        subscribed: (ChartEntry) -> Boolean,
        busyId: String?,
    ): List<ExChartEntry> = entries.map { e ->
        ExChartEntry(
            appleId = e.appleId,
            name = e.name,
            meta = listOf(
                e.artist,
                e.genre,
                if (e.count > 0) "${e.count} 集" else "",
                ChartParsing.showHost(e.feed),
            ).filter { it.isNotBlank() }.joinToString(" · "),
            link = e.link,
            artworkUrl = e.artworkUrl,
            subscribed = subscribed(e),
            busy = busyId == e.appleId,
        )
    }

/**
     * 节目详情（对应经典 ShowScreen）：
     * 按筛选芯片取单集（最新=目录序 / 最早=倒序 / 未听=进度分数 < 0.999 / 已下载），
     * 行带「日期 · 时长」、文字稿标记、无在线音频标记、听完/进行中/播放态。
     */
    fun showDetail(
        show: Show,
        all: List<Episode>,
        tab: ExShowTab,
        subscribed: Boolean,
        latestId: String?,
        /** 只映射前 [limit] 集（下滑懒加载），其余仍计入 totalCount 用于判断 hasMore。 */
        limit: Int = Int.MAX_VALUE,
        feedLoading: Boolean = false,
        feedError: String? = null,
        query: String = "",
        flags: (Episode) -> ExEpisodeFlags = { ExEpisodeFlags() },
    ): ExShowDetail {
        val q = query.trim()
        val tabbed = when (tab) {
            ExShowTab.New -> all
            ExShowTab.Old -> all.reversed()
            ExShowTab.Unheard -> all.filter { flags(it).fraction < 0.999f }
            ExShowTab.Offline -> all.filter { flags(it).downloaded }
        }
        val filtered = if (q.isEmpty()) tabbed else tabbed.filter { ep ->
            ep.title.contains(q, ignoreCase = true) ||
                ep.description.contains(q, ignoreCase = true) ||
                (ep.seasonNumber > 0 && "s${ep.seasonNumber} e${ep.episodeNumber}".contains(q, ignoreCase = true)) ||
                (ep.episodeNumber > 0 && "e${ep.episodeNumber}" == q.lowercase())
        }
        val visible = if (limit >= filtered.size) filtered else filtered.take(limit.coerceAtLeast(0))
        val rows = visible.map { ep ->
            val f = flags(ep)
            val se = buildList {
                if (ep.seasonNumber > 0) add("S${ep.seasonNumber}")
                if (ep.episodeNumber > 0) add("E${ep.episodeNumber}")
            }.joinToString(" ")
            ExShowEpisode(
                id = ep.id,
                title = ep.title,
                meta = listOf(se, ep.dateLabel, ExFormat.durationLabel(ep.durationSec)).filter { it.isNotBlank() }.joinToString(" · "),
                hasTranscript = !ep.transcriptAsset.isNullOrBlank() || !ep.transcriptUrl.isNullOrBlank(),
                isSample = ep.isSample,
                finished = f.finished,
                partial = f.partial,
                fraction = f.fraction.coerceIn(0f, 1f),
                isCurrent = f.isCurrent,
                playing = f.playing,
                season = ep.seasonNumber,
                explicit = ep.explicit,
                downloaded = f.downloaded,
            )
        }
        val emptyText = when (tab) {
            ExShowTab.Unheard -> "没有未听完的单集"
            ExShowTab.Offline -> "还没有下载这一集的音频"
            else -> "这个节目还没有单集"
        }
        return ExShowDetail(
            id = show.id,
            show = show,
            cat = show.cat,
            meta = listOf(show.host, show.freq).filter { it.isNotBlank() }.joinToString(" · "),
            subscribed = subscribed,
            latestId = latestId,
            tab = tab,
            episodes = rows,
            emptyText = emptyText,
            totalCount = filtered.size,
            feedLoading = feedLoading,
            feedError = feedError,
            descriptionHtml = show.descriptionHtml.ifBlank { show.description },
            link = show.link,
            supportUrl = show.supportUrl,
        )
    }

/**
     * 「我的」页（对应经典 MeScreen）：复用统计映射里的本月总时长 / 7 日柱 / 听完 / 连续 / 读过，
     * 再拼上收件箱未读、队列、历史、下载、收藏、摘录、书签、笔记这些本机计数。
     */
    fun me(
        stats: ExStats,
        inboxUnread: Int,
        queueCount: Int,
        historyCount: Int,
        downloadCount: Int,
        favoriteCount: Int,
        excerptCount: Int,
        bookmarkCount: Int,
        noteCount: Int,
        statsEnabled: Boolean,
    ): ExMe {
        val totalMinutes = Math.round(stats.monthTotalMs / 60_000.0)
        val hours = (totalMinutes / 60L).toInt()
        val minutes = (totalMinutes % 60L).toInt()
        val maxMs = stats.weekBars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
        val weekTotal = stats.weekBars.sumOf { it.totalMs }
        val weekHours = weekTotal / 3_600_000L
        val weekMinutes = ((weekTotal % 3_600_000L) / 60_000L).toInt()
        val weekLabel = if (weekHours > 0) "${weekHours} 小时 ${weekMinutes} 分钟" else "${weekMinutes} 分钟"
        val bars = stats.weekBars.map { bar ->
            ExMeBar(
                label = bar.label,
                fraction = (bar.totalMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f),
                today = bar.today,
                minutes = Math.round(bar.totalMs / 60_000.0).toInt(),
            )
        }
        return ExMe(
            monthHours = hours,
            monthMinutes = minutes,
            weekBars = bars,
            weekLabel = weekLabel,
            monthFinished = stats.monthFinished,
            streakDays = stats.streakDays,
            monthRead = stats.monthRead,
            inboxUnread = inboxUnread,
            queueCount = queueCount,
            historyCount = historyCount,
            downloadCount = downloadCount,
            favoriteCount = favoriteCount,
            excerptCount = excerptCount,
            bookmarkCount = bookmarkCount,
            noteCount = noteCount,
            statsEnabled = statsEnabled,
        )
    }

/**
     * 视频播放页（对应经典 VideoScreen）：16:9 舞台状态（真实视频 / 无视频封面兜底 / 播放失败 / 缓冲）、
     * 标题与「节目 · 日期 · 时长」、下载键三态、当前句前后 4 行字幕窗（active = 当前句且本集在播）。
     */
    fun video(
        id: String,
        show: Show,
        title: String,
        showName: String,
        dateLabel: String,
        durationSec: Int,
        hasVideo: Boolean,
        hasAudio: Boolean,
        downloaded: Boolean,
        downloadFraction: Float?,
        videoActive: Boolean,
        isPlaying: Boolean,
        buffering: Boolean,
        error: String?,
        positionMs: Long,
        durationMs: Long,
        transcriptLoading: Boolean,
        transcriptError: String?,
        transcriptReady: Boolean,
        lines: List<ExTranscriptLine>,
        bilingual: Boolean,
        isCurrent: Boolean,
    ): ExVideo {
        val dur = durationMs.coerceAtLeast(1L)
        val pos = positionMs.coerceIn(0L, dur)
        val meta = listOf(showName, dateLabel, ExFormat.durationLabel(durationSec))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        val downloadLabel = when {
            downloaded -> "已下载"
            downloadFraction != null -> "下载中 ${(downloadFraction.coerceIn(0f, 1f) * 100).toInt()}%"
            else -> "下载本集"
        }
        val rows = if (transcriptReady && lines.isNotEmpty()) {
            val currentIdx = lines.indexOfLast { it.startSec * 1000.0 <= pos.toDouble() }.coerceAtLeast(0)
            val from = (currentIdx - 1).coerceAtLeast(0)
            val to = (currentIdx + 2).coerceAtMost(lines.lastIndex)
            (from..to).map { idx ->
                val l = lines[idx]
                ExVideoLine(
                    index = idx,
                    startSec = l.startSec,
                    en = l.en,
                    zh = if (bilingual && l.zh.isNotBlank()) l.zh else null,
                    active = idx == currentIdx && isCurrent,
                )
            }
        } else {
            emptyList()
        }
        return ExVideo(
            id = id,
            show = show,
            title = title,
            meta = meta,
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            playing = videoActive && isPlaying,
            downloading = !downloaded && downloadFraction != null,
            downloaded = downloaded,
            downloadLabel = downloadLabel,
            buffering = buffering,
            error = error,
            positionMs = pos,
            durationMs = dur,
            transcriptLoading = transcriptLoading,
            transcriptError = transcriptError,
            transcriptEmpty = transcriptReady && lines.isEmpty(),
            lines = rows,
        )
    }


/** 单集详情（对应经典 EpisodeScreen）：hero、元信息、主胶囊、下载键、章节四态与高亮、文字稿预览、节目说明。 */
    fun chaptersStateText(aiBusy: Boolean, loading: Boolean, count: Int, aiOrigin: Boolean): String = when {
        aiBusy -> "正在用 AI 生成章节…"
        loading -> "正在加载章节…"
        count > 0 -> (if (aiOrigin) "AI 章节" else "章节") + " · $count 段"
        else -> "尚未加载章节"
    }

    fun episodeDetail(
        show: Show,
        ep: Episode,
        favorite: Boolean,
        downloaded: Boolean,
        downloading: Boolean,
        isCurrent: Boolean,
        playing: Boolean,
        progressMs: Long,
        chaptersLoading: Boolean,
        chaptersChecked: Boolean,
        chapterError: String?,
        aiBusy: Boolean,
        aiError: String?,
        lines: List<ExTranscriptLine>,
        bilingual: Boolean,
        activeChapter: Int = -1,
        inQueue: Boolean = false,
        isPlayed: Boolean = false,
        descriptionHtml: String = "",
    ): ExEpisodeDetail {
        val durMs = ep.durationSec * 1000L
        val partial = progressMs > 3_000L && progressMs < durMs - 15_000L
        val playLabel = when {
            playing -> "暂停"
            partial -> "继续播放"
            else -> "播放"
        }
        val downloadLabel = when {
            downloaded -> "已下载"
            downloading -> "下载中"
            else -> "下载"
        }
        val aiOrigin = ep.chaptersOrigin.startsWith("Gemini")
        val chaptersEmptyChecked = !chaptersLoading && !aiBusy && chaptersChecked && ep.chapters.isEmpty()
        val se = buildList {
            if (ep.seasonNumber > 0) add("S${ep.seasonNumber}")
            if (ep.episodeNumber > 0) add("E${ep.episodeNumber}")
        }.joinToString(" ")
        val meta = buildList {
            if (se.isNotBlank()) add(se)
            if (ep.dateLabel.isNotBlank()) add(ep.dateLabel)
            add(ExFormat.durationLabel(ep.durationSec))
            if (ep.chapters.isNotEmpty()) add("${ep.chapters.size} 章")
            if (!ep.hasAudio) add("无在线音频")
        }.joinToString(" · ")
        val rows = ep.chapters.mapIndexed { i, ch ->
            ExEpisodeChapter(
                index = i + 1,
                title = ch.title,
                startSec = ch.startSec,
                clock = ExFormat.chapterClock(ch.startSec),
                active = isCurrent && i == activeChapter,
                img = ch.img,
                url = ch.url,
            )
        }
        return ExEpisodeDetail(
            id = ep.id,
            show = show,
            showName = show.name,
            title = ep.title,
            meta = meta,
            hasAudio = ep.hasAudio,
            hasVideo = ep.hasVideo,
            isFavorite = favorite,
            downloaded = downloaded,
            downloading = downloading,
            downloadLabel = downloadLabel,
            isCurrent = isCurrent,
            playing = playing,
            partial = partial,
            playLabel = playLabel,
            chaptersLoading = chaptersLoading,
            chaptersEmptyChecked = chaptersEmptyChecked,
            chaptersStateText = chaptersStateText(aiBusy, chaptersLoading, ep.chapters.size, aiOrigin),
            chapterError = chapterError,
            aiBusy = aiBusy,
            aiError = aiError,
            aiOrigin = aiOrigin,
            chapters = rows,
            lines = lines.take(3),
            bilingual = bilingual,
            description = ep.description,
            descriptionHtml = descriptionHtml.ifBlank { ep.descriptionHtml.ifBlank { ep.description } },
            inQueue = inQueue,
            isPlayed = isPlayed,
            artworkUrl = ep.artworkUrl,
            explicit = ep.explicit,
            link = ep.link,
            episodeNumberLabel = se,
            showLink = show.link,
            showSupportUrl = show.supportUrl,
        )
    }

/** 广告区间面板：疑似区间（含 AI 合并结果）+ 自动跳过 / 级别 + AI 状态 + 手动标记起点。 */
    fun adPanel(
        ranges: List<AdRange>,
        autoSkip: Boolean,
        levelLabel: String,
        aiBusy: Boolean,
        aiError: String?,
        aiHasResult: Boolean,
        aiConfigured: Boolean,
        markStartSec: Int?,
        enabled: Boolean,
    ): ExAdPanel = ExAdPanel(
        ranges = ranges.map { r ->
            val start = r.start.toInt().coerceAtLeast(0)
            val end = r.end.toInt().coerceAtLeast(start)
            ExAdRange(
                startSec = start,
                endSec = end,
                tagLabel = AdScan.tagLabel(r.tagName()),
                ai = r.ai,
                strong = r.strong,
                why = r.why,
            )
        },
        autoSkip = autoSkip,
        levelLabel = levelLabel,
        aiBusy = aiBusy,
        aiError = aiError?.takeIf { it.isNotBlank() },
        aiHasResult = aiHasResult,
        aiConfigured = aiConfigured,
        markStartSec = markStartSec?.coerceAtLeast(0),
        enabled = enabled,
    )

    /** 本集问答面板：本地检索命中（时钟标签）+ AI 回答（含引用时间点）。 */
    fun askPanel(
        query: String,
        searched: Boolean,
        hits: List<AskHit>,
        hasLines: Boolean,
        aiConfigured: Boolean,
        ai: AiAnswerState?,
    ): ExAskPanel {
        val aiModel = ai?.let {
            ExAskAi(
                question = it.question,
                loading = it.loading,
                error = it.error,
                answer = it.answer,
                citations = EpisodeAsk.splitCitations(it.answer)
                    .mapNotNull { (label, sec) -> sec?.let { s -> ExAskCitation(label, s) } }
                    .distinctBy { it.label }
                    .take(6),
            )
        }
        return ExAskPanel(
            query = query,
            searched = searched,
            hits = hits.map { h ->
                ExAskHit(startSec = h.start, clock = EpisodeAsk.clockLabel(h.start), text = h.text, zh = h.zh)
            },
            hasLines = hasLines,
            aiConfigured = aiConfigured,
            ai = aiModel,
        )
    }

    /** Podcasting 2.0：人物（姓名 + 「角色 · 分组」）与其他音源（标题回退 / 「视频/音频 · 类型 · 体积」）；都空返回 null。 */
    fun extras(persons: List<Person>, alternates: List<Alternate>): ExExtras? {
        if (persons.isEmpty() && alternates.isEmpty()) return null
        return ExExtras(
            persons = persons.map { p ->
                ExPerson(
                    name = p.name.ifBlank { "未具名" },
                    sub = PodcastExtras.personSubtitle(p.role, p.group),
                )
            },
            alternates = alternates.map { alt ->
                val meta = buildList {
                    add(if (alt.video) "视频" else "音频")
                    if (alt.kind.isNotBlank()) add(alt.kind)
                    val bytes = PodcastExtras.formatAltBytes(alt.bytes)
                    if (bytes.isNotBlank()) add(bytes)
                }.joinToString(" · ")
                ExAlternate(title = PodcastExtras.alternateTitle(alt), meta = meta, uri = alt.uri)
            },
        )
    }

    /** 离线语音转写面板：模型四态 + 本机音频 + 转写进度 + 产物句数 + 失败。 */
    fun asrPanel(
        modelReady: Boolean,
        modelError: String?,
        modelStage: String,
        modelFraction: Float?,
        modelSizeLabel: String,
        local: Boolean,
        transcribing: Boolean,
        stage: String,
        fraction: Float?,
        resultCount: Int?,
        hasCache: Boolean,
        error: String?,
        downloadFraction: Float?,
        downloadedLabel: String,
        hasAudio: Boolean,
    ): ExAsrPanel = ExAsrPanel(
        modelReady = modelReady,
        modelError = modelError?.takeIf { it.isNotBlank() },
        modelDownloading = !modelReady && modelFraction != null,
        modelStage = modelStage.ifBlank { "正在下载模型" },
        // 已就绪时进度归零（下载态由 modelDownloading 单独表达）
        modelFraction = if (modelReady) 0f else (modelFraction ?: 0f).coerceIn(0f, 1f),
        modelSizeLabel = modelSizeLabel,
        local = local,
        transcribing = transcribing,
        stage = stage.ifBlank { "离线转写中" },
        fraction = (fraction ?: 0f).coerceIn(0f, 1f),
        resultCount = resultCount,
        hasCache = hasCache,
        error = error?.takeIf { it.isNotBlank() },
        downloadFraction = downloadFraction?.coerceIn(0f, 1f),
        downloadedLabel = downloadedLabel,
        hasAudio = hasAudio,
    )

    /** 单集正文四面板汇总：广告区间（无文字稿时为 null）+ 本集问答 + Podcasting 2.0（都空为 null）+ 离线语音转写。 */
    fun episodePanels(
        ad: ExAdPanel?,
        ask: ExAskPanel,
        extras: ExExtras?,
        asr: ExAsrPanel,
    ): ExEpisodePanels = ExEpisodePanels(ad = ad, ask = ask, extras = extras, asr = asr)

/** 实时字幕提前量选项（秒 → 文案），与经典设置的「实时字幕提前量」一致。 */
    val ADVANCE_OPTIONS: List<Pair<Int, String>> = listOf(
        0 to "跟随播放",
        15 to "15 秒",
        30 to "30 秒",
        60 to "1 分钟",
        120 to "2 分钟",
        300 to "5 分钟",
    )

    /** 设置 · 睡眠定时选项（与经典 SLEEP_OPTIONS 同源：键 + 标签）。 */
    val SLEEP_OPTIONS: List<Pair<String, String>> = listOf(
        "off" to "关",
        "15" to "15 分钟",
        "30" to "30 分钟",
        "60" to "1 小时",
        "end" to "播完本集",
    )

    /** 设置 · 定时刷新订阅（对齐经典设置「自动刷新」面板四项）。 */
    val REFRESH_HOURS_OPTIONS: List<Pair<Int, String>> = listOf(
        0 to "手动刷新",
        6 to "每 6 小时",
        12 to "每 12 小时",
        24 to "每天",
    )

    /** 设置 · 快退 / 快进秒数选项（与经典 AppViewModel.SEEK_*_OPTIONS 同源）。 */
    val SEEK_BACK_OPTIONS: List<Int> = listOf(15, 30)
    val SEEK_FORWARD_OPTIONS: List<Int> = listOf(30, 45)

    /** 同步时间文案（与经典设置同格式「上次同步：MM-dd HH:mm」；从未同步 →「尚未同步」）。 */
    /** 设置 · 离线语音转写：模型状态文案（与经典 AsrPanel 同口径：已就绪 · 大小 / 阶段 · 进度% / 失败原因 / 未下载 · 约 42 MB）。 */
    fun asrModelStatus(
        ready: Boolean,
        sizeLabel: String,
        downloading: Boolean,
        stage: String,
        fraction: Float,
        error: String?,
    ): String = when {
        ready -> "已就绪 · $sizeLabel"
        downloading -> "${stage.ifBlank { "正在下载模型" }} · ${((fraction.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f) * 100).toInt()}%"
        !error.isNullOrBlank() -> "上次下载失败：$error"
        else -> "未下载 · 约 42 MB"
    }

    // ---- 设置 · 关于 · 应用更新：状态读数 / 操作标签 ----
    /** 关于页「检查更新」行右侧状态文案（只描述状态，不写说明）。 */
    fun appUpdateStatus(update: ExUpdateUi): String = when (update.phase) {
        ExUpdatePhase.Idle -> "未检查"
        ExUpdatePhase.Checking -> "检查中…"
        ExUpdatePhase.UpToDate -> "已是最新"
        ExUpdatePhase.Available -> "发现新版本"
        ExUpdatePhase.Downloading -> "下载中 ${((update.progress.takeIf { it.isFinite() } ?: 0f).coerceIn(0f, 1f) * 100).toInt()}%"
        ExUpdatePhase.ReadyToInstall -> "待安装"
        ExUpdatePhase.Failed -> if (update.version.isNotBlank()) "下载失败，点击重试" else "检查失败，点击重试"
    }

/** 设置 · 关于：版本 / 项目主页 / 开源许可文案（与经典「关于 MyTranscript」「开源许可」面板逐字同源）。 */
    const val ABOUT_HOMEPAGE = "https://github.com/lzoreal/MyTranscript-GPUI"
    const val ABOUT_LICENSE_MIT =
        "MIT License\n\nCopyright (c) 2026 MyTranscript\n\n" +
            "特此授予任何获得本软件及相关文档文件副本的人免费使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，不受限制，" +
            "包括但不限于使用、复制、修改、合并、发布、分发、再许可和/或销售本软件的权利，但须遵守以下条件：" +
            "上述版权声明和本许可声明应包含在本软件的所有副本或实质部分中。\n\n" +
            "本软件按“原样”提供，不附带任何明示或暗示的担保，包括但不限于适销性、特定用途适用性和非侵权性的担保。"
    const val ABOUT_THIRD_PARTY =
        "· Kotlin / kotlinx.coroutines（Apache-2.0）\n" +
            "· Jetpack Compose / AndroidX / Material 3（Apache-2.0）\n" +
            "· AndroidX Media3 / ExoPlayer（Apache-2.0）\n" +
            "· Vosk Android 离线语音识别（Apache-2.0）\n" +
            "· org.json（JSON-java 许可）\n\n" +
            "各组件版权归其作者所有；完整许可文本见对应依赖仓库与打包元数据。"

/** 设置 · 已安装外部插件行：能力摘要直接复用 PluginRules.capabilitySummary，与经典面板同文案。 */
    fun pluginRow(plugin: com.myt.cover.data.InstalledPlugin): ExInstalledPlugin = ExInstalledPlugin(
        id = plugin.id,
        name = plugin.name,
        version = plugin.version,
        enabled = plugin.enabled,
        capabilities = com.myt.cover.data.PluginRules.capabilitySummary(plugin),
    )

    /** 设置 · 外部 RSS 源行：名称回退主机名；状态与经典面板同口径（加载中… / 失败 / 已解析）。 */
    fun feedRow(url: String, showName: String, loading: Boolean, error: String?, episodeCount: Int): ExFeedRow {
        val host = url.substringAfter("://").substringBefore("/")
        val name = showName.takeIf { it.isNotBlank() } ?: host
        return ExFeedRow(
            url = url,
            name = name,
            status = when {
                loading -> "加载中…"
                error != null -> "失败"
                episodeCount > 0 -> "已解析"
                else -> ""
            },
            error = error,
        )
    }

    /** 设置 · 内置节目订阅行：只保留节目名与订阅态，主机 / 分类信息由发现页与节目详情承载。 */
    fun settingsShow(show: Show, subscribed: Boolean): ExSettingsShow =
        ExSettingsShow(id = show.id, name = show.name, subscribed = subscribed)

    fun syncTimeLabel(lastSyncAt: Long): String {
        if (lastSyncAt <= 0L) return "尚未同步"
        return "上次同步：" + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(lastSyncAt))
    }

    /** 设置 · 设置项搜索：每张设置卡的可搜索词（卡片标题 + 卡内每一项的标签 / 别名，与经典 SettingRow 的 name/summary/keywords 同口径）。 */
    private val SETTINGS_CARD_KEYWORDS: Map<ExSettingsCard, List<String>> = mapOf(
        ExSettingsCard.Appearance to listOf(
            "外观", "外观与主题", "外观模式", "主题", "我的主题", "主题库", "自动切换", "导入主题", "主题包", "暗色", "亮色", "跟随系统", "深色", "浅色",
            "封面动态取色", "动态取色", "液态玻璃", "玻璃", "玻璃强度", "强度", "液态玻璃外观", "外观", "清透", "着色", "色调", "通透", "透明", "界面动效", "动效", "拟物动效",
            "播放页样式", "播放器样式", "表现力", "经典", "圆封面", "沉浸",
        ),
        ExSettingsCard.LiveAsr to listOf("实时识别", "实时字幕", "提前量", "悬浮字幕", "字幕"),
        ExSettingsCard.Playback to listOf(
            "播放", "播放与字幕", "播放偏好", "自动连播", "连播", "无缝接续", "跳过片尾", "跳过片头",
            "默认倍速", "倍速", "睡眠定时", "睡眠", "快退", "快进", "音量均衡", "静音跳过", "睡眠淡出",
        ),
        ExSettingsCard.Subtitle to listOf(
            "字幕样式", "文字稿与字幕", "字号", "行距", "双语", "双语并排", "仅英文", "英文",
            "自动滚动", "跟随播放自动滚动", "字幕样式",
        ),
        ExSettingsCard.Modules to listOf(
            "模块", "功能模块", "模块开关", "首页", "首页模块", "排序", "顺序", "自定义", "文字稿", "笔记", "书签", "统计", "回顾", "悬浮字幕",
            "锁屏歌词", "息屏歌词", "歌词", "锁屏", "AOD", "超级岛", "学习卡片",
            "发现", "排行榜", "视频", "视频播放", "本地文件", "收听统计",
        ),
        ExSettingsCard.SkipAds to listOf("广告", "广告区间", "广告区间跳过", "跳过", "跳过级别", "寒暄", "推广"),
        ExSettingsCard.Refresh to listOf(
            "自动刷新", "刷新", "通知与下载", "定时刷新", "定时刷新订阅", "立即刷新", "收件箱", "自动下载", "收件箱订阅",
            "新单集", "新单集保留", "新单集通知", "自动删除", "充电时下载",
        ),
        ExSettingsCard.AiModel to listOf(
            "AI 与转写", "在线模型", "Gemini", "AI", "模型", "密钥", "API Key", "API", "测试连接", "清除密钥", "服务商",
        ),
        ExSettingsCard.AsrModel to listOf(
            "AI 与转写", "离线语音转写", "语音转写", "离线", "本地模型", "Vosk", "下载", "下载离线模型", "重试下载模型", "删除模型", "取消下载",
        ),
        ExSettingsCard.Cache to listOf("数据与备份", "缓存", "文字稿缓存", "译文缓存", "封面", "清空", "清空缓存"),
        ExSettingsCard.Data to listOf("数据与备份", "数据", "数据管理", "导出", "导入", "清除", "清除全部数据", "重置"),
        ExSettingsCard.Sync to listOf("数据与备份", "备份", "同步", "自动备份", "跨设备同步", "WebDAV", "WebDAV 配置", "立即同步"),
        ExSettingsCard.Subs to listOf(
            "订阅", "订阅与网络", "RSS", "订阅与 RSS", "OPML", "导出 OPML", "导入 OPML", "外部源", "外部 RSS 源", "内置节目",
            "刷新", "移除", "代理", "镜像", "代理与镜像", "网络", "网关",
        ),
        ExSettingsCard.Plugins to listOf("插件", "文字稿库", "内置插件", "内置功能", "学习卡片", "音源插件", "安装插件", "已安装插件", "移除"),
        ExSettingsCard.About to listOf("关于", "版本", "项目主页", "主页", "开源许可", "许可", "MIT", "第三方依赖", "依赖"),
    )

    /** 设置 · 设置项搜索：查询为空显示全部卡；否则按可搜索词做忽略大小写的子串匹配（与经典设置搜索同口径）。 */
    fun settingsCardMatches(card: ExSettingsCard, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return SETTINGS_CARD_KEYWORDS[card].orEmpty().any { it.contains(q, ignoreCase = true) }
    }

    /** 设置 · 在线模型（Gemini）模型清单（与经典 GeminiProtocol.MODELS 同源）。 */
    val AI_MODELS: List<String> = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash")

    /** 提前量当前值的短标签：命中选项用选项文案，否则「N 秒」。 */
    fun advanceLabel(secs: Int): String =
        ADVANCE_OPTIONS.firstOrNull { it.first == secs }?.second ?: "${secs} 秒"

    /**
     * 液态玻璃外观滑杆位置（历史字段名；语义为 0 清透 / 50 标准 / 100 着色）：按 5% 步进取整，
     * 中心 50 附近留 ±5% 吸附区（对齐 SimpMusic 的 `LIQUID_GLASS_SNAP`），滑块不画刻度线，
     * 落盘与 demo 共用同一口径。
     */
    fun snapGlassStrength(value: Number): Int {
        val raw = value.toFloat().coerceIn(0f, 100f)
        if (kotlin.math.abs(raw - EX_GLASS_TINT_DEFAULT) < 5f) return EX_GLASS_TINT_DEFAULT
        return ((raw / 5f).roundToInt() * 5).coerceIn(0, 100)
    }

    /**
     * 实时识别：领域状态 → 主题状态。
     * [playbackStalledPaused]=播放器处于「非播放、非缓冲、未结束、无错误、非空闲」的普通暂停态（直播会话据此标「已暂停」）。
     * 错误态清零进度与提前量展示；进度与提前量做边界夹紧；识别行附带 m:ss 时钟。
     */
    fun liveAsr(
        on: Boolean,
        episodeId: String?,
        stream: Boolean,
        err: Boolean,
        text: String,
        lines: List<LiveLine>,
        aheadSec: Double,
        progress: Float,
        playbackStalledPaused: Boolean,
        leadSecs: Int,
        moduleOn: Boolean,
        tapped: Boolean = false,
    ): ExLiveAsr = ExLiveAsr(
        on = on,
        episodeId = episodeId,
        stream = stream,
        err = err,
        text = text,
        lines = lines.map { ExLiveLine(atSec = it.atSec, clock = LiveAsrRules.formatClock(it.atSec), text = it.text) },
        aheadSec = aheadSec.coerceAtLeast(0.0),
        progress = if (err) 0f else progress.coerceIn(0f, 1f),
        paused = (stream || tapped) && on && playbackStalledPaused,
        leadSecs = leadSecs.coerceIn(0, 600),
        moduleOn = moduleOn,
        tapped = tapped,
    )

    /**
     * 学习卡片页：插件停用 → enabled=false；无在播单集 → episodeId=null；
     * 否则按当前集文字稿三态（加载中 / 失败 / 就绪），就绪时从文字稿里按 [StudyCards.pick] 挑 4 句中英文完整的句子。
     */
    fun cards(
        enabled: Boolean,
        ep: Episode?,
        show: Show?,
        transcriptReady: Boolean,
        transcriptError: String?,
        transcriptLines: List<TranscriptLine>,
    ): ExCards {
        if (!enabled) return ExCards(enabled = false)
        if (ep == null || show == null) return ExCards(enabled = true)
        val picked = if (transcriptReady) StudyCards.pick(transcriptLines, 4) else emptyList()
        val err = if (transcriptReady) null else transcriptError?.takeIf { it.isNotBlank() }
        return ExCards(
            enabled = true,
            episodeId = ep.id,
            show = show,
            episodeTitle = ep.title,
            showName = show.name,
            loading = !transcriptReady && err == null,
            error = err,
            ready = transcriptReady,
            lines = picked.map { l ->
                ExCardLine(
                    index = l.index,
                    startSec = l.startSec,
                    clock = ExFormat.chapterClock(l.startSec.toInt()),
                    en = l.en,
                    zh = l.zh,
                )
            },
        )
    }

/** 下载 id 集合：已下载 ∪ 下载中，去重后按字典序（与经典下载页同口径）。 */
    fun downloadIds(downloaded: Set<String>, progressKeys: Set<String>): List<String> =
        (downloaded + progressKeys).distinct().sorted()

    /** 本地文件：首两字母封面（去空白转大写，空名兜底 AU）+ 名称 + 「时长 · 转写状态」；转写中/已转写标 active/done。 */
    fun localFileInitials(name: String): String = name.trim().take(2).uppercase().ifBlank { "AU" }

    fun localFiles(
        files: List<LocalAudio>,
        batchRunning: Boolean,
        activeId: String?,
    ): List<ExLocalFile> = files.map { f ->
        val active = batchRunning && activeId == f.id
        val stateLabel = when {
            active -> "转写中…"
            f.done -> "已转写"
            else -> "待转写"
        }
        ExLocalFile(
            id = f.id,
            initials = localFileInitials(f.name),
            name = f.name,
            sub = "${ExFormat.listened(f.durationMs)} · $stateLabel",
            active = active,
            done = f.done,
        )
    }

    /** 文字稿定位：最后一条 `start <= sec` 的行；早于首句或没有行时为 0。 */
    fun jumpLineIndex(lines: List<ExTranscriptLine>, sec: Double): Int {
        if (lines.isEmpty()) return 0
        var idx = 0
        for (i in lines.indices) {
            if (lines[i].startSec <= sec + 1e-6) idx = i else break
        }
        return idx
    }

    /**
     * 收听历史：本机日志条目（已按最近收听倒序）→ 主题行。
     * 本地目录里还在的集挂上完整 [ExEpisode]（可点开续播）；只剩日志的集 [ExHistoryItem.episode] 为 null。
     * 「已听完」与经典历史页同口径：`durationMs > 0 && positionMs >= durationMs - FINISH_MARGIN_MS`。
     */
    fun history(
        entries: List<LastPlayed>,
        episodeOf: (String) -> Episode?,
        showOf: (String) -> Show?,
        favorites: Set<String>,
        downloaded: Set<String>,
        newIds: Set<String> = emptySet(),
    ): List<ExHistoryItem> = entries.map { e ->
        val ep = episodeOf(e.episodeId)
        val show = ep?.let { showOf(it.showId) }
        ExHistoryItem(
            id = e.episodeId,
            episode = if (ep != null && show != null) {
                toExEpisode(show, ep, ep.id in favorites, ep.id in downloaded, ep.id in newIds)
            } else {
                null
            },
            title = e.episodeTitle.ifBlank { ep?.title.orEmpty() },
            showName = show?.name ?: e.showName,
            positionMs = e.positionMs,
            finished = e.durationMs > 0L && e.positionMs >= e.durationMs - ListenLog.FINISH_MARGIN_MS,
        )
    }

    /** 收件箱：VM 的 inboxItems()（每节目最新一集）× 已读集合 → 主题行；保留原顺序。 */
    fun inbox(
        items: List<Pair<Episode, Show>>,
        readIds: Set<String>,
        favorites: Set<String>,
        downloaded: Set<String>,
    ): List<ExInboxItem> = items.map { (ep, show) ->
        val unread = ep.id !in readIds
        ExInboxItem(
            episode = toExEpisode(show, ep, ep.id in favorites, ep.id in downloaded, isNew = unread),
            unread = unread,
        )
    }

    /** 电台首字标：取名称里前两个字母/数字/汉字并大写（"BBC Radio 1" → "BB"，"广州交通电台" → "广州"）。 */
    fun stationMonogram(name: String): String =
        name.filter { it.isLetterOrDigit() }.take(2).uppercase(Locale.ROOT)

    /** 电台一行副标题：国家（无则城市）· 标签，去空去重。 */
    fun stationMeta(country: String, city: String, tags: String): String =
        listOf(country.ifBlank { city }, tags)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")

    /** 电台目录项 → 主题行；名称空（部分自建台只有 URL）时回落地址；同时保留目录元数据供电台页分层展示。 */
    fun station(station: RadioStation, isFavorite: Boolean, liveId: String? = null): ExStation = ExStation(
        id = station.id,
        name = station.name.trim().ifBlank { station.url },
        meta = stationMeta(station.country, station.city, station.tags),
        isFavorite = isFavorite,
        isLive = station.id == liveId,
        country = station.country.trim(),
        countryCode = station.countryCode.trim().uppercase(),
        language = station.language.trim().lowercase(),
        city = station.city.trim(),
        tags = station.tags.trim(),
        codec = station.codec.trim(),
        bitrate = station.bitrate.coerceAtLeast(0),
        streamCount = station.playableUrls.size.coerceAtLeast(1),
        hq = station.hq,
        artworkUrl = station.favicon.trim(),
    )

    fun stations(
        list: List<RadioStation>,
        favorites: Set<String>,
        liveId: String? = null,
    ): List<ExStation> = list.map { station(it, it.id in favorites, liveId) }

    /** 超过该规模（真实完整目录 3.8 万台）的电台列表改为按需映射，避免整表生成 3.8 万个 [ExStation]。 */
    private const val LAZY_STATION_THRESHOLD = 256

    /**
     * 电台目录 → 主题行的按需映射：3.8 万台若一次性 map 成 3.8 万个 [ExStation]（每项还带一份 meta 串），
     * 要常驻约 10MB 堆，且每次进电台页都要先整表映射一遍。大列表返回 O(1) 的懒视图——
     * [LazyStationList] 只在 `get(index)` 时映射，LazyColumn / 换台转盘只取可见的几十项。
     * [source] 用取值器而不是直接持有列表：宿主释放目录（内存压力）后这里不会把旧列表钉在堆上。
     * 小列表仍走 [stations] 一次映射，保证演示、单测与大列表之外的语义完全一致。
     */
    fun stationsLazy(
        source: () -> List<RadioStation>,
        favorites: Set<String>,
        liveId: String? = null,
    ): List<ExStation> {
        val list = source()
        return if (list.size <= LAZY_STATION_THRESHOLD) stations(list, favorites, liveId)
        else LazyStationList(source, favorites, liveId)
    }

    /**
     * [stationsLazy] 的按需视图：身份相等（不做逐项比较），否则两个状态实例比较时会把整份目录重新映射一遍；
     * 也不再复制目录，`size` / `get` 每次向 [source] 取当前目录（释放后自动变空）。
     */
    private class LazyStationList(
        private val source: () -> List<RadioStation>,
        private val favorites: Set<String>,
        private val liveId: String?,
    ) : AbstractList<ExStation>() {
        override val size: Int get() = source().size
        override fun get(index: Int): ExStation {
            val st = source()[index]
            return station(st, favorites.contains(st.id), liveId)
        }
        override fun equals(other: Any?): Boolean = this === other
        override fun hashCode(): Int = System.identityHashCode(this)
    }

    /** 电台详情 · 地点行：「国家 · 城市」，都空时「网络电台」。 */
    fun stationPlace(country: String, city: String): String =
        listOf(country.trim(), city.trim()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "网络电台" }

    /** 电台详情 · 元信息行：「标签 · codec · 128 kbps」。 */
    fun stationDetailMeta(tags: String, codec: String, bitrate: Int): String = buildList {
        if (tags.isNotBlank()) add(tags.trim())
        if (codec.isNotBlank()) add(codec.trim())
        if (bitrate > 0) add("$bitrate kbps")
    }.joinToString(" · ")

    /**
     * 电台今日节目单视图（详情浮层用）：对齐经典 StationSheet 的节目单段落。
     * 数据为空且不支持 → unsupported；加载中无数据 → loading；失败无数据 → error；
     * 有节目单 → 来源行（来源 · 时区，可带「· 缓存」「· 刷新中…」）、正在播出（剩余分钟 + 主持人）、
     * 无当前节目时的「即将播出」行，以及全天节目行（时间 / 标题 / 主持人 / 状态文字）。
     */
    fun radioScheduleView(
        schedule: RadioSchedule?,
        loading: Boolean,
        error: String?,
        unsupported: Boolean,
        fromCache: Boolean,
        nowMs: Long,
    ): ExRadioScheduleView {
        if (schedule == null) {
            return when {
                unsupported -> ExRadioScheduleView(unsupported = true)
                loading -> ExRadioScheduleView(loading = true)
                error != null -> ExRadioScheduleView(error = error)
                else -> ExRadioScheduleView()
            }
        }
        val zone = ZoneId.of(schedule.zoneId)
        val nowMin = RadioScheduleRules.minutesOfDay(nowMs, zone)
        val current = RadioScheduleRules.currentProgram(schedule, nowMin)
        val next = RadioScheduleRules.nextProgram(schedule, nowMin)
        val providerLine = buildString {
            append(schedule.providerLabel).append(" · ")
            append(RadioScheduleRules.zoneLabel(schedule.zoneId))
            if (fromCache) append(" · 缓存")
            if (loading) append(" · 刷新中…")
        }
        val nextLine = if (current == null && next != null) {
            "即将播出 · ${RadioScheduleRules.formatClock(next.startMin)} · ${next.title}"
        } else {
            ""
        }
        return ExRadioScheduleView(
            providerLine = providerLine,
            loading = loading,
            refreshing = loading,
            fromCache = fromCache,
            currentTitle = current?.title.orEmpty(),
            currentPresenter = current?.presenter.orEmpty(),
            currentRemaining = current?.let { "还有 ${RadioScheduleRules.remainingMinutes(schedule, it, nowMin)} 分钟" }.orEmpty(),
            nextLine = nextLine,
            programs = schedule.programs.map { program ->
                ExProgramRow(
                    time = RadioScheduleRules.formatClock(program.startMin),
                    title = program.title,
                    presenter = program.presenter,
                    status = RadioScheduleRules.statusText(schedule, program, nowMin),
                    timing = when (RadioScheduleRules.timing(schedule, program, nowMin)) {
                        ProgramTiming.CURRENT -> 1
                        ProgramTiming.PAST -> 2
                        ProgramTiming.UPCOMING -> 0
                    },
                )
            },
        )
    }

    /** 电台详情浮层整体映射（详情数据全部来自 vm 真实电台条目的字段）。 */
    fun stationDetail(
        station: RadioStation,
        isFavorite: Boolean,
        liveId: String?,
        isPlaying: Boolean,
        nowPlaying: RadioNowPlaying?,
        schedule: RadioSchedule?,
        scheduleLoading: Boolean,
        scheduleError: String?,
        scheduleUnsupported: Boolean,
        scheduleFromCache: Boolean,
        nowMs: Long,
    ): ExStationDetail = ExStationDetail(
        station = station(station, isFavorite, liveId),
        place = stationPlace(station.country, station.city),
        meta = stationDetailMeta(station.tags, station.codec, station.bitrate),
        isCustom = station.id.startsWith("custom:"),
        isLive = station.id == liveId,
        isPlaying = station.id == liveId && isPlaying,
        homepage = RadioParsing.homepageUrl(station.homepage),
        nowTitle = nowPlaying?.title.orEmpty(),
        nowSecondary = nowPlaying?.secondary.orEmpty(),
        nowSource = nowPlaying?.source.orEmpty(),
        schedule = radioScheduleView(
            schedule = schedule,
            loading = scheduleLoading,
            error = scheduleError,
            unsupported = scheduleUnsupported,
            fromCache = scheduleFromCache,
            nowMs = nowMs,
        ),
    )

    /**
     * 电台播放页的节目单摘要三元组（当前节目名 / 「还有 N 分钟 · 接下来 HH:mm 标题」/ 「即将播出 · HH:mm · 标题」）；
     * 当前无节目且无下一档或节目单为空时三段都为空串。
     */
    fun radioScheduleSummary(schedule: RadioSchedule?, nowMs: Long): Triple<String, String, String> {
        if (schedule == null) return Triple("", "", "")
        val zone = runCatching { ZoneId.of(schedule.zoneId) }.getOrElse { ZoneId.systemDefault() }
        val nowMin = RadioScheduleRules.minutesOfDay(nowMs, zone)
        val current = RadioScheduleRules.currentProgram(schedule, nowMin)
        val next = RadioScheduleRules.nextProgram(schedule, nowMin)
        return when {
            current != null -> {
                val line = buildString {
                    append("还有 ").append(RadioScheduleRules.remainingMinutes(schedule, current, nowMin)).append(" 分钟")
                    if (next != null) {
                        append(" · 接下来 ").append(RadioScheduleRules.formatClock(next.startMin)).append(" ").append(next.title)
                    }
                }
                Triple(current.title, line, "")
            }
            next != null -> Triple("", "", "即将播出 · ${RadioScheduleRules.formatClock(next.startMin)} · ${next.title}")
            else -> Triple("", "", "")
        }
    }

    /** 当前节目进度（0–1，按节目起止分钟与当地时间计算；无当前节目或节目单为空时为 0）。 */
    fun radioScheduleProgress(schedule: RadioSchedule?, nowMs: Long): Float {
        if (schedule == null) return 0f
        val zone = runCatching { ZoneId.of(schedule.zoneId) }.getOrElse { ZoneId.systemDefault() }
        val nowMin = RadioScheduleRules.minutesOfDay(nowMs, zone)
        val current = RadioScheduleRules.currentProgram(schedule, nowMin) ?: return 0f
        val span = (current.endMin - current.startMin).coerceAtLeast(1)
        return ((nowMin - current.startMin).toFloat() / span).coerceIn(0f, 1f)
    }

    /** 接下来几档节目（「HH:mm 标题」，最多 [limit] 档；无节目单为空）。 */
    fun radioScheduleUpcoming(schedule: RadioSchedule?, nowMs: Long, limit: Int = 3): List<String> {
        if (schedule == null) return emptyList()
        val zone = runCatching { ZoneId.of(schedule.zoneId) }.getOrElse { ZoneId.systemDefault() }
        val nowMin = RadioScheduleRules.minutesOfDay(nowMs, zone)
        return RadioScheduleRules.upcomingPrograms(schedule, nowMin, limit).map {
            "${RadioScheduleRules.formatClock(it.startMin)} ${it.title}"
        }
    }

    /** 电台播放页副标题：「国家 · 城市 · 标签」，都空时「网络电台」（对齐经典 RadioPlayerScreen 的 subtitle）。 */
    fun stationSubtitle(country: String, city: String, tags: String): String =
        listOf(country.trim(), city.trim(), tags.trim())
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { "网络电台" }

    /**
     * 电台直播播放页整体映射（对齐经典 RadioPlayerScreen 的台信息 / LIVE / 在播歌曲 / 节目单摘要）：
     * 副标题取「国家 · 城市 · 标签」；在播歌曲取 RadioNowPlaying；节目单摘要取正在播出节目 + 剩余分钟 +
     * 「接下来 HH:mm 标题」，当前无节目时给「即将播出」；无节目单且加载中给 scheduleLoading。
     */
    fun radioPlayer(
        station: RadioStation,
        isFavorite: Boolean,
        playing: Boolean,
        buffering: Boolean,
        error: String?,
        nowPlaying: RadioNowPlaying?,
        schedule: RadioSchedule?,
        scheduleLoading: Boolean,
        mediaId: String,
        nowMs: Long,
    ): ExRadioPlayer {
        val (scheduleCurrent, scheduleLine, scheduleNext) = radioScheduleSummary(schedule, nowMs)
        return ExRadioPlayer(
            station = station(station, isFavorite, liveId = station.id),
            subtitle = stationSubtitle(station.country, station.city, station.tags),
            playing = playing,
            buffering = buffering,
            error = error,
            nowTitle = nowPlaying?.title.orEmpty(),
            nowArtist = nowPlaying?.artist.orEmpty(),
            nowSecondary = nowPlaying?.secondary.orEmpty(),
            nowSource = nowPlaying?.source.orEmpty(),
            nowFetchedAt = nowPlaying?.fetchedAt ?: 0L,
            scheduleCurrent = scheduleCurrent,
            scheduleLine = scheduleLine,
            scheduleProgress = radioScheduleProgress(schedule, nowMs),
            scheduleUpcoming = radioScheduleUpcoming(schedule, nowMs),
            scheduleNext = scheduleNext,
            scheduleLoading = schedule == null && scheduleLoading,
            routeCount = station.playableUrls.size.coerceAtLeast(1),
            mediaId = mediaId,
            lyricsOffsetMs = station.lyricsOffsetMs.toLong(),
            stationArtwork = station.favicon,
            nowCoverUrl = nowPlaying?.coverUrl.orEmpty(),
        )
    }

    /** 电台歌词匹配键（艺人|歌名，小写；歌名为空返回空串表示无歌词可匹配）。 */
    fun radioLyricKey(artist: String?, title: String?): String {
        val t = title.orEmpty().trim()
        if (t.isEmpty()) return ""
        return artist.orEmpty().trim().lowercase(Locale.ROOT) + "|" + t.lowercase(Locale.ROOT)
    }

    /** 领域歌词版本 → 主题歌词版本；默认选中版本下标对齐经典（优先同步歌词）。 */
    fun radioLyricVersions(versions: List<RadioLyricsVersion>): List<ExRadioLyricVersion> =
        versions.map { v ->
            ExRadioLyricVersion(
                title = v.title,
                synced = v.lyrics.synced,
                lines = v.lyrics.lines.map { ExRadioLyricLine(it.timeMs, it.text) },
            )
        }

    /** 默认选中歌词版本下标：优先同步版，否则第一条；无版本 -1。 */
    fun preferredLyricIndex(versions: List<RadioLyricsVersion>): Int = RadioLyricsRules.preferredVersionIndex(versions)

    /** 逐行时间轴歌词当前高亮行：posMs 落在最后一条 timeMs ≤ posMs 的行；都在后面返回 -1。 */
    fun activeLyricIndex(lines: List<ExRadioLyricLine>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= posMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    /** 在播一行：曲目 · 艺人 · 专辑（去空去重）；全空返回空串（UI 不占行）。 */
    fun nowPlayingLine(title: String?, artist: String?, album: String? = null): String =
        listOf(title.orEmpty(), artist.orEmpty(), album.orEmpty())
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .joinToString(" · ")

    /** 领域文字稿行 → 主题行。领域模型暂无拼音（ro）字段，留空后 UI 自动不渲染该行。 */
    fun transcript(lines: List<TranscriptLine>): List<ExTranscriptLine> = lines.map {
        ExTranscriptLine(
            startSec = it.startSec,
            endSec = it.endSec,
            en = it.en,
            zh = it.zh,
            words = it.words,
        )
    }

    /**
     * 查词：字符下标 → 所在英文单词的下标区间（与经典 ReaderScreen 的 wordRangeAt 同口径）。
     * 认字母与词内撇号/连字符；落在标点或空白上回退到前一个字母；没有字母返回 null。
     */
    fun wordRangeAt(text: String, offset: Int): IntRange? = WordSelection.rangeAt(text, offset)

    /** 查词：字符下标 → 单词文本（去掉首尾引号；不含字母返回 null）。 */
    fun wordAt(text: String, offset: Int): String? = WordSelection.wordAt(text, offset)

    /** 查词卡：查词目标 + 生词本已有条目（null = 未收录）+ 词形提示 + AI 释义可用性 → 主题状态。 */
    fun wordCard(
        word: String,
        episodeId: String,
        sentenceEn: String,
        sentenceZh: String,
        startSec: Double,
        existingKnown: Boolean?,
        existingMeaning: String,
        hint: String,
        aiConfigured: Boolean,
        existingIgnored: Boolean = false,
    ): ExWord = ExWord(
        word = word,
        episodeId = episodeId,
        sentenceEn = sentenceEn,
        sentenceZh = sentenceZh,
        startSec = startSec,
        existingKnown = existingKnown,
        existingMeaning = existingMeaning,
        hint = hint,
        aiConfigured = aiConfigured,
        existingIgnored = existingIgnored,
    )

    /** 分享面板链接短显（与经典 ShareSheet.shortForSheet 同口径）：超过 50 字截成 47 + …。 */
    fun shareShort(text: String): String = if (text.length <= 50) text else text.take(47) + "…"

    /**
     * 单集分享面板：按经典 EpisodeShareSheet 的口径构造四行所需的全部数据——
     * 标题「单集 — 节目」、当前位置夹到 [0, 时长] 后的时钟与带时间戳链接（统一走 [ShareRules]）。
     */
    fun share(episodeId: String, show: Show, episode: Episode, positionSec: Int): ExShare {
        val upper = if (episode.durationSec > 0) episode.durationSec else Int.MAX_VALUE
        val pos = positionSec.coerceAtLeast(0).coerceAtMost(upper)
        val link = ShareRules.episodeLink(episode, show)
        val atLink = ShareRules.linkAt(episode, show, pos)
        return ExShare(
            episodeId = episodeId,
            show = show,
            episode = episode,
            title = listOf(episode.title, show.name).filter { it.isNotBlank() }.joinToString(" — "),
            stamp = ShareRules.fmt(pos),
            link = link,
            linkShort = shareShort(link),
            atLink = atLink,
            atLinkShort = shareShort(atLink),
            positionSec = pos,
        )
    }
}

