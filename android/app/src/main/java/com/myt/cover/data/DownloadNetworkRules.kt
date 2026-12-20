package com.myt.cover.data

/** 下载网络策略纯规则：只在 Wi-Fi（或以太网）下下载，移动网络/无网时拦截新下载。 */
object DownloadNetworkRules {
    /**
     * @param wifiOnly 用户是否开启「只在 Wi-Fi 下下载」
     * @param onUnmeteredTransport 当前活动网络是否具备 Wi-Fi 或以太网传输
     * @return 是否应拦截本次下载
     */
    fun shouldBlock(wifiOnly: Boolean, onUnmeteredTransport: Boolean): Boolean = wifiOnly && !onUnmeteredTransport
}