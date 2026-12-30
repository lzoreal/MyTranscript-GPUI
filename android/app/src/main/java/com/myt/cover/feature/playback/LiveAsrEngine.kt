package com.myt.cover.feature.playback

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.myt.cover.data.MonoResampler
import com.myt.cover.data.NetKind
import com.myt.cover.data.NetRoute
import com.myt.cover.playback.LiveAsrRules
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max

/** 一次实时识别会话需要的音频来源与播放位置回调（全部线程安全：读的是主线程维护的快照）。 */
data class LiveAsrRequest(
    val url: String,
    val anchorSec: Double,
    val positionMs: () -> Long,
    val durationMs: () -> Long,
    val leadSecs: () -> Int,
    /** 进度跳转信号：每次明确 seek 自增；识别线程发现变化就重锚时间轴、清空 PCM 并重置识别器。 */
    val seekEpoch: () -> Long = { 0L },
    /** 本次跳转的目标位置（毫秒），与 [seekEpoch] 配套读取。 */
    val seekAnchorMs: () -> Long = { 0L },
    /** 开启会话时的 [seekEpoch] 值：只有之后发生的跳转才触发重锚。 */
    val initialSeekEpoch: Long = 0L,
)

/** 识别线程向 UI 回传：`onBatch` 对应桌面端 LiveAsr Ok(text)（text 为空 = 仅上报进度），`onError` 对应 Err。 */
interface LiveAsrListener {
    fun onBatch(atSec: Double, aheadSec: Double, text: String)
    fun onError(message: String)
}

interface LiveAsrEngine {
    fun isModelReady(): Boolean
    fun start(request: LiveAsrRequest, listener: LiveAsrListener)
    fun stop()
}

/**
 * Android 端的流式实时识别引擎（对齐桌面端 `src/app/live.rs` 的 live_worker）：
 * 解码预读线程从当前集音频地址（已下载本地文件或在线 HTTP 流）按锚点流式解码出 16 kHz 单声道 PCM，
 * 缓存受「播放位置 + 提前量 + 20 秒」限制；识别线程每 5 秒取一批喂给本机 Vosk 英文小模型，
 * 只在批末尾进入「播放位置 + 提前量」范围时处理，结果带正片起始时间上报。
 * 播放位置发生跳变（拖动进度 / 上下一句 / 广告跳过 / 循环）时自动更换时间轴、清空 PCM 缓冲并重置识别器。
 */
class AndroidLiveAsrEngine(
    private val modelDir: File,
    private val modelReadyCheck: () -> Boolean,
) : LiveAsrEngine {
    private val current = AtomicReference<LiveAsrWorker?>(null)

    override fun isModelReady(): Boolean = modelReadyCheck()

    override fun start(request: LiveAsrRequest, listener: LiveAsrListener) {
        // 旧会话先取消；新会话的识别线程要等旧识别器真正退出后再创建 Recognizer，
        // 避免快速重开时两个 Vosk 会话并存（Model 本身已由 VoskModelPool 共享）。
        val prev = current.getAndSet(null)
        prev?.cancel()
        val worker = LiveAsrWorker(modelDir, request, listener, prev?.doneLatch)
        current.set(worker)
        worker.start()
    }

    override fun stop() {
        current.getAndSet(null)?.cancel()
    }
}

private const val TARGET_RATE = 16_000
/** 解码缓冲相对「播放位置 + 提前量」再多预读的秒数（保证识别线程有下一批可拿，又不会无限预解码）。 */
private const val DECODE_MARGIN_SEC = 20.0

