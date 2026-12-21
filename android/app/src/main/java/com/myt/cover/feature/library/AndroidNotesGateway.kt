package com.myt.cover.feature.library

import android.content.Context
import android.net.Uri

/** 文本导出到 SAF URI（摘录 JSON 等）。 */
class AndroidNotesGateway(context: Context) : NotesGateway {
    private val app = context.applicationContext

    override fun writeTextUri(uri: String, text: String): Boolean = runCatching {
        app.contentResolver.openOutputStream(Uri.parse(uri), "wt")
            ?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("无法打开输出文件")
    }.isSuccess
}