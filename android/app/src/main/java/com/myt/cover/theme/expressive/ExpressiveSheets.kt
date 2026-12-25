package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 播放队列：标题 + 总时长 / 清空 + 当前集高亮与跳动条 / 单行移出；点按切集并进入播放页。 */
@Composable
internal fun QueueSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val summary = listOfNotNull(
        "${state.queue.size} 个单集",
        ExFormat.durationSummary(state.queue.sumOf { it.durationMs }).takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(58.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ExText("播放队列", size = 22.sp, weight = FontWeight.ExtraBold)
            ExText(summary, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        }
        if (state.queue.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(50))
                    .exClick(onClick = { send(ExIntent.ClearQueue) }, pressScale = 0.95f, highlight = 0.05f)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                ExText("清空", size = 12.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
            }
            Spacer(Modifier.size(4.dp))
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭播放队列",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    // 队列在未手动排队时会退到全量单集（真实目录 280 集），必须懒加载；高度封顶避免小屏撑破 Sheet。
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (state.queue.isEmpty()) {
            item(key = "queue-empty") {
                Spacer(Modifier.height(18.dp))
                ExText(
                    text = "队列为空",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(start = 8.dp, bottom = 18.dp),
                )
            }
        }
        itemsIndexed(state.queue, key = { _, item -> item.id }, contentType = { _, _ -> "queue" }) { idx, item ->
            val active = item.id == state.nowPlayingId
            val rowBg = if (active) {
                Modifier.clip(RoundedCornerShape(18.dp)).background(p.primaryContainer)
            } else {
                Modifier.clip(RoundedCornerShape(18.dp))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(rowBg)
                    .exClick(onClick = { send(ExIntent.PlayEpisode(item.id, openPlayer = true)) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExCover(show = item.show, modifier = Modifier.size(46.dp), shape = RoundedCornerShape(12.dp), monoSize = 13.sp)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = item.episode.title,
                        size = 14.sp,
                        weight = FontWeight.SemiBold,
                        maxLines = 1,
                        color = if (active) p.onPrimaryContainer else p.onSurface,
                    )
                    Spacer(Modifier.height(3.dp))
                    ExText(
                        text = listOf(item.show.name, item.numberLabel, ExFormat.clock(item.durationMs))
                            .filter { it.isNotEmpty() }
                            .joinToString(" · "),
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = if (active) p.onPrimaryContainer.copy(alpha = 0.78f) else p.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.size(8.dp))
                if (active) {
                    ExEqBars(playing = state.isPlaying, tint = p.onPrimaryContainer, height = 16.dp)
                } else {
                    ExText((idx + 1).toString(), size = 12.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
                }
                Spacer(Modifier.size(2.dp))
                ExIconButton(
                    icon = MpIconKind.Close,
                    contentDescription = "移出队列",
                    onClick = { send(ExIntent.RemoveFromQueue(item.id)) },
                    size = 34.dp,
                    iconSize = 15.dp,
                    glass = false,
                    tint = if (active) p.onPrimaryContainer.copy(alpha = 0.72f) else p.onSurfaceVariant,
                )
            }
        }
    }
}

/** 全部功能：9 个入口（3×3）全部落在一个真实意图上（切集 / 跳页 / 改状态），不摆演示占位。 */
@Composable
internal fun FeaturesSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val ep = state.nowPlaying
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 4.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText("全部功能", size = 22.sp, weight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭全部功能",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            FeatureCell("播放队列", { tint -> MpIcon(MpIconKind.QueueAdd, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenQueue)
            }
            FeatureCell("文字稿", { tint -> ExGlyph(ExGlyphKind.Captions, Modifier, tint, 22.dp) }, Modifier.weight(1f)) {
                send(ExIntent.OpenTranscript)
            }
            FeatureCell("搜索", { tint -> MpIcon(MpIconKind.Search, Modifier.size(21.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenSearch)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            FeatureCell("设置", { tint -> MpIcon(MpIconKind.Gear, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.OpenSettings)
            }
            FeatureCell(
                if (state.inQueue) "已在队列" else "加入队列",
                { tint -> MpIcon(MpIconKind.List, Modifier.size(22.dp), tint) },
                Modifier.weight(1f),
                selected = state.inQueue,
            ) {
                send(ExIntent.ToggleQueue)
            }
            FeatureCell("倍速 ${ExFormat.speedLabel(state.speed)}", { tint -> MpIcon(MpIconKind.Speed, Modifier.size(22.dp), tint) }, Modifier.weight(1f)) {
                send(ExIntent.CycleSpeed)
            }
        }
        Row(Modifier.fillMaxWidth()) {
            FeatureCell(state.sleepLabel ?: "睡眠定时", { tint -> MpIcon(MpIconKind.Sleep, Modifier.size(22.dp), tint) }, Modifier.weight(1f), selected = state.sleepLabel != null) {
                send(ExIntent.ToggleSleepTimer)
            }
            FeatureCell(if (ep?.isDownloaded == true) "已下载" else "下载", { tint -> MpIcon(MpIconKind.Download, Modifier.size(22.dp), tint) }, Modifier.weight(1f), selected = ep?.isDownloaded == true) {
                send(ExIntent.ToggleDownload)
            }
            FeatureCell(
                if (state.liked) "已喜欢" else "喜欢",
                { tint -> ExGlyph(if (state.liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart, Modifier, tint, 22.dp) },
                Modifier.weight(1f),
                selected = state.liked,
            ) {
                send(ExIntent.ToggleLiked)
            }
        }
        // 宽条入口：承接经典的「我的 → 资料」二级页（收藏 / 摘录与笔记 / 本地文件）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(50.dp)
                .exGlass(RoundedCornerShape(25.dp), 25.dp)
                .exClick(onClick = { send(ExIntent.OpenFavorites) }, pressScale = 0.97f)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(MpIconKind.Star, Modifier.size(19.dp), p.onSurface)
            Spacer(Modifier.size(11.dp))
            ExText("收藏单集", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            MpIcon(
                MpIconKind.ChevronDown,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                p.onSurfaceFaint,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(50.dp)
                .exGlass(RoundedCornerShape(25.dp), 25.dp)
                .exClick(onClick = { send(ExIntent.OpenNotes) }, pressScale = 0.97f)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(MpIconKind.Quote, Modifier.size(19.dp), p.onSurface)
            Spacer(Modifier.size(11.dp))
            ExText("摘录与笔记", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            MpIcon(
                MpIconKind.ChevronDown,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                p.onSurfaceFaint,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(50.dp)
                .exGlass(RoundedCornerShape(25.dp), 25.dp)
                .exClick(onClick = { send(ExIntent.OpenLocalFiles) }, pressScale = 0.97f)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(MpIconKind.Folder, Modifier.size(19.dp), p.onSurface)
            Spacer(Modifier.size(11.dp))
            ExText("本地文件", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            MpIcon(
                MpIconKind.ChevronDown,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                p.onSurfaceFaint,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
                .height(50.dp)
                .exGlass(RoundedCornerShape(25.dp), 25.dp)
                .exClick(onClick = { send(ExIntent.OpenDownloads) }, pressScale = 0.97f)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(MpIconKind.Download, Modifier.size(19.dp), p.onSurface)
            Spacer(Modifier.size(11.dp))
            ExText("下载管理", size = 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            MpIcon(
                MpIconKind.ChevronDown,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                p.onSurfaceFaint,
            )
        }
    }
}

@Composable
private fun FeatureCell(
    label: String,
    icon: @Composable (Color) -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .exClick(onClick = onClick, pressScale = 0.95f, highlight = 0.05f)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .then(
                    if (selected) Modifier.clip(CircleShape).background(p.primaryContainer)
                    else Modifier.exGlass(CircleShape, 26.dp, circle = true)
                ),
            contentAlignment = Alignment.Center,
        ) {
            icon(if (selected) p.onPrimaryContainer else p.onSurface)
        }
        Spacer(Modifier.height(7.dp))
        ExText(
            text = label,
            size = 12.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            color = if (selected) p.primary else p.onSurface,
        )
    }
}