package com.myt.cover.feature.charts

import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.data.ChartEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Apple Podcasts 公开 RSS 榜单状态。 */
data class ChartsState(
    val entries: List<ChartEntry> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val region: String = "美国",
    val tab: String = "总榜",
    val subscribingId: String? = null,
    val feedMap: Map<String, String> = emptyMap(),
)

interface ChartsPrefs {
    var chartFeedMap: Map<String, String>
}

/** 榜单平台端口：Apple 榜单/搜索/封面网络能力。 */
interface ChartsGateway {
    suspend fun fetch(region: String, tab: String, force: Boolean): List<ChartEntry>
    suspend fun lookupFeedUrl(appleId: String): String
    suspend fun artwork(url: String): ImageBitmap?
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
        if (region != state.region) loadChart(region = region, tab = state.tab)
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
            val result = runCatching { gateway.lookupFeedUrl(entry.appleId) }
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

    suspend fun artwork(url: String): ImageBitmap? = gateway.artwork(url)

    fun cancel() {
        chartJob?.cancel()
        chartJob = null
    }
}