private class LiveAsrWorker(
    private val modelDir: File,
    private val request: LiveAsrRequest,
    private val listener: LiveAsrListener,
    private val prevDone: java.util.concurrent.CountDownLatch? = null,
) {
    /** 当前会话识别线程真正结束（含原生识别器 close）后才倒计数，供下一会话串行等待。 */
    val doneLatch = java.util.concurrent.CountDownLatch(1)
    private val cancelled = AtomicBoolean(false)
    private val generation = AtomicLong(1L)
    private val anchorSec = AtomicReference(request.anchorSec.coerceAtLeast(0.0))
    private val decodeError = AtomicReference<String?>(null)
    private val decodeEof = AtomicBoolean(false)
    private val queue = PcmQueue(request.anchorSec.coerceAtLeast(0.0))
    private val activeDecoder = AtomicReference<PcmDecoder?>(null)
    private var decoderThread: Thread? = null
    private var workerThread: Thread? = null

    fun start() {
        decoderThread = Thread({ decoderLoop() }, "live-asr-decode").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
            start()
        }
        workerThread = Thread({ workerLoop() }, "live-asr-recognize").apply {
            isDaemon = true
            start()
        }
    }

    fun cancel() {
        cancelled.set(true)
        activeDecoder.get()?.abort()
        decoderThread?.interrupt()
        workerThread?.interrupt()
    }

    // ------------------------------------------------------------------ 解码预读线程

    private fun decoderLoop() {
        var decoder: PcmDecoder? = null
        var openedGen = -1L
        try {
            while (!cancelled.get()) {
                val gen = generation.get()
                if (gen != openedGen) {
                    decoder?.close()
                    decoder = null
                    activeDecoder.set(null)
                    decodeEof.set(false)
                    decoder = PcmDecoder(request.url, anchorSec.get()).also { activeDecoder.set(it) }
                    openedGen = gen
                }
                val d = decoder ?: continue
                if (decodeEof.get()) {
                    // 已解码到结尾：保持线程存活，等待 seek 换代后重新打开。
                    sleepQuietly(120)
                    continue
                }
                // 背压：最多预读到「播放位置 + max(提前量, 0) + 20 秒」，再多就等播放推进。
                val posSec = request.positionMs() / 1000.0
                val lead = LiveAsrRules.clampLead(request.leadSecs())
                val limitSec = posSec + max(lead, 0) + DECODE_MARGIN_SEC
                if (queue.bufferedEndSec() >= limitSec) {
                    sleepQuietly(80)
                    continue
                }
                val genBefore = generation.get()
                val status = try {
                    d.step { samples ->
                        if (!cancelled.get() && generation.get() == genBefore) {
                            queue.append(samples, d.actualStartSec)
                        }
                    }
                } catch (t: Throwable) {
                    if (cancelled.get()) break
                    if (generation.get() != genBefore) continue
                    throw t
                }
                if (generation.get() != genBefore) continue
                if (status == PcmDecoder.EOS) {
                    d.finishResampler { samples ->
                        if (!cancelled.get() && generation.get() == genBefore) queue.append(samples, null)
                    }
                    decodeEof.set(true)
                } else if (status == PcmDecoder.IDLE) {
                    sleepQuietly(5)
                }
            }
        } catch (t: Throwable) {
            if (!cancelled.get()) {
                decodeError.set(friendlyMessage(t))
            }
        } finally {
            runCatching { decoder?.close() }
            activeDecoder.set(null)
        }
    }

    // ------------------------------------------------------------------ 识别线程

    private fun workerLoop() {
        var recognizer: VoskBatchRecognizer? = null
        try {
            // 等上一会话的识别器关闭（带上限，避免异常情况永久等待）；中断 = 本会话被取消。
            val prev = prevDone
            if (prev != null) {
                runCatching { prev.await(PREV_SESSION_WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS) }
                if (cancelled.get()) return
            }
            recognizer = try {
                VoskBatchRecognizer(modelDir)
            } catch (t: Throwable) {
                if (!cancelled.get()) {
                    listener.onError("模型加载失败：${t.message ?: t.javaClass.simpleName}")
                }
                return
            }
            var lastEpoch = request.initialSeekEpoch
            var lastBeat = System.nanoTime() - 1_000_000_000L
            while (!cancelled.get()) {
                val pos = request.positionMs() / 1000.0
                val dur = request.durationMs() / 1000.0
                // 明确的进度跳转（拖动进度条 / 跳句 / 广告跳过 / 循环）：旧缓冲作废，重锚时间轴并重置 Vosk。
                // 不靠播放位置差值猜测：网络缓冲后追赶、500ms 快照粒度都会造成位置突跳，误判会把刚预读的
                // 音频反复作废（表现就是「已提前 N 秒」永远追不上去、时间戳乱序）。
                val epoch = request.seekEpoch()
                if (epoch != lastEpoch) {
                    lastEpoch = epoch
                    val anchor = (request.seekAnchorMs() / 1000.0).coerceAtLeast(0.0)
                    anchorSec.set(anchor)
                    generation.incrementAndGet()
                    queue.reset(anchor)
                    decodeError.set(null)
                    decodeEof.set(false)
                    // 断开旧解码器可能正阻塞在网络读取上的连接，让它立刻看到换代并重锚。
                    activeDecoder.get()?.abort()
                    runCatching { recognizer.reset() }
                    lastBeat = System.nanoTime() - 1_000_000_000L
                }

                // 每轮都读当前提前量：设置页改「实时字幕提前量」立即生效，不必停止再重开。
                val lead = LiveAsrRules.clampLead(request.leadSecs())
                val target = LiveAsrRules.targetSec(pos, lead, dur)
                var didWork = false

                while (!cancelled.get() && queue.available() >= LiveAsrRules.CHUNK_SAMPLES) {
                    val headT0 = queue.headTimeSec()
                    val endT = headT0 + LiveAsrRules.CHUNK_SEC
                    if (!LiveAsrRules.shouldProcessBatch(endT, target)) break
                    if (LiveAsrRules.isStaleBatch(endT, pos, lead)) {
                        // 模型太慢，这段已远落在播放头后面：整批丢弃，优先追上播放位置。
                        queue.discard(LiveAsrRules.CHUNK_SAMPLES)
                        didWork = true
                        continue
                    }
                    val batch = queue.take(LiveAsrRules.CHUNK_SAMPLES)
                    val at = headT0
                    val ahead = max(0.0, endT - pos)
                    didWork = true
                    val rms = LiveAsrRules.rms(batch)
                    if (rms < LiveAsrRules.SILENCE_RMS) {
                        // 静音不送模型，但仍上报进度（对齐桌面端）。
                        if (!cancelled.get()) listener.onBatch(at, ahead, "")
                        lastBeat = System.nanoTime()
                        continue
                    }
                    val texts = try {
                        recognizer.feed(batch)
                    } catch (t: Throwable) {
                        if (!cancelled.get()) {
                            listener.onError(t.message ?: t.javaClass.simpleName)
                        }
                        return
                    }
                    if (cancelled.get()) break
                    if (texts.isEmpty()) {
                        listener.onBatch(at, ahead, "")
                    } else {
                        texts.forEachIndexed { index, text ->
                            listener.onBatch(
                                if (index == 0) at else at + LiveAsrRules.CHUNK_SEC,
                                ahead,
                                text,
                            )
                        }
                    }
                    lastBeat = System.nanoTime()
                }

                if (!didWork && !cancelled.get()) {
                    val decodeErr = decodeError.get()
                    if (decodeErr != null) {
                        listener.onError(decodeErr)
                        return
                    }
                    // 没活干时每 ~400ms 报一次领先秒数，进度条随播放位置连续回落（对齐桌面端）。
                    val now = System.nanoTime()
                    if (now - lastBeat >= 400_000_000L) {
                        val doneT = queue.headTimeSec()
                        listener.onBatch(doneT, max(0.0, doneT - pos), "")
                        lastBeat = now
                    }
                    sleepQuietly(120)
                }
            }
        } catch (_: InterruptedException) {
            // 取消
        } catch (t: Throwable) {
            if (!cancelled.get()) {
                listener.onError(t.message ?: t.javaClass.simpleName)
            }
        } finally {
            runCatching { recognizer?.close() }
            doneLatch.countDown()
        }
    }
}

