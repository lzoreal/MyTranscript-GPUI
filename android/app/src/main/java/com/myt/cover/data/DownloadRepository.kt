package com.myt.cover.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection

data class DownloadTask(
    val episodeId: String,
    val url: String,
    val title: String,
    val showName: String,
    val createdAt: Long,
)

/** 下载任务清单的 JSON 编解码；独立出来方便 JVM 单测。 */
object DownloadTaskCodec {
    fun encode(tasks: List<DownloadTask>): String {
        val array = JSONArray()
        for (task in tasks) {
            array.put(
                JSONObject()
                    .put("episodeId", task.episodeId)
                    .put("url", task.url)
                    .put("title", task.title)
                    .put("showName", task.showName)
                    .put("createdAt", task.createdAt)
            )
        }
        return array.toString()
    }

    fun decode(raw: String): List<DownloadTask> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return runCatching {
            val array = JSONArray(trimmed)
            val result = ArrayList<DownloadTask>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("episodeId").trim()
                val url = obj.optString("url").trim()
                if (id.isEmpty() || url.isEmpty()) continue
                result.add(
                    DownloadTask(
                        episodeId = id,
                        url = url,
                        title = obj.optString("title").ifBlank { id },
                        showName = obj.optString("showName"),
                        createdAt = obj.optLong("createdAt", 0L),
                    )
                )
            }
            result.distinctBy { it.episodeId }
        }.getOrDefault(emptyList())
    }
}

/**
 * 单集音频离线下载 + 跨进程任务恢复：
 * - 文件落在 files/downloads/<episodeId>.audio；下载先写 .part，完成后改名；
 * - 任务清单保存在 files/downloads/tasks.json；进程被杀后重启可按 .part 长度发 Range 续传；
 * - 下载失败/中断保留 .part 与任务，显式取消或删除才清理。
 */
class DownloadRepository(private val context: Context) {
    private val dir: File = File(context.filesDir, "downloads").apply { mkdirs() }
    private val tasksFile: File = File(dir, "tasks.json")

    fun fileFor(episodeId: String): File {
        return File(dir, "${SafeNames.stem(episodeId)}.audio")
    }

    private fun idFileFor(audio: File): File = File(dir, audio.name + ".id")

    fun sizeOf(episodeId: String): Long = fileFor(episodeId).takeIf { it.isFile }?.length() ?: 0L

    fun listIds(): Set<String> {
        val files = dir.listFiles() ?: return emptySet()
        return files.asSequence()
            .filter { it.isFile && it.name.endsWith(".audio") && it.length() > 0L }
            .map { f ->
                val side = idFileFor(f)
                val stored = if (side.isFile) {
                    runCatching { side.readText(Charsets.UTF_8).trim() }.getOrNull()
                } else {
                    null
                }
                stored?.takeIf { it.isNotEmpty() } ?: f.name.removeSuffix(".audio")
            }
            .toSet()
    }

    fun listTasks(): List<DownloadTask> = synchronized(lock) {
        loadTasksLocked().filter { !fileFor(it.episodeId).isFile }
    }

    fun pendingTasks(): List<DownloadTask> = listTasks()

    fun hasTask(episodeId: String): Boolean = synchronized(lock) {
        loadTasksLocked().any { it.episodeId == episodeId }
    }

    fun removeTask(episodeId: String) {
        synchronized(lock) {
            val tasks = loadTasksLocked()
            val next = tasks.filterNot { it.episodeId == episodeId }
            if (next.size != tasks.size) saveTasksLocked(next)
        }
    }

    fun delete(episodeId: String) {
        val target = fileFor(episodeId)
        // 与 download 共用逐集锁：删除不会落在仍在写入的 .part 中间，也不会在下载线程关闭流前抢先删文件。
        val episodeLock = episodeLocks.computeIfAbsent(episodeId) {
            java.util.concurrent.locks.ReentrantLock()
        }
        episodeLock.lock()
        try {
            synchronized(lock) {
                runCatching { if (target.exists()) target.delete() }
                runCatching { File(dir, target.name + ".part").delete() }
                runCatching { idFileFor(target).delete() }
                val tasks = loadTasksLocked()
                val next = tasks.filterNot { it.episodeId == episodeId }
                if (next.size != tasks.size) saveTasksLocked(next)
            }
        } finally {
            episodeLock.unlock()
        }
    }

    fun deleteOrphanParts() {
        synchronized(lock) {
            val known = loadTasksLocked().map { fileFor(it.episodeId).name + ".part" }.toSet()
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".part") && file.name !in known) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    fun totalBytes(): Long = listIds().sumOf { sizeOf(it) }

