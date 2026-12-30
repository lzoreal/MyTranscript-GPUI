package com.myt.cover.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * 第三方插件清单：从文件（.json，或含 plugin.json / manifest.json 的 .zip）安装。
 *
 * 对齐原型「安装插件 从文件」与「插件只走宿主 api，拿不到原始存储与密钥」的约定：
 * 应用只读取并校验声明式清单，不执行任何插件脚本；清单必须显式列出所需宿主能力，
 * 未知或越权能力（如 secrets.read / raw-storage / script）直接拒绝安装。
 */
data class InstalledPlugin(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "",
    val description: String = "",
    val capabilities: List<String> = emptyList(),
    /** 声明式音源（音乐 / 有声书）；非音源插件为 null。 */
    val audioSource: AudioSourceSpec? = null,
    val enabled: Boolean = true,
    val installedAt: Long = 0L,
)

object PluginRules {
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_PLUGINS = 20

    /** 宿主显式公开的能力；插件只能申请这张表里的能力。 */
    val ALLOWED_CAPABILITIES: Map<String, String> = linkedMapOf(
        "ui.page" to "渲染插件页面",
        "library.read" to "读取节目与单集目录",
        "transcript.read" to "读取当前单集文字稿",
        "player.read" to "读取播放进度",
        "notes.read" to "读取笔记与书签",
        "network.fetch" to "经宿主网络路由抓取 HTTPS 内容",
        "audio.music" to "搜索并播放音乐",
        "audio.audiobook" to "搜索并播放有声书",
    )

    private val ID_RE = Regex("^[a-z0-9][a-z0-9._-]{1,39}$")

    sealed class Result {
        data class Ok(val plugin: InstalledPlugin) : Result()
        data class Invalid(val message: String) : Result()
    }

    fun capabilityLabel(key: String): String = ALLOWED_CAPABILITIES[key] ?: key

    fun parseBytes(bytes: ByteArray, nowMs: Long): Result {
        if (bytes.isEmpty()) return Result.Invalid("插件清单文件为空")
        val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
        val raw = if (isZip) {
            extractZipManifest(bytes) ?: return Result.Invalid("压缩包内没有 plugin.json 或 manifest.json，或清单超过 64 KB")
        } else {
            bytes
        }
        return parse(raw.toString(Charsets.UTF_8).removePrefix("\uFEFF"), nowMs)
    }

