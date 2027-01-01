package com.myt.cover.data

import java.net.URI

/**
 * 在线仓库地址校验与镜像推导。
 *
 * 默认仓库为 GitHub；GitHub 仓库自动展开为 jsDelivr（主/备）与 raw.githubusercontent 镜像。
 * 也接受任意 HTTPS 仓库根地址（单镜像，路径末尾补 `/`）。
 */
object RepoUrls {
    const val DEFAULT_THEME_REPO = "https://github.com/lzoreal/MyTranscript-Themes"
    const val DEFAULT_PLUGIN_REPO = "https://github.com/lzoreal/MyTranscript-Plugins"

    private val NAME_RE = Regex("^[A-Za-z0-9_.-]+$")
    private val BRANCH_RE = Regex("^[A-Za-z0-9_.\\-/]+$")

    /** 校验并规范化仓库地址；空输入返回默认仓库；非法输入返回 null。 */
    fun normalizeInput(raw: String, defaultRepo: String): String? {
        val text = raw.trim()
        if (text.isEmpty()) return defaultRepo
        return normalizeRepoUrl(text)
    }

    /** 规范化 https 仓库地址；GitHub 仓库保留可选的 `/tree/<branch>`。 */
    fun normalizeRepoUrl(raw: String): String? {
        val text = raw.trim().trimEnd('/')
        if (text.isEmpty() || text.length > 300) return null
        if (!text.startsWith("https://")) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        val host = uri.host?.lowercase() ?: return null
        if (host.isBlank()) return null
        if (host != "github.com") return text

        val parts = uri.path.trim('/').split('/').filter { it.isNotEmpty() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        if (!NAME_RE.matches(owner) || !NAME_RE.matches(repo)) return null
        if (parts.size == 2) return "https://github.com/$owner/$repo"
        if (parts.size < 4 || parts[2] != "tree") return null
        val branch = parts.drop(3).joinToString("/")
        if (branch.isBlank() || !BRANCH_RE.matches(branch)) return null
        if (branch.split('/').any { it == "." || it == ".." }) return null
        return "https://github.com/$owner/$repo/tree/$branch"
    }

    /** 仓库内相对路径对应的镜像根列表（全部以 `/` 结尾）。 */
    fun mirrors(repoUrl: String): List<String> {
        val normalized = normalizeRepoUrl(repoUrl) ?: return emptyList()
        val uri = URI(normalized)
        if (!uri.host.equals("github.com", ignoreCase = true)) {
            return listOf(normalized.trimEnd('/') + "/")
        }
        val parts = uri.path.trim('/').split('/').filter { it.isNotEmpty() }
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        val branch = parts.drop(3).joinToString("/").takeIf { it.isNotBlank() } ?: "main"
        return listOf(
            "https://cdn.jsdelivr.net/gh/$owner/$repo@$branch/",
            "https://fastly.jsdelivr.net/gh/$owner/$repo@$branch/",
            "https://raw.githubusercontent.com/$owner/$repo/$branch/",
        )
    }
}