private const val PREV_SESSION_WAIT_SECONDS = 8L
private const val MAX_REDIRECTS = 5

/** 连续 16 kHz 单声道 PCM 缓冲：记录缓冲首采样的正片时间（秒），支持追加 / 预看 / 取批 / 丢弃 / 重置。 */
internal class PcmQueue(anchorSec: Double) {
    private val lock = Any()
    private val chunks = ArrayDeque<ShortArray>()
    private var bufferedSamples = 0L
    private var headTimeSamples = anchorSec.coerceAtLeast(0.0) * TARGET_RATE
    private var firstAppendPending = true

    fun reset(anchorSec: Double) = synchronized(lock) {
        chunks.clear()
        bufferedSamples = 0L
        headTimeSamples = anchorSec.coerceAtLeast(0.0) * TARGET_RATE
        firstAppendPending = true
    }

    /**
     * 追加解码出的 16k 单声道采样。`actualStartSec` 只在重置后的第一段生效（解码器实际输出的
     * 首采样时间，可能因 sync 帧略早于锚点）；为 null 或超出合理范围时退回锚点时间。
     */
    fun append(samples: ShortArray, actualStartSec: Double?) = synchronized(lock) {
        if (samples.isEmpty()) return@synchronized
        if (firstAppendPending) {
            firstAppendPending = false
            val anchor = headTimeSamples / TARGET_RATE
            if (actualStartSec != null && abs(actualStartSec - anchor) <= 40.0) {
                headTimeSamples = actualStartSec * TARGET_RATE
            }
        }
        chunks.addLast(samples)
        bufferedSamples += samples.size
    }

