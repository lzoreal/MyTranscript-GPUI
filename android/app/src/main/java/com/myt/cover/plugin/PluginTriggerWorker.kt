package com.myt.cover.plugin

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 周期唤醒插件宿主，补跑后台触发器（系统回收 :plugin_host 进程后仍能恢复调度）。
 * 最短周期 15 分钟，因此更高频的 interval 触发依赖宿主存续时的 15 秒轮询。
 */
class PluginTriggerWorker(
    context: Context,
    params: WorkerParameters,
) : Worker(context, params) {
    override fun doWork(): Result {
        PluginTriggerAlarm.schedule(applicationContext)
        val response = runCatching {
            PluginHostClient(applicationContext).call("pumpTriggers", JSONObject(), 20_000)
        }.getOrNull() ?: return Result.retry()
        val ok = response.optBoolean("ok", false)
        return if (ok) Result.success() else Result.retry()
    }

    companion object {
        private const val UNIQUE_NAME = "plugin-platform-triggers"

        fun schedule(context: Context) {
            runCatching {
                val request = PeriodicWorkRequestBuilder<PluginTriggerWorker>(15, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }
}