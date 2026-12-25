package com.myt.cover.theme.expressive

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
    val list = state.history
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回播客",
                        onClick = { send(ExIntent.Back) },
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    ExText(
                        text = "收听历史",
                        size = 30.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (list.isNotEmpty()) {
                        ExText(
                            text = "${list.size} 集",
                            size = 12.5.sp,
                            weight = FontWeight.Bold,
                            color = p.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (list.isEmpty()) {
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
            ExCover(show = ep.show, modifier = Modifier.size(60.dp), shape = RoundedCornerShape(16.dp), monoSize = 17.sp)
        } else {
            Box(
                modifier = Modifier.size(60.dp).clip(RoundedCornerShape(16.dp)).background(p.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = ExpressiveMapping.stationMonogram(item.title),
                    color = p.onPrimaryContainer,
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
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 19.5.sp,
                color = if (ep != null) p.onSurface else p.onSurfaceVariant,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = sub,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}