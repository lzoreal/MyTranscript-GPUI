package com.myt.nshhost

import org.json.JSONObject
import java.util.Locale

/** HyperOS focus notification protocols: legacy RemoteViews (HyperOS 1) and FocusTemplateV3 (HyperOS 2+). */
enum class XiaomiFocusProtocol { NONE, LEGACY_REMOTE_VIEWS, FOCUS_TEMPLATE_V3 }

/** One frame of the lock screen / AOD lyric bridge: current line, next line, AOD title and track info. */
data class LyricFrame(
    val trackTitle: String,
    val artist: String,
    val stationName: String,
    val currentLine: String,
    val nextLine: String,
    val aodTitle: String,
    val smallText: String,
    val lineIndex: Int,
    val synced: Boolean,
)

/**
 * Pure logic of the HyperOS lyric bridge, ported from the old Android app
 * (`XiaomiFocusLyricRules` / `RadioLyricsRules.activeIndex`). No Android APIs, so it is covered
 * by plain JVM unit tests.
 */
object HostLyricRules {
    const val CHANNEL_ID = "myt_aod_lyrics"
    const val NOTIFICATION_ID = 4318
    const val FOCUS_PARAM = "miui.focus.param"
    const val FOCUS_PICS = "miui.focus.pics"
    const val LOGO_KEY = "miui.focus.pic_island_logo"
    const val PRIMARY_IMAGE_KEY = "miui.focus.pic_island_primary"
    const val SECONDARY_IMAGE_KEY = "miui.focus.pic_island_secondary"
    const val BUSINESS_NAME = "custom_island"
    const val FOCUS_V3_SERIAL_NAME =
        "com.xzakota.hyper.notification.focus.FocusNotification.FocusTemplateFactory.V3"
    const val AOD_MAX_CHARS = 24
    const val LINE_MAX_CHARS = 32
    const val SMALL_MAX_CHARS = 12
    const val FOCUS_PROTOCOL_SETTING = "notification_focus_protocol"

    /** Xiaomi-family + HyperOS only; MIUI and other Android builds get no duplicate lyric notification. */
    fun isHyperOsDevice(
        manufacturer: String,
        brand: String,
        incremental: String,
        display: String,
        osVersionName: String = "",
    ): Boolean {
        val vendor = "$manufacturer $brand".lowercase(Locale.ROOT)
        val xiaomi = vendor.contains("xiaomi") || vendor.contains("redmi") || vendor.contains("poco")
        if (!xiaomi) return false
        if (osVersionName.isNotBlank()) return true
        val build = "$incremental $display".uppercase(Locale.ROOT)
        return build.contains("HYPEROS") || build.startsWith("OS")
    }

    /**
     * Picks the protocol from vendor, OS version name and the system setting
     * `notification_focus_protocol`: 1 → legacy focus RemoteViews, >= 2 → FocusTemplateV3,
     * 0 → OS1/V816 falls back to legacy, everything newer to V3.
     */
    fun resolveFocusProtocol(
        manufacturer: String,
        brand: String,
        incremental: String,
        display: String,
        osVersionName: String,
        protocolSetting: Int,
    ): XiaomiFocusProtocol {
        val vendor = "$manufacturer $brand".lowercase(Locale.ROOT)
        val xiaomi = vendor.contains("xiaomi") || vendor.contains("redmi") || vendor.contains("poco")
        if (!xiaomi) return XiaomiFocusProtocol.NONE
        val hyper = isHyperOsDevice(manufacturer, brand, incremental, display, osVersionName) || protocolSetting > 0
        if (!hyper) return XiaomiFocusProtocol.NONE
        if (protocolSetting >= 2) return XiaomiFocusProtocol.FOCUS_TEMPLATE_V3
        if (protocolSetting == 1) return XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS
        val os = osVersionName.trim().uppercase(Locale.ROOT)
        return if (os.startsWith("OS1") || os.startsWith("V816")) {
            XiaomiFocusProtocol.LEGACY_REMOTE_VIEWS
        } else {
            XiaomiFocusProtocol.FOCUS_TEMPLATE_V3
        }
    }

    fun legacyTitleText(frame: LyricFrame): String {
        val track = clip(frame.trackTitle.ifBlank { frame.stationName }, LINE_MAX_CHARS)
        return track.ifBlank { "正在播放" }
    }

    fun legacySubtitleText(frame: LyricFrame): String = frame.artist.ifBlank { frame.stationName }

    fun legacyHeading(frame: LyricFrame): String {
        val title = legacyTitleText(frame)
        val subtitle = legacySubtitleText(frame)
        return listOf(title, subtitle)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .joinToString(" · ")
            .let { clip(it, 48) }
    }