    fun available(): Long = synchronized(lock) { bufferedSamples }

    fun headTimeSec(): Double = synchronized(lock) { headTimeSamples / TARGET_RATE }

    fun bufferedEndSec(): Double = synchronized(lock) { (headTimeSamples + bufferedSamples) / TARGET_RATE }

    fun take(n: Int): ShortArray = synchronized(lock) {
        val out = ShortArray(n)
        var copied = 0
        while (copied < n && chunks.isNotEmpty()) {
            val head = chunks.first()
            val need = n - copied
            if (head.size <= need) {
                System.arraycopy(head, 0, out, copied, head.size)
                copied += head.size
                chunks.removeFirst()
            } else {
                System.arraycopy(head, 0, out, copied, need)
                chunks[0] = head.copyOfRange(need, head.size)
                copied += need
            }
        }
        bufferedSamples -= copied
        headTimeSamples += copied
        out
    }

    fun discard(n: Int) = synchronized(lock) {
        var left = n
        while (left > 0 && chunks.isNotEmpty()) {
            val head = chunks.first()
            if (head.size <= left) {
                left -= head.size
                chunks.removeFirst()
                bufferedSamples -= head.size
                headTimeSamples += head.size
            } else {
                chunks[0] = head.copyOfRange(left, head.size)
                bufferedSamples -= left
                headTimeSamples += left
                left = 0
            }
        }
    }
}

/**
 * 单批识别器：对一段 5 秒 16k 单声道 PCM 喂 Vosk，返回本次新产生的文本片段（已确认句子 + 末尾 partial）。
 * 拆成片段而不是拼成一整串，是为了让上层 `LiveAsrRules.pushLine` 的「前缀增长就地覆盖」语义
 * 能干净地区分「已确认句子」与「还在增长的当前句」。
 */
internal class VoskBatchRecognizer(modelDir: File) : java.io.Closeable {
    // 模型走进程级共享池，只随 Recognizer 生命周期开关识别器，不关闭共享 Model。
    private val model = VoskModelPool.acquire(modelDir)
    private val recognizer = Recognizer(model, TARGET_RATE.toFloat()).apply { setWords(true) }

    fun reset() {
        recognizer.reset()
    }

    fun feed(batch: ShortArray): List<String> {
        val finals = ArrayList<String>()
        var offset = 0
        while (offset < batch.size) {
            val n = minOf(4_000, batch.size - offset)
            val slice = if (offset == 0 && n == batch.size) batch else batch.copyOfRange(offset, offset + n)
            val ended = recognizer.acceptWaveForm(slice, n)
            if (ended) {
                val text = extractText(recognizer.result)
                if (text.isNotBlank()) finals.add(text)
            }
            offset += n
        }
        val partial = runCatching { JSONObject(recognizer.partialResult).optString("partial").trim() }
            .getOrDefault("")
        if (partial.isNotBlank()) finals.add(partial)
        return finals
    }

