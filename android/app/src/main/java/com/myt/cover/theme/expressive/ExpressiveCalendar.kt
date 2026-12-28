package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.ui.MpIconKind
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

private val EX_CAL_WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")
private val EX_CAL_GUTTER = 16.dp

/**
 * 更新日历：已订阅播客的发布记录 + 推算的下集日期（星期排期优先，拟合不上按平均间隔）。
 *
 * 结构：顶部月份切换（‹ 2026年12月 › + 「今天」）→ 月历网格（实心点 = 已更新，空心环 = 预计更新，
 * 只标未超期的预计；选中日实心主色圆、今天浅主色圆）→ 选中日明细（已更新单集 / 预计更新节目）→
 * 「即将更新」列表 + 「已超期」列表（预计日已过、不回填到今天的格子）。
 * 点已更新单集直接起播并打开播放页；点预计节目 / 预测行进节目详情。
 */
@Composable
fun ExCalendarView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val cal = state.calendar
    val zone = ReleaseCalendarRules.zone()
    val todayDate: LocalDate? = if (cal.todayMs > 0L) ReleaseCalendarRules.localDate(cal.todayMs, zone) else null
    val todayMonthIndex = todayDate?.let { it.year * 12 + (it.monthValue - 1) } ?: -1
    val monthIndex = when {
        state.calendarMonth >= 0 -> state.calendarMonth
        todayMonthIndex >= 0 -> todayMonthIndex
        else -> 2000 * 12
    }
    val yearMonth = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
    // 未显式选日时：当前月默认选中今天，翻到其它月份则无选中日（只显示月历与即将更新）。
    val selectedDayMs = when {
        state.calendarDayMs >= 0L -> state.calendarDayMs
        todayDate != null && monthIndex == todayMonthIndex -> cal.todayMs
        else -> 0L
    }
    val onToday = todayDate != null && monthIndex == todayMonthIndex && selectedDayMs == cal.todayMs
    // 超期的预测不落在任何日历格上（也不计入选中日明细），只在下方「已超期」列表里出现
    val upcoming = cal.predictions.filter { it.overdueDays == 0 }
    val overduePredictions = cal.predictions.filter { it.overdueDays > 0 }
    val predictionsByDay = upcoming.groupBy { it.dueDayMs }

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("ex-calendar"),
        contentPadding = PaddingValues(
            start = EX_CAL_GUTTER,
            end = EX_CAL_GUTTER,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "top", contentType = "header") {
            Column {
                ExTopBar(
                    title = "更新日历",
                    backContentDescription = "返回",
                    onBack = { send(ExIntent.Back) },
                    trailing = {
                        ExText(
                            text = "今天",
                            size = 13.5.sp,
                            weight = FontWeight.SemiBold,
                            color = if (onToday) p.onSurfaceFaint else p.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .exClick(onClick = { send(ExIntent.CalendarToday) }, pressScale = 0.94f, highlight = 0.05f)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .semantics { contentDescription = "回到今天" },
                        )
                    },
                )
                if (cal.subscribed == 0) {
                    ExText(
                        text = "还没有订阅节目",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 24.dp),
                    )
                    ExChip(
                        text = "去我的播客",
                        onClick = { send(ExIntent.OpenLibrary) },
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExIconButton(
                            icon = MpIconKind.Back,
                            contentDescription = "上个月",
                            onClick = { send(ExIntent.SetCalendarMonth(monthIndex - 1)) },
                            size = 36.dp,
                            iconSize = 17.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                        ExText(
                            text = "${yearMonth.year}年${yearMonth.monthValue}月",
                            size = 18.sp,
                            weight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            tabularNums = true,
                            modifier = Modifier.weight(1f).testTag("ex-cal-month"),
                        )
                        ExIconButton(
                            icon = MpIconKind.ChevronRight,
                            contentDescription = "下个月",
                            onClick = { send(ExIntent.SetCalendarMonth(monthIndex + 1)) },
                            size = 36.dp,
                            iconSize = 17.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExLegendMark(filled = true, tint = p.primary)
                        ExText("已更新", size = 11.sp, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                        Spacer(Modifier.width(12.dp))
                        ExLegendMark(filled = false, tint = p.onSurfaceVariant)
                        ExText("预计更新", size = 11.sp, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        EX_CAL_WEEKDAYS.forEach { w ->
                            ExText(
                                text = w,
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    val firstOfMonth = yearMonth.atDay(1)
                    val gridStart = firstOfMonth.minusDays((firstOfMonth.dayOfWeek.value - 1).toLong())
                    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                        for (row in 0 until 6) {
                            Row(Modifier.fillMaxWidth().height(52.dp)) {
                                for (col in 0 until 7) {
                                    val date = gridStart.plusDays((row * 7 + col).toLong())
                                    val dayMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
                                    val inMonth = YearMonth.from(date) == yearMonth
                                    ExCalendarDayCell(
                                        date = date,
                                        inMonth = inMonth,
                                        isToday = date == todayDate,
                                        isSelected = dayMs == selectedDayMs,
                                        releasedCount = if (inMonth) cal.releasedByDay[dayMs]?.size ?: 0 else 0,
                                        predictedCount = if (inMonth) predictionsByDay[dayMs]?.size ?: 0 else 0,
                                        onSelect = {
                                            if (!inMonth) {
                                                send(ExIntent.SetCalendarMonth(date.year * 12 + (date.monthValue - 1)))
                                            }
                                            send(ExIntent.SelectCalendarDay(dayMs))
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (cal.subscribed > 0 && todayDate != null) {
            if (selectedDayMs > 0L) {
                val selectedDate = ReleaseCalendarRules.localDate(selectedDayMs, zone)
                val dayReleased = cal.releasedByDay[selectedDayMs].orEmpty()
                val dayPredicted = predictionsByDay[selectedDayMs].orEmpty()
                item(key = "day-head", contentType = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExText(
                            text = exCalendarDateTitle(selectedDate, todayDate),
                            size = 15.sp,
                            weight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (dayReleased.isNotEmpty()) {
                            ExText(
                                text = "${dayReleased.size} 集更新",
                                size = 12.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(dayReleased, key = { "rel-${it.id}" }, contentType = { "released" }) { ep ->
                    ExCalendarEpisodeRow(
                        ep = ep,
                        onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                        modifier = exAnimateItem(),
                    )
                }
                items(dayPredicted, key = { "pred-day-${it.show.id}" }, contentType = { "prediction" }) { pred ->
                    ExCalendarUpcomingRow(
                        pred = pred,
                        today = todayDate,
                        tag = "ex-cal-pred-day-${pred.show.id}",
                        onClick = { send(ExIntent.OpenShow(pred.show.id)) },
                        modifier = exAnimateItem(),
                    )
                }
                if (dayReleased.isEmpty() && dayPredicted.isEmpty()) {
                    item(key = "day-empty", contentType = "empty") {
                        ExText(
                            text = "这一天没有节目更新",
                            size = 13.sp,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                        )
                    }
                }
            }

            if (cal.predictions.isEmpty()) {
                item(key = "up-empty", contentType = "empty") {
                    ExText(
                        text = "发布记录还不足以推算下集日期",
                        size = 13.sp,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 18.dp),
                    )
                }
            } else {
                if (upcoming.isNotEmpty()) {
                    item(key = "up-head", contentType = "header") {
                        ExSectionHeader(
                            title = "即将更新",
                            modifier = Modifier.padding(top = if (selectedDayMs > 0L) 20.dp else 14.dp),
                            trailing = {
                                ExText(
                                    text = "${upcoming.size} 个节目",
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    items(upcoming, key = { "pred-up-${it.show.id}" }, contentType = { "prediction" }) { pred ->
                        ExCalendarUpcomingRow(
                            pred = pred,
                            today = todayDate,
                            tag = "ex-cal-pred-up-${pred.show.id}",
                            onClick = { send(ExIntent.OpenShow(pred.show.id)) },
                            modifier = exAnimateItem(),
                        )
                    }
                }
                if (overduePredictions.isNotEmpty()) {
                    item(key = "overdue-head", contentType = "header") {
                        ExSectionHeader(
                            title = "已超期",
                            modifier = Modifier.padding(top = 20.dp),
                            trailing = {
                                ExText(
                                    text = "${overduePredictions.size} 个节目",
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    items(overduePredictions, key = { "pred-over-${it.show.id}" }, contentType = { "prediction" }) { pred ->
                        ExCalendarUpcomingRow(
                            pred = pred,
                            today = todayDate,
                            tag = "ex-cal-pred-up-${pred.show.id}",
                            onClick = { send(ExIntent.OpenShow(pred.show.id)) },
                            modifier = exAnimateItem(),
                        )
                    }
                }
            }
        }
    }
}

/** 「12月28日 周一」；今天加「今天 ·」前缀。 */
private fun exCalendarDateTitle(date: LocalDate, today: LocalDate): String {
    val week = EX_CAL_WEEKDAYS[date.dayOfWeek.value - 1]
    val base = "${date.monthValue}月${date.dayOfMonth}日 周$week"
    return if (date == today) "今天 · $base" else base
}

/** 相对日期：今天 / 明天 / 后天 / M月d日。 */
private fun exCalendarRelDay(date: LocalDate, today: LocalDate): String {
    return when (ChronoUnit.DAYS.between(today, date)) {
        0L -> "今天"
        1L -> "明天"
        2L -> "后天"
        else -> "${date.monthValue}月${date.dayOfMonth}日"
    }
}

@Composable
private fun ExLegendMark(filled: Boolean, tint: Color, modifier: Modifier = Modifier) {
    if (filled) {
        Box(modifier.size(4.5.dp).clip(CircleShape).background(tint))
    } else {
        Box(modifier.size(4.5.dp).clip(CircleShape).border(1.dp, tint, CircleShape))
    }
}

/** 月历单格：日期圆 + 下方标记点（最多 3 个已更新实心点 + 2 个预计空心环）。 */
@Composable
private fun ExCalendarDayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    releasedCount: Int,
    predictedCount: Int,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val numeralColor = when {
        isSelected -> p.onPrimary
        isToday -> p.primary
        inMonth -> p.onSurface
        else -> p.onSurfaceFaint.copy(alpha = 0.55f)
    }
    val circleColor = when {
        isSelected -> p.primary
        isToday -> p.primary.copy(alpha = 0.14f)
        else -> Color.Transparent
    }
    val desc = buildString {
        append("${date.monthValue}月${date.dayOfMonth}日")
        if (isToday) append("，今天")
        if (releasedCount > 0) append("，更新 $releasedCount 集")
        if (predictedCount > 0) append("，预计更新 $predictedCount 个")
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onSelect, pressScale = 0.92f, highlight = 0.05f)
            .testTag("ex-cal-day-${date.year}-${date.monthValue}-${date.dayOfMonth}")
            .semantics { contentDescription = desc },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(circleColor),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = date.dayOfMonth.toString(),
                size = 14.sp,
                weight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                color = numeralColor,
                tabularNums = true,
                textAlign = TextAlign.Center,
            )
        }
        Row(
            modifier = Modifier.height(8.dp).padding(top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(releasedCount.coerceAtMost(3)) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(p.primary))
            }
            repeat(predictedCount.coerceAtMost(2)) {
                Box(Modifier.size(4.dp).clip(CircleShape).border(1.dp, p.onSurfaceVariant, CircleShape))
            }
        }
    }
}

/** 选中日里的一集已更新单集：封面 + 标题 + 「节目名 · 时长」；点击起播并打开播放页。 */
@Composable
private fun ExCalendarEpisodeRow(
    ep: ExEpisode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-cal-ep-${ep.id}")
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExCover(show = ep.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = ep.episode.title,
                size = 14.sp,
                weight = FontWeight.Medium,
                maxLines = 2,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(2.dp))
            ExText(
                text = ep.show.name + (if (ep.episode.durationSec > 0) " · ${ExFormat.durationLabel(ep.episode.durationSec)}" else ""),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * 预测行：封面 + 节目名 +「上次 M月d日 · 排期说明」；右侧是预计日期（今天 / 明天 / 后天 / M月d日）；
 * 已超期时显示「超期 N 天」+「预计 M月d日」。点击进节目详情。
 */
@Composable
private fun ExCalendarUpcomingRow(
    pred: ExShowPrediction,
    today: LocalDate,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val dueDate = ReleaseCalendarRules.localDate(pred.dueDayMs)
    val lastDate = ReleaseCalendarRules.localDate(pred.lastDayMs)
    val overdue = pred.overdueDays > 0
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag(tag)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExCover(show = pred.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = pred.show.name,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            ExText(
                text = "上次 ${lastDate.monthValue}月${lastDate.dayOfMonth}日 · ${pred.scheduleLabel}",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            ExText(
                text = if (overdue) "超期 ${pred.overdueDays} 天" else exCalendarRelDay(dueDate, today),
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = if (!overdue && dueDate == today) p.primary else p.onSurface,
                tabularNums = true,
                textAlign = TextAlign.End,
            )
            if (overdue) {
                ExText(
                    text = "预计 ${dueDate.monthValue}月${dueDate.dayOfMonth}日",
                    size = 11.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    tabularNums = true,
                    textAlign = TextAlign.End,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }
}