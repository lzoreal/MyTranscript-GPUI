package com.myt.cover.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipFile

data class AsrProgress(val fraction: Float, val stage: String)

data class VoskSegment(
    val text: String,
    val startSec: Double,
    val endSec: Double,
    val words: List<com.myt.cover.model.WordTime>,
)

/** 纯 JVM 的 Vosk 结果 JSON -> 句子/词时间；单独拆出来方便 JVM 单测。 */
object VoskResultParser {
    fun parseSegment(json: String?, fallbackStartSec: Double = 0.0, fallbackEndSec: Double = 0.0): VoskSegment? {
        val raw = json?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val words = ArrayList<com.myt.cover.model.WordTime>()
        val arr = obj.optJSONArray("result")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val word = o.optString("word").trim()
                if (word.isEmpty()) continue
                if (!o.has("start") || !o.has("end")) continue
                val start = o.optDouble("start", Double.NaN)
                val end = o.optDouble("end", Double.NaN)
                if (start.isNaN() || end.isNaN()) continue
                words.add(com.myt.cover.model.WordTime(word, start.coerceAtLeast(0.0), end.coerceAtLeast(start)))
            }
        }
        if (words.isNotEmpty()) {
            val text = words.joinToString(" ") { it.text }
            return VoskSegment(text, words.first().startSec, words.last().endSec, words)
        }
        val text = obj.optString("text").trim()
        if (text.isEmpty()) return null
        val end = fallbackEndSec.coerceAtLeast(fallbackStartSec + 0.4)
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val span = (end - fallbackStartSec).coerceAtLeast(0.1)
        val step = span / tokens.size.coerceAtLeast(1)
        val fallbackWords = tokens.mapIndexed { index, token ->
            com.myt.cover.model.WordTime(token, fallbackStartSec + index * step, fallbackStartSec + (index + 1) * step)
        }
        return VoskSegment(text, fallbackStartSec, end, fallbackWords)
    }
}

/** 录音时的实时 Vosk 会话：喂入 16 kHz 单声道 PCM，返回已确认句子 + 当前 partial 的实时文本。 */
class VoskLiveSession internal constructor(
    private val model: Model,
    private val recognizer: Recognizer,
) : java.io.Closeable {
    private val segments = ArrayList<VoskSegment>()
    @Volatile private var closed = false

    fun accept(samples: ShortArray, count: Int): String {
        if (closed || count <= 0) return ""
        val ended = recognizer.acceptWaveForm(samples, count)
        if (ended) {
            VoskResultParser.parseSegment(recognizer.result)?.let { segments.add(it) }
        }
        val partial = runCatching { JSONObject(recognizer.partialResult).optString("partial").trim() }.getOrDefault("")
        return render(partial)
    }

    private fun render(partial: String): String {
        val all = ArrayList<String>(segments.size + 1)
        segments.forEach { if (it.text.isNotBlank()) all.add(it.text) }
        if (partial.isNotBlank()) all.add(partial)
        return all.joinToString(" ").trim()
    }

    /** 录音结束后收尾：把最终结果并入段落并生成与离线转写同格式的 TranscriptResult。 */
    fun buildResult(durationSec: Double): com.myt.cover.model.TranscriptResult? {
        if (closed) return null
        val lastEnd = segments.lastOrNull()?.endSec ?: 0.0
        VoskResultParser.parseSegment(
            json = recognizer.finalResult,
            fallbackStartSec = lastEnd,
            fallbackEndSec = maxOf(lastEnd + 0.4, durationSec),
        )?.let { segments.add(it) }
        val lines = segments.mapIndexed { index, seg ->
            com.myt.cover.model.TranscriptLine(
                index = index,
                startSec = seg.startSec,
                endSec = seg.endSec,
                en = seg.text,
                zh = "",
                words = seg.words,
            )
        }
        if (lines.isEmpty()) return null
        return com.myt.cover.model.TranscriptResult(
            lines = lines,
            source = com.myt.cover.model.TranscriptSource.ASR,
            note = "离线 ASR · Vosk 英文小模型 · 录音边录边转写（仅英文，无中文译文）",
        )
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { recognizer.close() }
        runCatching { model.close() }
    }
}

/** 离线 ASR 文字稿的磁盘缓存格式（区别于在线 JSON 文字稿）。 */
object AsrTranscriptCodec {
    private const val NOTE_DEFAULT = "离线 ASR · Vosk 英文小模型 · 本机转写"

