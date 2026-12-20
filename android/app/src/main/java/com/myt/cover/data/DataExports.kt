package com.myt.cover.data

import com.myt.cover.playback.ListenLog
import com.myt.cover.reader.BookmarkItem
import com.myt.cover.reader.NoteItem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 本地数据导出（对齐原型「导出数据」：全部数据 JSON / 收听记录 CSV / 笔记与书签 Markdown）。 */
object DataExports {

    /** 收听记录 CSV：按日期升序，列出当天总时长、单集数与按节目时长。 */
    fun listenCsv(log: ListenLog): String {
        val sb = StringBuilder()
        sb.append("date,total_seconds,total_minutes,episodes,shows\n")
        log.days.values.sortedBy { it.date }.forEach { day ->
            val seconds = day.totalMs / 1000.0
            val showParts = day.showMs.entries
                .sortedByDescending { it.value }
                .joinToString(";") { (sid, ms) -> "$sid:${ms / 1000.0}" }
            val episodeCount = if (day.episodes.isNotEmpty()) day.episodes.size else day.showMs.size
            sb.append(csvField(day.date)).append(',')
                .append(String.format(Locale.US, "%.0f", seconds)).append(',')
                .append(String.format(Locale.US, "%.1f", seconds / 60.0)).append(',')
                .append(episodeCount).append(',')
                .append(csvField(showParts)).append('\n')
        }
        return sb.toString()
    }

    /** 笔记与书签 Markdown：没有记录时仍输出标题与「暂无」。 */
    fun notesMarkdown(notes: List<NoteItem>, bookmarks: List<BookmarkItem>): String {
        val sb = StringBuilder()
        sb.append("# MyTranscript 笔记与书签\n\n")
        sb.append("## 笔记（").append(notes.size).append("）\n\n")
        if (notes.isEmpty()) {
            sb.append("暂无笔记。\n\n")
        } else {
            notes.sortedByDescending { it.at }.forEach { n ->
                sb.append("### ").append(n.title.ifBlank { "精听复述" }).append(" · ").append(n.episodeId).append("\n\n")
                if (n.at > 0L) sb.append("- 记录于：").append(timeText(n.at)).append('\n')
                sb.append("\n")
                n.body.lines().forEach { line -> sb.append("> ").append(line).append('\n') }
                sb.append("\n")
            }
        }
        sb.append("## 书签（").append(bookmarks.size).append("）\n\n")
        if (bookmarks.isEmpty()) {
            sb.append("暂无书签。\n")
        } else {
            bookmarks.sortedByDescending { it.at }.forEach { b ->
                sb.append("### ").append(b.episodeTitle.ifBlank { b.episodeId }).append("\n\n")
                if (b.showName.isNotBlank()) sb.append("- 节目：").append(b.showName).append('\n')
                sb.append("- 位置：").append(clock(b.startSec)).append("（").append(b.episodeId).append("）\n")
                if (b.en.isNotBlank()) sb.append("- 原文：").append(b.en).append('\n')
                if (b.zh.isNotBlank()) sb.append("- 译文：").append(b.zh).append('\n')
                sb.append("\n")
            }
        }
        return sb.toString().trimEnd() + "\n"
    }

    private fun csvField(raw: String): String {
        if (raw.none { it == ',' || it == '"' || it == '\n' || it == '\r' }) return raw
        return "\"" + raw.replace("\"", "\"\"") + "\""
    }

    private fun clock(sec: Double): String {
        val total = sec.coerceAtLeast(0.0).toInt()
        val m = total / 60
        val s = total % 60
        return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s) else "%d:%02d".format(m, s)
    }

    private fun timeText(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
}

/** 自动备份规则：每天最多一份，保留最近 7 份。 */
object BackupRules {
    const val KEEP = 7
    private val FILE_RE = Regex("^backup-(\\d{4}-\\d{2}-\\d{2})\\.json$")

    fun dateKey(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone).toString()

    fun shouldRun(enabled: Boolean, lastBackupDate: String, todayKey: String): Boolean =
        enabled && todayKey.isNotBlank() && lastBackupDate.trim() != todayKey

    fun fileName(todayKey: String): String = "backup-$todayKey.json"

    /** 返回应该清理掉的旧备份文件名（按日期升序去掉超出 keep 的最旧文件）。 */
    fun prune(fileNames: List<String>, keep: Int = KEEP): List<String> {
        val valid = fileNames.filter { FILE_RE.matches(it) }.sorted()
        val excess = valid.size - keep.coerceAtLeast(0)
        return if (excess > 0) valid.take(excess) else emptyList()
    }
}