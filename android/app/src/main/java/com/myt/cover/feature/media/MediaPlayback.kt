package com.myt.cover.feature.media

/**
 * 媒体条目的合成单集/节目标识规则。
 * 新条目使用通用 `media:` 前缀；读取历史数据时兼容旧的 `music:` 前缀。
 */
const val MEDIA_EPISODE_PREFIX = "media:"
private const val LEGACY_MEDIA_EPISODE_PREFIX = "music:"

fun mediaShowId(provider: String, artist: String): String =
    "$MEDIA_EPISODE_PREFIX$provider:$artist"

fun mediaEpisodeId(provider: String, trackId: String): String =
    "$MEDIA_EPISODE_PREFIX$provider:$trackId"

fun isMediaId(id: String?): Boolean {
    if (id == null) return false
    return id.startsWith(MEDIA_EPISODE_PREFIX) || id.startsWith(LEGACY_MEDIA_EPISODE_PREFIX)
}

fun isMediaEpisodeId(id: String?): Boolean = isMediaId(id)
