package com.myt.cover.playback

import com.myt.cover.data.RadioLyricLine
import com.myt.cover.data.RadioLyricsRules
import org.json.JSONObject
import java.util.Locale

/** HyperOS 焦点通知协议：旧版 RemoteViews（HyperOS 1 / protocol 1）与 FocusTemplateV3（HyperOS 2+）。 */
enum class XiaomiFocusProtocol { NONE, LEGACY_REMOTE_VIEWS, FOCUS_TEMPLATE_V3 }

/** 息屏歌词一帧：当前行、下一行、AOD 标题与曲目信息。 */
data class XiaomiFocusLyricFrame(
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

/** HyperOS 识别规则与 Focus 通知纯逻辑：不依赖 Android API，JVM 单测直接覆盖。 */
object XiaomiFocusLyricRules {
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
    const val MAX_PAYLOAD_BYTES = 3_072
    const val FOCUS_PROTOCOL_SETTING = "notification_focus_protocol"

    // HyperOS 1 / protocol 1 旧版焦点通知：通过 RemoteViews 提供通知、深色与 AOD 息屏视图。
    const val LEGACY_FOCUS_RV = "miui.focus.rv"
    const val LEGACY_FOCUS_RV_NIGHT = "miui.focus.rvNight"
    const val LEGACY_FOCUS_RV_AOD = "miui.focus.rvAod"
    const val LEGACY_FOCUS_RV_BAR = "miui.focus.rvBar"
    const val LEGACY_FOCUS_RV_BAR_NIGHT = "miui.focus.rvBarNight"
    const val LEGACY_FOCUS_RV_PENDING_INTENT = "miui.focus.rvPendingIntent"
    const val LEGACY_FOCUS_TICKER = "miui.focus.ticker"
    const val LEGACY_FOCUS_ENABLE_ALERT = "miui.focus.enableAlert"
    const val LEGACY_FOCUS_ICON_ID = "miui.focus.iconId"
    const val LEGACY_FOCUS_TEXT_IDS = "miui.focus.textIds"
    const val LEGACY_FOCUS_CONTAINER_ID = "miui.focus.containerId"
    const val LEGACY_FOCUS_NORMAL_HEIGHT = "miui.focus.normalHeight"
    const val LEGACY_FOCUS_REOPEN = "miui.focus.reopen"

    /** 仅小米系 + HyperOS 才发 Focus 通知；MIUI / 其他 Android 不生成重复通知。 */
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
     * 按厂商、OS 版本与系统设置 `notification_focus_protocol` 选择协议：
     * - 1：HyperOS 1，使用 `miui.focus.rv*` RemoteViews；
     * - >= 2：使用 `miui.focus.param` FocusTemplateV3；
     * - 缺失设置时按 OS1 版本名回退判断。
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

    fun legacyTitleText(frame: XiaomiFocusLyricFrame): String {
        val track = clip(frame.trackTitle.ifBlank { frame.stationName }, LINE_MAX_CHARS)
        return track.ifBlank { "正在播放" }
    }

    fun legacySubtitleText(frame: XiaomiFocusLyricFrame): String = frame.artist.ifBlank { frame.stationName }

    fun cleanText(raw: String): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(if (ch.isWhitespace() || ch.isISOControl()) ' ' else ch)
        }
        return sb.toString().replace(Regex(" +"), " ").trim()
    }

    /** 截断到 [max] 个 UTF-16 单元（不会切坏代理对），超长时末尾补「…」。 */
    fun clip(raw: String, max: Int): String {
        val text = cleanText(raw)
        if (max <= 0) return ""
        if (text.length <= max) return text
        if (max == 1) return "…"
        var end = max - 1
        if (end > 0 && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        return text.substring(0, end).trimEnd() + "…"
    }

    fun frameFor(
        lines: List<RadioLyricLine>,
        synced: Boolean,
        positionMs: Long,
        trackTitle: String,
        artist: String,
        stationName: String,
    ): XiaomiFocusLyricFrame? {
        if (lines.isEmpty()) return null
        val track = cleanText(trackTitle).ifBlank { cleanText(stationName) }
        val active = if (synced) RadioLyricsRules.activeIndex(lines, positionMs.coerceAtLeast(0L)) else 0
        val started = !synced || active >= 0
        val currentRaw = if (started) lines[active.coerceAtLeast(0)].text else track
        val nextRaw = if (synced) lines.getOrNull(active + 1)?.text.orEmpty() else ""
        val aodRaw = if (started) currentRaw else track
        val current = clip(currentRaw, LINE_MAX_CHARS).ifBlank { clip(track, LINE_MAX_CHARS) }
        val next = clip(nextRaw, LINE_MAX_CHARS)
        return XiaomiFocusLyricFrame(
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
     * HyperOS FocusTemplateV3 通知载荷：`aodTitle` 供锁屏/AOD 显示当前歌词，
     * `bigIslandArea` 左侧为当前句、右侧为下一句，`smallIslandArea` 为紧凑岛文字。
     */
    fun buildFocusPayload(frame: XiaomiFocusLyricFrame): String {
        val current = clip(frame.currentLine, LINE_MAX_CHARS)
            .ifBlank { clip(frame.trackTitle, LINE_MAX_CHARS) }
            .ifBlank { "正在播放" }
        val next = clip(frame.nextLine, LINE_MAX_CHARS)
        val aod = clip(frame.aodTitle, AOD_MAX_CHARS)
            .ifBlank { clip(current, AOD_MAX_CHARS) }
        val small = clip(frame.smallText, SMALL_MAX_CHARS).ifBlank { clip(current, SMALL_MAX_CHARS) }
        val track = clip(frame.trackTitle, 48).ifBlank { frame.stationName }
        val artist = clip(frame.artist, 36)
        val sub = artist.ifBlank { clip(frame.stationName, 24) }

        val currentText = summaryText(current, narrow = false)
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
            // 参考实现中 aodTitle / 岛文字为原文，仅 baseInfo 走 HTML 转义；否则歌词里的 & 会显示成 &amp;。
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