    private fun extractText(json: String?): String {
        val raw = json?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return ""
        val text = obj.optString("text").trim()
        if (text.isNotEmpty()) return text
        val arr = obj.optJSONArray("result") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val word = arr.optJSONObject(i)?.optString("word")?.trim().orEmpty()
            if (word.isEmpty()) continue
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(word)
        }
        return sb.toString()
    }

    override fun close() {
        runCatching { recognizer.close() }
    }
}

/**
 * 音频流解码器：MediaExtractor + MediaCodec 解码 → 单声道 → 重采样 16 kHz 16-bit PCM。
 * 支持已下载本地文件与在线 HTTP(S) 音频（经 [RemoteMediaDataSource] 以 Range 随机读取）。
 */
private class PcmDecoder(
    url: String,
    anchorSec: Double,
) {
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null
    private val remote: RemoteMediaDataSource?
    private var srcChannels = 2
    private var resampler: MonoResampler
    private var inputDone = false
    private var outputDone = false
    private var firstPtsUs: Long? = null
    private val info = MediaCodec.BufferInfo()

    /** 解码器实际输出的首采样时间（秒）；首段输出前为 null。 */
    val actualStartSec: Double?
        get() = firstPtsUs?.let { it / 1_000_000.0 }

    init {
        val localPath = localPathForAudioUrl(url)
        if (localPath != null) {
            extractor.setDataSource(localPath)
            remote = null
        } else {
            val ds = RemoteMediaDataSource(url)
            remote = ds
            extractor.setDataSource(ds)
        }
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
        if (trackIndex < 0 || format == null) {
            extractor.release()
            throw IOException("媒体文件里没有音轨")
        }
        extractor.selectTrack(trackIndex)
        val anchorUs = (anchorSec.coerceAtLeast(0.0) * 1_000_000.0).toLong()
        extractor.seekTo(anchorUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("音轨没有 MIME")
        val srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else {
            44_100
        }
        srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else {
            2
        }
        val decoder = try {
            MediaCodec.createDecoderByType(mime)
        } catch (t: Throwable) {
            throw IOException("系统缺少该音频解码器（$mime）")
        }
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()
        resampler = MonoResampler(srcRate.coerceAtLeast(8_000), TARGET_RATE)
    }

    /**
     * 推进解码一步：返回 [PRODUCED] 表示可能产出 PCM（通过 out 回调），[IDLE] 表示暂无输出，
     * [EOS] 表示解码流结束。
     */
    fun step(out: (ShortArray) -> Unit): Int {
        if (outputDone) return EOS
        val decoder = codec ?: return EOS
        if (!inputDone) {
            val inIdx = decoder.dequeueInputBuffer(5_000)
            if (inIdx >= 0) {
                val inBuf = decoder.getInputBuffer(inIdx)
                if (inBuf == null) {
                    inputDone = true
                } else {
                    val sampleSize = extractor.readSampleData(inBuf, 0)
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime.coerceAtLeast(0L), 0)
                        extractor.advance()
                    }
                }
            }
        }
        val outIdx = decoder.dequeueOutputBuffer(info, 5_000)
        if (outIdx >= 0) {
            var produced = false
            if (info.size > 0) {
                val outBuf = decoder.getOutputBuffer(outIdx)
                if (outBuf != null) {
                    if (firstPtsUs == null) firstPtsUs = info.presentationTimeUs
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size)
                    outBuf.get(bytes)
                    val mono = bytesToMonoFloats(bytes, srcChannels.coerceAtLeast(1))
                    val shorts = resampler.process(mono)
                    if (shorts.isNotEmpty()) {
                        out(shorts)
                        produced = true
                    }
                }
            }
            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            decoder.releaseOutputBuffer(outIdx, false)
            if (eos) {
                outputDone = true
                return EOS
            }
            return if (produced) PRODUCED else IDLE
        }
        return IDLE
    }

    fun finishResampler(out: (ShortArray) -> Unit) {
        val tail = resampler.finish()
        if (tail.isNotEmpty()) out(tail)
    }

    /** 取消时从其它线程调用：断开正在阻塞读取的 HTTP 连接，让解码线程尽快醒来。 */
    fun abort() {
        remote?.close()
    }

    fun close() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        codec = null
        runCatching { remote?.close() }
        runCatching { extractor.release() }
    }

    companion object {
        const val IDLE = 0
        const val PRODUCED = 1
        const val EOS = 2
    }
}

