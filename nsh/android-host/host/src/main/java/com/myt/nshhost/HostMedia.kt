package com.myt.nshhost

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Base64
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Native Android media bridge (no ffmpeg / python):
 * - `probe`: MediaExtractor/MediaMetadataRetriever metadata (container, tracks, codecs, sizes);
 * - `frame`: MediaMetadataRetriever.getFrameAtTime → scaled JPEG base64;
 * - `analyze`: MediaCodec decode → RMS peaks / silences per bucket (same maths as MediaAudio);
 * - `wav16k`: MediaCodec decode + streaming linear resample → 16 kHz mono 16-bit WAV.
 *
 * Every entry returns the same JSON shape as the `myt-core` MediaVideo/MediaAudio results
 * (`ok` / `errorCode` / `error`), never throws to the host channel and never fabricates
 * frames or audio.
 */
internal object HostMedia {
    private const val MAX_INPUT_BYTES = 256L * 1024 * 1024
    private const val MAX_WAV_BYTES = 512L * 1024 * 1024
    private const val MAX_WAV_BASE64_BYTES = 16L * 1024 * 1024
    private const val MAX_ANALYZE_PEAKS = 400_000
    private const val DECODE_TIMEOUT_NANOS = 180_000_000_000L
    private const val TARGET_RATE = 16_000
    private val sequence = AtomicLong(0)

    internal class MediaHostException(val code: String, message: String) : RuntimeException(message)

    internal class PreparedWav(val file: File, val samples: Long) {
        val durationSecs: Double get() = samples.toDouble() / TARGET_RATE
    }

    /** Decodes any supported media input to a temporary 16 kHz mono WAV (used by the ASR job). */
    internal fun prepareWav16k(context: Context, map: Map<String, Any?>?): PreparedWav {
        val resolved = resolveInput(context, map, "audio")
        val out = File(tempDir(context), "asr-${SystemClock.elapsedRealtime()}-${sequence.incrementAndGet()}.wav")
        try {
            val stats = decodeToWav16k(resolved.file, out)
            return PreparedWav(out, stats.samples)
        } catch (e: Throwable) {
            runCatching { out.delete() }
            throw e
        } finally {
            if (resolved.temp) runCatching { resolved.file.delete() }
        }
    }

    private class ResolvedInput(val file: File, val temp: Boolean, val name: String)

    // ---------- host.call entry points ----------

