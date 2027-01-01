package com.myt.cover.data

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** 「从链接导入」纯规则：校验音频直链、从链接与 Content-Type 推导安全文件名和扩展名。 */
object LocalImportRules {
    val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "ogg", "aac", "flac", "opus", "webm", "mp4", "3gp")

    /** 仅接受无空白/控制字符且带有效主机的 http/https 链接；不合法返回 null。 */
    fun parseLink(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 2048) return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return text
    }

    /** URL 路径最后一段解码后的文件名；没有路径段时返回空串。 */
    fun linkFileName(url: String): String {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return ""
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotBlank() }
        val last = segments.lastOrNull() ?: return ""
        return runCatching { URLDecoder.decode(last.replace("+", "%2B"), "UTF-8") }.getOrNull()?.trim().orEmpty()
    }

    private fun extOf(name: String): String {
        val idx = name.lastIndexOf('.')
        if (idx < 0 || idx >= name.length - 1) return ""
        val ext = name.substring(idx + 1).lowercase(Locale.US)
        return if (ext in AUDIO_EXTENSIONS) ext else ""
    }

    /** Content-Type（忽略参数）映射到扩展名；非音频返回空串。 */
    fun extensionForContentType(contentType: String?): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        return when (mime) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/aac", "audio/aacp" -> "aac"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/opus" -> "opus"
            "audio/webm" -> "webm"
            "audio/3gpp" -> "3gp"
            else -> ""
        }
    }

    /** 链接指向 HTML/JSON 等显然不是音频直链时返回 true（用于给出可读错误）。 */
    fun looksLikeNonAudio(contentType: String?): Boolean {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (mime.isEmpty()) return false
        if (mime.startsWith("audio/") || mime == "application/ogg") return false
        return mime.startsWith("text/") || mime == "application/json" || mime == "application/xml" || mime == "application/xhtml+xml"
    }

    /**
     * 生成展示文件名：优先 URL 路径里的音频文件名；否则用 Content-Type 推断扩展名，
     * 都没有时按「链接音频.mp3」处理（后续仍由 MediaMetadataRetriever 验证能否解码）。
     */
    fun suggestName(url: String, contentType: String?): String {
        val fromUrl = linkFileName(url)
        val fromExt = extOf(fromUrl)
        val ext = fromExt.ifEmpty { extensionForContentType(contentType) }
        if (fromUrl.isNotEmpty()) {
            val safe = fromUrl.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.')
            if (safe.isNotEmpty()) {
                if (fromExt.isNotEmpty() || ext.isEmpty()) return LocalFilesRules.normalizeName(safe)
                val base = if (safe.contains('.')) safe.substringBeforeLast('.') else safe
                return LocalFilesRules.normalizeName("$base.$ext")
            }
        }
        return LocalFilesRules.normalizeName("链接音频.${ext.ifEmpty { "mp3" }}")
    }

    fun displayExtension(name: String): String {
        val idx = name.lastIndexOf('.')
        if (idx < 0 || idx >= name.length - 1) return "audio"
        val ext = name.substring(idx + 1).lowercase(Locale.US)
        return if (ext.length in 1..5 && ext.all { it in 'a'..'z' || it in '0'..'9' }) ext else "audio"
    }
}