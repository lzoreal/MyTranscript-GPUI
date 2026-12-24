package com.myt.cover.reader

import com.myt.cover.model.Alternate
import java.util.Locale

/**
 * Podcasting 2.0 面板的纯展示规则（对齐 MyTranscript `p20panel.rs`）：
 * 其他音源体积文案与标题回退，不碰 Android API，可在 JVM 单测里核对。
 */
object PodcastExtras {

    /**
     * 真壳 `fmtBytes`：< 1 MB 取整 KB，< 1 GB 一位 MB，否则两位 GB；0 显示空串。
     * 注意与下载页的 `formatBytes`（<=0 显示 `0 MB`、没有 KB 档）保持独立。
     */
    fun formatAltBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val n = bytes.toDouble()
        return when {
            n < mb -> "${(bytes / 1024L)} KB"
            n < gb -> String.format(Locale.US, "%.1f MB", n / mb)
            else -> String.format(Locale.US, "%.2f GB", n / gb)
        }
    }

    /** 标题为空回退 kind（type 属性），再为空兜「未命名音源」。 */
    fun alternateTitle(a: Alternate): String =
        a.title.ifBlank { a.kind }.ifBlank { "未命名音源" }

    /** 人物标签：role 与 group 用 ` · ` 连接，空项跳过。 */
    fun personSubtitle(role: String, group: String): String =
        listOf(role, group).filter { it.isNotBlank() }.joinToString(" · ")
}
