package com.myt.cover.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts

/**
 * 摘录本：本机保存的摘录卡片列表（对齐 gpui-probe `src/pages/excerpts.rs`）。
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

    TintBackground(show = show) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                CrumbBar(
                    title = "摘录本 · ${items.size}/${Excerpts.EXCERPT_MAX}",
                    onBack = { vm.handleBack() },
                    trailing = {
                        PrimaryPill(
                            text = "导出 JSON",
                            primary = false,
                            height = 34.dp,
                            fontSize = 12.sp,
                            enabled = items.isNotEmpty(),
                            onClick = {
                                if (items.isEmpty()) {
                                    vm.toast("摘录本是空的，没有可导出的内容")
                                } else {
                                    exportLauncher.launch("myt-excerpts.json")
                                }
                            },
                        )
                        Spacer(Modifier.width(6.dp))
                        PrimaryPill(
                            text = "清空",
                            primary = false,
                            height = 34.dp,
                            fontSize = 12.sp,
                            enabled = items.isNotEmpty(),
                            onClick = { confirmClear = true },
                        )
                    },
                )
                Text(
                    text = "摘录只保存在本机（上限 ${Excerpts.EXCERPT_MAX} 条，新的在最前）；导出 JSON 形状为 {version:1, exportedAt, cards:[…]}，不含音频与完整文字稿。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
                )
                if (items.isEmpty()) {
                    EmptyHint("还没有摘录。在单集页或阅读页点「摘录当前句」，会把当前句及前后各一句收进这里。")
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                            .padding(horizontal = 28.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Tokens.Ink)
                            .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                            .cleanClick(role = null, pressScale = 1f) {}
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                    ) {
                        Text(
                            text = "清空 ${items.size} 条摘录？",
                            color = Tokens.T1,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "清空后不可恢复（已导出的 JSON 文件不受影响）。",
                            color = Tokens.T2,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryPill(
                                text = "取消",
                                primary = false,
                                height = 38.dp,
                                fontSize = 13.sp,
                                onClick = { confirmClear = false },
                                modifier = Modifier.weight(1f),
                            )
                            PrimaryPill(
                                text = "清空",
                                height = 38.dp,
                                fontSize = 13.sp,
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
            .cleanClick(onClick = onJump)
            .surfaceCard(RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatClock(item.start.toLong()),
                color = Tokens.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "–${formatClock(item.end.toLong())}",
                color = Tokens.T3,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "跳到此处",
                color = Tokens.T3,
                fontSize = 11.sp,
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .iconDescription("删除摘录")
                    .cleanClick(onClick = onDelete)
                    .clip(CircleShape)
                    .background(Tokens.A10),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(14.dp), Tokens.T2)
            }
        }
        Text(
            text = item.text,
            color = Tokens.T1,
            fontSize = 14.sp,
            lineHeight = 21.sp,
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
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
