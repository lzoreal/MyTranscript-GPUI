package com.myt.cover.ui

import com.myt.cover.*

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts

/**
 * 摘录本：本机保存的摘录卡片列表（对齐 MyTranscript `src/pages/excerpts.rs`）。
 * 支持点条目跳到对应单集/时间、删除单条、确认后清空、导出 JSON 文件。
 */
@Composable
fun ExcerptsScreen(vm: AppViewModel) {
    val show = vm.currentShow()
    val items = vm.excerpts
    var confirmClear by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) vm.exportExcerptsToUri(uri)
    }

    InkCanvas {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                CrumbBar(
                    title = "摘录本",
                    onBack = { vm.handleBack() },
                    trailing = {
                        Text(
                            text = "导出",
                            color = if (items.isEmpty()) Tokens.T4 else Tokens.T2,
                            fontSize = TypeScale.Caption,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .cleanClick(enabled = items.isNotEmpty()) {
                                    if (items.isEmpty()) {
                                        vm.toast("摘录本是空的，没有可导出的内容")
                                    } else {
                                        exportLauncher.launch("myt-excerpts.json")
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                        Text(
                            text = "清空",
                            color = if (items.isEmpty()) Tokens.T4 else Tokens.T2,
                            fontSize = TypeScale.Caption,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .cleanClick(enabled = items.isNotEmpty()) { confirmClear = true }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    },
                )
                if (items.isNotEmpty()) {
                    Text(
                        text = "${items.size} / ${Excerpts.EXCERPT_MAX}",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp,
                        modifier = Modifier.padding(start = Space.M, top = 2.dp, bottom = 8.dp),
                    )
                }
                if (items.isEmpty()) {
                    EmptyHint("还没有摘录。", icon = MpIconKind.Quote)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 108.dp),
                    ) {
                        items(items, key = { it.id }) { item ->
                            ExcerptRow(
                                item = item,
                                onJump = { vm.excerptJump(item.episodeId, item.start) },
                                onDelete = { vm.removeExcerpt(item.id) },
                            )
                        }
                    }
                }
            }
            if (confirmClear) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .cleanClick(role = null, pressScale = 1f) { confirmClear = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = Space.L)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.Sheet))
                            .background(Tokens.CardRaised)
                            .border(0.75.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(Radius.Sheet))
                            .cleanClick(role = null, pressScale = 1f) {}
                            .padding(horizontal = Space.M, vertical = 18.dp),
                    ) {
                        Text(
                            text = "清空 ${items.size} 条摘录？",
                            color = Tokens.T1,
                            fontSize = TypeScale.Subtitle,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "清空后不可恢复。",
                            color = Tokens.T2,
                            fontSize = TypeScale.Caption,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryPill(
                                text = "取消",
                                primary = false,
                                height = 38.dp,
                                fontSize = TypeScale.Caption,
                                onClick = { confirmClear = false },
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryPill(
                                text = "清空",
                                height = 38.dp,
                                fontSize = TypeScale.Caption,
                                onClick = {
                                    confirmClear = false
                                    vm.clearExcerpts()
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExcerptRow(item: Excerpt, onJump: () -> Unit, onDelete: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(pressScale = 0.99f, onClick = onJump)
            .padding(horizontal = Space.M, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatClock(item.start.toLong()),
                color = Tokens.Accent,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.Bold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "–${formatClock(item.end.toLong())}",
                color = Tokens.T3,
                fontSize = TypeScale.Meta,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .iconDescription("删除摘录")
                    .cleanClick(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T3)
            }
        }
        Text(
            text = item.text,
            color = Tokens.T1,
            fontSize = TypeScale.Subtitle,
            lineHeight = 24.sp,
            letterSpacing = (-0.1).sp,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val sourceMeta = remember(item.title, item.showName) {
            listOf(item.title, item.showName).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "未知单集" }
        }
        Text(
            text = sourceMeta,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .height(0.75.dp)
                .background(Tokens.Hairline)
        )
    }
}
