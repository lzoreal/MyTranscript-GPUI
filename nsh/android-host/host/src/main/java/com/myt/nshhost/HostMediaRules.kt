package com.myt.nshhost

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure (JVM-testable, no Android framework) rules for the native media bridge:
 * container/MIME/codec naming, WAV16k header bytes, RMS waveform bucketing/silences and the
 * streaming linear resampler used by the MediaCodec decoder.
 */
internal object HostMediaRules {
    private val CONTAINER_ALIASES = mapOf(
        "mp4" to "mp4",
        "m4v" to "mp4",
        "mov" to "mov",
        "m4a" to "m4a",
        "m4b" to "m4a",
        "3gp" to "3gp",
        "3gpp" to "3gp",
        "webm" to "webm",
        "mkv" to "mkv",
        "mp3" to "mp3",
        "wav" to "wav",
        "wave" to "wav",
        "flac" to "flac",
        "ogg" to "ogg",
        "oga" to "ogg",
        "opus" to "ogg",
        "aac" to "aac",
        "amr" to "amr",
        "ts" to "ts",
        "m2ts" to "ts",
        "avi" to "avi",
    )

    fun containerFor(nameHint: String): String {
        val ext = nameHint.substringAfterLast('.', "").trim().lowercase()
        if (ext.isEmpty()) return "bin"
        val mapped = CONTAINER_ALIASES[ext]
        if (mapped != null) return mapped
        return if (ext.length <= 8 && ext.all { it.isLetterOrDigit() }) ext else "bin"
    }

    fun mimeForContainer(container: String, hasVideo: Boolean): String = when (container.lowercase()) {
        "mp4" -> if (hasVideo) "video/mp4" else "audio/mp4"
        "m4a" -> "audio/mp4"
        "mov" -> "video/quicktime"
        "3gp" -> "video/3gpp"
        "webm" -> if (hasVideo) "video/webm" else "audio/webm"
        "mkv" -> "video/x-matroska"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "ogg" -> "audio/ogg"
        "aac" -> "audio/aac"
        "amr" -> "audio/amr"
        "ts" -> "video/mp2t"
        "avi" -> "video/x-msvideo"
        else -> "application/octet-stream"
    }

    fun codecName(mime: String): String {
        val lower = mime.trim().lowercase()
        return when (lower) {
            "video/avc", "video/h264" -> "h264"
            "video/hevc", "video/h265" -> "hevc"
            "video/h263" -> "h263"
            "video/mp4v-es" -> "mpeg4"
            "video/vp8" -> "vp8"
            "video/vp9" -> "vp9"
            "video/av01" -> "av1"
            "video/mpeg2" -> "mpeg2"
            "audio/mp4a-latm" -> "aac"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/opus" -> "opus"
            "audio/vorbis" -> "vorbis"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/raw" -> "pcm"
            "audio/ac3" -> "ac3"
            "audio/eac3" -> "eac3"
            "audio/amr-wb" -> "amr-wb"
            "audio/amr-nb", "audio/amr" -> "amr-nb"
            "audio/aac" -> "aac"
            else -> lower.substringAfter('/', lower).ifBlank { "unknown" }
        }
    }

    /** 44-byte RIFF/WAVE PCM header (little-endian). */
    fun wavHeader(dataBytes: Int, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val blockAlign = channels * bitsPerSample / 8
        val byteRate = sampleRate * blockAlign
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
    }

    fun clampFrameWidth(maxWidth: Int): Int = if (maxWidth <= 0) 640 else maxWidth.coerceIn(64, 4096)

    /** Applies container rotation (90/270 swap width/height); non-positive sizes pass through untouched. */
    fun orientedVideoSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width to height
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return if (normalized == 90 || normalized == 270) height to width else width to height
    }

    fun clampBucketMs(bucketMs: Int): Int = if (bucketMs <= 0) 50 else bucketMs.coerceIn(10, 2000)

    /** Silent intervals (< [SILENT_RMS], at least [SILENT_MIN_SECS]) computed from RMS peaks. */
    fun silencesFromPeaks(peaks: List<Float>, stepSecs: Double): List<Pair<Double, Double>> {
        val step = max(0.001, stepSecs)
        val out = ArrayList<Pair<Double, Double>>()
        var runStart = -1
        for (i in peaks.indices) {
            if (peaks[i] < SILENT_RMS) {
                if (runStart < 0) runStart = i
            } else if (runStart >= 0) {
                val a = runStart * step
                val b = i * step
                if (b - a >= SILENT_MIN_SECS) out.add(a to b)
                runStart = -1
            }
        }
        if (runStart >= 0) {
            val a = runStart * step
            val b = peaks.size * step
            if (b - a >= SILENT_MIN_SECS) out.add(a to b)
        }
        return out
    }

    const val SILENT_RMS = 0.0056
    const val SILENT_MIN_SECS = 1.2
}

/**
 * Streaming linear-interpolation resampler: accepts mono float samples at a source rate and emits
 * 16-bit target-rate samples through [sink] in chunks (no full-PCM buffering).
 */
internal class MonoResampler(val targetRate: Int) {
    private var hasPrev = false
    private var prev = 0f
    private var prevT = 0.0
    private var activeRate = 0
    private var inIndex = 0L
    private var outIndex = 0L
    private var peakValue = 0.0
    private val chunk = ShortArray(1024)
    private var chunkCount = 0

    var sink: ((ShortArray, Int) -> Unit)? = null
    val samples: Long get() = outIndex
    val peak: Double get() = peakValue

    fun accept(sample: Float, sourceRate: Int) {
        if (sourceRate <= 0) return
        val t = inIndex.toDouble() / sourceRate
        inIndex++
        if (!hasPrev) {
            activeRate = sourceRate
            prev = sample
            prevT = t
            hasPrev = true
            return
        }
        if (activeRate != sourceRate) {
            activeRate = sourceRate
            prev = sample
            prevT = t
            return
        }
        val dt = t - prevT
        if (dt <= 0.0) {
            prev = sample
            prevT = t
            return
        }
        var nextT = outIndex.toDouble() / targetRate
        while (nextT <= t + 1e-12) {
            val frac = ((nextT - prevT) / dt).coerceIn(0.0, 1.0).toFloat()
            emit(prev + (sample - prev) * frac)
            outIndex++
            nextT = outIndex.toDouble() / targetRate
        }
        prev = sample
        prevT = t
    }

    private fun emit(value: Float) {
        val clamped = when {
            value.isNaN() -> 0f
            value > 1f -> 1f
            value < -1f -> -1f
            else -> value
        }
        val a = abs(clamped.toDouble())
        if (a > peakValue) peakValue = a
        chunk[chunkCount++] = (clamped * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        if (chunkCount >= chunk.size) flush()
    }

    fun flush() {
        if (chunkCount > 0) {
            sink?.invoke(chunk, chunkCount)
            chunkCount = 0
        }
    }

    fun finish() = flush()
}