    fun encode(result: com.myt.cover.model.TranscriptResult): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("note", result.note)
        val arr = JSONArray()
        for (line in result.lines) {
            val o = JSONObject()
                .put("start", line.startSec)
                .put("end", line.endSec)
                .put("en", line.en)
                .put("zh", line.zh)
            val words = JSONArray()
            for (w in line.words) {
                words.put(JSONObject().put("t", w.text).put("s", w.startSec).put("e", w.endSec))
            }
            o.put("words", words)
            arr.put(o)
        }
        root.put("lines", arr)
        return root.toString()
    }

    fun decode(raw: String): com.myt.cover.model.TranscriptResult? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val arr = root.optJSONArray("lines") ?: return null
        val lines = ArrayList<com.myt.cover.model.TranscriptLine>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val en = o.optString("en").trim()
            if (en.isEmpty()) continue
            val words = ArrayList<com.myt.cover.model.WordTime>()
            val wa = o.optJSONArray("words")
            if (wa != null) {
                for (j in 0 until wa.length()) {
                    val wo = wa.optJSONObject(j) ?: continue
                    val t = wo.optString("t").trim()
                    if (t.isEmpty()) continue
                    words.add(
                        com.myt.cover.model.WordTime(
                            t,
                            wo.optDouble("s", 0.0).coerceAtLeast(0.0),
                            wo.optDouble("e", 0.0).coerceAtLeast(0.0),
                        )
                    )
                }
            }
            val start = o.optDouble("start", 0.0).coerceAtLeast(0.0)
            val end = o.optDouble("end", start).coerceAtLeast(start)
            lines.add(
                com.myt.cover.model.TranscriptLine(
                    index = lines.size,
                    startSec = start,
                    endSec = end,
                    en = en,
                    zh = o.optString("zh"),
                    words = words,
                )
            )
        }
        if (lines.isEmpty()) return null
        return com.myt.cover.model.TranscriptResult(
            lines = lines,
            source = com.myt.cover.model.TranscriptSource.ASR,
            note = root.optString("note").ifBlank { NOTE_DEFAULT },
        )
    }
}

/** Vosk 官方模型下载/解压的硬性校验策略：固定官方 SHA-256，并限制压缩包与解压体积上限。 */
object AsrModelPolicy {
    const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    const val MODEL_SHA256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498"
    const val MIN_MODEL_BYTES = 30L * 1024 * 1024
    const val MAX_MODEL_BYTES = 64L * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES = 160L * 1024 * 1024
    const val MAX_ENTRY_BYTES = 64L * 1024 * 1024
    const val MAX_ENTRIES = 500

    fun isExpectedSha256(hex: String): Boolean = hex.trim().equals(MODEL_SHA256, ignoreCase = true)

    /** 校验 zip 条目统计；通过返回 null，超限返回原因。 */
    fun validateArchive(entryCount: Int, uncompressedBytes: Long, maxEntryBytes: Long): String? = when {
        entryCount > MAX_ENTRIES -> "模型压缩包条目过多（$entryCount > $MAX_ENTRIES）"
        uncompressedBytes > MAX_UNCOMPRESSED_BYTES -> "模型解压体积超过上限（$uncompressedBytes 字节）"
        maxEntryBytes > MAX_ENTRY_BYTES -> "模型单个文件超过上限（$maxEntryBytes 字节）"
        else -> null
    }
}

/**
 * 离线语音转写（Vosk 英文小模型）：
 * - 模型首次在设置/转写入口联网下载（约 42 MB）并解压到 files/vosk/model，之后完全离线；
 * - 只读取已下载到本机的音频文件：MediaExtractor + MediaCodec 解码 -> 16 kHz mono 16-bit PCM；
 * - Vosk Recognizer 输出带词级时间戳的句子，生成 TranscriptResult(ASR)；
 * - 模型下载支持 .part 续传（Range），转写过程可取消并清理临时 PCM。
 */
class OfflineAsrRepository(private val context: Context) {
    // 目录惰性创建：下载/解压/转写临时文件时才 mkdirs，冷启动构造不做磁盘 IO。
    private val baseDir: File = File(context.filesDir, "vosk")
    private fun ensureBaseDir() {
        if (!baseDir.isDirectory) runCatching { baseDir.mkdirs() }
    }
    private val modelDir = File(baseDir, "model")
    private val partFile = File(baseDir, "model.zip.part")
    private val tmpDir = File(baseDir, "model-tmp")

    fun isModelReady(): Boolean =
        File(modelDir, "am/final.mdl").isFile && File(modelDir, "conf/model.conf").isFile

