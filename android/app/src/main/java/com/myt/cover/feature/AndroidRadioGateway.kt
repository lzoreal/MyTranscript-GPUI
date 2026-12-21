package com.myt.cover.feature

import android.content.Context
import com.myt.cover.data.RadioNowPlaying
import com.myt.cover.data.RadioNowPlayingRepository
import com.myt.cover.data.RadioRepository
import com.myt.cover.data.RadioScheduleRepository
import com.myt.cover.data.RadioScheduleResult
import com.myt.cover.data.RadioStation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class AndroidRadioGateway(context: Context) : RadioGateway {
    private val app = context.applicationContext
    private val seedText: String? by lazy {
        runCatching {
            app.assets.open("radio/catalog_seed.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
    }
    private val catalog = RadioRepository(File(app.cacheDir, "radio-catalog-cache")) { seedText }
    private val scheduleCache = RadioScheduleRepository(File(app.cacheDir, "radio-schedule-cache"))
    private val nowPlaying = RadioNowPlayingRepository()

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
}