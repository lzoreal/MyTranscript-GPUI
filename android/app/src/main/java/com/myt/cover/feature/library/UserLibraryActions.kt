package com.myt.cover.feature.library

import com.myt.cover.data.PodcastFeedRepository
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackController
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 订阅切换：取消订阅外部源时联动失效内存 LRU 与磁盘 feed/章节缓存。 */
fun toggleSubscriptionAction(
    showId: String,
    subscriptions: Set<String>,
    onSubscriptions: (Set<String>) -> Unit,
    saveSubscriptions: (Set<String>) -> Unit,
    showById: (String) -> Show?,
    episodesOf: (String) -> List<Episode>,
    scope: CoroutineScope,
    feedRepository: PodcastFeedRepository,
    toast: (String) -> Unit,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    val removing = showId in subscriptions
    val next = if (removing) subscriptions - showId else subscriptions + showId
    onSubscriptions(next)
    saveSubscriptions(next)
    if (removing) {
        // 取消订阅外部源：联动失效内存 LRU 与磁盘 feed/章节缓存，避免已退订源继续常驻内存或读旧缓存。
        val show = showById(showId)
        if (show?.external == true && show.feedUrl.isNotBlank()) {
            val feedUrl = show.feedUrl
            val chapterUrls = episodesOf(showId).mapNotNull { it.chaptersUrl?.takeIf(String::isNotBlank) }.distinct()
            scope.launch {
                withContext(io) {
                    feedRepository.invalidateFeed(feedUrl)
                    chapterUrls.forEach { feedRepository.invalidateChapters(it) }
                }
            }
        }
    }
    toast(if (showId in next) "已订阅" else "已取消订阅")
}

fun toggleFavoriteAction(
    episodeId: String,
    favorites: Set<String>,
    onFavorites: (Set<String>) -> Unit,
    saveFavorites: (Set<String>) -> Unit,
    toast: (String) -> Unit,
) {
    val next = if (episodeId in favorites) favorites - episodeId else favorites + episodeId
    onFavorites(next)
    saveFavorites(next)
    toast(if (episodeId in next) "已收藏这一集" else "已取消收藏")
}

fun clearProgressAction(
    stopRadioSession: () -> Unit,
    stopAndClearPlayback: () -> Unit,
    onProgress: (Map<String, Long>) -> Unit,
    saveProgress: (Map<String, Long>) -> Unit,
    resetListenLog: () -> Unit,
    toast: (String) -> Unit,
) {
    stopRadioSession()
    stopAndClearPlayback()
    onProgress(emptyMap())
    saveProgress(emptyMap())
    resetListenLog()
    toast("已清除收听记录与统计")
}