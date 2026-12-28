package com.myt.cover.theme.expressive

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 浮层通用标题行：左标题 + 右关闭。 */
@Composable
private fun PlayerSheetHeader(title: String, closeDescription: String, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 4.dp).height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(title, size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = closeDescription,
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}

/** 当前播放位置所在章节下标（无章节返回 -1）。 */
internal fun activeChapterIndex(chapters: List<com.myt.cover.model.Chapter>, positionMs: Long): Int {
    if (chapters.isEmpty()) return -1
    val sec = (positionMs / 1000L).toInt()
    var idx = 0
    for (i in chapters.indices) {
        if (chapters[i].startSec <= sec) idx = i else break
    }
    return idx
}

/** 播放页章节列表：封面缩略图 + 标题 + 起点，当前章节高亮；支持章节外链。 */
@Composable
internal fun ChaptersSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val chapters = state.chapters
    val active = activeChapterIndex(chapters, state.positionMs)
    val epId = state.nowPlayingId.orEmpty()
    val loader = LocalExpressiveArtwork.current
    val uri = LocalUriHandler.current
    PlayerSheetHeader("章节", "关闭章节", send)
    if (chapters.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(start = ExPageGutter, end = ExPageGutter, bottom = 24.dp)) {
            ExText("本集没有章节", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
        }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        chapters.forEachIndexed { idx, ch ->
            val isActive = idx == active
            val rowBg = if (isActive) p.surfaceTop else Color.Transparent
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(rowBg)
                    .exClick(onClick = { send(ExIntent.PlayChapter(epId, ch.startSec)) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ch.img.isNotBlank()) {
                    val art by produceState<ImageBitmap?>(initialValue = null, key1 = ch.img) {
                        value = runCatching { loader.load(ch.img) }.getOrNull()
                    }
                    if (art != null) {
                        Image(
                            bitmap = art!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    } else {
                        ChapterClockBadge(ExFormat.chapterClock(ch.startSec))
                    }
                } else {
                    ChapterClockBadge(ExFormat.chapterClock(ch.startSec))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = ch.title,
                        size = 14.5.sp,
                        weight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isActive) p.primary else p.onSurface,
                        maxLines = 2,
                        lineHeight = 18.sp,
                    )
                    if (!isActive) {
                        ExText(
                            text = ExFormat.chapterClock(ch.startSec),
                            size = 11.5.sp,
                            weight = FontWeight.Normal,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                        )
                    }
                }
                if (ch.url.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .exClick(onClick = { runCatching { uri.openUri(ch.url) } }, pressScale = 0.92f, highlight = 0.06f)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(MpIconKind.Share, Modifier.size(16.dp), p.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ChapterClockBadge(text: String) {
    val p = exPalette()
    Box(
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(p.surfaceTop),
        contentAlignment = Alignment.Center,
    ) {
        ExText(text, size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, maxLines = 1)
    }
}

/** 倍速面板：0.1 步进网格 + 当前值 ±，支持「仅本节目」专属倍速。 */
@Composable
internal fun SpeedSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val speeds = com.myt.cover.AppViewModel.SPEED_OPTIONS
    val current = state.speed.coerceIn(0.5f, 3f)
    PlayerSheetHeader("播放速度", "关闭倍速", send)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            ExIconButton(
                icon = MpIconKind.Speed,
                contentDescription = "减速 0.1",
                onClick = { send(ExIntent.SpeedStep(-1)) },
                size = 42.dp,
                iconSize = 18.dp,
                container = p.surfaceTop,
                tint = p.onSurface,
            )
            ExText(
                text = ExFormat.speedLabel(current),
                size = 30.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
            ExIconButton(
                icon = MpIconKind.Speed,
                contentDescription = "加速 0.1",
                onClick = { send(ExIntent.SpeedStep(1)) },
                size = 42.dp,
                iconSize = 18.dp,
                container = p.surfaceTop,
                tint = p.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))
        val cols = 5
        val rows = speeds.chunked(cols)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { v ->
                        val selected = kotlin.math.abs(v - current) < 0.001f
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ExChip(
                                text = trimSpeed(v),
                                onClick = { send(ExIntent.SetSpeed(v)) },
                                selected = selected,
                                height = 34.dp,
                                horizontalPadding = 4.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        // 节目专属倍速：仅影响当前节目，离开节目后回到全局速度。
        val on = state.speedPerShow
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surfaceTop)
                .exClick(
                    onClick = {
                        if (on) send(ExIntent.SetShowSpeedOverride(null))
                        else send(ExIntent.SetShowSpeedOverride(current))
                    },
                    pressScale = 0.985f, highlight = 0.04f,
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ExText("仅本节目", size = 14.sp, weight = FontWeight.SemiBold)
                ExText(
                    text = if (on) "已启用 · ${ExFormat.speedLabel(state.showSpeedOverride ?: current)}" else "跟随全局倍速",
                    size = 12.sp,
                    weight = FontWeight.Normal,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            MpIcon(
                if (on) MpIconKind.Check else MpIconKind.ChevronRight,
                Modifier.size(18.dp),
                if (on) p.primary else p.onSurfaceFaint,
            )
        }
    }
}

/** 倍速标签：整数倍保留一位小数（1.0），其余两位（1.25）会显得冗余，统一去尾零。 */
private fun trimSpeed(v: Float): String {
    val rounded = Math.round(v * 10f) / 10f
    return if (kotlin.math.abs(rounded - rounded.toInt()) < 0.001f) "${rounded.toInt()}×"
    else String.format(java.util.Locale.US, "%.1f×", rounded)
}

/** 睡眠定时面板：倒计时剩余、+5 分钟、预设、播完本集、淡出。 */
@Composable
internal fun SleepSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    PlayerSheetHeader("睡眠定时", "关闭睡眠定时", send)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 18.dp),
    ) {
        val remaining = state.sleepRemainingMin
        val active = state.sleepLabel != null
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ExText(
                    text = when {
                        remaining != null -> "还剩 $remaining 分钟"
                        active -> state.sleepLabel.orEmpty()
                        else -> "未开启"
                    },
                    size = 22.sp,
                    weight = FontWeight.SemiBold,
                    color = if (active) p.primary else p.onSurface,
                )
                if (state.sleepFade) {
                    Spacer(Modifier.height(2.dp))
                    ExText("最后 5 秒淡出", size = 12.5.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
                }
            }
            if (remaining != null) {
                ExChip(text = "+5 分钟", onClick = { send(ExIntent.ExtendSleep) }, selected = false)
            }
        }
        Spacer(Modifier.height(10.dp))
        val presets = ExpressiveMapping.SLEEP_OPTIONS
        val rows = presets.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (key, label) ->
                        Box(Modifier.weight(1f)) {
                            ExChip(
                                text = label,
                                onClick = { send(ExIntent.SetSleepKey(key)) },
                                selected = state.sleepLabel == label,
                                height = 38.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surfaceTop)
                .exClick(onClick = { send(ExIntent.SetSleepFade(!state.sleepFade)) }, pressScale = 0.985f, highlight = 0.04f)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ExText("淡出", size = 14.sp, weight = FontWeight.SemiBold)
                ExText("结束时音量渐弱而不是骤停", size = 12.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant)
            }
            Box(
                Modifier
                    .size(width = 40.dp, height = 24.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (state.sleepFade) p.primary else p.onSurface.copy(alpha = 0.18f)),
                contentAlignment = if (state.sleepFade) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (state.sleepFade) p.onPrimary else p.surface)
                )
            }
        }
        if (active) {
            Spacer(Modifier.height(12.dp))
            ExChip(text = "关闭睡眠定时", onClick = { send(ExIntent.SetSleepKey("off")) }, height = 36.dp)
        }
    }
}

