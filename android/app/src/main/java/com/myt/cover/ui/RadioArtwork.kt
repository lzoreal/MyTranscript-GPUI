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

@Composable
internal fun rememberRadioArtwork(url: String?): ImageBitmap? {
    val key = RadioArtworkLoader.safeUrl(url)
    val bitmap by produceState<ImageBitmap?>(initialValue = RadioArtworkLoader.peek(key), key1 = key) {
        if (value == null && key != null) value = RadioArtworkLoader.load(key)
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