    private fun extractZipManifest(bytes: ByteArray): ByteArray? {
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var fallback: ByteArray? = null
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = entry.name.substringAfterLast('/').lowercase()
                        if (name == "plugin.json" || name == "manifest.json") {
                            val data = readBounded(zip)
                            return@use data
                        }
                        if (name.endsWith(".json") && fallback == null) {
                            fallback = readBounded(zip)
                        }
                    }
                    entry = zip.nextEntry
                }
                fallback
            }
        }.getOrNull()
    }

    private fun readBounded(zip: ZipInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            if (out.size() + n > MAX_MANIFEST_BYTES) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun parse(raw: String, nowMs: Long): Result {
        if (raw.length > MAX_MANIFEST_BYTES) return Result.Invalid("插件清单超过 64 KB")
        val obj = runCatching { JSONObject(raw.trim()) }.getOrNull()
            ?: return Result.Invalid("插件清单不是有效的 JSON")
        val id = obj.optString("id").trim()
        if (!ID_RE.matches(id)) {
            return Result.Invalid("插件 id 需为 2–40 位小写字母、数字、点、横线或下划线")
        }
        val name = obj.optString("name").trim()
        if (name.isEmpty() || name.length > 40) return Result.Invalid("插件名称需为 1–40 个字符")
        val version = obj.optString("version").trim()
        if (version.isEmpty() || version.length > 20) return Result.Invalid("插件版本需为 1–20 个字符")
        val author = obj.optString("author").trim().take(40)
        val description = obj.optString("description").trim().take(200)
        val caps = ArrayList<String>()
        val arr = obj.optJSONArray("capabilities")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val cap = arr.optString(i).trim()
                if (cap.isEmpty()) continue
                if (cap !in ALLOWED_CAPABILITIES) {
                    return Result.Invalid("插件清单请求了宿主不支持的权限：$cap")
                }
                if (cap !in caps) caps.add(cap)
            }
        }
        if (caps.size > ALLOWED_CAPABILITIES.size) return Result.Invalid("插件清单申请的能力过多")
        val audioSource = runCatching { AudioPluginRules.parseSpec(obj.optJSONObject("audioSource")) }
            .getOrElse { return Result.Invalid(it.message ?: "audioSource 声明无效") }
        val needsAudio = caps.any { it == AudioPluginRules.CAP_MUSIC || it == AudioPluginRules.CAP_AUDIOBOOK }
        if (needsAudio && audioSource == null) {
            return Result.Invalid("音源能力需要同时声明 audioSource")
        }
        if (audioSource != null) {
            AudioPluginRules.validateSpec(audioSource, caps)?.let { return Result.Invalid(it) }
        }
        return Result.Ok(
            InstalledPlugin(
                id = id,
                name = name,
                version = version,
                author = author,
                description = description,
                capabilities = caps,
                audioSource = audioSource,
                enabled = true,
                installedAt = nowMs,
            )
        )
    }

    /** 规范化写盘用清单（不含 enabled / installedAt，便于目录扫描时恢复）。 */
    fun encodeManifest(p: InstalledPlugin): String = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("version", p.version)
        .put("author", p.author)
        .put("description", p.description)
        .put("capabilities", JSONArray(p.capabilities))
        .apply { p.audioSource?.let { put("audioSource", AudioPluginRules.encodeSpec(it)) } }
        .toString()

    fun encodeInstalled(list: List<InstalledPlugin>): String {
        val arr = JSONArray()
        list.forEach { p ->
            val o = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("version", p.version)
                .put("author", p.author)
                .put("description", p.description)
                .put("capabilities", JSONArray(p.capabilities))
                .put("enabled", p.enabled)
                .put("installedAt", p.installedAt)
            p.audioSource?.let { o.put("audioSource", AudioPluginRules.encodeSpec(it)) }
            arr.put(o)
        }
        return arr.toString()
    }

    fun decodeInstalled(raw: String?): List<InstalledPlugin> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<InstalledPlugin>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (!ID_RE.matches(id)) continue
                val caps = ArrayList<String>()
                val ca = o.optJSONArray("capabilities")
                if (ca != null) {
                    for (j in 0 until ca.length()) {
                        val c = ca.optString(j).trim()
                        if (c in ALLOWED_CAPABILITIES && c !in caps) caps.add(c)
                    }
                }
                val audioSource = runCatching { AudioPluginRules.parseSpec(o.optJSONObject("audioSource")) }.getOrNull()
                val needsAudio = caps.any { it == AudioPluginRules.CAP_MUSIC || it == AudioPluginRules.CAP_AUDIOBOOK }
                if (needsAudio && audioSource == null) continue
                if (audioSource != null && AudioPluginRules.validateSpec(audioSource, caps) != null) continue
                out.add(
                    InstalledPlugin(
                        id = id,
                        name = o.optString("name").trim().take(40).ifBlank { id },
                        version = o.optString("version").trim().take(20).ifBlank { "0" },
                        author = o.optString("author").trim().take(40),
                        description = o.optString("description").trim().take(200),
                        capabilities = caps,
                        audioSource = audioSource,
                        enabled = o.optBoolean("enabled", true),
                        installedAt = o.optLong("installedAt", 0L),
                    )
                )
                if (out.size >= MAX_PLUGINS) break
            }
            out.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    fun capabilitySummary(p: InstalledPlugin): String =
        if (p.capabilities.isEmpty()) "未申请宿主能力（仅展示清单信息）"
        else p.capabilities.joinToString(" / ") { capabilityLabel(it) }
}