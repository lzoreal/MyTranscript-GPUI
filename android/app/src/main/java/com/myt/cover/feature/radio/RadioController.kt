package com.myt.cover.feature.radio

import com.myt.cover.StartupTrace
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingProvider
import com.myt.cover.data.RadioNowPlayingRules
import com.myt.cover.data.RadioParsing
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioScheduleLoader
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import com.myt.cover.playback.IcyMetadataBus
import com.myt.cover.playback.PlaybackUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 电台筛选选项：value 为原始筛选值（ISO2 国家代码 / 小写语言名），count 为完整目录中的台数（用于排序）。 */
data class RadioFacet(
    val value: String,
    val count: Int,
)

/** 电台目录 / 收藏 / 官方节目单 / now_playing 状态。 */
data class RadioState(
    val stations: List<RadioStation> = emptyList(),
    val totalCount: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val fallback: Boolean = false,
    val favorites: List<RadioStation> = emptyList(),
    /** 用户自建电台（名称 + 直播流 URL，本地持久化）。 */
    val customStations: List<RadioStation> = emptyList(),
    val activeStation: RadioStation? = null,
    val scheduleStationId: String? = null,
    val schedule: RadioSchedule? = null,
    val scheduleLoading: Boolean = false,
    val scheduleError: String? = null,
    val scheduleFromCache: Boolean = false,
    val scheduleUnsupported: Boolean = false,
    val apiNowPlaying: RadioNowPlaying? = null,
    val icyNowPlaying: RadioNowPlaying? = null,
    /** 完整目录因系统内存压力被主动释放（见 [RadioController.trimMemory]）；回到电台页时按此标记自动重新加载。 */
    val catalogReleased: Boolean = false,
    /** 当前生效的国家代码筛选（空串 = 全部）。 */
    val countryCode: String = "",
    /** 当前生效的语言筛选（空串 = 全部；匹配目录 language 中的单个 token）。 */
    val language: String = "",
    /** 完整目录出现过的国家（按台数降序）。 */
    val countryFacets: List<RadioFacet> = emptyList(),
    /** 完整目录出现过的语言 token（按台数降序）。 */
    val languageFacets: List<RadioFacet> = emptyList(),
)

interface RadioPrefs {
    var radioFavoritesJson: String
    var radioCustomStationsJson: String
}

interface RadioGateway {
    suspend fun fetchStations(category: String, force: Boolean): Pair<List<RadioStation>, Boolean>
    /** 进入电台页时做一次版本/增量更新检查；没有更新返回 null。 */
    suspend fun checkCatalogUpdates(): List<RadioStation>? = null
    suspend fun fetchSchedule(station: RadioStation, nowMs: Long, force: Boolean): RadioScheduleResult
    suspend fun fetchNowPlaying(station: RadioStation): RadioNowPlaying?
    /** 释放网关层可重建的目录内存缓存；默认空实现（单测假实现无需关心）。 */
    fun clearMemory() {}
}