/** 单句 / 摘录引用卡：大号引文预览 + 复制引用、复制链接、系统分享。 */
@Composable
internal fun ShareLineSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ls = state.lineShare
    val clipboard = LocalClipboardManager.current
    PlayerSheetHeader("引用分享", "关闭引用分享", send)
    if (ls == null) {
        Spacer(Modifier.height(8.dp))
        return
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(p.surfaceTop)
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            ExText("“", size = 34.sp, weight = FontWeight.Bold, color = p.primary, lineHeight = 30.sp)
            ExText(
                text = ls.en.trim(),
                size = 17.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurface,
                lineHeight = 24.sp,
                maxLines = 8,
            )
            if (ls.zh.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                ExText(
                    text = ls.zh.trim(),
                    size = 14.sp,
                    weight = FontWeight.Normal,
                    color = p.onSurfaceVariant,
                    lineHeight = 20.sp,
                    maxLines = 5,
                )
            }
            Spacer(Modifier.height(12.dp))
            val source = listOf(ls.showName, ls.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ")
            ExText(
                text = listOf(source, ls.clock).filter { it.isNotBlank() }.joinToString(" · "),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(14.dp))
        val quote = buildString {
            append("“").append(ls.en.trim()).append("”")
            if (ls.zh.isNotBlank()) append("\n").append(ls.zh.trim())
            val source = listOf(ls.showName, ls.episodeTitle).filter { it.isNotBlank() }.joinToString(" · ")
            if (source.isNotBlank()) append("\n— ").append(source).append(" · ").append(ls.clock)
            if (ls.link.isNotBlank()) append("\n").append(ls.link)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                ExChip(
                    text = "复制引用",
                    onClick = {
                        clipboard.setText(AnnotatedString(quote))
                        send(ExIntent.Toast("已复制引用"))
                    },
                    selected = true,
                    height = 40.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(Modifier.weight(1f)) {
                ExChip(
                    text = "复制链接",
                    onClick = {
                        if (ls.link.isBlank()) {
                            send(ExIntent.Toast("该单集没有可分享的链接"))
                        } else {
                            clipboard.setText(AnnotatedString(ls.link))
                            send(ExIntent.Toast("已复制链接"))
                        }
                    },
                    height = 40.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(Modifier.weight(1f)) {
                ExChip(
                    text = "系统分享",
                    onClick = { send(ExIntent.ShareLineSystem) },
                    height = 40.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}