    fun probe(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        var resolved: ResolvedInput? = null
        return try {
            resolved = resolveInput(context, map, "media")
            probeFile(resolved)
        } catch (e: MediaHostException) {
            rawFailure(e.code, e.message ?: "媒体探测失败")
        } catch (e: Throwable) {
            rawFailure("internal", "媒体探测失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (resolved?.temp == true) runCatching { resolved!!.file.delete() }
        }
    }

    fun frame(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val timeSecs = HostJson.double(map, "timeSecs", 0.0)
        val maxWidth = HostMediaRules.clampFrameWidth(HostJson.int(map, "maxWidth", 640))
        if (!timeSecs.isFinite() || timeSecs < 0.0) {
            return frameFailure("invalid_input", "抽帧时间必须是非负秒数", timeSecs)
        }
        var resolved: ResolvedInput? = null
        return try {
            resolved = resolveInput(context, map, "video")
            extractFrame(resolved, timeSecs, maxWidth)
        } catch (e: MediaHostException) {
            frameFailure(e.code, e.message ?: "视频抽帧失败", timeSecs)
        } catch (e: Throwable) {
            frameFailure("ffmpeg_failed", "视频抽帧失败：${e.message ?: e.javaClass.simpleName}", timeSecs)
        } finally {
            if (resolved?.temp == true) runCatching { resolved!!.file.delete() }
        }
    }

    fun analyze(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val bucketMs = HostMediaRules.clampBucketMs(HostJson.int(map, "bucketMs", 50))
        var resolved: ResolvedInput? = null
        return try {
            resolved = resolveInput(context, map, "audio")
            analyzeFile(resolved, bucketMs)
        } catch (e: MediaHostException) {
            rawFailure(e.code, e.message ?: "音频分析失败")
        } catch (e: Throwable) {
            rawFailure("audio_failed", "音频分析失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (resolved?.temp == true) runCatching { resolved!!.file.delete() }
        }
    }

    fun wav16k(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val requestedPath = HostJson.string(map, "outputPath").trim()
        var resolved: ResolvedInput? = null
        var tempOutput: File? = null
        var keepTempOutput = false
        return try {
            resolved = resolveInput(context, map, "audio")
            val explicitTarget = if (requestedPath.isNotEmpty()) {
                validateOutputPath(context, requestedPath)
            } else {
                null
            }
            val outFile = explicitTarget ?: File(tempDir(context), "wav-${SystemClock.elapsedRealtime()}-${sequence.incrementAndGet()}.wav").also { tempOutput = it }
            val stats = decodeToWav16k(resolved.file, outFile)
            val size = outFile.length()
            val result = LinkedHashMap<String, Any?>()
            result["ok"] = true
            result["errorCode"] = ""
            result["error"] = ""
            result["sampleRate"] = TARGET_RATE
            result["channels"] = 1
            result["samples"] = stats.samples
            result["durationSecs"] = stats.samples.toDouble() / TARGET_RATE
            result["peak"] = stats.peak
            result["usedFfmpeg"] = false
            if (explicitTarget != null) {
                result["outputPath"] = explicitTarget.absolutePath
                if (size <= MAX_WAV_BASE64_BYTES) {
                    result["base64"] = Base64.encodeToString(explicitTarget.readBytes(), Base64.NO_WRAP)
                }
            } else if (size <= MAX_WAV_BASE64_BYTES) {
                result["base64"] = Base64.encodeToString(outFile.readBytes(), Base64.NO_WRAP)
            } else {
                // Too large to ship through the JS bridge as base64: keep the cache file and return its path.
                keepTempOutput = true
                result["outputPath"] = outFile.absolutePath
            }
            result
        } catch (e: MediaHostException) {
            wavFailure(e.code, e.message ?: "WAV 转换失败")
        } catch (e: Throwable) {
            wavFailure("decode_failed", "WAV 转换失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            if (resolved?.temp == true) runCatching { resolved!!.file.delete() }
            if (!keepTempOutput) tempOutput?.let { runCatching { it.delete() } }
        }
    }

    fun status(): Map<String, Any?> = mapOf(
        "ok" to true,
        "probe" to true,
        "frame" to true,
        "analyze" to true,
        "wav16k" to true,
        "ffmpeg" to false,
        "backend" to "MediaExtractor/MediaMetadataRetriever/MediaCodec",
        "targetSampleRate" to TARGET_RATE,
    )

    // ---------- input / output handling ----------

    private fun tempDir(context: Context): File {
        val dir = File(context.cacheDir, "host-media")
        if (!dir.exists() && !dir.mkdirs()) throw MediaHostException("io_error", "无法创建媒体缓存目录")
        return dir
    }

    private fun safeExtension(name: String): String {
        val ext = name.substringAfterLast('.', "").trim().lowercase()
        return if (ext.isNotEmpty() && ext.length <= 8 && ext.all { it.isLetterOrDigit() }) ext else "bin"
    }

    private fun resolveInput(context: Context, map: Map<String, Any?>?, fallbackName: String): ResolvedInput {
        val rawName = HostJson.string(map, "name").trim()
        val name = rawName.ifBlank { fallbackName }
        val base64 = HostJson.string(map, "base64")
        val path = HostJson.string(map, "path")
        val uri = HostJson.string(map, "uri")
        val dir = tempDir(context)
        if (base64.isNotBlank()) {
            val bytes = try {
                Base64.decode(base64, Base64.DEFAULT)
            } catch (_: IllegalArgumentException) {
                throw MediaHostException("invalid_input", "base64 数据不合法")
            }
            if (bytes.isEmpty()) throw MediaHostException("invalid_input", "媒体数据为空")
            if (bytes.size > MAX_INPUT_BYTES) throw MediaHostException("input_too_large", "媒体数据超过上限")
            val file = File(dir, "in-${SystemClock.elapsedRealtime()}-${sequence.incrementAndGet()}.${safeExtension(name)}")
            try {
                file.writeBytes(bytes)
            } catch (e: Throwable) {
                throw MediaHostException("io_error", "写临时媒体文件失败：${e.message ?: "未知错误"}")
            }
            return ResolvedInput(file, true, name)
        }
        if (path.isNotBlank()) {
            val file = File(path)
            if (!file.isFile) throw MediaHostException("io_error", "文件不存在：$path")
            if (file.length() > MAX_INPUT_BYTES) throw MediaHostException("input_too_large", "媒体文件超过大小上限")
            return ResolvedInput(file, false, if (rawName.isBlank()) file.name else rawName)
        }
        if (uri.isNotBlank()) {
            val parsed = Uri.parse(uri)
            val file = File(dir, "in-${SystemClock.elapsedRealtime()}-${sequence.incrementAndGet()}.${safeExtension(name)}")
            try {
                context.contentResolver.openInputStream(parsed)?.use { input ->
                    val out = FileOutputStream(file)
                    try {
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_INPUT_BYTES) throw MediaHostException("input_too_large", "媒体文件超过大小上限")
                            out.write(buffer, 0, read)
                        }
                    } finally {
                        runCatching { out.close() }
                    }
                } ?: throw MediaHostException("io_error", "无法打开所选文件")
            } catch (e: MediaHostException) {
                runCatching { file.delete() }
                throw e
            } catch (e: Throwable) {
                runCatching { file.delete() }
                throw MediaHostException("io_error", "读取所选文件失败：${e.message ?: "未知错误"}")
            }
            return ResolvedInput(file, true, name)
        }
        throw MediaHostException("invalid_input", "缺少媒体输入（base64 / path / uri）")
    }

    private fun validateOutputPath(context: Context, raw: String): File {
        val file = File(raw).absoluteFile
        val cacheRoot = context.cacheDir.absoluteFile
        val filesRoot = context.filesDir.absoluteFile
        val parent = file.parentFile?.absoluteFile
        val allowed = parent != null && (isInside(parent, cacheRoot) || isInside(parent, filesRoot))
        if (!allowed) throw MediaHostException("io_error", "输出路径必须位于应用缓存或文件目录内")
        if (!file.parentFile!!.exists() && !file.parentFile!!.mkdirs()) {
            throw MediaHostException("io_error", "无法创建输出目录")
        }
        return file
    }

    private fun isInside(path: File, root: File): Boolean {
        var current: File? = path
        while (current != null) {
            if (current.absoluteFile == root) return true
            current = current.parentFile
        }
        return false
    }

    // ---------- probe ----------

    private fun probeFile(input: ResolvedInput): Map<String, Any?> {
        val file = input.file
        val streams = ArrayList<LinkedHashMap<String, Any?>>()
        var durationSecs = 0.0
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(file.absolutePath)
            } catch (e: Throwable) {
                throw MediaHostException("unsupported_format", "系统媒体解复用器无法识别该媒体：${e.message ?: "未知错误"}")
            }
            val trackCount = try {
                extractor.trackCount
            } catch (e: Throwable) {
                throw MediaHostException("invalid_media", "读取媒体轨道失败：${e.message ?: "未知错误"}")
            }
            for (i in 0 until trackCount) {
                val format = try {
                    extractor.getTrackFormat(i)
                } catch (_: Throwable) {
                    continue
                }
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                val isVideo = mime.startsWith("video/")
                val isAudio = mime.startsWith("audio/")
                if (!isVideo && !isAudio) continue
                val trackDuration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION) / 1_000_000.0
                } else {
                    0.0
                }
                if (trackDuration > durationSecs) durationSecs = trackDuration
                val stream = LinkedHashMap<String, Any?>()
                stream["kind"] = if (isVideo) "video" else "audio"
                stream["codec"] = HostMediaRules.codecName(mime)
                stream["durationSecs"] = round3(trackDuration)
                stream["width"] = if (isVideo && format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 0
                stream["height"] = if (isVideo && format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 0
                stream["sampleRate"] = if (isAudio && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                stream["channels"] = if (isAudio && format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0
                stream["bitDepth"] = if (isAudio) 16 else 0
                stream["bitrateKbps"] = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    (format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000.0).roundToInt()
                } else {
                    0
                }
                streams.add(stream)
            }
        } finally {
            runCatching { extractor.release() }
        }
        if (streams.isEmpty()) throw MediaHostException("invalid_media", "媒体中没有音频或视频轨道")

        val hasVideo = streams.any { it["kind"] == "video" }
        if (durationSecs <= 0.0 || (hasVideo && streams.first { it["kind"] == "video" }.let { (it["width"] as Int) <= 0 || (it["height"] as Int) <= 0 })) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                if (durationSecs <= 0.0) {
                    val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    if (ms > 0) durationSecs = ms / 1000.0
                }
                if (hasVideo) {
                    val video = streams.first { it["kind"] == "video" }
                    if ((video["width"] as Int) <= 0 || (video["height"] as Int) <= 0) {
                        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        if (rotation == 90 || rotation == 270) {
                            video["width"] = h
                            video["height"] = w
                        } else {
                            video["width"] = w
                            video["height"] = h
                        }
                    }
                }
            } catch (_: Throwable) {
                // Metadata is best-effort here; MediaExtractor already produced the streams.
            } finally {
                runCatching { retriever.release() }
            }
        }

        val container = HostMediaRules.containerFor(input.name.ifBlank { file.name })
        val mime = HostMediaRules.mimeForContainer(container, hasVideo)
        return linkedMapOf(
            "ok" to true,
            "errorCode" to "",
            "error" to "",
            "format" to container,
            "container" to container,
            "mime" to mime,
            "durationSecs" to round3(durationSecs),
            "sizeBytes" to file.length(),
            "streams" to streams,
        )
    }

    // ---------- frame extraction ----------

    private fun extractFrame(input: ResolvedInput, timeSecs: Double, maxWidth: Int): Map<String, Any?> {
        val retriever = MediaMetadataRetriever()
        try {
            try {
                retriever.setDataSource(input.file.absolutePath)
            } catch (e: Throwable) {
                return frameFailure("unsupported_format", "无法读取该媒体文件（不支持的格式或没有视频轨）：${e.message ?: "未知错误"}", timeSecs)
            }
            val timeUs = (timeSecs * 1_000_000.0).toLong().coerceAtLeast(0L)
            val frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
            if (frame == null) {
                return frameFailure("no_frame", "在指定时间点没有可提取的视频帧", timeSecs)
            }
            var bitmap = frame
            if (bitmap.width > maxWidth && bitmap.width > 0) {
                val targetHeight = max(1, (bitmap.height.toLong() * maxWidth / bitmap.width).toInt())
                val scaled = Bitmap.createScaledBitmap(bitmap, maxWidth, targetHeight, true)
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            val out = ByteArrayOutputStream()
            val compressed = bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            val width = bitmap.width
            val height = bitmap.height
            bitmap.recycle()
            if (!compressed) return frameFailure("ffmpeg_failed", "视频帧 JPEG 编码失败", timeSecs)
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return frameFailure("ffmpeg_failed", "视频帧编码结果为空", timeSecs)
            return linkedMapOf(
                "ok" to true,
                "errorCode" to "",
                "error" to "",
                "base64" to Base64.encodeToString(bytes, Base64.NO_WRAP),
                "mime" to "image/jpeg",
                "width" to width,
                "height" to height,
                "timeSecs" to timeSecs,
                "bytes" to bytes.size.toLong(),
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    // ---------- MediaCodec decode (shared by analyze / wav16k) ----------

    private abstract class PcmSink {
        open fun onFormat(sampleRate: Int, channels: Int, pcmFloat: Boolean) {}
        open fun onShorts(samples: ShortBuffer, frames: Int, channels: Int) {}
        open fun onFloats(samples: FloatBuffer, frames: Int, channels: Int) {}
        open fun finish() {}
    }

    private fun decodeToPcm(input: File, sink: PcmSink) {
        val extractor = MediaExtractor()
        try {
            try {
                extractor.setDataSource(input.absolutePath)
            } catch (e: Throwable) {
                throw MediaHostException("unsupported_format", "系统媒体解复用器无法识别该媒体：${e.message ?: "未知错误"}")
            }
            var trackIndex = -1
            var mime: String? = null
            var inputFormat: MediaFormat? = null
            try {
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val m = format.getString(MediaFormat.KEY_MIME) ?: continue
                    if (m.startsWith("audio/")) {
                        trackIndex = i
                        mime = m
                        inputFormat = format
                        break
                    }
                }
            } catch (e: Throwable) {
                throw MediaHostException("invalid_media", "读取音频轨道失败：${e.message ?: "未知错误"}")
            }
            if (trackIndex < 0 || mime == null || inputFormat == null) {
                throw MediaHostException("unsupported_format", "媒体中没有音频轨道")
            }
            extractor.selectTrack(trackIndex)

            val codec = try {
                MediaCodec.createDecoderByType(mime)
            } catch (e: Throwable) {
                throw MediaHostException("unsupported_codec", "系统没有可解码 $mime 的解码器")
            }
            var configured = false
            try {
                codec.configure(inputFormat, null, null, 0)
                codec.start()
                configured = true
                val info = MediaCodec.BufferInfo()
                var formatSeen = false
                var sampleRate = 0
                var channels = 0
                var pcmFloat = false
                var inputDone = false
                var outputDone = false
                val deadline = System.nanoTime() + DECODE_TIMEOUT_NANOS
                while (!outputDone) {
                    if (System.nanoTime() > deadline) throw MediaHostException("timeout", "音频解码超时")
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inBuffer = codec.getInputBuffer(inIndex)
                                ?: throw MediaHostException("decode_failed", "解码器输入缓冲不可用")
                            val size = extractor.readSampleData(inBuffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIndex, 0, size, if (pts < 0) 0L else pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat = codec.outputFormat
                        sampleRate = if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                        channels = if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
                        pcmFloat = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        formatSeen = true
                        sink.onFormat(sampleRate, channels.coerceAtLeast(1), pcmFloat)
                    } else if (outIndex >= 0) {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null && info.size > 0) {
                            if (!formatSeen) {
                                val outFormat = codec.outputFormat
                                sampleRate = if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 0
                                channels = if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
                                pcmFloat = outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                    outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                                formatSeen = true
                                sink.onFormat(sampleRate, channels.coerceAtLeast(1), pcmFloat)
                            }
                            if (sampleRate <= 0) throw MediaHostException("decode_failed", "解码器未提供采样率")
                            val ch = channels.coerceAtLeast(1)
                            outBuffer.position(info.offset)
                            outBuffer.limit(info.offset + info.size)
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            if (pcmFloat) {
                                val fb = outBuffer.asFloatBuffer()
                                val frames = fb.remaining() / ch
                                if (frames > 0) sink.onFloats(fb, frames, ch)
                            } else {
                                val sb = outBuffer.asShortBuffer()
                                val frames = sb.remaining() / ch
                                if (frames > 0) sink.onShorts(sb, frames, ch)
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
                sink.finish()
            } catch (e: MediaHostException) {
                throw e
            } catch (e: MediaCodec.CodecException) {
                throw MediaHostException("decode_failed", "系统解码失败：${e.message ?: "错误码 ${e.errorCode}"}")
            } catch (e: IllegalStateException) {
                throw MediaHostException("decode_failed", "系统解码器状态异常：${e.message ?: "未知错误"}")
            } finally {
                if (configured) {
                    runCatching { codec.stop() }
                }
                runCatching { codec.release() }
            }
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun analyzeFile(input: ResolvedInput, bucketMs: Int): Map<String, Any?> {
        val sink = AnalyzeSink(bucketMs)
        decodeToPcm(input.file, sink)
        if (sink.totalFrames <= 0L || sink.peaks.isEmpty()) {
            throw MediaHostException("decode_failed", "音频解码结果为空")
        }
        val silences = HostMediaRules.silencesFromPeaks(sink.peaks, bucketMs / 1000.0)
        val container = HostMediaRules.containerFor(input.name.ifBlank { input.file.name })
        return linkedMapOf(
            "ok" to true,
            "errorCode" to "",
            "error" to "",
            "format" to container,
            "sampleRate" to sink.sampleRate,
            "channels" to sink.channels,
            "bucketMs" to bucketMs,
            "durationSecs" to (sink.totalFrames.toDouble() / sink.sampleRate),
            "peaks" to sink.peaks.map { it.toDouble() },
            "peak" to sink.peak,
            "rmsMean" to sink.rmsMean,
            "silences" to silences.map { mapOf("start" to it.first, "end" to it.second) },
        )
    }

    private class AnalyzeSink(private val bucketMs: Int) : PcmSink() {
        var sampleRate = 0
            private set
        var channels = 1
            private set
        var totalFrames = 0L
            private set
        val peaks = ArrayList<Float>()
        var peak = 0.0
            private set
        var rmsMean = 0.0
            private set
        private var bucketFrames = 1
        private var bucketAcc = 0.0
        private var bucketCount = 0
        private var framePeak = 0.0

        override fun onFormat(sampleRate: Int, channels: Int, pcmFloat: Boolean) {
            if (this.sampleRate == 0) {
                this.sampleRate = sampleRate.coerceAtLeast(1)
                this.channels = channels.coerceAtLeast(1)
                this.bucketFrames = max(1, (this.sampleRate * bucketMs / 1000.0).roundToInt())
            }
        }

        override fun onShorts(samples: ShortBuffer, frames: Int, channels: Int) {
            for (i in 0 until frames) {
                val base = i * this.channels
                var sum = 0.0
                for (c in 0 until this.channels) {
                    val v = samples.get(base + c) / 32768.0
                    sum += v * v
                }
                accumulate(sqrt(sum / this.channels))
            }
        }

        override fun onFloats(samples: FloatBuffer, frames: Int, channels: Int) {
            for (i in 0 until frames) {
                val base = i * this.channels
                var sum = 0.0
                for (c in 0 until this.channels) {
                    val v = samples.get(base + c).toDouble()
                    sum += v * v
                }
                accumulate(sqrt(sum / this.channels))
            }
        }

        private fun accumulate(frameRms: Double) {
            if (frameRms > framePeak) framePeak = frameRms
            bucketAcc += frameRms * frameRms
            bucketCount++
            totalFrames++
            if (bucketCount >= bucketFrames) flushBucket()
        }

        private fun flushBucket() {
            if (bucketCount <= 0) return
            if (peaks.size >= MAX_ANALYZE_PEAKS) {
                throw MediaHostException("input_too_large", "音频过长，波形采样点超过上限")
            }
            peaks.add(sqrt(bucketAcc / bucketCount).toFloat())
            bucketAcc = 0.0
            bucketCount = 0
        }

        override fun finish() {
            flushBucket()
            peak = framePeak
            rmsMean = if (peaks.isEmpty()) 0.0 else peaks.sumOf { it.toDouble() } / peaks.size
        }
    }

    private fun decodeToWav16k(input: File, output: File): WavStats {
        val pcmOut = BufferedOutputStream(FileOutputStream(output))
        try {
            pcmOut.write(ByteArray(44))
            val resampler = MonoResampler(TARGET_RATE)
            var pcmBytes = 0
            resampler.sink = { chunk, count ->
                val bytes = ByteArray(count * 2)
                for (i in 0 until count) {
                    val v = chunk[i].toInt()
                    bytes[i * 2] = (v and 0xff).toByte()
                    bytes[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
                }
                pcmBytes += bytes.size
                if (pcmBytes > MAX_WAV_BYTES) throw MediaHostException("input_too_large", "音频过长，WAV 超过大小上限")
                pcmOut.write(bytes)
            }
            val sink = object : PcmSink() {
                private var rate = TARGET_RATE

                override fun onFormat(sampleRate: Int, channels: Int, pcmFloat: Boolean) {
                    if (sampleRate > 0) rate = sampleRate
                }

                override fun onShorts(samples: ShortBuffer, frames: Int, channels: Int) {
                    for (i in 0 until frames) {
                        val base = i * channels
                        var sum = 0
                        for (c in 0 until channels) sum += samples.get(base + c)
                        resampler.accept((sum.toFloat() / channels) / 32768f, rate)
                    }
                }

                override fun onFloats(samples: FloatBuffer, frames: Int, channels: Int) {
                    for (i in 0 until frames) {
                        val base = i * channels
                        var sum = 0f
                        for (c in 0 until channels) sum += samples.get(base + c)
                        resampler.accept(sum / channels, rate)
                    }
                }

                override fun finish() {
                    resampler.finish()
                }
            }
            decodeToPcm(input, sink)
            pcmOut.flush()
            if (resampler.samples <= 0L || pcmBytes <= 0) {
                throw MediaHostException("decode_failed", "音频解码结果为空")
            }
            val header = HostMediaRules.wavHeader(pcmBytes, TARGET_RATE, 1, 16)
            RandomAccessFile(output, "rw").use { raf ->
                raf.seek(0)
                raf.write(header)
            }
            return WavStats(resampler.samples, resampler.peak)
        } catch (e: Throwable) {
            runCatching { pcmOut.close() }
            runCatching { output.delete() }
            throw e
        } finally {
            runCatching { pcmOut.close() }
        }
    }

    private class WavStats(val samples: Long, val peak: Double)

    private fun rawFailure(code: String, message: String): Map<String, Any?> = linkedMapOf(
        "ok" to false,
        "errorCode" to code,
        "error" to message,
    )

    private fun frameFailure(code: String, message: String, timeSecs: Double): Map<String, Any?> = linkedMapOf(
        "ok" to false,
        "errorCode" to code,
        "error" to message,
        "base64" to "",
        "mime" to "image/jpeg",
        "width" to 0,
        "height" to 0,
        "timeSecs" to timeSecs,
        "bytes" to 0L,
    )

    private fun wavFailure(code: String, message: String): Map<String, Any?> = linkedMapOf(
        "ok" to false,
        "errorCode" to code,
        "error" to message,
        "base64" to "",
        "outputPath" to "",
        "sampleRate" to TARGET_RATE,
        "channels" to 1,
        "samples" to 0L,
        "durationSecs" to 0.0,
        "peak" to 0.0,
        "usedFfmpeg" to false,
    )

    private fun round3(value: Double): Double = kotlin.math.round(value * 1000.0) / 1000.0
}
