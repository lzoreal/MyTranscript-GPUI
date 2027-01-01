package com.myt.cover.feature.charts

import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.OnlinePodcastHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Apple Podcasts 公开 RSS 榜单状态。 */
data class ChartsState(
    val entries: List<ChartEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val region: String = "中国大陆",
    val tab: String = "总榜",
    val subscribingId: String? = null,
    val feedMap: Map<String, String> = emptyMap(),
    /** 发现页在线搜索（Apple Podcasts 公开目录）。 */
    val onlineQuery: String = "",
    val onlineHits: List<OnlinePodcastHit> = emptyList(),
    val onlineLoading: Boolean = false,
    val onlineError: String? = null,
    val onlineSubscribingKey: String? = null,
)

interface ChartsPrefs {
    var chartFeedMap: Map<String, String>
}

/** 榜单平台端口：Apple 榜单/搜索/封面网络能力。 */
interface ChartsGateway {
    suspend fun fetch(region: String, tab: String, force: Boolean): List<ChartEntry>
    suspend fun lookupFeedUrl(appleId: String): String
    suspend fun searchOnline(term: String): List<OnlinePodcastHit>
    suspend fun artwork(url: String): ImageBitmap?
    /** 系统内存压力回调；默认无操作，平台网关可释放内存位图缓存。 */
    fun trimMemory() {}
}

/**
 * Apple Podcasts 榜单控制器：地区/分类切换、订阅查询与 RSS 注册。
 * 订阅动作通过 isRegisteredFeed / registerFeed 回调外部 RSS 域，避免控制器互依。
 */
