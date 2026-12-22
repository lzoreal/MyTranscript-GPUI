package com.myt.cover.feature.files

import com.myt.cover.data.AsrProgress
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesRules
import com.myt.cover.data.LocalImportRules
import com.myt.cover.data.RecordedAudio
import com.myt.cover.playback.StatsRules
import com.myt.cover.model.TranscriptResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 本地文件页的不可变展示状态；导入/录音/批量转写都整体替换，避免半更新。 */
data class LocalFilesState(
    val files: List<LocalAudio> = emptyList(),
    val batchRunning: Boolean = false,
    val batchFraction: Float? = null,
    val batchStage: String = "",
    val activeId: String? = null,
    val linkImporting: Boolean = false,
    val linkError: String? = null,
    val recording: Boolean = false,
    val recordElapsedMs: Long = 0L,
    val recordLiveText: String = "",
    val recordLiveActive: Boolean = false,
    val recordSaving: Boolean = false,
)

data class LocalImportOutcome(val added: List<LocalAudio>, val error: String?)

interface LocalRecorderSession {
    val liveActive: Boolean
    val lastError: String?
    fun start(onLiveText: (String) -> Unit)
    fun stop(): RecordedAudio?
    fun cancel()
}

/**
 * 本地文件的平台能力端口：文件复制、直链下载、录音、Vosk 转写与落盘。
 * 实现全部是阻塞调用，由 [LocalFilesController] 统一切到 IO 调度器并管理取消。
 */
interface LocalFilesGateway {
    /** uri 为 SAF 选择结果的字符串形式；平台层自行解析为 Android Uri。 */
    fun importUris(uris: List<String>, knownIds: Set<String>, now: Long): LocalImportOutcome
    fun downloadLink(raw: String, knownIds: Set<String>, now: Long): LocalAudio
    fun createRecorder(): LocalRecorderSession
    fun stopRecorder(session: LocalRecorderSession): RecordedAudio?
    fun finalizeRecording(recorded: RecordedAudio, id: String, name: String, now: Long): LocalAudio
    fun deleteItem(item: LocalAudio)
    fun audioExists(path: String): Boolean
    fun asrModelReady(): Boolean
    fun transcribe(audioPath: String, onProgress: (AsrProgress) -> Unit): TranscriptResult
    fun saveTranscript(id: String, transcript: TranscriptResult): String
}

/**
 * 本地文件功能状态机：唯一负责本地文件列表、直链导入、录音、批量转写与持久化时序。
 *
 * 约定：
 * - `state` 只在 `scope`（主线程）上整体替换；IO 一律经 [gateway]/[persist] 在 [io] 上执行；
 * - 持久化回调由外部注入（生产写 `PrefsStore.localFilesJson`，单测记录快照）；
 * - 取消异常原样上抛，不转换成失败提示。
 */
