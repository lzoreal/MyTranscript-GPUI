package com.myt.cover.theme.expressive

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ReleaseCalendarRules
import com.myt.cover.reader.VocabStatus
import com.myt.cover.ui.MpIconKind
import java.time.LocalDate

/**
 * 首页「更新日历」卡片：优先展示即将更新（今天 / 明天 / 后天 / M月d日），最多 3 条；
 * 没有即将更新时退回已超期预测。行内文案 / 点击行为与日历页的预测行完全同源。
 */
@Composable
internal fun ExHomeCalendarCard(
    predictions: List<ExShowPrediction>,
    todayMs: Long,
    onOpenShow: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val today = remember(todayMs) {
        if (todayMs > 0L) ReleaseCalendarRules.localDate(todayMs) else LocalDate.now()
    }
    val upcoming = predictions.filter { it.overdueDays == 0 }
    val overdue = predictions.filter { it.overdueDays > 0 }
    val rows = (upcoming + overdue).take(3)
    if (rows.isEmpty()) return
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ex-home-calendar")
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        rows.forEach { pred ->
            ExCalendarUpcomingRow(
                pred = pred,
                today = today,
                tag = "ex-home-cal-${pred.show.id}",
                onClick = { onOpenShow(pred.show.id) },
                coverSize = 40.dp,
            )
        }
    }
}

/** 首页「收听小结」卡片：本周收听（数值 + 单位）/ 连续天数 / 本月听完集数，整卡进统计页。 */
@Composable
internal fun ExHomeStatsCard(
    stats: ExStats,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val weekMs = stats.weekBars.sumOf { it.totalMs }
    val (weekValue, weekUnit) = ExFormat.listenedValue(weekMs)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-stats")
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExHomeStatMetric(weekValue, weekUnit, "本周收听", Modifier.weight(1.25f))
        ExHomeStatMetric(stats.streakDays.toString(), "天", "连续", Modifier.weight(1f))
        ExHomeStatMetric(stats.monthFinished.toString(), "集", "本月听完", Modifier.weight(1f))
    }
}

@Composable
private fun ExHomeStatMetric(
    value: String,
    unit: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            ExText(
                value,
                size = 23.sp,
                weight = FontWeight.ExtraBold,
                letterSpacing = (-0.5).sp,
                tabularNums = true,
                maxLines = 1,
            )
            ExText(
                unit,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(start = 3.dp, bottom = 3.dp),
            )
        }
        ExText(
            label,
            size = 12.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** 首页「复习生词」卡片：最多预览 2 个学习中词条，点击进复习浮层。 */
@Composable
internal fun ExHomeVocabCard(
    learning: List<ExVocabItem>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val preview = learning.take(2)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-vocab")
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        preview.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExText(
                    item.word,
                    size = 15.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.widthIn(min = 84.dp, max = 132.dp),
                )
                Spacer(Modifier.width(10.dp))
                ExText(
                    item.meaning.ifBlank { "—" },
                    size = 13.sp,
                    weight = FontWeight.Normal,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (learning.size > preview.size) {
            ExText(
                "还有 ${learning.size - preview.size} 个",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
            )
        }
    }
}

/**
 * 首页「复习生词」浮层：一次只显示一个学习中词条，先回想再点「显示释义」；
 * 揭示后可选「还不熟」（跳过当前词，不改状态）或「记住了」（SetWordStatus → Known，浮层保持打开）。
 */
@Composable
internal fun VocabReviewSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val learning = state.vocab.filter { it.status == VocabStatus.Learning }
    // 从文字稿生词下划线点入时，先复习这一词；复习完（切换状态或下一词）即回到正常待复习队列。
    var targetWord by remember(state.sheet, state.vocabReviewWord) { mutableStateOf(state.vocabReviewWord) }
    val target = targetWord?.let { w -> state.vocab.firstOrNull { it.word.equals(w, ignoreCase = true) } }
    val pool = when {
        target == null -> learning
        target.status == VocabStatus.Learning -> listOf(target) + learning.filter { it.word != target.word }
        else -> listOf(target) + learning
    }
    val size = pool.size
    var index by remember { mutableStateOf(0) }
    val idx = if (size == 0) 0 else ((index % size) + size) % size
    val item = pool.getOrNull(idx)
    val advanceNext: (cur: ExVocabItem?) -> Unit = { cur ->
        if (targetWord != null && cur != null && cur.word.equals(targetWord, ignoreCase = true)) {
            targetWord = null
            index = 0
        } else if (size > 0) {
            index = (idx + 1) % size
        }
    }
    val advanceKnown: (cur: ExVocabItem?) -> Unit = { cur ->
        if (targetWord != null && cur != null && cur.word.equals(targetWord, ignoreCase = true)) {
            targetWord = null
            index = 0
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("ex-vocab-review-sheet"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                ExText(text = "复习生词", size = 18.sp, weight = FontWeight.SemiBold)
                if (size > 0) {
                    ExText(
                        text = "待复习 $size",
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        tabularNums = true,
                    )
                }
            }
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "关闭复习生词",
                onClick = { send(ExIntent.CloseSheet) },
                size = 40.dp,
                iconSize = 18.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        if (item == null) {
            ExText(
                text = "没有待复习的生词",
                size = 14.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 30.dp)
                    .testTag("ex-vocab-review-empty"),
            )
        } else {
            var revealed by remember(item.word) { mutableStateOf(false) }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 2.dp, bottom = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(244.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(p.surfaceHigh)
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        ExText(
                            text = "${idx + 1} / $size",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            tabularNums = true,
                            modifier = Modifier.testTag("ex-vocab-review-progress"),
                        )
                        Spacer(Modifier.height(8.dp))
                        ExText(
                            text = item.word,
                            size = 30.sp,
                            weight = FontWeight.Bold,
                            maxLines = 2,
                            lineHeight = 36.sp,
                            modifier = Modifier.testTag("ex-vocab-review-word"),
                        )
                        if (item.context.isNotBlank()) {
                            ExText(
                                text = item.context,
                                size = 13.sp,
                                weight = FontWeight.Normal,
                                color = p.onSurfaceVariant,
                                maxLines = 2,
                                lineHeight = 19.sp,
                                modifier = Modifier.padding(top = 8.dp).testTag("ex-vocab-review-context"),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (revealed) {
                            ExText(
                                text = item.meaning.ifBlank { "暂无释义" },
                                size = 15.5.sp,
                                weight = FontWeight.Medium,
                                maxLines = 3,
                                lineHeight = 22.sp,
                                modifier = Modifier.testTag("ex-vocab-review-meaning"),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!revealed) {
                    ExInsightActionButton(
                        text = "显示释义",
                        tag = "ex-vocab-review-reveal",
                        primary = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { revealed = true },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ExInsightActionButton(
                            text = "还不熟",
                            tag = "ex-vocab-review-again",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (item.status == VocabStatus.Known) {
                                    send(ExIntent.SetWordStatus(item.word, VocabStatus.Learning))
                                }
                                revealed = false
                                advanceNext(item)
                            },
                        )
                        ExInsightActionButton(
                            text = "记住了",
                            tag = "ex-vocab-review-known",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (item.status != VocabStatus.Known) {
                                    send(ExIntent.SetWordStatus(item.word, VocabStatus.Known))
                                }
                                revealed = false
                                advanceKnown(item)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExInsightActionButton(
    text: String,
    tag: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(50))
            .background(if (primary) p.primary else p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.04f)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        ExText(
            text = text,
            size = 14.sp,
            weight = FontWeight.SemiBold,
            color = if (primary) p.onPrimary else p.onSurface,
        )
    }
}