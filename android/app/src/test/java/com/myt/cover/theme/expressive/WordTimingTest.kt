package com.myt.cover.theme.expressive

import com.myt.cover.model.WordTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** 逐词 transcript 纯计时口径：当前词 / 当前句 / 播放时钟插值（与 Windows `words.rs` / `reader_full.rs` 同步）。 */
class WordTimingTest {
    private fun word(text: String, start: Double, end: Double) = WordTime(text, start, end)

    private val lines = listOf(
        ExTranscriptLine(
            startSec = 0.0,
            endSec = 2.0,
            en = "Hello world",
            words = listOf(word("Hello", 0.0, 0.4), word("world", 0.4, 1.8)),
        ),
        ExTranscriptLine(startSec = 3.0, endSec = 5.0, en = "No words yet"),
        ExTranscriptLine(
            startSec = 6.0,
            endSec = 8.0,
            en = "Tail line",
            words = listOf(word("Tail", 6.0, 7.0), word("line", 7.0, 8.4)),
        ),
        ExTranscriptLine(startSec = 9.0, endSec = 10.5, en = "Next-start fallback"),
        ExTranscriptLine(startSec = 11.0, endSec = 11.8, en = "Line end fallback"),
    )

    @Test
    fun active_word_is_last_started_word() {
        val words = listOf(word("one", 0.0, 0.4), word("two", 0.4, 0.9), word("three", 0.9, 1.4))
        assertEquals(-1, activeWordIndex(words, -0.01))
        assertEquals(0, activeWordIndex(words, 0.0))
        assertEquals(0, activeWordIndex(words, 0.39))
        assertEquals(1, activeWordIndex(words, 0.4))
        assertEquals(2, activeWordIndex(words, 0.9))
        assertEquals(2, activeWordIndex(words, 10.0))
        assertEquals(-1, activeWordIndex(emptyList(), 1.0))
    }

    @Test
    fun sentence_word_index_uses_timed_starts_or_even_sweep_when_untimed() {
        val timed = listOf(word("one", 0.0, 0.4), word("two", 0.4, 0.9))
        // 有词级时间：以最后一个已开始词为准，不看句内比例
        assertEquals(0, activeWordIndex(timed, 0.2, 0.0, 2.0))
        assertEquals(1, activeWordIndex(timed, 0.5, 0.0, 2.0))
        assertEquals(-1, activeWordIndex(timed, -0.5, 0.0, 2.0))

        // 无词级时间（Windows 按空格切词兜底）：按句内进度均匀落到词上
        val untimed = List(4) { i -> word("w$i", 0.0, 0.0) }
        assertEquals(0, activeWordIndex(untimed, 9.0, 10.0, 14.0))
        assertEquals(0, activeWordIndex(untimed, 10.0, 10.0, 14.0))
        assertEquals(1, activeWordIndex(untimed, 11.5, 10.0, 14.0))
        assertEquals(2, activeWordIndex(untimed, 12.9, 10.0, 14.0))
        assertEquals(3, activeWordIndex(untimed, 15.0, 10.0, 14.0))
        // 句长非法时按 1 秒兜底，仍落在首词而不是越界
        assertEquals(0, activeWordIndex(untimed, 10.2, 10.0, 10.0))
        assertEquals(-1, activeWordIndex(emptyList(), 1.0, 0.0, 2.0))
    }

    @Test
    fun lyric_speech_fraction_interpolates_inside_each_word() {
        val timed = listOf(word("one", 0.0, 0.4), word("two", 0.4, 0.9))
        assertEquals(0f, transcriptSpeechFraction(timed, -0.5, 0.0, 1.0), 1e-5f)
        assertEquals(0.25f, transcriptSpeechFraction(timed, 0.2, 0.0, 1.0), 1e-5f)
        assertEquals(0.5f, transcriptSpeechFraction(timed, 0.4, 0.0, 1.0), 1e-5f)
        assertEquals(0.75f, transcriptSpeechFraction(timed, 0.65, 0.0, 1.0), 1e-5f)
        assertEquals(1f, transcriptSpeechFraction(timed, 10.0, 0.0, 1.0), 1e-5f)

        // 无词级时间：按整句进度推进，句长为 0 时停在 0 而不是除零
        val untimed = List(4) { i -> word("w$i", 0.0, 0.0) }
        assertEquals(0.5f, transcriptSpeechFraction(untimed, 12.0, 10.0, 14.0), 1e-5f)
        assertEquals(0f, transcriptSpeechFraction(untimed, 12.0, 10.0, 10.0), 1e-5f)
    }

