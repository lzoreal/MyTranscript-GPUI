package com.myt.cover.feature.playback

import com.myt.cover.data.CacheInfo
import com.myt.cover.data.CoverRepository
import com.myt.cover.data.TranscriptRepository
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptUiState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface TranscriptCacheGateway {
    suspend fun loadTranscript(episode: Episode, force: Boolean): TranscriptResult?
    fun transcriptCacheInfo(): CacheInfo
    fun coverCacheInfo(): CacheInfo
    suspend fun clearTranscriptCache()
    suspend fun clearCoverCaches()
}

class AndroidTranscriptCacheGateway(
    private val transcripts: TranscriptRepository,
    private val covers: CoverRepository,
) : TranscriptCacheGateway {
    override suspend fun loadTranscript(episode: Episode, force: Boolean): TranscriptResult? =
        transcripts.load(episode, force)
    override fun transcriptCacheInfo(): CacheInfo = transcripts.cacheInfo()
    override fun coverCacheInfo(): CacheInfo = covers.remoteCacheInfo()
    override suspend fun clearTranscriptCache() = transcripts.clearCache()
    override suspend fun clearCoverCaches() = covers.clearRemoteCovers()
}

data class TranscriptCacheState(
    val transcriptState: TranscriptUiState = TranscriptUiState.Idle,
    val episodeId: String? = null,
    val transcriptCacheInfo: CacheInfo = CacheInfo(0, 0L),
    val coverCacheInfo: CacheInfo = CacheInfo(0, 0L),
)

/**
 * 文字稿加载与缓存域：承接 AppViewModel 的 ensure/loadTranscript、缓存占用刷新与清理。
 * 状态通过不可变快照回传，IO 由注入的仓库与调度器承担，便于单测。
 */
class TranscriptCacheController(
    private val scope: CoroutineScope,
    private val gateway: TranscriptCacheGateway,
    private val episodeById: (String) -> Episode?,
    private val toast: (String) -> Unit,
    private val onClearAsrMemo: () -> Unit,
    private val onChange: (TranscriptCacheState) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val postMain: ((() -> Unit) -> Unit)? = null,
    initial: TranscriptCacheState = TranscriptCacheState(),
) {
    var state: TranscriptCacheState = initial
        private set

    private var loadJob: Job? = null

    fun ensureTranscript(episodeId: String) {
        if (state.episodeId == episodeId && state.transcriptState is TranscriptUiState.Ready) return
        if (state.episodeId == episodeId && state.transcriptState is TranscriptUiState.Loading) return
        loadTranscript(episodeId)
    }

    fun loadTranscript(episodeId: String, force: Boolean = false) {
        val ep = episodeById(episodeId) ?: return
        loadJob?.cancel()
        update(state.copy(episodeId = episodeId, transcriptState = TranscriptUiState.Loading))
        loadJob = scope.launch {
            val result = runCatching { gateway.loadTranscript(ep, force) }.getOrNull()
            if (state.episodeId == episodeId) {
                val hasSource = !ep.transcriptAsset.isNullOrBlank() || !ep.transcriptUrl.isNullOrBlank()
                val next = when {
                    result != null && result.lines.isNotEmpty() -> TranscriptUiState.Ready(result)
                    // 既没有内置文字稿也没有远端地址：是真实空态，不是加载失败。
                    result != null && !hasSource -> TranscriptUiState.Ready(result)
                    else -> TranscriptUiState.Error("文字稿加载失败")
                }
                update(state.copy(transcriptState = next))
            }
        }
    }

    fun onAsrTranscriptReady(episodeId: String, result: TranscriptResult) {
        if (state.episodeId == episodeId) update(state.copy(transcriptState = TranscriptUiState.Ready(result)))
    }

    fun resetState() {
        loadJob?.cancel()
        update(state.copy(transcriptState = TranscriptUiState.Idle))
    }

    fun cancel() {
        loadJob?.cancel()
    }

    fun clearTranscriptCache() {
        resetState()
        onClearAsrMemo()
        scope.launch(io) { runCatching { gateway.clearTranscriptCache() } }
        toast("已清空文字稿缓存")
    }

    fun refreshCacheInfo() {
        scope.launch(io) {
            val transcripts = gateway.transcriptCacheInfo()
            val covers = gateway.coverCacheInfo()
            val apply = { update(state.copy(transcriptCacheInfo = transcripts, coverCacheInfo = covers)) }
            postMain?.invoke(apply) ?: apply()
        }
    }

    fun clearAllCaches() {
        resetState()
        onClearAsrMemo()
        scope.launch {
            withContext(io) {
                gateway.clearTranscriptCache()
                gateway.clearCoverCaches()
            }
            update(
                state.copy(
                    transcriptCacheInfo = gateway.transcriptCacheInfo(),
                    coverCacheInfo = gateway.coverCacheInfo(),
                ),
            )
            toast("缓存已清空")
        }
    }

    private fun update(next: TranscriptCacheState) {
        state = next
        onChange(next)
    }
}