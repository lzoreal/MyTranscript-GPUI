package com.myt.cover.ui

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.playback.StatsRules

@Composable
fun StatsScreen(vm: AppViewModel) {
    val summary = vm.listeningSummary()
    val showMap = vm.shows.associateBy { it.id }

    TintBackground(show = vm.currentShow()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "收听统计", onBack = { vm.handleBack() })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                item(key = "headline") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Tokens.A10)
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                    ) {
                        Text("累计收听", color = Tokens.T3, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
                        Text(
                            text = StatsRules.formatListened(summary.totalMs),
                            color = Tokens.T1,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            StatItem(summary.listenedCount.toString(), "听过单集", Modifier.weight(1f))
                            StatItem(summary.finishedCount.toString(), "听完单集", Modifier.weight(1f))
                            StatItem(vm.progress.size.toString(), "有进度单集", Modifier.weight(1f))
                        }
                    }
                }
                item(key = "top-title") {
                    Text(
                        text = "节目收听时长",
                        color = Tokens.T1,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
                    )
                }
                val top = summary.topShows
                if (top.isEmpty()) {
                    item(key = "empty") {
                        EmptyHint("还没有收听记录。播放任意单集超过 5 秒后，这里会按节目汇总已听时长。")
                    }
                } else {
                    items(top, key = { "stat:${it.showId}" }) { item ->
                        val show = showMap[item.showId]
                        if (show != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .cleanClick {
                                        vm.openShow(show.id)
                                    }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CoverImage(show, Modifier.size(48.dp), RoundedCornerShape(10.dp), 17.sp)
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = show.name,
                                        color = Tokens.T1,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${StatsRules.formatListened(item.listenedMs)} · ${item.episodesListened} 集 · ${show.cat}",
                                        color = Tokens.T3,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                Text(
                                    text = "${(item.listenedMs / 60_000L).coerceAtLeast(1)} 分",
                                    color = Tokens.Accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
                item(key = "note") {
                    Spacer(Modifier.height(10.dp))
                    GlassNote("统计按本机保存的单集收听进度汇总：每集最多计到单集时长，超过 5 秒才计入「听过单集」。数据只存在本机，可随数据导出一并备份。")
                }
            }
        }
    }
}

@Composable
private fun StatItem(value: String, label: String, modifier: Modifier = Modifier) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(value, color = Tokens.T1, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(label, color = Tokens.T2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
