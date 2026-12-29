package com.myt.cover.theme.expressive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import java.time.LocalDate

/* ---------------------------------------------------------------- 继续收听变体 */

/** 继续收听 · 叠页主卡：三张纸叠页的视觉主卡；最前一张是最近续播，点击直接续播。 */
@Composable
internal fun ExHomeResumeStackCard(
    items: List<ExEpisode>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = items.firstOrNull() ?: return
    val progress = state.progressOf(ep)
    val elapsed = state.progressMsOf(ep)
    val remain = (ep.durationMs - elapsed).coerceAtLeast(0L)
    val active = ep.id == state.nowPlayingId
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter)
            .padding(top = 8.dp, bottom = 4.dp)
            .testTag("ex-home-resume-stack"),
    ) {
        // 后面两张只露出上沿，表示同组还有续播单集；点击最前一张即可续播。
        if (items.size > 1) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(18.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(p.surfaceTop.copy(alpha = 0.55f))
            )
        }
        if (items.size > 2) {
            Box(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(18.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(p.surfaceTop.copy(alpha = 0.78f))
            )
        }
        Row(
            modifier = Modifier
                .padding(top = if (items.size > 1) 10.dp else 0.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(if (active) p.surfaceTop else p.surfaceHigh)
                .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.985f, highlight = 0.04f)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExCover(show = ep.show, shape = RoundedCornerShape(10.dp), modifier = Modifier.size(78.dp), monoSize = 18.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                ExText(ep.episode.title, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 20.sp)
                ExText(ep.show.name, size = 12.sp, color = p.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceLow)) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
                Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExText(
                        text = if (progress > 0f) ExFormat.remaining(remain) else ExFormat.clock(ep.durationMs),
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                    if (items.size > 1) {
                        Spacer(Modifier.weight(1f))
                        ExText("还有 ${items.size - 1} 集", size = 11.sp, color = p.onSurfaceFaint)
                    }
                }
            }
        }
    }
}

