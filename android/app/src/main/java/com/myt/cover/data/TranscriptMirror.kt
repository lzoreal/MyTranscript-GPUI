package com.myt.cover.data

/**
 * 在线文字稿候选地址。
 * 目录里的文字稿资产托管在 raw.githubusercontent.com，部分国内网络直连会超时/重置；
 * 这里在原始地址前插入 jsDelivr 公共镜像（仅对 GitHub raw 生效），失败后仍回退原地址。
 */
object TranscriptMirror {
    private val RAW_GITHUB = Regex("^https?://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$")

    private val CDN_HOSTS = listOf(
        "fastly.jsdelivr.net",
        "testingcf.jsdelivr.net",
        "gcore.jsdelivr.net",
    )

    fun candidates(url: String): List<String> {
        val raw = url.trim()
        if (raw.isEmpty()) return emptyList()
        val match = RAW_GITHUB.matchEntire(raw) ?: return listOf(raw)
        val (owner, repo, ref, path) = match.destructured
        val mirrors = CDN_HOSTS.map { host -> "https://$host/gh/$owner/$repo@$ref/$path" }
        return mirrors + raw
    }
}