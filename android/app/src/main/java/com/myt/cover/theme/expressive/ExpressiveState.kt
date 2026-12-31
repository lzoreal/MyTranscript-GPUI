package com.myt.cover.theme.expressive

import androidx.compose.runtime.Immutable
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.data.DockItem
import com.myt.cover.data.DockLayoutRules
import com.myt.cover.feature.media.isMediaId
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.model.WordTime
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.reader.SearchField
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.reader.VocabStatus
import java.util.Locale

/** 主题内的一级画面。 */
enum class ExView { Home, Me, Inbox, History, Stats, Radio, LocalFiles, Notes, Favorites, Downloads, Discover, YearEnd, AllShows, Library, Calendar, ShowDetail, EpisodeDetail, Search, Player, Transcript, Video, Cards, Settings, AudioSources, Music }

/** 节目详情单集筛选（对应经典 ShowScreen 的 最新/最早/未听/已下载 四枚芯片）。 */
enum class ExShowTab(val label: String) { New("最新"), Old("最早"), Unheard("未听"), Offline("已下载") }

/** 节目详情每次滚到底追加的集数；首屏先显示同数量的缓存条目，不一次铺完整个 feed。 */
const val EX_SHOW_PAGE_SIZE = 20

/** 我的播客（订阅节目）筛选芯片：逐字对齐经典 LibraryScreen 的 全部 / 最近更新 / 有未读 / 按分类。 */
enum class ExLibChip(val key: String, val label: String) {
    All("all", "全部"),
    Recent("recent", "最近更新"),
    Unread("unread", "有未读"),
    Cat("cat", "按分类"),
}

/** 订阅节目的更新日历（仅日历页填充）：已发布单集按天归组 + 各节目推算的下集日期。 */
@Immutable
data class ExCalendar(
    /** 今天（本地零点毫秒）；0 表示尚未算出。 */
    val todayMs: Long = 0L,
    /** 日期（本地零点毫秒）→ 当天发布的单集（按发布时间升序）。 */
    val releasedByDay: Map<Long, List<ExEpisode>> = emptyMap(),
    /** 各订阅节目的下集预测（按预计日期升序）。 */
    val predictions: List<ExShowPrediction> = emptyList(),
    /** 已订阅节目总数（含被隐藏的）。 */
    val subscribed: Int = 0,
    /** 当前实际显示在日历里的节目数（[subscribed] 减去被隐藏的）。 */
    val shown: Int = subscribed,
    /** 订阅节目里历史不足、无法预测的数量（仅统计当前显示的节目）。 */
    val unpredicted: Int = 0,
    /** 日历「显示节目」浮层：所有已订阅节目及各自的显示开关。 */
    val filter: List<ExCalendarShowOption> = emptyList(),
)

/** 更新日历里某个已订阅节目的显示选项。 */
@Immutable
data class ExCalendarShowOption(
    val show: Show,
    val shown: Boolean,
)

/** 某个订阅节目的下集预测：优先按星期排期推算，拟合不上时按平均发布间隔兜底。 */
@Immutable
data class ExShowPrediction(
    val show: Show,
    /** 预计下次更新的本地日期（本地零点毫秒）；已超期时仍是推算出的那一天，不回填今天。 */
    val dueDayMs: Long,
    /** 上一集发布的日期（本地零点毫秒）。 */
    val lastDayMs: Long,
    /** 预计日期已经过去几天；0 = 今天或未来。 */
    val overdueDays: Int,
    /** 排期说明：「每周一、三更新」「工作日更新」「每天更新」或「平均 14 天一更」。 */
    val scheduleLabel: String,
    /** 参与统计的间隔数（最多 8 个）。 */
    val gapCount: Int,
)

/** 本地文件页内的浮层：导入方式选择 / 从链接导入（录音浮层由录制状态自动撑起）。 */
enum class ExLocalSheet { None, Import, Link }

/** 本地文件一行：首两字母封面 + 名称 + 「时长 · 转写状态」。 */
@Immutable
data class ExLocalFile(
    val id: String,
    val initials: String,
    val name: String,
    val sub: String,
    /** 正在被批量转写处理（转写中…）。 */
    val active: Boolean,
    /** 已有文字稿。 */
    val done: Boolean,
)

/** 「摘录与笔记」页的三段：对应经典的摘录本 / 书签 / 笔记三屏。 */
enum class ExNoteTab(val label: String) {
    Excerpts("摘录"),
    Bookmarks("书签"),
    Notes("笔记"),
}

/** 字幕页本集分段（对齐经典 ReaderTabBar）：文字稿 / 笔记 / 书签 / 生词 / 章节。 */
enum class ExTrTab(val label: String) {
    Text("文字稿"),
    Notes("笔记"),
    Marks("书签"),
    Vocab("生词"),
    Series("章节"),
}

/** 底部 Sheet。 */
enum class ExSheet {
None, Queue, Features, Reader, Line, Word, Share, ShareLine, AddFeed, Station, AddStation, RadioSleep, RadioLyrics, RadioMore,
    /** 电台筛选：国家/地区（ISO2 国家代码）与语言（目录 language token）。 */
    RadioCountry, RadioLanguage,
    /** 播放页：章节列表 / 倍速面板 / 睡眠定时面板；节目页：按节目设置。 */ Chapters, Speed, Sleep, ShowSettings,
    /** 更新日历「显示节目」：勾选哪些已订阅节目出现在日历中。 */
    CalendarShows,
    /** 设置「首页模块」：调整表现力首页各区段的顺序与开关。 */
    HomeModules,
    /** 设置「底栏」：调整底栏页签顺序、显隐与独立搜索圆钮。 */
    Dock,
    /** 首页「复习生词」：逐词回想释义并标记掌握。 */
    VocabReview,
    /** 字幕页「更多」：阅读设置 / 本集文字稿（复制·导出·重载）/ 学习工具 / 离线转写。 */
    ReaderMore,
    /** 字幕页「导出文字稿」格式选择（SRT / JSON）。 */
    ReaderExport,
    /** 字幕页「更多」内的本集面板子浮层（复用单集正文四面板）。 */
    ReaderAsk, ReaderAd, ReaderAsr,
    /** 音乐首页：账号管理（扫码登录 / 退出登录）。 */
    MusicAccount,
}

/**
 * 底栏长按上下文菜单的四类（对齐经典 DockMenu）：
 * 播客标签 → 浏览；电台标签 → 电台；搜索标签 → 搜索；迷你胶囊 / 全部功能标签 → 正在播放（直播电台或单集）。
 */
enum class ExDockMenu(val title: String) {
    Library("浏览"),
    Radio("电台"),
    Search("搜索"),
    Player("正在播放"),
}

/** 设置页分卡（设置项搜索按卡过滤；顺序与 ExSettingsView 中卡片出现顺序一致）。 */
enum class ExSettingsCard {
    Appearance, LiveAsr, Playback, Subtitle, Modules, SkipAds, Refresh,
    AiModel, AsrModel, Cache, Data, Sync, Subs, Plugins, About,
}

enum class ExPlayerStyle(val label: String) {
    AppleMusic("Apple"),
    Expressive("表现力"),
    Classic("经典"),
    Circle("圆封面"),
    Immersive("沉浸"),
}

/**
 * 歌词样式：与播放页样式同名同序的五个内置预设，外加「跟随播放器」。
 * [Auto] 直接取当前播放页样式对应的歌词预设，玩家切播放器样式时歌词同步换肤。
 */
enum class ExLyricStyle(val label: String) {
    Auto("跟随播放器"),
    Apple("Apple"),
    Expressive("表现力"),
    Classic("经典"),
    Circle("圆封面"),
    Immersive("沉浸");

    /** 解析成实际生效的内置歌词预设（Auto 跟随当前播放页样式）。 */
    fun resolve(playerStyle: ExPlayerStyle): ExLyricStyle = when (this) {
        Auto -> when (playerStyle) {
            ExPlayerStyle.AppleMusic -> Apple
            ExPlayerStyle.Expressive -> Expressive
            ExPlayerStyle.Classic -> Classic
            ExPlayerStyle.Circle -> Circle
            ExPlayerStyle.Immersive -> Immersive
        }
        else -> this
    }
}

enum class ExAppearance(val label: String) {
    Dark("暗色"),
    Light("亮色"),
    System("跟随系统"),
}

enum class ExTrLang(val label: String) {
    En("EN"),
    Zh("简中"),
}

enum class ExHomeFilter(val label: String) {
    All("全部"),
    New("新单集"),
    Favorites("收藏"),
    Downloaded("已下载"),
}

/** 首页 Hero 当前选片的来源：决定 Hero 状态标签与进度条取数。 */
enum class ExHeroReason { Playing, Resume, New, Latest }

/** 搜索范围芯片：只保留真实可过滤的范围（对齐经典 SEARCH_TABS，不摆没有索引的假范围）。 */
enum class ExSearchScope(val key: String, val label: String) {
    All("all", "全部"),
    Music("music", "音乐"),
    Artists("artists", "歌手"),
    Albums("albums", "专辑"),
    Podcasts("podcasts", "节目"),
    Episodes("episodes", "单集"),
    Radio("radio", "电台"),
    Online("online", "在线");

    /** 由音乐插件提供的范围：插件关闭时整组隐藏且不可选中。 */
    val isMusicScope: Boolean get() = this == Music || this == Artists || this == Albums
}

/** 在线目录（iTunes 检索）命中一行：名称 / 作者 / 封面地址 + 订阅态与订阅中忙态。 */
@Immutable
data class ExOnlineHit(
    val feedUrl: String,
    val name: String,
    val artist: String = "",
    val artworkUrl: String = "",
    val subscribed: Boolean = false,
    val busy: Boolean = false,
)

/** 音乐来源显示名（歌曲 / 歌手 / 专辑共用）。 */
fun musicProviderLabel(provider: String): String = when (provider) {
    "netease" -> "网易云"
    "qq" -> "QQ 音乐"
    "archive" -> "免费音频"
    else -> "音乐"
}

/** 音乐搜索命中一行（来自 music-home 插件的跨来源搜索；key 用于回查可播曲目）。 */
@Immutable
data class ExMusicHit(
    val key: String,
    val provider: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val coverUrl: String = "",
    val duration: Int = 0,
) {
    val providerLabel: String get() = musicProviderLabel(provider)
}

