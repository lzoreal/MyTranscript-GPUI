package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import kotlin.math.max

/**
 * 分享面板纯文本规则（对齐原型 SHEETS.share）：
 * - 单集链接：优先用 RSS/音频里的真实 http(s) 地址，其次节目 feed，绝不编造站内短链；
 * - 带时间戳链接：真实 URL 追加 `t=秒` 查询参数；没有 URL 时退回「标题 · m:ss」纯文本。
 */
object ShareRules {
    fun fmt(sec: Int): String {
        val s = max(0, sec)
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun episodeLink(ep: Episode, show: Show): String {
        val audio = ep.audioUrl?.trim().orEmpty()
        if (isHttp(audio)) return audio
        val feed = show.feedUrl.trim()
        if (isHttp(feed)) return feed
        return "${show.name} — ${ep.title}"
    }

    fun linkAt(ep: Episode, show: Show, positionSec: Int): String {
        val base = episodeLink(ep, show)
        val s = max(0, positionSec)
        if (!isHttp(base)) return "$base · ${fmt(s)}"
        val sep = if ('?' in base) '&' else '?'
        return "$base${sep}t=$s"
    }

    fun shareCardFileName(episodeId: String): String {
        val safe = episodeId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(48).ifBlank { "episode" }
        return "share-$safe.png"
    }

    private fun isHttp(value: String): Boolean =
        value.startsWith("http://") || value.startsWith("https://")
}