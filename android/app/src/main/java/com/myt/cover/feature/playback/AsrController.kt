package com.myt.cover.feature.playback

import com.myt.cover.data.AsrProgress
import com.myt.cover.model.TranscriptResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File

/** 离线 ASR（Vosk）模型下载 / 删除与单集转写状态。 */
data class AsrState(
    val modelReady: Boolean = false,
    val modelFraction: Float? = null,
    val modelStage: String = "",
    val modelError: String? = null,
    val modelSize: Long = 0L,
    val modelDeleting: Boolean = false,
    val episodeId: String? = null,
    val fraction: Float? = null,
    val stage: String = "",
    val error: String? = null,
)

interface AsrPrefs {
    var modelConfirmed: Boolean
}

/** ASR 平台端口：模型文件、离线识别与缓存落盘。 */
interface AsrGateway {
    fun isModelReady(): Boolean
    fun modelSizeBytes(): Long
    fun deleteModel()
    fun downloadModel(force: Boolean, onProgress: (AsrProgress) -> Unit)
    fun transcribe(audio: File, onProgress: (AsrProgress) -> Unit): TranscriptResult
    suspend fun saveAsrCache(episodeId: String, result: TranscriptResult)
    fun hasAsrCache(episodeId: String): Boolean
}

/**
 * 离线 ASR 控制器：模型下载/取消/删除、单集离线转写、转写缓存记忆。
 * 阻塞模型与识别工作全部通过 io 调度器执行，状态整体替换回传 UI。
 */
