package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel

/** 收听模式（对齐原型 listeningScreen）：收起其余界面，只保留播放键与进度。 */
@Composable
fun ListeningScreen(vm: AppViewModel) {
    val ep = vm.currentEpisode()
    val state = vm.playbackState
    val duration = if (ep != null) {
        (if (state.durationMs > 0L && state.currentMediaId == ep.id) state.durationMs else ep.durationSec * 1000L).coerceAtLeast(1L)
    } else 1L
    val pos = if (ep != null) vm.progressMs(ep).coerceIn(0L, duration) else 0L
    val playing = ep != null && state.isPlaying && state.currentMediaId == ep.id
    TintBackground(show = vm.currentShow()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = 28.dp),
        ) {
            CrumbBar(title = "收听模式", onBack = { vm.handleBack() })
            Spacer(Modifier.height(8.dp))
            GlassNote("收听模式：只留播放键与进度，其余界面收起，适合走路或通勤时听。")
            if (ep == null) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    EmptyHint("当前没有正在播放的单集。从播客里选一集开始播放后再进入收听模式。")
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = ep.title,
                        color = Tokens.T1,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 25.sp,
                        letterSpacing = (-0.4).sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = vm.show(ep.showId)?.name ?: "",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(34.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Tokens.A22),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f))
                                .height(5.dp)
                                .background(Tokens.Accent),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(formatListeningClock(pos), color = Tokens.T2, fontSize = 12.sp)
                        Text("-${formatListeningClock((duration - pos).coerceAtLeast(0L))}", color = Tokens.T2, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(30.dp))
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .cleanClick { vm.togglePlay() }
                            .clip(CircleShape)
                            .background(Tokens.T1)
                            .semantics { contentDescription = if (playing) "暂停" else "播放" },
                        contentAlignment = Alignment.Center,
                    ) {
                        MpIcon(
                            if (playing) MpIconKind.Pause else MpIconKind.Play,
                            Modifier.size(29.dp),
                            Tokens.Ink,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                PrimaryPill(
                    text = "回到播客",
                    onClick = { vm.showCoverWall() },
                )
            }
        }
    }
}

private fun formatListeningClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(java.util.Locale.US, "%d:%02d", m, s)
}