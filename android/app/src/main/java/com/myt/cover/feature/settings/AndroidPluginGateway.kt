package com.myt.cover.feature.settings

import android.content.Context
import android.net.Uri
import com.myt.cover.data.AtomicFiles
import java.io.ByteArrayOutputStream
import java.io.File

class AndroidPluginGateway(context: Context) : PluginGateway {
    private val app = context.applicationContext

    private fun dir(): File = File(app.filesDir, "plugins").apply { mkdirs() }

    override fun scanPluginFiles(): List<ByteArray> {
        val files = dir().listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".zip")) }
            ?.sortedBy { it.name }
            ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching { file.readBytes().let { if (it.size > MAX_BYTES) null else it } }.getOrNull()
        }
    }

    override fun readUri(uri: String): ByteArray {
        val ins = app.contentResolver.openInputStream(Uri.parse(uri)) ?: error("无法打开所选文件")
        return ins.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > MAX_BYTES) error("插件包超过 2 MB")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }

    override fun writeManifest(id: String, content: String): Boolean = runCatching {
        val directory = dir()
        val tmp = File(directory, "$id.json.tmp")
        tmp.writeText(content)
        AtomicFiles.replace(tmp, File(directory, "$id.json"))
    }.isSuccess

    override fun deletePluginFiles(id: String) {
        val directory = dir()
        File(directory, "$id.json").delete()
        File(directory, "$id.zip").delete()
        File(directory, "$id.json.tmp").delete()
    }

    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}