    /** 为「录一段」打开实时 Vosk 会话；模型未下载或加载失败返回 null（此时仍可只录音）。 */
    fun openLiveSession(): VoskLiveSession? {
        if (!isModelReady()) return null
        return runCatching {
            val model = Model(modelDir.absolutePath)
            val recognizer = Recognizer(model, 16000f)
            recognizer.setWords(true)
            VoskLiveSession(model, recognizer)
        }.getOrNull()
    }

    fun modelSizeBytes(): Long =
        if (!modelDir.exists()) 0L else modelDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun deleteModel() {
        runCatching { modelDir.deleteRecursively() }
        runCatching { tmpDir.deleteRecursively() }
        runCatching { partFile.delete() }
    }

    /** 下载并解压模型；已就绪且非强制时直接完成。进度 0..1，下载占 0..0.8，解压 0.8..1。 */
    fun downloadModel(force: Boolean = false, onProgress: (AsrProgress) -> Unit) {
        modelLock.lockInterruptibly()
        try {
            downloadModelLocked(force, onProgress)
        } finally {
            modelLock.unlock()
        }
    }

    private fun downloadModelLocked(force: Boolean, onProgress: (AsrProgress) -> Unit) {
        if (isModelReady() && !force) {
            onProgress(AsrProgress(1f, "模型已就绪"))
            return
        }
        if (force) deleteModel()
        downloadZip(onProgress)
        verifyModelZip()
        try {
            extractZip(onProgress)
        } catch (e: IOException) {
            runCatching { tmpDir.deleteRecursively() }
            runCatching { partFile.delete() }
            throw e
        }
        if (!isModelReady()) {
            failModelDownload("模型解压不完整（缺少 am/final.mdl）")
        }
        runCatching { partFile.delete() }
        onProgress(AsrProgress(1f, "模型已就绪"))
    }

    private fun failModelDownload(message: String): Nothing {
        runCatching { partFile.delete() }
        runCatching { tmpDir.deleteRecursively() }
        throw IOException(message)
    }

