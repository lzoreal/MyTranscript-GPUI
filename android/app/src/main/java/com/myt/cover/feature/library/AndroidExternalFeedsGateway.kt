package com.myt.cover.feature.library

import android.content.Context
import android.net.Uri
import com.myt.cover.data.CoverRepository
import com.myt.cover.data.ExternalFeedEntry
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.PodcastFeedRepository
import com.myt.cover.data.RssFeed
import com.myt.cover.model.Chapter
import com.myt.cover.model.Show

/** 外部 RSS / 章节 / OPML 平台出口：RSS 缓存仓库、封面缓存与 SAF 文本文件。 */
class AndroidExternalFeedsGateway(context: Context) : ExternalFeedsGateway {
    private val app = context.applicationContext
    private val feedRepository = PodcastFeedRepository(app)
    private val coverRepository = CoverRepository(app)

    override fun loadFeed(url: String, force: Boolean): RssFeed = feedRepository.loadFeed(url, force)
    override fun buildEntry(url: String, feed: RssFeed): ExternalFeedEntry = ExternalFeedMapper.build(url, feed)
    override fun deleteFeed(url: String) = feedRepository.deleteFeed(url)
    override fun forgetCover(show: Show) = coverRepository.forgetRemote(show)
    override fun loadChapters(url: String): List<Chapter> = feedRepository.loadChapters(url)
    override fun invalidateFeed(url: String) = feedRepository.invalidateFeed(url)
    override fun invalidateChapters(url: String) = feedRepository.invalidateChapters(url)

    override fun readUri(uri: String): String =
        app.contentResolver.openInputStream(Uri.parse(uri))
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("无法打开输入文件")

    override fun writeUri(uri: String, text: String) {
        app.contentResolver.openOutputStream(Uri.parse(uri), "wt")
            ?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
            ?: error("无法打开输出文件")
    }
}