private fun bytesToMonoFloats(bytes: ByteArray, channels: Int): FloatArray {
    val frameBytes = channels * 2
    if (frameBytes <= 0) return FloatArray(0)
    val frames = bytes.size / frameBytes
    if (frames <= 0) return FloatArray(0)
    val out = FloatArray(frames)
    for (i in 0 until frames) {
        var sum = 0f
        for (c in 0 until channels) {
            val offset = i * frameBytes + c * 2
            // 小端 16-bit PCM 采样（与离线解码一致）。
            val v = ((bytes[offset].toInt() and 0xFF) or (bytes[offset + 1].toInt() shl 8)).toShort()
            sum += v / 32768f
        }
        out[i] = sum / channels
    }
    return out
}

internal fun localPathForAudioUrl(url: String): String? {
    val raw = url.trim()
    if (raw.isEmpty()) return null
    if (raw.startsWith("/")) return raw
    if (!raw.startsWith("file:", ignoreCase = true)) return null
    return runCatching { java.net.URI(raw).path }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: raw.removePrefix("file://").let { if (it.startsWith("/")) it else "/$it" }
}

/**
 * 把 HTTP(S) 音频包装成 [MediaDataSource]，让 MediaExtractor 可以像读本地文件一样随机读取在线流：
 * 顺序解码时复用同一条 Range 连接持续流式读取；seek / 回读时按新偏移重新发起 `Range: bytes=N-`；
 * 服务器不支持 Range（回 200）时自动退化为从 0 字节顺序跳过到目标偏移。经 [NetRoute] 遵循网络路由设置。
 */
private class RemoteMediaDataSource(private val url: String) : MediaDataSource() {
    @Volatile private var closed = false
    @Volatile private var activeConn: HttpURLConnection? = null
    private var totalSize: Long = -1L
    private var probed = false
    private var stream: InputStream? = null
    private var streamPos: Long = 0L

