package com.myt.cover.data

/**
 * 目录音频地址选择。
 *
 * 不少播客目录同时给出 `url`（带 pdst.fm / pscrb.fm / prfx.byspotify.com / swap.fm 等
 * 多级跟踪跳转链）和 `directUrl`（真正的音频直链）。播放器逐跳跟随每一条跳转都要重新
 * DNS / TCP / TLS，跨境时会把起播拖到十几秒；能确认是音频文件的直链应优先使用。
 * 同时目录里的 `directUrl` 并不总是音频（Podbean 有些条目填的是封面图），不能盲目替换。
 */
internal object AudioSourceRules {
    private val AUDIO_EXTENSIONS = listOf(
        ".mp3", ".m4a", ".m4b", ".aac", ".mp4", ".ogg", ".oga", ".opus", ".flac", ".wav",
    )

    fun pick(primary: String?, direct: String?): String? {
        val p = primary?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val d = direct?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        if (d != null && looksLikeAudio(d)) return d
        return p ?: d
    }

    internal fun looksLikeAudio(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return AUDIO_EXTENSIONS.any { path.endsWith(it) }
    }
}