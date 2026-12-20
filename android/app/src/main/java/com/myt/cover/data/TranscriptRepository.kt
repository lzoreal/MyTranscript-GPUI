package com.myt.cover.data

import android.content.Context
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class TranscriptRepository(private val context: Context) {
    private val memory = ConcurrentHashMap<String, TranscriptResult>()
    private val cacheDir = File(context.filesDir, "transcripts").apply { mkdirs() }
    private val asrDir = File(context.filesDir, "transcripts_asr").apply { mkdirs() }

    private fun asrCacheFile(episodeId: String): File =
        File(asrDir, "${safeName(episodeId)}.json")

    private fun readAsrCache(episodeId: String): TranscriptResult? {
        val file = asrCacheFile(episodeId)
        if (!file.isFile) return null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return AsrTranscriptCodec.decode(raw)
    }

    /** 保存离线 ASR 结果到独立缓存目录；下次打开文字稿优先展示（force 刷新可回退在线稿）。 */
    fun saveAsrCache(episodeId: String, result: TranscriptResult) {
        val file = asrCacheFile(episodeId)
        runCatching {
            val tmp = File(asrDir, file.name + ".tmp")
            tmp.writeText(AsrTranscriptCodec.encode(result), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
        memory[episodeId] = result
    }

    fun hasAsrCache(episodeId: String): Boolean = asrCacheFile(episodeId).let { it.isFile && it.length() > 0L }

    suspend fun load(episode: Episode, force: Boolean = false): TranscriptResult = withContext(Dispatchers.IO) {
        if (!force) {
            memory[episode.id]?.let { return@withContext it }
        }
        val cacheFile = File(cacheDir, "${safeName(episode.id)}.json")

        if (!episode.transcriptAsset.isNullOrBlank()) {
            val raw = runCatching {
                context.assets.open(episode.transcriptAsset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isNotEmpty()) {
                    val result = TranscriptResult(lines, TranscriptSource.LOCAL, "本地真实文字稿")
                    memory[episode.id] = result
                    return@withContext result
                }
            }
        }

        if (!force) {
            // 用户已经对本集做过离线转写：优先展示真实的离线识别结果，避免离线时长时间等待网络超时。
            readAsrCache(episode.id)?.let { asr ->
                memory[episode.id] = asr
                return@withContext asr
            }
        }

        if (!force && cacheFile.exists()) {
            val raw = runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isNotEmpty()) {
                    val result = TranscriptResult(lines, TranscriptSource.REMOTE, "已缓存的在线真实文字稿")
                    memory[episode.id] = result
                    return@withContext result
                }
            }
        }

        if (!episode.transcriptUrl.isNullOrBlank()) {
            val raw = runCatching { download(episode.transcriptUrl) }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isNotEmpty()) {
                    runCatching { cacheFile.writeText(raw, Charsets.UTF_8) }
                    val result = TranscriptResult(lines, TranscriptSource.REMOTE, "在线真实文字稿")
                    memory[episode.id] = result
                    return@withContext result
                }
            }
        }

        // 强制刷新/在线拉取失败时，若有离线 ASR 缓存则回退到真实 ASR，而不是伪造示例稿。
        readAsrCache(episode.id)?.let { asr ->
            memory[episode.id] = asr
            return@withContext asr
        }

        val fallback = if (episode.transcriptAsset == null && episode.transcriptUrl == null) {
            TranscriptParser.SAMPLE
        } else {
            TranscriptParser.SAMPLE.copy(note = "网络不可用，暂时显示示例文字稿 · 点右上角重试")
        }
        if (!force) memory[episode.id] = fallback
        fallback
    }

    fun clearCache() {
        memory.clear()
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        asrDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun download(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscriptCover/0.1 (Android MVP)")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    builder.append(buffer, 0, read)
                    if (builder.length > 12 * 1024 * 1024) error("transcript too large")
                }
                builder.toString()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun safeName(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
}
