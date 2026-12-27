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
import org.json.JSONObject
import java.io.File

class AndroidRadioGateway(context: Context) : RadioGateway {
    private val app = context.applicationContext
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // 种子版本来自很小的 taxonomy.json；只有缓存缺失/种子版本变化时才会重新读取 17MB 种子并解析，
    // 且不在进程内长期持有种子原文 String，避免 18MB 常驻内存。
    private val seedVersion: String? by lazy {
        runCatching {
            val raw = app.assets.open("radio/taxonomy.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            JSONObject(raw).optString("seed_sha256").ifBlank { null }
        }.getOrNull()
    }

    private val catalog = RadioRepository(
        cacheRoot = File(app.cacheDir, "radio-catalog-cache"),
        seedLoader = { null },
        seedReaderLoader = {
            runCatching {
                app.assets.open("radio/catalog_seed.json").bufferedReader(Charsets.UTF_8)
            }.getOrNull()
        },
        seedVersion = seedVersion,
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