package com.myt.cover.feature.files

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** SAF 文本导出出口（P2-4）：把 ReaderScreen 的 contentResolver 写盘从 ui 层收口到 feature 层。 */
object SafTextWriter {
    suspend fun writeText(context: Context, uri: Uri, text: String): Boolean =
        writeBytes(context, uri, text.toByteArray(Charsets.UTF_8))

    suspend fun writeBytes(context: Context, uri: Uri, bytes: ByteArray): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val out = context.contentResolver.openOutputStream(uri) ?: error("无法打开目标文件")
                out.use { it.write(bytes) }
            }.isSuccess
        }
}