package com.myt.cover.notify

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.PodcastFeedRepository
import com.myt.cover.data.PodcastRss
import com.myt.cover.data.PrefsStore
import com.myt.cover.data.ShowPrefsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.concurrent.TimeUnit

/**
 * 后台周期刷新外部 RSS：强制拉取每个已订阅的外部源，与上次见过的单集 id 对比，
 * 有新单集时按「全局新单集通知 + 节目级覆盖」发系统通知。首次见到某个源只记基线不打扰。
 * 只依赖普通 SharedPreferences 与 RSS 缓存仓库，不启动整个 AppViewModel。
 */
class FeedRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext
        val prefs = PrefsStore(app)
        if (prefs.refreshHours <= 0) return@withContext Result.success()
        val urls = prefs.externalFeeds
        if (urls.isEmpty()) return@withContext Result.success()
        val repo = PodcastFeedRepository(app)
        val seenSp = app.getSharedPreferences("myt_feed_seen", Context.MODE_PRIVATE)
        val showPrefs = ShowPrefsStore.decode(prefs.showPrefsJson)
        urls.forEach { url ->
            runCatching {
                val feed = repo.loadFeed(url, force = true)
                val entry = ExternalFeedMapper.build(url, feed)
                val show = entry.show ?: return@runCatching
                val ids = entry.episodes.map { it.id }
                val key = "seen_" + PodcastRss.stableHash(url, 16)
                val had = seenSp.contains(key)
                val old = runCatching {
                    val arr = JSONArray(seenSp.getString(key, "[]") ?: "[]")
                    (0 until arr.length()).map { arr.getString(it) }.toSet()
                }.getOrDefault(emptySet())
                if (had) {
                    val fresh = entry.episodes.filter { it.id !in old }
                    val notify = showPrefs[show.id]?.notifyNew ?: prefs.newEpisodeNotify
                    if (fresh.isNotEmpty() && notify) {
                        NotificationHelper.notifyNewEpisodes(app, show.name, fresh.take(5).map { it.title })
                    }
                }
                val merged = (ids + old).take(600)
                seenSp.edit().putString(key, JSONArray(merged.toList()).toString()).apply()
            }
        }
        prefs.lastRefreshAt = System.currentTimeMillis()
        Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "myt_periodic_feed_refresh"
    }
}

/** 按设置里的「定时刷新订阅」小时数同步 WorkManager 周期任务；0 = 关闭。 */
object FeedRefreshScheduler {
    fun sync(context: Context) {
        val app = context.applicationContext
        val hours = runCatching { PrefsStore(app).refreshHours }.getOrDefault(0)
        val wm = runCatching { WorkManager.getInstance(app) }.getOrNull() ?: return
        if (hours <= 0) {
            runCatching { wm.cancelUniqueWork(FeedRefreshWorker.UNIQUE_NAME) }
            return
        }
        val minutes = (hours * 60L).coerceAtLeast(15L)
        val request = PeriodicWorkRequestBuilder<FeedRefreshWorker>(minutes, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        runCatching {
            wm.enqueueUniquePeriodicWork(
                FeedRefreshWorker.UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }
}