/** 音乐歌手搜索结果一行：key 用于打开歌手详情并加载热门歌曲。 */
@Immutable
data class ExMusicArtist(
    val provider: String,
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val alias: String = "",
    val trackCount: Int = 0,
    val albumCount: Int = 0,
) {
    val key: String get() = "$provider:$id"
    val providerLabel: String get() = musicProviderLabel(provider)
    val subtitle: String
        get() = listOf(
            "歌手",
            alias.takeIf { it.isNotBlank() },
            if (trackCount > 0) "$trackCount 首" else "",
            if (albumCount > 0) "$albumCount 张专辑" else "",
        ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
}

/** 音乐专辑搜索结果一行：key 用于打开专辑详情并加载曲目。 */
@Immutable
data class ExMusicAlbum(
    val provider: String,
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val artist: String = "",
    val trackCount: Int = 0,
    val publishYear: Int = 0,
) {
    val key: String get() = "$provider:$id"
    val providerLabel: String get() = musicProviderLabel(provider)
    val subtitle: String
        get() = listOf(
            artist.takeIf { it.isNotBlank() },
            if (publishYear > 0) "$publishYear" else "",
            if (trackCount > 0) "$trackCount 首" else "",
            "专辑",
        ).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
}

/** 歌手 / 专辑详情页状态：已加载曲目与加载/错误态；tracks 的 key 与歌曲命中一致。 */
@Immutable
data class ExMusicCollectionDetail(
    val kind: String,
    val provider: String,
    val id: String,
    val name: String,
    val coverUrl: String = "",
    val subtitle: String = "",
    val tracks: List<ExMusicHit> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
) {
    val providerLabel: String get() = musicProviderLabel(provider)
    val kindLabel: String get() = if (kind == "artist") "歌手" else "专辑"
}

/** 在线目录搜索状态：已发出关键词（用于与当前输入对齐）、命中、加载与错误。 */
@Immutable
data class ExSearchOnlineState(
    val query: String = "",
    val hits: List<ExOnlineHit> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

/** 音乐搜索状态：已发出关键词（用于与当前输入对齐）、歌曲/歌手/专辑命中、加载与错误，以及详情页状态。 */
@Immutable
data class ExSearchMusicState(
    val query: String = "",
    val hits: List<ExMusicHit> = emptyList(),
    val artists: List<ExMusicArtist> = emptyList(),
    val albums: List<ExMusicAlbum> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val detail: ExMusicCollectionDetail? = null,
)

/**
 * 一集可播内容：直接复用领域模型 [Show] / [Episode]（迁移时无需新造数据结构），
 * 只补主题需要的展示位（期号、筛选标记、双语文字稿）。封面仍走既有 `CoverImage(show)`。
 */
@Immutable
data class ExEpisode(
    val show: Show,
    val episode: Episode,
    val numberLabel: String = "",
    val isNew: Boolean = false,
    val isFavorite: Boolean = false,
    val isDownloaded: Boolean = false,
    val chapters: List<Chapter> = emptyList(),
    val transcript: List<ExTranscriptLine> = emptyList(),
) {
    val id: String get() = episode.id
    val durationMs: Long get() = episode.durationSec * 1000L
    /** 单集带视频源（播放 / 视频单集菜单与视频页入口的文案按它切换）。 */
    val hasVideo: Boolean get() = episode.hasVideo
    /** 媒体提供者合成的曲目单集：只属于媒体首页 / 队列 / 播放页，不进播客首页与播客搜索。 */
    val isMusicTrack: Boolean get() = isMediaId(id)
}

/** 文字稿一行：英文原文（可带词级时间）+ 简中译文 + 拼音音译。 */
@Immutable
data class ExTranscriptLine(
    val startSec: Double,
    val endSec: Double,
    val en: String,
    val zh: String = "",
    val ro: String = "",
    val words: List<WordTime> = emptyList(),
) {
    val startMs: Long get() = (startSec * 1000.0).toLong()
}

/** 收件箱一行：订阅节目的最新一集 + 是否未读。 */
@Immutable
data class ExInboxItem(
    val episode: ExEpisode,
    val unread: Boolean,
)

/**
 * 收听历史一行：来自本机收听日志（按最近收听时间倒序）。
 * [episode] 为本地目录里还在的集（有封面 / 期号 / 可点开续播）；已不在目录的集为 null，只展示日志里的标题与节目名。
 */
@Immutable
data class ExHistoryItem(
    val id: String,
    val episode: ExEpisode?,
    val title: String,
    val showName: String,
    val positionMs: Long,
    val finished: Boolean,
)

/** 收听统计：一次映射 `listenOverview()` + `listeningSummary()` 的全部展示位（口径与经典统计页一致）。 */
@Immutable
data class ExStats(
    val monthTotalMs: Long,
    val monthFinished: Int,
    val monthRead: Int,
    val streakDays: Int,
    val weekBars: List<ExStatBar>,
    /** 本月听最多的节目（overview.topShows）。 */
    val monthTop: List<ExStatShow>,
    /** 累计收听（summary）。 */
    val totalMs: Long,
    val listenedCount: Int,
    val finishedCount: Int,
    val progressCount: Int,
    val topShows: List<ExStatShow>,
    val year: Int,
    val yearMonths: List<ExStatMonth>,
    /** 最近 18 周（126 天，旧 → 新，含未收听的 0 值天）收听热力。 */
    val heatDays: List<ExStatHeat> = emptyList(),
)

/** 收听热力图的一格。 */
@Immutable
data class ExStatHeat(
    val date: String,
    val totalMs: Long,
    val today: Boolean = false,
)

/** 最近 7 天的一根柱。 */
@Immutable
data class ExStatBar(
    val date: String,
    val label: String,
    val dayOfMonth: Int,
    val totalMs: Long,
    val today: Boolean,
)

/** 统计里的节目行：目录里还在的节目挂 [show]（出封面）；空则只有名字。 */
@Immutable
data class ExStatShow(
    val show: Show?,
    val showId: String,
    val name: String,
    val cat: String,
    val listenedMs: Long,
    val episodesListened: Int,
)

/** 年度回顾的一张月卡。 */
@Immutable
data class ExStatMonth(
    val month: Int,
    val totalMs: Long,
    val episodes: Int,
    val activeDays: Int,
    val averageDailyMs: Long,
    val current: Boolean,
)

/** 某天明细里的一集。 */
@Immutable
data class ExStatDayEpisode(
    val title: String,
    val totalMs: Long,
)

/** 摘录本一行：时间区间 + 摘录正文 + 出处；点按跳到那一集那一秒。 */
@Immutable
data class ExExcerptItem(
    val id: String,
    val episodeId: String,
    /** 已格式化的时间区间（如 0:12–0:28）。 */
    val range: String,
    val text: String,
    /** 「单集标题 · 节目名」，都缺省时为「未知单集」。 */
    val source: String,
    val startSec: Double,
    val endSec: Double = 0.0,
    val episodeTitle: String = "",
    val showName: String = "",
)

/** 书签一行：英文原句 + 可选译文 + 出处（节目 · 第 N 秒）。 */
@Immutable
data class ExBookmarkItem(
    val id: String,
    val episodeId: String,
    /** 带引号的原句。 */
    val quote: String,
    val line: String,
    val source: String,
    val startSec: Double,
    /** 用户改名后的标题；空串时显示原句。 */
    val title: String = "",
)

/** 笔记一行：引用句 + 可选笔记正文 + 出处（节目 · M月d日 HH:mm）。 */
@Immutable
data class ExNoteItem(
    val key: String,
    val episodeId: String,
    val at: Long,
    /** 带引号的引用句。 */
    val quote: String,
    val body: String,
    val source: String,
)

/** 生词本一行（字幕页「生词」分段）：单词 + 释义 + 学习中/已掌握/已忽略 + 语境句。 */
@Immutable
data class ExVocabItem(
    val word: String,
    val meaning: String,
    val known: Boolean,
    val context: String = "",
    /** 加入时间（毫秒），列表按它倒序。 */
    val at: Long = 0L,
    /** 用户忽略：保留词条，正文降透明不画下划线。 */
    val ignored: Boolean = false,
) {
    val status: VocabStatus get() = when {
        ignored -> VocabStatus.Ignored
        known -> VocabStatus.Known
        else -> VocabStatus.Learning
    }
}

/** 下载一行（已下载或下载中）：封面 + 标题 + 「状态 · 节目名」+ 删除/取消键；下载中另带进度条。 */
@Immutable
data class ExDownloadItem(
    val id: String,
    val show: Show?,
    val title: String,
    /** 「下载中 35% · 节目名」/「42.3 MB · 节目名」/「未完成 · 节目名」。 */
    val sub: String,
    /** 正在下载（有进度分数）；尾部键语义随之变为「取消下载」。 */
    val downloading: Boolean,
    /** 进度 0..1；未在下载时为 0。 */
    val fraction: Float,
    /** 已下载完成（可点开单集）。 */
    val done: Boolean,
)

/** 下载页按节目汇总的占用（真实字节 / 集数）。 */
data class ExDownloadGroup(val showName: String, val bytes: Long, val count: Int)

/** 单句/摘录引用卡与分享面板数据。 */
data class ExLineShare(
    val episodeId: String,
    val showName: String,
    val episodeTitle: String,
    val en: String,
    val zh: String,
    val clock: String,
    val startSec: Double,
    val link: String,
)

/** 全局文字稿搜索命中（跨已缓存文字稿的单集）。 */
data class ExSearchTranscriptHit(
    val episodeId: String,
    val title: String,
    val showName: String,
    val snippet: String,
    val snippetZh: String,
    val startSec: Double,
    val clock: String,
)

/** 节目卡片（发现页排行榜 / 本站目录 / 订阅态共用）：封面 + 名称 + 「主播 · 分类」+ 订阅态。 */
@Immutable
data class ExShowCard(
    val id: String,
    val show: Show,
    val name: String,
    /** 「主播 · 分类」（目录行）或分类名（排行卡另带 cat）。 */
    val meta: String,
    val cat: String,
    val subscribed: Boolean,
    /** 排行榜名次（1 起）；目录行为 0。 */
    val rank: Int = 0,
    /** 该节目的未读新单集数（全部节目页用）；其它列表为 0。 */
    val unread: Int = 0,
)

/** 精选合集：分类名 + 该分类节目数 + 前三个节目。 */
@Immutable
data class ExCollection(
    val category: String,
    val count: Int,
    val shows: List<Show>,
)

/** 发现页一次派生出的三块：排行榜（最多 8）、精选合集（最多 2）、本站目录（最多 4）。 */
@Immutable
data class ExDiscover(
    val ranked: List<ExShowCard> = emptyList(),
    val collections: List<ExCollection> = emptyList(),
    val catalog: List<ExShowCard> = emptyList(),
)

/** Apple Podcasts 榜单一行（在线榜单浮层）：名次 + 名称 + 「分类 · 作者」+ 订阅/查询中。 */
@Immutable
data class ExChartEntry(
    val appleId: String,
    val name: String,
    val meta: String,
    val link: String,
    val artworkUrl: String,
    val subscribed: Boolean,
    val busy: Boolean,
)

/** 榜单节目预览里的一条最近单集：标题 + 日期 + 时长（秒）。 */
@Immutable
data class ExChartEpisode(
    val title: String,
    val date: String,
    val seconds: Int,
)

/** 榜单节目站内预览的异步详情：RSS 频道简介 + 最近单集 + 订阅态。 */
@Immutable
data class ExChartPreviewDetail(
    val appleId: String,
    val feedUrl: String = "",
    val loading: Boolean = false,
    val description: String = "",
    val episodes: List<ExChartEpisode> = emptyList(),
    val error: String? = null,
    /** 已订阅时对应本地节目 id（用于「查看节目」）；未订阅为 null。 */
    val subscribedShowId: String? = null,
    /** feed 已注册、正在载入订阅。 */
    val pending: Boolean = false,
) {
    val hasFeed: Boolean get() = feedUrl.startsWith("http://") || feedUrl.startsWith("https://")
}

/** 节目详情里的一条单集：标题 + 「日期 · 时长」+ 文字稿等标记 + 收听进度与播放态。 */
@Immutable
data class ExShowEpisode(
    val id: String,
    val title: String,
    val meta: String,
    val hasTranscript: Boolean,
    val isSample: Boolean,
    val finished: Boolean,
    val partial: Boolean,
    val fraction: Float,
    val isCurrent: Boolean,
    val playing: Boolean,
    /** 季编号（0 = 未提供）；界面在季变化处插入分组标题。 */
    val season: Int = 0,
    val explicit: Boolean = false,
    val downloaded: Boolean = false,
)

/** 节目详情（仅 ShowDetail 视图填充）：hero + 订阅态 + 当前筛选下的单集列表。 */
@Immutable
data class ExShowDetail(
    val id: String,
    val show: Show,
    val cat: String,
    /** 「主播 · 更新频率」。 */
    val meta: String,
    val subscribed: Boolean,
    /** 目录里第一集的 id（「最新一集」按钮起播目标）；没有单集时为 null。 */
    val latestId: String?,
    val tab: ExShowTab,
    val episodes: List<ExShowEpisode>,
    /** 当前筛选下的空态文案。 */
    val emptyText: String,
    /** 当前筛选下（未分页前）的总集数；[episodes] 只含已展开的分页。 */
    val totalCount: Int = episodes.size,
    /** 完整集数 RSS 仍在拉取。 */
    val feedLoading: Boolean = false,
    /** 完整集数拉取失败的原因；已有目录集数继续可用。 */
    val feedError: String? = null,
    /** 频道简介原始 HTML（Show notes 富文本，支持链接）。 */
    val descriptionHtml: String = "",
    /** 节目主页 / 赞助链接。 */
    val link: String = "",
    val supportUrl: String = "",
) {
    val hasMore: Boolean get() = episodes.size < totalCount
}

/** 单集详情里的一章：序号 + 标题 + 起始时间；[active] 为当前播放所在章。 */
@Immutable
data class ExEpisodeChapter(
    val index: Int,
    val title: String,
    /** 章节起点（秒），点行跳到这里。 */
    val startSec: Int,
    val clock: String,
    val active: Boolean,
    val img: String = "",
    val url: String = "",
)

/** 单集详情（仅 EpisodeDetail 视图填充）：对应经典 EpisodeScreen 的首屏与正文。 */
@Immutable
data class ExEpisodeDetail(
    val id: String,
    val show: Show,
    val showName: String,
    val title: String,
    /** 「2026/11/13 · 10 分钟 · 5 章 · 无在线音频」（有才拼）。 */
    val meta: String,
    val hasAudio: Boolean,
    /** 是否带视频流（有才摆「视频」次级动作）。 */
    val hasVideo: Boolean = false,
    val isFavorite: Boolean,
    val downloaded: Boolean,
    val downloading: Boolean,
    /** 下载键文案：已下载 / 下载中 / 下载。 */
    val downloadLabel: String,
    val isCurrent: Boolean,
    val playing: Boolean,
    val partial: Boolean,
    /** 主胶囊文案：暂停 / 继续播放 / 播放。 */
    val playLabel: String,
    val chaptersLoading: Boolean,
    /** 已检查过且确实没有章节（且不在加载 / AI 生成中）——显示空态行 + AI 生成。 */
    val chaptersEmptyChecked: Boolean,
    /** 章节区状态行：「正在用 AI 生成章节…」/「正在加载章节…」/「章节 · 5 段」/「尚未加载章节」。 */
    val chaptersStateText: String,
    val chapterError: String?,
    val aiBusy: Boolean,
    val aiError: String?,
    /** 当前章节来自 AI 生成（标题行按钮变为「恢复 RSS / AI 重新生成」）。 */
    val aiOrigin: Boolean,
    val chapters: List<ExEpisodeChapter>,
    /** 文字稿预览（至多 3 行）；点行读那一句。 */
    val lines: List<ExTranscriptLine>,
    val bilingual: Boolean,
    val description: String,
    /** Show notes 原始 HTML（链接 / 时间戳富文本）。 */
    val descriptionHtml: String = "",
    val inQueue: Boolean = false,
    val isPlayed: Boolean = false,
    val artworkUrl: String = "",
    val explicit: Boolean = false,
    val link: String = "",
    val episodeNumberLabel: String = "",
    val showLink: String = "",
    val showSupportUrl: String = "",
)

/** 广告区间面板里的一段：起止秒 + 类型标签（广告 / 自我推广 / 寒暄）+ 是否 AI / 强命中 + 命中理由。 */
@Immutable
data class ExAdRange(
    val startSec: Int,
    val endSec: Int,
    val tagLabel: String,
    val ai: Boolean,
    val strong: Boolean,
    val why: String,
)

/** 广告区间面板（有文字稿才出现）：自动跳过 / 级别 / AI 语义扫描 / 区间列表 / 手动标记。 */
@Immutable
data class ExAdPanel(
    val ranges: List<ExAdRange>,
    val autoSkip: Boolean,
    val levelLabel: String,
    val aiBusy: Boolean,
    val aiError: String?,
    val aiHasResult: Boolean,
    val aiConfigured: Boolean,
    /** 正在从当前时间标记广告时的起点（秒）；null = 未在标记。 */
    val markStartSec: Int?,
    /** 本集是否可播（跳过 / 听开头只在可播时生效）。 */
    val enabled: Boolean,
)

/** 本集问答的一条本地检索命中。 */
@Immutable
data class ExAskHit(
    val startSec: Double,
    val clock: String,
    val text: String,
    val zh: String,
)

/** AI 回答里的一条带时间引用。 */
@Immutable
data class ExAskCitation(val label: String, val sec: Double)

/** 本集问答的 AI 回答（加载中 / 失败 / 正文 + 引用）。 */
@Immutable
data class ExAskAi(
    val question: String,
    val loading: Boolean,
    val error: String,
    val answer: String,
    val citations: List<ExAskCitation>,
)

/** 本集问答面板：输入词 + 检索态 + 命中列表 + AI 回答。 */
@Immutable
data class ExAskPanel(
    val query: String,
    val searched: Boolean,
    val hits: List<ExAskHit>,
    val hasLines: Boolean,
    val aiConfigured: Boolean,
    val ai: ExAskAi?,
)

/** Podcasting 2.0 的一位人物：姓名 + 「角色 · 分组」。 */
@Immutable
data class ExPerson(val name: String, val sub: String)

/** Podcasting 2.0 的一个其他音源：标题 + 「视频/音频 · 类型 · 体积」+ 直链。 */
@Immutable
data class ExAlternate(val title: String, val meta: String, val uri: String)

/** Podcasting 2.0 扩展：谁在这集里 / 这一集的其他音源（两者都空时整块不渲染）。 */
@Immutable
data class ExExtras(
    val persons: List<ExPerson> = emptyList(),
    val alternates: List<ExAlternate> = emptyList(),
)

/** 离线语音转写面板（模型下载 / 就绪 / 本机音频 / 转写进度 / 结果 / 失败）。 */
@Immutable
data class ExAsrPanel(
    val modelReady: Boolean,
    val modelError: String?,
    val modelDownloading: Boolean,
    val modelStage: String,
    val modelFraction: Float,
    val modelSizeLabel: String,
    /** 本机是否已有该集音频。 */
    val local: Boolean,
    val transcribing: Boolean,
    val stage: String,
    val fraction: Float,
    /** 离线文字稿句数（转写产物）；null = 还没有结果。 */
    val resultCount: Int?,
    val hasCache: Boolean,
    val error: String?,
    /** 本集音频下载进度；null = 未在下载。 */
    val downloadFraction: Float?,
    val downloadedLabel: String,
    val hasAudio: Boolean,
)

/** 实时识别一条识别行：起始秒 + 显示时钟（m:ss）+ 文本。 */
@Immutable
data class ExLiveLine(val atSec: Double, val clock: String, val text: String)

/**
 * 实时识别状态（对应经典 ui/LiveAsrUi 的 LiveAsrBar / LiveAsrTranscript）：
 * [on]=false 且 [err]=false 时整条不显示；[stream]=直播流跟随播放无提前量；[paused]=直播会话遇普通暂停；
 * [err]=错误态（圆点变红、无复制/进度条、动作变「关闭」）；[leadSecs]=实时字幕提前量（0 = 跟随播放）；
 * [moduleOn]=「实时识别」模块开关（关掉后播放器顶栏不再给入口，设置页可重开）。
 */
@Immutable
data class ExLiveAsr(
    val on: Boolean = false,
    val episodeId: String? = null,
    val stream: Boolean = false,
    val err: Boolean = false,
    val text: String = "",
    val lines: List<ExLiveLine> = emptyList(),
    val aheadSec: Double = 0.0,
    val progress: Float = 0f,
    val paused: Boolean = false,
    val leadSecs: Int = 60,
    val moduleOn: Boolean = true,
    /** 单集直读失败后回退到播放器输出抽头：跟随播放、无提前量（不显示「跟随直播」）。 */
    val tapped: Boolean = false,
) {
    /** 这一集（当前在播单集）是否正由实时识别接管文字稿。 */
    fun here(episodeId: String?): Boolean = on && episodeId != null && this.episodeId == episodeId

    /** 条是否应该出现（识别中或出错）。 */
    val visible: Boolean get() = on || err
}

/** 学习卡片页的一张卡：从当前集文字稿里挑出的一句中英（带句索引与起始时钟）。 */
@Immutable
data class ExCardLine(
    val index: Int,
    val startSec: Double,
    val clock: String,
    val en: String,
    val zh: String,
)

/**
 * 学习卡片页（对应经典 PluginCardsScreen）：
 * [enabled]=false → 插件停用态；[enabled] 且 [episodeId]=null → 没有选中的单集；
 * 否则按文字稿三态（[loading] / [error] / [ready]），就绪时 [lines] 为空 = 没有可做卡片的句子。
 */
@Immutable
data class ExCards(
    val enabled: Boolean,
    val episodeId: String? = null,
    val show: Show? = null,
    val episodeTitle: String = "",
    val showName: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val ready: Boolean = false,
    val lines: List<ExCardLine> = emptyList(),
)

/** 单集详情正文四面板（仅 EpisodeDetail 视图填充）。 */
@Immutable
data class ExEpisodePanels(
    val ad: ExAdPanel? = null,
    val ask: ExAskPanel? = null,
    val extras: ExExtras? = null,
    val asr: ExAsrPanel? = null,
)

/** 「我的」页主视觉里的一根 7 日脉冲（当天用主色）。 */
@Immutable
data class ExMeBar(
    val label: String,
    /** 相对本周最高一天的归一化高度 0..1。 */
    val fraction: Float,
    val today: Boolean,
    /** 当日收听分钟数（四舍五入，0 = 未收听）；柱顶标注用。 */
    val minutes: Int = 0,
)

/** 「我的」页（仅 Me 视图填充）：本月收听大数字 + 7 日脉冲 + 四列摘要 + 四个数字捷径 + 各资料计数。 */
@Immutable
data class ExMe(
    val monthHours: Int,
    val monthMinutes: Int,
    val weekBars: List<ExMeBar>,
    /** 「3时5分」/「5 分」（本周合计）。 */
    val weekLabel: String,
    val monthFinished: Int,
    val streakDays: Int,
    val monthRead: Int,
    val inboxUnread: Int,
    val queueCount: Int,
    val historyCount: Int,
    val downloadCount: Int,
    val favoriteCount: Int,
    val excerptCount: Int,
    val bookmarkCount: Int,
    val noteCount: Int,
    val statsEnabled: Boolean,
)

/** 视频页字幕窗一行（当前句前后 4 行窗口；active = 当前句且本集在播）。zh 为 null 时只显示英文。 */
@Immutable
data class ExVideoLine(
    val index: Int,
    val startSec: Double,
    val en: String,
    val zh: String?,
    val active: Boolean,
)

/** 视频播放页（仅 Video 视图填充）：16:9 舞台状态 + 标题元信息 + 动作键 + 字幕窗。 */
@Immutable
data class ExVideo(
    val id: String,
    val show: Show,
    val title: String,
    /** 「节目 · 日期 · 时长」。 */
    val meta: String,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    /** 舞台真实视频模式：在视频模式且在播才隐藏中央播放键。 */
    val playing: Boolean,
    val downloading: Boolean,
    val downloaded: Boolean,
    /** 「已下载」/「下载中 N%」/「下载本集」。 */
    val downloadLabel: String,
    val buffering: Boolean,
    val error: String?,
    val positionMs: Long,
    val durationMs: Long,
    val transcriptLoading: Boolean,
    val transcriptError: String?,
    val transcriptEmpty: Boolean,
    val lines: List<ExVideoLine>,
)

/** 精听四步状态（对齐经典 IntensivePanel）：四步完成度 + 本集笔记计数 + 第 4 步复述输入 + 盲听遮稿。 */
@Immutable
data class ExIntensive(
    val steps: List<Boolean> = listOf(false, false, false, false),
    val note: String = "",
    val episodeNotes: Int = 0,
    val blind: Boolean = false,
)

/** 复读循环状态（对齐经典 RepeatStatusRow）：[startSec]–[endSec] 区间 + 剩余 [left] 遍。 */
@Immutable
data class ExRepeat(
    val startSec: Double,
    val endSec: Double,
    val left: Int,
)

/** 字幕长按句目标（长按浮层打开时非空）。 */
@Immutable
data class ExLineTarget(
    val episodeId: String,
    val index: Int,
    val en: String,
    val zh: String,
    val startSec: Double,
    val bookmarked: Boolean,
)

/**
 * 查词卡目标：点到的英文单词 + 出处句 + 已有生词状态（对应经典 WordTarget + WordLookupSheet，
 * 状态对齐 Windows 查词面板三态）。
 * [existingKnown]：null = 生词本未收录；true = 已掌握 / 学习中；[existingIgnored] = 已忽略。
 * [existingMeaning] = 已存释义（编辑框初值）；[hint] = 词形提示（空串不显示）；[aiConfigured] = 是否可用 Gemini 释义。
 */
@Immutable
data class ExWord(
    val word: String,
    val episodeId: String,
    val sentenceEn: String,
    val sentenceZh: String,
    val startSec: Double,
    val existingKnown: Boolean? = null,
    val existingMeaning: String = "",
    val hint: String = "",
    val aiConfigured: Boolean = false,
    val existingIgnored: Boolean = false,
) {
    /** 生词本里已有这个词（可更新释义 / 切三态 / 移出）。 */
    val saved: Boolean get() = existingKnown != null

    /** 当前三态；未收录为 null。 */
    val existingStatus: VocabStatus? get() = when {
        existingKnown == null -> null
        existingIgnored -> VocabStatus.Ignored
        existingKnown -> VocabStatus.Known
        else -> VocabStatus.Learning
    }
}

/**
 * 单集分享面板（对应经典 ui/ShareSheet 的 EpisodeShareSheet）：
 * 标题 / 当前位置时钟 / 单集链接与带时间戳链接（原文 + 面板内 50 字短显）/ 当前位置秒。
 */
@Immutable
data class ExShare(
    val episodeId: String,
    val show: Show,
    val episode: Episode,
    /** 「单集标题 — 节目名」。 */
    val title: String,
    /** 当前位置时钟（m:ss），已按 [0, 时长] 夹紧。 */
    val stamp: String,
    val link: String,
    val linkShort: String,
    val atLink: String,
    val atLinkShort: String,
    /** 当前位置秒（生成分享卡用，与 [stamp] 同口径夹紧）。 */
    val positionSec: Int,
)

/** 电台筛选选项（[ExUiState.radioCountryFacets] / [ExUiState.radioLanguageFacets]）；按台数降序排列。 */
@Immutable
data class ExFacet(
    val value: String,
    val count: Int = 0,
)

/** 直播电台一行（目录项 / 在播台）。 */
@Immutable
data class ExStation(
    val id: String,
    val name: String,
    val meta: String = "",
    val isFavorite: Boolean = false,
    /** 是否为当前活动直播台（已选中，可能暂停中；播放态以 [ExUiState.isPlaying] 为准）。 */
    val isLive: Boolean = false,
    /** 国家（目录原始字段，电台页列表分层展示用）。 */
    val country: String = "",
    /** ISO 3166-1 alpha-2 国家代码（目录筛选值，缺失为空）。 */
    val countryCode: String = "",
    /** 上游语言名称（小写逗号分隔；筛选时按单个 token 匹配，缺失为空）。 */
    val language: String = "",
    /** 城市（目录原始字段）。 */
    val city: String = "",
    /** 风格标签（目录原始字段，逗号分隔原样保留）。 */
    val tags: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    /** 可用直播线路数（主线路 + 备用线路，至少 1）。 */
    val streamCount: Int = 1,
    /** 目录标注的高音质电台。 */
    val hq: Boolean = false,
    /** 真实台标地址（https）；列表优先显示，加载失败或无地址时回退首字标。 */
    val artworkUrl: String = "",
)

/** 电台节目单一行（电台详情浮层的「今天节目单」）。 */
@Immutable
data class ExProgramRow(
    val time: String,
    val title: String,
    val presenter: String = "",
    /** 「正在播出」/「已播出」/「– HH:mm」。 */
    val status: String = "",
    /** 0 未播 / 1 正在播出 / 2 已播出（对应 ProgramTiming 序数）。 */
    val timing: Int = 0,
)

/** 电台今日节目单视图（电台详情浮层）：来源行 + 当前节目 / 下一档 + 全天节目列表。 */
@Immutable
data class ExRadioScheduleView(
    /** 「NPO Radio 1 · 荷兰时间」，可带「· 缓存 · 刷新中…」。 */
    val providerLine: String = "",
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val unsupported: Boolean = false,
    val fromCache: Boolean = false,
    val currentTitle: String = "",
    val currentPresenter: String = "",
    val currentRemaining: String = "",
    val nextLine: String = "",
    val programs: List<ExProgramRow> = emptyList(),
)

/** 电台详情浮层数据（[ExSheet.Station] 打开时非空；按 vm 真实电台 / 收藏 / 在播 / 节目单派生）。 */
@Immutable
data class ExStationDetail(
    val station: ExStation,
    /** 「国家 · 城市」，都空时为「网络电台」。 */
    val place: String = "",
    /** 「标签 · codec · 128 kbps」。 */
    val meta: String = "",
    val isCustom: Boolean = false,
    val isLive: Boolean = false,
    val isPlaying: Boolean = false,
    /** 校验通过的电台主页 URL；null 不显示「打开电台主页」。 */
    val homepage: String? = null,
    val nowTitle: String = "",
    val nowSecondary: String = "",
    val nowSource: String = "",
    val schedule: ExRadioScheduleView = ExRadioScheduleView(),
)

/**
 * 电台直播播放页（[ExView.Player] 且活动台非空时派生；对应经典 RadioPlayerScreen）。
 * 直播大封面 / LIVE 状态 / 台名与副标题 / 在播歌曲 / 节目单摘要 / 失败重试 / 实时识别区 / 播控与快捷操作。
 */
@Immutable
data class ExRadioPlayer(
    val station: ExStation,
    /** 「国家 · 城市 · 标签」，都空时为「网络电台」。 */
    val subtitle: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    /** 当前直播流播放失败原因；非空时播放页显示「播放失败：…」+ 重试。 */
    val error: String? = null,
    val nowTitle: String = "",
    val nowArtist: String = "",
    /** 「艺人 · 专辑」（无艺人时只留专辑）。 */
    val nowSecondary: String = "",
    val nowSource: String = "",
    /** 在播元数据拉取时间戳（歌词时间基准；0 = 未知，用当前时钟）。 */
    val nowFetchedAt: Long = 0L,
    /** 当前节目名（今日节目单正在播出的那一档）；空串 = 无节目单或未匹配。 */
    val scheduleCurrent: String = "",
    /** 「还有 N 分钟 · 接下来 HH:mm 节目名」或「即将播出 · HH:mm · 节目名」。 */
    val scheduleLine: String = "",
    /** 当前节目进度（0–1，按节目起止分钟与当地时刻计算；无节目为 0）。 */
    val scheduleProgress: Float = 0f,
    /** 接下来几档节目（「HH:mm 标题」，最多 3 档；无节目单为空）。 */
    val scheduleUpcoming: List<String> = emptyList(),
    /** 当前无节目、仅下一档时的「即将播出 · HH:mm · 节目名」。 */
    val scheduleNext: String = "",
    val scheduleLoading: Boolean = false,
    /** 可用线路数（>1 时「更多」里显示切换线路）。 */
    val routeCount: Int = 1,
    /** 直播流媒体 id（实时识别会话归属判定）。 */
    val mediaId: String = "",
    /** 歌词时间偏移（毫秒）。 */
    val lyricsOffsetMs: Long = 0L,
    /** 电台台标（https）；在播歌曲暂无封面时回退。 */
    val stationArtwork: String = "",
    /** 在播歌曲封面（台方元数据提供，https；空 = 由 UI 按艺人 + 歌名在线匹配）。 */
    val nowCoverUrl: String = "",
)

/** 电台歌词一行（时间毫秒 + 文本）。 */
@Immutable
data class ExRadioLyricLine(val timeMs: Long, val text: String)

/** 电台歌词一个版本（标题 + 是否逐行时间轴 + 行）。 */
@Immutable
data class ExRadioLyricVersion(val title: String, val synced: Boolean, val lines: List<ExRadioLyricLine> = emptyList())

/**
 * 电台歌词状态（对应经典 RadioPlayerScreen 内联的 lyricVersions / lyricVersionIndex / lyricQuery / lyricSearch* 本地状态；
 * 正式产品由桥接维护，预览由 Demo 控制器维护，UI 只渲染与派发意图）。
 */
@Immutable
data class ExRadioLyrics(
    /** 当前匹配的「艺人|歌名」键；空串 = 当前在播歌曲无歌词。 */
    val key: String = "",
    val loading: Boolean = false,
    /** 是否已走完一次匹配（区分「匹配中」与「没找到」）。 */
    val fetched: Boolean = false,
    val versions: List<ExRadioLyricVersion> = emptyList(),
    val index: Int = 0,
    /** 搜歌词输入行是否展开。 */
    val searchOpen: Boolean = false,
    val query: String = "",
    val searching: Boolean = false,
    /** 上一次搜索没有命中。 */
    val miss: Boolean = false,
) {
    val current: ExRadioLyricVersion? get() = versions.getOrNull(index)
}

/** 电台分类（key 与 ViewModel/目录分类一致）。 */
enum class ExRadioCat(val key: String, val label: String) {
    All("all", "全部"),
    Favorites("fav", "收藏"),
    Mine("mine", "我的电台"),
    News("news", "新闻"),
    Music("music", "音乐"),
    Talk("talk", "谈话"),
    Sports("sports", "体育"),
    Culture("culture", "文化"),
    Lifestyle("lifestyle", "生活"),
    Religion("religion", "宗教"),
    Entertainment("entertainment", "娱乐"),
    Kids("kids", "少儿"),
}

/** 年度榜单节目预览：RSS 最近单集一行。 */
@Immutable
data class ExYearEpisode(val title: String, val date: String, val seconds: Int)

/** 年度榜单节目详情浮层（对齐 Windows `PodcastPreview`）：先给档案资料与上榜记录，再异步补最近 8 集。 */
@Immutable
data class ExYearPreview(
    val showId: String,
    val feedUrl: String,
    val loading: Boolean = false,
    val episodes: List<ExYearEpisode> = emptyList(),
    val error: String? = null,
    /** 已订阅时对应节目 id（用于「查看节目」）；未订阅为 null。 */
    val subscribedShowId: String? = null,
    /** feed 已注册、正在载入订阅。 */
    val pending: Boolean = false,
) {
    val hasFeed: Boolean get() = feedUrl.startsWith("http://") || feedUrl.startsWith("https://")
}

/**
 * 表现力主题的完整 UI 状态（唯一数据源）。
 *
 * 迁移约定：正式产品里由 `AppViewModel` 经一个适配器（`ExpressiveVmAdapter`）映射成该对象，
 * 意图经 `send(ExIntent)` 路由回 ViewModel 的既有方法；UI 包内不直接引用 `AppViewModel`，
 * 也不直接读写 `PrefsStore`。这样主题包可以整包替换/删除，不会反噬领域层。
 */
@Immutable
/** ExUiState 的扩展字段分组（全部默认值，旧状态构造无需改动）。 */
/** 插件化音源页的只读展示模型（协议镜像 data/AudioPluginRules，不进入播客库列表）。 */
data class ExAudioPlugin(val id: String, val name: String, val media: String)

data class ExAudioWork(
    val pluginId: String,
    val pluginName: String,
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val cover: String,
    val stream: String,
    val durationLabel: String,
)

data class ExAudioTrack(
    val pluginId: String,
    val workId: String,
    val id: String,
    val title: String,
    val artist: String,
    val durationLabel: String,
    val stream: String,
)

/** 设置 · 关于 · 应用更新状态（映射自 feature.update.AppUpdateUiState）。 */
enum class ExUpdatePhase { Idle, Checking, UpToDate, Available, Downloading, ReadyToInstall, Failed }

@Immutable
data class ExUpdateUi(
    val phase: ExUpdatePhase = ExUpdatePhase.Idle,
    val version: String = "",
    val notes: String = "",
    val sizeLabel: String = "",
    val progressLabel: String = "",
    val progress: Float = 0f,
    val error: String = "",
    val autoCheck: Boolean = true,
)

data class ExUiExtras(
    val appUpdate: ExUpdateUi = ExUpdateUi(),
    val audioQuery: String = "",
    val audioPluginFilter: String = "",
    val audioMediaFilter: String = "",
    val audioPlugins: List<ExAudioPlugin> = emptyList(),
    val audioLoading: Boolean = false,
    val audioSearched: Boolean = false,
    val audioError: String? = null,
    val audioWorks: List<ExAudioWork> = emptyList(),
    val audioDetail: ExAudioWork? = null,
    val audioDetailTracks: List<ExAudioTrack> = emptyList(),
    val audioDetailLoading: Boolean = false,
    val audioDetailError: String? = null,
    val musicHomeAvailable: Boolean = false,
    val musicHome: com.myt.cover.feature.media.MediaHomeController? = null,
    /** 正在播放音乐单集时的播放模式（顺序循环 / 随机播放 / 单曲循环）；播客单集为 null。 */
    val musicPlayMode: com.myt.cover.feature.media.MediaPlayMode? = null,
    val sleepRemainingMin: Int? = null,
    val sleepFade: Boolean = true,
    val skipSilence: Boolean = false,
    val loudnessBoost: Boolean = false,
    val speedPerShow: Boolean = false,
    val queueUndo: Boolean = false,
    val inboxUndo: Boolean = false,
    val downloadAutoDelete: Boolean = false,
    val downloadKeepLatest: Int = 0,
    val downloadChargingOnly: Boolean = false,
    val downloadsGroups: List<ExDownloadGroup> = emptyList(),
    val showQuery: String = "",
    val showPinned: Boolean = false,
    val showSpeedOverride: Float? = null,
    val showAutoDownload: Boolean = false,
    val showNotifyNew: Boolean = true,
    val showQueueFirst: Boolean = false,
    val searchTranscriptHits: List<ExSearchTranscriptHit> = emptyList(),
    val searchTranscriptLoading: Boolean = false,
    val queueAutoDownload: Boolean = false,
    val newEpisodeNotify: Boolean = true,
    val lineShare: ExLineShare? = null,
    val aiProvider: String = "gemini",
    val aiProviderLabel: String = "Gemini",
    val aiBaseUrl: String = "",
    val aiModels: List<String> = emptyList(),
    val aiKeyOptional: Boolean = false,
    val aiEditableBaseUrl: Boolean = false,
    val aiCustomModel: Boolean = false,
    /** 表现力首页模块顺序（始终包含全部模块，含已关闭项；默认与历史固定顺序一致，新模块补在末尾）。 */
    val homeModules: List<HomeModule> = HomeModule.entries.toList(),
    /** 表现力首页已关闭的模块（含默认关闭的新模块）。 */
    val homeHidden: Set<HomeModule> = HomeLayoutRules.DEFAULT_HIDDEN,
    /** 表现力首页模块样式变体（只存非默认样式）。 */
    val homeStyles: Map<HomeModule, String> = emptyMap(),
    /** 表现力底栏页签顺序（始终包含全部页签，含已隐藏项）。 */
    val dockOrder: List<DockItem> = DockLayoutRules.DEFAULT_ORDER,
    /** 表现力底栏已隐藏的页签（播客固定显示，不进入隐藏集合）。 */
    val dockHidden: Set<DockItem> = DockLayoutRules.DEFAULT_HIDDEN,
    /** 表现力底栏独立搜索圆钮是否显示。 */
    val dockSearchVisible: Boolean = DockLayoutRules.DEFAULT_SEARCH_VISIBLE,
    /** 年度榜单对象筛选（show = 节目 / episode = 单集 / channel = 频道）。 */
    val yeSubject: String = "show",
    /** 已点播放 / 起播，但播放器尚未真正进入播放态（连接 / 缓冲中）：按钮先切到暂停并显示等待环。 */
    val playStarting: Boolean = false,
    /** 从文字稿生词下划线点入复习浮层时要置顶的词（null = 从首页/生词面板正常进入）。 */
    val vocabReviewWord: String? = null,
    /** 随机播放（主题 player_style.controls 的 shuffle 按钮控制）。 */
    val shuffle: Boolean = false,
    // ---- 设置 · 我的主题（Android 主题库；解析与渲染由 ExpressiveThemePalettes / 主题平台消费）----
    val customThemes: List<ExCustomTheme> = emptyList(),
    val activeCustomThemeId: String? = null,
    /** 当前激活主题的 theme.json 原文；无激活主题为 null。 */
    val activeCustomThemeJson: String? = null,
    /** 当前激活主题的 assets 目录绝对路径（主题包自带背景图/字体从这里读）。 */
    val activeCustomThemeAssetsDir: String? = null,
    val customThemeError: String? = null,
    /** 息屏歌词开关（仅小米 HyperOS 生效）；主构造函数已接近 JVM 255 槽上限，放扩展分组。 */
    val moduleAodLyrics: Boolean = true,
    /** 歌词样式：默认跟随播放页样式；也可单独选五个内置歌词预设之一（放扩展分组，避免主构造函数超 255 槽）。 */
    val lyricStyle: ExLyricStyle = ExLyricStyle.Auto,
    /** 电台当前国家代码筛选（空串 = 全部）。 */
    val radioCountryCode: String = "",
    /** 电台当前语言筛选（空串 = 全部）。 */
    val radioLanguage: String = "",
    /** 国家代码筛选选项（完整目录分布，按台数降序；仅在电台页填充）。 */
    val radioCountryFacets: List<ExFacet> = emptyList(),
    /** 语言筛选选项（完整目录分布，按台数降序；仅在电台页填充）。 */
    val radioLanguageFacets: List<ExFacet> = emptyList(),
    /** 应用更新（关于页）：检查/下载/安装状态，由宿主适配器从 AppViewModel 映射。 */
)

/** 设置页「我的主题」一行：主题库里的已安装主题。 */
@Immutable
data class ExCustomTheme(
    val id: String,
    val name: String,
    val author: String = "",
    val hasAssets: Boolean = false,
    val readonly: Boolean = false,
)

val ExUiState.lyricStyle: ExLyricStyle get() = extras.lyricStyle
val ExUiState.radioCountryCode: String get() = extras.radioCountryCode
val ExUiState.radioLanguage: String get() = extras.radioLanguage
val ExUiState.radioCountryFacets: List<ExFacet> get() = extras.radioCountryFacets
val ExUiState.radioLanguageFacets: List<ExFacet> get() = extras.radioLanguageFacets
val ExUiState.appUpdate: ExUpdateUi get() = extras.appUpdate
val ExUiState.audioQuery: String get() = extras.audioQuery
val ExUiState.audioPluginFilter: String get() = extras.audioPluginFilter
val ExUiState.audioMediaFilter: String get() = extras.audioMediaFilter
val ExUiState.audioPlugins: List<ExAudioPlugin> get() = extras.audioPlugins
val ExUiState.audioLoading: Boolean get() = extras.audioLoading
val ExUiState.audioSearched: Boolean get() = extras.audioSearched
val ExUiState.audioError: String? get() = extras.audioError
val ExUiState.audioWorks: List<ExAudioWork> get() = extras.audioWorks
val ExUiState.audioDetail: ExAudioWork? get() = extras.audioDetail
val ExUiState.audioDetailTracks: List<ExAudioTrack> get() = extras.audioDetailTracks
val ExUiState.audioDetailLoading: Boolean get() = extras.audioDetailLoading
val ExUiState.audioDetailError: String? get() = extras.audioDetailError
val ExUiState.sleepRemainingMin: Int? get() = extras.sleepRemainingMin
val ExUiState.sleepFade: Boolean get() = extras.sleepFade
val ExUiState.skipSilence: Boolean get() = extras.skipSilence
val ExUiState.loudnessBoost: Boolean get() = extras.loudnessBoost
val ExUiState.speedPerShow: Boolean get() = extras.speedPerShow
val ExUiState.queueUndo: Boolean get() = extras.queueUndo
val ExUiState.inboxUndo: Boolean get() = extras.inboxUndo
val ExUiState.downloadAutoDelete: Boolean get() = extras.downloadAutoDelete
val ExUiState.downloadKeepLatest: Int get() = extras.downloadKeepLatest
val ExUiState.downloadChargingOnly: Boolean get() = extras.downloadChargingOnly
val ExUiState.downloadsGroups: List<ExDownloadGroup> get() = extras.downloadsGroups
val ExUiState.showQuery: String get() = extras.showQuery
val ExUiState.showPinned: Boolean get() = extras.showPinned
val ExUiState.showSpeedOverride: Float? get() = extras.showSpeedOverride
val ExUiState.showAutoDownload: Boolean get() = extras.showAutoDownload
val ExUiState.showNotifyNew: Boolean get() = extras.showNotifyNew
val ExUiState.showQueueFirst: Boolean get() = extras.showQueueFirst
val ExUiState.shuffle: Boolean get() = extras.shuffle
val ExUiState.musicPlayMode: com.myt.cover.feature.media.MediaPlayMode? get() = extras.musicPlayMode
val ExUiState.searchTranscriptHits: List<ExSearchTranscriptHit> get() = extras.searchTranscriptHits
val ExUiState.searchTranscriptLoading: Boolean get() = extras.searchTranscriptLoading
val ExUiState.queueAutoDownload: Boolean get() = extras.queueAutoDownload
val ExUiState.newEpisodeNotify: Boolean get() = extras.newEpisodeNotify
val ExUiState.lineShare: ExLineShare? get() = extras.lineShare
val ExUiState.aiProvider: String get() = extras.aiProvider
val ExUiState.aiProviderLabel: String get() = extras.aiProviderLabel
val ExUiState.aiBaseUrl: String get() = extras.aiBaseUrl
val ExUiState.aiModels: List<String> get() = extras.aiModels
val ExUiState.aiKeyOptional: Boolean get() = extras.aiKeyOptional
val ExUiState.aiEditableBaseUrl: Boolean get() = extras.aiEditableBaseUrl
val ExUiState.aiCustomModel: Boolean get() = extras.aiCustomModel
val ExUiState.homeModules: List<HomeModule> get() = extras.homeModules
val ExUiState.homeHidden: Set<HomeModule> get() = extras.homeHidden
val ExUiState.homeStyles: Map<HomeModule, String> get() = extras.homeStyles
val ExUiState.dockOrder: List<DockItem> get() = extras.dockOrder
val ExUiState.dockHidden: Set<DockItem> get() = extras.dockHidden
val ExUiState.dockSearchVisible: Boolean get() = extras.dockSearchVisible
val ExUiState.yeSubject: String get() = extras.yeSubject
val ExUiState.playStarting: Boolean get() = extras.playStarting
val ExUiState.vocabReviewWord: String? get() = extras.vocabReviewWord
val ExUiState.customThemes: List<ExCustomTheme> get() = extras.customThemes
val ExUiState.activeCustomThemeId: String? get() = extras.activeCustomThemeId
val ExUiState.activeCustomThemeJson: String? get() = extras.activeCustomThemeJson
val ExUiState.activeCustomThemeAssetsDir: String? get() = extras.activeCustomThemeAssetsDir
val ExUiState.customThemeError: String? get() = extras.customThemeError
val ExUiState.moduleAodLyrics: Boolean get() = extras.moduleAodLyrics

data class ExUiState(
    /** 近一轮新增的播放增强 / 下载自动化 / 节目偏好 / 搜索文字稿 / 浮层引用等扩展字段；独立分组避免主构造函数超过 JVM 255 槽上限。 */
    val extras: ExUiExtras = ExUiExtras(),
    val view: ExView = ExView.Home,
    val sheet: ExSheet = ExSheet.None,
    /** 底栏长按上下文菜单（null = 未打开）；点空白 / 关闭 / 返回键 / 选中任一行后收起。 */
    val dockMenu: ExDockMenu? = null,
    val appearance: ExAppearance = ExAppearance.Dark,
    val systemDark: Boolean = true,
    val playerStyle: ExPlayerStyle = ExPlayerStyle.AppleMusic,
    /** 设置页待直达的分区（如全部功能 → 内置插件 / 关于与诊断）；滚动到位后由 ClearSettingsFocus 清空。 */
    val settingsFocus: ExSettingsCard? = null,
    val trLang: ExTrLang = ExTrLang.En,
    val trFocus: Boolean = false,
    /** 文字稿逐词高亮（true = 逐词，false = 逐句整句点亮）；对齐 Windows prefs.word_mode。 */
    val trWordMode: Boolean = true,
    /** 字幕页当前展示电台歌词（复用文字稿版式）；为 true 时 trReturn 回到电台播放页。 */
    val trRadioLyrics: Boolean = false,
    /** 字幕页当前分段（文字稿 / 笔记 / 书签 / 生词 / 章节）；进字幕页与返回都回到文字稿。 */
    val trTab: ExTrTab = ExTrTab.Text,
    /** 生词本（仅字幕页「生词」分段填充）：按加入时间倒序。 */
    val vocab: List<ExVocabItem> = emptyList(),
    /** 当前集章节是否在加载（仅字幕页「章节」分段空态显示「正在加载章节…」）。 */
    val trChaptersLoading: Boolean = false,
    /** 文字稿查词模式（点单词查词）；离开文字稿或换集时关闭。 */
    val trLookup: Boolean = false,
    /** 本集内查找：展开态 / 关键词 / 当前命中下标（0 起）/ 命中列表（由适配器按当前文字稿实算）。 */
    val trSearchOpen: Boolean = false,
    val trSearchQuery: String = "",
    val trSearchActive: Int = 0,
    val trSearchHits: List<SearchHit> = emptyList(),
    val glass: Boolean = true,
    /** 液态玻璃外观滑杆（0–100，5% 步进）：0 清透、50 标准、100 着色；开关关闭时仍保留以便恢复。 */
    val glassStrength: Int = 50,
    val motion: Boolean = true,
    /** 拟物（实体）动效：默认关，由用户显式开启（不强制启用）。 */
    val matter: Boolean = false,
    val dynamicColor: Boolean = true,
    val episodes: List<ExEpisode> = emptyList(),
    /** 首页 / 播客库单集池：只含已订阅节目；null = 调用方未提供（演示与单测回落 [episodes]）。 */
    val libraryEpisodes: List<ExEpisode>? = null,
    val homeFilter: ExHomeFilter = ExHomeFilter.All,
    val heroId: String? = null,
    val nowPlayingId: String? = null,
    /** 首页底栏再点「播客」：回首页并回到顶部（+1 触发列表滚顶）。 */
    val homeScrollTopTick: Int = 0,
    /** 电台底栏再点「电台」：不重载目录，列表回到顶部（+1 触发）。 */
    val radioScrollTopTick: Int = 0,
    /** 搜索底栏再点搜索钮：已在搜索页时只聚焦输入框（+1 触发），不清关键词 / 范围。 */
    val searchFocusTick: Int = 0,
    val queue: List<ExEpisode> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val speed: Float = 1f,
    /** 睡眠定时状态文案；null = 未开启，非空即开启（如「15 分钟」「1 小时」「播完本集」）。 */
    val sleepLabel: String? = null,
    val liked: Boolean = false,
    /** 当前播放集是否已在手动播放队列里（取自主设置 `queueIds`，不靠已展示的队列列表推断）。 */
    val inQueue: Boolean = false,
    val dateLabel: String = "",
    val searchQuery: String = "",
    /** 搜索范围芯片（对齐经典 SearchOverlay 的 scope：全部 / 节目 / 单集 / 电台 / 在线）。 */
    val searchScope: ExSearchScope = ExSearchScope.All,
    /** 最近搜索（最近在前）；与 VM recentSearches 同源。 */
    val searchRecent: List<String> = emptyList(),
    /** 本地搜索命中的单集（仅搜索视图且关键词非空时填充；null = 未提供，界面退回 [searchResults] 旧派生）。 */
    val searchEpisodeHits: List<ExEpisode>? = null,
    /** 本地搜索命中的节目（仅搜索视图且关键词非空时填充）。 */
    val searchShows: List<ExShowCard> = emptyList(),
    /** 本地搜索命中的电台（仅搜索视图且关键词非空时填充）。 */
    val searchStations: List<ExStation> = emptyList(),
    /** 在线目录搜索结果（由 vm.loadRadio("all") + vm.searchOnline 提供）：关键词对齐、命中、加载与错误。 */
    val searchOnline: ExSearchOnlineState = ExSearchOnlineState(),
    /** 音乐搜索（由 music-home 插件跨来源检索）：关键词对齐、命中、加载与错误。 */
    val searchMusic: ExSearchMusicState = ExSearchMusicState(),
    val transcriptLoading: Boolean = false,
    /** 当前单集文字稿加载失败原因；仅加载请求失败时非空，真实无稿为空。 */
    val transcriptError: String? = null,
    /** 收件箱条目（仅收件箱视图填充；每条 = 一个节目的最新一集）。 */
    val inbox: List<ExInboxItem> = emptyList(),
    /** 自动收件箱开关（关闭时 VM 的 inboxItems() 返回空，空态文案要与「空」区分）。 */
    val inboxAuto: Boolean = true,
    /** 收件箱未读数（首页入口角标；与「新单集」标记同源）。 */
    val inboxUnread: Int = 0,
    /** 收听历史（仅历史视图填充）：最近收听倒序。 */
    val history: List<ExHistoryItem> = emptyList(),
    /** 统计模块开关（主设置「统计」模块；关闭时首页不摆入口，OpenStats 也不生效）。 */
    val statsEnabled: Boolean = true,
    /** 收听统计（仅统计视图填充）。 */
    val stats: ExStats? = null,
    /** 选中的最近 7 天柱子下标；-1 = 未选（明细收起）。 */
    val statsDay: Int = -1,
    /** 选中柱子的日期（同 [statsDay] 配对；收起时为空串）。 */
    val statsDate: String = "",
    /** 选中那天的逐集明细（选中态才拉取）。 */
    val statsDayDetail: List<ExStatDayEpisode> = emptyList(),
    /** 电台当前分类 key（见 [ExRadioCat]）。 */
    val radioCategory: String = ExRadioCat.All.key,
    /** 当前分类下的电台列表（「收藏」= 本机收藏）。 */
    val radioStations: List<ExStation> = emptyList(),
    /** 用户自建电台（「我的电台」；不随分类筛选变化，供电台首页独立横架展示）。 */
    val radioCustomStations: List<ExStation> = emptyList(),
    val radioLoading: Boolean = false,
    val radioError: String? = null,
    /** 当前活动直播台；null = 未选台。 */
    val radioOnAir: ExStation? = null,
    /** 在播一行（曲目 / 节目，来源台方元数据）；空串 = 暂无。 */
    val radioNowLine: String = "",
    /** 活动直播台的播放器媒体 id（`radio:<id>`）；实时识别会话的 [ExLiveAsr.episodeId] 等于它即属于这个电台。 */
    val radioLiveId: String? = null,
    /** 电台详情浮层数据（[ExSheet.Station] 打开时由第 12 处派生）。 */
    val radioDetail: ExStationDetail? = null,
    /** 电台详情浮层目标电台 id（[ExSheet.Station] 打开期间有效）。 */
    val radioDetailId: String? = null,
    /** 「添加电台」浮层草稿（名称 / 直播流地址）；提交失败保留草稿便于改。 */
    val stationAddName: String = "",
    val stationAddUrl: String = "",
    /** 电台直播播放页数据（[ExView.Player] 且活动台非空时派生）。 */
    val radioPlayer: ExRadioPlayer? = null,
    /** 电台播放页歌词状态（桥接 / 预览按在播歌曲匹配并维护）。 */
    val radioLyrics: ExRadioLyrics = ExRadioLyrics(),
    /** 进入播放页之前所在的视图（电台播放页收起时回到这里；单集播放页仍按原语义回首页）。 */
    val playerReturn: ExView = ExView.Home,
    /** 「摘录与笔记」当前分段。 */
    val noteTab: ExNoteTab = ExNoteTab.Excerpts,
    /** 摘录本（仅摘录与笔记视图填充）。 */
    val excerpts: List<ExExcerptItem> = emptyList(),
    /** 摘录本容量上限（App 的 Excerpts.EXCERPT_MAX）。 */
    val excerptMax: Int = 500,
    /** 书签（仅摘录与笔记视图填充）。 */
    val bookmarks: List<ExBookmarkItem> = emptyList(),
    /** 笔记（仅摘录与笔记视图填充）。 */
    val notes: List<ExNoteItem> = emptyList(),
    /** 收藏单集（仅收藏视图填充）：按目录顺序，只含主设置 `favorites` 里的集。 */
    val favorites: List<ExEpisode> = emptyList(),
    /** 下载列表（仅下载视图填充）：已下载 + 下载中的集，按 id 排序。 */
    val downloads: List<ExDownloadItem> = emptyList(),
    /** 已下载总占用字节与集数（仅下载视图读取）。 */
    val downloadTotalBytes: Long = 0L,
    val downloadCount: Int = 0,
    /** 下载选项（主设置）：连文字稿一起存 / 只在 Wi-Fi 下下载。 */
    val downloadTranscript: Boolean = false,
    val wifiOnlyDownload: Boolean = false,
    /** 「下载当前单集」是否可点：当前集存在且有音频。 */
    val downloadCurrentEnabled: Boolean = false,
    // ---- 发现（仅 Discover 视图读取；charts 只在榜单浮层打开时填）----
    /** 发现页选中的分类芯片（null = 全部）。 */
    val discoverChip: String? = null,
    val discover: ExDiscover = ExDiscover(),
    /** 发现页「年度榜单」当前随机展示的节目 id；每次进入发现页重新抽取一批。 */
    val discoverRandomShows: List<String> = emptyList(),
    /** 全部节目页（对应封面墙「全部」分段）：整份节目目录，每行带「主播 · 频率 · 分类」与未读数。 */
    val allShows: List<ExShowCard> = emptyList(),
    // ---- 我的播客（对应经典 LibraryScreen：订阅节目 + 库内搜索 + 四枚筛选芯片）----
    /** 我的播客当前筛选芯片。 */
    val libraryChip: ExLibChip = ExLibChip.All,
    /** 我的播客库内搜索词（只匹配节目名 / 主播）。 */
    val libraryQuery: String = "",
    /** 我的播客列表（按 [ExLibChip] 与 [libraryQuery] 过滤 / 排序后的订阅节目行）。 */
    val library: List<ExShowCard> = emptyList(),
    /** 我的播客视图：false = 列表行，true = 双列封面网格（对应经典 vm.libraryView 的 list / grid）。 */
    val libraryGrid: Boolean = false,
    /** 添加订阅浮层里正在输入的 RSS 地址 / 节目链接。 */
    val feedInput: String = "",
    /** 添加订阅浮层里的「推荐订阅」：与经典 AddFeedSheet 同两份（daily / hidden 在目录里的节目）。 */
    val feedRecommended: List<ExShowCard> = emptyList(),
    /** 订阅节目的「更新日历」：已发布单集按天归组 + 各节目推算的下集日期（仅日历页填充）。 */
    val calendar: ExCalendar = ExCalendar(),
    /** 更新日历显示的月份（`year * 12 + month0`）；-1 = 跟随今天所在月。 */
    val calendarMonth: Int = -1,
    /** 更新日历选中的日期（本地零点毫秒）；-1 = 未选日（默认收起），其余为选中的日期。 */
    val calendarDayMs: Long = -1L,
    /** 榜单浮层（发现页内）：对应经典 vm.discoverChartOpen + ChartSheet。 */
    val chartOpen: Boolean = false,
    val chartRegion: String = "",
    val chartTab: String = "",
    val chartLoading: Boolean = false,
    val chartError: String? = null,
    val chartEntries: List<ExChartEntry> = emptyList(),
    /** 当前展开的榜单节目站内预览 id（发现页封面卡直达 / 榜单列表行点击）；null = 未展开。 */
    val chartPreviewId: String? = null,
    /** 榜单节目预览的异步详情（RSS 简介 / 最近单集）；随预览打开加载、关闭清空。 */
    val chartPreviewDetail: ExChartPreviewDetail? = null,

    // ---- 年度榜单档案（发现页入口 → ExView.YearEnd；与 Windows「年度档案」同口径）----
    /** 当前快照（本地缓存 / 内置 / 远程更新后）；null = 正在加载。 */
    val yearEndArchive: YearEndArchive? = null,
    /** 顶部年份条选中「全部」：展示按年份分列的纯文字目录。 */
    val yeAllYears: Boolean = false,
    val yeYear: Int = 0,
    /** 当前聚焦的原榜 id；空串 / 不在当前筛选里时取筛选结果第一份。 */
    val yeListId: String = "",
    val yeSection: Int = 0,
    /** 语言 / 来源类型筛选（空串 = 全部）。 */
    val yeLanguage: String = "",
    val yeSourceType: String = "",
    /** 节目预览浮层（null = 未打开）。 */
    val yearPreview: ExYearPreview? = null,
    /** 已订阅 / 订阅载入中的外部 feed（规范化小写 → 档案卡片直接显示「已订阅」）。 */
    val yeOnFeeds: Set<String> = emptySet(),

    // ---- 节目详情（仅 ShowDetail 视图填充）----
    /** 当前详情节目 id；离开详情后为 null。 */
    val showId: String? = null,
    /** 进入详情前所在视图（返回时回到这里）。 */
    val showReturn: ExView = ExView.Home,
    val showTab: ExShowTab = ExShowTab.New,
    /** 节目详情已展开的集数上限；滚到底由 [ExIntent.LoadMoreShowEpisodes] 按 [EX_SHOW_PAGE_SIZE] 追加。 */
    val showLimit: Int = EX_SHOW_PAGE_SIZE,
    val showDetail: ExShowDetail? = null,

    // ---- 单集详情（仅 EpisodeDetail 视图填充）----
    /** 当前详情单集 id；离开详情后为 null。 */
    val episodeId: String? = null,
    /** 进入单集详情前所在视图（返回时回到这里）。 */
    val episodeReturn: ExView = ExView.Home,
    val episodeDetail: ExEpisodeDetail? = null,
    /** 单集详情正文四面板（广告区间 / 本集问答 / Podcasting 2.0 / 离线语音转写）。 */
    val episodePanels: ExEpisodePanels? = null,
    /** 文字稿视图的返回目标（播放页 / 单集详情 / 摘录与笔记）；默认回播放页。 */
    val trReturn: ExView = ExView.Player,
    /** 「我的」页（仅 Me 视图填充）。 */
    val me: ExMe? = null,

    // ---- 视频播放（仅 Video 视图填充）----
    /** 当前视频单集 id；离开视频页后为 null。 */
    val videoId: String? = null,
    /** 进入视频页前所在视图（返回时回到这里）。 */
    val videoReturn: ExView = ExView.Home,
    val video: ExVideo? = null,
    /** 学习卡片页（仅 Cards 视图填充）。 */
    val cards: ExCards? = null,
    /** 学习卡片页返回去处（从哪儿点进来回哪儿）。 */
    val cardsReturn: ExView = ExView.Home,
    /** 字幕长按浮层目标（关闭后为 null）。 */
    val lineTarget: ExLineTarget? = null,
    /** 查词卡目标（[ExSheet.Word] 打开时非空；关闭后为 null）。 */
    val word: ExWord? = null,
    /** 分享面板目标单集 id（[ExSheet.Share] 打开时非空）；完整卡片数据见 [share]。 */
    val shareId: String? = null,
    /** 分享面板数据（[ExSheet.Share] 打开时由桥接按目标 id 与当前位置派生）。 */
    val share: ExShare? = null,
    /** 阅读 / 字幕设置（与主设置共享，视频页「字幕样式」浮层读写）。 */
    val bilingual: Boolean = true,
    val readerFontSp: Float = 17f,
    val readerLead: Float = 1.5f,
    /** 字幕句/段之间的垂直间距（dp），与字号、行距相互独立。 */
    val readerParaDp: Float = 18f,
    val readerAutoScroll: Boolean = true,
    /** 字幕页精听四步（null = 已收起，不渲染面板；对应经典 `!vm.intensiveCollapsed`）。 */
    val intensive: ExIntensive? = null,
    /** 字幕页复读循环（对应 `vm.repeatLoop`；null = 没有复读在进行）。 */
    val repeat: ExRepeat? = null,
    /** 字幕页「更多」打开本集问答 / 广告区间 / 离线转写子浮层时，复用单集正文面板的数据。 */
    val readerPanels: ExEpisodePanels? = null,
    /** 笔记模块开关（决定长按浮层是否给「记一条笔记」）。 */
    val moduleNotes: Boolean = true,
    /** 学习卡片插件开关（设置页可关；卡片页停用态可一键重新打开）。 */
    val cardsEnabled: Boolean = true,
    /** 实时识别（播放页 / 字幕页共用；模块开关与提前量也在设置页读写）。 */
    val live: ExLiveAsr = ExLiveAsr(),

    // ---- 设置页直接读写的 VM 设置：播放偏好 / 模块开关 / 自动刷新与收件箱 ----
    /** 睡眠定时键（off / 15 / 30 / 60 / end）；[sleepLabel] 为其短标签。 */
    val sleepKey: String = "off",
    val autoNext: Boolean = true,
    val gapless: Boolean = false,
    val skipIntro: Boolean = false,
    val seekBackSec: Int = 15,
    val seekForwardSec: Int = 30,
    /** 文字稿模块总开关（关掉后字幕 / 阅读入口不再出现）。 */
    val moduleTranscript: Boolean = true,
    /** 统计与回顾模块开关。 */
    val moduleStats: Boolean = true,
    /** 发现 / 排行榜模块开关（关掉后底栏「发现」格与相关入口隐藏）。 */
    val moduleDiscover: Boolean = true,
    /** 视频播放模块开关（关掉后视频页入口与单集「视频」动作隐藏）。 */
    val moduleVideo: Boolean = true,
    /** 本地文件模块开关（关掉后本地文件入口隐藏，直达请求被拦截）。 */
    val moduleLocal: Boolean = true,
    /** 新单集自动进收件箱。 */
    val autoInbox: Boolean = true,
    /** 收件箱只推已订阅节目。 */
    val inboxSubsOnly: Boolean = false,
    /** 新单集自动下载。 */
    val autoDownloadLatest: Boolean = false,
    /** 定时刷新订阅的小时数（0 = 手动刷新）。 */
    val refreshHours: Int = 0,
    /** 外部 RSS 源数量（「立即刷新全部订阅」旁显示）。 */
    val externalFeedCount: Int = 0,
    // ---- 设置：在线模型（Gemini，对应经典设置「在线模型 · Gemini」面板）----
    /** API Key 输入草稿（输入时掩码；保存成功才清空）。 */
    val aiKeyInput: String = "",
    val aiConfigured: Boolean = false,
    /** 已保存密钥的掩码（只露末四位）；未配置时为空串。 */
    val aiKeyMask: String = "",
    val aiModel: String = "gemini-2.5-flash",
    val aiKeySaving: Boolean = false,
    val aiTesting: Boolean = false,
    /** 连接测试结果：「连接成功…」或失败原因；未测试 / 换模型后为 null。 */
    val aiTestMessage: String? = null,
    // ---- 设置：缓存（对应经典设置「缓存」面板：磁盘占用 + 清空缓存）----
    val transcriptCacheFiles: Int = 0,
    val transcriptCacheBytes: Long = 0L,
    val coverCacheFiles: Int = 0,
    val coverCacheBytes: Long = 0L,
    // ---- 设置：模块「悬浮字幕」+ 广告区间跳过（对应经典「模块开关」「播放 · 广告区间跳过」）----
    val moduleFloat: Boolean = false,
    val skipAds: Boolean = false,
    /** 跳过级别 key（SkipLevel.key）；默认 ads_promo，与经典 AdSkipController 一致。 */
    val skipLevelKey: String = "ads_promo",
    // ---- 设置：数据导出与清除（对应经典「数据管理 · 导出/导入、清理」）----
    /** 「导出全部数据」右侧读数：有播放进度的集数。 */
    val exportProgressCount: Int = 0,
    /** 「收听记录 CSV」右侧读数：有记录的天数。 */
    val exportListenDays: Int = 0,
    val exportNotesCount: Int = 0,
    val exportBookmarksCount: Int = 0,
    /** 清除确认态：null = 未在选择；"listen" / "all" = 待二次确认的目标。 */
    val wipeConfirm: String? = null,
    // ---- 设置：自动备份与跨设备同步（WebDAV，对应经典「数据管理 · 备份与同步 / WebDAV 配置」）----
    val autoBackup: Boolean = false,
    val backupCount: Int = 0,
    val lastBackupDate: String = "",
    val syncEnabled: Boolean = false,
    val syncBusy: Boolean = false,
    val syncMessage: String? = null,
    val lastSyncAt: Long = 0L,
    val webDavConfigured: Boolean = false,
    val webDavSaving: Boolean = false,
    val webDavHasPassword: Boolean = false,
    val webDavUrl: String = "",
    val webDavUser: String = "",
    val webDavLabel: String = "未配置",
    /** WebDAV 配置区是否展开（点「WebDAV 配置」或未配置时打开同步开关都会展开）。 */
    val webDavExpanded: Boolean = false,
    val webDavUrlInput: String = "",
    val webDavUserInput: String = "",
    val webDavPassInput: String = "",
    // ---- 设置：订阅与 RSS（OPML / 外部源 / 代理与镜像 / 内置节目订阅，对应经典「订阅与 RSS」+「代理与镜像」面板）----
    val subscriptionsCount: Int = 0,
    val externalFeeds: List<ExFeedRow> = emptyList(),
    val settingsFeedInput: String = "",
    val proxyMode: String = "direct",
    val proxyLabel: String = "直连",
    val mirrorBase: String = "",
    val mirrorInput: String = "",
    val builtInShows: List<ExSettingsShow> = emptyList(),
    val builtInShowsExpanded: Boolean = false,
    // ---- 设置：插件（内置音源开关 / 插件仓库 / 已安装插件，对应经典「插件」面板）----
    val installedPlugins: List<ExInstalledPlugin> = emptyList(),
    // ---- 设置：关于（版本 / 项目主页 / 开源许可，对应经典「关于 MyTranscript」+「开源许可」面板）----
    val appVersion: String = "0.1.0",
    val licensesExpanded: Boolean = false,
    // ---- 设置：离线语音转写（本地 Vosk 模型，对应经典「离线语音转写 · Vosk」设置面板）----
    val asrModelReady: Boolean = false,
    val asrModelDownloading: Boolean = false,
    val asrModelStage: String = "正在下载模型",
    val asrModelFraction: Float = 0f,
    val asrModelSizeLabel: String = "",
    val asrModelError: String? = null,
    val asrModelDeleting: Boolean = false,

    /** 文字稿视图一次性的定位秒数（书签「回到原文那一句」）；消费后不再重复滚动。 */
    val trJumpSec: Double? = null,
    /** 本地文件列表（仅本地文件视图填充）：首两字母封面 + 「时长 · 转写状态」。 */
    val localFiles: List<ExLocalFile> = emptyList(),
    /** 本地文件页内浮层。 */
    val localSheet: ExLocalSheet = ExLocalSheet.None,
    /** 从链接导入的输入框内容（桥接层持有，失败重试时保留）。 */
    val localLinkInput: String = "",
    val localLinkImporting: Boolean = false,
    val localLinkError: String? = null,
    /** 批量离线转写：进度、百分比与当前阶段。 */
    val localBatchRunning: Boolean = false,
    val localBatchFraction: Float? = null,
    val localBatchStage: String = "",
    /** 录音：时长、是否边录边转写、实时识别文本、收尾保存中。 */
    val localRecording: Boolean = false,
    val localRecordSaving: Boolean = false,
    val localRecordElapsedMs: Long = 0L,
    val localRecordLiveActive: Boolean = false,
    val localRecordLiveText: String = "",
    /**
     * 收藏台（由适配器从 `vm.radioFavorites` 直接映射，通常十来家）。[radioStations] 在大目录下是懒映射视图，
     * 不能为了找收藏全表扫一遍；null = 未提供，回落为从 [radioStations] 过滤（演示 / 单测 / 手工构造的状态）。
     */
    val radioFavoriteStations: List<ExStation>? = null,
    /** 活动台在当前目录列表里的下标（适配器算好；-1 = 未提供，界面自行 indexOfFirst）。 */
    val radioOnAirIndex: Int = -1,
    /** 电台完整目录因系统内存压力被主动释放（仅电台视图为 true）；宿主据此自动重新 load 一次。 */
    val radioCatalogReleased: Boolean = false,
) {
    val dark: Boolean
        get() = when (appearance) {
            ExAppearance.Dark -> true
            ExAppearance.Light -> false
            ExAppearance.System -> systemDark
        }

    fun episode(id: String?): ExEpisode? = if (id == null) null else episodes.firstOrNull { it.id == id }

    val nowPlaying: ExEpisode? get() = episode(nowPlayingId)

    /** 首页「继续收听」：收听历史里听到一半（> 3 秒且未听完）的在库单集，最近收听在前。 */
    val resumeHistory: List<ExHistoryItem>
        get() = history.filter { it.episode != null && !it.episode.isMusicTrack && !it.finished && it.positionMs > 3_000L }

    /** 已听完的在库单集（首页「再听一遍」），按历史顺序去重。 */
    val replayEpisodes: List<ExEpisode>
        get() = history.asSequence().filter { it.finished }.mapNotNull { it.episode }.filterNot { it.isMusicTrack }.distinctBy { it.id }.toList()

    /** 首页/播客聚合使用的单集池：正式数据仅含已订阅节目；演示/单测未提供时回落全量目录。 */
    val homePool: List<ExEpisode>
        get() = (libraryEpisodes ?: episodes).filterNot { it.isMusicTrack }

    /** 每个节目目录里的第一集（保持目录顺序）。 */
    val latestEpisodes: List<ExEpisode>
        get() = homePool.groupBy { it.show.id }.values.mapNotNull { it.firstOrNull() }

    private val resumeHero: ExEpisode?
        get() = resumeHistory.firstNotNullOfOrNull { it.episode }

    /** Hero 选片优先级：显式指定 → 正在播放 → 有进度的续播 → 最新未读新单集 → 最近更新首集。 */
    val hero: ExEpisode?
        get() = listOfNotNull(episode(heroId), episode(nowPlayingId)).firstOrNull { !it.isMusicTrack }
            ?: resumeHero
            ?: homePool.firstOrNull { it.isNew } ?: latestEpisodes.firstOrNull()

    val heroReason: ExHeroReason
        get() {
            val h = hero ?: return ExHeroReason.Latest
            val fromNow = h.id == nowPlayingId
            val partialNow = h.durationMs > 0L && positionMs < h.durationMs - 15_000L
            return when {
                fromNow && positionMs > 0L && partialNow -> ExHeroReason.Resume
                fromNow && isPlaying -> ExHeroReason.Playing
                h.id == episode(heroId)?.id -> if (h.isNew) ExHeroReason.New else ExHeroReason.Latest
                fromNow -> if (h.isNew) ExHeroReason.New else ExHeroReason.Latest
                resumeHero?.id == h.id -> ExHeroReason.Resume
                h.isNew -> ExHeroReason.New
                else -> ExHeroReason.Latest
            }
        }

    /** 某集已听毫秒：当前播放集取实时进度，其余取收听日志里的半途进度（没有则 0）。 */
    fun progressMsOf(episode: ExEpisode): Long {
        val ms = if (episode.id == nowPlayingId) {
            positionMs
        } else {
            resumeHistory.firstOrNull { it.id == episode.id }?.positionMs ?: 0L
        }
        return ms.coerceIn(0L, episode.durationMs.coerceAtLeast(0L))
    }

    /** 某集收听进度（0–1）；当前播放集已听完（进入片尾 15 秒）时不再显示进度条。 */
    fun progressOf(episode: ExEpisode): Float {
        if (episode.durationMs <= 0L) return 0f
        if (episode.id == nowPlayingId && positionMs >= episode.durationMs - 15_000L) return 0f
        return (progressMsOf(episode).toFloat() / episode.durationMs).coerceIn(0f, 1f)
    }

    val durationMs: Long get() = nowPlaying?.durationMs ?: 0L

    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0L)

    val progress: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

    fun count(filter: ExHomeFilter): Int = homePool.count { filter.matches(it) }

    val homeEpisodes: List<ExEpisode> get() = homePool.filter { homeFilter.matches(it) }

    /** 电台首页 Hero：正在播的台；没有活动台时回落到收藏 / 自建 / 目录首台（文案改「继续收听」）。 */
    val radioHero: ExStation?
        get() = radioOnAir ?: radioFavoriteShelf.firstOrNull()
            ?: radioCustomStations.firstOrNull() ?: radioStations.firstOrNull()

    /** Hero 是否处于「继续收听」回落态（当前没有活动台）。 */
    val radioHeroResume: Boolean get() = radioOnAir == null && radioHero != null

    /** 电台「继续收听」横架：收藏 → 自建 → 当前目录，去重且排除 Hero 已在推的那台，最多 5 家。 */
    val radioResumeStations: List<ExStation>
        get() {
            val heroId = radioHero?.id
            // 序列化拼接：目录可能是 3.8 万台的懒映射视图，凑满 5 家就停，绝不整表复制 / 过滤。
            return (runtimeFavorites().asSequence() + radioCustomStations.asSequence() + radioStations.asSequence())
                .distinctBy { it.id }
                .filter { it.id != heroId }
                .take(5)
                .toList()
        }

    /** 电台「我的收藏」横架（最多 5 家）。 */
    val radioFavoriteShelf: List<ExStation> get() = runtimeFavorites().take(5)

    /** 收藏来源：优先用适配器给的本机收藏表，未提供时才从当前目录过滤（兼容演示与单测）。 */
    private fun runtimeFavorites(): List<ExStation> =
        radioFavoriteStations ?: radioStations.filter { it.isFavorite }

    val searchResults: List<ExEpisode>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return episodes
            return episodes.filter {
                it.episode.title.contains(q, ignoreCase = true) ||
                    it.show.name.contains(q, ignoreCase = true)
            }
        }

    /** 「试试搜索」推荐词：过滤掉已在最近搜索里的词（同经典 SearchOverlay 的 tries 去重）。 */
    val searchTries: List<String>
        get() = ExpressiveMapping.SEARCH_TRIES.filterNot { it in searchRecent }

    /** 本次关键词是否已对齐在线检索（同经典 onlineMatch：大小写不敏感）。 */
    val searchOnlineMatched: Boolean
        get() {
            val q = searchQuery.trim()
            return q.isNotEmpty() && searchOnline.query.equals(q, ignoreCase = true)
        }

    /** 在线结果等待态：关键词非空且尚未对齐，或已对齐但仍在加载。 */
    val searchOnlineWaiting: Boolean
        get() {
            val q = searchQuery.trim()
            return q.isNotEmpty() && (!searchOnlineMatched || searchOnline.loading)
        }

    /** 音乐关键词是否已对齐检索（大小写不敏感）。 */
    val searchMusicMatched: Boolean
        get() {
            val q = searchQuery.trim()
            return q.isNotEmpty() && searchMusic.query.equals(q, ignoreCase = true)
        }

    /** 音乐结果等待态：关键词非空且尚未对齐，或已对齐但仍在加载。 */
    val searchMusicWaiting: Boolean
        get() {
            val q = searchQuery.trim()
            return q.isNotEmpty() && (!searchMusicMatched || searchMusic.loading)
        }

    val transcript: List<ExTranscriptLine> get() {
        val np = nowPlaying
        // 实时识别直接接入原有文字稿数据：识别行按播放头同步后映射成同一套 ExTranscriptLine，
        // 字幕页 / 专注模式 / 播放页字幕条都复用原有排版与高亮，不再另起实时识别界面。
        if (np != null && live.here(np.id)) {
            val ll = live.lines
            return ll.mapIndexed { i, l ->
                ExTranscriptLine(
                    startSec = l.atSec,
                    endSec = ll.getOrNull(i + 1)?.atSec ?: (l.atSec + LiveAsrRules.CHUNK_SEC),
                    en = l.text,
                )
            }
        }
        return np?.transcript.orEmpty()
    }

    /** 查找生效态：查找栏展开、关键词非空、且确实算出了命中列表（关键词清空时视为未生效）。 */
    val trSearchLive: Boolean get() = trSearchOpen && trSearchQuery.isNotBlank()
    /** 当前命中（超出范围回落第一条；无命中为 null）。 */
    val trSearchCurrentHit: SearchHit?
        get() = trSearchHits.getOrNull(trSearchActive.coerceIn(0, (trSearchHits.size - 1).coerceAtLeast(0)))
    val trSearchRangesEn: Map<Int, List<IntRange>>
        get() = if (trSearchLive) TranscriptSearch.rangesByField(trSearchHits, SearchField.EN) else emptyMap()
    val trSearchRangesZh: Map<Int, List<IntRange>>
        get() = if (trSearchLive) TranscriptSearch.rangesByField(trSearchHits, SearchField.ZH) else emptyMap()

    /** 当前句下标：取最后一条 `startMs <= positionMs` 的行；早于首句时为 0。 */
    val currentLine: Int
        get() {
            val lines = transcript
            if (lines.isEmpty()) return 0
            val pos = positionMs
            var idx = 0
            for (i in lines.indices) {
                if (lines[i].startMs <= pos) idx = i else break
            }
            return idx
        }

    /**
     * 字幕页当前高亮句（对齐 Windows `locateCue`）：取最后一条已开始的句子，读完（最后词终点否则下一句起点 + 0.35s）后返回 -1，
     * 避免播到稿尾或句间长静音时最后一句/下一句前空档仍一直亮着、逐词高亮停在最后一个词。
     */
    val transcriptActiveLine: Int
        get() {
            val np = nowPlaying
            // 实时识别的可见行已经按播放头同步过：当前句恒为最后一行（句间静音也保持高亮，不跳回）。
            if (np != null && live.here(np.id)) return live.lines.lastIndex
            return activeTranscriptLineIndex(transcript, positionMs / 1000.0)
        }

    val chapters: List<Chapter> get() = nowPlaying?.chapters.orEmpty()
}

