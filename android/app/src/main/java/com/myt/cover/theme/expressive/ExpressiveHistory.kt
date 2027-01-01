package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIconKind

/** 收听历史：本机日志按最近收听倒序；显示「听到 M:SS」或「已听完」，点行从断点续播。 */
@Composable
fun ExHistoryView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val list = state.history
    val fadeEnter = if (motionOn) fadeIn(tween(Motion.BASE, easing = Motion.Decel)) else EnterTransition.None
    val fadeExit = if (motionOn) fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) else ExitTransition.None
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
                    title = "收听历史",
                    backContentDescription = "返回播客",
                    onBack = { send(ExIntent.Back) },
                    trailing = {
                        AnimatedVisibility(
                            visible = list.isNotEmpty(),
                            enter = fadeEnter,
                            exit = fadeExit,
                        ) {
                            ExText(
                                text = "${list.size} 集",
                                size = 14.sp,
                                weight = FontWeight.SemiBold,
                                color = p.onSurfaceVariant,
                            )
                        }
                    },
                )
                Spacer(Modifier.height(4.dp))
                if (motionOn) {
                    AnimatedContent(
                        targetState = list.isEmpty(),
                        transitionSpec = { fadeEnter togetherWith fadeExit },
                        label = "exHistoryState",
                    ) { empty ->
                        if (empty) {
                            ExText(
                                text = "还没有收听历史",
                                size = 14.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        } else {
                            Spacer(Modifier.height(2.dp))
                        }
                    }
                } else if (list.isEmpty()) {
                    ExText(
                        text = "还没有收听历史",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        items(list, key = { it.id }, contentType = { "history" }) { item ->
            ExHistoryRow(
                item = item,
                // 本地目录里已不存在的集不给可点外壳（不摆假入口）
                onClick = item.episode?.let { ep -> { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) } },
                modifier = exAnimateItem(),
            )
        }
    }
}

/** 历史行：封面（目录里已无此集时用首字标兜底）+ 标题 + 节目 · 听到/已听完。 */
@Composable
private fun ExHistoryRow(
    item: ExHistoryItem,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val clickable = if (onClick != null) {
        Modifier.clip(RoundedCornerShape(18.dp)).exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
    } else {
        Modifier
    }
    val status = if (item.finished) "已听完" else "听到 " + ExFormat.clock(item.positionMs)
    val sub = listOf(item.showName.trim(), status).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickable)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ep = item.episode
        if (ep != null) {
            ExCover(show = ep.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 14.sp)
        } else {
            Box(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(p.surfaceTop),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = ExpressiveMapping.stationMonogram(item.title),
                    color = p.onSurface,
                    size = 17.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = 0.2.sp,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = item.title,
                size = 13.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 18.sp,
                color = if (ep != null) p.onSurface else p.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            ExText(
                text = sub,
                size = 11.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}