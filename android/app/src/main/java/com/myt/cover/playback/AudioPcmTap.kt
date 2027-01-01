package com.myt.cover.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.myt.cover.data.MonoResampler
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 播放器音频输出抽头（直播电台实时识别用）：
 * [TapAudioSink] 在播放服务里把 ExoPlayer 解码后的 PCM 顺手复制一份、转成 16 kHz 单声道后推给这里，
 * 识别线程按 5 秒一批取走喂本机 Vosk。只服务直播流（HLS / ICY / 分片 MP3/AAC 都能拿到同一路 PCM，
 * 不另开第二条连接、也不依赖格式）；单集实时识别仍走解码预读（可提前 N 秒）。
 */
object AudioPcmTap {
    /** 队列上限 20 秒：常驻内存约 0.64MB（原 120 秒 3.84MB），且直播实时识别只关心最近几秒。 */
    internal const val MAX_SAMPLES = 16_000L * 20
    /** 积压超过 12 秒视为识别线程已明显落后，下次取数前丢弃陈旧音频。 */
    internal const val STALE_THRESHOLD_SAMPLES = 16_000L * 12
    /** 丢弃陈旧积压后保留的最新窗口（5 秒，正好一个识别批次）。 */
    internal const val STALE_KEEP_SAMPLES = 16_000L * 5

    private val lock = Any()
    private var active = false
    private val chunks = ArrayDeque<ShortArray>()
    private var headOffset = 0
    private var buffered = 0L

    fun start() = synchronized(lock) {
        active = true
        chunks.clear()
        headOffset = 0
        buffered = 0L
    }

    fun stop() = synchronized(lock) {
        active = false
        chunks.clear()
        headOffset = 0
        buffered = 0L
    }

    fun isActive(): Boolean = synchronized(lock) { active }

    /** 音频线程调用：推入一段 16 kHz 单声道 16-bit PCM；未开启抽头时直接丢弃。 */
    fun push(samples: ShortArray) {
        if (samples.isEmpty()) return
        synchronized(lock) {
            if (!active) return
            if (samples.size >= MAX_SAMPLES) {
                chunks.clear()
                headOffset = 0
                chunks.addLast(samples.copyOfRange(samples.size - MAX_SAMPLES.toInt(), samples.size))
                buffered = MAX_SAMPLES
                return
            }
            chunks.addLast(samples)
            buffered += samples.size
            while (buffered > MAX_SAMPLES && chunks.isNotEmpty()) {
                val dropped = chunks.removeFirst()
                buffered -= dropped.size
                if (chunks.isEmpty()) headOffset = 0
            }
        }
    }

    /** 识别线程调用：最多取 [max] 个采样到 [out] 的 [offset] 起始处，返回实际取到的个数（没有就返回 0）。 */
    fun read(out: ShortArray, offset: Int, max: Int): Int {
        if (max <= 0) return 0
        synchronized(lock) {
            var copied = 0
            while (copied < max && chunks.isNotEmpty()) {
                val head = chunks.first()
                val available = head.size - headOffset
                val n = minOf(available, max - copied)
                System.arraycopy(head, headOffset, out, offset + copied, n)
                copied += n
                headOffset += n
                if (headOffset >= head.size) {
                    chunks.removeFirst()
                    headOffset = 0
                }
            }
            buffered -= copied
            return copied
        }
    }

    /**
     * 丢弃陈旧积压：仅当积压超过 [thresholdSamples] 时，丢掉最旧样本只保留最新 [keepSamples] 个，
     * 避免识别线程（模型加载/长尾推理/切台暂停后）继续咀嚼过期音频。返回丢弃的采样数。
     */
    fun dropStale(
        thresholdSamples: Long = STALE_THRESHOLD_SAMPLES,
        keepSamples: Long = STALE_KEEP_SAMPLES,
    ): Long = synchronized(lock) {
        if (buffered <= thresholdSamples) return@synchronized 0L
        val keep = keepSamples.coerceIn(0L, buffered)
        var drop = buffered - keep
        val dropped = drop
        while (drop > 0L && chunks.isNotEmpty()) {
            val head = chunks.first()
            val available = (head.size - headOffset).toLong()
            if (drop >= available) {
                drop -= available
                chunks.removeFirst()
                headOffset = 0
            } else {
                headOffset += drop.toInt()
                drop = 0L
            }
        }
        buffered -= dropped
        dropped
    }

    internal fun bufferedSamples(): Long = synchronized(lock) { buffered }
}

