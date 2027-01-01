package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 收件箱：每个订阅节目的最新一集；未读圆点 + 标已读/已读 + 移除；点行标已读并起播。 */
@Composable
fun ExInboxView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val list = state.inbox
    val unread = list.count { it.unread }
    val headerTint by animateColorAsState(
        targetValue = if (unread > 0) p.primary else p.onSurfaceVariant,
        animationSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "inboxHeaderTint",
    )
    val fadeEnter = if (motionOn) fadeIn(tween(Motion.BASE, easing = Motion.Decel)) else EnterTransition.None
    val fadeExit = if (motionOn) fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) else ExitTransition.None
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    // 列表变化后剔除已不存在的选中项；列表清空时退出选择模式。
    LaunchedEffect(list.map { it.episode.id }) {
        val alive = list.map { it.episode.id }.toSet()
        selected.retainAll { it in alive }
        if (list.isEmpty()) selecting = false
    }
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
            Column {
                ExTopBar(
                    title = "收件箱",
                    backContentDescription = "返回播客",
                    onBack = { send(ExIntent.Back) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AnimatedVisibility(
                                visible = list.isNotEmpty() && !selecting,
                                enter = fadeEnter,
                                exit = fadeExit,
                            ) {
                                ExText(
                                    text = if (unread > 0) "未读 $unread" else "${list.size} 集",
                                    size = 14.sp,
                                    weight = FontWeight.SemiBold,
                                    color = headerTint,
                                )
                            }
                            if (list.isNotEmpty()) {
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(50))
                                        .exClick(
                                            onClick = {
                                                selecting = !selecting
                                                if (!selecting) selected.clear()
                                            },
                                            pressScale = 0.94f,
                                            highlight = 0.05f,
                                        )
                                        .padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ExText(
                                        text = if (selecting) "完成" else "选择",
                                        size = 13.sp,
                                        weight = FontWeight.SemiBold,
                                        color = if (selecting) p.primary else p.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    },
                )
                Spacer(Modifier.height(12.dp))
                val emptyState = !list.isEmpty() to state.inboxAuto
                val stateBody: @Composable (Pair<Boolean, Boolean>) -> Unit = { (nonEmpty, auto) ->
                    when {
                        nonEmpty -> Spacer(Modifier.height(2.dp))
                        !auto -> ExText(
                            text = "自动收件箱已关闭",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        else -> ExText(
                            text = "收件箱是空的",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (motionOn) {
                    AnimatedContent(
                        targetState = emptyState,
                        transitionSpec = { fadeEnter togetherWith fadeExit },
                        label = "exInboxHeaderState",
                    ) { st -> stateBody(st) }
                } else {
                    stateBody(emptyState)
                }
            }
        }
        if (state.inboxUndo) {
            item(key = "inbox-undo", contentType = "bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.surfaceTop)
                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText("已移除 1 集", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
                    ExChip(text = "撤销", onClick = { send(ExIntent.UndoRemoveInboxItem) }, selected = true, height = 30.dp, horizontalPadding = 12.dp)
                }
            }
        }
        if (selecting && list.isNotEmpty()) {
            item(key = "inbox-select-bar", contentType = "bar") {
                val allOn = selected.size == list.size
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExChip(
                        text = if (allOn) "取消全选" else "全选",
                        onClick = {
                            if (allOn) selected.clear() else {
                                selected.clear()
                                selected.addAll(list.map { it.episode.id })
                            }
                        },
                        height = 32.dp,
                        horizontalPadding = 12.dp,
                    )
                    Spacer(Modifier.weight(1f))
                    ExText(
                        text = if (selected.isEmpty()) "点按勾选" else "已选 ${selected.size}",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = if (selected.isEmpty()) p.onSurfaceFaint else p.primary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    if (selected.isNotEmpty()) {
                        ExChip(
                            text = "标已读",
                            onClick = { send(ExIntent.MarkInboxBatchRead(selected.toList(), true)) },
                            height = 32.dp,
                            horizontalPadding = 12.dp,
                        )
                        ExChip(
                            text = "标未读",
                            onClick = { send(ExIntent.MarkInboxBatchRead(selected.toList(), false)) },
                            height = 32.dp,
                            horizontalPadding = 12.dp,
                        )
                    }
                }
            }
        }
        items(list, key = { it.episode.id }, contentType = { "inbox" }) { item ->
            val checked = item.episode.id in selected
            ExInboxRow(
                item = item,
                selecting = selecting,
                checked = checked,
                onOpen = { send(ExIntent.OpenInboxItem(item.episode.id)) },
                onToggleSelect = {
                    if (checked) selected.remove(item.episode.id) else selected.add(item.episode.id)
                },
                onToggleRead = { send(ExIntent.ToggleInboxRead(item.episode.id)) },
                onRemove = { send(ExIntent.RemoveInboxItem(item.episode.id)) },
                modifier = exAnimateItem(),
            )
        }
    }
}

/** 收件箱行：封面 + 未读圆点 + 标题 + 节目·日期 + 标已读/已读 + 移除。 */
@Composable
private fun ExInboxRow(
    item: ExInboxItem,
    selecting: Boolean,
    checked: Boolean,
    onOpen: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleRead: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val ep = item.episode
    val title = ep.episode.title
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = { if (selecting) onToggleSelect() else onOpen() }, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) {
            // 未选态用 1.5dp 描边圆环（对 surface / 封面都清晰），选中态主色实心 + 白勾，不再只靠 14% 灰底区分。
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (checked) p.primary else Color.Transparent)
                    .then(if (checked) Modifier else Modifier.border(1.5.dp, p.onSurfaceVariant.copy(alpha = 0.72f), CircleShape))
                    .semantics { contentDescription = if (checked) "已选 $title" else "未选 $title" },
                contentAlignment = Alignment.Center,
            ) {
                if (checked) MpIcon(MpIconKind.Check, Modifier.size(14.dp), p.onPrimary)
            }
        }
        Box(Modifier.size(60.dp)) {
            ExCover(show = ep.show, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(4.dp), monoSize = 17.sp)
            androidx.compose.animation.AnimatedVisibility(
                visible = item.unread,
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                enter = if (motionOn) {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                        scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.5f)
                } else {
                    EnterTransition.None
                },
                exit = if (motionOn) {
                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                        scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.5f)
                } else {
                    ExitTransition.None
                },
            ) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(p.primary)
                        .semantics { contentDescription = "未读" }
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = title,
                size = 14.5.sp,
                weight = if (item.unread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                lineHeight = 19.5.sp,
                color = p.onSurface,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = ep.show.name + (if (ep.episode.dateLabel.isNotEmpty()) " · ${ep.episode.dateLabel}" else ""),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (!selecting) {
            Spacer(Modifier.width(6.dp))
            ExIconButton(
                icon = MpIconKind.Check,
                contentDescription = if (item.unread) "标为已读 $title" else "标为未读 $title",
                onClick = onToggleRead,
                size = 36.dp,
                iconSize = 15.dp,
                glass = false,
                tint = if (item.unread) p.primary else p.onSurfaceFaint,
            )
            Spacer(Modifier.width(6.dp))
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "移除 $title",
                onClick = onRemove,
                size = 36.dp,
                iconSize = 14.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
    }
}