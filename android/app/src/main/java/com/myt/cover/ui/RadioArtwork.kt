package com.myt.cover.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.feature.radio.RadioArtworkLoader

@Composable
internal fun rememberRadioArtwork(url: String?): ImageBitmap? {
    val key = RadioArtworkLoader.safeUrl(url)
    val bitmap by produceState<ImageBitmap?>(initialValue = RadioArtworkLoader.peek(key), key1 = key) {
        if (value == null && key != null) value = RadioArtworkLoader.load(key)
    }
    return bitmap
}