class LocalFilesController(
    private val scope: CoroutineScope,
    private val gateway: LocalFilesGateway,
    private val persist: (List<LocalAudio>) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val otherAsrBusy: () -> Boolean = { false },
    private val toast: (String) -> Unit = {},
    private val onChange: (LocalFilesState) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    var state = LocalFilesState()
        private set(value) {
            field = value
            onChange(value)
        }

    private var batchJob: Job? = null
    private var timerJob: Job? = null
    private var recordPrepJob: Job? = null
    private var recorder: LocalRecorderSession? = null
    private var recordStartedAt = 0L

    /** 启动恢复时贴回本地文件列表。 */
    fun restore(files: List<LocalAudio>) {
        state = state.copy(files = files)
    }

    fun clearLinkError() {
        if (state.linkError != null) state = state.copy(linkError = null)
    }

    // ---------- 文件选择器导入 ----------

    fun importUris(uris: List<String>) {
        if (uris.isEmpty()) return
        val known = state.files.map { it.id }.toSet()
        val at = now()
        scope.launch {
            var added: List<LocalAudio> = emptyList()
            var error: String? = null
            try {
                val outcome = withContext(io) { gateway.importUris(uris, known, at) }
                added = outcome.added
                error = outcome.error
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
            }
            if (added.isNotEmpty()) {
                val snapshot = state.files + added
                state = state.copy(files = snapshot)
                withContext(io) { persist(snapshot) }
                toast("已导入 ${added.size} 个本地文件")
            }
            if (error != null) toast("导入失败：$error")
        }
    }

    // ---------- 直链导入 ----------

    fun importLink(raw: String, onResult: (Boolean) -> Unit = {}) {
        if (state.linkImporting) return
        val link = LocalImportRules.parseLink(raw)
        if (link == null) {
            state = state.copy(linkError = "请输入有效的 http/https 音频直链")
            onResult(false)
            return
        }
        val known = state.files.map { it.id }.toSet()
        val at = now()
        state = state.copy(linkImporting = true, linkError = null)
        scope.launch {
            var imported: LocalAudio? = null
            var error: String? = null
            try {
                imported = runInterruptible(io) { gateway.downloadLink(link, known, at) }
            } catch (c: CancellationException) {
                state = state.copy(linkImporting = false)
                throw c
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
            }
            val item = imported
            if (item != null) {
                val snapshot = state.files + item
                state = state.copy(files = snapshot)
                withContext(io) { persist(snapshot) }
                toast("已从链接导入：${item.name}")
            }
            state = state.copy(linkImporting = false, linkError = error)
            if (error != null) toast("导入失败：$error")
            onResult(item != null)
        }
    }

    // ---------- 录音 ----------

    fun startRecording() {
        if (state.recording || state.recordSaving || recordPrepJob?.isActive == true) return
        // createRecorder() 会加载 Vosk 模型（数百 ms~1s+）：放到 IO 线程准备，主线程不阻塞；
        // 准备期间再次点击由 recordPrepJob 去重，取消录音会同时取消准备任务。
        val job = scope.launch {
            val session = try {
                withContext(io) { gateway.createRecorder() }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                toast("无法开始录音：${t.message ?: t.javaClass.simpleName}")
                return@launch
            }
            if (!isActive || state.recording || state.recordSaving) {
                // 准备期间被取消/已开始另一段：释放刚创建好的会话，不进入录音态。
                runCatching { withContext(io) { session.cancel() } }
                return@launch
            }
            try {
                session.start { text ->
                    scope.launch {
                        if (state.recording) state = state.copy(recordLiveText = text)
                    }
                }
            } catch (t: Throwable) {
                runCatching { withContext(io) { session.cancel() } }
                toast("无法开始录音：${t.message ?: t.javaClass.simpleName}")
                return@launch
            }
            recorder = session
            recordStartedAt = elapsed()
            state = state.copy(
                recording = true,
                recordElapsedMs = 0L,
                recordLiveText = "",
                recordLiveActive = session.liveActive,
            )
            timerJob?.cancel()
            timerJob = scope.launch {
                while (isActive && state.recording) {
                    state = state.copy(
                        recordElapsedMs = (elapsed() - recordStartedAt).coerceAtLeast(0L),
                    )
                    delay(100)
                }
            }
            recordPrepJob = null
        }
        recordPrepJob = job
    }

    fun stopRecording() {
        val session = recorder ?: return
        if (state.recordSaving) return
        timerJob?.cancel()
        timerJob = null
        state = state.copy(recording = false, recordSaving = true)
        scope.launch {
            val recorded = try {
                withContext(io) { gateway.stopRecorder(session) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                null
            }
            recorder = null
            if (recorded == null) {
                state = state.copy(recordSaving = false, recordLiveText = "")
                toast("录音失败：${session.lastError ?: "没有采集到音频"}")
                return@launch
            }
            try {
                val at = now()
                val stamp = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date(at))
                val name = LocalFilesRules.normalizeName("录音 $stamp.wav")
                val id = LocalFilesRules.nextId(state.files.map { it.id }.toSet(), at)
                val item = withContext(io) { gateway.finalizeRecording(recorded, id, name, at) }
                val snapshot = state.files + item
                state = state.copy(files = snapshot, recordSaving = false, recordLiveText = "")
                withContext(io) { persist(snapshot) }
                toast(
                    if (item.done) {
                        "录音已保存并完成转写：${item.name}"
                    } else {
                        "录音已保存（${StatsRules.formatListened(item.durationMs)}）· 可点批量转写"
                    }
                )
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                state = state.copy(recordSaving = false, recordLiveText = "")
                toast("录音保存失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    fun cancelRecording() {
        if (state.recordSaving) return
        recordPrepJob?.cancel()
        recordPrepJob = null
        timerJob?.cancel()
        timerJob = null
        recorder?.cancel()
        recorder = null
        state = state.copy(
            recording = false,
            recordElapsedMs = 0L,
            recordLiveText = "",
            recordLiveActive = false,
        )
        toast("已取消录音")
    }

    // ---------- 删除 ----------

    fun remove(id: String) {
        val item = state.files.firstOrNull { it.id == id } ?: return
        val snapshot = state.files - item
        state = state.copy(files = snapshot)
        scope.launch {
            withContext(io) {
                runCatching { gateway.deleteItem(item) }
                runCatching { persist(snapshot) }
            }
        }
        toast("已移除本地文件")
    }

    // ---------- 批量离线转写 ----------

    fun transcribeAll() {
        if (state.batchRunning || otherAsrBusy()) {
            toast("正在转写中，请稍候…")
            return
        }
        if (!gateway.asrModelReady()) {
            toast("请先下载离线语音模型（约 42 MB），可在 设置 → 本地模型 下载")
            return
        }
        val pending = LocalFilesRules.pending(state.files) { gateway.audioExists(it.audioPath) }
        if (pending.isEmpty()) {
            toast(if (state.files.isEmpty()) "还没有导入本地文件" else "本地文件都已转写")
            return
        }
        state = state.copy(
            batchRunning = true,
            batchFraction = 0f,
            batchStage = "准备转写 ${pending.size} 个本地文件…",
            activeId = null,
        )
        batchJob = scope.launch {
            var completed = 0
            try {
                for (item in pending) {
                    state = state.copy(
                        activeId = item.id,
                        batchFraction = 0f,
                        batchStage = "${item.name} · 准备本地转写…",
                    )
                    val result = runInterruptible(io) {
                        gateway.transcribe(item.audioPath) { progress ->
                            scope.launch {
                                if (state.batchRunning) {
                                    state = state.copy(
                                        batchFraction = progress.fraction.coerceIn(0f, 1f),
                                        batchStage = "${item.name} · ${progress.stage}",
                                    )
                                }
                            }
                        }
                    }
                    val txPath = withContext(io) { gateway.saveTranscript(item.id, result) }
                    val snapshot = state.files.map {
                        if (it.id == item.id) it.copy(done = true, transcriptPath = txPath) else it
                    }
                    state = state.copy(files = snapshot)
                    withContext(io) { persist(snapshot) }
                    completed += 1
                }
                toast("本地转写完成：$completed 个文件")
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                val failure = t.message ?: t.javaClass.simpleName
                toast(
                    if (completed > 0) "已转写 $completed 个，下一个失败：$failure"
                    else "本地转写失败：$failure"
                )
            } finally {
                batchJob = null
                state = state.copy(
                    batchRunning = false,
                    activeId = null,
                    batchFraction = null,
                    batchStage = "",
                )
            }
        }
    }

    /** 清除数据 / ViewModel 销毁时取消在飞任务并释放录音器。 */
    fun cancelActiveWork() {
        batchJob?.cancel()
        batchJob = null
        recordPrepJob?.cancel()
        recordPrepJob = null
        timerJob?.cancel()
        timerJob = null
        runCatching { recorder?.cancel() }
        recorder = null
    }

    fun cancelTranscribe() {
        batchJob?.cancel()
        batchJob = null
        state = state.copy(
            batchRunning = false,
            activeId = null,
            batchFraction = null,
            batchStage = "",
        )
        toast("已取消本地转写")
    }
}