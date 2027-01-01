package com.myt.cover.ui

import com.myt.cover.*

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
import androidx.compose.ui.text.style.TextOverflow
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

    InkCanvas {
        Column(Modifier.fillMaxSize()) {
            CrumbBar(title = "学习卡片", onBack = { vm.handleBack() })
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 108.dp),
            ) {
                if (!vm.pluginCardsEnabled) {
                    Spacer(Modifier.height(12.dp))
                    GlassNote("学习卡片已在 设置 → 插件 中停用。")
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.padding(horizontal = Space.M)) {
                        PrimaryPill(
                            text = "重新启用学习卡片",
                            height = 40.dp,
                            fontSize = TypeScale.Caption,
                            onClick = { vm.applyPluginCards(true) },
                        )
                    }
                } else if (ep == null || show == null) {
                    EmptyHint(
                        text = "还没有选中的单集。",
                        icon = MpIconKind.List,
                        actionText = if (vm.moduleDiscover) "去发现" else null,
                        onAction = { vm.openDiscover() },
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = Space.M, end = Space.M, top = Space.S, bottom = 10.dp),
                    ) {
                        CoverImage(show, Modifier.size(56.dp), RoundedCornerShape(Radius.Tile), 12.sp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = ep.title,
                                color = Tokens.T1,
                                fontSize = TypeScale.Subtitle,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp,
                                lineHeight = 22.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = show.name,
                                color = Tokens.T3,
                                fontSize = TypeScale.Meta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.M)
                            .height(0.75.dp)
                            .background(Tokens.Hairline)
                    )
                    when (transcriptState) {
                        is TranscriptUiState.Idle, TranscriptUiState.Loading -> {
                            Text(
                                text = "正在加载当前单集的文字稿…",
                                color = Tokens.T3,
                                fontSize = TypeScale.Caption,
                                modifier = Modifier.padding(horizontal = Space.M, vertical = 16.dp),
                            )
                        }
                        is TranscriptUiState.Error -> {
                            Column(Modifier.padding(horizontal = Space.M, vertical = 14.dp)) {
                                Text(transcriptState.message, color = Tokens.T2, fontSize = TypeScale.Caption)
                                Spacer(Modifier.height(8.dp))
                                PrimaryPill(
                                    text = "重试加载文字稿",
                                    primary = false,
                                    height = 36.dp,
                                    fontSize = TypeScale.Caption,
                                    onClick = { vm.loadTranscript(ep.id, force = true) },
                                )
                            }
                        }
                        is TranscriptUiState.Ready -> {
                            if (cards.isEmpty()) {
                                EmptyHint(
                                    text = "这一集的文字稿没有可用来做卡片的中英文句子。",
                                    icon = MpIconKind.Book,
                                )
                            } else {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    cards.forEachIndexed { index, line ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = Space.M, vertical = 16.dp),
                                        ) {
                                            Text(
                                                text = "“${line.en}”",
                                                color = Tokens.T1,
                                                fontSize = TypeScale.Subtitle,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = (-0.2).sp,
                                                lineHeight = 24.sp,
                                                maxLines = 4,
                                            )
                                            Text(
                                                text = line.zh,
                                                color = Tokens.T2,
                                                fontSize = TypeScale.Caption,
                                                lineHeight = 20.sp,
                                                modifier = Modifier.padding(top = 6.dp),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "${show.name} · ${formatClock(line.startSec.toLong())}",
                                                    color = Tokens.T3,
                                                    fontSize = TypeScale.Meta,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    text = "去听",
                                                    color = Tokens.Accent,
                                                    fontSize = TypeScale.Caption,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier
                                                        .cleanClick {
                                                            vm.playAndSeek(ep, (line.startSec * 1000.0).toLong())
                                                            vm.openPlayer()
                                                        }
                                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                                )
                                            }
                                            if (index < cards.lastIndex) {
                                                Box(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 16.dp)
                                                        .height(0.75.dp)
                                                        .background(Tokens.Hairline)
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
            }
        }
    }
}
