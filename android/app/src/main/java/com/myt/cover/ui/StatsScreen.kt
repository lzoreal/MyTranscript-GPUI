package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Show
import com.myt.cover.playback.ListenDayBar
import com.myt.cover.playback.ListenMonthCard
import com.myt.cover.playback.ShowListening
import com.myt.cover.playback.StatsRules
import kotlin.math.roundToInt

@Composable
fun StatsScreen(vm: AppViewModel) {
    val summary = remember(vm.listenLog) { vm.listeningSummary() }
    val overview = remember(vm.listenLog) { vm.listenOverview() }
    val showMap = remember(vm.data, vm.externalFeedStates) { vm.shows.associateBy { it.id } }
    var selectedDay by remember { mutableIntStateOf(-1) }
    // L4：默认选中今天（没有今天则选最后一天），打开即可读到数值，不必先点柱子。
    val defaultDay = remember(overview.weekBars) {
        overview.weekBars.indexOfLast { it.today }.let { if (it >= 0) it else overview.weekBars.lastIndex }
    }
    val activeDay = if (selectedDay == -1) defaultDay else selectedDay

    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "收听统计", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 108.dp),
            ) {
                if (overview.monthTotalMs > 0L) {
                    item(key = "month-tiles") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = Space.M, top = 10.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val minutes = (overview.monthTotalMs / 60_000.0).roundToInt()
                            val hours = overview.monthTotalMs / 3_600_000.0
                            val (value, unit) = if (minutes >= 60) {
                                val pretty = if (hours >= 10 || hours == hours.toLong().toDouble()) "${hours.toLong()}"
                                else String.format(java.util.Locale.US, "%.1f", hours)
                                pretty to "小时"
                            } else {
                                "$minutes" to "分钟"
                            }
                            StatTile(value, unit, "本月时长", Modifier.weight(1f))
                            StatTile("${overview.monthFinished}", "集", "听完", Modifier.weight(1f))
                            StatTile("${overview.streakDays}", "天", "连续", Modifier.weight(1f))
                        }
                    }
                    item(key = "week-bars") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = Space.M, end = Space.M, top = Space.M),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "最近 7 天",
                                    color = Tokens.T1,
                                    fontSize = TypeScale.Subtitle,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (-0.2).sp,
                                    modifier = Modifier.weight(1f),
                                )
                                val sel = overview.weekBars.getOrNull(activeDay)
                                Text(
                                    text = when {
                                        sel == null -> "最近 7 天合计"
                                        sel.totalMs > 0L -> "${sel.dayOfMonth} 日 · ${StatsRules.formatListened(sel.totalMs)}"
                                        else -> "${sel.dayOfMonth} 日 · 没有收听"
                                    },
                                    color = Tokens.T2,
                                    fontSize = TypeScale.Meta,
                                )
                            }
                            WeekBarRow(
                                bars = overview.weekBars,
                                selected = activeDay,
                                onSelect = { selectedDay = if (selectedDay == it) -1 else it },
                                modifier = Modifier.padding(top = Space.S),
                            )
                            val sel = overview.weekBars.getOrNull(selectedDay)
                            if (sel != null) {
                                DayDetailPanel(
                                    vm = vm,
                                    date = sel.date,
                                    dayOfMonth = sel.dayOfMonth,
                                    onCollapse = { selectedDay = -1 },
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                            }
                        }
                    }
                    item(key = "month-top-title") {
                        Text(
                            text = "本月听最多的节目",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(start = Space.M, end = Space.M, top = 24.dp, bottom = 6.dp),
                        )
                    }
                    if (overview.topShows.isEmpty()) {
                        item(key = "month-top-empty") { EmptyHint("本月暂无记录。", icon = MpIconKind.Chart) }
                    } else {
                        val monthTop = overview.topShows.take(5)
                        itemsIndexed(monthTop, key = { _, it -> "month-top:${it.showId}" }) { index, item ->
                            val show = showMap[item.showId]
                            if (show != null) {
                                TopShowRow(show, item, showDivider = index < monthTop.lastIndex) { vm.openShow(show.id) }
                            }
                        }
                    }
                    }
                item(key = "headline") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Space.M, end = Space.M, top = 24.dp, bottom = 8.dp),
                    ) {
                        Text(
                            text = "累计收听",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                        )
                        Text(
                            text = StatsRules.formatListened(summary.totalMs),
                            color = Tokens.T1,
                            fontSize = TypeScale.Stat,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-1.2).sp,
                            lineHeight = 42.sp,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            StatItem(summary.listenedCount.toString(), "听过单集", Modifier.weight(1f))
                            StatItem(summary.finishedCount.toString(), "听完单集", Modifier.weight(1f))
                            StatItem(vm.progress.size.toString(), "有进度单集", Modifier.weight(1f))
                        }
                    }
                }
                item(key = "top-title") {
                    Text(
                        text = "节目收听时长",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(start = Space.M, end = Space.M, top = 24.dp, bottom = 6.dp),
                    )
                }
                val top = summary.topShows
                if (top.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint(
                            text = "还没有收听记录。",
                            icon = MpIconKind.Chart,
                            actionText = "去收听",
                            onAction = { vm.showCoverWall() },
                        )
                    }
                } else {
                    itemsIndexed(top, key = { _, it -> "stat:${it.showId}" }) { index, item ->
                        val show = showMap[item.showId]
                        if (show != null) {
                            TopShowRow(show, item, showDivider = index < top.lastIndex) { vm.openShow(show.id) }
                        }
                    }
                }
                item(key = "year-title") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = Space.M, end = Space.M, top = 24.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "年度回顾",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (overview.year > 0) "${overview.year} ›" else "今年 ›",
                            color = Tokens.T3,
                            fontSize = TypeScale.Meta,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                item(key = "year-months") {
                    Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = Space.M, end = Space.M)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                overview.yearMonths.forEach { card -> YearMonthCard(card) }
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun DayDetailPanel(
    vm: AppViewModel,
    date: String,
    dayOfMonth: Int,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val details = vm.listenDayDetail(date)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$dayOfMonth 日明细",
                color = Tokens.T1,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "收起",
                color = Tokens.Accent,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.cleanClick(onClick = onCollapse).padding(start = 8.dp),
            )
        }
        if (details.isEmpty()) {
            Text(
                text = "没有明细。",
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            details.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = vm.listenDayEpisodeTitle(item.episodeId),
                        color = Tokens.T2,
                        fontSize = TypeScale.Meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = StatsRules.formatListened(item.totalMs),
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                    )
                }
            }
        }
    }
}

