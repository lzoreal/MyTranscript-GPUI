package com.myt.cover.data

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.myt.cover.model.TranscriptResult
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/** 录音产物：真实 WAV 文件 + 时长；模型就绪时 transcript 为边录边转写得到的离线文字稿。 */
data class RecordedAudio(val file: File, val durationMs: Long, val transcript: TranscriptResult?)

/**
 * 「录一段」本地录音器：AudioRecord 采集 16 kHz 单声道 PCM16，
 * - 原始 PCM 实时写入临时文件，停止时封装成标准 WAV（可在本地文件列表被 Vosk 再次转写/移除）；
 * - 传入 [live]（VoskLiveSession）时边录边喂给离线模型，节流回传已确认句子 + 当前 partial 文本，
 *   停止时用同一会话产出最终文字稿，不重复解码音频。
 */
class LocalRecorder(private val context: Context, private val live: VoskLiveSession?) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var wavFile: File? = null
    private var pcmFile: File? = null
    private var onLive: ((String) -> Unit)? = null
    @Volatile private var recordedSamples = 0L
    @Volatile var lastError: String? = null
        private set

    @SuppressLint("MissingPermission")
    fun start(onLiveText: (String) -> Unit) {
        if (running) throw IllegalStateException("正在录音")
        val dir = File(context.filesDir, "local_audio").apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        val wav = File(dir, "rec-$stamp.wav")
        val pcm = File(dir, "rec-$stamp.pcm")
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuf <= 0) throw IllegalStateException("设备不支持 16 kHz 单声道录音")
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuf * 2, SAMPLE_RATE),
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            throw IllegalStateException("无法初始化麦克风")
        }
        wavFile = wav
        pcmFile = pcm
        onLive = onLiveText
        recordedSamples = 0L
        lastError = null
        running = true
        thread = Thread {
            var pcmOut: FileOutputStream? = null
            try {
                record.startRecording()
                pcmOut = FileOutputStream(pcm)
                val buf = ShortArray(SAMPLE_RATE / 5)
                val bytes = ByteArray(buf.size * 2)
                var lastLiveAt = 0L
                while (running) {
                    val n = record.read(buf, 0, buf.size)
                    if (n <= 0) {
                        if (n < 0) break
                        continue
                    }
                    recordedSamples += n
                    for (i in 0 until n) {
                        val v = buf[i].toInt()
                        bytes[i * 2] = (v and 0xFF).toByte()
                        bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                    }
                    pcmOut.write(bytes, 0, n * 2)
                    if (live != null) {
                        val text = live.accept(buf, n)
                        val now = System.currentTimeMillis()
                        if (now - lastLiveAt >= 250L) {
                            lastLiveAt = now
                            onLive?.invoke(text)
                        }
                    }
                }
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
            } finally {
                runCatching { pcmOut?.flush() }
                runCatching { pcmOut?.close() }
                runCatching { record.stop() }
                runCatching { record.release() }
            }
        }.apply {
            name = "myt-local-recorder"
            start()
        }
    }

    /** 停止录音并封装 WAV；没有任何采样时返回 null 并清理临时文件。 */
    fun stop(): RecordedAudio? {
        running = false
        runCatching { thread?.join(3000) }
        thread = null
        val wav = wavFile
        val pcm = pcmFile
        wavFile = null
        pcmFile = null
        onLive = null
        val samples = recordedSamples
        if (wav == null || pcm == null || !pcm.isFile || pcm.length() < 2L || samples <= 0L) {
            runCatching { wav?.delete() }
            runCatching { pcm?.delete() }
            runCatching { live?.close() }
            return null
        }
        return try {
            writeWav(pcm, wav)
            runCatching { pcm.delete() }
            val durationMs = samples * 1000L / SAMPLE_RATE
            val transcript = runCatching { live?.buildResult(durationMs / 1000.0) }.getOrNull()
            runCatching { live?.close() }
            RecordedAudio(wav, durationMs, transcript)
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            runCatching { wav.delete() }
            runCatching { pcm.delete() }
            runCatching { live?.close() }
            null
        }
    }

    /** 放弃录音：停止线程并删除临时产物。 */
    fun cancel() {
        running = false
        runCatching { thread?.join(3000) }
        thread = null
        onLive = null
        runCatching { live?.close() }
        runCatching { wavFile?.delete() }
        runCatching { pcmFile?.delete() }
        wavFile = null
        pcmFile = null
    }

    private fun writeWav(pcm: File, wav: File) {
        val dataBytes = (pcm.length() and 0xFFFFFFFFL).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val byteRate = SAMPLE_RATE * 2
        RandomAccessFile(wav, "rw").use { out ->
            out.setLength(0L)
            out.write("RIFF".toByteArray(Charsets.US_ASCII))
            out.writeIntLe(36 + dataBytes)
            out.write("WAVE".toByteArray(Charsets.US_ASCII))
            out.write("fmt ".toByteArray(Charsets.US_ASCII))
            out.writeIntLe(16)
            out.writeShortLe(1)
            out.writeShortLe(1)
            out.writeIntLe(SAMPLE_RATE)
            out.writeIntLe(byteRate)
            out.writeShortLe(2)
            out.writeShortLe(16)
            out.write("data".toByteArray(Charsets.US_ASCII))
            out.writeIntLe(dataBytes)
            pcm.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
        }
    }

    private fun RandomAccessFile.writeIntLe(v: Int) {
        write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()))
    }

    private fun RandomAccessFile.writeShortLe(v: Int) {
        write(byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte()))
    }

    companion object {
        const val SAMPLE_RATE = 16000
    }
}