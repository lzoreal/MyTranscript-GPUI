package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.model.Show
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private val EX_CAL_WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")
private val EX_CAL_GUTTER = 16.dp
private val EX_CAL_ROW_HEIGHT = 56.dp
private val EX_CAL_CLUSTER_W = 44.dp
private val EX_CAL_CLUSTER_H = 38.dp
private const val EX_CAL_VISIBLE_ICONS = 3

/**
 * 更新日历：已订阅播客的发布记录 + 推算的下集日期（星期排期优先，拟合不上按平均间隔）。
 *
 * 结构：顶部月份（左对齐年月 + 右侧翻月 + 「今天」）→ 月历网格：有更新的日期以节目封面徽标代替数字
 * （单个节目单图；多个节目叠放最多 3 张 + 数量角标；仅预计更新的节目淡化封面 + 空心日期胶囊；选中日
 * 主色描边）→ 点日期在所在周行下方内联展开当天明细（已更新单集 + 预计节目），再点收起 →
 *「即将更新」+「已超期」两个列表（超期不回填今天）。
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
    val motionOn = LocalExpressiveMotion.current
    val todayDate: LocalDate? = if (cal.todayMs > 0L) ReleaseCalendarRules.localDate(cal.todayMs, zone) else null
    val todayMonthIndex = todayDate?.let { it.year * 12 + (it.monthValue - 1) } ?: -1
    val monthIndex = when {
        state.calendarMonth >= 0 -> state.calendarMonth
        todayMonthIndex >= 0 -> todayMonthIndex
        else -> 2000 * 12
    }
    val yearMonth = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
    // 默认不选日（日历只展示徽标，不展开任何一天）；选中后点同一天再点收起（dayMs 回 -1）。
    val selectedDayMs = if (state.calendarDayMs > 0L) state.calendarDayMs else 0L
    val onToday = todayDate != null && monthIndex == todayMonthIndex && selectedDayMs == cal.todayMs
    // 超期的预测不落在任何日历格上（也不计入选中日明细），只在下方「已超期」列表里出现
    val upcoming = cal.predictions.filter { it.overdueDays == 0 }
    val overduePredictions = cal.predictions.filter { it.overdueDays > 0 }
    val predictionsByDay = upcoming.groupBy { it.dueDayMs }
    // 只有用户主动点日期（展开）才把展开面板滚到底栏之上；首次进入不滚动
    var revealRequested by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val bottomPad = contentPadding.calculateBottomPadding() + 28.dp
    val bottomInsetPx = with(LocalDensity.current) { bottomPad.toPx() }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("ex-calendar"),
        contentPadding = PaddingValues(
            start = EX_CAL_GUTTER,
            end = EX_CAL_GUTTER,
            top = contentPadding.calculateTopPadding(),
            bottom = bottomPad,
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
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExText(
                            text = "${yearMonth.year}年${yearMonth.monthValue}月",
                            size = 20.sp,
                            weight = FontWeight.SemiBold,
                            tabularNums = true,
                            modifier = Modifier.weight(1f).testTag("ex-cal-month"),
                        )
                        ExIconButton(
                            icon = MpIconKind.Back,
                            contentDescription = "上个月",
                            onClick = { send(ExIntent.SetCalendarMonth(monthIndex - 1)) },
                            size = 38.dp,
                            iconSize = 17.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                        ExIconButton(
                            icon = MpIconKind.ChevronRight,
                            contentDescription = "下个月",
                            onClick = { send(ExIntent.SetCalendarMonth(monthIndex + 1)) },
                            size = 38.dp,
                            iconSize = 17.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ExLegendMark(filled = true, tint = p.primary)
                            ExText("已更新", size = 11.sp, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                            Spacer(Modifier.width(12.dp))
                            ExLegendMark(filled = false, tint = p.onSurfaceVariant)
                            ExText("预计更新", size = 11.sp, color = p.onSurfaceVariant, modifier = Modifier.padding(start = 5.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        ExText(
                            text = if (cal.shown < cal.subscribed) "显示 ${cal.shown}/${cal.subscribed}" else "显示节目",
                            size = 12.sp,
                            weight = FontWeight.SemiBold,
                            color = if (cal.shown < cal.subscribed) p.primary else p.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .exClick(onClick = { send(ExIntent.OpenCalendarFilter) }, pressScale = 0.94f, highlight = 0.05f)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("ex-cal-filter")
                                .semantics { contentDescription = "选择显示节目" },
                        )
                    }
                    if (cal.shown == 0) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 56.dp).testTag("ex-cal-hidden-empty"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            ExText(
                                text = "已隐藏全部节目",
                                size = 14.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                            )
                            ExChip(
                                text = "管理显示节目",
                                onClick = { send(ExIntent.OpenCalendarFilter) },
                                modifier = Modifier.padding(top = 12.dp).testTag("ex-cal-manage-shows"),
                            )
                        }
                    } else {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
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
                    val weekCount = (firstOfMonth.dayOfWeek.value - 1 + yearMonth.lengthOfMonth() + 6) / 7
                    // 按月份重建周行：翻月时清掉旧月份残留的展开/收起状态，不播放跨月退场
                    key(monthIndex) {
                        Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                            for (row in 0 until weekCount) {
                                key(row) {
                                    val weekStart = gridStart.plusDays((row * 7).toLong())
                                    ExCalendarWeekBlock(
                                        weekStart = weekStart,
                                        yearMonth = yearMonth,
                                        todayDate = todayDate,
                                        selectedDayMs = selectedDayMs,
                                        cal = cal,
                                        predictionsByDay = predictionsByDay,
                                        zone = zone,
                                        motionOn = motionOn,
                                        revealRequested = revealRequested,
                                        listState = listState,
                                        bottomInsetPx = bottomInsetPx,
                                        onReveal = { revealRequested = false },
                                        onPick = { date, dayMs, inMonth, selecting ->
                                            if (!inMonth) {
                                                send(ExIntent.SetCalendarMonth(date.year * 12 + (date.monthValue - 1)))
                                            }
                                            if (selecting) revealRequested = true
                                            send(ExIntent.SelectCalendarDay(dayMs))
                                        },
                                        onPlayEpisode = { id -> send(ExIntent.PlayEpisode(id, openPlayer = true)) },
                                        onOpenShow = { id -> send(ExIntent.OpenShow(id)) },
                                    )
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        if (cal.subscribed > 0 && cal.shown > 0 && todayDate != null) {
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
                            modifier = Modifier.padding(top = 10.dp),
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

/** 一周 7 格 + 该周被选中日期的内联展开面板（收起时保留最后展开日期，供退场动画绘制）。 */
@Composable
private fun ExCalendarWeekBlock(
    weekStart: LocalDate,
    yearMonth: YearMonth,
    todayDate: LocalDate?,
    selectedDayMs: Long,
    cal: ExCalendar,
    predictionsByDay: Map<Long, List<ExShowPrediction>>,
    zone: ZoneId,
    motionOn: Boolean,
    revealRequested: Boolean,
    listState: LazyListState,
    bottomInsetPx: Float,
    onReveal: () -> Unit,
    onPick: (date: LocalDate, dayMs: Long, inMonth: Boolean, selecting: Boolean) -> Unit,
    onPlayEpisode: (String) -> Unit,
    onOpenShow: (String) -> Unit,
) {
    val weekEnd = weekStart.plusDays(6)
    val selectedDate = if (selectedDayMs > 0L) ReleaseCalendarRules.localDate(selectedDayMs, zone) else null
    val selectedInRow = selectedDate != null && !selectedDate.isBefore(weekStart) && !selectedDate.isAfter(weekEnd)
    var exitDayMs by remember { mutableStateOf(0L) }
    val panelDayMs = if (selectedInRow) selectedDayMs else exitDayMs
    LaunchedEffect(selectedInRow, selectedDayMs) {
        if (selectedInRow && selectedDayMs > 0L) exitDayMs = selectedDayMs
    }
    var panelBottomPx by remember { mutableStateOf(0f) }
    LaunchedEffect(panelDayMs, selectedInRow, revealRequested) {
        if (selectedInRow && revealRequested && panelDayMs > 0L) {
            // 等展开/高度过渡稳定后，只滚刚好让面板完整露出在底栏之上的距离
            delay(if (motionOn) 360 else 40)
            val viewportBottom = listState.layoutInfo.viewportEndOffset.toFloat()
            val overflow = panelBottomPx - (viewportBottom - bottomInsetPx)
            if (overflow > 0f) listState.animateScrollBy(overflow)
            onReveal()
        }
    }

    Row(Modifier.fillMaxWidth().height(EX_CAL_ROW_HEIGHT)) {
        for (col in 0 until 7) {
            val date = weekStart.plusDays(col.toLong())
            val dayMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val inMonth = YearMonth.from(date) == yearMonth
            val dayEpisodes = if (inMonth) cal.releasedByDay[dayMs].orEmpty() else emptyList()
            val dayPredictions = if (inMonth) predictionsByDay[dayMs].orEmpty() else emptyList()
            val releasedShows = dayEpisodes
                .sortedByDescending { it.episode.pubDateMs }
                .map { it.show }
                .distinctBy { it.id }
            val predictedShows = dayPredictions
                .map { it.show }
                .distinctBy { it.id }
                .filter { s -> releasedShows.none { it.id == s.id } }
            val icons = releasedShows.map { ExCalendarDayIcon(it, dimmed = false) } +
                predictedShows.map { ExCalendarDayIcon(it, dimmed = true) }
            ExCalendarDayCell(
                date = date,
                inMonth = inMonth,
                isToday = date == todayDate,
                isSelected = dayMs == selectedDayMs && selectedDayMs > 0L,
                releasedCount = if (inMonth) dayEpisodes.size else 0,
                predictedCount = if (inMonth) dayPredictions.size else 0,
                icons = icons,
                onSelect = {
                    val selecting = dayMs != selectedDayMs
                    val target = if (inMonth && !selecting) -1L else dayMs
                    onPick(date, target, inMonth, selecting)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    AnimatedVisibility(
        visible = selectedInRow,
        enter = if (motionOn) {
            expandVertically(animationSpec = Motion.Spring.SettleSize, expandFrom = Alignment.Top) +
                fadeIn(tween(Motion.BASE, easing = Motion.Decel))
        } else {
            EnterTransition.None
        },
        exit = if (motionOn) {
            shrinkVertically(animationSpec = Motion.Spring.SettleSize, shrinkTowards = Alignment.Top) +
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
        } else {
            ExitTransition.None
        },
    ) {
        if (panelDayMs > 0L && todayDate != null) {
            val panelDate = ReleaseCalendarRules.localDate(panelDayMs, zone)
            ExCalendarDayPanel(
                date = panelDate,
                today = todayDate,
                episodes = cal.releasedByDay[panelDayMs].orEmpty(),
                predictions = predictionsByDay[panelDayMs].orEmpty(),
                motionOn = motionOn,
                onPlayEpisode = onPlayEpisode,
                onOpenShow = onOpenShow,
                modifier = Modifier.onGloballyPositioned { panelBottomPx = it.boundsInRoot().bottom },
            )
        }
    }
}

/** 展开面板：选中日的已更新单集与预计更新节目，紧贴选中日所在周行下方。 */
@Composable
private fun ExCalendarDayPanel(
    date: LocalDate,
    today: LocalDate,
    episodes: List<ExEpisode>,
    predictions: List<ExShowPrediction>,
    motionOn: Boolean,
    onPlayEpisode: (String) -> Unit,
    onOpenShow: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val countLabel = when {
        episodes.isNotEmpty() -> "${episodes.size} 集更新"
        predictions.isNotEmpty() -> "预计更新 ${predictions.size} 个"
        else -> ""
    }
    val sizeModifier = if (motionOn) Modifier.animateContentSize(animationSpec = Motion.Spring.SettleSize, alignment = Alignment.TopCenter) else Modifier
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(sizeModifier)
            .padding(top = 4.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(p.surfaceLow)
            .testTag("ex-cal-day-panel")
            .padding(horizontal = 10.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, bottom = if (episodes.isEmpty() && predictions.isEmpty()) 0.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = exCalendarDateTitle(date, today),
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (countLabel.isNotEmpty()) {
                ExText(
                    text = countLabel,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    tabularNums = true,
                )
            }
        }
        if (episodes.isEmpty() && predictions.isEmpty()) {
            ExText(
                text = "这一天没有节目更新",
                size = 13.sp,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(start = 2.dp, top = 6.dp, bottom = 4.dp),
            )
        }
        episodes.forEach { ep ->
            ExCalendarEpisodeRow(
                ep = ep,
                onClick = { onPlayEpisode(ep.id) },
                coverSize = 44.dp,
            )
        }
        predictions.forEach { pred ->
            ExCalendarUpcomingRow(
                pred = pred,
                today = today,
                tag = "ex-cal-pred-day-${pred.show.id}",
                onClick = { onOpenShow(pred.show.id) },
                coverSize = 44.dp,
            )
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

/** 图例标记：仿日期胶囊的小竖块（实心 = 已更新，空心 = 预计更新）。 */
@Composable
private fun ExLegendMark(filled: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(3.dp)
    if (filled) {
        Box(modifier.width(7.dp).height(10.dp).clip(shape).background(tint))
    } else {
        Box(modifier.width(7.dp).height(10.dp).clip(shape).border(1.dp, tint, shape))
    }
}

/** 日期格里的一枚节目徽标；[dimmed] 表示仅预计更新（没有已发布单集）。 */
private data class ExCalendarDayIcon(val show: Show, val dimmed: Boolean)

/** 月历单格：有更新时显示封面徽标组，否则显示普通日期数字。 */
@Composable
private fun ExCalendarDayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    releasedCount: Int,
    predictedCount: Int,
    icons: List<ExCalendarDayIcon>,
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
    val dateLabel = "${date.year}-${date.monthValue}-${date.dayOfMonth}"
    val desc = buildString {
        append("${date.monthValue}月${date.dayOfMonth}日")
        if (isToday) append("，今天")
        if (releasedCount > 0) append("，更新 $releasedCount 集")
        if (predictedCount > 0) append("，预计更新 $predictedCount 个")
        val names = icons.map { it.show.name }.distinct()
        if (names.isNotEmpty()) append("（${names.joinToString("、")}）")
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onSelect, pressScale = 0.92f, highlight = 0.05f)
            .testTag("ex-cal-day-$dateLabel")
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        if (icons.isEmpty()) {
            Box(
                modifier = Modifier.size(32.dp).clip(CircleShape).background(circleColor),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = date.dayOfMonth.toString(),
                    size = 15.sp,
                    weight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                    color = numeralColor,
                    tabularNums = true,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            ExCalendarIconCluster(
                dateLabel = dateLabel,
                icons = icons,
                predictedOnly = releasedCount == 0 && predictedCount > 0,
                isToday = isToday,
                isSelected = isSelected,
                dateNum = date.dayOfMonth,
            )
        }
    }
}

/**
 * 封面徽标组：1 个节目单图居中；2 个节目前后斜叠；3 个及以上最多露 3 张 + 总数角标。
 * 右下角日期胶囊沿用参考日历的「图标 + 日号」结构；仅预计更新的日期用淡化封面 + 空心胶囊区分。
 */
@Composable
private fun ExCalendarIconCluster(
    dateLabel: String,
    icons: List<ExCalendarDayIcon>,
    predictedOnly: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    dateNum: Int,
) {
    val p = exPalette()
    val ringShape = RoundedCornerShape(13.dp)
    val visible = icons.take(EX_CAL_VISIBLE_ICONS)
    Box(Modifier.width(EX_CAL_CLUSTER_W).height(EX_CAL_CLUSTER_H)) {
        // 只有选中日描边；今天不描边（靠主色日期胶囊区分），避免选中别的日期时出现两圈描边
        if (isSelected) {
            Box(
                Modifier
                    .matchParentSize()
                    .clip(ringShape)
                    .background(p.primary.copy(alpha = 0.10f))
                    .border(2.dp, p.primary, ringShape),
            )
        }
        when (visible.size) {
            1 -> {
                val only = visible[0]
                ExCalendarCoverBadge(
                    show = only.show,
                    size = 32.dp,
                    dimmed = only.dimmed,
                    modifier = Modifier.align(Alignment.Center).testTag("ex-cal-icon-$dateLabel-${only.show.id}"),
                )
            }
            2 -> {
                val front = visible[0]
                val back = visible[1]
                ExCalendarCoverBadge(
                    show = back.show,
                    size = 24.dp,
                    dimmed = back.dimmed,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 3.dp, y = 1.dp)
                        .testTag("ex-cal-icon-$dateLabel-${back.show.id}"),
                )
                ExCalendarCoverBadge(
                    show = front.show,
                    size = 27.dp,
                    dimmed = front.dimmed,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 15.dp, y = 6.dp)
                        .testTag("ex-cal-icon-$dateLabel-${front.show.id}"),
                )
            }
            else -> {
                val front = visible[0]
                val middle = visible[1]
                val back = visible[2]
                ExCalendarCoverBadge(
                    show = back.show,
                    size = 22.dp,
                    dimmed = back.dimmed,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 1.dp, y = 0.dp)
                        .testTag("ex-cal-icon-$dateLabel-${back.show.id}"),
                )
                ExCalendarCoverBadge(
                    show = middle.show,
                    size = 24.dp,
                    dimmed = middle.dimmed,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 8.dp, y = 4.dp)
                        .testTag("ex-cal-icon-$dateLabel-${middle.show.id}"),
                )
                ExCalendarCoverBadge(
                    show = front.show,
                    size = 26.dp,
                    dimmed = front.dimmed,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = 16.dp, y = 8.dp)
                        .testTag("ex-cal-icon-$dateLabel-${front.show.id}"),
                )
            }
        }
        if (icons.size > EX_CAL_VISIBLE_ICONS) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-1).dp)
                    .height(17.dp)
                    .widthIn(min = 17.dp)
                    .clip(CircleShape)
                    .background(p.primaryContainer)
                    .padding(horizontal = 4.dp)
                    .testTag("ex-cal-more-$dateLabel"),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = if (icons.size > 9) "9+" else icons.size.toString(),
                    size = 9.5.sp,
                    weight = FontWeight.Bold,
                    color = p.onPrimaryContainer,
                    tabularNums = true,
                    modifier = Modifier.testTag("ex-cal-more-count-$dateLabel"),
                )
            }
        }
        val badgeShape = RoundedCornerShape(50)
        val badgeBg = when {
            predictedOnly -> p.surface
            isSelected || isToday -> p.primary
            else -> p.surfaceHigh
        }
        val badgeFg = when {
            predictedOnly && isSelected -> p.primary
            predictedOnly -> p.onSurfaceVariant
            isSelected || isToday -> p.onPrimary
            else -> p.onSurface
        }
        val badgeBorder = if (predictedOnly) {
            Modifier.border(1.2.dp, if (isSelected) p.primary else p.onSurfaceVariant.copy(alpha = 0.85f), badgeShape)
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .height(17.dp)
                .widthIn(min = 17.dp)
                .clip(badgeShape)
                .background(badgeBg)
                .then(badgeBorder)
                .padding(horizontal = 4.dp)
                .testTag("ex-cal-date-badge-${if (predictedOnly) "pred" else "solid"}-$dateLabel"),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = dateNum.toString(),
                size = 10.sp,
                weight = FontWeight.Bold,
                color = badgeFg,
                tabularNums = true,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 单张封面徽标：圆角方图 + 同背景色细描边，叠放时形成干净的切边分隔。 */
@Composable
private fun ExCalendarCoverBadge(
    show: Show,
    size: Dp,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(size * 0.30f)
    Box(
        modifier = modifier
            .size(size)
            .alpha(if (dimmed) 0.55f else 1f)
            .clip(shape),
    ) {
        ExCover(
            show = show,
            modifier = Modifier.matchParentSize(),
            shape = shape,
            monoSize = (size.value * 0.40f).sp,
        )
        Box(Modifier.matchParentSize().border(1.2.dp, p.surface, shape))
    }
}

/** 展开面板里的一集已更新单集：封面 + 标题 + 「节目名 · 时长」；点击起播并打开播放页。 */
@Composable
private fun ExCalendarEpisodeRow(
    ep: ExEpisode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverSize: Dp = 48.dp,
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
        ExCover(show = ep.show, modifier = Modifier.size(coverSize), shape = RoundedCornerShape(5.dp), monoSize = (coverSize.value * 0.30f).sp)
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
internal fun ExCalendarUpcomingRow(
    pred: ExShowPrediction,
    today: LocalDate,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverSize: Dp = 48.dp,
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
        ExCover(show = pred.show, modifier = Modifier.size(coverSize), shape = RoundedCornerShape(5.dp), monoSize = (coverSize.value * 0.30f).sp)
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

/**
 * 更新日历「显示节目」浮层：列出全部已订阅节目，逐行开关是否出现在日历中；
 * 顶部「全选 / 全不选」批量切换；选择由 VM 持久化，日历与「即将更新 / 已超期」同步更新。
 */
@Composable
internal fun CalendarShowsSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val cal = state.calendar
    val options = cal.filter
    val allShown = cal.subscribed > 0 && cal.shown >= cal.subscribed
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ExText(text = "显示在日历中", size = 18.sp, weight = FontWeight.SemiBold)
            ExText(
                text = "${cal.shown}/${cal.subscribed} 个节目",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                tabularNums = true,
            )
        }
        if (cal.subscribed > 0) {
            ExText(
                text = if (allShown) "全不选" else "全选",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .exClick(
                        onClick = { send(ExIntent.SetAllCalendarShows(!allShown)) },
                        pressScale = 0.94f,
                        highlight = 0.05f,
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("ex-cal-filter-all")
                    .semantics { contentDescription = if (allShown) "全不选" else "全选" },
            )
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭显示节目",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    if (options.isEmpty()) {
        ExText(
            text = "还没有订阅节目",
            size = 14.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceFaint,
            modifier = Modifier.padding(start = 22.dp, top = 12.dp, bottom = 24.dp),
        )
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(horizontal = 10.dp).padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(options, key = { it.show.id }, contentType = { "calendarFilter" }) { opt ->
                val markShape = CircleShape
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .exClick(
                            onClick = { send(ExIntent.ToggleCalendarShow(opt.show.id)) },
                            pressScale = 0.985f,
                            highlight = 0.04f,
                        )
                        .testTag("ex-cal-filter-${opt.show.id}")
                        .semantics {
                            contentDescription = "${opt.show.name}，${if (opt.shown) "已显示" else "已隐藏"}"
                        }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExCover(
                        show = opt.show,
                        modifier = Modifier.size(42.dp),
                        shape = RoundedCornerShape(6.dp),
                        monoSize = 12.sp,
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        ExText(
                            text = opt.show.name,
                            size = 14.5.sp,
                            weight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        val meta = listOf(opt.show.host, opt.show.freq).filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            ExText(
                                text = meta,
                                size = 12.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(markShape)
                            .background(if (opt.shown) p.primary else Color.Transparent)
                            .then(
                                if (opt.shown) Modifier
                                else Modifier.border(1.5.dp, p.onSurfaceVariant.copy(alpha = 0.55f), markShape)
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (opt.shown) MpIcon(MpIconKind.Check, Modifier.size(14.dp), p.onPrimary)
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 6.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(50))
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.CloseSheet) }, pressScale = 0.97f)
                .testTag("ex-cal-filter-done"),
            contentAlignment = Alignment.Center,
        ) {
            ExText(text = "完成", size = 15.sp, weight = FontWeight.Bold, color = p.onPrimary)
        }
    }
}