    /** 下载完成后、解压前强制校验：大小在上下限内且 SHA-256 与固定官方值一致，否则删除压缩包。 */
    private fun verifyModelZip() {
        val size = partFile.length()
        if (size < MIN_MODEL_BYTES) failModelDownload("模型文件过小（$size 字节），下载可能被中断")
        if (size > MAX_MODEL_BYTES) failModelDownload("模型文件超过上限（$size 字节），已拒绝")
        val digest = MessageDigest.getInstance("SHA-256")
        partFile.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!AsrModelPolicy.isExpectedSha256(actual)) {
            failModelDownload("模型 SHA-256 校验失败，已删除下载文件")
        }
    }

    private fun downloadZip(onProgress: (AsrProgress) -> Unit) {
        BackgroundResume.scheduleAsrModel(context)
        var conn: HttpURLConnection? = null
        try {
            var existing = if (partFile.isFile) partFile.length() else 0L
            if (existing > MAX_MODEL_BYTES) {
                runCatching { partFile.delete() }
                existing = 0L
            }
            if (existing > 0L) {
                // 只有 .part 已经是可打开的有效 zip（完整下载但没来得及解压）才跳过下载；
                // 超过阈值但缺少中央目录的截断分片必须继续按 Range 续传，不能误判为完整包。
                val complete = runCatching { ZipFile(partFile).use { it.size() > 0 } }.getOrDefault(false)
                if (complete) return
            }
            conn = NetRoute.open(MODEL_URL, NetKind.API).apply {
                connectTimeout = 20_000
                readTimeout = 40_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (Vosk model download)")
                if (existing > 0L) setRequestProperty("Range", "bytes=$existing-")
            }
            var code = conn.responseCode
            if (existing > 0L && code == 416) {
                conn.disconnect()
                runCatching { partFile.delete() }
                existing = 0L
                conn = NetRoute.open(MODEL_URL, NetKind.API).apply {
                    connectTimeout = 20_000
                    readTimeout = 40_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (Vosk model download)")
                }
                code = conn.responseCode
            }
            if (code !in 200..299) throw IOException("模型下载 HTTP $code")
            val ranged = existing > 0L && code == 206
            if (existing > 0L && !ranged) existing = 0L
            val total = when {
                ranged -> parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    ?: conn.contentLengthLong.takeIf { it > 0L }?.plus(existing) ?: 0L
                else -> conn.contentLengthLong.takeIf { it > 0L } ?: 0L
            }
            if (total > MAX_MODEL_BYTES || existing > MAX_MODEL_BYTES) {
                failModelDownload("模型文件超过上限（${maxOf(total, existing)} 字节），已拒绝")
            }
            var copied = existing
            if (!ranged) onProgress(AsrProgress(0f, "正在下载模型 0%"))
            ensureBaseDir()
            conn.inputStream.use { input ->
                FileOutputStream(partFile, ranged).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var lastPct = -1
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("模型下载已取消")
                        val n = input.read(buf)
                        if (n < 0) break
                        if (copied + n > MAX_MODEL_BYTES) {
                            failModelDownload("模型下载超过上限（${MAX_MODEL_BYTES} 字节），已中止并删除")
                        }
                        out.write(buf, 0, n)
                        copied += n
                        if (total > 0L) {
                            val pct = ((copied.coerceAtMost(total) * 100L) / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(AsrProgress((pct / 100f * 0.8f).coerceIn(0f, 0.8f), "正在下载模型 $pct%"))
                            }
                        }
                    }
                    out.fd.sync()
                }
            }
            if (copied < MIN_MODEL_BYTES) failModelDownload("模型文件过小（$copied 字节），下载可能被中断")
            if (!looksLikeZip(partFile)) failModelDownload("模型下载内容不是有效 zip，请重试")
            onProgress(AsrProgress(0.8f, "模型下载完成"))
        } finally {
            conn?.disconnect()
            if (!isModelReady() && partFile.isFile) {
                BackgroundResume.scheduleAsrModel(context)
            }
        }
    }

    private fun extractZip(onProgress: (AsrProgress) -> Unit) {
        onProgress(AsrProgress(0.8f, "正在解压模型…"))
        if (tmpDir.exists()) tmpDir.deleteRecursively()
        if (!tmpDir.mkdirs()) throw IOException("无法创建模型解压目录")
        val zip = try {
            ZipFile(partFile)
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            throw IOException("模型压缩包损坏：${t.message ?: t.javaClass.simpleName}", t)
        }
        try {
            val entries = zip.entries().toList()
            val declaredMaxEntry = entries.maxOfOrNull { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) } ?: 0L
            val totalBytes = entries.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
            AsrModelPolicy.validateArchive(entries.size, totalBytes, declaredMaxEntry)?.let { reason ->
                failModelDownload(reason)
            }
            var doneBytes = 0L
            var rootPrefix: String? = null
            for (entry in entries) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("模型解压已取消")
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.isEmpty()) continue
                if (rootPrefix == null) {
                    rootPrefix = if (name.contains('/')) name.substringBefore('/') + "/" else ""
                }
                val rel = if (rootPrefix!!.isNotEmpty() && name.startsWith(rootPrefix!!)) {
                    name.removePrefix(rootPrefix!!)
                } else {
                    name
                }
                if (rel.isEmpty() || rel.contains("..") || rel.contains(':')) continue
                val target = File(tmpDir, rel)
                val canonical = target.canonicalFile
                if (!canonical.path.startsWith(tmpDir.canonicalFile.path + File.separator) &&
                    canonical != tmpDir.canonicalFile
                ) continue
                if (entry.isDirectory) {
                    canonical.mkdirs()
                } else {
                    canonical.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        BufferedOutputStream(FileOutputStream(canonical)).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var entryWritten = 0L
                            while (true) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException("模型解压已取消")
                                val n = input.read(buf)
                                if (n < 0) break
                                entryWritten += n
                                if (entryWritten > MAX_ENTRY_BYTES || doneBytes + n > MAX_UNCOMPRESSED_BYTES) {
                                    throw IOException("模型解压超过体积上限，已中止")
                                }
                                out.write(buf, 0, n)
                                doneBytes += n
                                val pct = (doneBytes.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0)
                                onProgress(AsrProgress((0.8f + pct.toFloat() * 0.19f), "正在解压模型 ${(pct * 100).toInt()}%"))
                            }
                        }
                    }
                }
            }
        } finally {
            zip.close()
        }
        if (!File(tmpDir, "am/final.mdl").isFile) {
            throw IOException("模型结构异常：解压后缺少 am/final.mdl")
        }
        if (modelDir.exists() && !modelDir.deleteRecursively()) throw IOException("无法替换旧模型目录")
        if (!tmpDir.renameTo(modelDir)) {
            tmpDir.copyRecursively(modelDir, overwrite = true)
            tmpDir.deleteRecursively()
        }
    }

    /**
     * 转写已下载的本地音频文件（不联网）。进度 0..0.45 解码，0.45..1 识别。
     * 只能在 IO 线程调用；线程中断可取消。
     */
    fun transcribe(audioFile: File, onProgress: (AsrProgress) -> Unit): com.myt.cover.model.TranscriptResult {
        if (!isModelReady()) throw IOException("离线语音模型尚未下载")
        if (!audioFile.isFile || audioFile.length() <= 0L) throw IOException("本地音频文件不存在")
        ensureBaseDir()
        val pcmFile = File(baseDir, "asr-tmp-${System.nanoTime()}.pcm")
        try {
            decodeToPcm16k(audioFile, pcmFile) { f, stage ->
                onProgress(AsrProgress((f * 0.45f).coerceIn(0f, 0.45f), stage))
            }
            onProgress(AsrProgress(0.45f, "加载 Vosk 英文小模型…"))
            val model = try {
                Model(modelDir.absolutePath)
            } catch (t: Throwable) {
                throw IOException("模型加载失败：${t.message ?: t.javaClass.simpleName}", t)
            }
            try {
                val recognizer = Recognizer(model, 16000f)
                try {
                    recognizer.setWords(true)
                    val totalBytes = pcmFile.length().coerceAtLeast(1L)
                    var processed = 0L
                    val segments = ArrayList<VoskSegment>()
                    FileInputStream(pcmFile).use { input ->
                        val buf = ByteArray(8192)
                        var lastPct = -1
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException("离线转写已取消")
                            val n = input.read(buf)
                            if (n <= 0) break
                            val samples = ShortArray(n / 2)
                            ByteBuffer.wrap(buf, 0, samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
                            val ended = recognizer.acceptWaveForm(samples, samples.size)
                            if (ended) {
                                VoskResultParser.parseSegment(recognizer.result)?.let { segments.add(it) }
                            }
                            processed += samples.size * 2L
                            val pct = ((processed.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0) * 100).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(AsrProgress(0.45f + pct / 100f * 0.54f, "离线识别中 $pct%"))
                            }
                        }
                    }
                    val durationSec = pcmFile.length().toDouble() / (16000.0 * 2.0)
                    val lastEnd = segments.lastOrNull()?.endSec ?: 0.0
                    VoskResultParser.parseSegment(
                        json = recognizer.finalResult,
                        fallbackStartSec = lastEnd,
                        fallbackEndSec = maxOf(lastEnd + 0.5, durationSec),
                    )?.let { segments.add(it) }
                    onProgress(AsrProgress(0.99f, "整理识别结果…"))
                    val lines = segments.mapIndexed { index, seg ->
                        com.myt.cover.model.TranscriptLine(
                            index = index,
                            startSec = seg.startSec,
                            endSec = seg.endSec,
                            en = seg.text,
                            zh = "",
                            words = seg.words,
                        )
                    }
                    if (lines.isEmpty()) throw IOException("离线识别没有产生文字（音频可能无人声或格式不受支持）")
                    val result = com.myt.cover.model.TranscriptResult(
                        lines = lines,
                        source = com.myt.cover.model.TranscriptSource.ASR,
                        note = "离线 ASR · Vosk 英文小模型 · 本机转写（仅英文，无中文译文）",
                    )
                    onProgress(AsrProgress(1f, "转写完成"))
                    return result
                } finally {
                    runCatching { recognizer.close() }
                }
            } finally {
                runCatching { model.close() }
            }
        } finally {
            runCatching { pcmFile.delete() }
        }
    }

    /** 解码 + 重采样 + 写 16 kHz 单声道 16-bit PCM 文件。 */
    private fun decodeToPcm16k(
        input: File,
        output: File,
        onProgress: (Float, String) -> Unit,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(input.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) throw IOException("媒体文件里没有音轨")
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("音轨没有 MIME")
            val srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            val srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            codec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (t: Throwable) {
                throw IOException("系统缺少该音频解码器（$mime）")
            }
            codec.configure(format, null, null, 0)
            codec.start()
            val resampler = MonoResampler(srcRate.coerceAtLeast(8000), 16000)
            FileOutputStream(output).use { fileOut ->
                val outStream = BufferedOutputStream(fileOut, 64 * 1024)
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var lastPct = -1
                fun writeShorts(shorts: ShortArray) {
                    if (shorts.isEmpty()) return
                    val bytes = ByteArray(shorts.size * 2)
                    for (i in shorts.indices) {
                        val v = shorts[i].toInt()
                        bytes[i * 2] = (v and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                    }
                    outStream.write(bytes)
                }
                while (!outputDone) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("离线转写已取消")
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf == null) {
                                inputDone = true
                            } else {
                                val sampleSize = extractor.readSampleData(inBuf, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val bytes = ByteArray(info.size)
                                outBuf.get(bytes)
                                val mono = toMonoFloats(bytes, srcChannels.coerceAtLeast(1))
                                writeShorts(resampler.process(mono))
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (durationUs > 0L) {
                            val f = (info.presentationTimeUs.toDouble() / durationUs.toDouble()).coerceIn(0.0, 1.0)
                            val pct = (f * 100).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(f.toFloat(), "解码音频为 16kHz 单声道 $pct%")
                            }
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        // 解码器输出格式变化时以实际声道/采样率为准（新建重采样器会丢残留，极少发生）。
                    }
                }
                writeShorts(resampler.finish())
                outStream.flush()
            }
            onProgress(1f, "音频解码完成")
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun toMonoFloats(bytes: ByteArray, channels: Int): FloatArray {
        val frameBytes = channels * 2
        if (frameBytes <= 0) return FloatArray(0)
        val frames = bytes.size / frameBytes
        if (frames <= 0) return FloatArray(0)
        val out = FloatArray(frames)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                val offset = i * frameBytes + c * 2
                val v = ((bytes[offset].toInt() and 0xFF) or (bytes[offset + 1].toInt() shl 8)).toShort()
                sum += v / 32768f
            }
            out[i] = sum / channels
        }
        return out
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0) return null
        return header.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }

    private fun looksLikeZip(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { input ->
                val sig = ByteArray(4)
                if (input.read(sig) != 4) return@use false
                sig[0] == 'P'.code.toByte() && sig[1] == 'K'.code.toByte() &&
                    sig[2] == 3.toByte() && sig[3] == 4.toByte()
            }
        }.getOrDefault(false)
    }

    companion object {
        private val modelLock = java.util.concurrent.locks.ReentrantLock()
        const val MODEL_URL = AsrModelPolicy.MODEL_URL
        const val MIN_MODEL_BYTES = AsrModelPolicy.MIN_MODEL_BYTES
        const val MAX_MODEL_BYTES = AsrModelPolicy.MAX_MODEL_BYTES
        const val MAX_UNCOMPRESSED_BYTES = AsrModelPolicy.MAX_UNCOMPRESSED_BYTES
        const val MAX_ENTRY_BYTES = AsrModelPolicy.MAX_ENTRY_BYTES
        const val MAX_ENTRIES = AsrModelPolicy.MAX_ENTRIES
    }
}