/** 设置 · 订阅与 RSS：外部 RSS 源行（名称优先用解析到的节目名，未解析时显示主机名）。 */
data class ExFeedRow(
    val url: String,
    val name: String,
    val status: String = "",
    val error: String? = null,
)

/** 设置 · 订阅与 RSS：内置节目订阅行（名字 + 已订阅 / 未订阅）。 */
data class ExSettingsShow(
    val id: String,
    val name: String,
    val subscribed: Boolean,
)

/** 设置 · 插件：已安装的外部插件（名称 / 版本 / 开关态 / 宿主能力摘要）。 */
data class ExInstalledPlugin(
    val id: String,
    val name: String,
    val version: String,
    val enabled: Boolean,
    val capabilities: String = "",
)

private fun ExHomeFilter.matches(e: ExEpisode): Boolean = when (this) {
    ExHomeFilter.All -> true
    ExHomeFilter.New -> e.isNew
    ExHomeFilter.Favorites -> e.isFavorite
    ExHomeFilter.Downloaded -> e.isDownloaded
}

/** 主题内全部意图：UI 只发意图，不改状态（迁移时在适配器里一个 `when` 映射到 ViewModel）。 */
sealed interface ExIntent {
    data object TogglePlay : ExIntent
    data object ToggleShuffle : ExIntent
    data class Seek(val positionMs: Long) : ExIntent
    data class SkipBy(val seconds: Int) : ExIntent
    data object PrevEpisode : ExIntent
    data object NextEpisode : ExIntent
    /** 播放页音乐单集：顺序循环 → 随机播放 → 单曲循环。 */
    data object CycleMusicMode : ExIntent
    /** 音乐首页：打开账号管理浮层。 */
    data object OpenMusicAccount : ExIntent
    data class PlayEpisode(val id: String, val openPlayer: Boolean = true) : ExIntent
    data object ToggleLiked : ExIntent
    data object CycleSpeed : ExIntent
    data object ToggleSleepTimer : ExIntent
    data object ToggleDownload : ExIntent
    /** 当前播放集加入 / 移出播放队列。 */
    data object ToggleQueue : ExIntent
    data class RemoveFromQueue(val id: String) : ExIntent
    /** 队列内重排：把 [from] 位置的一集移到 [to]（与经典 QueueScreen / AppViewModel.moveQueue 同口径）。 */
    data class MoveQueue(val from: Int, val to: Int) : ExIntent
    data object ClearQueue : ExIntent
    data class SetFilter(val filter: ExHomeFilter) : ExIntent
    data class SetSearchQuery(val query: String) : ExIntent
    data object OpenSearch : ExIntent
    /** 切换搜索范围芯片。 */
    data class SearchScope(val scope: ExSearchScope) : ExIntent
    /** 提交搜索（点「搜索」/ 键盘搜索键 / 点最近搜索词）：记录最近搜索并立即发起本地 + 在线检索。 */
    data class SubmitSearch(val query: String) : ExIntent
    /** 删除一条最近搜索记录。 */
    data class DeleteRecentSearch(val term: String) : ExIntent
    /** 输入停顿后的在线目录检索（420ms 防抖由界面层负责；桥接调 vm.loadRadio("all") + vm.searchOnline）。 */
    data class SearchOnline(val query: String) : ExIntent
    /** 输入停顿后的音乐检索（420ms 防抖由界面层负责；桥接调 music-home 插件的跨来源搜索）。 */
    data class SearchMusic(val query: String) : ExIntent
    /** 点音乐搜索结果：起播该曲目（队列 = 本次音乐搜索结果）。 */
    data class PlayMusicSearchHit(val key: String) : ExIntent
    /** 打开歌手搜索结果：加载歌手热门歌曲。 */
    data class OpenMusicArtist(
        val provider: String,
        val id: String,
        val name: String,
        val coverUrl: String = "",
        val subtitle: String = "",
    ) : ExIntent
    /** 打开专辑搜索结果：加载专辑曲目。 */
    data class OpenMusicAlbum(
        val provider: String,
        val id: String,
        val name: String,
        val coverUrl: String = "",
        val subtitle: String = "",
    ) : ExIntent
    /** 关闭歌手 / 专辑详情页，返回搜索结果。 */
    data object CloseMusicDetail : ExIntent
    /** 起播详情页内的一首曲目（播放队列为整张详情曲目列表）。 */
    data class PlayMusicDetailTrack(val key: String) : ExIntent
    /** 点在线目录命中：订阅该播客（已订阅 / 订阅中由桥接忽略）。 */
    data class SubscribeOnline(val feedUrl: String) : ExIntent
    /** 底栏「播客」：从任意页回首页；已在首页则重置筛选并回到顶部。 */
    data object OpenHome : ExIntent
    data object OpenRadio : ExIntent
    data object OpenInbox : ExIntent
    data object OpenHistory : ExIntent
    data object OpenStats : ExIntent
    data object OpenNotes : ExIntent
    data object OpenFavorites : ExIntent
    /** 取消收藏某集（与经典收藏页尾部 ✕ 同口径：调既有 toggleFavorite）。 */
    data class Unfavorite(val id: String) : ExIntent
    data object OpenDownloads : ExIntent
    /** 下载当前单集（桥接取 vm.currentEpisode() 后调 startDownload；没有可下集时给提示）。 */
    data object DownloadCurrent : ExIntent
    data class SetDownloadTranscript(val on: Boolean) : ExIntent
    data class SetWifiOnlyDownload(val on: Boolean) : ExIntent
    /** 点下载行：已完成则起播进播放页，下载中给提示（由桥接按实时状态判断）。 */
    data class OpenDownload(val id: String) : ExIntent
    /** 尾部 ✕：下载中取消，已下载删除（由桥接按实时状态分派）。 */
    data class RemoveDownload(val id: String) : ExIntent
    data object ClearDownloads : ExIntent
    // ---- 发现 ----
    data object OpenDiscover : ExIntent
    /** 打开全部节目页（发现页本站目录的「全部」、全部功能的「全部节目」）。 */
    data object OpenAllShows : ExIntent
    /** 打开我的播客（订阅节目）页：从全部 / 重置为「全部」芯片与空搜索词进入。 */
    data object OpenLibrary : ExIntent
    /** 更新日历：打开已订阅节目的更新日历。 */
    data object OpenCalendar : ExIntent
    /** 更新日历：切到指定月份（`year * 12 + month0`）。 */
    data class SetCalendarMonth(val month: Int) : ExIntent
    /** 更新日历：选中并展开某一天（本地零点毫秒）；-1 = 收起当前展开的面板。 */
    data class SelectCalendarDay(val dayMs: Long) : ExIntent
    /** 更新日历：回到今天所在月并选中今天。 */
    data object CalendarToday : ExIntent
    /** 更新日历：打开「显示节目」浮层，自定义哪些订阅节目显示在日历里。 */
    data object OpenCalendarFilter : ExIntent
    /** 更新日历：切换某个节目是否显示。 */
    data class ToggleCalendarShow(val id: String) : ExIntent
    /** 更新日历：全选（true）/ 全不选（false）已订阅节目。 */
    data class SetAllCalendarShows(val shown: Boolean) : ExIntent
    data class SetLibraryChip(val chip: ExLibChip) : ExIntent
    data class SetLibraryQuery(val query: String) : ExIntent
    /** 我的播客 列表 ↔ 网格。 */
    data object ToggleLibraryView : ExIntent
    /** 添加订阅浮层（RSS 地址 / 节目链接）。 */
    data object OpenAddFeed : ExIntent
    data class SetFeedInput(val query: String) : ExIntent
    /** 订阅输入框里的地址：成功收起浮层，失败保留输入（错误由 VM toast 提示）。 */
    data class AddFeed(val url: String) : ExIntent
    /** 从 OPML 导入订阅：系统文件选择框由宿主拉起，选好交 VM.importOpmlFromUri。 */
    data object ImportOpml : ExIntent
    /** 点分类芯片：同名再点取消（传 null 直接取消）。 */
    data class SetDiscoverChip(val chip: String?) : ExIntent
    data object OpenChart : ExIntent
    /** 从发现页「排行榜」真封面卡直接展开该条目的站内预览（不先叠排行榜列表）。 */
    data class OpenChartEntry(val appleId: String) : ExIntent
    /** 排行榜列表内点某行：在榜单浮层之上展开该条目的站内预览。 */
    data class OpenChartPreview(val appleId: String) : ExIntent
    /** 收起榜单节目预览：从发现页封面进入时回到发现页，从榜单列表进入时回到榜单列表。 */
    data object CloseChartPreview : ExIntent
    data object CloseChart : ExIntent
    data class SelectChartRegion(val region: String) : ExIntent
    data class SelectChartTab(val tab: String) : ExIntent
    /** 刷新榜单（经典 loadChart(force = true)；首次打开榜单浮层时也会自动加载）。 */
    data object RefreshChart : ExIntent
    /** 订阅榜单条目（经典 subscribeChartEntry：查询 RSS 后并入目录）。 */
    data class SubscribeChart(val appleId: String) : ExIntent
    /** 用外部浏览器打开榜单条目的 Apple 链接。 */
    data class OpenChartLink(val appleId: String) : ExIntent
    // ---- 年度榜单档案（发现页 → ExView.YearEnd） ----
    data object OpenYearEnd : ExIntent
    /** 年份条「全部」：按年份分列的纯文字目录。 */
    data object SelectYearEndAll : ExIntent
    data class SelectYearEndYear(val year: Int) : ExIntent
    data class SelectYearEndList(val id: String) : ExIntent
    data class SelectYearEndSection(val index: Int) : ExIntent
    /** 语言筛选（空串 = 全部）。 */
    data class SetYearEndLanguage(val language: String) : ExIntent
    /** 来源类型筛选（空串 = 全部，或 editorial / industry_award / ...）。 */
    data class SetYearEndSource(val sourceType: String) : ExIntent
    /** 对象筛选（show = 节目 / episode = 单集 / channel = 频道）。 */
    data class SetYearEndSubject(val subject: String) : ExIntent
    /** 点榜单卡片：打开节目详情预览（档案资料 + 上榜记录 + RSS 最近单集）。 */
    data class OpenYearEndShow(val showId: String) : ExIntent
    data object CloseYearEndShow : ExIntent
    /** 预览浮层里订阅节目（feedUrl 直入外部 RSS 流水线）。 */
    data class SubscribeYearEndShow(val feedUrl: String, val name: String) : ExIntent
    /** 用外部浏览器打开原榜链接。 */
    data class OpenYearEndLink(val url: String) : ExIntent
    // ---- 节目详情 ----
    data class OpenShow(val id: String) : ExIntent
    data class SetShowTab(val tab: ExShowTab) : ExIntent
    /** 节目详情滚到底：追加下一页已拉取到的集数。 */
    data object LoadMoreShowEpisodes : ExIntent
    /** 完整集数拉取失败后点按重试。 */
    data object ReloadShowFeed : ExIntent
    /** 订阅 / 取消订阅节目（调既有 toggleSubscription）。 */
    data class ToggleSubscribe(val id: String) : ExIntent
    /** 起播该节目最新一集（调既有 playShowLatest）。 */
    data class PlayShowLatest(val id: String) : ExIntent
    /** 分享节目文案（宿主拉起系统分享）。 */
    data class ShareShow(val id: String) : ExIntent
    // ---- 单集详情 ----
    /** 进单集详情（由播放页顶栏「单集详情」进入；返回回原视图）。 */
    data class OpenEpisodeDetail(val id: String) : ExIntent
    /** 收藏 / 取消收藏该集（调既有 toggleFavorite）。 */
    data class ToggleEpisodeFavorite(val id: String) : ExIntent
    /** 加入播放队列（调既有 addToQueue）。 */
    data class AddEpisodeToQueue(val id: String) : ExIntent
    /** 下载该集（无音频 / 已下载 / 下载中各自只给提示，否则 startDownload）。 */
    data class DownloadEpisode(val id: String) : ExIntent
    /** 打开单集分享面板（对应经典 openEpisodeShare → EpisodeShareSheet：复制链接 / 复制当前时间戳链接 / 系统分享 / 生成分享卡）。 */
    data class ShareEpisode(val id: String) : ExIntent
    /** 分享面板：复制单集链接（剪贴板由界面写入；桥接提示「链接已复制」并收起面板）。 */
    data object ShareCopyLink : ExIntent
    /** 分享面板：复制当前位置的带时间戳链接（剪贴板由界面写入；桥接提示并收起面板）。 */
    data object ShareCopyAt : ExIntent
    /** 分享面板：系统分享（宿主拉起系统分享面板，文案「标题 — 节目名」）。 */
    data object ShareSystem : ExIntent
    /** 分享面板：生成 1080 分享卡（宿主加载封面、渲染并拉起系统分享；失败提示且面板保留）。 */
    data object ShareCard : ExIntent
    /** 重抓章节（RSS / 播客章节）。 */
    data class RefreshEpisodeChapters(val id: String) : ExIntent
    /** AI 生成章节。 */
    data class GenerateEpisodeChapters(val id: String) : ExIntent
    /** 点章节行：当前集 seek 到章节起点，否则起播并定位，再进播放页。 */
    data class PlayChapter(val id: String, val startSec: Int) : ExIntent
    /** 主胶囊（播放 / 继续播放 / 暂停）：与经典 EpisodePlayPill 同口径走 onEpisodePlayClicked。 */
    data class PlayEpisodeAction(val id: String) : ExIntent
    /** 读文字稿 / 读全文 / 读某一行（可选定位秒数）；模块关闭时 VM 自己提示且不切页。 */
    data class ReadEpisode(val id: String, val startSec: Double? = null) : ExIntent
    // ---- 单集正文面板 ----
    /** 广告区间：自动跳过开关 / 跳过级别轮换 / AI 语义扫描 / 跳过这段 / 听开头 / 忽略区间 / 手动标记起止。 */
    data object ToggleAdAutoSkip : ExIntent
    data object CycleAdSkipLevel : ExIntent
    data class AdScanWithAi(val id: String) : ExIntent
    data class AdSkipRange(val id: String, val index: Int) : ExIntent
    data class AdJumpRange(val id: String, val index: Int) : ExIntent
    data class AdRemoveRange(val id: String, val index: Int) : ExIntent
    data object AdMarkBegin : ExIntent
    data object AdMarkFinish : ExIntent
    data object AdMarkCancel : ExIntent
    /** 本集问答：改输入词 / 立即检索 / AI 回答 / 跳到命中或引用时间点。 */
    data class AskQueryChange(val id: String, val query: String) : ExIntent
    data class AskSearchNow(val id: String) : ExIntent
    data class AskAiNow(val id: String) : ExIntent
    data class AskJump(val id: String, val atSec: Double) : ExIntent
    /** Podcasting 2.0「复制直链」：剪贴板由界面写入，[ok] 表示写入成功。 */
    data class CopyAlternateLink(val uri: String, val ok: Boolean) : ExIntent
    /** 离线语音转写：下载 / 暂停下载模型 / 转写本集 / 取消转写。 */
    data object DownloadAsrModel : ExIntent
    data object CancelAsrModelDownload : ExIntent
    data class TranscribeOffline(val id: String) : ExIntent
    data class CancelTranscribe(val id: String) : ExIntent
    // ---- 我的 ----
    data object OpenMe : ExIntent
    /** 打开「摘录与笔记」并直接落在指定分段（摘录 / 书签 / 笔记）。 */
    data class OpenNotesAt(val tab: ExNoteTab) : ExIntent
    // ---- 视频播放 ----
    /** 打开视频页；[id] 为 null 时取当前在播单集（没有则提示）。 */
    data class OpenVideo(val id: String? = null) : ExIntent
    // ---- 学习卡片 ----
    /** 进学习卡片页（取当前在播单集）。 */
    data object OpenCards : ExIntent
    /** 文字稿加载失败后重试（force 重拉当前集）。 */
    data class ReloadCardsTranscript(val id: String) : ExIntent
    /** 卡片页里一键重新启用学习卡片插件。 */
    data object EnablePluginCards : ExIntent
    /** 设置页「学习卡片」开关：开启 / 关闭插件。 */
    data class SetPluginCards(val enabled: Boolean) : ExIntent
    /** 播放器顶栏 / 更多入口：开始或停止实时识别（对当前在播单集）。 */
    data object LiveToggle : ExIntent
    /** 实时识别条「停止 / 关闭」。 */
    data object LiveStop : ExIntent
    /** 实时识别条「复制」全部带时间戳行。 */
    data object LiveCopy : ExIntent
    /** 设置页「实时识别」模块开关（关掉时同时静默停止进行中的会话）。 */
    data class SetModuleLiveAsr(val on: Boolean) : ExIntent
    /** 设置页「实时字幕提前量」：0 跟随播放 / 15 / 30 / 60 / 120 / 300 秒。 */
    data class SetAdvanceSecs(val secs: Int) : ExIntent
    // ---- 设置：播放偏好（对应经典设置「播放」面板）----
    data class SetAutoNext(val on: Boolean) : ExIntent
    data class SetGapless(val on: Boolean) : ExIntent
    data class SetSkipIntro(val on: Boolean) : ExIntent
    data class SetSpeed(val value: Float) : ExIntent
    data class SetSleepKey(val key: String) : ExIntent
    data class SetSeekBack(val seconds: Int) : ExIntent
    data class SetSeekForward(val seconds: Int) : ExIntent
    // ---- 设置：模块开关（实时识别与学习卡片另有各自意图）----
    data class SetModuleTranscript(val on: Boolean) : ExIntent
    data class SetModuleNotes(val on: Boolean) : ExIntent
    data class SetModuleStats(val on: Boolean) : ExIntent
    data class SetModuleDiscover(val on: Boolean) : ExIntent
    data class SetModuleVideo(val on: Boolean) : ExIntent
    data class SetModuleLocal(val on: Boolean) : ExIntent
    // ---- 表现力首页模块化：顺序与开关（设置页「首页模块」浮层）----
    /** 打开「首页模块」浮层。 */
    data object OpenHomeModules : ExIntent
    /** 开启 / 关闭首页单个模块。 */
    data class ToggleHomeModule(val module: HomeModule) : ExIntent
    /** 首页模块上移（delta < 0）/ 下移（delta > 0）。 */
    data class MoveHomeModule(val module: HomeModule, val delta: Int) : ExIntent
    /** 首页模块切换视觉样式变体（传默认样式 key 即恢复默认）。 */
    data class SetHomeModuleStyle(val module: HomeModule, val style: String) : ExIntent
    /** 恢复默认顺序、默认开关与默认样式（默认关闭的新模块保持关闭）。 */
    data object ResetHomeModules : ExIntent
    // ---- 表现力底栏自定义：顺序、显隐与独立搜索圆钮（设置页「底栏」浮层）----
    /** 打开「底栏」配置浮层。 */
    data object OpenDockSettings : ExIntent
    /** 显示 / 隐藏底栏单个页签（播客固定显示；不可用页签忽略）。 */
    data class ToggleDockItem(val item: DockItem) : ExIntent
    /** 底栏页签上移（delta < 0）/ 下移（delta > 0）。 */
    data class MoveDockItem(val item: DockItem, val delta: Int) : ExIntent
    /** 显示 / 隐藏底栏独立搜索圆钮。 */
    data class SetDockSearchVisible(val on: Boolean) : ExIntent
    /** 恢复默认底栏顺序、全部页签显示与搜索圆钮显示。 */
    data object ResetDock : ExIntent
    /** 打开首页「复习生词」浮层。 */
    data object OpenVocabReview : ExIntent
    /** 点文字稿里带下划线的生词：打开复习浮层并优先显示该词。 */
    data class ReviewVocabWord(val word: String) : ExIntent
    // ---- 设置：自动刷新 / 收件箱 / 自动下载 ----
    data class SetRefreshHours(val hours: Int) : ExIntent
    data object RefreshFeedsNow : ExIntent
    data class SetAutoInbox(val on: Boolean) : ExIntent
    data class SetInboxSubsOnly(val on: Boolean) : ExIntent
    data class SetAutoDownloadLatest(val on: Boolean) : ExIntent
    // ---- 设置：在线模型（Gemini）----
    data class SetAiKeyInput(val text: String) : ExIntent
    data object SaveAiKey : ExIntent
    data object ClearAiKey : ExIntent
    data class SetAiModel(val model: String) : ExIntent
    data class SetAiModelInput(val model: String) : ExIntent
    data class SetAiProvider(val provider: String) : ExIntent
    data class SetAiBaseUrl(val url: String) : ExIntent
    data object TestAiConnection : ExIntent
    // ---- 设置：缓存 ----
    data object ClearAllCaches : ExIntent
    // ---- 设置：悬浮字幕 / 广告区间跳过 ----
    data class SetModuleFloat(val on: Boolean) : ExIntent
    data class SetModuleAodLyrics(val on: Boolean) : ExIntent
    data class SetSkipAds(val on: Boolean) : ExIntent
    data class SetSkipLevel(val level: SkipLevel) : ExIntent
    // ---- 设置：数据导出 / 导入 / 清除（二次确认）----
    data object ExportAllData : ExIntent
    data object ExportListenCsv : ExIntent
    data object ExportNotesMd : ExIntent
    data object ImportData : ExIntent
    data class RequestWipe(val kind: String) : ExIntent
    data object CancelWipe : ExIntent
    data object ConfirmWipe : ExIntent
    // ---- 设置：自动备份 / 跨设备同步（WebDAV）----
    data class SetAutoBackup(val on: Boolean) : ExIntent
    data class SetSyncEnabled(val on: Boolean) : ExIntent
    data object ToggleWebDavConfig : ExIntent
    data class SetWebDavUrl(val text: String) : ExIntent
    data class SetWebDavUser(val text: String) : ExIntent
    data class SetWebDavPass(val text: String) : ExIntent
    data object SaveWebDavConfig : ExIntent
    data object SyncNow : ExIntent
    // ---- 设置：订阅与 RSS（OPML / 外部源 / 代理与镜像 / 内置节目订阅）----
    data object ExportOpml : ExIntent
    data class SetSettingsFeedInput(val text: String) : ExIntent
    data object AddSettingsFeed : ExIntent
    data class RefreshFeed(val url: String) : ExIntent
    data class RemoveFeed(val url: String) : ExIntent
    data class SetNetMode(val key: String) : ExIntent
    data class SetMirrorInput(val text: String) : ExIntent
    data object SaveMirrorBase : ExIntent
    data object ToggleBuiltInShows : ExIntent
    // ---- 设置：插件（内置插件入口 / 插件仓库 / 已安装插件）----
    data object OpenBuiltInReader : ExIntent
    data object OpenPluginCards : ExIntent
    data class ToggleInstalledPlugin(val id: String) : ExIntent
    data class RemoveInstalledPlugin(val id: String) : ExIntent
    /** 插件启停/安装后刷新共享插件平台音源缓存。 */
    data object RefreshAudioSources : ExIntent
    // ---- 插件化音源（搜索 / 详情 / 播放）----
    data object OpenAudioSources : ExIntent
    data object OpenMusic : ExIntent
    data class SetAudioQuery(val query: String) : ExIntent
    data class SetAudioPluginFilter(val pluginId: String) : ExIntent
    data class SetAudioMediaFilter(val media: String) : ExIntent
    data object SearchAudioSources : ExIntent
    data class OpenAudioWork(val pluginId: String, val workId: String) : ExIntent
    data object CloseAudioDetail : ExIntent
    data class PlayAudioTrack(val pluginId: String, val workId: String, val trackId: String) : ExIntent
    // ---- 设置：关于（项目主页在宿主里交给浏览器；开源许可原地展开 / 收起）----
    data object OpenProjectHomepage : ExIntent
    data object ToggleLicenses : ExIntent
    // ---- 设置：关于 · 应用更新（GitHub Releases）----
    data object CheckAppUpdate : ExIntent
    data object DownloadAppUpdate : ExIntent
    data object CancelAppUpdateDownload : ExIntent
    data object InstallAppUpdate : ExIntent
    data class SetAppUpdateAutoCheck(val on: Boolean) : ExIntent
    // ---- 设置：离线语音转写（本地模型删除；下载 / 取消下载复用单集面板既有意图）----
    data object DeleteAsrModel : ExIntent
    /** 点「去听」：定位到该句起点并起播、打开播放页。 */
    data class PlayCard(val id: String, val startSec: Double) : ExIntent
    /** 舞台中央播放键：视频模式内切换播放 / 暂停（非视频模式从进度处起播）。 */
    data object VideoToggle : ExIntent
    /** 播放失败后的「重试视频」。 */
    data object VideoRetry : ExIntent
    /** 「从头播放」。 */
    data class VideoPlayFromStart(val id: String) : ExIntent
    /** 「打开播放页」：本集在播则进播放页，否则起播并进播放页。 */
    data class OpenPlayerFromVideo(val id: String) : ExIntent
    /** 「字幕样式」浮层。 */
    data object OpenReaderStyle : ExIntent
    data class SetReaderFont(val sp: Float) : ExIntent
    data class SetReaderLead(val multiplier: Float) : ExIntent
    data class SetReaderPara(val dp: Float) : ExIntent
    data class SetBilingual(val value: Boolean) : ExIntent
    data object ToggleReaderAutoScroll : ExIntent
    /** 字幕加载失败后的「重新加载字幕」。 */
    data class ReloadVideoTranscript(val id: String) : ExIntent
    /** 点字幕一句：无音视频地址提示；否则跳到这一句起播。 */
    data class VideoLineClick(val id: String, val startSec: Double) : ExIntent
    /** 长按字幕一句：打开句子长按浮层。 */
    data class VideoLineLongPress(val index: Int) : ExIntent
    /** 复制当前长按句英文（剪贴板由界面写入，桥接只负责提示）。 */
    data object LineCopy : ExIntent
    /** 记一条笔记（引用当前长按句）。 */
    data object LineNote : ExIntent
    /** 加为书签 / 移除书签（按当前长按句）。 */
    data object LineBookmarkToggle : ExIntent
    /** 从这一句朗读（play=true）/ 跳到这一句（play=false）。 */
    data class LineJump(val play: Boolean) : ExIntent
    data object OpenLocalFiles : ExIntent
    data object OpenLocalImportSheet : ExIntent
    data object OpenLocalLinkSheet : ExIntent
    data object CloseLocalSheet : ExIntent
    data class SetLocalLinkInput(val text: String) : ExIntent
    /** 按当前输入导入音频直链（桥接层发起下载，成功回调里关浮层并清输入）。 */
    data object ImportLocalLink : ExIntent
    /** 打开系统文件选择器挑音频（由宿主拉起，选完交 VM 导入）。 */
    data object PickLocalAudio : ExIntent
    /** 开始录音（由宿主检查麦克风权限后再调 VM）。 */
    data object StartRecording : ExIntent
    data object CancelRecording : ExIntent
    data object StopRecording : ExIntent
    data class RemoveLocalFile(val id: String) : ExIntent
    /** 批量转写 / 取消转写（桥接按当前是否在跑决定）。 */
    data object ToggleBatchTranscribe : ExIntent
    data class SetNoteTab(val tab: ExNoteTab) : ExIntent
    /** 点摘录一行：跳到那一集并定位到摘录起点。 */
    data class OpenExcerpt(val id: String) : ExIntent
    data class RemoveExcerpt(val id: String) : ExIntent
    data object ClearExcerpts : ExIntent
    data object ExportExcerpts : ExIntent
    /** 点书签一行：在文字稿里回到原文那一句。 */
    data class OpenBookmark(val id: String) : ExIntent
    /** 点笔记一行：打开该集文字稿。 */
    data class OpenNote(val episodeId: String, val at: Long) : ExIntent
    /** 点最近 7 天的某根柱：换选 / 点同一根收起（桥接按当前选中下标决定）。 */
    data class SelectStatDay(val index: Int, val date: String) : ExIntent
    /** 点收件箱一行：标已读并起播该集。 */
    data class OpenInboxItem(val id: String) : ExIntent
    /** 未读 ↔ 已读 切换（桥接按当前已读集合决定调 markInboxRead 还是 markInboxUnread）。 */
    data class ToggleInboxRead(val id: String) : ExIntent
    data class RemoveInboxItem(val id: String) : ExIntent
    data class SetRadioCategory(val key: String) : ExIntent
    /** 打开国家/地区筛选浮层（空值 = 全部）。 */
    data object OpenRadioCountryFilter : ExIntent
    /** 打开语言筛选浮层（空值 = 全部）。 */
    data object OpenRadioLanguageFilter : ExIntent
    data class SetRadioCountry(val code: String) : ExIntent
    data class SetRadioLanguage(val language: String) : ExIntent
    data object ClearRadioFilter : ExIntent
    /** 点台：同一直播台切换播放/暂停，否则切到该台。 */
    data class PlayStation(val id: String) : ExIntent
    /** 点电台一行（非播放键）：打开该台详情浮层并拉取今日节目单。 */
    data class OpenStation(val id: String) : ExIntent
    data class ToggleRadioFavorite(val id: String) : ExIntent
    /** 在播卡片上的播放 / 暂停。 */
    data object ToggleRadioPlay : ExIntent
    data object RetryRadio : ExIntent
    /** 打开「添加电台」浮层（「我的电台」分类顶部入口）。 */
    data object OpenAddStation : ExIntent
    data class SetStationAddName(val text: String) : ExIntent
    data class SetStationAddUrl(val text: String) : ExIntent
    /** 提交自建电台（校验与 toast 走 vm.addCustomStation）。 */
    data object SubmitAddStation : ExIntent
    /** 详情浮层里重试拉取节目单（force）。 */
    data object RetryRadioSchedule : ExIntent
    /** 详情浮层里「打开电台主页」。 */
    data class OpenStationHomepage(val url: String) : ExIntent
    /** 从「我的电台」移除自建电台（详情浮层里的入口）。 */
    data class RemoveCustomStation(val id: String) : ExIntent
    /** 打开电台直播播放页（在播卡片 / 电台迷你胶囊点台名区）。 */
    data object OpenRadioPlayer : ExIntent
    /** 收起电台直播播放页（顶栏下箭头 / 系统返回）。 */
    data object CloseRadioPlayer : ExIntent
    /** 播放失败重试（vm.retryPlayback）。 */
    data object RetryRadioPlayback : ExIntent
    /** 切换直播线路（vm.switchRadioRoute；多线路台）。 */
    data object SwitchRadioRoute : ExIntent
    /** 分享当前电台（「台名 · 直播流地址」交系统分享）。 */
    data object ShareStation : ExIntent
    /** 打开电台库（回到电台页；vm.openRadioLibrary）。 */
    data object OpenRadioLibraryFromPlayer : ExIntent
    data object OpenRadioSleep : ExIntent
    data object OpenRadioLyrics : ExIntent
    data object OpenRadioMore : ExIntent
    /** 歌词：换一版（版本下标循环）。 */
    data object NextRadioLyricVersion : ExIntent
    /** 歌词：展开 / 收起搜歌词输入行。 */
    data object ToggleRadioLyricSearch : ExIntent
    data class SetRadioLyricQuery(val text: String) : ExIntent
    /** 歌词：提交搜索（桥接 / 宿主异步调 vm.searchRadioLyrics）。 */
    data object SubmitRadioLyricSearch : ExIntent
    data object OpenSettings : ExIntent
    /** 打开设置页并直达指定分区（对齐经典 openSettingsPane("plugin" / "about" / "theme")）。 */
    data class OpenSettingsAt(val card: ExSettingsCard) : ExIntent
    data object ClearSettingsFocus : ExIntent
    /** 从任意页回到正在播放的播放页（对齐经典 openPlayer()）。 */
    data object OpenPlayer : ExIntent
    data object OpenQueue : ExIntent
    data object OpenFeatures : ExIntent
    data object CloseSheet : ExIntent
    /** 长按底栏标签 / 迷你胶囊：打开对应上下文菜单（对齐经典 DockMenu）。 */
    data class OpenDockMenu(val menu: ExDockMenu) : ExIntent
    data object CloseDockMenu : ExIntent
    /** 搜索菜单「清空最近搜索」（桥接调 vm.clearRecentSearches）。 */
    data object ClearRecentSearch : ExIntent
    data object OpenTranscript : ExIntent
    data object CloseTranscript : ExIntent
    data class SetTrLang(val lang: ExTrLang) : ExIntent
    /** 字幕页：切换本集分段（文字稿 / 笔记 / 书签 / 生词 / 章节）。 */
    data class SetTrTab(val tab: ExTrTab) : ExIntent
    data class SetTrFocus(val on: Boolean) : ExIntent
    /** 字幕页：逐词/逐句高亮切换（持久化，对齐 Windows prefs.word_mode）。 */
    data class SetTrWordMode(val on: Boolean) : ExIntent
    /** 开 / 关文字稿查词模式。 */
    data class SetTrLookup(val on: Boolean) : ExIntent
    /** 字幕页：展开本集内查找（与查词模式互斥）。 */
    data object OpenTrSearch : ExIntent
    /** 字幕页：取消查找并清空关键词与命中。 */
    data object CloseTrSearch : ExIntent
    data class SetTrSearchQuery(val text: String) : ExIntent
    /** 上一处 / 下一处（-1 / +1，循环）。 */
    data class TrSearchStep(val delta: Int) : ExIntent
    /** 字幕页：长按一句 → 句子操作浮层（复制 / 记笔记 / 书签 / 从这一句朗读 / 跳到这一句）。 */
    data class TrLineLongPress(val index: Int) : ExIntent
    /** 字幕页底部时间条：拖拽 / 点按定位（该集没在播时先起播再定位）。 */
    data class SeekReader(val positionMs: Long) : ExIntent