class AsrController(
    private val scope: CoroutineScope,
    private val gateway: AsrGateway,
    private val prefs: AsrPrefs,
    private val io: CoroutineDispatcher,
    private val localDownloadFile: (String) -> File?,
    private val onTranscriptReady: (String, TranscriptResult) -> Unit,
    private val toast: (String) -> Unit,
    private val onChange: (AsrState) -> Unit,
    initial: AsrState = AsrState(),
) {
    var state: AsrState = initial
        private set
    private var modelJob: Job? = null
    private var modelDeleteJob: Job? = null
    private var transcribeJob: Job? = null
    private val cacheMemo = HashMap<String, Boolean>()

    private fun emit(next: AsrState) {
        state = next
        onChange(next)
    }

    /** 启动 IO 阶段探测模型后贴回就绪态与占用大小。 */
    fun restore(modelReady: Boolean, modelSize: Long) {
        emit(state.copy(modelReady = modelReady, modelSize = modelSize))
    }

    fun downloadModel(force: Boolean = false) {
        if (modelJob?.isActive == true) {
            toast("模型正在下载中…")
            return
        }
        emit(state.copy(modelError = null, modelFraction = 0f, modelStage = "准备下载模型…"))
        modelJob = scope.launch {
            try {
                runInterruptible(io) {
                    gateway.downloadModel(force) { progress ->
                        scope.launch {
                            emit(
                                state.copy(
                                    modelFraction = progress.fraction.coerceIn(0f, 1f),
                                    modelStage = progress.stage,
                                )
                            )
                        }
                    }
                }
                val ready = gateway.isModelReady()
                val size = if (ready) gateway.modelSizeBytes() else 0L
                prefs.modelConfirmed = ready
                emit(state.copy(modelReady = ready, modelSize = size, modelFraction = null, modelStage = ""))
                toast(if (ready) "离线语音模型已就绪（约 ${formatMb(size)}）" else "模型文件不完整，请重试")
            } catch (c: CancellationException) {
                emit(state.copy(modelFraction = null, modelStage = ""))
                throw c
            } catch (t: Throwable) {
                val message = t.message ?: t.javaClass.simpleName
                emit(state.copy(modelFraction = null, modelStage = "", modelError = message))
                toast("模型下载失败：$message")
            }
        }
    }

    fun cancelModelDownload() {
        modelJob?.cancel()
        modelJob = null
        emit(state.copy(modelFraction = null, modelStage = ""))
        toast("已暂停模型下载（下次继续）")
    }

    fun deleteModel() {
        if (modelDeleteJob?.isActive == true) {
            toast("正在删除离线语音模型，请稍候…")
            return
        }
        if (modelJob?.isActive == true) {
            toast("模型正在下载中，请先取消")
            return
        }
        if (transcribeJob?.isActive == true) {
            toast("正在离线转写中，请先取消转写")
            return
        }
        emit(state.copy(modelDeleting = true))
        modelDeleteJob = scope.launch {
            try {
                // 模型目录约 42MB、上千个小文件，递归删除必须离开主线程。
                withContext(io) { gateway.deleteModel() }
                prefs.modelConfirmed = false
                emit(state.copy(modelReady = false, modelSize = 0L, modelError = null))
                toast("已删除离线语音模型")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                val message = t.message ?: t.javaClass.simpleName
                emit(state.copy(modelError = message))
                toast("删除模型失败：$message")
            } finally {
                modelDeleteJob = null
                emit(state.copy(modelDeleting = false))
            }
        }
    }

    fun isAnyTranscribing(): Boolean = transcribeJob?.isActive == true

    fun isTranscribing(episodeId: String): Boolean =
        // 先读 state 再短路，保证 Compose 订阅转写进度与完成态。
        state.episodeId == episodeId && transcribeJob?.isActive == true

    fun transcribeOffline(episodeId: String) {
        if (transcribeJob?.isActive == true) {
            toast("正在转写中，请稍候…")
            return
        }
        if (!state.modelReady) {
            toast("请先下载离线语音模型（约 42 MB）")
            return
        }
        val audio = localDownloadFile(episodeId)
        if (audio == null) {
            toast("请先下载这一集；离线转写只读取本机已下载音频")
            return
        }
        emit(state.copy(error = null, episodeId = episodeId, fraction = 0f, stage = "准备离线转写…"))
        transcribeJob = scope.launch {
            try {
                val result = runInterruptible(io) {
                    gateway.transcribe(audio) { progress ->
                        scope.launch {
                            if (state.episodeId == episodeId) {
                                emit(
                                    state.copy(
                                        fraction = progress.fraction.coerceIn(0f, 1f),
                                        stage = progress.stage,
                                    )
                                )
                            }
                        }
                    }
                }
                gateway.saveAsrCache(episodeId, result)
                cacheMemo[episodeId] = true
                emit(state.copy(fraction = null, stage = "", episodeId = null))
                onTranscriptReady(episodeId, result)
                toast("离线转写完成：${result.lines.size} 句（仅英文）")
            } catch (c: CancellationException) {
                emit(state.copy(fraction = null, stage = "", episodeId = null))
                throw c
            } catch (t: Throwable) {
                val message = t.message ?: t.javaClass.simpleName
                emit(state.copy(error = message, fraction = null, stage = "", episodeId = null))
                toast("离线转写失败：$message")
            }
        }
    }

    fun cancelTranscribe() {
        transcribeJob?.cancel()
        transcribeJob = null
        emit(state.copy(fraction = null, stage = "", episodeId = null))
        toast("已取消离线转写")
    }

    fun hasAsrCache(episodeId: String): Boolean =
        cacheMemo.getOrPut(episodeId) { gateway.hasAsrCache(episodeId) }

    fun clearCacheMemo() {
        cacheMemo.clear()
    }

    /** VM 销毁时取消全部在飞 ASR 任务。 */
    fun cancelAll() {
        modelJob?.cancel()
        modelJob = null
        modelDeleteJob?.cancel()
        modelDeleteJob = null
        transcribeJob?.cancel()
        transcribeJob = null
        emit(state.copy(modelDeleting = false, modelFraction = null, modelStage = "", fraction = null, stage = "", episodeId = null))
    }

    private fun formatMb(bytes: Long): String = "${(bytes / (1024.0 * 1024.0) * 10).toInt() / 10.0} MB"
}