package com.myt.nshhost

import java.util.Locale
import kotlin.math.abs

/**
 * Pure (JVM-testable) rules for the system floating subtitle overlay window.
 *
 * They mirror the legacy Android [FloatingSubtitleService]/[FloatingSubtitleController] behaviour:
 * the window shows the current sentence as the primary line, the next sentence (or lyric line)
 * as the secondary line and the `m:ss–m:ss` time range as the footer; it only stays up while
 * overlay permission is granted, the switch is on and a track is playing.
 */
internal object FloatingSubtitleRules {
    const val DEFAULT_PRIMARY = "悬浮字幕已开启"
    const val MAX_TITLE = 160
    const val MAX_HEADER = 120
    const val MAX_PRIMARY = 240
    const val MAX_SECONDARY = 200
    const val MAX_FOOTER = 48
    const val LINE_END_FALLBACK_MS = 4_000L

    data class Frame(
        val header: String,
        val primary: String,
        val secondary: String,
        val footer: String,
    )

    /** A frame published by the app together with the track title it was built for. */
    data class Pushed(
        val title: String,
        val frame: Frame,
    )

    fun clean(value: String?, max: Int): String {
        if (value == null) return ""
        val collapsed = value.trim().replace(Regex("\\s+"), " ")
        return if (collapsed.length <= max) collapsed else collapsed.take(max)
    }

    /** Trims and caps every field; a blank primary falls back to the idle placeholder. */
    fun normalize(header: String?, primary: String?, secondary: String?, footer: String?): Frame {
        val cleanPrimary = clean(primary, MAX_PRIMARY)
        return Frame(
            header = clean(header, MAX_HEADER),
            primary = cleanPrimary.ifBlank { DEFAULT_PRIMARY },
            secondary = clean(secondary, MAX_SECONDARY),
            footer = clean(footer, MAX_FOOTER),
        )
    }

    /** `m:ss` clock used by the footer time range. */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    /** Index of the last line that has started at [positionMs]; 0 before the first line, -1 when empty. */
    fun lineIndexAt(lines: List<LyricLineSpec>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var index = 0
        for (i in lines.indices) {
            if (lines[i].timeMs <= positionMs) index = i else break
        }
        return index
    }

    fun headerFor(title: String, artist: String): String =
        clean(listOf(title.trim(), artist.trim()).filter { it.isNotEmpty() }.joinToString(" · "), MAX_HEADER)

    /**
     * Current + next line derived from the globally synced lyrics when the app has no page-driven
     * frame for the playing track. Returns null when there are no lyrics or they belong to
     * another track.
     */
    fun lyricFrame(session: SessionState, lyrics: LyricsSpec): Frame? {
        if (lyrics.lines.isEmpty()) return null
        val sessionTitle = session.title.trim()
        val lyricTitle = lyrics.trackTitle.trim()
        if (sessionTitle.isEmpty() || (lyricTitle.isNotEmpty() && lyricTitle != sessionTitle)) return null
        val index = lineIndexAt(lyrics.lines, session.positionMs)
        if (index < 0) return null
        val current = lyrics.lines[index]
        val next = lyrics.lines.getOrNull(index + 1)
        val start = current.timeMs.coerceAtLeast(0L)
        val end = if (next != null && next.timeMs > start) next.timeMs else start + LINE_END_FALLBACK_MS
        return Frame(
            header = headerFor(session.title, session.artist),
            primary = clean(current.text, MAX_PRIMARY).ifBlank { DEFAULT_PRIMARY },
            secondary = clean(next?.text, MAX_SECONDARY),
            footer = "${clock(start)}–${clock(end)}",
        )
    }

    /**
     * Picks what the overlay draws: a page-pushed frame wins while it belongs to the playing
     * track; otherwise lyrics synced globally fill in; otherwise the legacy idle placeholder.
     */
    fun resolve(session: SessionState, lyrics: LyricsSpec, pushed: Pushed?): Frame {
        val sessionTitle = session.title.trim()
        if (pushed != null && pushed.title.isNotBlank() && sessionTitle.isNotEmpty() && pushed.title == sessionTitle) {
            return pushed.frame
        }
        lyricFrame(session, lyrics)?.let { return it }
        return normalize("", DEFAULT_PRIMARY, "", "")
    }

    /** The overlay foreground service only stays up while enabled + granted + actually playing. */
    fun shouldRun(enabled: Boolean, canDrawOverlays: Boolean, hasTrack: Boolean, playing: Boolean): Boolean =
        enabled && canDrawOverlays && hasTrack && playing

    /** Vertical drag bounds (the legacy window lets x run free and clamps y to the screen). */
    fun clampVertical(y: Int, minY: Int, maxY: Int): Int = if (maxY < minY) minY else y.coerceIn(minY, maxY)

    fun dragThresholdPassed(dx: Float, dy: Float, slop: Float): Boolean = abs(dx) > slop || abs(dy) > slop
}
