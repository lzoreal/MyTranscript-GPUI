package com.myt.cover.playback

/**
 * 播放唤醒策略：只有 http/https 网络流才需要 ExoPlayer 持网络唤醒锁（Partial WakeLock + WifiLock）；
 * 本地下载单集、录音文件、离线缓存（file/content/asset）用本地唤醒即可，熄屏播放不保持 WiFi 射频通电。
 */
object WakeModeRules {
    fun isNetworkStream(uri: String?): Boolean {
        val u = uri?.trim() ?: return false
        return u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true)
    }
}