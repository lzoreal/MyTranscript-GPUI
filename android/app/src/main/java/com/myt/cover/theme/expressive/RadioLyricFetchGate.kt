package com.myt.cover.theme.expressive

/**
 * 电台歌词匹配请求去重与代次校验。
 * - 同一键已成功载入（fetched）时跳过，避免重复联网；
 * - loading 中也允许重新发起：宿主 LaunchedEffect 随页面切换被取消时桥接状态会停在 loading，
 *   若把 loading 当成「仍在请求」直接跳过，页面就会永远卡在加载态；
 * - 新请求或清空状态会推进代次，过期的旧请求返回时不得覆盖当前状态。
 */
internal class RadioLyricFetchGate {
    private var generation = 0

    /** 返回本次请求代次；同一键已完成时返回 null（无需请求）。 */
    fun begin(current: ExRadioLyrics, key: String): Int? {
        if (current.key == key && current.fetched) return null
        return ++generation
    }

    /** 清空 / 作废所有在途请求。 */
    fun invalidate() {
        generation++
    }

    /** 请求返回时代次与键都仍匹配，才允许写回结果。 */
    fun isCurrent(token: Int, current: ExRadioLyrics, key: String): Boolean =
        generation == token && current.key == key
}