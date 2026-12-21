package com.myt.cover.feature.ui

import com.myt.cover.model.Screen

/** 底栏胶囊可见性纯函数（P2-4）：把散落在 MainActivity 的条件收口为可单测规则。 */
fun shouldShowAppDock(
    screen: Screen,
    isMeOpen: Boolean,
    isPlayerOpen: Boolean,
    radioSheetOpen: Boolean,
    discoverChartOpen: Boolean,
    libraryAddSheetOpen: Boolean,
    hasCurrentEpisode: Boolean,
    hasLiveStation: Boolean,
): Boolean {
    val allowed = screen == Screen.Wall || screen == Screen.Radio || screen == Screen.Discover ||
        screen is Screen.EpisodeDetail || screen is Screen.ShowDetail
    if (!allowed || isMeOpen || isPlayerOpen) return false
    if (screen == Screen.Radio && radioSheetOpen) return false
    if (screen == Screen.Discover && discoverChartOpen) return false
    if (screen == Screen.Wall && libraryAddSheetOpen) return false
    return hasCurrentEpisode || hasLiveStation
}