    @Test
    fun word_clock_interpolates_from_snapshot_at_clamped_speed() {
        assertEquals(10.0, wordClockSec(baseMs = 10_000L, elapsedMs = 0.0, speed = 1f), 1e-6)
        assertEquals(11.0, wordClockSec(baseMs = 10_000L, elapsedMs = 500.0, speed = 2f), 1e-6)
        assertEquals(10.125, wordClockSec(baseMs = 10_000L, elapsedMs = 500.0, speed = 0.01f), 1e-6)
        assertEquals(12.0, wordClockSec(baseMs = 10_000L, elapsedMs = 500.0, speed = 99f), 1e-6)
        assertEquals(0.25f, clampWordSpeed(0.1f))
        assertEquals(4f, clampWordSpeed(8f))
        assertEquals(1.5f, clampWordSpeed(1.5f))
    }

    @Test
    fun active_line_uses_last_word_end_then_next_start_then_line_end() {
        // 句首之前不点亮
        assertEquals(-1, activeTranscriptLineIndex(lines, -0.1))
        assertEquals(0, activeTranscriptLineIndex(lines, 0.0))
        assertEquals(0, activeTranscriptLineIndex(lines, 1.7))

        // 末词终点 1.8 + 0.35 容差 = 2.15：之后进入句间空档不再亮最后一句
        assertEquals(0, activeTranscriptLineIndex(lines, 2.14))
        assertEquals(-1, activeTranscriptLineIndex(lines, 2.16))

        // 无词句：以下一句起点为句末（3.0 -> 直到 6.0 前都算当前句）
        assertEquals(1, activeTranscriptLineIndex(lines, 3.0))
        assertEquals(1, activeTranscriptLineIndex(lines, 5.9))

        // 末词终点 8.4 + 0.35 = 8.75
        assertEquals(2, activeTranscriptLineIndex(lines, 6.0))
        assertEquals(2, activeTranscriptLineIndex(lines, 8.74))
        assertEquals(-1, activeTranscriptLineIndex(lines, 8.76))

        // 无词且后面还有句子：以下一句起点为句末，直到下一句开始（11.0）前都亮本句；endSec 不截断
        assertEquals(3, activeTranscriptLineIndex(lines, 9.5))
        assertEquals(3, activeTranscriptLineIndex(lines, 10.9))

        // 无词的末句：没有下一句时以 endSec 11.8 + 0.35 = 12.15 收束
        assertEquals(4, activeTranscriptLineIndex(lines, 11.0))
        assertEquals(4, activeTranscriptLineIndex(lines, 12.14))
        assertEquals(-1, activeTranscriptLineIndex(lines, 12.16))

        // 空稿沿用既有语义返回 0
        assertEquals(0, activeTranscriptLineIndex(emptyList(), 5.0))
    }

    @Test
    fun custom_tolerance_is_respected() {
        assertEquals(-1, activeTranscriptLineIndex(lines, 2.3))
        assertEquals(0, activeTranscriptLineIndex(lines, 2.3, toleranceSec = 0.6))
        assertEquals(-1, activeTranscriptLineIndex(lines, 2.3, toleranceSec = 0.2))
        assertEquals(0, activeTranscriptLineIndex(lines, 1.8, toleranceSec = 0.0))
        assertEquals(-1, activeTranscriptLineIndex(lines, 1.81, toleranceSec = 0.0))
    }

    @Test
    fun ui_state_transcript_active_line_tracks_playback_position() {
        val ep = ExpressiveDemoData.episodes().first().copy(transcript = lines)
        val state = ExUiState(episodes = listOf(ep), nowPlayingId = ep.id)
        assertEquals(lines, state.transcript)
        assertEquals(0, state.copy(positionMs = 0L).transcriptActiveLine)
        assertEquals(0, state.copy(positionMs = 1_700L).transcriptActiveLine)
        assertEquals(-1, state.copy(positionMs = 2_200L).transcriptActiveLine)
        assertEquals(1, state.copy(positionMs = 3_000L).transcriptActiveLine)
        assertEquals(2, state.copy(positionMs = 7_000L).transcriptActiveLine)
        assertEquals(-1, state.copy(positionMs = 8_800L).transcriptActiveLine)
        // 空稿沿用既有语义返回 0
        assertEquals(0, ExUiState().transcriptActiveLine)
    }
}