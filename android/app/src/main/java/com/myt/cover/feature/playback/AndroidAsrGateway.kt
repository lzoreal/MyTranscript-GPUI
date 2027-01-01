package com.myt.cover.feature.playback

import android.content.Context
import com.myt.cover.data.AsrProgress
import com.myt.cover.data.OfflineAsrRepository
import com.myt.cover.data.TranscriptRepository
import com.myt.cover.model.TranscriptResult
import java.io.File

/** 离线 ASR 平台出口：模型目录与识别在 OfflineAsrRepository，ASR 缓存落盘在 TranscriptRepository。 */
class AndroidAsrGateway(context: Context) : AsrGateway {
    private val app = context.applicationContext
    private val asrRepository by lazy { OfflineAsrRepository(app) }
    private val transcriptRepository by lazy { TranscriptRepository(app) }

    override fun isModelReady(): Boolean = asrRepository.isModelReady()
    override fun modelSizeBytes(): Long = asrRepository.modelSizeBytes()
    override fun deleteModel() = asrRepository.deleteModel()
    override fun downloadModel(force: Boolean, onProgress: (AsrProgress) -> Unit) =
        asrRepository.downloadModel(force, onProgress)
    override fun transcribe(audio: File, onProgress: (AsrProgress) -> Unit): TranscriptResult =
        asrRepository.transcribe(audio, onProgress)
    override suspend fun saveAsrCache(episodeId: String, result: TranscriptResult) =
        transcriptRepository.saveAsrCache(episodeId, result)
    override fun hasAsrCache(episodeId: String): Boolean = transcriptRepository.hasAsrCache(episodeId)
}