    override fun getSize(): Long {
        ensureProbed()
        return totalSize
    }

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed || position < 0L || size <= 0) return -1
        ensureProbed()
        if (totalSize >= 0L && position >= totalSize) return -1
        if (stream == null || position != streamPos) openStreamAt(position)
        val input = stream ?: return -1
        var copied = 0
        try {
            while (copied < size) {
                val n = input.read(buffer, offset + copied, size - copied)
                if (n < 0) {
                    closeStream()
                    break
                }
                if (n == 0) continue
                copied += n
                streamPos += n
            }
        } catch (e: IOException) {
            if (closed) return -1
            closeStream()
            if (copied > 0) return copied
            throw e
        }
        return if (copied > 0) copied else -1
    }

    private fun ensureProbed() {
        if (probed || closed) return
        val conn = openFollowRedirects("bytes=0-0")
        try {
            val code = conn.responseCode
            when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    totalSize = parseContentRangeTotal(conn.getHeaderField("Content-Range")) ?: -1L
                }
                HttpURLConnection.HTTP_OK -> {
                    totalSize = conn.contentLengthLong.takeIf { it > 0L } ?: -1L
                }
                416 -> {
                    totalSize = parseContentRangeTotal(conn.getHeaderField("Content-Range")) ?: 0L
                }
                else -> throw IOException("音频地址 HTTP $code")
            }
            probed = true
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun openStreamAt(position: Long) {
        closeStream()
        var attempts = 0
        while (attempts < 3) {
            attempts++
            val conn = try {
                openFollowRedirects(if (position > 0L) "bytes=$position-" else null)
            } catch (e: IOException) {
                if (attempts < 3) continue
                throw e
            }
            activeConn = conn
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                runCatching { conn.disconnect() }
                activeConn = null
                if (attempts < 3) continue
                throw e
            }
            when {
                code == HttpURLConnection.HTTP_PARTIAL -> {
                    if (totalSize < 0L) {
                        totalSize = parseContentRangeTotal(conn.getHeaderField("Content-Range")) ?: -1L
                    }
                    stream = conn.inputStream
                    streamPos = position
                    return
                }
                code == HttpURLConnection.HTTP_OK -> {
                    // 服务器忽略 Range：从头流式读取并丢弃 position 之前的字节。
                    val input = conn.inputStream
                    if (totalSize < 0L) totalSize = conn.contentLengthLong.takeIf { it > 0L } ?: -1L
                    var toSkip = position
                    if (toSkip > 0L) {
                        val skipBuf = ByteArray(64 * 1024)
                        while (toSkip > 0L) {
                            if (closed) throw IOException("已取消")
                            val want = minOf(skipBuf.size.toLong(), toSkip).toInt()
                            val n = input.read(skipBuf, 0, want)
                            if (n < 0) throw IOException("音频流提前结束")
                            toSkip -= n
                        }
                    }
                    stream = input
                    streamPos = position
                    return
                }
                code == 416 -> {
                    totalSize = parseContentRangeTotal(conn.getHeaderField("Content-Range")) ?: position
                    runCatching { conn.disconnect() }
                    activeConn = null
                    stream = BufferedInputStream(ByteArrayInputStream(ByteArray(0)))
                    streamPos = position
                    return
                }
                code in 500..599 && attempts < 3 -> {
                    runCatching { conn.disconnect() }
                    activeConn = null
                }
                else -> {
                    runCatching { conn.disconnect() }
                    activeConn = null
                    throw IOException("音频地址 HTTP $code")
                }
            }
        }
        throw IOException("音频地址请求失败")
    }

    /**
     * 打开音频请求并手动跟随重定向：HttpURLConnection 自带的 followRedirects 不跨协议
     * （http→https / https→http 会直接返回 301/302），播客与电台 CDN 经常这样跳转，统一在这里跟随，
     * 每一跳都重新带上 Range 与统一请求头（最多 5 跳）。
     */
    private fun openFollowRedirects(rangeHeader: String?): HttpURLConnection {
        var target = url
        var hops = 0
        while (true) {
            val conn = openConnection(target, rangeHeader)
            val code = runCatching { conn.responseCode }.getOrElse { e ->
                runCatching { conn.disconnect() }
                throw e
            }
            if (code !in setOf(301, 302, 303, 307, 308)) return conn
            val location = conn.getHeaderField("Location").orEmpty().trim()
            runCatching { conn.disconnect() }
            if (location.isEmpty() || hops >= MAX_REDIRECTS) {
                throw IOException("音频地址重定向失败（HTTP $code）")
            }
            val next = runCatching { java.net.URL(java.net.URL(target), location).toString() }.getOrNull()
                ?: throw IOException("音频地址重定向地址无效")
            if (!next.startsWith("http://", ignoreCase = true) && !next.startsWith("https://", ignoreCase = true)) {
                throw IOException("不支持的音频重定向地址")
            }
            target = next
            hops++
        }
    }

    private fun openConnection(url: String, rangeHeader: String?): HttpURLConnection {
        val conn = NetRoute.open(url, NetKind.AUDIO) as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (live-asr)")
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (!rangeHeader.isNullOrEmpty()) conn.setRequestProperty("Range", rangeHeader)
        return conn
    }

    private fun closeStream() {
        val input = stream
        stream = null
        runCatching { input?.close() }
        val conn = activeConn
        activeConn = null
        runCatching { conn?.disconnect() }
    }

    override fun close() {
        closed = true
        closeStream()
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0) return null
        return header.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }
}

private fun friendlyMessage(t: Throwable): String {
    val msg = t.message?.trim().orEmpty()
    return when {
        msg.isNotEmpty() -> msg
        t is IOException -> "读取音频失败"
        else -> t.javaClass.simpleName
    }
}

private fun sleepQuietly(ms: Long) {
    try {
        Thread.sleep(ms)
    } catch (_: InterruptedException) {
        // 取消时会被 interrupt，忽略即可
    }
}