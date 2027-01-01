package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 「我的」（对应经典 MeScreen）：本月收听大数字 + 7 日脉冲 + 四列摘要，四个数字捷径（收件箱 / 队列 / 历史 / 下载），
 * 再往下是浏览、资料、数据、工具、应用分组。全部用留白、字号字重与轻微色差分层，不加卡片容器与分隔线。
 */
@Composable
fun ExMeView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val me = state.me ?: return
    val p = exPalette()
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("ex-me-list"),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(
                    text = "我的",
                    size = 18.sp,
                    weight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                ExIconButton(
                    icon = MpIconKind.Gear,
                    contentDescription = "设置",
                    onClick = { send(ExIntent.OpenSettings) },
                    size = 40.dp,
                    iconSize = 19.dp,
                    glass = false,
                    tint = exPalette().onSurface,
                    // 40dp 触控区里图标只占 19dp；右移 10dp 让图标光学右缘落在 16dp 页边距上。
                    modifier = Modifier.offset(x = 10.dp),
                )
            }
        }
        item(key = "month", contentType = "month") {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                ExText(
                    text = "本月收听",
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = p.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    ExText(
                        text = "${me.monthHours}",
                        size = 46.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-2f).sp,
                        lineHeight = 52.sp,
                    )
                    ExText(
                        text = "小时",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(start = 5.dp, end = 16.dp, bottom = 10.dp),
                    )
                    ExText(
                        text = "${me.monthMinutes}",
                        size = 46.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-2f).sp,
                        lineHeight = 52.sp,
                    )
                    ExText(
                        text = "分钟",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(start = 5.dp, bottom = 10.dp),
                    )
                }
                ExText(
                    text = "近 7 天",
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    me.weekBars.forEach { bar ->
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val motionOn = LocalExpressiveMotion.current
                            val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
                            val targetH = if (bar.fraction <= 0.001f) 4.dp else (10f + bar.fraction * 26f).dp
                            val h by animateDpAsState(
                                targetValue = targetH,
                                animationSpec = if (motionOn) tween(Motion.BASE, easing = Motion.Decel) else snap(),
                                label = "meWeekBarHeight",
                            )
                            val barTint by animateColorAsState(
                                targetValue = if (bar.today) p.primary else p.onSurface.copy(alpha = 0.30f),
                                animationSpec = colorSpec,
                                label = "meWeekBarTint",
                            )
                            val labelTint by animateColorAsState(
                                targetValue = if (bar.today) p.primary else p.onSurfaceVariant,
                                animationSpec = colorSpec,
                                label = "meWeekLabelTint",
                            )
                            Box(Modifier.height(14.dp), contentAlignment = Alignment.BottomCenter) {
                                if (bar.minutes > 0) {
                                    ExText(
                                        text = "${bar.minutes}分",
                                        size = 10.sp,
                                        weight = if (bar.today) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (bar.today) p.primary else p.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Box(Modifier.height(36.dp), contentAlignment = Alignment.BottomCenter) {
                                Box(
                                    Modifier
                                        .width(6.dp)
                                        .height(h)
                                        .clip(RoundedCornerShape(50))
                                        .background(barTint)
                                )
                            }
                            ExText(
                                text = bar.label,
                                size = 10.5.sp,
                                weight = FontWeight.SemiBold,
                                color = labelTint,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                ) {
                    listOf(
                        me.weekLabel to "本周",
                        "${me.monthFinished} 集" to "听完",
                        "${me.streakDays} 天" to "连续",
                        "${me.monthRead} 集" to "已读",
                    ).forEachIndexed { index, (value, label) ->
                        // 「本周」统一为「X 小时 Y 分钟」比其他三项长，给更宽列并收一号字，避免截成省略号。
                        Column(Modifier.weight(if (index == 0) 1.6f else 1f)) {
                            ExText(
                                text = value,
                                size = if (index == 0) 14.sp else 15.sp,
                                weight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            ExText(
                                text = label,
                                size = 11.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
        item(key = "shortcuts", contentType = "shortcuts") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExMeShortcut("${me.inboxUnread}", "收件箱", modifier = Modifier.weight(1f), highlight = me.inboxUnread > 0) {
                    send(ExIntent.OpenInbox)
                }
                ExMeShortcut("${me.queueCount}", "队列", Modifier.weight(1f)) { send(ExIntent.OpenQueue) }
                ExMeShortcut("${me.historyCount}", "历史", Modifier.weight(1f)) { send(ExIntent.OpenHistory) }
                ExMeShortcut("${me.downloadCount}", "下载", Modifier.weight(1f)) { send(ExIntent.OpenDownloads) }
            }
        }
        item(key = "browse", contentType = "section") {
            ExMeSection("浏览") {
                ExMeRow(MpIconKind.List, "我的播客") { send(ExIntent.OpenLibrary) }
                ExMeRow(MpIconKind.Calendar, "更新日历") { send(ExIntent.OpenCalendar) }
                if (state.moduleDiscover) {
                    ExMeRow(MpIconKind.Grid, "发现") { send(ExIntent.OpenDiscover) }
                }
                ExMeRow(MpIconKind.Radio, "电台") { send(ExIntent.OpenRadio) }
                if (state.extras.mediaHomeAvailable) {
                    ExMeRow(MpIconKind.Music, "音乐") { send(ExIntent.OpenMedia) }
                }
            }
        }
        item(key = "library", contentType = "section") {
            ExMeSection("资料") {
                ExMeRow(MpIconKind.Star, "收藏", count = me.favoriteCount) { send(ExIntent.OpenFavorites) }
                if (state.moduleNotes) {
                    ExMeRow(MpIconKind.Quote, "摘录", count = me.excerptCount) { send(ExIntent.OpenNotesAt(ExNoteTab.Excerpts)) }
                    ExMeRow(MpIconKind.Bookmark, "书签", count = me.bookmarkCount) { send(ExIntent.OpenNotesAt(ExNoteTab.Bookmarks)) }
                    ExMeRow(MpIconKind.Note, "笔记", count = me.noteCount) { send(ExIntent.OpenNotesAt(ExNoteTab.Notes)) }
                }
            }
        }
        if (me.statsEnabled) {
            item(key = "stats", contentType = "section") {
                ExMeSection("数据") {
                    ExMeRow(MpIconKind.Chart, "收听统计") { send(ExIntent.OpenStats) }
                }
            }
        }
        item(key = "tools", contentType = "section") {
            ExMeSection("工具") {
                if (state.moduleLocal) {
                    ExMeRow(MpIconKind.Folder, "本地文件") { send(ExIntent.OpenLocalFiles) }
                }
                if (state.cardsEnabled) {
                    ExMeRow(MpIconKind.Book, "学习卡片") { send(ExIntent.OpenCards) }
                }
                ExMeRow(MpIconKind.More, "全部功能") { send(ExIntent.OpenFeatures) }
            }
        }
        item(key = "app", contentType = "section") {
            ExMeSection("应用") {
                ExMeRow(MpIconKind.Palette, "主题外观") { send(ExIntent.OpenSettingsAt(ExSettingsCard.Appearance)) }
                ExMeRow(MpIconKind.Gear, "设置") { send(ExIntent.OpenSettings) }
            }
        }
    }
}

/** 四等分数字捷径：大数字 + 功能标签；未读大于 0 时数字用主色。 */
@Composable
private fun ExMeShortcut(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val valueTint by animateColorAsState(
        targetValue = if (highlight) p.primary else p.onSurface,
        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "meShortcutValueTint",
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, pressScale = 0.95f)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ExText(
            text = value,
            size = 20.sp,
            weight = FontWeight.ExtraBold,
            color = valueTint,
            letterSpacing = (-0.4).sp,
        )
        ExText(
            text = label,
            size = 11.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun ExMeSection(title: String, content: @Composable () -> Unit) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
        ExText(
            text = title,
            size = 11.5.sp,
            weight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        content()
    }
}

/** 一行入口：图标 + 标签 + 可选计数 + 右向箭头；无分隔线。 */
@Composable
private fun ExMeRow(
    icon: MpIconKind,
    label: String,
    count: Int? = null,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MpIcon(icon, Modifier.size(18.dp), p.onSurfaceVariant)
        ExText(
            text = label,
            size = 15.5.sp,
            weight = FontWeight.Medium,
            letterSpacing = (-0.15).sp,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            ExText(text = "$count", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            Spacer(Modifier.width(2.dp))
        }
        MpIcon(
            MpIconKind.ChevronDown,
            Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
            p.onSurfaceFaint,
        )
    }
}