package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIconKind

/**
 * 收听统计：本月时长/听完/连续、最近 7 天柱状图（点柱换选、再点收起，选中拉当天逐集明细）、
 * 本月听最多的节目、累计收听、节目收听时长、年度回顾月卡。数值全部来自 App 的 listenOverview()/listeningSummary()。
 */
@Composable
fun ExStatsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val st = state.stats
    val motionOn = LocalExpressiveMotion.current
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            ExTopBar(
                title = "收听统计",
                backContentDescription = "返回播客",
                onBack = { send(ExIntent.Back) },
            )
        }
        if (st == null) return@LazyColumn

        // ---- 本月：时长 / 听完 / 连续 ----
        if (st.monthTotalMs > 0L) {
            item(key = "month-tiles", contentType = "tiles") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExStatTextTile(ExFormat.listened(st.monthTotalMs), "本月时长", Modifier.weight(1.5f))
                    ExStatTile(st.monthFinished.toString(), "集", "听完", Modifier.weight(1f))
                    ExStatTile(st.streakDays.toString(), "天", "连续", Modifier.weight(1f))
                }
            }
        }

        // ---- 最近 7 天：柱状图 + 选中日摘要 + 明细 ----
        item(key = "week", contentType = "week") {
            val bars = st.weekBars
            val defIdx = bars.indexOfLast { it.today }.let { if (it >= 0) it else bars.lastIndex }
            val active = if (state.statsDay in bars.indices) state.statsDay else defIdx
            val activeBar = bars.getOrNull(active)
            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText("最近 7 天", size = 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    ExText(
                        text = when {
                            activeBar == null -> "最近 7 天合计"
                            activeBar.totalMs > 0L -> "${activeBar.dayOfMonth} 日 · ${ExFormat.listened(activeBar.totalMs)}"
                            else -> "${activeBar.dayOfMonth} 日 · 没有收听"
                        },
                        size = 12.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(10.dp))
                ExWeekBars(
                    bars = bars,
                    active = active,
                    onSelect = { i -> bars.getOrNull(i)?.let { send(ExIntent.SelectStatDay(i, it.date)) } },
                )
                val selected = bars.getOrNull(state.statsDay)
                var lastSelected by remember { mutableStateOf<ExStatBar?>(null) }
                var lastDetail by remember { mutableStateOf<List<ExStatDayEpisode>>(emptyList()) }
                SideEffect {
                    if (selected != null) {
                        lastSelected = selected
                        lastDetail = state.statsDayDetail
                    }
                }
                AnimatedVisibility(
                    visible = selected != null,
                    enter = if (motionOn) {
                        fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                            expandVertically(tween(Motion.BASE, easing = Motion.Decel))
                    } else {
                        EnterTransition.None
                    },
                    exit = if (motionOn) {
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                            shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
                    } else {
                        ExitTransition.None
                    },
                ) {
                    val shown = selected ?: lastSelected ?: return@AnimatedVisibility
                    val detail = if (selected != null) state.statsDayDetail else lastDetail
                    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ExText(
                                text = "${shown.dayOfMonth} 日明细",
                                size = 12.5.sp,
                                weight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .exClick(onClick = { send(ExIntent.SelectStatDay(state.statsDay, shown.date)) }, pressScale = 0.94f)
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            ) {
                                ExText("收起", size = 12.5.sp, weight = FontWeight.SemiBold, color = p.primary)
                            }
                        }
                        if (detail.isEmpty()) {
                            ExText(
                                text = "没有明细",
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        } else {
                            detail.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    ExText(row.title, size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    ExText(ExFormat.listened(row.totalMs), size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- 本月听最多的节目 ----
        if (st.monthTotalMs > 0L) {
            item(key = "month-top", contentType = "section") {
                Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                    ExText("本月听最多的节目", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    val top = st.monthTop.take(5)
                    if (top.isEmpty()) {
                        ExText(
                            "本月暂无记录",
                            size = 13.5.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.exEmptyAppear("month-top"),
                        )
                    } else {
                        top.forEach { ExStatShowRow(it) }
                    }
                }
            }
        }

        // ---- 累计收听 ----
        item(key = "headline", contentType = "headline") {
            Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                ExText("累计收听", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                ExText(ExFormat.listened(st.totalMs), size = 34.sp, weight = FontWeight.ExtraBold, letterSpacing = (-1).sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ExStatItem(st.listenedCount.toString(), "听过单集", Modifier.weight(1f))
                    ExStatItem(st.finishedCount.toString(), "听完单集", Modifier.weight(1f))
                    ExStatItem(st.progressCount.toString(), "有进度单集", Modifier.weight(1f))
                }
            }
        }

        // ---- 节目收听时长 ----
        item(key = "top-title", contentType = "section") {
            ExText(
                text = "节目收听时长",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(top = 22.dp, bottom = 6.dp),
            )
        }
        if (st.topShows.isEmpty()) {
            item(key = "top-empty") {
                ExText(
                    "还没有收听记录",
                    size = 13.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.exEmptyAppear("top-empty"),
                )
            }
        } else {
            st.topShows.forEachIndexed { index, item ->
                item(key = "top:$index:${item.showId}", contentType = "show") { ExStatShowRow(item) }
            }
        }

        // ---- 年度回顾 ----
        item(key = "year-title", contentType = "section") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText("年度回顾", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (st.year > 0) {
                    ExText(st.year.toString(), size = 12.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
                }
            }
        }
        item(key = "year-months", contentType = "months") {
            val months = st.yearMonths
            // 默认停在当前月（无当月记录则停最近有记录的月份），不再停在一月全 0 的空卡上。
            val focusIdx = remember(months, st.year) {
                months.indexOfFirst { it.current }.takeIf { it >= 0 }
                    ?: months.indexOfLast { it.totalMs > 0L }.coerceAtLeast(0)
            }
            val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (focusIdx - 1).coerceAtLeast(0))
            LazyRow(
                state = rowState,
                modifier = Modifier.fillMaxWidth().testTag("ex-stat-year-months"),
                contentPadding = PaddingValues(end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(months, key = { "${st.year}-${it.month}" }) { card ->
                    ExStatMonthCard(card, modifier = exAnimateItem())
                }
            }
        }
    }
}

/** 最近 7 天柱：每根上方直接标分钟数，底部星期；今天与选中柱用主色，无收听是低透明度短柱。 */
@Composable
private fun ExWeekBars(
    bars: List<ExStatBar>,
    active: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val rawMax = bars.maxOfOrNull { it.totalMs } ?: 0L
    val maxMs = rawMax.coerceAtLeast(1L)
    Column(modifier.fillMaxWidth()) {
        ExText(
            if (rawMax <= 0L) "最近 7 天暂无收听" else "最高 ${ExFormat.listened(rawMax)}",
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEachIndexed { index, bar ->
                val hasValue = bar.totalMs > 0L
                val h = if (hasValue) (8f + (bar.totalMs.toFloat() / maxMs) * 44f).dp else 4.dp
                val mins = Math.round(bar.totalMs / 60_000.0).toInt()
                val isActive = index == active
                val barColor by animateColorAsState(
                    targetValue = when {
                        !hasValue -> p.onSurface.copy(alpha = 0.10f)
                        isActive || bar.today -> p.primary
                        else -> p.onSurface.copy(alpha = 0.22f)
                    },
                    animationSpec = colorSpec,
                    label = "statBarColor",
                )
                val labelTint by animateColorAsState(
                    targetValue = if (bar.today || isActive) p.primary else p.onSurfaceVariant,
                    animationSpec = colorSpec,
                    label = "statBarLabel",
                )
                val valueTint by animateColorAsState(
                    targetValue = if (isActive) p.onSurface else p.onSurfaceVariant,
                    animationSpec = colorSpec,
                    label = "statBarValue",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .exClick(onClick = { onSelect(index) }, pressScale = 0.96f, highlight = 0.04f)
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.height(56.dp), contentAlignment = Alignment.BottomCenter) {
                        if (hasValue) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                ExText(
                                    text = "${mins}分",
                                    size = 10.5.sp,
                                    weight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    color = valueTint,
                                    modifier = Modifier.padding(bottom = 2.dp),
                                )
                                Box(
                                    Modifier
                                        .width(8.dp)
                                        .height(h)
                                        .clip(RoundedCornerShape(50))
                                        .background(barColor)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    ExText(
                        text = bar.label,
                        size = 11.sp,
                        weight = FontWeight.SemiBold,
                        color = labelTint,
                    )
                }
            }
        }
    }
}

/** 统计小砖（纯文案值，用于「X 小时 Y 分钟」这类完整时长）。 */
@Composable
private fun ExStatTextTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(modifier) {
        ExText(value, size = 15.5.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp, maxLines = 1)
        ExText(label, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

/** 统计小砖：大数字 + 单位 + 标签。 */
@Composable
private fun ExStatTile(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            ExText(value, size = 24.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
            ExText(
                unit,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(start = 3.dp, bottom = 3.dp),
            )
        }
        ExText(label, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
    }
}

/** 累计收听里的小项：数字 + 标签。 */
@Composable
private fun ExStatItem(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(modifier) {
        ExText(value, size = 19.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
        ExText(label, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
    }
}

/** 节目收听行：封面（目录里没这节目时用首字圆标）+ 节目名 + 「时长 · 分类」+ 右侧分钟数。 */
@Composable
private fun ExStatShowRow(
    item: ExStatShow,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val sub = item.cat.takeIf { it.isNotBlank() } ?: ""
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val show = item.show
        if (show != null) {
            ExCover(show = show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        } else {
            Box(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(p.surfaceTop),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = ExpressiveMapping.stationMonogram(item.name),
                    color = p.onSurface,
                    size = 15.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = 0.2.sp,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(item.name, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            ExText(sub, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        ExText(
            text = ExFormat.listened(item.listenedMs),
            size = 12.sp,
            weight = FontWeight.Bold,
            color = p.primary,
        )
    }
}

/** 年度回顾月卡：月份 + 大数字（时长）+「N 集 · 日均 M 分钟」；当月用主色月份标。 */
@Composable
private fun ExStatMonthCard(
    card: ExStatMonth,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val avg = if (card.totalMs > 0L) Math.round(card.averageDailyMs / 60_000.0).toInt().coerceAtLeast(1) else 0
    Column(modifier.width(152.dp)) {
        ExText(
            text = "${card.month} 月",
            size = 12.sp,
            weight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
            color = if (card.current) p.primary else p.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        ExText(
            text = ExFormat.listened(card.totalMs),
            size = 17.sp,
            weight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
            maxLines = 1,
            color = if (card.current) p.onSurface else p.onSurfaceVariant,
        )
        ExText(
            text = "${card.episodes} 集 · 日均 $avg 分钟",
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}