/**
 * 包住 ExoPlayer 真正的 [AudioSink]（DefaultAudioSink）：缓冲被下层真正接收后，把同一段 PCM 复制一份喂给 [AudioPcmTap]。
 * 只在抽头开启时做转换，不影响正常播放路径；`handleBuffer` 的原始 buffer 位置/limit 保持不变。
 *
 * 关键点：`AudioSink.handleBuffer` 在下层写满（AudioTrack 背压）时会返回 false，ExoPlayer 随后会用**同一个 buffer
 * 重试**。只有 `super.handleBuffer` 返回 true（这段音频确实被消费掉）才应抽头，否则同一段音频会被重复送进识别，
 * 导致时间轴跑得比真实播放快、识别内容重复。所以先留一份只读副本，等 super 接收后再转换推送。
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class TapAudioSink(
    delegate: AudioSink,
) : ForwardingAudioSink(delegate) {
    private var encoding = C.ENCODING_PCM_16BIT
    private var channels = 2
    private var sampleRate = 44_100
    private var resampler: MonoResampler? = null
    // 字段级 scratch：音频线程每 buffer 复用同一块 FloatArray 与堆内 ByteBuffer 快照，降低长时间直播 GC 压力。
    private var monoScratch = FloatArray(4_096)
    private var tapHeap: ByteBuffer = ByteBuffer.allocate(8_192)

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        encoding = inputFormat.pcmEncoding
        channels = inputFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputFormat.sampleRate.coerceAtLeast(8_000)
        resampler = if (sampleRate != TARGET_SAMPLE_RATE) MonoResampler(sampleRate, TARGET_SAMPLE_RATE) else null
    }

    override fun reset() {
        resampler = null
        super.reset()
    }

    override fun flush() {
        // 换流 / 重缓冲后重采样器残留的旧采样作废，避免把上一段尾巴拼到新流上。
        resampler = if (sampleRate == TARGET_SAMPLE_RATE) resampler else MonoResampler(sampleRate, TARGET_SAMPLE_RATE)
        super.flush()
    }

    override fun handleBuffer(inputBuffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // 不能把 inputBuffer.duplicate() 留到 super.handleBuffer 之后再读：ExoPlayer 会在消费后释放这块
        // DirectByteBuffer（再读会抛 "buffer has been freed"），也不能缓存它的副本跨 buffer 复用。
        // 这里在交给下层前把当前窗口拷进堆内复用缓冲区，等下层真正接收（返回 true）后再抽头。
        var tapBuf: ByteBuffer? = null
        if (AudioPcmTap.isActive()) {
            val remaining = inputBuffer.remaining()
            if (remaining > 0) {
                if (tapHeap.capacity() < remaining) {
                    var cap = tapHeap.capacity()
                    while (cap < remaining) cap = if (cap > Int.MAX_VALUE / 2) remaining else cap * 2
                    tapHeap = ByteBuffer.allocate(cap)
                }
                val copy = tapHeap
                copy.clear()
                inputBuffer.duplicate().get(copy.array(), 0, remaining)
                copy.position(0)
                copy.limit(remaining)
                tapBuf = copy
            }
        }
        val accepted = super.handleBuffer(inputBuffer, presentationTimeUs, encodedAccessUnitCount)
        // 返回 false = 下层没吃下、ExoPlayer 会拿同一个 buffer 重试；此时不能抽头，否则重复。
        if (!accepted || tapBuf == null) return accepted
        runCatching { tap(tapBuf) }
        return true
    }

    private fun tap(buffer: ByteBuffer) {
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        if (buffer.remaining() <= 0) return
        val monoCount = when (encoding) {
            C.ENCODING_PCM_FLOAT -> readFloats(buffer, channels)
            C.ENCODING_PCM_8BIT -> readBytes(buffer, channels)
            else -> readShorts(buffer, channels)
        }
        if (monoCount <= 0) return
        val shorts = if (sampleRate == TARGET_SAMPLE_RATE) {
            val out = ShortArray(monoCount)
            for (i in 0 until monoCount) {
                out[i] = (monoScratch[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            out
        } else {
            val r = resampler ?: MonoResampler(sampleRate, TARGET_SAMPLE_RATE).also { resampler = it }
            r.process(monoScratch, monoCount)
        }
        if (shorts.isNotEmpty()) AudioPcmTap.push(shorts)
    }

    private fun ensureMonoScratch(frames: Int) {
        if (monoScratch.size < frames) monoScratch = FloatArray(maxOf(frames, monoScratch.size * 2))
    }

    private fun readShorts(buf: ByteBuffer, ch: Int): Int {
        val sb = buf.asShortBuffer()
        val frames = sb.remaining() / ch
        if (frames <= 0) return 0
        ensureMonoScratch(frames)
        val out = monoScratch
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until ch) sum += sb.get() / 32768f
            out[i] = sum / ch
        }
        return frames
    }

    private fun readFloats(buf: ByteBuffer, ch: Int): Int {
        val fb = buf.asFloatBuffer()
        val frames = fb.remaining() / ch
        if (frames <= 0) return 0
        ensureMonoScratch(frames)
        val out = monoScratch
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until ch) sum += fb.get()
            out[i] = sum / ch
        }
        return frames
    }

    private fun readBytes(buf: ByteBuffer, ch: Int): Int {
        val frames = buf.remaining() / ch
        if (frames <= 0) return 0
        ensureMonoScratch(frames)
        val out = monoScratch
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until ch) sum += ((buf.get().toInt() and 0xFF) - 128) / 128f
            out[i] = sum / ch
        }
        return frames
    }

    companion object {
        const val TARGET_SAMPLE_RATE = 16_000
    }
}