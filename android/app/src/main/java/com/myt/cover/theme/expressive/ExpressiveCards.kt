package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIconKind

/**
 * 学习卡片页（对应经典 PluginCardsScreen）：从当前在播单集的文字稿里均匀挑 4 句中英文完整的句子做卡片，
 * 每张卡给原文 / 译文 / 「节目 · 起始时钟」与「去听」。
 * 四态：插件停用（可一键重新启用）/ 没有选中的单集（去发现）/ 文字稿加载中·失败（重试）/ 就绪（空态或卡片）。
 * 留白与字重分层，不加卡片容器与分隔线。
 */
@Composable
fun ExCardsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val c = state.cards
    Column(modifier = modifier.fillMaxSize().padding(contentPadding)) {
        ExTopBar(
            title = "学习卡片",
            backContentDescription = "返回",
            onBack = { send(ExIntent.Back) },
            gutter = ExPageGutter,
        )
        if (c == null) {
            BoxedHint("没有可显示的学习卡片")
            return@Column
        }
        when {
            !c.enabled -> Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 18.dp)) {
                ExText(
                    text = "学习卡片已停用",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    lineHeight = 21.sp,
                    maxLines = 2,
                )
                ExChip(
                    text = "重新启用学习卡片",
                    onClick = { send(ExIntent.EnablePluginCards) },
                    height = 36.dp,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
            c.episodeId == null || c.show == null -> Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 18.dp)) {
                ExText(
                    text = "还没有选中的单集",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
                if (state.moduleDiscover) {
                    ExChip(
                        text = "去发现",
                        onClick = { send(ExIntent.OpenDiscover) },
                        height = 36.dp,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
            c.loading -> ExCardsSkeleton()
            c.error != null -> Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 18.dp)) {
                ExText(
                    text = c.error,
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    lineHeight = 19.sp,
                    maxLines = 3,
                )
                ExChip(
                    text = "重试加载文字稿",
                    onClick = { send(ExIntent.ReloadCardsTranscript(c.episodeId)) },
                    height = 36.dp,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
            else -> {
                val show = c.show
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = ExPageGutter, end = ExPageGutter, bottom = 28.dp),
                ) {
                    item(key = "head", contentType = "head") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExCover(show, Modifier.size(56.dp), RoundedCornerShape(4.dp), 13.sp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                ExText(
                                    text = c.episodeTitle,
                                    size = 16.sp,
                                    weight = FontWeight.SemiBold,
                                    letterSpacing = (-0.2).sp,
                                    lineHeight = 22.sp,
                                    maxLines = 2,
                                )
                                ExText(
                                    text = c.showName,
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceFaint,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                    if (c.ready && c.lines.isEmpty()) {
                        item(key = "empty", contentType = "hint") {
                            ExText(
                                text = "这一集的文字稿没有可用来做卡片的中英文句子",
                                size = 14.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                lineHeight = 21.sp,
                                maxLines = 2,
                                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                            )
                        }
                    }
                    itemsIndexed(c.lines, key = { _, l -> "card-${l.index}" }, contentType = { _, _ -> "card" }) { _, line ->
                        Column(Modifier.fillMaxWidth().padding(top = 20.dp).then(exAnimateItem())) {
                            ExText(
                                text = "“${line.en}”",
                                size = 17.sp,
                                weight = FontWeight.SemiBold,
                                letterSpacing = (-0.2).sp,
                                lineHeight = 25.sp,
                                maxLines = 4,
                            )
                            if (line.zh.isNotBlank()) {
                                ExText(
                                    text = line.zh,
                                    size = 13.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceVariant,
                                    lineHeight = 20.sp,
                                    maxLines = 2,
                                    modifier = Modifier.padding(top = 7.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ExText(
                                    text = "${c.showName} · ${line.clock}",
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceFaint,
                                    modifier = Modifier.weight(1f),
                                )
                                ExText(
                                    text = "去听",
                                    size = 12.5.sp,
                                    weight = FontWeight.SemiBold,
                                    color = p.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .minimumInteractiveComponentSize()
                                        .exClick(onClick = { send(ExIntent.PlayCard(c.episodeId, line.startSec)) }, pressScale = 0.94f, highlight = 0.05f)
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 学习卡片加载骨架：按真实版式只保留封面、节目信息与两组「英文原句 + 中文译句 + 来源」卡片。
 * 「去听」行动键与句间装饰省略，避免把加载态画成满屏按钮；整组共用一条骨架波。
 */
@Composable
private fun ExCardsSkeleton() {
    val wave = rememberExSkeletonWave()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter, vertical = 18.dp)
            .testTag("ex-skeleton"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExSkeletonBlock(
                modifier = Modifier.size(56.dp),
                wave = wave,
                phase = 0,
                shape = RoundedCornerShape(4.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.74f).height(15.dp),
                    wave = wave,
                    phase = 1,
                    shape = RoundedCornerShape(5.dp),
                )
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.42f).height(10.dp),
                    wave = wave,
                    phase = 2,
                )
            }
        }
        repeat(2) { card ->
            Spacer(Modifier.height(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.96f).height(15.dp),
                    wave = wave,
                    phase = 3 + card * 5,
                    shape = RoundedCornerShape(5.dp),
                )
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.66f).height(15.dp),
                    wave = wave,
                    phase = 4 + card * 5,
                    shape = RoundedCornerShape(5.dp),
                )
                Spacer(Modifier.height(1.dp))
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.52f).height(11.dp),
                    wave = wave,
                    phase = 5 + card * 5,
                )
                Spacer(Modifier.height(5.dp))
                ExSkeletonBlock(
                    modifier = Modifier.fillMaxWidth(0.34f).height(9.dp),
                    wave = wave,
                    phase = 6 + card * 5,
                )
            }
        }
    }
}

@Composable
private fun BoxedHint(text: String) {
    val p = exPalette()
    ExText(
        text = text,
        size = 14.sp,
        weight = FontWeight.Medium,
        color = p.onSurfaceVariant,
        lineHeight = 21.sp,
        maxLines = 2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter, vertical = 18.dp),
    )
}