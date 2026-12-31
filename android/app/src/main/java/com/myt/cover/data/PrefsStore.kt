package com.myt.cover.data

import android.content.Context
import com.myt.cover.reader.ReaderStyle
import org.json.JSONObject

class PrefsStore(context: Context) {
    private val sp = context.getSharedPreferences("myt_cover_prefs", Context.MODE_PRIVATE)
    private val persistExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "myt-prefs-persist").apply { isDaemon = true }
    }
    private val progressLock = Any()
    private var pendingProgress: Map<String, Long>? = null

    /** 后台单线程执行序列化/落盘：调用方只交快照，避免主线程构建大 JSON。 */
    fun runPersistTask(task: () -> Unit) {
        persistExecutor.execute { runCatching { task() } }
    }

    /** 当前偏好 schema 版本；缺失时按旧档 v0 迁移。 */
    val schemaVersion: Int
        get() = sp.getInt(PrefsSchema.KEY, PrefsSchema.CURRENT)

    /**
     * 偏好 schema 迁移：由 ViewModel 在 IO hydrate 协程里调用一次，
     * 构造期不再读 sp.all / 在主线程写盘；已是当前版本时幂等返回。
     */
    fun migrateSchemaIfNeeded() {
        val hasVersion = sp.contains(PrefsSchema.KEY)
        val from = when {
            hasVersion -> sp.getInt(PrefsSchema.KEY, PrefsSchema.LEGACY)
            sp.all.isEmpty() -> PrefsSchema.CURRENT
            else -> PrefsSchema.LEGACY
        }
        if (hasVersion && from >= PrefsSchema.CURRENT) return
        val plan = PrefsSchema.migrate(from, sp.all.keys)
        if (plan.isEmpty()) return
        val e = sp.edit()
        plan.forEach { (k, v) ->
            when (v) {
                is String -> e.putString(k, v)
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Long -> e.putLong(k, v)
                is Float -> e.putFloat(k, v)
            }
        }
        e.apply()
    }

    var speed: Float
        get() = sp.getFloat("speed", 1f).coerceIn(0.5f, 3f)
        set(value) = sp.edit().putFloat("speed", value).apply()

    var bilingual: Boolean
        get() = sp.getBoolean("bilingual", true)
        set(value) = sp.edit().putBoolean("bilingual", value).apply()

    var autoNext: Boolean
        get() = sp.getBoolean("auto_next", true)
        set(value) = sp.edit().putBoolean("auto_next", value).apply()

    /** 无缝接续（跳过片尾）：单集剩余不到 15 秒时提前切到下一集。 */
    var gapless: Boolean
        get() = sp.getBoolean("gapless", false)
        set(value) = sp.edit().putBoolean("gapless", value).apply()

    /** 只在 Wi-Fi（或以太网）下下载：默认开启，对齐原型 dlwifi=true；移动网络下拒绝发起新下载。 */
    var wifiOnlyDownload: Boolean
        get() = sp.getBoolean("wifi_only_download", true)
        set(value) = sp.edit().putBoolean("wifi_only_download", value).apply()

    /** 下载完成时连在线文字稿一起缓存（默认开启，对齐原型 dlsub）。 */
    var downloadTranscript: Boolean
        get() = sp.getBoolean("download_transcript", true)
        set(value) = sp.edit().putBoolean("download_transcript", value).apply()

    var readerFontSp: Float
        get() = sp.getFloat("reader_font", 20f)
        set(value) = sp.edit().putFloat("reader_font", value).apply()

    var readerLead: Float
        get() = sp.getFloat("reader_lead", 1.45f)
        set(value) = sp.edit().putFloat("reader_lead", value).apply()

    /** 字幕/文字稿段间距（dp）；独立于行距，默认 18dp 与原版式一致。 */
    var readerParaDp: Float
        get() = sp.getFloat("reader_para_dp", ReaderStyle.DEFAULT_PARA_DP)
        set(value) = sp.edit().putFloat("reader_para_dp", value).apply()

    var autoScroll: Boolean
        get() = sp.getBoolean("auto_scroll", true)
        set(value) = sp.edit().putBoolean("auto_scroll", value).apply()

    var skipIntro: Boolean
        get() = sp.getBoolean("skip_intro", true)
        set(value) = sp.edit().putBoolean("skip_intro", value).apply()

    var seekBackSec: Int
        get() = sp.getInt("seek_back_sec", 15)
        set(value) = sp.edit().putInt("seek_back_sec", value).apply()

    var seekForwardSec: Int
        get() = sp.getInt("seek_forward_sec", 30)
        set(value) = sp.edit().putInt("seek_forward_sec", value).apply()

    /** 实时字幕提前量（秒）：识别跑到播放前面多少秒；0 表示只跟随播放；上限 600（对齐桌面端 advance_secs）。 */
    var advanceSecs: Int
        get() = sp.getInt("advance_secs", 60).coerceIn(0, 600)
        set(value) = sp.edit().putInt("advance_secs", value.coerceIn(0, 600)).apply()

    var wallCols: Int
        get() = sp.getInt("wall_cols", 4).coerceIn(2, 8)
        set(value) = sp.edit().putInt("wall_cols", value.coerceIn(2, 8)).apply()

    /** 播客库固定形态：wall（封面墙）/ grid（网格）/ list（列表）。 */
    var libraryView: String
        get() = LibraryRules.normalizeView(sp.getString("lib_view", "wall"))
        set(value) = sp.edit().putString("lib_view", LibraryRules.normalizeView(value)).apply()

    /** 播客库筛选 chip：all / recent / unread / cat。 */
    var libraryChip: String
        get() = LibraryRules.normalizeChip(sp.getString("lib_chip", "all"))
        set(value) = sp.edit().putString("lib_chip", LibraryRules.normalizeChip(value)).apply()

    var wallpaper: String
        get() = sp.getString("wallpaper", "tint") ?: "tint"
        set(value) = sp.edit().putString("wallpaper", value).apply()

    var tintStrength: Float
        get() = sp.getFloat("tint_strength", 1f).coerceIn(0.6f, 1.4f)
        set(value) = sp.edit().putFloat("tint_strength", value).apply()

    /** 玻璃材质分级（auto / high / standard / off）：设备 GPU 能力相关，仅本地保存、不参与跨端同步。 */
    var glassQuality: String
        get() = sp.getString("glass_quality", "auto") ?: "auto"
        set(value) = sp.edit().putString("glass_quality", value).apply()

    var radioFavoritesJson: String
        get() = sp.getString("radio_favorites", "[]") ?: "[]"
        set(value) = sp.edit().putString("radio_favorites", value).apply()

    var radioCustomStationsJson: String
        get() = sp.getString("radio_custom_stations", "[]") ?: "[]"
        set(value) = sp.edit().putString("radio_custom_stations", value).apply()

    var pluginCardsEnabled: Boolean
        get() = sp.getBoolean("plugin_cards", true)
        set(value) = sp.edit().putBoolean("plugin_cards", value).apply()

    /** 已安装的第三方插件清单与启用状态 JSON。 */
    var pluginsJson: String
        get() = sp.getString("plugins", "[]") ?: "[]"
        set(value) = sp.edit().putString("plugins", value).apply()

    /** 自动备份：每天最多一份，保留最近 7 份（默认开，对齐原型「自动备份 开」）。 */
    var autoBackup: Boolean
        get() = sp.getBoolean("auto_backup", true)
        set(value) = sp.edit().putBoolean("auto_backup", value).apply()

    var lastBackupDate: String
        get() = sp.getString("last_backup_date", "") ?: ""
        set(value) = sp.edit().putString("last_backup_date", value).apply()

    /** 跨设备同步（WebDAV）：开关、目录、用户名与加密后的应用密码。 */
    var syncEnabled: Boolean
        get() = sp.getBoolean("sync_enabled", false)
        set(value) = sp.edit().putBoolean("sync_enabled", value).apply()

    var webDavUrl: String
        get() = sp.getString("webdav_url", "") ?: ""
        set(value) = sp.edit().putString("webdav_url", value).apply()

    var webDavUser: String
        get() = sp.getString("webdav_user", "") ?: ""
        set(value) = sp.edit().putString("webdav_user", value).apply()

    var webDavPasswordCipher: String
        get() = sp.getString("webdav_password_cipher", "") ?: ""
        set(value) = sp.edit().putString("webdav_password_cipher", value).apply()

    var lastSyncAt: Long
        get() = sp.getLong("last_sync_at", 0L)
        set(value) = sp.edit().putLong("last_sync_at", value).apply()

    /** 清除全部偏好（手动「清除全部数据」不保留副本）。 */
    fun clearAll() {
        sp.edit().clear().commit()
    }

    // 设置 → 模块开关：关闭后对应入口不渲染 / 打开时给出提示（真实模块门控）。
    var moduleTranscript: Boolean
        get() = sp.getBoolean("module_transcript", true)
        set(value) = sp.edit().putBoolean("module_transcript", value).apply()

    var moduleNotes: Boolean
        get() = sp.getBoolean("module_notes", true)
        set(value) = sp.edit().putBoolean("module_notes", value).apply()

    /** 实时识别模块：关闭后播放器与阅读页不渲染实时识别入口/状态条（对齐桌面端 liveAsr 模块）。 */
    var moduleLiveAsr: Boolean
        get() = sp.getBoolean("module_live_asr", true)
        set(value) = sp.edit().putBoolean("module_live_asr", value).apply()

    var moduleStats: Boolean
        get() = sp.getBoolean("module_stats", true)
        set(value) = sp.edit().putBoolean("module_stats", value).apply()

    /** 发现 / 排行榜：只听播客与电台的人可关掉，底栏「发现」格与相关入口一起隐藏。 */
    var moduleDiscover: Boolean
        get() = sp.getBoolean("module_discover", true)
        set(value) = sp.edit().putBoolean("module_discover", value).apply()

    /** 视频播放页：纯音频用户可关掉，单集「视频」动作、全部功能与长按菜单入口一起隐藏。 */
    var moduleVideo: Boolean
        get() = sp.getBoolean("module_video", true)
        set(value) = sp.edit().putBoolean("module_video", value).apply()

    /** 本地文件：纯流媒体用户可关掉，全部功能/我的入口隐藏，直达调用也会被拦截。 */
    var moduleLocal: Boolean
        get() = sp.getBoolean("module_local", true)
        set(value) = sp.edit().putBoolean("module_local", value).apply()

    /** 悬浮字幕：默认关闭；开启需要系统“显示在其他应用上层”权限与文字稿模块。 */
    var moduleFloat: Boolean
        get() = sp.getBoolean("module_float", false)
        set(value) = sp.edit().putBoolean("module_float", value).apply()

    /** 锁屏歌词：仅小米 HyperOS 生效；默认开启，关闭后不再发焦点通知。 */
    var moduleAodLyrics: Boolean
        get() = sp.getBoolean("module_aod_lyrics", true)
        set(value) = sp.edit().putBoolean("module_aod_lyrics", value).apply()

    /** 网络路由：direct / system / mirror；mirror_base 为自建镜像网关地址。 */
    var netMode: String
        get() = sp.getString("net_mode", "direct") ?: "direct"
        set(value) = sp.edit().putString("net_mode", value).apply()

    var mirrorBase: String
        get() = sp.getString("mirror_base", "") ?: ""
        set(value) = sp.edit().putString("mirror_base", value).apply()

    // 设置 → 自动刷新：外部 RSS 刷新间隔（小时，0=手动）、收件箱范围、新单集自动下载。
    var refreshHours: Int
        get() = sp.getInt("refresh_hours", 6)
        set(value) = sp.edit().putInt("refresh_hours", value).apply()

    var lastRefreshAt: Long
        get() = sp.getLong("last_refresh_at", 0L)
        set(value) = sp.edit().putLong("last_refresh_at", value).apply()

    var autoInbox: Boolean
        get() = sp.getBoolean("auto_inbox", true)
        set(value) = sp.edit().putBoolean("auto_inbox", value).apply()

    var inboxSubsOnly: Boolean
        get() = sp.getBoolean("inbox_subs_only", true)
        set(value) = sp.edit().putBoolean("inbox_subs_only", value).apply()

    var autoDownloadLatest: Boolean
        get() = sp.getBoolean("auto_download_latest", false)
        set(value) = sp.edit().putBoolean("auto_download_latest", value).apply()

    // ---- 播客细节增强（2026-12-28）：音频增强 / 睡眠淡出 / 下载自动化 / 新单集通知 / 节目级偏好 ----
    /** 静音跳过（ExoPlayer skipSilence）。 */
    var skipSilence: Boolean
        get() = sp.getBoolean("skip_silence", false)
        set(value) = sp.edit().putBoolean("skip_silence", value).apply()

    /** 响度增强（LoudnessEnhancer，约 +3.5dB，人声更清楚）。 */
    var loudnessBoost: Boolean
        get() = sp.getBoolean("loudness_boost", false)
        set(value) = sp.edit().putBoolean("loudness_boost", value).apply()

    /** 睡眠定时最后 5 秒音量淡出。 */
    var sleepFade: Boolean
        get() = sp.getBoolean("sleep_fade", true)
        set(value) = sp.edit().putBoolean("sleep_fade", value).apply()

    /** 听完自动删除该集下载文件。 */
    var downloadAutoDelete: Boolean
        get() = sp.getBoolean("download_auto_delete", false)
        set(value) = sp.edit().putBoolean("download_auto_delete", value).apply()

    /** 每个节目最多保留最近 N 个下载（0 = 不限制）。 */
    var downloadKeepLatest: Int
        get() = sp.getInt("download_keep_latest", 0).coerceIn(0, 50)
        set(value) = sp.edit().putInt("download_keep_latest", value.coerceIn(0, 50)).apply()

    /** 只在充电时自动下载（手动点下载不受限）。 */
    var downloadChargingOnly: Boolean
        get() = sp.getBoolean("download_charging_only", false)
        set(value) = sp.edit().putBoolean("download_charging_only", value).apply()

    /** 加入播放队列时自动下载该集。 */
    var queueAutoDownload: Boolean
        get() = sp.getBoolean("queue_auto_download", false)
        set(value) = sp.edit().putBoolean("queue_auto_download", value).apply()

    /** 新单集通知开关。 */
    var newEpisodeNotify: Boolean
        get() = sp.getBoolean("new_episode_notify", true)
        set(value) = sp.edit().putBoolean("new_episode_notify", value).apply()

    /** 按节目覆盖设置 JSON（置顶 / 倍速 / 自动下载 / 通知 / 入队优先）。 */
    var showPrefsJson: String
        get() = sp.getString("show_prefs", "{}") ?: "{}"
        set(value) = sp.edit().putString("show_prefs", value).apply()

    /** 已发过新单集通知的单集 id JSON（只保留最近 300 条，防重复打扰）。 */
    var notifiedEpisodesJson: String
        get() = sp.getString("notified_episodes", "[]") ?: "[]"
        set(value) = sp.edit().putString("notified_episodes", value).apply()

    var lastEpisodeId: String?
        get() = sp.getString("last_episode", null)
        set(value) = sp.edit().putString("last_episode", value).apply()

    var subscriptions: Set<String>
        get() = sp.getStringSet("subscriptions", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("subscriptions", value).apply()

    /** 是否已经落过 subscriptions（用于区分首次安装与用户主动取消全部订阅）。 */
    val hasSubscriptionsPref: Boolean
        get() = sp.contains("subscriptions")

    /** 旧版原型演示默认订阅（hwmym / 99pi / daily / office / hidden）是否已完成一次性清理。 */
    var legacySubscriptionDefaultsCleared: Boolean
        get() = sp.getBoolean("legacy_sub_defaults_cleared", false)
        set(value) = sp.edit().putBoolean("legacy_sub_defaults_cleared", value).apply()

    /** 搜索页最近搜索：真实搜索后落盘，最近在前，最多 8 条；首次安装为空。 */
    var recentSearches: List<String>
        get() = sp.getString("recent_searches", "")
            ?.split('\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(8)
            ?: emptyList()
        set(value) = sp.edit()
            .putString("recent_searches", value.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(8).joinToString("\n"))
            .apply()

    /** 更新日历中隐藏的节目（默认空 = 所有已订阅节目都显示；只存被关掉的，新订阅默认显示）。 */
    var calendarHiddenShows: Set<String>
        get() = sp.getStringSet("calendar_hidden_shows", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("calendar_hidden_shows", value).apply()

    /** 表现力首页模块顺序（逗号分隔 HomeModule.name；空 = 默认顺序）。 */
    var homeModuleOrder: String
        get() = sp.getString("home_module_order", "") ?: ""
        set(value) = sp.edit().putString("home_module_order", value).apply()

    /** 表现力首页已关闭的模块（HomeModule.name 集合；默认空 = 全部开启）。 */
    var homeModuleHidden: Set<String>
        get() = sp.getStringSet("home_module_hidden", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("home_module_hidden", value).apply()

    /** 首页模块默认关闭集合的迁移版本（0 = 尚未迁移过新模块默认关闭）。 */
    var homeModuleDefaultsVersion: Int
        get() = sp.getInt("home_module_defaults_version", 0)
        set(value) = sp.edit().putInt("home_module_defaults_version", value).apply()

    /** 表现力首页模块样式变体（`Module=style` 逗号分隔；空 = 全部默认样式）。 */
    var homeModuleStyles: String
        get() = sp.getString("home_module_styles", "") ?: ""
        set(value) = sp.edit().putString("home_module_styles", value).apply()

    /** 表现力底栏页签顺序（逗号分隔 DockItem.name；空 = 默认顺序）。 */
    var dockOrder: String
        get() = sp.getString("dock_order", "") ?: ""
        set(value) = sp.edit().putString("dock_order", value).apply()

    /** 表现力底栏已隐藏的页签（DockItem.name 集合；播客固定显示，不落盘）。 */
    var dockHidden: Set<String>
        get() = sp.getStringSet("dock_hidden", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("dock_hidden", value).apply()

    /** 表现力底栏独立搜索圆钮是否显示（默认显示）。 */
    var dockSearchVisible: Boolean
        get() = sp.getBoolean("dock_search_visible", true)
        set(value) = sp.edit().putBoolean("dock_search_visible", value).apply()

    var favorites: Set<String>
        get() = sp.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
        set(value) = sp.edit().putStringSet("favorites", value).apply()

    /** 用户添加的外部 RSS 源 URL（含 OPML 导入未匹配源），按添加顺序保存。 */
    var externalFeeds: List<String>
        get() = sp.getString("external_feeds", "")?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct()
            ?: emptyList()
        set(value) = sp.edit().putString("external_feeds", value.distinct().joinToString("\n")).apply()

    /** Apple 榜单已解析过的 appleId → RSS feedUrl 映射，用于重启后仍显示「已订阅」。 */
    var chartFeedMap: Map<String, String>
        get() = ChartParsing.decodeFeedMap(sp.getString("chart_feeds", "{}") ?: "{}")
        set(value) = sp.edit().putString("chart_feeds", ChartParsing.encodeFeedMap(value)).apply()

    /** 是否已完成为离线转写下载模型；空表示从未下载。 */
    var asrModelConfirmed: Boolean
        get() = sp.getBoolean("asr_model_confirmed", false)
        set(value) = sp.edit().putBoolean("asr_model_confirmed", value).apply()

    /** 自动跳过广告区间开关（默认关；与设置 → 播放 共用同一字段）。 */
    var skipAds: Boolean
        get() = sp.getBoolean("skip_ads", false)
        set(value) = sp.edit().putBoolean("skip_ads", value).apply()

    /** 跳过级别：ads / ads_promo（默认）/ all。 */
    var skipLevel: String
        get() = sp.getString("skip_level", "ads_promo") ?: "ads_promo"
        set(value) = sp.edit().putString("skip_level", value).apply()

    /** 单集广告手动修正（added / hidden）JSON，按单集 id 落盘。 */
    var adEditsJson: String
        get() = sp.getString("ad_edits", "") ?: ""
        set(value) = sp.edit().putString("ad_edits", value).apply()

    /** Gemini API Key 密文（AES-GCM，IV+密文 Base64）；旧版单密钥槽，继续作为 Gemini 的密钥槽兼容。 */
    var aiKeyCipher: String
        get() = sp.getString("ai_key_cipher", "") ?: ""
        set(value) = sp.edit().putString("ai_key_cipher", value).apply()

    /** 其他 AI 服务商的密钥密文表（providerId → AES-GCM 密文 Base64 的 JSON）；明文只进内存，不落盘。 */
    var aiProviderKeysCipher: String
        get() = sp.getString("ai_provider_keys_cipher", "") ?: ""
        set(value) = sp.edit().putString("ai_provider_keys_cipher", value).apply()

    /** 当前选用的 AI 服务商（gemini / openai / claude / deepseek / qwen / kimi / glm / doubao / ...）。 */
    var aiProvider: String
        get() = AiProviders.normalizeId(sp.getString("ai_provider", AiProviders.DEFAULT_ID))
        set(value) = sp.edit().putString("ai_provider", AiProviders.normalizeId(value)).apply()

    /** 当前服务商的模型（旧版只有 Gemini 模型，默认 gemini-2.5-flash）。 */
    var aiModel: String
        get() = sp.getString("ai_model", GeminiProtocol.DEFAULT_MODEL) ?: GeminiProtocol.DEFAULT_MODEL
        set(value) = sp.edit().putString("ai_model", value.trim().take(96)).apply()

    /** 各服务商分别记住的模型名（providerId → model JSON），切换服务商时恢复。 */
    var aiModelsJson: String
        get() = sp.getString("ai_models", "{}") ?: "{}"
        set(value) = sp.edit().putString("ai_models", value).apply()

    /** 自定义接口地址（按服务商分别保存，providerId → baseUrl JSON；空串使用服务商默认地址）。 */
    var aiBaseUrlsJson: String
        get() = sp.getString("ai_base_urls", "{}") ?: "{}"
        set(value) = sp.edit().putString("ai_base_urls", value).apply()

    /** AI 广告区间（按单集 id 落盘 JSON）。 */
    var aiAdsJson: String
        get() = sp.getString("ai_ads", "") ?: ""
        set(value) = sp.edit().putString("ai_ads", value).apply()

    /** AI 生成章节（按单集 id 落盘 JSON）。 */
    var aiChaptersJson: String
        get() = sp.getString("ai_chapters", "") ?: ""
        set(value) = sp.edit().putString("ai_chapters", value).apply()

    /** 摘录本（最多 500 条）JSON。 */
    var excerptsJson: String
        get() = sp.getString("excerpts", "[]") ?: "[]"
        set(value) = sp.edit().putString("excerpts", value).apply()

    /** 精听四步步进进度，按单集 id → 4 个布尔 JSON。 */
    var intensiveProgressJson: String
        get() = sp.getString("intensive_progress", "{}") ?: "{}"
        set(value) = sp.edit().putString("intensive_progress", value).apply()

    /** 精听四步栏是否收起（默认收起）。 */
    var intensiveCollapsed: Boolean
        get() = sp.getBoolean("intensive_collapsed", true)
        set(value) = sp.edit().putBoolean("intensive_collapsed", value).apply()

    /** 收听日志：按天累计时长、收听历史、听完与读过文字稿时间（JSON）。 */
    var listenLogJson: String
        get() = sp.getString("listen_log", "") ?: ""
        set(value) = sp.edit().putString("listen_log", value).apply()

    /** 本地导入音频列表 JSON（对应原型 S.locals）。 */
    var localFilesJson: String
        get() = sp.getString("local_files", "[]") ?: "[]"
        set(value) = sp.edit().putString("local_files", value).apply()

    /** 本集笔记（精听复述保存）JSON。 */
    var notesJson: String
        get() = sp.getString("notes", "[]") ?: "[]"
        set(value) = sp.edit().putString("notes", value).apply()

    /** 句子书签 JSON。 */
    var bookmarksJson: String
        get() = sp.getString("bookmarks", "[]") ?: "[]"
        set(value) = sp.edit().putString("bookmarks", value).apply()

    /** 播放队列（单集 id JSON 数组）。 */
    var queueJson: String
        get() = sp.getString("play_queue", "[]") ?: "[]"
        set(value) = sp.edit().putString("play_queue", value).apply()

    /** 收件箱已读单集 id JSON。 */
    var inboxReadJson: String
        get() = sp.getString("inbox_read", "[]") ?: "[]"
        set(value) = sp.edit().putString("inbox_read", value).apply()

    /** 收件箱已移除单集 id JSON。 */
    var inboxRemovedJson: String
        get() = sp.getString("inbox_removed", "[]") ?: "[]"
        set(value) = sp.edit().putString("inbox_removed", value).apply()

    /** 生词本 JSON。 */
    var vocabJson: String
        get() = sp.getString("vocab", "[]") ?: "[]"
        set(value) = sp.edit().putString("vocab", value).apply()

    // ---------- 应用更新（GitHub Releases）----------
    /** 启动/回前台时自动检查更新（24h 节流），默认开启。 */
    var updateAutoCheck: Boolean
        get() = sp.getBoolean("update_auto_check", true)
        set(value) = sp.edit().putBoolean("update_auto_check", value).apply()

    var updateLastCheckAt: Long
        get() = sp.getLong("update_last_check_at", 0L)
        set(value) = sp.edit().putLong("update_last_check_at", value).apply()

    /** 已提示过「发现新版本」的版本号，避免每次启动重复提示。 */
    var updateNotifiedVersion: String
        get() = sp.getString("update_notified_version", "") ?: ""
        set(value) = sp.edit().putString("update_notified_version", value).apply()

    /** 已下载待安装的更新包：版本 / 更新说明 / 本地 APK 路径（重启后恢复「安装更新」）。 */
    var updatePendingVersion: String
        get() = sp.getString("update_pending_version", "") ?: ""
        set(value) = sp.edit().putString("update_pending_version", value).apply()

    var updatePendingNotes: String
        get() = sp.getString("update_pending_notes", "") ?: ""
        set(value) = sp.edit().putString("update_pending_notes", value).apply()

    var updatePendingFile: String
        get() = sp.getString("update_pending_file", "") ?: ""
        set(value) = sp.edit().putString("update_pending_file", value).apply()

    fun loadProgress(): MutableMap<String, Long> {
        val result = HashMap<String, Long>()
        val raw = sp.getString("progress", null) ?: return result
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { key ->
                val value = obj.optLong(key, 0L)
                if (value > 0L) result[key] = value
            }
        }
        return result
    }

    fun saveProgress(progress: Map<String, Long>) {
        // 仅登记最新不可变快照；序列化与 SharedPreferences.apply 都在后台线程合并执行。
        synchronized(progressLock) { pendingProgress = progress }
        persistExecutor.execute { drainPendingProgress() }
    }

    private fun drainPendingProgress() {
        while (true) {
            val snapshot = synchronized(progressLock) {
                val p = pendingProgress
                pendingProgress = null
                p
            } ?: return
            runCatching {
                val obj = JSONObject()
                snapshot.forEach { (key, value) -> if (value > 0L) obj.put(key, value) }
                sp.edit().putString("progress", obj.toString()).apply()
            }
        }
    }
}
