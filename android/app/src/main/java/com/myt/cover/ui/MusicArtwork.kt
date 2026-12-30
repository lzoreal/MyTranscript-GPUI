package com.myt.cover.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.feature.musichome.MusicArtworkLoader
import com.myt.cover.feature.radio.RadioSongArtworkLookup

/**
 * 音乐首页封面：优先用插件返回的封面 URL，内存/磁盘缓存由 MusicArtworkLoader 管理；
 * 缺封面或加载失败时可选用「艺人 + 歌名」经 iTunes Search 兜底。
 */
@Composable
internal fun rememberMusicArtwork(
    url: String?,
    title: String? = null,
    artist: String? = null,
    lookupMissing: Boolean = false,
): ImageBitmap? {
    val direct = MusicArtworkLoader.safeUrl(url)
    val cleanTitle = title.orEmpty().trim()
    val cleanArtist = artist.orEmpty().trim()
    val key = "${direct.orEmpty()}|$cleanArtist|$cleanTitle|$lookupMissing"
    val bitmap by produceState<ImageBitmap?>(
        initialValue = direct?.let { MusicArtworkLoader.peek(it) },
        key1 = key,
    ) {
        // key 变化时 produceState 会保留旧值，先归零/归到新 key 缓存，避免复用槽位闪现上一张封面。
        value = direct?.let { MusicArtworkLoader.peek(it) }
        if (value == null && direct != null) {
            value = MusicArtworkLoader.load(direct)
        }
        if (value == null && lookupMissing && cleanTitle.isNotEmpty()) {
            val matched = RadioSongArtworkLookup.lookup(cleanArtist, cleanTitle)
            if (matched != null) value = MusicArtworkLoader.load(matched)
        }
    }
    return bitmap
}