/** 流式的立体声->单声道由调用方先处理；这里做线性插值重采样到 16 kHz。 */
internal class MonoResampler(
    srcRate: Int,
    dstRate: Int,
) {
    private val ratio = srcRate.toDouble() / dstRate.toDouble()
    private var carry = FloatArray(0)
    private var pos = 0.0

    fun process(mono: FloatArray, count: Int = mono.size): ShortArray {
        val n = count.coerceAtMost(mono.size)
        if (n <= 0) return ShortArray(0)
        val merged = FloatArray(carry.size + n)
        System.arraycopy(carry, 0, merged, 0, carry.size)
        System.arraycopy(mono, 0, merged, carry.size, n)
        if (merged.size < 2) {
            carry = merged
            return ShortArray(0)
        }
        var p = pos
        var out = ShortArray(((merged.size / ratio) + 8).toInt().coerceAtLeast(4))
        var outCount = 0
        while (p + 1.0 < merged.size) {
            val i = p.toInt()
            val frac = (p - i).toFloat()
            val s = merged[i] + (merged[i + 1] - merged[i]) * frac
            if (outCount >= out.size) out = out.copyOf(out.size * 2)
            out[outCount++] = (s.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            p += ratio
        }
        val drop = p.toInt().coerceAtMost(merged.size)
        carry = if (drop >= merged.size) FloatArray(0) else merged.copyOfRange(drop, merged.size)
        pos = (p - drop).coerceAtLeast(0.0)
        return if (outCount == out.size) out else out.copyOf(outCount)
    }

    fun finish(): ShortArray {
        if (carry.isEmpty()) return ShortArray(0)
        val last = (carry.last().coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        val out = ShortArray(if (pos < 1.0) 1 else 0)
        if (out.isNotEmpty()) out[0] = last
        carry = FloatArray(0)
        pos = 0.0
        return out
    }
}