    // ---- 字幕页「更多」浮层（对齐经典 ReaderScreen moreSheet / exportSheet 与学习工具）----
    /** 字幕页「更多」入口：打开 ReaderMore 浮层。 */
    data object OpenTrMore : ExIntent
    /** 「更多」→ 导出文字稿：打开格式选择浮层（SRT / JSON）。 */
    data object OpenTrExport : ExIntent
    /** 「复制全文」：纯文本全文写入剪贴板并提示段数。 */
    data object CopyTranscript : ExIntent
    /** 「导出文字稿」选格式：srt=true 导出 .srt，否则导出 .json（系统保存框）。 */
    data class ExportTranscript(val srt: Boolean) : ExIntent
    /** 「重新加载文字稿」：强制重拉当前集文字稿并提示。 */
    data object ReloadTranscript : ExIntent
    /** 「精听模式 / 收起精听模式」：切换精听四步面板展开态。 */
    data object ToggleIntensive : ExIntent
    /** 精听四步：点第 index 步（盲听 / 看稿 / 跟读 / 复述）。 */
    data class IntensiveStep(val index: Int) : ExIntent
    /** 精听四步「重来」。 */
    data object ResetIntensive : ExIntent
    /** 精听四步「收起」。 */
    data object CollapseIntensive : ExIntent
    /** 第 4 步复述输入框改字。 */
    data class SetIntensiveNote(val text: String) : ExIntent
    /** 第 4 步「存为笔记」。 */
    data object SaveIntensiveNote : ExIntent
    /** 「复读当前句 / 停止复读」：有复读在跑就停，否则从当前进度所在句复读 3 遍。 */
    data object ToggleRepeat : ExIntent
    /** 复读状态行「停止复读」。 */
    data object StopRepeat : ExIntent
    /** 「摘录当前句」：把当前进度所在句存进摘录本。 */
    data object CaptureExcerpt : ExIntent
    /** 「更多」→ 本集问答子浮层。 */
    data object OpenTrAsk : ExIntent
    /** 「更多」→ 广告区间子浮层。 */
    data object OpenTrAd : ExIntent
    /** 「更多」→ 离线转写（Vosk）子浮层。 */
    data object OpenTrAsr : ExIntent
    /** 查词模式下点到单词：打开查词卡。 */
    data class WordTap(
        val word: String,
        val episodeId: String,
        val sentenceEn: String,
        val sentenceZh: String,
        val startSec: Double,
    ) : ExIntent
    /** 关闭查词卡。 */
    data object CloseWord : ExIntent
    /** 保存释义：加入或更新生词本（桥接调 addOrUpdateVocab 后关闭查词卡）。 */
    data class SaveWord(
        val word: String,
        val episodeId: String,
        val context: String,
        val startSec: Double,
        val meaning: String,
    ) : ExIntent
    /** 已掌握 ↔ 学习中 切换（关闭查词卡）。 */
    data class ToggleWordKnown(val word: String) : ExIntent
    /** 生词三态切换（学习中 / 已掌握 / 已忽略），面板保持打开以便连续调整。 */
    data class SetWordStatus(val word: String, val status: VocabStatus) : ExIntent
    /** 移出生词本（关闭查词卡）。 */
    data class RemoveWord(val word: String) : ExIntent
    // ---- 播客细节增强（2026-12-28）----
    /** 手动标为已听 / 未听。 */
    data class MarkEpisodePlayed(val id: String, val played: Boolean) : ExIntent
    /** 批量标为已听 / 未听。 */
    data class MarkEpisodesPlayed(val ids: List<String>, val played: Boolean) : ExIntent
    /** 从头播放（忽略进度与跳过片头）。 */
    data class PlayFromStart(val id: String) : ExIntent
    /** 队列：插到最前（稍后播放）。 */
    data class AddEpisodeToQueueNext(val id: String) : ExIntent
    /** 队列：清空后一步撤销。 */
    data object UndoClearQueue : ExIntent
    /** 收件箱：移除后一步撤销 / 批量已读未读。 */
    data object UndoRemoveInboxItem : ExIntent
    data class MarkInboxBatchRead(val ids: List<String>, val read: Boolean) : ExIntent
    /** 书签：删除 / 改名。 */
    data class DeleteBookmark(val id: String) : ExIntent
    data class RenameBookmark(val id: String, val title: String) : ExIntent
    /** 笔记：删除 / 修改正文。 */
    data class DeleteNote(val episodeId: String, val at: Long) : ExIntent
    data class UpdateNote(val episodeId: String, val at: Long, val body: String) : ExIntent
    /** 摘录 / 单句引用：关闭分享卡浮层 / 复制文本由 UI 写剪贴板后回 toast。 */
    data object CloseLineShare : ExIntent
    data class OpenExcerptShare(val id: String) : ExIntent
    data class OpenLineShare(
        val episodeId: String,
        val en: String,
        val zh: String,
        val startSec: Double,
    ) : ExIntent
    /** 睡眠定时延长 5 分钟（仅倒计时模式）。 */
    data object OpenShowSettings : ExIntent
    data object OpenChapters : ExIntent
    data object OpenSpeed : ExIntent
    data object OpenSleep : ExIntent
    /** 通用轻提示（UI 复制到剪贴板等动作后的反馈）。 */
    data class Toast(val message: String) : ExIntent
    /** 摘录本：导出 Markdown 文件（宿主拉起系统保存框）。 */
    data object ExportExcerptsMarkdown : ExIntent
    /** 单句 / 摘录引用卡：调起系统分享。 */
    data object ShareLineSystem : ExIntent
    data object ExtendSleep : ExIntent
    /** 当前播放集倍速细调（0.1 步进，-1 降 / +1 升，按节目覆盖优先）。 */
    data class SpeedStep(val delta: Int) : ExIntent
    /** 节目详情：单集搜索词 / 按节目开关。 */
    data class SetShowQuery(val query: String) : ExIntent
    data class SetShowPinned(val pinned: Boolean) : ExIntent
    data class SetShowSpeedOverride(val speed: Float?) : ExIntent
    data class SetShowAutoDownload(val on: Boolean) : ExIntent
    data class SetShowNotifyNew(val on: Boolean) : ExIntent
    data class SetShowQueueFirst(val on: Boolean) : ExIntent
    /** 节目详情：把当前节目已加载的单集全部标为已听 / 未听。 */
    data class MarkShowPlayed(val played: Boolean) : ExIntent
    /** 设置：播放增强 / 下载自动化 / 新单集通知。 */
    data class SetSkipSilence(val on: Boolean) : ExIntent
    data class SetLoudnessBoost(val on: Boolean) : ExIntent
    data class SetSleepFade(val on: Boolean) : ExIntent
    data class SetDownloadAutoDelete(val on: Boolean) : ExIntent
    data class SetDownloadKeepLatest(val count: Int) : ExIntent
    data class SetDownloadChargingOnly(val on: Boolean) : ExIntent
    data class SetQueueAutoDownload(val on: Boolean) : ExIntent
    data class SetNewEpisodeNotify(val on: Boolean) : ExIntent
    /** 设置 / 下载页：全部删除下载（UI 二次确认后发）。 */
    data object ConfirmClearDownloads : ExIntent
    data class SetAppearance(val mode: ExAppearance) : ExIntent
    data class SetPlayerStyle(val style: ExPlayerStyle) : ExIntent
    data class SetLyricStyle(val style: ExLyricStyle) : ExIntent
    data class SetGlass(val on: Boolean) : ExIntent
    data class SetGlassStrength(val value: Int) : ExIntent
    data class SetMotion(val on: Boolean) : ExIntent
    data class SetMatter(val on: Boolean) : ExIntent
    data class SetDynamicColor(val on: Boolean) : ExIntent
    /** 设置 · 我的主题：导入 theme.json / 主题包 zip。 */
    data object ImportTheme : ExIntent
    data class ActivateCustomTheme(val id: String) : ExIntent
    data object DeactivateCustomTheme : ExIntent
    data class DeleteCustomTheme(val id: String) : ExIntent
    /** 导出主题：`bundle=false` 只导出 theme.json，`bundle=true` 打包 zip（含资源）。 */
    data class ExportCustomTheme(val id: String, val bundle: Boolean = false) : ExIntent
    /** 保存结构化主题编辑结果（保留已有 assets）。 */
    data class UpdateCustomTheme(val id: String, val json: String) : ExIntent
    /** 生成竖版主题预览卡并调起系统分享。 */
    data class ShareCustomTheme(val id: String) : ExIntent
    data class AddThemeAsset(val id: String) : ExIntent
    data class RemoveThemeAsset(val id: String, val path: String) : ExIntent
    data class CleanupThemeAssets(val id: String) : ExIntent
    data object DismissThemeError : ExIntent
    data object Back : ExIntent
}

