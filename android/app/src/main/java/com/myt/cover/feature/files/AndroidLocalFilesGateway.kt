package com.myt.cover.feature.files

import android.app.Application
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.myt.cover.data.AsrProgress
import com.myt.cover.data.AsrTranscriptCodec
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.LocalFilesRules
import com.myt.cover.data.LocalImportRules
import com.myt.cover.data.LocalRecorder
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.data.OfflineAsrRepository
import com.myt.cover.data.RecordedAudio
import com.myt.cover.model.TranscriptResult
import java.io.File
import java.net.HttpURLConnection

/** Android 平台实现：把文件复制/下载/录音/Vosk 落盘从 ViewModel 迁入端口实现。 */
class AndroidLocalFilesGateway(
    private val app: Application,
    private val asrRepository: OfflineAsrRepository,
) : LocalFilesGateway {

    override fun importUris(
        uris: List<String>,
        knownIds: Set<String>,
        now: Long,
    ): LocalImportOutcome {
        val added = ArrayList<LocalAudio>()
        var firstError: String? = null
        val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
        val resolver = app.contentResolver
        for (rawUri in uris) {
            val uri = Uri.parse(rawUri)
            var dest: File? = null
            try {
                var rawName = "未命名音频"
                runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) rawName = c.getString(idx) ?: rawName
                        }
                    }
                }
                val name = LocalFilesRules.normalizeName(rawName)
                val known = knownIds + added.map { it.id }
                val id = LocalFilesRules.nextId(known, now)
                val file = File(dir, id + "." + LocalFilesRules.extensionOf(name))
                dest = file
                resolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IllegalStateException("无法读取所选文件")
                val duration = readDuration(file)
                added.add(
                    LocalAudio(
                        id = id,
                        name = name,
                        audioPath = file.absolutePath,
                        durationMs = duration,
                        done = false,
                        transcriptPath = "",
                        addedAt = System.currentTimeMillis(),
                    )
                )
            } catch (t: Throwable) {
                if (dest != null) runCatching { dest.delete() }
                if (firstError == null) firstError = t.message ?: t.javaClass.simpleName
            }
        }
        return LocalImportOutcome(added, firstError)
    }

    override fun downloadLink(raw: String, knownIds: Set<String>, now: Long): LocalAudio {
        var conn: HttpURLConnection? = null
        var tmp: File? = null
        var dest: File? = null
        try {
            conn = NetRoute.open(raw, NetKind.AUDIO).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (Local Import)")
                setRequestProperty("Accept", "audio/*,*/*;q=0.5")
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val contentType = conn.contentType
            if (LocalImportRules.looksLikeNonAudio(contentType)) {
                throw IllegalStateException(
                    "链接不是音频直链（返回 ${contentType?.substringBefore(';')?.trim()}）"
                )
            }
            val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
            val name = LocalImportRules.suggestName(raw, contentType)
            val id = LocalFilesRules.nextId(knownIds, now)
            val file = File(dir, id + "." + LocalImportRules.displayExtension(name))
            dest = file
            val part = File(dir, "$id.tmp")
            tmp = part
            var total = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) {
                            throw InterruptedException("导入已取消")
                        }
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 512L * 1024L * 1024L) {
                            throw IllegalStateException("音频超过 512 MB 上限")
                        }
                        out.write(buf, 0, n)
                    }
                }
            }
            if (total <= 0L) throw IllegalStateException("链接返回空内容")
            if (file.exists()) file.delete()
            if (!part.renameTo(file)) {
                part.copyTo(file, overwrite = true)
                part.delete()
            }
            tmp = null
            dest = null
            val duration = readDuration(file)
            return LocalAudio(
                id = id,
                name = name,
                audioPath = file.absolutePath,
                durationMs = duration,
                done = false,
                transcriptPath = "",
                addedAt = now,
            )
        } catch (t: Throwable) {
            runCatching { tmp?.delete() }
            runCatching { dest?.delete() }
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    override fun createRecorder(): LocalRecorderSession {
        val live = runCatching { asrRepository.openLiveSession() }.getOrNull()
        return AndroidRecorderSession(LocalRecorder(app, live), live != null)
    }

    override fun stopRecorder(session: LocalRecorderSession): RecordedAudio? = session.stop()

    override fun finalizeRecording(
        recorded: RecordedAudio,
        id: String,
        name: String,
        now: Long,
    ): LocalAudio {
        val dir = File(app.filesDir, "local_audio").apply { mkdirs() }
        val target = File(dir, "$id.wav")
        var finalPath = recorded.file.absolutePath
        if (recorded.file.absolutePath != target.absolutePath) {
            if (recorded.file.renameTo(target)) finalPath = target.absolutePath
        }
        var txPath = ""
        val tx = recorded.transcript
        if (tx != null) {
            val txDir = File(app.filesDir, "local_transcripts").apply { mkdirs() }
            val txFile = File(txDir, "$id.json")
            txFile.writeText(AsrTranscriptCodec.encode(tx))
            txPath = txFile.absolutePath
        }
        return LocalAudio(
            id = id,
            name = name,
            audioPath = finalPath,
            durationMs = recorded.durationMs,
            done = tx != null,
            transcriptPath = txPath,
            addedAt = now,
        )
    }

    override fun deleteItem(item: LocalAudio) {
        runCatching { File(item.audioPath).delete() }
        if (item.transcriptPath.isNotBlank()) {
            runCatching { File(item.transcriptPath).delete() }
        }
    }

    override fun audioExists(path: String): Boolean = File(path).isFile

    override fun asrModelReady(): Boolean = asrRepository.isModelReady()

    override fun transcribe(
        audioPath: String,
        onProgress: (AsrProgress) -> Unit,
    ): TranscriptResult = asrRepository.transcribe(File(audioPath), onProgress)

    override fun saveTranscript(id: String, transcript: TranscriptResult): String {
        val txDir = File(app.filesDir, "local_transcripts").apply { mkdirs() }
        val txFile = File(txDir, "$id.json")
        txFile.writeText(AsrTranscriptCodec.encode(transcript))
        return txFile.absolutePath
    }

    private fun readDuration(file: File): Long {
        var duration = 0L
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(file.absolutePath)
            duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
        } finally {
            runCatching { mmr.release() }
        }
        return duration
    }
}

private class AndroidRecorderSession(
    private val recorder: LocalRecorder,
    override val liveActive: Boolean,
) : LocalRecorderSession {
    override val lastError: String? get() = recorder.lastError
    override fun start(onLiveText: (String) -> Unit) = recorder.start(onLiveText)
    override fun stop(): RecordedAudio? = recorder.stop()
    override fun cancel() = recorder.cancel()
}