package com.myt.cover.feature.downloads

import android.app.Application
import com.myt.cover.data.DownloadRepository
import com.myt.cover.data.DownloadTask

/** Android 平台实现：DownloadRepository 统一落盘到 files/downloads，支持 .part 续传。 */
class AndroidDownloadsGateway(app: Application) : DownloadsGateway {
    private val repo = DownloadRepository(app)

    override fun scan(): DownloadsSnapshot {
        val ids = repo.listIds()
        return DownloadsSnapshot(ids, ids.associateWith { repo.sizeOf(it) })
    }

    override fun download(task: DownloadTask, onProgress: (Float) -> Unit) {
        repo.download(task, onProgress)
    }

    override fun pendingTasks(): List<DownloadTask> = repo.pendingTasks()

    override fun delete(episodeId: String) = repo.delete(episodeId)

    override fun deleteOrphanParts() = repo.deleteOrphanParts()

    override fun filePath(episodeId: String): String = repo.fileFor(episodeId).absolutePath
}