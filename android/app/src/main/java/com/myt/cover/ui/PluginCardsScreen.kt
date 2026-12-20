package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.reader.StudyCards

@Composable
fun PluginCardsScreen(vm: AppViewModel) {
    val ep = vm.currentEpisode()
    val show = vm.currentShow()
    val transcriptState = vm.transcriptState
    val readyLines = (transcriptState as? TranscriptUiState.Ready)?.result?.lines.orEmpty()
    val cards = remember(readyLines, ep?.id) { StudyCards.pick(readyLines, 4) }

    LaunchedEffect(ep?.id) {
        if (ep != null) vm.ensureTranscript(ep.id)
    }

    TintBackground(show = show) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            CrumbBar(title = "学习卡片", onBack = { vm.handleBack() })
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
            ) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Tokens.A10)
                            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MpIcon(MpIconKind.Plug, Modifier.size(13.dp), Tokens.Accent)
                        Text("内置插件", color = Tokens.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "学习卡片",
                        color = Tokens.T1,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Text(
                        text = "从当前这一集里挑出 4 张卡：每张一句英文原文、一句中文译文、一个可跳转的时间点。",
                        color = Tokens.T2,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }

                if (!vm.pluginCardsEnabled) {
                    GlassNote("学习卡片插件已在 设置 → 插件 中停用。")
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.padding(horizontal = 20.dp)) {
                        PrimaryPill(
                            text = "重新启用学习卡片",
                            height = 40.dp,
                            fontSize = 13.sp,
                            onClick = { vm.applyPluginCards(true) },
                        )
                    }
                } else if (ep == null || show == null) {
                    EmptyHint("还没有选中的单集。先在封面墙打开一集，再来看学习卡片。")
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    ) {
                        CoverImage(show, Modifier.size(34.dp), RoundedCornerShape(8.dp), 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = ep.title,
                                color = Tokens.T1,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Text(
                                text = show.name,
                                color = Tokens.T3,
                                fontSize = 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    when (transcriptState) {
                        is TranscriptUiState.Idle, TranscriptUiState.Loading -> {
                            Text(
                                text = "正在加载当前单集的文字稿…",
                                color = Tokens.T3,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            )
                        }
                        is TranscriptUiState.Error -> {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                                Text(transcriptState.message, color = Tokens.T2, fontSize = 13.sp)
                                Spacer(Modifier.height(8.dp))
                                PrimaryPill(
                                    text = "重试加载文字稿",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = 13.sp,
                                    onClick = { vm.loadTranscript(ep.id, force = true) },
                                )
                            }
                        }
                        is TranscriptUiState.Ready -> {
                            if (cards.isEmpty()) {
                                EmptyHint("这一集的文字稿没有可用来做卡片的中英文句子。")
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    cards.forEach { line ->
                                        val shape = RoundedCornerShape(16.dp)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(shape)
                                                .background(Tokens.A10)
                                                .border(0.8.dp, Color.White.copy(alpha = 0.10f), shape)
                                                .padding(horizontal = 15.dp, vertical = 13.dp),
                                        ) {
                                            Text(
                                                text = "“${line.en}”",
                                                color = Tokens.T1,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                lineHeight = 21.sp,
                                                maxLines = 4,
                                            )
                                            Text(
                                                text = line.zh,
                                                color = Tokens.T2,
                                                fontSize = 13.sp,
                                                lineHeight = 19.sp,
                                                modifier = Modifier.padding(top = 5.dp),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${show.name} · ${formatClock(line.startSec.toLong())}",
                                                    color = Tokens.T3,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                PrimaryPill(
                                                    text = "去听",
                                                    primary = false,
                                                    height = 32.dp,
                                                    fontSize = 12.sp,
                                                    onClick = {
                                                        vm.playAndSeek(ep, (line.startSec * 1000.0).toLong())
                                                        vm.openPlayer()
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                GlassNote("卡片内容直接取自当前单集的真实文字稿（内置稿或在线拉取并缓存），点「去听」会跳到对应时间点并打开播放器。学习卡片可在 设置 → 插件 中启用或停用。")
            }
        }
    }
}
