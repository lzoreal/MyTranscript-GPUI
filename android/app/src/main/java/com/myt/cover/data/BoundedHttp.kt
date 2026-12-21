package com.myt.cover.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection

/**
 * 有界读取网络响应体：超过上限立即抛 [IOException]。
 * 用于目录/榜单/now-playing/节目单/封面等 HTTP 文本或图片响应，避免上游异常或重定向到超大文件时整包拉进内存。
 */
object BoundedHttp {
    /** 电台目录、Apple 榜单与搜索等较重 JSON。 */
    const val MAX_CATALOG_BYTES: Long = 8L * 1024 * 1024

    /** now-playing、节目单页面/JSON、封面图等轻量响应。 */
    const val MAX_API_BYTES: Long = 2L * 1024 * 1024

    fun readText(conn: HttpURLConnection, maxBytes: Long): String {
        checkDeclaredLength(conn, maxBytes)
        return readText(conn.inputStream, maxBytes)
    }

    fun readText(input: InputStream, maxBytes: Long): String =
        readBytes(input, maxBytes).toString(Charsets.UTF_8).removePrefix("\uFEFF")

    fun readBytes(conn: HttpURLConnection, maxBytes: Long): ByteArray {
        checkDeclaredLength(conn, maxBytes)
        return readBytes(conn.inputStream, maxBytes)
    }

    fun readBytes(input: InputStream, maxBytes: Long): ByteArray {
        require(maxBytes > 0L) { "maxBytes must be positive" }
        input.use { ins ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw tooLarge(maxBytes)
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun checkDeclaredLength(conn: HttpURLConnection, maxBytes: Long) {
        val declared = runCatching { conn.contentLengthLong }.getOrDefault(-1L)
        if (declared > maxBytes) throw tooLarge(maxBytes)
    }

    private fun tooLarge(maxBytes: Long): IOException {
        val label = if (maxBytes >= 1024L * 1024L && maxBytes % (1024L * 1024L) == 0L) {
            "${maxBytes / (1024L * 1024L)} MB"
        } else {
            "$maxBytes 字节"
        }
        return IOException("响应体过大（超过 $label）")
    }
}