package com.myt.cover.playback

/** 起播缓冲参数（毫秒）：Media3 DefaultLoadControl 默认要缓冲 2.5s 才开口，语音播客可更早起播。 */
internal object PlaybackStartupRule {
    const val MIN_BUFFER_MS = 15_000
    const val MAX_BUFFER_MS = 50_000
    const val BUFFER_FOR_PLAYBACK_MS = 1_000
    const val BUFFER_FOR_REBUFFER_MS = 2_500
}