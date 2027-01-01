package com.myt.nshhost

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Invisible activity that opens the system document picker (ACTION_OPEN_DOCUMENT) for the app
 * and returns the picked files' names, sizes, types and (bounded) contents to the pending
 * host.call. Text-like files come as `text`; other files up to [MAX_BASE64_BYTES] come as
 * base64. Files larger than `maxBytes` are reported with `tooLarge: true` and no content.
 */
class HostPickerActivity : Activity() {
    private var handled = false
    private var multiple = false
    private var cacheFile = false
    private var maxBytes = DEFAULT_MAX_BYTES

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        multiple = intent?.getBooleanExtra(EXTRA_MULTIPLE, false) ?: false
        cacheFile = intent?.getBooleanExtra(EXTRA_CACHE_FILE, false) ?: false
        val defaultMax = if (cacheFile) DEFAULT_CACHE_MAX_BYTES else DEFAULT_MAX_BYTES
        val acceptedMax = if (cacheFile) MAX_CACHE_ACCEPTED_BYTES else MAX_ACCEPTED_BYTES
        maxBytes = (intent?.getLongExtra(EXTRA_MAX_BYTES, defaultMax) ?: defaultMax)
            .coerceIn(1L, acceptedMax)
        val mimeTypes = intent?.getStringArrayExtra(EXTRA_MIME_TYPES)?.filter { it.isNotBlank() } ?: emptyList()
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (mimeTypes.isEmpty()) {
            picker.type = "*/*"
        } else if (mimeTypes.size == 1) {
            picker.type = mimeTypes[0]
        } else {
            picker.type = "*/*"
            picker.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
        }
        if (multiple) picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQUEST_CODE)
        } catch (error: Throwable) {
            finishWith(listOf(), "picker_unavailable")
        }
    }

    @Deprecated("Activity result API without AndroidX; the host module has no dependencies")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE) return
        if (resultCode != RESULT_OK || data == null) {
            finishWith(listOf(), null)
            return
        }
        val uris = ArrayList<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        val picked = uris.take(MAX_FILES)
        if (picked.isEmpty()) {
            finishWith(listOf(), null)
            return
        }
        Thread {
            val files = picked.map { readUri(it) }
            runOnUiThread { finishWith(files, null) }
        }.start()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!handled) {
            handled = true
            HostRuntime.completePick(listOf(), "cancelled")
        }
    }

    private fun finishWith(files: List<Map<String, Any?>>, error: String?) {
        if (handled) return
        handled = true
        HostRuntime.completePick(files, error)
        if (!isFinishing) finish()
        overridePendingTransition(0, 0)
    }

    private fun readUri(uri: Uri): Map<String, Any?> {
        var name = ""
        var size = -1L
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (_: Throwable) {
            // fall through to defaults
        }
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "file"
        name = sanitizeName(name)
        val mime = runCatching { contentResolver.getType(uri) }.getOrNull() ?: guessMime(name)
        val result = LinkedHashMap<String, Any?>()
        result["name"] = name
        result["mime"] = mime
        if (size >= 0) result["size"] = size
        if (cacheFile) {
            if (size > maxBytes) {
                result["tooLarge"] = true
                return result
            }
            return cacheUri(uri, name, mime, size, result)
        }
        if (size > maxBytes) {
            result["tooLarge"] = true
            return result
        }
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) return@use null
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        }
        if (bytes == null) {
            result["tooLarge"] = true
            return result
        }
        result["size"] = bytes.size.toLong()
        if (isTextual(mime, name)) {
            result["text"] = String(bytes, Charsets.UTF_8)
        } else if (bytes.size <= MAX_BASE64_BYTES) {
            result["base64"] = Base64.encodeToString(bytes, Base64.NO_WRAP)
        } else {
            result["tooLarge"] = true
        }
        return result
    }

    /** Copies the picked document into app-private cache so large media never crosses the JS bridge. */
    private fun cacheUri(uri: Uri, name: String, mime: String, declaredSize: Long, result: LinkedHashMap<String, Any?>): Map<String, Any?> {
        val dir = File(cacheDir, "host-import")
        if (!dir.exists() && !dir.mkdirs()) {
            result["error"] = "io_error"
            return result
        }
        pruneImports(dir)
        val target = File(dir, "import-${SystemClock.elapsedRealtime()}-${System.nanoTime() and 0xffff}-$name")
        try {
            var total = 0L
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw TooLargeException()
                        out.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("open_failed")
            result["size"] = total
            result["path"] = target.absolutePath
            return result
        } catch (_: TooLargeException) {
            runCatching { target.delete() }
            result.remove("size")
            if (declaredSize < 0) result.remove("size")
            result["tooLarge"] = true
            return result
        } catch (_: Throwable) {
            runCatching { target.delete() }
            result["error"] = "io_error"
            return result
        }
    }

    private fun pruneImports(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        if (files.size <= MAX_CACHED_IMPORTS) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHED_IMPORTS)
            .forEach { runCatching { it.delete() } }
    }

    private class TooLargeException : RuntimeException()

    private fun isTextual(mime: String, name: String): Boolean {
        val lower = mime.lowercase()
        if (lower.startsWith("text/")) return true
        if (lower in TEXTUAL_MIMES) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in TEXTUAL_EXTENSIONS
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.map { ch -> if (ch == '/' || ch == '\\' || ch.isISOControl()) '_' else ch }.joinToString("").trim()
        return cleaned.take(120).ifBlank { "file" }
    }

    companion object {
        private const val REQUEST_CODE = 4203
        const val EXTRA_MIME_TYPES = "mimeTypes"
        const val EXTRA_MULTIPLE = "multiple"
        const val EXTRA_MAX_BYTES = "maxBytes"
        const val EXTRA_CACHE_FILE = "cacheFile"
        const val DEFAULT_MAX_BYTES = 2L * 1024 * 1024
        const val MAX_ACCEPTED_BYTES = 8L * 1024 * 1024
        const val DEFAULT_CACHE_MAX_BYTES = 256L * 1024 * 1024
        const val MAX_CACHE_ACCEPTED_BYTES = 512L * 1024 * 1024
        private const val MAX_FILES = 8
        private const val MAX_CACHED_IMPORTS = 12
        private const val MAX_BASE64_BYTES = 512 * 1024
        private val TEXTUAL_MIMES = setOf(
            "application/json",
            "application/xml",
            "application/javascript",
            "application/x-javascript",
            "application/x-yaml",
            "application/yaml",
        )
        private val TEXTUAL_EXTENSIONS = setOf(
            "json", "txt", "md", "xml", "m3u", "m3u8", "pls", "lrc", "js", "css", "csv", "yaml", "yml",
        )

        fun launch(context: Context, mimeTypes: List<String>?, multiple: Boolean, maxBytes: Long, cacheFile: Boolean = false) {
            val intent = Intent(context, HostPickerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_MULTIPLE, multiple)
                .putExtra(EXTRA_MAX_BYTES, maxBytes)
                .putExtra(EXTRA_CACHE_FILE, cacheFile)
            if (!mimeTypes.isNullOrEmpty()) {
                intent.putExtra(EXTRA_MIME_TYPES, mimeTypes.take(16).toTypedArray())
            }
            context.startActivity(intent)
        }
    }
}
