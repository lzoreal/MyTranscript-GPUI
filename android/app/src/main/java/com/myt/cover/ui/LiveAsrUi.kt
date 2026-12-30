package com.myt.cover.ui

import com.myt.cover.AppViewModel
import kotlin.math.roundToInt

/**
 * 经典主题实时识别：不再单开识别条 / 识别面板，识别行按播放头同步后直接接入原有文字稿与播放页字幕位。
 * 这里只提供统一的状态与当前句文案。
 */
internal fun classicLivePaused(vm: AppViewModel): Boolean {
    val pb = vm.playbackState
    return (vm.liveStream || vm.liveTapped) && vm.liveOn &&
        !pb.isPlaying && !pb.isBuffering && !pb.ended && pb.error == null && !pb.idle
}

internal fun classicLiveStatus(vm: AppViewModel): String = when {
    vm.liveErr -> vm.liveText.ifBlank { "实时识别不可用" }
    classicLivePaused(vm) -> "已暂停"
    vm.liveStream -> "实时识别 · 跟随直播"
    vm.liveTapped -> "实时识别 · 跟随播放"
    vm.advanceSecs > 0 && vm.liveAheadSec >= 1.0 -> "实时识别 · 已预识别 ${vm.liveAheadSec.roundToInt()} 秒"
    else -> "实时识别中…"
}

/** 当前播放位置对应的实时字幕句（已同步，不含提前量）；还没出字时给占位文案。 */
internal fun classicLiveCaption(vm: AppViewModel): String = when {
    vm.liveErr -> vm.liveText.ifBlank { "实时识别不可用" }
    vm.liveHeadline.isNotBlank() -> vm.liveHeadline
    classicLivePaused(vm) -> "已暂停"
    else -> "实时识别中…"
}