    fun cleanText(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(if (ch.isWhitespace() || ch.isISOControl()) ' ' else ch)
        }
        return sb.toString().replace(Regex(" +"), " ").trim()
    }

    /** Clips to [max] UTF-16 units without splitting a surrogate pair, appending "…" when cut. */
    fun clip(raw: String, max: Int): String {
        val text = cleanText(raw)
        if (max <= 0) return ""
        if (text.length <= max) return text
        if (max == 1) return "…"
        var end = max - 1
        if (end > 0 && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    /** Index of the last line whose timestamp is <= [positionMs]; -1 before the first line. */
    fun activeIndex(lines: List<LyricLineSpec>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    fun frameFor(
        lines: List<LyricLineSpec>,
        synced: Boolean,
        positionMs: Long,
        trackTitle: String,
        artist: String,
        stationName: String,
    ): LyricFrame? {
        if (lines.isEmpty()) return null
        val track = cleanText(trackTitle).ifBlank { cleanText(stationName) }
        val active = if (synced) activeIndex(lines, positionMs.coerceAtLeast(0L)) else 0
        val started = !synced || active >= 0
        val currentRaw = if (started) lines[active.coerceAtLeast(0)].text else track
        val nextRaw = if (synced) lines.getOrNull(active + 1)?.text.orEmpty() else ""
        val aodRaw = if (started) currentRaw else track
        val current = clip(currentRaw, LINE_MAX_CHARS).ifBlank { clip(track, LINE_MAX_CHARS) }
        val next = clip(nextRaw, LINE_MAX_CHARS)
        return LyricFrame(
            trackTitle = track,
            artist = cleanText(artist),
            stationName = cleanText(stationName),
            currentLine = current,
            nextLine = next,
            aodTitle = clip(aodRaw, AOD_MAX_CHARS).ifBlank { clip(track, AOD_MAX_CHARS) },
            smallText = clip(current, SMALL_MAX_CHARS),
            lineIndex = active,
            synced = synced,
        )
    }

    /**
     * HyperOS FocusTemplateV3 payload: `aodTitle` is the line shown on lock screen / AOD,
     * `bigIslandArea` shows the current line on the left and the next line on the right,
     * `smallIslandArea` is the compact island text.
     */
    fun buildFocusPayload(frame: LyricFrame): String {
        val current = clip(frame.currentLine, LINE_MAX_CHARS)
            .ifBlank { clip(frame.trackTitle, LINE_MAX_CHARS) }
            .ifBlank { "正在播放" }
        val next = clip(frame.nextLine, LINE_MAX_CHARS)
        val aod = clip(frame.aodTitle, AOD_MAX_CHARS).ifBlank { clip(current, AOD_MAX_CHARS) }
        val small = clip(frame.smallText, SMALL_MAX_CHARS).ifBlank { clip(current, SMALL_MAX_CHARS) }
        val track = clip(frame.trackTitle, 48).ifBlank { frame.stationName }
        val artist = clip(frame.artist, 36)
        val sub = artist.ifBlank { clip(frame.stationName, 24) }

        val bigArea = JSONObject().put(
            "imageTextInfoLeft",
            JSONObject()
                .put("type", 1)
                .put("picInfo", JSONObject().put("type", 1).put("pic", PRIMARY_IMAGE_KEY))
                .put("textInfo", summaryText(current, narrow = false)),
        )
        if (next.isNotBlank()) bigArea.put("textInfo", summaryText(next, narrow = true))

        val island = JSONObject()
            .put("islandProperty", 1)
            .put("islandOrder", false)
            .put("highlightColor", "#FFFFFFFF")
            .put("bigIslandArea", bigArea)
            .put(
                "smallIslandArea",
                JSONObject().put(
                    "imageTextInfoRight",
                    JSONObject()
                        .put("type", 6)
                        .put("picInfo", JSONObject().put("type", 4).put("pic", PRIMARY_IMAGE_KEY))
                        .put("textInfo", summaryText(small, narrow = true)),
                ),
            )

        val baseInfo = JSONObject()
            .put("type", 1)
            .put("title", htmlEscape(current))
            .put("content", htmlEscape(track.ifBlank { "正在播放" }))
            .put("showDivider", sub.isNotBlank())
            .put("colorTitle", "#FFFFFFFF")
            .put("colorTitleDark", "#FFFFFFFF")
        if (sub.isNotBlank()) baseInfo.put("subTitle", htmlEscape(sub))

        val paramV2 = JSONObject()
            .put("protocol", 1)
            .put("business", BUSINESS_NAME)
            .put("ticker", current)
            .put("tickerPic", LOGO_KEY)
            // aodTitle / island text stay raw as in the reference implementation; only baseInfo is HTML escaped.
            .put("aodTitle", aod)
            .put("aodPic", LOGO_KEY)
            .put("updatable", true)
            .put("reopen", "close")
            .put("enableFloat", false)
            .put("islandFirstFloat", false)
            .put("baseInfo", baseInfo)
            .put("param_island", island)

        return JSONObject()
            .put("type", FOCUS_V3_SERIAL_NAME)
            .put("param_v2", paramV2)
            .toString()
    }

    private fun summaryText(title: String, narrow: Boolean): JSONObject = JSONObject()
        .put("title", title)
        .put("narrowFont", narrow)
        .put("showHighlightColor", true)

    private fun htmlEscape(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }
}
