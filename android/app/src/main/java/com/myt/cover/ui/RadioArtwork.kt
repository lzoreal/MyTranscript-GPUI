package com.myt.cover.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import com.myt.cover.data.CoverTint
import com.myt.cover.data.TintPair

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.myt.cover.feature.radio.RadioArtworkLoader
import com.myt.cover.feature.radio.RadioSongArtworkLookup

@Composable
internal fun rememberRadioArtwork(url: String?): ImageBitmap? {
    val key = RadioArtworkLoader.safeUrl(url)
    val bitmap by produceState<ImageBitmap?>(initialValue = RadioArtworkLoader.peek(key), key1 = key) {
        // key 变化时 produceState 会保留旧值，必须先归零/归到新 key 的缓存，避免换台或复用项闪现上一张台标。
        value = RadioArtworkLoader.peek(key)
        if (value == null && key != null) value = RadioArtworkLoader.load(key)
    }
    return bitmap
}

/**
 * 电台「正在播放」封面：优先台方给的 coverUrl；没有时按「艺人 + 歌名」在线匹配（iTunes Search，600×600）；
 * 都拿不到才回退台标 favicon（仍无则界面显示首字标）。切歌时 key 变化自动作废旧请求结果。
 */
@Composable
internal fun rememberRadioNowArtwork(
    stationArtwork: String?,
    coverUrl: String?,
    title: String?,
    artist: String?,
): ImageBitmap? {
    val explicit = RadioArtworkLoader.safeUrl(coverUrl)
    val favicon = RadioArtworkLoader.safeUrl(stationArtwork)
    val cleanTitle = title.orEmpty().trim()
    val cleanArtist = artist.orEmpty().trim()
    val bitmap by produceState<ImageBitmap?>(
        initialValue = explicit?.let { RadioArtworkLoader.peek(it) },
        key1 = "${explicit.orEmpty()}|$cleanArtist|$cleanTitle|${favicon.orEmpty()}",
    ) {
        value = null
        if (explicit != null) {
            value = RadioArtworkLoader.load(explicit)
            return@produceState
        }
        if (cleanTitle.isNotEmpty()) {
            val matched = RadioSongArtworkLookup.lookup(cleanArtist, cleanTitle)
            if (matched != null) value = RadioArtworkLoader.load(matched)
        }
        if (value == null && favicon != null) {
            value = RadioArtworkLoader.load(favicon)
        }
    }
    return bitmap
}

/** 从已解码的在播音乐封面提取染色主题；缩到 48px 再取像素，避免播放器展开时的一次性开销。 */
internal fun tintRadioArtwork(bitmap: ImageBitmap?): TintPair? {
    if (bitmap == null) return null
    return runCatching {
        val src = bitmap.asAndroidBitmap()
        val maxSide = 48
        val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1))
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val scaled = if (w == src.width && h == src.height) src else Bitmap.createScaledBitmap(src, w, h, true)
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)
        CoverTint.extract(pixels, w, h)
    }.getOrNull()
}