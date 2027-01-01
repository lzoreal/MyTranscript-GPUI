package com.myt.cover.feature.radio

import android.content.Context
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingRepository
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioScheduleRepository
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import java.io.File

class AndroidRadioGateway(context: Context) : RadioGateway {
    private val app = context.applicationContext
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 电台目录不再内置进 APK：无缓存时同步拉取线上完整目录并写入磁盘缓存，之后每次冷启动先读
    // 版本文件，和本地 hosted_at 不一致才重新下载完整目录。
    private val catalog = RadioRepository(
        cacheRoot = File(app.cacheDir, "radio-catalog-cache"),
        backgroundScope = refreshScope,
    )
    private val scheduleCache = RadioScheduleRepository(File(app.cacheDir, "radio-schedule-cache"))
    private val nowPlaying = RadioNowPlayingRepository()

    /** ViewModel 销毁时取消后台在线刷新作用域，避免页面销毁后仍合并 37k 目录并写 16MB 缓存。 */
    fun close() {
        refreshScope.cancel()
    }

    override suspend fun fetchStations(category: String, force: Boolean): Pair<List<RadioStation>, Boolean> =
        withContext(Dispatchers.IO) { catalog.fetch(category, force) }

    override suspend fun checkCatalogUpdates(): List<RadioStation>? =
        withContext(Dispatchers.IO) { catalog.checkForUpdates() }

    override suspend fun fetchSchedule(
        station: RadioStation,
        nowMs: Long,
        force: Boolean,
    ): RadioScheduleResult = withContext(Dispatchers.IO) {
        scheduleCache.fetch(station, nowMs, force)
    }

    override suspend fun fetchNowPlaying(station: RadioStation): RadioNowPlaying? =
        withContext(Dispatchers.IO) { nowPlaying.fetch(station) }

    /** 释放仓库内存里的 37k 目录（磁盘缓存保留）；下次 fetchStations 时重新流式读缓存。 */
    override fun clearMemory() {
        catalog.clearMemory()
    }
}