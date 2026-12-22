package com.myt.cover.playback

import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * 播放错误码 → 用户可读中文提示；以及「电台流实际返回网页（HTML）」的探测。
 *
 * 背景：部分电台官方流（如 Sveriges Radio 的 srapi 接口）在维护/故障时会以 200 返回一个 HTML 页面，
 * ExoPlayer 只会报 ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED 这类技术错误码，用户看不懂。
 * 这里做两件事：
 * 1. 把常见 PlaybackException 错误码翻译成中文原因（纯映射，便于单测）；
 * 2. 对流解析类错误再探测一次流地址：确认返回的是网页而不是音频时，给出「打开是网页」的明确提示。
 * 本文件只用 java.net，不依赖 Android 类，JVM 单测可直接覆盖。
 */
object PlaybackErrors {
    /** 探测确认电台流返回的是网页时的提示。 */
    const val HTML_STREAM = "这个电台的流地址打开是网页，不是音频（电台可能正在维护或链接已失效），换一个台或稍后再试"

    /** 探测最多读取的响应字节数：HTML 文档开头足够判断。 */
    private const val SAMPLE_BYTES = 512

    /**
     * 按错误码给出中文原因；返回 null 表示没有针对该错误码的映射，调用方保留原始技术信息。
     * @param isStream 当前播放的是直播电台流（true）还是单集音频（false）
     */
    fun describe(errorCodeName: String?, isStream: Boolean): String? = when (errorCodeName) {
        "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
        "ERROR_CODE_PARSING_CONTAINER_MALFORMED",
        "ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED",
        "ERROR_CODE_PARSING_MANIFEST_MALFORMED",
        "ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE" ->
            if (isStream) "流地址返回的不是可播放的音频（可能正在维护或链接已失效），换一个台或稍后再试"
            else "音频地址返回的内容无法识别（可能链接已失效或不是有效的音频文件）"

        "ERROR_CODE_IO_BAD_HTTP_STATUS" ->
            if (isStream) "电台服务器返回错误（链接可能已失效或被拒绝访问），换一个台或稍后再试"
            else "音频服务器返回错误（链接可能已失效或被拒绝访问）"

        "ERROR_CODE_IO_FILE_NOT_FOUND" -> "音频地址不存在或已失效"

        "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
        "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT" -> "网络连接失败或超时，请检查网络后重试"

        "ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED" -> "该地址是未加密的 HTTP，系统不允许访问"
        "ERROR_CODE_IO_NO_PERMISSION" -> "没有权限读取该音频地址"

        "ERROR_CODE_DECODER_INIT_FAILED",
        "ERROR_CODE_DECODER_QUERY_FAILED",
        "ERROR_CODE_DECODING_FAILED",
        "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED",
        "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES" -> "音频解码失败，当前设备暂不支持这种音频格式"

        "ERROR_CODE_AUDIO_TRACK_INIT_FAILED",
        "ERROR_CODE_AUDIO_TRACK_WRITE_FAILED" -> "音频输出启动失败，请重试"

        else -> if (errorCodeName?.startsWith("ERROR_CODE_DRM_") == true) {
            "该内容受版权保护（DRM），无法播放"
        } else {
            null
        }
    }

    /**
     * 哪些错误码可能是「流地址返回了 HTML 网页」：容器/清单解析失败，或 HTTP Content-Type 不是音视频。
     */
    fun mayBeHtmlResponse(errorCodeName: String?): Boolean = when (errorCodeName) {
        "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
        "ERROR_CODE_PARSING_CONTAINER_MALFORMED",
        "ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED",
        "ERROR_CODE_PARSING_MANIFEST_MALFORMED",
        "ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE" -> true
        else -> false
    }

    /**
     * 根据响应头 Content-Type 与正文开头判断是否为 HTML 网页。
     * Content-Type 明确是 text/html / application/xhtml+xml，或正文以 `<!doctype html` / `<html` 开头即判定为网页。
     */
    fun looksLikeHtml(contentType: String?, sample: ByteArray?, sampleLength: Int = sample?.size ?: 0): Boolean {
        val ct = contentType?.lowercase(Locale.ROOT).orEmpty()
        if ("text/html" in ct || "application/xhtml" in ct) return true
        if (sample == null || sampleLength <= 0) return false
        val text = String(sample, 0, sampleLength.coerceAtMost(sample.size), Charsets.UTF_8)
            .removePrefix("\uFEFF")
            .trimStart()
            .lowercase(Locale.ROOT)
        return text.startsWith("<!doctype html") || text.startsWith("<html")
    }

    /**
     * 探测 URL 是否实际返回 HTML 网页：发一次带 Range 的 GET（最多读 [SAMPLE_BYTES] 字节），
     * 任何网络/协议异常都返回 false（不干扰原本的错误提示）。会阻塞当前线程，只应在后台线程调用。
     */
    fun probeHtml(url: String, timeoutMs: Int = 3000): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpURLConnection) ?: return false
            conn.instanceFollowRedirects = true
            conn.requestMethod = "GET"
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Range", "bytes=0-$SAMPLE_BYTES")
            val code = conn.responseCode
            // 只有 2xx 才有正文；3xx 未跟随、4xx/5xx 交给错误码映射（HTTP 状态类提示）。
            if (code !in 200..299) return false
            val contentType = conn.contentType
            val sample = ByteArray(SAMPLE_BYTES)
            var read = 0
            conn.inputStream.use { input ->
                while (read < sample.size) {
                    val n = input.read(sample, read, sample.size - read)
                    if (n <= 0) break
                    read += n
                }
            }
            looksLikeHtml(contentType, sample, read)
        } catch (_: Throwable) {
            false
        } finally {
            conn?.disconnect()
        }
    }
}