/** 直播电台控制器：目录加载、收藏、节目单与正在播放轮询。 */
class RadioController(
    private val scope: CoroutineScope,
    private val gateway: RadioGateway,
    private val prefs: RadioPrefs,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val toast: (String) -> Unit,
    private val onChange: (RadioState) -> Unit,
    initial: RadioState = RadioState(),
    private val now: () -> Long = System::currentTimeMillis,
    private val pollMs: Long = RADIO_NOW_PLAYING_POLL_MS,
) {
    var state: RadioState = initial
        private set

    private data class FilterKey(
        val category: String,
        val countryCode: String,
        val language: String,
    )

    private var loadedKey: FilterKey? = null
    private var catalogStations: List<RadioStation> = emptyList()
    private var canonicalIdByOldId: Map<String, String> = emptyMap()
    private val categoryCache = HashMap<FilterKey, List<RadioStation>>()
    private var requestedCategory: String = "all"
    private var requestedCountryCode: String = ""
    private var requestedLanguage: String = ""
    private var lastIcyRaw: String? = null
    private var radioJob: Job? = null
    private var filterJob: Job? = null
    private var nowPlayingJob: Job? = null
    private var updateCheckJob: Job? = null
    private var lastUpdateCheckAt: Long = 0L

    private val scheduleLoader = RadioScheduleLoader(
        scope = scope,
        fetch = { station, nowMs, force -> gateway.fetchSchedule(station, nowMs, force) },
        onChange = { schedule ->
            emit(
                state.copy(
                    scheduleStationId = schedule.stationId,
                    schedule = schedule.schedule,
                    scheduleLoading = schedule.loading,
                    scheduleError = schedule.error,
                    scheduleFromCache = schedule.fromCache,
                    scheduleUnsupported = schedule.unsupported,
                )
            )
        },
        now = now,
    )

    private fun emit(next: RadioState) {
        state = next
        onChange(next)
    }

    fun restoreFavorites(favorites: List<RadioStation>) {
        emit(state.copy(favorites = favorites))
        if (catalogStations.isNotEmpty()) migrateFavorites(catalogStations)
    }

    /** 完整目录加载/增量更新后重建 old stationuuid → 去重 survivor id 的索引。 */
    private fun rebuildIdIndex(stations: List<RadioStation>) {
        val index = HashMap<String, String>(stations.size * 2)
        for (s in stations) {
            if (s.id.isNotBlank()) index[s.id] = s.id
            for (old in s.legacyIds) if (old.isNotBlank()) index[old] = s.id
        }
        canonicalIdByOldId = index
    }

    private fun canonicalId(id: String): String = canonicalIdByOldId[id] ?: id

    /** P2 去重后被合并掉的旧收藏迁移到 survivor，并把合并后的收藏列表写回本地。 */
    private fun migrateFavorites(stations: List<RadioStation>) {
        if (state.favorites.isEmpty()) return
        val byId = HashMap<String, RadioStation>(stations.size)
        val byLegacy = HashMap<String, RadioStation>()
        for (s in stations) {
            byId[s.id] = s
            for (old in s.legacyIds) byLegacy[old] = s
        }
        var changed = false
        val seen = HashSet<String>()
        val next = ArrayList<RadioStation>(state.favorites.size)
        for (fav in state.favorites) {
            val replacement = byId[fav.id] ?: byLegacy[fav.id]
            val migrated = replacement ?: fav
            if (migrated.id != fav.id) changed = true
            if (seen.add(migrated.id)) next.add(migrated) else changed = true
        }
        if (changed) {
            prefs.radioFavoritesJson = RadioParsing.encodeStations(next)
            emit(state.copy(favorites = next))
        }
    }

    /** 冷启动恢复用户自建电台（按持久化顺序展示）。 */
    fun restoreCustom(stations: List<RadioStation>) {
        emit(state.copy(customStations = stations))
    }

    /** 搜索用快照：已加载目录 + 自建台；目录未加载时至少能搜到自建台。 */
    fun catalogSnapshot(): List<RadioStation> =
        if (catalogStations.isNotEmpty()) catalogStations + state.customStations
        else state.stations + state.customStations

    /** 校验并添加一个自建电台；失败给出原因并返回 false。 */
    fun addCustomStation(rawName: String, rawUrl: String): Boolean {
        val name = rawName.trim()
        val url = rawUrl.trim()
        val err = when {
            name.isEmpty() -> "请输入电台名称"
            url.isEmpty() -> "请输入直播流地址"
            RadioParsing.homepageUrl(url) == null -> "直播流地址需以 http:// 或 https:// 开头"
            state.customStations.any { it.url == url } -> "这个地址已在「我的电台」里"
            else -> null
        }
        if (err != null) {
            toast(err)
            return false
        }
        val id = "custom:" + now().toString(36) + ":" + Integer.toHexString(url.hashCode())
        val lower = url.lowercase()
        val station = RadioStation(
            id = id,
            name = name,
            url = url,
            tags = "我的电台",
            codec = if (".m3u8" in lower) "HLS" else "",
            builtin = false,
        )
        val next = state.customStations + station
        prefs.radioCustomStationsJson = RadioParsing.encodeStations(next)
        emit(state.copy(customStations = next))
        toast("已添加电台：$name")
        return true
    }

    /** 移除自建电台，同时清理收藏里对应的旧条目，避免收藏页留下死入口。 */
    fun removeCustomStation(stationId: String) {
        val target = state.customStations.firstOrNull { it.id == stationId } ?: return
        val next = state.customStations.filterNot { it.id == stationId }
        prefs.radioCustomStationsJson = RadioParsing.encodeStations(next)
        val nextFavs = state.favorites.filterNot { it.id == stationId }
        if (nextFavs.size != state.favorites.size) {
            prefs.radioFavoritesJson = RadioParsing.encodeStations(nextFavs)
        }
        emit(state.copy(customStations = next, favorites = nextFavs))
        toast("已移除电台：${target.name}")
    }

    fun mediaId(station: RadioStation): String = "radio:${station.id}"

    fun liveStation(): RadioStation? = state.activeStation

    fun isFavorite(stationId: String): Boolean {
        val cid = canonicalId(stationId)
        return state.favorites.any { fav ->
            fav.id == cid || fav.id == stationId || fav.legacyIds.contains(cid) ||
                fav.legacyIds.contains(stationId) || canonicalId(fav.id) == cid
        }
    }

    fun load(category: String = "all", force: Boolean = false) {
        if (category == "fav") return
        StartupTrace.mark("radio.load($category)")
        requestedCategory = category
        if (!force && catalogStations.isNotEmpty()) checkCatalogUpdatesInBackground()
        if (force) {
            updateCheckJob?.cancel()
            updateCheckJob = null
            filterJob?.cancel()
            filterJob = null
        }
        val key = FilterKey(category, requestedCountryCode, requestedLanguage)
        if (!force && loadedKey == key && catalogStations.isNotEmpty()) {
            if (filterJob?.isActive == true) {
                filterJob?.cancel()
                filterJob = null
            }
            return
        }
        // 目录只完整加载一次；分类 / 国家 / 语言切换在已加载的完整目录上后台过滤并缓存，绝不在主线程扫描 37k 条目。
        if (!force && catalogStations.isNotEmpty()) {
            categoryCache[key]?.let { cached ->
                filterJob?.cancel()
                filterJob = null
                loadedKey = key
                emit(
                    state.copy(
                        stations = cached,
                        totalCount = catalogStations.size,
                        loading = false,
                        error = null,
                    )
                )
                return
            }
            filterJob?.cancel()
            filterJob = scope.launch {
                val stations = computeFilter(catalogStations, key)
                if (!isCurrentFilterKey(key)) return@launch
                categoryCache[key] = stations
                loadedKey = key
                emit(
                    state.copy(
                        stations = stations,
                        totalCount = catalogStations.size,
                        loading = false,
                        error = null,
                    )
                )
            }
            return
        }
        // 首次全量加载进行中时切分类：不取消当前任务、不再启动第二个阻塞解析，完成后按最新分类过滤输出；
// 显式 force（下拉刷新）则取消旧任务并用最新 force 重新发起，不能被旧任务吞掉。
        if (radioJob?.isActive == true) {
            if (!force) return
            radioJob?.cancel()
            radioJob = null
        }
        emit(state.copy(loading = true, error = null, catalogReleased = false))
        lateinit var job: Job
        job = scope.launch {
            val result = runRadio { gateway.fetchStations("all", force) }
            if (radioJob !== job) return@launch
            result.onSuccess { (stations, fallback) ->
                StartupTrace.mark("radio.catalogReady(n=${stations.size},fb=$fallback)")
                // 先把筛选选项与目录准备好再发布完整目录：期间 setFilter / load 只记录最新请求，不会对旧目录启动过滤。
                val facets = computeFacets(stations)
                if (radioJob !== job) return@launch
                filterJob?.cancel()
                filterJob = null
                catalogStations = stations
                rebuildIdIndex(stations)
                migrateFavorites(stations)
                categoryCache.clear()
                // 先发布筛选选项与总数：随后若用户在过滤期间切换筛选，新过滤任务的状态副本也能带上新选项。
                emit(
                    state.copy(
                        totalCount = stations.size,
                        countryCode = requestedCountryCode,
                        language = requestedLanguage,
                        countryFacets = facets.first,
                        languageFacets = facets.second,
                    )
                )
                val key = FilterKey(requestedCategory, requestedCountryCode, requestedLanguage)
                val finalStations = computeFilter(stations, key)
                if (radioJob !== job) return@launch
                val latest = FilterKey(requestedCategory, requestedCountryCode, requestedLanguage)
                if (latest != key) {
                    // 过滤期间分类 / 筛选被切换：交给随后启动的过滤任务输出，避免旧结果覆盖新选择。
                    return@launch
                }
                categoryCache[key] = finalStations
                loadedKey = key
                emit(
                    state.copy(
                        stations = finalStations,
                        totalCount = stations.size,
                        fallback = fallback,
                        error = null,
                        countryCode = key.countryCode,
                        language = key.language,
                        countryFacets = facets.first,
                        languageFacets = facets.second,
                    )
                )
            }.onFailure { error ->
                emit(state.copy(error = error.message ?: error.javaClass.simpleName))
            }
            emit(state.copy(loading = false))
        }
        radioJob = job
    }

    /**
     * 切换国家 / 语言筛选（空串 = 全部）。完整目录已加载时在 IO 线程扫描并按组合缓存；
     * 目录尚未就绪时只记录选择，首次目录到达后按最新筛选输出。
     */
    fun setFilter(countryCode: String, language: String) {
        val nextCountry = countryCode.trim().uppercase()
        val nextLanguage = language.trim().lowercase()
        if (nextCountry == requestedCountryCode && nextLanguage == requestedLanguage) return
        requestedCountryCode = nextCountry
        requestedLanguage = nextLanguage
        emit(state.copy(countryCode = nextCountry, language = nextLanguage))
        if (catalogStations.isEmpty()) {
            loadedKey = null
            return
        }
        val key = FilterKey(requestedCategory, nextCountry, nextLanguage)
        categoryCache[key]?.let { cached ->
            filterJob?.cancel()
            filterJob = null
            loadedKey = key
            emit(
                state.copy(
                    stations = cached,
                    totalCount = catalogStations.size,
                    loading = false,
                    error = null,
                )
            )
            return
        }
        filterJob?.cancel()
        filterJob = scope.launch {
            val stations = computeFilter(catalogStations, key)
            if (!isCurrentFilterKey(key)) return@launch
            categoryCache[key] = stations
            loadedKey = key
            emit(
                state.copy(
                    stations = stations,
                    totalCount = catalogStations.size,
                    loading = false,
                    error = null,
                )
            )
        }
    }

    /** 当前请求的分类 / 国家 / 语言是否仍是 [key]，防止迟到的过滤结果覆盖新选择。 */
    private fun isCurrentFilterKey(key: FilterKey): Boolean =
        requestedCategory == key.category &&
            requestedCountryCode == key.countryCode &&
            requestedLanguage == key.language

    /** 每次打开电台页触发轻量版本检查：远端版本未变只读几 KB，变化时走增量链并静默刷新列表。 */
    private fun checkCatalogUpdatesInBackground() {
        if (catalogStations.isEmpty()) return
        if (updateCheckJob?.isActive == true) return
        val now = System.currentTimeMillis()
        if (now - lastUpdateCheckAt in 0 until UPDATE_CHECK_MIN_INTERVAL_MS) return
        lastUpdateCheckAt = now
        lateinit var job: Job
        job = scope.launch {
            val updated = runRadio { gateway.checkCatalogUpdates() }.getOrNull() ?: return@launch
            if (updated.isEmpty()) return@launch
            if (updateCheckJob !== job) return@launch
            val facets = computeFacets(updated)
            if (updateCheckJob !== job) return@launch
            filterJob?.cancel()
            filterJob = null
            catalogStations = updated
            rebuildIdIndex(updated)
            migrateFavorites(updated)
            categoryCache.clear()
            emit(
                state.copy(
                    totalCount = updated.size,
                    fallback = false,
                    error = null,
                    countryCode = requestedCountryCode,
                    language = requestedLanguage,
                    countryFacets = facets.first,
                    languageFacets = facets.second,
                )
            )
            val key = FilterKey(requestedCategory, requestedCountryCode, requestedLanguage)
            val finalStations = computeFilter(updated, key)
            if (updateCheckJob !== job) return@launch
            if (!isCurrentFilterKey(key)) return@launch
            categoryCache[key] = finalStations
            loadedKey = key
            emit(
                state.copy(
                    stations = finalStations,
                    totalCount = updated.size,
                    fallback = false,
                    error = null,
                    countryCode = key.countryCode,
                    language = key.language,
                    countryFacets = facets.first,
                    languageFacets = facets.second,
                )
            )
        }
        updateCheckJob = job
    }

    /** 统一网络调用边界：取消异常原样上抛，只有真实失败才进入错误/空结果分支。 */
    private suspend fun <T> runRadio(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private suspend fun computeFilter(stations: List<RadioStation>, key: FilterKey): List<RadioStation> {
        if (key.category == "all" && key.countryCode.isEmpty() && key.language.isEmpty()) return stations
        return withContext(io) {
            val out = ArrayList<RadioStation>((stations.size / 6).coerceAtLeast(16))
            for (i in stations.indices) {
                if ((i and 1023) == 0) currentCoroutineContext().ensureActive()
                val station = stations[i]
                if (key.category != "all" && !station.matches(key.category)) continue
                if (key.countryCode.isNotEmpty() &&
                    !station.countryCode.trim().equals(key.countryCode, ignoreCase = true)
                ) continue
                if (key.language.isNotEmpty() && !stationHasLanguage(station.language, key.language)) continue
                out.add(station)
            }
            out
        }
    }

    private fun stationHasLanguage(raw: String, want: String): Boolean {
        if (raw.isBlank()) return false
        var start = 0
        while (start <= raw.length) {
            val comma = raw.indexOf(',', start)
            val end = if (comma < 0) raw.length else comma
            if (raw.substring(start, end).trim().equals(want, ignoreCase = true)) return true
            if (comma < 0) break
            start = comma + 1
        }
        return false
    }

    /** 统计完整目录的国家 / 语言分布；只用于筛选选项与排序，台数统计在 IO 线程完成。 */
    private suspend fun computeFacets(
        stations: List<RadioStation>,
    ): Pair<List<RadioFacet>, List<RadioFacet>> = withContext(io) {
        val countryCounts = HashMap<String, Int>(256)
        val languageCounts = HashMap<String, Int>(512)
        for (i in stations.indices) {
            if ((i and 1023) == 0) currentCoroutineContext().ensureActive()
            val station = stations[i]
            val code = station.countryCode.trim().uppercase()
            if (code.isNotEmpty()) countryCounts[code] = (countryCounts[code] ?: 0) + 1
            if (station.language.isNotBlank()) {
                val seen = HashSet<String>(4)
                for (token in station.language.split(',')) {
                    val lang = token.trim().lowercase()
                    if (lang.isNotEmpty() && seen.add(lang)) {
                        languageCounts[lang] = (languageCounts[lang] ?: 0) + 1
                    }
                }
            }
        }
        fun ordered(counts: Map<String, Int>): List<RadioFacet> =
            counts.map { RadioFacet(it.key, it.value) }
                .sortedWith(compareByDescending<RadioFacet> { it.count }.thenBy { it.value })
        ordered(countryCounts) to ordered(languageCounts)
    }

    fun loadSchedule(station: RadioStation, force: Boolean = false) {
        scheduleLoader.load(station, force)
    }

    fun toggleFavorite(station: RadioStation) {
        val cid = canonicalId(station.id)
        val match = state.favorites.firstOrNull { fav ->
            fav.id == cid || fav.id == station.id || fav.legacyIds.contains(cid) ||
                station.legacyIds.contains(fav.id) || canonicalId(fav.id) == cid
        }
        val exists = match != null
        val next = if (exists) state.favorites.filterNot { it === match } else state.favorites + station
        prefs.radioFavoritesJson = RadioParsing.encodeStations(next)
        emit(state.copy(favorites = next))
        toast(if (exists) "已取消收藏电台" else "已收藏电台：${station.name}")
    }

    fun nowPlayingFor(station: RadioStation): RadioNowPlaying? {
        if (state.activeStation?.id != station.id) return null
        return RadioNowPlayingRules.merge(state.apiNowPlaying, state.icyNowPlaying?.takeIf { it.stationId == station.id })
    }

    /** 切到某直播台时调用：记录活动台并启动台方 now_playing 轮询。 */
    fun activate(station: RadioStation) {
        nowPlayingJob?.cancel()
        nowPlayingJob = null
        lastIcyRaw = null
        emit(state.copy(activeStation = station, apiNowPlaying = null, icyNowPlaying = null))
        if (!RadioNowPlayingRules.supports(station)) return
        val intervalMs = RadioNowPlayingRules.pollIntervalMs(station) ?: pollMs
        nowPlayingJob = scope.launch {
            while (isActive && state.activeStation?.id == station.id) {
                val fetched = runRadio {
                    withContext(io) { gateway.fetchNowPlaying(station) }
                }.getOrNull()
                if (state.activeStation?.id != station.id) return@launch
                // 同一首歌重复轮询只更新标题/封面等元数据，不重置歌词时间基准；换歌才换锚点。
                if (fetched != null) {
                    emit(state.copy(apiNowPlaying = RadioNowPlayingRules.withAnchor(state.apiNowPlaying, fetched)))
                }
                delay(intervalMs)
            }
        }
    }

    /** 切回单集/视频时清空活动台与轮询；节目单状态保留。 */
    fun stopSession() {
        lastIcyRaw = null
        nowPlayingJob?.cancel()
        nowPlayingJob = null
        if (
            state.activeStation != null || state.apiNowPlaying != null || state.icyNowPlaying != null
        ) {
            emit(state.copy(activeStation = null, apiNowPlaying = null, icyNowPlaying = null))
        }
    }

    /** ICY StreamTitle 解析结果只在标题真正变化时更新，避免跟随 500ms tick 触发重组。 */
    fun syncIcyMetadata(playback: PlaybackUiState, old: PlaybackUiState) {
        val live = state.activeStation
        if (live == null || playback.currentMediaId != mediaId(live)) {
            if (state.icyNowPlaying != null) emit(state.copy(icyNowPlaying = null))
            lastIcyRaw = null
            return
        }
        val id = playback.currentMediaId
        val raw = IcyMetadataBus.title?.takeIf { IcyMetadataBus.mediaId == id }
        if (raw == lastIcyRaw) {
            if (raw == null && old.currentMediaId != id && state.icyNowPlaying != null) {
                emit(state.copy(icyNowPlaying = null))
            }
            return
        }
        lastIcyRaw = raw
        val parsed = if (raw != null) RadioNowPlayingRules.fromIcy(live, raw, now()) else null
        val anchored = RadioNowPlayingRules.withAnchor(state.icyNowPlaying, parsed)
        if (anchored != state.icyNowPlaying) emit(state.copy(icyNowPlaying = anchored))
    }

    fun cancelAll() {
        radioJob?.cancel()
        radioJob = null
        filterJob?.cancel()
        filterJob = null
        nowPlayingJob?.cancel()
        nowPlayingJob = null
        scheduleLoader.cancel()
    }

    /**
     * 系统内存压力 / 退后台时释放完整目录（3.8 万台，堆上约 20MB）：收藏、自建台、活动台与节目单保留。
     *
     * - [keepPlayingCatalog] 为 true（正常退后台 UI_HIDDEN）且正在播电台时保留目录，回到前台即用；
     * - 释放后置 [RadioState.catalogReleased]，回到电台页时由宿主按标记重新 `load()`（从磁盘缓存重建，不联网）。
     */
    fun trimMemory(keepPlayingCatalog: Boolean = true) {
        runCatching { gateway.clearMemory() }
        if (keepPlayingCatalog && state.activeStation != null) return
        radioJob?.cancel()
        radioJob = null
        filterJob?.cancel()
        filterJob = null
        if (catalogStations.isEmpty() && categoryCache.isEmpty() && state.stations.isEmpty()) return
        StartupTrace.mark("radio.trim.release(keepPlaying=$keepPlayingCatalog)")
        catalogStations = emptyList()
        categoryCache.clear()
        loadedKey = null
        requestedCategory = "all"
        emit(
            state.copy(
                stations = emptyList(),
                totalCount = 0,
                loading = false,
                error = null,
                fallback = false,
                catalogReleased = true,
            )
        )
    }

    companion object {
        const val RADIO_NOW_PLAYING_POLL_MS = 30_000L
        private const val UPDATE_CHECK_MIN_INTERVAL_MS = 3_000L
    }
}