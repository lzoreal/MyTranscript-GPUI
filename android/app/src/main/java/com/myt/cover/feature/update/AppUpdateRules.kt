package com.myt.cover.feature.update

import org.json.JSONObject
import java.net.URL
import java.util.Locale

/** Pure rules for GitHub release parsing, version comparison and ABI asset selection. */
object AppUpdateRules {
    const val REPO_OWNER = "lzoreal"
    const val REPO_NAME = "MyTranscript-GPUI"
    const val REPO = "$REPO_OWNER/$REPO_NAME"
    const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    const val HOMEPAGE = "https://github.com/$REPO"
    const val MAX_RELEASE_JSON_BYTES = 512L * 1024L
    const val MAX_APK_BYTES = 256L * 1024L * 1024L
    const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    const val MAX_NOTES_CHARS = 600
    const val MAX_NOTES_LINES = 12

    private val SEMVER_REGEX = Regex("^([0-9]+)\\.([0-9]+)\\.([0-9]+)(?:[-+].*)?$")
    private val APK_NAME_REGEX = Regex("^MyTranscript-([0-9]+\\.[0-9]+\\.[0-9]+)-(arm64-v8a|x86_64)\\.apk$")

    /** 解析 `v0.1.1` / `0.1.1` / `0.1.0-mvp` 这类版本号的前三段数字；后缀忽略。 */
    fun parseSemVer(raw: String?): SemVer? {
        val text = raw?.trim().orEmpty().removePrefix("v").removePrefix("V")
        if (text.isEmpty()) return null
        val match = SEMVER_REGEX.matchEntire(text) ?: return null
        return SemVer(
            major = match.groupValues[1].toIntOrNull() ?: return null,
            minor = match.groupValues[2].toIntOrNull() ?: return null,
            patch = match.groupValues[3].toIntOrNull() ?: return null,
        )
    }

    fun installedVersion(raw: String?): SemVer? = parseSemVer(raw)

    fun isNewer(latest: SemVer, current: SemVer): Boolean = latest > current

    /** 与发布 workflow 保持同一编码规则（major*10000 + minor*100 + patch）。 */
    fun versionCodeFor(version: SemVer): Long =
        version.major.toLong() * 10_000L + version.minor.toLong() * 100L + version.patch.toLong()

    fun parseRelease(json: String): ReleaseInfo? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) return null
        val tag = obj.optString("tag_name").trim()
        val version = parseSemVer(tag) ?: return null
        val assetsArr = obj.optJSONArray("assets")
        val assets = ArrayList<ReleaseAsset>()
        if (assetsArr != null) {
            for (i in 0 until assetsArr.length()) {
                val a = assetsArr.optJSONObject(i) ?: continue
                val name = a.optString("name").trim()
                val url = a.optString("browser_download_url").trim()
                if (name.isEmpty() || url.isEmpty()) continue
                assets.add(
                    ReleaseAsset(
                        name = name,
                        downloadUrl = url,
                        size = a.optLong("size", 0L).coerceAtLeast(0L),
                    )
                )
            }
        }
        val versionLabel = version.toString()
        val title = obj.optString("name").trim().ifEmpty { "MyTranscript $versionLabel" }
        return ReleaseInfo(
            tag = tag,
            version = version,
            versionLabel = versionLabel,
            title = title,
            notes = cleanNotes(obj.optString("body")),
            publishedAt = obj.optString("published_at").trim(),
            htmlUrl = obj.optString("html_url").trim(),
            assets = assets,
        )
    }

    /** 发布说明裁剪：保留段落与单行，限制行数/字符数，避免把整篇 changelog 塞进设置页。 */
    fun cleanNotes(raw: String?): String {
        val text = raw.orEmpty().replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.isEmpty()) return ""
        val out = StringBuilder()
        var pendingBlank = false
        var lines = 0
        for (rawLine in text.split('\n')) {
            val line = rawLine.trimEnd()
            if (line.isBlank()) {
                pendingBlank = out.isNotEmpty()
                continue
            }
            if (lines >= MAX_NOTES_LINES || out.length >= MAX_NOTES_CHARS) {
                out.append("\n…")
                break
            }
            if (out.isNotEmpty()) out.append(if (pendingBlank) "\n\n" else "\n")
            pendingBlank = false
            out.append(line)
            lines++
        }
        val collapsed = out.toString().trim()
        if (collapsed.length <= MAX_NOTES_CHARS) return collapsed
        return collapsed.take(MAX_NOTES_CHARS).trimEnd() + "…"
    }

    /** 资产名符合 `MyTranscript-<version>-<abi>.apk` 时返回 ABI，否则 null。 */
    fun assetAbi(name: String): String? {
        val m = APK_NAME_REGEX.matchEntire(name.trim()) ?: return null
        return m.groupValues[2]
    }

    fun fileNameFor(versionLabel: String, abi: String): String = "MyTranscript-$versionLabel-$abi.apk"

    /** 按设备 ABI 优先级挑选对应 release 资产；无匹配（或下载地址不可信）则 null。 */
    fun pickAsset(assets: List<ReleaseAsset>, supportedAbis: List<String>): ReleaseAsset? {
        val candidates = assets.filter { assetAbi(it.name) != null && isAllowedDownloadUrl(it.downloadUrl) }
        for (abi in supportedAbis) {
            val normalized = abi.trim().lowercase(Locale.US)
            if (normalized != "arm64-v8a" && normalized != "x86_64") continue
            candidates.firstOrNull { assetAbi(it.name) == normalized }?.let { return it }
        }
        return null
    }

    /** 下载地址只允许本项目 GitHub Release 的 HTTPS APK 资产。 */
    fun isAllowedDownloadUrl(url: String): Boolean {
        val parsed = runCatching { URL(url.trim()) }.getOrNull() ?: return false
        if (!parsed.protocol.equals("https", ignoreCase = true)) return false
        if (!parsed.host.equals("github.com", ignoreCase = true)) return false
        val path = parsed.path.orEmpty()
        return path.startsWith("/$REPO/releases/download/") && path.lowercase(Locale.US).endsWith(".apk")
    }

    fun totalFromContentRange(header: String?): Long? {
        val text = header?.trim().orEmpty()
        val slash = text.lastIndexOf('/')
        if (slash < 0) return null
        return text.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
