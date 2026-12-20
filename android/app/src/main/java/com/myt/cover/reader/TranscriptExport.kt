package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToLong

/** 文字稿导出：SRT 字幕、JSON 数据与复制全文共用的纯格式化规则。 */
object TranscriptExport {
    fun plain(lines: List<TranscriptLine>, bilingual: Boolean): String = lines.joinToString("\n\n") { line ->
        if (bilingual && line.zh.isNotBlank()) "${line.en}\n${line.zh}" else line.en
    }

    fun srt(lines: List<TranscriptLine>, bilingual: Boolean): String {
        val sb = StringBuilder()
        lines.forEachIndexed { i, line ->
            val start = ms(line.startSec)
            val end = ms(line.endSec).coerceAtLeast(start + 1L)
            sb.append(i + 1).append('\n')
                .append(srtTime(start)).append(" --> ").append(srtTime(end)).append('\n')
                .append(if (bilingual && line.zh.isNotBlank()) "${line.en}\n${line.zh}" else line.en).append('\n')
            if (i != lines.lastIndex) sb.append('\n')
        }
        return sb.toString()
    }

    fun json(lines: List<TranscriptLine>, bilingual: Boolean): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("bilingual", bilingual)
        val arr = JSONArray()
        lines.forEachIndexed { i, line ->
            val obj = JSONObject()
            obj.put("index", i)
            obj.put("start", line.startSec)
            obj.put("end", line.endSec)
            obj.put("text", line.en)
            if (bilingual && line.zh.isNotBlank()) obj.put("translation", line.zh)
            arr.put(obj)
        }
        root.put("lines", arr)
        return root.toString(2)
    }

    private fun ms(sec: Double): Long = (sec.coerceAtLeast(0.0) * 1000.0).roundToLong()

    private fun srtTime(totalMs: Long): String {
        val h = totalMs / 3_600_000L
        val m = (totalMs / 60_000L) % 60L
        val s = (totalMs / 1000L) % 60L
        val milli = totalMs % 1000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }
}