class ChartsController(
    private val scope: CoroutineScope,
    private val gateway: ChartsGateway,
    private val prefs: ChartsPrefs,
    private val isRegisteredFeed: (String) -> Boolean,
    private val registerFeed: (String) -> Boolean,
    private val hasSubscribedShowNamed: (String) -> Boolean,
    private val toast: (String) -> Unit,
    private val onChange: (ChartsState) -> Unit,
    initial: ChartsState = ChartsState(),
) {
    var state: ChartsState = initial
        private set
    private var chartJob: Job? = null
    private var onlineJob: Job? = null

    private fun emit(next: ChartsState) {
        state = next
        onChange(next)
    }

    /** 启动 IO 阶段解码偏好后贴入已命中过的 Apple ID → RSS 映射。 */
    fun restore(feedMap: Map<String, String>) {
        emit(state.copy(feedMap = feedMap))
    }

    /** 加载所选地区/分类榜单；结果保留在内存，再次打开面板无需重复请求。 */
    fun loadChart(region: String = state.region, tab: String = state.tab, force: Boolean = false) {
        if (!force && region == state.region && tab == state.tab && state.entries.isNotEmpty() && state.error == null) return
        emit(state.copy(region = region, tab = tab, loading = true, error = null))
        chartJob?.cancel()
        chartJob = scope.launch {
            val result = runCatching { gateway.fetch(region, tab, force) }
            result.onSuccess { entries ->
                emit(state.copy(entries = entries, loading = false, error = if (entries.isEmpty()) "榜单返回为空" else null))
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                emit(
                    state.copy(
                        loading = false,
                        entries = emptyList(),
                        error = error.message ?: error.javaClass.simpleName,
                    )
                )
            }
        }
    }

    fun selectChartRegion(region: String) {
        // 对齐 Windows 桌面端：切换地区回到总榜（disc_cat 清零）。
        if (region != state.region) loadChart(region = region, tab = "总榜")
    }

    fun selectChartTab(tab: String) {
        if (tab != state.tab) loadChart(region = state.region, tab = tab)
    }

    /** 榜单条目是否已订阅：按 RSS 地址或已载入的外部节目同名判断。 */
    fun isChartSubscribed(entry: ChartEntry): Boolean {
        val feed = state.feedMap[entry.appleId]
        if (feed != null && isRegisteredFeed(feed)) return true
        return hasSubscribedShowNamed(entry.name)
    }

    /** 榜单订阅：先用 Apple lookup 取 RSS feedUrl，再走现有外部 RSS 流水线（载入后自动订阅）。 */
    fun subscribeChartEntry(entry: ChartEntry) {
        if (state.subscribingId != null) return
        val known = state.feedMap[entry.appleId]
        if (known != null && isRegisteredFeed(known)) {
            toast("已订阅：${entry.name}")
            return
        }
        emit(state.copy(subscribingId = entry.appleId))
        scope.launch {
            // 榜单批量 lookup 已补到 RSS 时直接用，免二次查询（对齐 Windows 榜单行 feed）。
            val knownFeed = entry.feed.trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }
            val result = if (knownFeed != null) Result.success(knownFeed) else runCatching { gateway.lookupFeedUrl(entry.appleId) }
            val feed = result.getOrNull().orEmpty()
            emit(state.copy(subscribingId = null))
            if (feed.isBlank()) {
                toast(if (result.isFailure) "查询 RSS 失败：${result.exceptionOrNull()?.message ?: "网络错误"}" else "未找到该节目的 RSS 地址")
                return@launch
            }
            val normalized = runCatching { com.myt.cover.data.ExternalFeedMapper.normalizeUrl(feed) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: feed
            val nextMap = state.feedMap + (entry.appleId to normalized)
            prefs.chartFeedMap = nextMap
            emit(state.copy(feedMap = nextMap))
            if (!registerFeed(normalized)) {
                toast("已在订阅列表：${entry.name}")
            } else {
                toast("已订阅：${entry.name}")
            }
        }
    }

    /** 在线搜索：真正走 Apple Podcasts Search API；同词重复点击也允许刷新。 */
    fun searchOnline(term: String) {
        val q = term.trim()
        if (q.isEmpty()) {
            toast("先输入关键词")
            return
        }
        emit(state.copy(onlineQuery = q, onlineLoading = true, onlineError = null))
        onlineJob?.cancel()
        onlineJob = scope.launch {
            val result = runCatching { gateway.searchOnline(q) }
            result.onSuccess { hits ->
                emit(state.copy(onlineHits = hits, onlineLoading = false, onlineError = null))
            }.onFailure { error ->
                if (error is CancellationException) return@onFailure
                emit(
                    state.copy(
                        onlineHits = emptyList(),
                        onlineLoading = false,
                        onlineError = error.message ?: error.javaClass.simpleName,
                    )
                )
            }
        }
    }

    fun isOnlineHitSubscribed(hit: OnlinePodcastHit): Boolean {
        if (isRegisteredFeed(hit.feedUrl)) return true
        return hasSubscribedShowNamed(hit.name)
    }

    /** 在线搜索命中直接带 feedUrl：规范化后走现有外部 RSS 流水线（加载后自动订阅）。 */
    fun subscribeOnlineHit(hit: OnlinePodcastHit) {
        if (state.onlineSubscribingKey != null) return
        val feed = hit.feedUrl.trim()
        if (!feed.startsWith("http")) {
            toast("这个结果没有 feed 地址")
            return
        }
        if (isRegisteredFeed(feed)) {
            toast("已订阅：${hit.name}")
            return
        }
        emit(state.copy(onlineSubscribingKey = feed))
        scope.launch {
            val normalized = runCatching { com.myt.cover.data.ExternalFeedMapper.normalizeUrl(feed) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: feed
            val added = registerFeed(normalized)
            emit(state.copy(onlineSubscribingKey = null))
            toast(if (added) "已订阅：${hit.name}" else "已在订阅列表：${hit.name}")
        }
    }

    suspend fun artwork(url: String): ImageBitmap? = gateway.artwork(url)

    /** 系统内存压力：交给网关释放可重建的内存缓存。 */
    fun trimMemory() = gateway.trimMemory()

    fun cancel() {
        chartJob?.cancel()
        chartJob = null
        onlineJob?.cancel()
        onlineJob = null
    }
}