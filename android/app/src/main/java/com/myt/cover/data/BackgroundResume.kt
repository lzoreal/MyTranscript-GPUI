package com.myt.cover.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** 后台续传是否仍值得重试：任务未被用户取消、目标文件未就绪且未超过次数上限。 */
object BackgroundResumePolicy {
    const val MAX_ATTEMPTS = 3

    fun shouldRetry(attempt: Int, taskStillPending: Boolean, targetReady: Boolean): Boolean =
        taskStillPending && !targetReady && attempt < MAX_ATTEMPTS
}

/**
 * WorkManager 后台续传调度：
 * - 播客音频任务在 `DownloadRepository.download` 写入任务清单时排队，网络恢复且进程被杀后可继续 Range 下载；
 * - Vosk 模型在开始下载分片后排队，只对已存在 `.part` 的中断任务生效，不会凭空触发下载。
 */
object BackgroundResume {
    const val DOWNLOAD_WORK = "myt-download-resume"
    const val ASR_MODEL_WORK = "myt-asr-model-resume"

    fun scheduleDownloads(context: Context) {
        val app = context.applicationContext ?: context
        val request = OneTimeWorkRequestBuilder<DownloadResumeWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app)
            .enqueueUniqueWork(DOWNLOAD_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun scheduleAsrModel(context: Context) {
        val app = context.applicationContext ?: context
        val request = OneTimeWorkRequestBuilder<AsrModelResumeWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app)
            .enqueueUniqueWork(ASR_MODEL_WORK, ExistingWorkPolicy.REPLACE, request)
    }
}

/** 后台续传未完成的播客音频；与前台下载共用仓库内逐集锁，避免重复写同一个 `.part`。 */
class DownloadResumeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = DownloadRepository(applicationContext)
        var retry = false
        var exhausted = false
        for (task in repo.pendingTasks()) {
            if (!repo.hasTask(task.episodeId)) continue
            try {
                repo.download(task) { fraction ->
                    if (fraction < 1f && !repo.hasTask(task.episodeId)) {
                        throw InterruptedException("下载已取消")
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                val pending = repo.hasTask(task.episodeId)
                val ready = repo.fileFor(task.episodeId).isFile
                if (BackgroundResumePolicy.shouldRetry(runAttemptCount, pending, ready)) {
                    retry = true
                } else if (pending && !ready) {
                    exhausted = true
                }
            }
        }
        when {
            retry -> Result.retry()
            exhausted -> Result.failure()
            else -> Result.success()
        }
    }
}

/** 后台续传被中断的 Vosk 模型 `.part`；校验/解压失败会删除分片，因此不会无限重试。 */
class AsrModelResumeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = OfflineAsrRepository(applicationContext)
        val part = File(applicationContext.filesDir, "vosk/model.zip.part")
        if (repo.isModelReady() || !part.isFile) return@withContext Result.success()
        try {
            repo.downloadModel(force = false) {}
            Result.success()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            val stillPending = !repo.isModelReady() && part.isFile
            val retry = BackgroundResumePolicy.shouldRetry(
                attempt = runAttemptCount,
                taskStillPending = stillPending,
                targetReady = repo.isModelReady(),
            )
            when {
                retry -> Result.retry()
                stillPending -> Result.failure()
                else -> Result.success()
            }
        }
    }
}