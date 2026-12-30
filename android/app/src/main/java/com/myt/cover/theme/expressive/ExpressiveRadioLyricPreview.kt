package com.myt.cover.theme.expressive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.myt.cover.data.RadioLyricAligner
import kotlinx.coroutines.delay

/** 电台播放页的当前歌词行预览：当前句 + 下一句；无官方歌词时返回 null 由播放页回退曲名/实时字幕。 */
internal data class RadioLyricPreview(
    val current: String,
    val next: String,
    val aligned: Boolean,
)

private data class RadioPreviewAnchor(val wallMs: Long, val posMs: Long)

/**
 * 与歌词整页 [ExRadioLyricsTranscript] 共用同一套时间轴与自动/手动对齐规则：
 * - 每 400ms 推进一次；播放位置 = 播放基准 + 歌词偏移，或已建立锚点后按墙钟外推；
 * - 实时识别文本匹配到官方歌词行时自动建立锚点；纯文本歌词按匹配行高亮；
 * - 只读展示，不在这里建立手动锚点（手动点击仍在歌词整页）。
 */
@Composable
internal fun rememberRadioLyricPreview(state: ExUiState): RadioLyricPreview? {
    val lyrics = state.radioLyrics
    val picked = lyrics.current ?: return null
    val rawLines = picked.lines
    if (rawLines.isEmpty()) return null
    val rp = state.radioPlayer
    val liveHere = state.live.on && rp != null && state.live.here(rp.mediaId)

    var tickMs by remember(picked) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(picked) {
        while (true) {
            delay(400)
            tickMs = System.currentTimeMillis()
        }
    }
    val fallbackBase = remember(rp?.nowArtist, rp?.nowTitle) { System.currentTimeMillis() }
    val base = rp?.nowFetchedAt?.takeIf { it > 0L } ?: fallbackBase
    val defaultPosMs = if (rp != null) {
        (tickMs - base).coerceAtLeast(0L) + rp.lyricsOffsetMs
    } else {
        0L
    }

    val alignKey = remember(
        lyrics.key, lyrics.index, picked.title, picked.synced, rawLines.size,
        rp?.nowTitle, rp?.nowArtist,
    ) {
        listOf(
            lyrics.key, lyrics.index.toString(), picked.title, picked.synced, rawLines.size,
            rp?.nowTitle, rp?.nowArtist,
        )
    }
    var autoAnchor by remember(alignKey) { mutableStateOf<RadioPreviewAnchor?>(null) }
    var alignedLineHint by remember(alignKey) { mutableStateOf(-1) }
    var plainLine by remember(alignKey) { mutableStateOf(-1) }

    val liveAligning = liveHere && state.live.lines.isNotEmpty()
    LaunchedEffect(liveAligning, state.live.lines, rawLines, picked.synced) {
        if (!liveAligning) return@LaunchedEffect
        val latest = state.live.lines.lastOrNull { it.text.isNotBlank() } ?: return@LaunchedEffect
        val match = RadioLyricAligner.match(
            recognized = latest.text,
            lyricLines = rawLines.map { it.text },
            activeHint = alignedLineHint,
        ) ?: return@LaunchedEffect
        val matchedIndex = match.lineIndex
        if (picked.synced) {
            if (matchedIndex == alignedLineHint && autoAnchor != null) return@LaunchedEffect
            alignedLineHint = matchedIndex
            val lineMs = rawLines.getOrNull(matchedIndex)?.timeMs ?: return@LaunchedEffect
            val chunkMs = (com.myt.cover.playback.LiveAsrRules.CHUNK_SEC * 1000L).toLong()
            val now = System.currentTimeMillis()
            autoAnchor = RadioPreviewAnchor(wallMs = now, posMs = lineMs + chunkMs)
            tickMs = now
        } else {
            if (matchedIndex == alignedLineHint) return@LaunchedEffect
            alignedLineHint = matchedIndex
            plainLine = matchedIndex
        }
    }

    val posMs = if (picked.synced) {
        val anchor = autoAnchor
        if (anchor != null) {
            (anchor.posMs + (tickMs - anchor.wallMs)).coerceAtLeast(0L)
        } else {
            defaultPosMs
        }
    } else {
        0L
    }
    val active = when {
        picked.synced && rawLines.isNotEmpty() ->
            ExpressiveMapping.activeLyricIndex(rawLines, posMs).let { if (it < 0) 0 else it }
        !picked.synced && plainLine in rawLines.indices -> plainLine
        else -> -1
    }
    if (active !in rawLines.indices) return null
    return RadioLyricPreview(
        current = rawLines[active].text,
        next = rawLines.getOrNull(active + 1)?.text.orEmpty(),
        aligned = autoAnchor != null || (!picked.synced && plainLine >= 0),
    )
}