object ExFormat {
    private val SPEEDS = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)
    private val SLEEP_LABELS = listOf("15 分钟", "30 分钟", "45 分钟")
    val SKIP_STEPS_SEC = intArrayOf(-15, 30)

    fun nextSpeed(current: Float): Float {
        val i = SPEEDS.indexOfFirst { kotlin.math.abs(it - current) < 0.001f }
        return SPEEDS[(i + 1) % SPEEDS.size]
    }

    fun nextSleep(current: String?): String? {
        if (current == null) return SLEEP_LABELS.first()
        val i = SLEEP_LABELS.indexOf(current)
        return if (i < 0 || i == SLEEP_LABELS.lastIndex) null else SLEEP_LABELS[i + 1]
    }

    fun speedLabel(speed: Float): String {
        val v = Math.round(speed * 100f) / 100f
        return if (kotlin.math.abs(v - kotlin.math.round(v)) < 0.005f) {
            String.format(Locale.US, "%.1f×", v)
        } else {
            String.format(Locale.US, "%.2f×", v)
        }
    }

    /** 28:12 / 1:02:03。 */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** 剩余 11:41。 */
    fun remaining(ms: Long): String = "剩余 " + clock(ms)

    fun chapterClock(sec: Int): String = clock(sec * 1000L)

    /** 统计时长文案，与 App `StatsRules.formatListened` 同口径：「45 分钟」「2 小时」「3 小时 5 分钟」。 */
    fun listened(ms: Long): String {
        val minutes = (ms.coerceAtLeast(0L) + 30_000L) / 60_000L
        if (minutes < 60L) return "$minutes 分钟"
        val h = minutes / 60L
        val rem = minutes % 60L
        return if (rem == 0L) "$h 小时" else "$h 小时 $rem 分钟"
    }

    /** 统计大数字（本月时长 / 月卡）：(数值, 单位)，分钟不足 60 用分钟，否则用小时（≥10 或整点不带小数，其余一位小数）。 */
    fun listenedValue(ms: Long): Pair<String, String> {
        val v = ms.coerceAtLeast(0L)
        val minutes = v / 60_000.0
        val hours = v / 3_600_000.0
        return if (minutes < 60.0) {
            val m = Math.round(minutes)
            "$m" to "分钟"
        } else if (hours >= 10.0 || hours == Math.floor(hours)) {
            hours.toLong().toString() to "小时"
        } else {
            String.format(Locale.US, "%.1f", hours) to "小时"
        }
    }

    /** 队列总时长摘要：四舍五入到分钟，与统计页统一「X 小时 Y 分钟」/「45 分钟」/ 空串。 */
    fun durationSummary(ms: Long): String {
        val totalMin = (ms.coerceAtLeast(0L) + 30_000L) / 60_000L
        if (totalMin <= 0L) return ""
        return listened(totalMin * 60_000L)
    }

    /** 单集时长文案：分钟取整（30 秒进位），与统计页统一「X 小时 Y 分钟」。 */
    fun durationLabel(durationSec: Int): String {
        if (durationSec <= 0) return "0 分钟"
        val minutes = ((durationSec + 30) / 60).coerceAtLeast(1)
        return listened(minutes * 60_000L)
    }

    /** 录音时长 MM:SS（与经典录音浮层同口径）。 */
    fun recordClock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
    }

    /** 下载体积文案，与经典 `formatBytes` 同口径：0 MB / 一位小数 MB / 达到 1 GB 两位小数。 */
    fun bytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) {
            String.format(Locale.US, "%.2f GB", mb / 1024.0)
        } else {
            String.format(Locale.US, "%.1f MB", mb)
        }
    }
}