@Composable
private fun YearMonthCard(card: ListenMonthCard) {
    val minutes = card.totalMs / 60_000.0
    val hours = card.totalMs / 3_600_000.0
    val (value, unit) = when {
        card.totalMs <= 0L -> "0" to "分钟"
        minutes < 60 -> minutes.roundToInt().toString() to "分钟"
        hours >= 10 || hours == hours.toLong().toDouble() -> hours.toLong().toString() to "小时"
        else -> String.format(java.util.Locale.US, "%.1f", hours) to "小时"
    }
    val avgMinutes = if (card.totalMs > 0L) (card.averageDailyMs / 60_000.0).roundToInt().coerceAtLeast(1) else 0
    Column(
        modifier = Modifier
            .width(168.dp)
            .padding(end = 8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.75.dp)
                .background(if (card.current) Tokens.Accent else Tokens.Hairline)
        )
        Text(
            text = "${card.month} 月",
            color = if (card.current) Tokens.Accent else Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(top = Space.S),
        )
        Row(
            modifier = Modifier.padding(top = 5.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                value,
                color = if (card.current) Tokens.T1 else Tokens.T2,
                fontSize = TypeScale.DisplaySize,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.8).sp,
                lineHeight = 32.sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                unit,
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 3.dp, bottom = 3.dp),
            )
        }
        Text(
            text = "${card.episodes} 集 · 日均 $avgMinutes 分钟",
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 7.dp),
        )
    }
}

@Composable
private fun StatTile(value: String, unit: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                color = Tokens.T1,
                fontSize = TypeScale.Headline,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.6).sp,
                lineHeight = 26.sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                unit,
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
            )
        }
        Text(
            label,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun WeekBarRow(
    bars: List<ListenDayBar>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxMs = bars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val maxMin = (maxMs / 60_000.0).roundToInt().coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth()) {
        // L4：给图表一个可读上限刻度，柱顶直接标分钟数。
        Text(
            text = "最高 $maxMin 分钟",
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            modifier = Modifier.padding(bottom = 2.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEachIndexed { index, bar ->
                val hasValue = bar.totalMs > 0L
                val h = if (!hasValue) 4.dp else (8f + (bar.totalMs.toFloat() / maxMs) * 44f).dp
                val mins = (bar.totalMs / 60_000.0).roundToInt()
                val isActive = index == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .cleanClick { onSelect(index) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(Modifier.height(56.dp), contentAlignment = Alignment.BottomCenter) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (hasValue) "$mins" else "0",
                                color = if (isActive) Tokens.T1 else Tokens.T3,
                                fontSize = TypeScale.Meta,
                                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                            Box(
                                Modifier
                                    .width(8.dp)
                                    .height(h)
                                    .clip(RoundedCornerShape(Radius.Pill))
                                    .background(
                                        when {
                                            !hasValue -> Color.White.copy(alpha = 0.10f)
                                            isActive || bar.today -> Tokens.Accent
                                            else -> Color.White.copy(alpha = 0.22f)
                                        }
                                    )
                            )
                        }
                    }
                    Text(
                        text = bar.label,
                        color = if (bar.today || isActive) Tokens.Accent else Tokens.T4,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopShowRow(show: Show, item: ShowListening, showDivider: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(pressScale = 0.99f, onClick = onClick)
                .padding(horizontal = Space.M, vertical = Space.S),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = show.name,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.15).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${StatsRules.formatListened(item.listenedMs)} · ${show.cat}",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(
                text = "${(item.listenedMs / 60_000L).coerceAtLeast(1)} 分",
                color = Tokens.Accent,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Bold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        if (showDivider) {
            Box(
                Modifier
                    .padding(start = 80.dp, end = Space.M)
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
    }
}

@Composable
private fun StatItem(value: String, label: String, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.Start, modifier = modifier) {
        Text(
            value,
            color = Tokens.T1,
            fontSize = TypeScale.Title,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(
            label,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}