package com.myt.cover.feature.charts

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.ChartRepository
import com.myt.cover.data.OnlinePodcastHit
import java.io.File

/** Apple Podcasts 榜单平台出口：磁盘缓存位于 cacheDir/chart-cache。 */
class AndroidChartsGateway(context: Context) : ChartsGateway {
    private val repository = ChartRepository(File(context.applicationContext.cacheDir, "chart-cache"))

    override suspend fun fetch(region: String, tab: String, force: Boolean): List<ChartEntry> =
        repository.fetch(region, tab, force)

    override suspend fun lookupFeedUrl(appleId: String): String = repository.lookupFeedUrl(appleId)

    override suspend fun searchOnline(term: String): List<OnlinePodcastHit> = repository.searchOnline(term)

    override suspend fun artwork(url: String): ImageBitmap? = repository.loadArtwork(url)

    override fun trimMemory() = repository.clearArtMemoryCache()
}