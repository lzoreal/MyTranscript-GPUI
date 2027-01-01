package com.myt.cover.feature.audiosources

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.myt.cover.data.AudioPluginEngine
import com.myt.cover.data.AudioTrack
import com.myt.cover.data.AudioWork
import com.myt.cover.data.InstalledPlugin
import com.myt.cover.plugin.PluginPlatformAudio
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 音源页网络状态机：并发搜索已启用音源、作品详情音轨加载、过期请求丢弃。
 * 播放与合成条目注册仍在 AppViewModel；本类只负责请求与可观察加载态。
 */
class AudioSourcesController(
    private val scope: CoroutineScope,
    private val pluginsProvider: () -> List<InstalledPlugin>,
    private val onPlayWork: (InstalledPlugin, AudioWork) -> Unit,
    private val onPlayTrack: (InstalledPlugin, AudioWork, AudioTrack) -> Unit,
    private val onToast: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val contextProvider: () -> android.content.Context = { error("插件平台上下文未注入") },
) {
    var loading by mutableStateOf(false)
        private set
    var searched by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var works by mutableStateOf<List<AudioWork>>(emptyList())
        private set

    var detailWork by mutableStateOf<AudioWork?>(null)
        private set
    var detailTracks by mutableStateOf<List<AudioTrack>>(emptyList())
        private set
    var detailLoading by mutableStateOf(false)
        private set
    var detailError by mutableStateOf<String?>(null)
        private set

    private var searchGen = 0
    private var detailGen = 0

    fun clearSearch() {
        searchGen += 1
        loading = false
        searched = false
        error = null
        works = emptyList()
        closeDetail()
    }

    fun search(query: String, pluginFilter: String, mediaFilter: String) {
        val q = query.trim()
        searchGen += 1
        val gen = searchGen
        closeDetail()
        error = null
        if (q.isEmpty()) {
            loading = false
            searched = false
            works = emptyList()
            return
        }
        val plugins = pluginsProvider().filter { p ->
            val spec = p.audioSource ?: return@filter false
            (pluginFilter.isEmpty() || pluginFilter == p.id) &&
                (mediaFilter.isEmpty() || mediaFilter == spec.media)
        }
        searched = true
        if (plugins.isEmpty()) {
            loading = false
            works = emptyList()
            error = "没有可用的音源插件"
            return
        }
        loading = true
        works = emptyList()
        scope.launch {
            val result = withContext(io) {
                coroutineScope {
                    plugins.map { plugin ->
                        async {
                            plugin to runCatching {
                                if (PluginPlatformAudio.isPlatform(plugin)) {
                                    PluginPlatformAudio.search(plugin.id, q)
                                } else {
                                    AudioPluginEngine.search(plugin, q)
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
            if (gen != searchGen) return@launch
            val merged = ArrayList<AudioWork>()
            val failures = ArrayList<String>()
            for ((plugin, res) in result) {
                res.onSuccess { merged.addAll(it) }
                res.onFailure { failures.add("${plugin.name}：${audioErrorText(it)}") }
            }
            works = merged
            error = if (failures.isEmpty()) null else {
                if (merged.isEmpty()) failures.joinToString("；")
                else "部分音源失败：" + failures.joinToString("；")
            }
            loading = false
        }
    }

    fun closeDetail() {
        detailGen += 1
        detailWork = null
        detailTracks = emptyList()
        detailLoading = false
        detailError = null
    }

    /** 打开作品：没有详情接口且能直出音频时直接播；否则拉详情音轨。 */
    fun openWork(pluginId: String, workId: String) {
        val plugin = pluginsProvider().firstOrNull { it.id == pluginId }
        val work = works.firstOrNull { it.pluginId == pluginId && it.id == workId }
        if (plugin == null || work == null) {
            onToast("找不到对应的音源")
            return
        }
        val spec = plugin.audioSource
        if (spec?.detail == null) {
            if (work.stream.isNotBlank()) onPlayWork(plugin, work)
            else onToast("该音源没有返回可播放地址")
            return
        }
        detailGen += 1
        val gen = detailGen
        detailWork = work
        detailTracks = emptyList()
        detailError = null
        detailLoading = true
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    if (PluginPlatformAudio.isPlatform(plugin)) {
                        PluginPlatformAudio.detail(plugin.id, work)
                    } else {
                        AudioPluginEngine.detail(plugin, work)
                    }
                }
            }
            if (gen != detailGen) return@launch
            detailLoading = false
            res.onSuccess { tracks ->
                detailTracks = tracks
                if (tracks.isEmpty()) detailError = "没有找到可播放的音轨"
            }.onFailure {
                detailError = audioErrorText(it)
            }
        }
    }

    fun playTrack(pluginId: String, workId: String, trackId: String) {
        val plugin = pluginsProvider().firstOrNull { it.id == pluginId }
        val work = detailWork?.takeIf { it.pluginId == pluginId && it.id == workId }
            ?: works.firstOrNull { it.pluginId == pluginId && it.id == workId }
        val track = detailTracks.firstOrNull { it.pluginId == pluginId && it.workId == workId && it.id == trackId }
        if (plugin == null || work == null || track == null) {
            onToast("找不到对应的音轨")
            return
        }
        if (!PluginPlatformAudio.isPlatform(plugin)) {
            onPlayTrack(plugin, work, track)
            return
        }
        scope.launch {
            val res = withContext(io) {
                runCatching {
                    track.copy(stream = PluginPlatformAudio.resolveStream(contextProvider(), plugin.id, work, track))
                }
            }
            res.onSuccess { resolved -> onPlayTrack(plugin, work, resolved) }
                .onFailure { onToast(audioErrorText(it)) }
        }
    }
}

/** 网络异常统一收口为可读文案；协议 / HTTP 错误保留原文。 */
private fun audioErrorText(t: Throwable): String {
    val m = t.message.orEmpty().trim()
    return when {
        m.startsWith("HTTP ") -> m
        m.startsWith("该音源") || m.startsWith("音源") -> m
        else -> "网络请求失败"
    }
}