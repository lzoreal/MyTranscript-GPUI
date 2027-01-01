package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.playback.LastPlayed
import com.myt.cover.playback.ListenLog

/** 收听历史（对齐原型 historyScreen）：按最近收听时间倒序，显示听到位置或已听完。 */
@Composable
fun HistoryScreen(vm: AppViewModel) {
    val entries = remember(vm.listenLog) { vm.listenHistory() }
    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "收听历史", onBack = { vm.handleBack() })
            if (entries.isEmpty()) {
                EmptyHint(
                    text = "还没有收听历史。",
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    icon = MpIconKind.Clock,
                    actionText = "去收听",
                    onAction = { vm.showCoverWall() },
                )
                return@Column
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 108.dp),
            ) {
                itemsIndexed(entries, key = { _, entry -> "history:${entry.episodeId}" }) { index, entry ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fadeUpEnter(index, key = "history:${entry.episodeId}")
                    ) {
                        HistoryRow(vm, entry, showDivider = index < entries.lastIndex) {
                            vm.openEpisode(entry.episodeId)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(vm: AppViewModel, entry: LastPlayed, showDivider: Boolean, onClick: () -> Unit) {
    val ep = vm.episode(entry.episodeId) ?: return
    val show = vm.show(ep.showId)
    val finished = entry.durationMs > 0L && entry.positionMs >= entry.durationMs - ListenLog.FINISH_MARGIN_MS
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cleanClick(pressScale = 0.99f, onClick = onClick)
                .padding(horizontal = Space.M, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S),
        ) {
            if (show != null) {
                CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(Radius.Tile), 17.sp)
            } else {
                Column(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(Radius.Tile))
                        .background(Tokens.A10),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("集", color = Tokens.T2, fontSize = TypeScale.Label, fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = ep.title,
                    color = Tokens.T1,
                    fontSize = TypeScale.Subtitle,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 21.sp,
                    letterSpacing = (-0.15).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = buildString {
                    append(show?.name ?: entry.showName)
                    append(" · ")
                    append(if (finished) "已听完" else "听到 ${fmtHistoryClock(entry.positionMs)}")
                }
                Text(
                    text = sub,
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            MpIcon(MpIconKind.Back, Modifier.size(13.dp).rotateChevron(), Tokens.T4)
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

private fun fmtHistoryClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "$m:${s.toString().padStart(2, '0')}"
}