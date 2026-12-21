package com.myt.cover.playback

/**
 * Media3 在 `Player.Listener.onMetadata` 里下发 ICY StreamTitle（IcyInfo），
 * 但不会把这条动态元数据同步回 `MediaController.mediaMetadata`；
 * 由 PlaybackService 写入这里，AppViewModel 按当前电台读取并解析。
 */
object IcyMetadataBus {
    @Volatile
    var mediaId: String? = null
        private set

    @Volatile
    var title: String? = null
        private set

    fun publish(mediaId: String?, title: String?) {
        this.mediaId = mediaId
        this.title = title?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun clear() {
        mediaId = null
        title = null
    }
}