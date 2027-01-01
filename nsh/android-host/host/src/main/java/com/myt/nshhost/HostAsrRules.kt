package com.myt.nshhost

import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile

/**
 * Pure (JVM-testable) ASR helpers: Vosk result JSON -> timed segments,
 * SpeechRecognizer error code -> structured (code, message) mapping, and WAV16k trimming.
 */
internal object HostAsrRules {
    data class VoskSegment(val startSecs: Double, val endSecs: Double, val text: String)

    /** Truncates a 16 kHz mono 16-bit WAV in place to at most [maxSecs] seconds; returns new duration or null when unchanged. */
    fun truncateWav16k(file: File, maxSecs: Double): Double? {
        if (maxSecs <= 0.0 || !file.isFile) return null
        if (file.length() <= 44L) return null
        val maxDataBytes = (maxSecs * 16000.0 * 2.0).toLong().coerceAtLeast(0L)
        val dataBytesLong = minOf(file.length() - 44L, maxDataBytes)
        if (dataBytesLong >= file.length() - 44L) return null
        val dataBytes = ((dataBytesLong / 2L) * 2L).toInt()
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(44L + dataBytes)
            raf.seek(0)
            raf.write(HostMediaRules.wavHeader(dataBytes, 16000, 1, 16))
        }
        return dataBytes / 32000.0
    }

    fun parseVoskResult(json: String?, fallbackStartSecs: Double, fallbackEndSecs: Double): VoskSegment? {
        if (json.isNullOrBlank()) return null
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val text = obj.optString("text", "").trim()
        if (text.isEmpty()) return null
        val words = obj.optJSONArray("result")
        var start = Double.NaN
        var end = Double.NaN
        if (words != null) {
            for (i in 0 until words.length()) {
                val w = words.optJSONObject(i) ?: continue
                val ws = w.optDouble("start", Double.NaN)
                val we = w.optDouble("end", Double.NaN)
                if (!ws.isNaN() && (start.isNaN() || ws < start)) start = ws
                if (!we.isNaN() && (end.isNaN() || we > end)) end = we
            }
        }
        val s = if (start.isNaN()) fallbackStartSecs else start.coerceAtLeast(0.0)
        var e = if (end.isNaN()) fallbackEndSecs else end
        if (e <= s) e = maxOf(s, fallbackEndSecs)
        return VoskSegment(s, e, text)
    }

    fun speechError(errorCode: Int): Pair<String, String> = when (errorCode) {
        1, 2 -> "network_unavailable" to "系统语音识别需要网络（离线识别不可用）"
        3 -> "audio_error" to "系统语音识别音频输入错误"
        4, 10 -> "speech_service_error" to "系统语音识别服务异常（错误码 $errorCode）"
        5 -> "speech_client_error" to "系统语音识别客户端错误"
        6, 7 -> "no_speech" to "未识别到语音内容"
        8 -> "engine_busy" to "系统语音识别服务正忙"
        9 -> "permission_denied" to "缺少录音权限"
        11 -> "speech_service_error" to "系统语音识别服务已断开"
        12, 13 -> "language_unavailable" to "系统语音识别不支持或未安装该语言的模型"
        14 -> "speech_unsupported" to "系统无法检查语音识别支持情况"
        15 -> "speech_service_error" to "系统语音识别下载事件不可用"
        else -> "speech_error" to "系统语音识别失败（错误码 $errorCode）"
    }
}