/** 继续收听 · 紧凑列表：最多三行，每行封面 + 标题 + 细进度 + 剩余时长。 */
@Composable
internal fun ExHomeResumeCompactList(
    items: List<ExEpisode>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .padding(horizontal = ExPageGutter)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .testTag("ex-home-resume-compact")
            .padding(vertical = 4.dp),
    ) {
        items.take(3).forEach { ep ->
            val progress = state.progressOf(ep)
            val elapsed = state.progressMsOf(ep)
            val remain = (ep.durationMs - elapsed).coerceAtLeast(0L)
            val active = ep.id == state.nowPlayingId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.99f, highlight = 0.04f)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExCover(show = ep.show, shape = RoundedCornerShape(5.dp), modifier = Modifier.size(36.dp), monoSize = 11.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    ExText(
                        ep.episode.title,
                        size = 13.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        color = if (active) p.primary else p.onSurface,
                    )
                    ExText(ep.show.name, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1)
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    ExText(
                        text = if (progress > 0f) ExFormat.remaining(remain) else ExFormat.clock(ep.durationMs),
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(52.dp).height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                        Box(
                            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                                .clip(RoundedCornerShape(50)).background(p.primary)
                        )
                    }
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- 接下来播放变体 */

/** 接下来播放 · 横滑卡片：封面 + 两行标题 + 时长。 */
@Composable
internal fun ExHomeQueueCards(
    items: List<ExEpisode>,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    LazyRow(
        modifier = modifier.fillMaxWidth().testTag("ex-home-queue-cards"),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = ExPageGutter),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }, contentType = { "queue-card" }) { ep ->
            Column(
                modifier = Modifier
                    .width(148.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surfaceHigh)
                    .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.97f, highlight = 0.04f)
                    .padding(10.dp),
            ) {
                ExCover(show = ep.show, shape = RoundedCornerShape(8.dp), modifier = Modifier.size(128.dp), monoSize = 22.sp)
                ExText(
                    ep.episode.title,
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 2,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExText(ep.show.name, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1, modifier = Modifier.weight(1f))
                    ExText(ExFormat.clock(ep.durationMs), size = 11.sp, color = p.onSurfaceVariant)
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- 收听小结变体 */

/** 收听小结 · 单项半环：本周收听占本月的比例。 */
@Composable
internal fun ExHomeStatsRingCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val weekMs = stats.weekBars.sumOf { it.totalMs }
    val (value, unit) = ExFormat.listenedValue(weekMs)
    val fraction = if (stats.monthTotalMs > 0L) (weekMs.toFloat() / stats.monthTotalMs).coerceIn(0f, 1f) else 0f
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-stats-ring")
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 9.dp.toPx()
                val inset = stroke / 2f
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = p.surfaceTop,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (fraction > 0f) {
                    drawArc(
                        color = p.primary,
                        startAngle = 135f,
                        sweepAngle = 270f * fraction,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.Bottom) {
                    ExText(value, size = 26.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, tabularNums = true, maxLines = 1)
                    ExText(unit, size = 11.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
                }
                ExText("本周收听", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(8.dp))
        ExText(
            "本月 ${ExFormat.listened(stats.monthTotalMs)} · 连续 ${stats.streakDays} 天",
            size = 12.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            tabularNums = true,
        )
    }
}

/** 收听小结 · 七日柱状：最近 7 天每天一根柱，今天高亮。 */
@Composable
internal fun ExHomeStatsBarsCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val bars = stats.weekBars
    val maxMs = bars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val weekMs = bars.sumOf { it.totalMs }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-stats-bars")
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExText(ExFormat.listened(weekMs), size = 18.sp, weight = FontWeight.Bold, tabularNums = true)
            Spacer(Modifier.width(8.dp))
            ExText("本周收听", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
            ExText("连续 ${stats.streakDays} 天", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, tabularNums = true)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(74.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEach { bar ->
                val fraction = (bar.totalMs.toFloat() / maxMs).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Box(
                        Modifier
                            .width(12.dp)
                            .height((44 * fraction).coerceAtLeast(if (bar.totalMs > 0L) 4f else 2f).dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (bar.today) p.primary else p.primary.copy(alpha = if (bar.totalMs > 0L) 0.42f else 0.16f))
                    )
                    ExText(
                        bar.label,
                        size = 10.5.sp,
                        weight = if (bar.today) FontWeight.Bold else FontWeight.Medium,
                        color = if (bar.today) p.primary else p.onSurfaceFaint,
                        tabularNums = true,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- 更新日历变体 */

/** 更新日历 · 近 7 天周历：日期横条 + 每天更新圆点；下方列出最近一条预测，整卡进日历。 */
@Composable
internal fun ExHomeCalendarWeekCard(
    predictions: List<ExShowPrediction>,
    todayMs: Long,
    onOpenShow: (String) -> Unit,
    onOpenCalendar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val today = remember(todayMs) { if (todayMs > 0L) ReleaseCalendarRules.localDate(todayMs) else LocalDate.now() }
    val days = remember(today) { (0L..6L).map { today.plusDays(it) } }
    val byDay = remember(predictions, today) {
        predictions.filter { it.overdueDays == 0 }.groupBy { ReleaseCalendarRules.localDate(it.dueDayMs) }
    }
    val weekday = charArrayOf('一', '二', '三', '四', '五', '六', '日')
    val next = predictions.firstOrNull { it.overdueDays == 0 } ?: predictions.firstOrNull()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onOpenCalendar, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-calendar-week")
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            days.forEach { day ->
                val isToday = day == today
                val hits = byDay[day].orEmpty()
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ExText(
                        weekday[day.dayOfWeek.value - 1].toString(),
                        size = 10.5.sp,
                        weight = FontWeight.Medium,
                        color = if (isToday) p.primary else p.onSurfaceFaint,
                    )
                    Box(
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(if (isToday) p.primary else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(
                            day.dayOfMonth.toString(),
                            size = 13.sp,
                            weight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isToday) p.onPrimary else p.onSurface,
                            tabularNums = true,
                        )
                    }
                    Box(
                        Modifier.padding(top = 4.dp).size(5.dp).clip(CircleShape)
                            .background(if (hits.isNotEmpty()) p.primary else Color.Transparent)
                    )
                }
            }
        }
        if (next != null) {
            Row(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .exClick(onClick = { onOpenShow(next.show.id) }, pressScale = 0.99f, highlight = 0.04f)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExCover(show = next.show, shape = RoundedCornerShape(5.dp), modifier = Modifier.size(28.dp), monoSize = 9.sp)
                Spacer(Modifier.width(8.dp))
                ExText(next.show.name, size = 12.5.sp, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                ExText(next.scheduleLabel, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

/* ---------------------------------------------------------------- 数据与回顾组件 */

/** 收听日历：最近 18 周热力格 + 连续天数。 */
@Composable
internal fun ExHomeHeatmapCard(
    heat: List<ExStatHeat>,
    streakDays: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    if (heat.isEmpty()) return
    val maxMs = heat.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-heatmap")
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExText("连续 $streakDays 天", size = 15.sp, weight = FontWeight.SemiBold, tabularNums = true, modifier = Modifier.weight(1f))
            ExText("最近 18 周", size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(62.dp)) {
            val cols = 18
            val rows = 7
            val gap = 2.dp.toPx()
            val cellW = (size.width - gap * (cols - 1)) / cols
            val cellH = (size.height - gap * (rows - 1)) / rows
            val radius = CornerRadius(cellW * 0.24f, cellH * 0.24f)
            heat.forEachIndexed { idx, day ->
                val col = idx / rows
                val row = idx % rows
                if (col >= cols) return@forEachIndexed
                val level = (day.totalMs.toFloat() / maxMs).coerceIn(0f, 1f)
                val color = if (day.totalMs <= 0L) p.surfaceTop
                else p.primary.copy(alpha = 0.26f + 0.74f * level)
                drawRoundRect(
                    color = color,
                    topLeft = Offset(col * (cellW + gap), row * (cellH + gap)),
                    size = Size(cellW, cellH),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/** 收听里程碑：累计收听大数字 + 听完 / 听过 / 连续三项。 */
@Composable
internal fun ExHomeMilestoneCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val (value, unit) = ExFormat.listenedValue(stats.totalMs)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-milestone")
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            ExText(value, size = 30.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp, tabularNums = true, maxLines = 1)
            ExText(unit, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, bottom = 5.dp))
        }
        ExText("累计收听", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ExHomeMiniMetric(stats.finishedCount.toString(), "集听完", Modifier.weight(1f))
            ExHomeMiniMetric(stats.listenedCount.toString(), "集听过", Modifier.weight(1f))
            ExHomeMiniMetric(stats.streakDays.toString(), "天连续", Modifier.weight(1f))
        }
    }
}

@Composable
private fun ExHomeMiniMetric(value: String, label: String, modifier: Modifier = Modifier) {
    val p = exPalette()
    Column(modifier) {
        ExText(value, size = 17.sp, weight = FontWeight.Bold, tabularNums = true, maxLines = 1)
        ExText(label, size = 11.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
    }
}

/** 常听类型：按 topShows 的分类汇总（至多 3 类），条形表达相对时长。 */
@Composable
internal fun ExHomeCategoriesCard(
    topShows: List<ExStatShow>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    if (topShows.isEmpty()) return
    val rows = remember(topShows) {
        topShows.groupBy { it.cat.ifBlank { "未分类" } }
            .map { (cat, list) -> cat to list.sumOf { it.listenedMs } }
            .filter { it.second > 0L }
            .sortedByDescending { it.second }
            .take(3)
    }
    if (rows.isEmpty()) return
    val maxMs = rows.maxOf { it.second }.coerceAtLeast(1L)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-categories")
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        rows.forEach { (cat, ms) ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText(cat, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                    ExText(ExFormat.listened(ms), size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, tabularNums = true)
                }
                Box(
                    Modifier.padding(top = 5.dp).fillMaxWidth().height(4.dp)
                        .clip(RoundedCornerShape(50)).background(p.surfaceTop)
                ) {
                    Box(
                        Modifier.fillMaxWidth((ms.toFloat() / maxMs).coerceIn(0.04f, 1f)).height(4.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
            }
        }
    }
}

/** 收听成就：三枚真实阈值徽章（连续 7 天 / 听完 10 集 / 累计 10 小时）。 */
@Composable
internal fun ExHomeAchievementsCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val badges = remember(stats.streakDays, stats.finishedCount, stats.totalMs) {
        listOf(
            "连续 7 天" to (stats.streakDays >= 7),
            "听完 10 集" to (stats.finishedCount >= 10),
            "累计 10 小时" to (stats.totalMs >= 36_000_000L),
        )
    }
    val unlocked = badges.count { it.second }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-achievements")
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        ExText("已点亮 $unlocked / ${badges.size}", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, tabularNums = true)
        Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            badges.forEach { (label, on) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(if (on) p.primaryContainer else p.surfaceTop),
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(
                            kind = if (on) MpIconKind.Check else MpIconKind.Star,
                            modifier = Modifier.size(18.dp),
                            tint = if (on) p.primary else p.onSurfaceFaint,
                        )
                    }
                    ExText(
                        label,
                        size = 11.sp,
                        weight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (on) p.onSurface else p.onSurfaceFaint,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
        }
    }
}

/** 月度节奏：今年 12 个月的收听柱状，高亮当前月。 */
@Composable
internal fun ExHomeYearMonthsCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val months = stats.yearMonths
    if (months.isEmpty()) return
    val maxMs = months.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val current = months.firstOrNull { it.current } ?: months.last()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-yearmonths")
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExText("${current.month} 月", size = 15.sp, weight = FontWeight.SemiBold, tabularNums = true, modifier = Modifier.weight(1f))
            ExText(ExFormat.listened(current.totalMs), size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, tabularNums = true)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(62.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            months.forEach { month ->
                val fraction = (month.totalMs.toFloat() / maxMs).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Box(
                        Modifier
                            .width(8.dp)
                            .height((42 * fraction).coerceAtLeast(if (month.totalMs > 0L) 3f else 2f).dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (month.current) p.primary
                                else p.primary.copy(alpha = if (month.totalMs > 0L) 0.38f else 0.14f)
                            )
                    )
                    ExText(
                        month.month.toString(),
                        size = 9.sp,
                        weight = if (month.current) FontWeight.Bold else FontWeight.Normal,
                        color = if (month.current) p.primary else p.onSurfaceFaint,
                        tabularNums = true,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** 随机推荐：标题 + 换一期 + 单集卡；点击直接播放当前推荐。 */
@Composable
internal fun ExHomeRandomPickBlock(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val pool = remember(state.homePool, state.nowPlayingId) {
        state.homePool.filter { it.id != state.nowPlayingId }.ifEmpty { state.homePool }
    }
    if (pool.isEmpty()) return
    var seed by remember { mutableStateOf(0) }
    val pick = remember(pool, seed) { pool.random() }
    Column(modifier = modifier.fillMaxWidth().testTag("ex-home-random-block")) {
        ExSectionHeader(
            title = "随机推荐",
            modifier = Modifier.padding(horizontal = 6.dp),
            trailing = { ExSectionAction("换一期", onClick = { seed += 1 }) },
        )
        Row(
            modifier = Modifier
                .padding(horizontal = ExPageGutter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.surfaceHigh)
                .exClick(onClick = { send(ExIntent.PlayEpisode(pick.id, openPlayer = true)) }, pressScale = 0.985f, highlight = 0.04f)
                .testTag("ex-home-random")
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExCover(show = pick.show, shape = RoundedCornerShape(8.dp), modifier = Modifier.size(58.dp), monoSize = 14.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                ExText(pick.episode.title, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 18.sp)
                ExText(
                    listOf(pick.show.name, ExFormat.clock(pick.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(36.dp).clip(CircleShape).background(p.primary), contentAlignment = Alignment.Center) {
                MpIcon(MpIconKind.Play, Modifier.size(16.dp), p.onPrimary)
            }
        }
    }
}