    /**
     * 下载音频到本地文件，支持从已有 .part 续传（HTTP Range）。
     * onProgress 0f..1f（无法拿到总长度时返回 0f 表示不定进度），每变化约 1% 回调一次。
     * 线程被中断时抛出 InterruptedException；网络异常时保留任务与 .part 供下次续传。
     */
    fun download(task: DownloadTask, onProgress: (Float) -> Unit): File {
        val episodeLock = episodeLocks.computeIfAbsent(task.episodeId) {
            java.util.concurrent.locks.ReentrantLock()
        }
        episodeLock.lockInterruptibly()
        try {
            val target = fileFor(task.episodeId)
            if (target.isFile && target.length() > 0L) {
                // 前台与 WorkManager 同时续传同一集时，后来者直接复用已完成文件。
                runCatching { idFileFor(target).writeText(task.episodeId, Charsets.UTF_8) }
                synchronized(lock) { removeTaskLocked(task.episodeId) }
                onProgress(1f)
                return target
            }
            return downloadLocked(task, onProgress)
        } finally {
            episodeLock.unlock()
        }
    }

    private fun downloadLocked(task: DownloadTask, onProgress: (Float) -> Unit): File {
        val target = fileFor(task.episodeId)
        val part = File(dir, target.name + ".part")
        synchronized(lock) {
            val tasks = loadTasksLocked().filterNot { it.episodeId == task.episodeId }
            saveTasksLocked(tasks + task)
        }
        BackgroundResume.scheduleDownloads(context)
        var conn: HttpURLConnection? = null
        try {
            var existing = if (part.isFile) part.length() else 0L
            if (existing > 0L && existing >= target.length() && target.isFile && target.length() > 0L) {
                // 目标文件已经完成（上次改名后没来得及清理 tasks.json）。
                runCatching { idFileFor(target).writeText(task.episodeId, Charsets.UTF_8) }
                synchronized(lock) { removeTaskLocked(task.episodeId) }
                onProgress(1f)
                return target
            }
            conn = open(task.url, existing)
            var code = conn.responseCode
            if (existing > 0L && code == 416) {
                // 分片长度不被服务端接受：丢弃分片从头下载。
                conn.disconnect()
                runCatching { part.delete() }
                existing = 0L
                conn = open(task.url, 0L)
                code = conn.responseCode
            }
            if (code !in 200..299) throw IOException("HTTP $code")
            val ranged = existing > 0L && code == 206
            var copied = if (ranged) existing else 0L
            val total = when {
                ranged -> parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    ?: conn.contentLengthLong.takeIf { it > 0L }?.plus(existing)
                    ?: 0L
                else -> conn.contentLengthLong.takeIf { it > 0L } ?: 0L
            }
            val knownTotal = total > 0L
            var lastPct = -1
            if (knownTotal) {
                val startPct = ((copied.coerceAtMost(total) * 100L) / total).toInt()
                lastPct = startPct
                onProgress((copied.coerceAtMost(total).toFloat() / total.toFloat()).coerceIn(0f, 1f))
            } else {
                onProgress(0f)
            }
            val outStream = FileOutputStream(part, ranged)
            conn.inputStream.use { input ->
                outStream.use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("下载已取消")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (knownTotal) {
                            val pct = ((copied.coerceAtMost(total) * 100L) / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress((copied.coerceAtMost(total).toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                    out.fd.sync()
                }
            }
            if (Thread.currentThread().isInterrupted) throw InterruptedException("下载已取消")
            if (copied <= 0L) throw IOException("下载内容为空")
            conn.disconnect()
            conn = null
            AtomicFiles.replace(part, target)
            runCatching { idFileFor(target).writeText(task.episodeId, Charsets.UTF_8) }
            synchronized(lock) { removeTaskLocked(task.episodeId) }
            onProgress(1f)
            return target
        } finally {
            conn?.disconnect()
        }
    }

    private fun open(url: String, existingBytes: Long): HttpURLConnection {
        return NetRoute.open(url, NetKind.API).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
            if (existingBytes > 0L) setRequestProperty("Range", "bytes=$existingBytes-")
        }
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.lastIndexOf('/')
        if (slash < 0) return null
        return header.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }

    private fun removeTaskLocked(episodeId: String) {
        val tasks = loadTasksLocked()
        val next = tasks.filterNot { it.episodeId == episodeId }
        if (next.size != tasks.size) saveTasksLocked(next)
    }

    private fun loadTasksLocked(): List<DownloadTask> {
        if (!tasksFile.isFile) return emptyList()
        val raw = runCatching { tasksFile.readText(Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        return DownloadTaskCodec.decode(raw)
    }

    private fun saveTasksLocked(tasks: List<DownloadTask>) {
        val tmp = File(dir, "tasks.json.tmp")
        runCatching {
            tmp.writeText(DownloadTaskCodec.encode(tasks), Charsets.UTF_8)
            AtomicFiles.replace(tmp, tasksFile)
        }
    }

    companion object {
        // 前台下载仓库与 WorkManager Worker 各建实例，任务清单锁与逐集锁必须进程内共享。
        private val lock = Any()
        private val episodeLocks =
            java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock>()
    }
}
