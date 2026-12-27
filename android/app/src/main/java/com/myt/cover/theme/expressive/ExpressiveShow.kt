package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 节目详情（对应经典 ShowScreen）：封面 hero + 分类 / 名称 / 主播 · 频率、最新一集与订阅、
 * 最新 / 最早 / 未听 / 已下载 四枚筛选芯片、单集行（日期 · 时长 · 文字稿等标记、播放态、进行中进度条）。
 * 用留白与字重分层，不加卡片容器与分隔线。
 */
@Composable
fun ExShowView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val detail = state.showDetail ?: return
    val p = exPalette()
    val intro = detail.show.description.trim()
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
            ExTopBar(
                title = "",
                backContentDescription = "返回",
                onBack = { send(ExIntent.Back) },
                trailing = {
                    ExIconButton(
                        icon = MpIconKind.Share,
                        contentDescription = "分享节目",
                        onClick = { send(ExIntent.ShareShow(detail.id)) },
                        size = 40.dp,
                        iconSize = 18.dp,
                        glass = false,
                        tint = p.onSurfaceVariant,
                    )
                },
            )
        }
        item(key = "hero", contentType = "hero") {
            // 对齐 SimpMusic PodcastScreen：4dp 封面居中、25sp Bold 标题、14sp SemiBold 分类、13sp Normal 信息行。
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                ExCover(
                    show = detail.show,
                    modifier = Modifier.align(Alignment.CenterHorizontally).size(180.dp),
                    shape = RoundedCornerShape(4.dp),
                    monoSize = 44.sp,
                )
                Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                    ExText(
                        text = detail.show.name,
                        size = 25.sp,
                        weight = FontWeight.Bold,
                        maxLines = 2,
                        lineHeight = 31.sp,
                    )
                    ExText(
                        text = detail.cat,
                        size = 14.sp,
                        weight = FontWeight.SemiBold,
                        color = p.onSurface,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    ExText(
                        text = detail.meta,
                        size = 13.sp,
                        weight = FontWeight.Normal,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
        item(key = "actions", contentType = "actions") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val canPlay = detail.latestId != null
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (canPlay) p.primary else p.onSurface.copy(alpha = 0.10f))
                        .exClick(enabled = canPlay, onClick = { send(ExIntent.PlayShowLatest(detail.id)) }, pressScale = 0.96f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    MpIcon(MpIconKind.Play, Modifier.size(16.dp), if (canPlay) p.onPrimary else p.onSurfaceFaint)
                    Spacer(Modifier.width(6.dp))
                    ExText(
                        text = "最新一集",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = if (canPlay) p.onPrimary else p.onSurfaceFaint,
                    )
                }
                val subscribed = detail.subscribed
                val colorSpec = if (LocalExpressiveMotion.current) {
                    tween<Color>(Motion.CONTROL, easing = Motion.Std)
                } else {
                    snap()
                }
                val subShape = RoundedCornerShape(50)
                val subBg by animateColorAsState(
                    targetValue = if (subscribed) p.primary else Color.Transparent,
                    animationSpec = colorSpec,
                    label = "showSubscribeBg",
                )
                val subBorder by animateColorAsState(
                    targetValue = if (subscribed) Color.Transparent else p.onSurface.copy(alpha = if (p.dark) 0.16f else 0.14f),
                    animationSpec = colorSpec,
                    label = "showSubscribeBorder",
                )
                val subText by animateColorAsState(
                    targetValue = if (subscribed) p.onPrimary else p.onSurfaceVariant,
                    animationSpec = colorSpec,
                    label = "showSubscribeText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(subShape)
                        .background(subBg)
                        .border(1.dp, subBorder, subShape)
                        .exClick(onClick = { send(ExIntent.ToggleSubscribe(detail.id)) }, pressScale = 0.96f),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText(
                        text = if (subscribed) "已订阅" else "订阅",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = subText,
                    )
                }
            }
        }
        // 操作行紧邻节目信息：长简介折叠放在其后，避免首屏主操作被悬浮迷你条 / 底栏盖住。
        if (intro.isNotEmpty()) {
            item(key = "intro", contentType = "intro") {
                Column(Modifier.padding(start = 32.dp, end = 32.dp)) {
                    ExShowIntro(intro)
                }
            }
        }
        item(key = "chips", contentType = "chips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExShowTab.entries.forEach { tab ->
                    ExChip(
                        text = tab.label,
                        selected = detail.tab == tab,
                        onClick = { send(ExIntent.SetShowTab(tab)) },
                    )
                }
            }
        }
        if (detail.episodes.isEmpty()) {
            item(key = "empty") {
                ExText(
                    text = detail.emptyText,
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 26.dp),
                )
            }
        } else {
            item(key = "gap") { Spacer(Modifier.height(4.dp)) }
            items(detail.episodes, key = { it.id }, contentType = { "episode" }) { ep ->
                ExShowEpisodeRow(ep, send, modifier = exAnimateItem())
            }
            // 懒加载：滚动到底才追加下一页已拉取到的集数；页脚只在真正进入视口时触发一次。
            if (detail.hasMore) {
                item(key = "more-${detail.episodes.size}", contentType = "more") {
                    LaunchedEffect(detail.tab, detail.episodes.size) {
                        send(ExIntent.LoadMoreShowEpisodes)
                    }
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExLoadingDots(tint = p.onSurfaceVariant.copy(alpha = 0.55f))
                    }
                }
            }
            if (detail.feedLoading && !detail.hasMore) {
                item(key = "feed-loading", contentType = "feed-state") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExLoadingDots(tint = p.primary)
                        Spacer(Modifier.width(10.dp))
                        ExText("正在加载全部集数", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                    }
                }
            }
            if (detail.feedError != null && !detail.feedLoading) {
                item(key = "feed-error", contentType = "feed-state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp, bottom = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .exClick(onClick = { send(ExIntent.ReloadShowFeed) }, pressScale = 0.97f, highlight = 0.04f)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText("全部集数加载失败 · 重试", size = 13.sp, weight = FontWeight.SemiBold, color = p.primary)
                    }
                }
            }
        }
    }
}

/** 节目简介：默认折叠 4 行，超出可展开；不加卡片容器与标题。 */
@Composable
private fun ExShowIntro(text: String) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    var expanded by remember(text) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Column(
        Modifier
            .padding(top = 10.dp)
            .then(
                if (motionOn) Modifier.animateContentSize(tween(Motion.BASE, easing = Motion.Decel))
                else Modifier
            )
    ) {
        Text(
            text = text,
            color = p.onSurfaceVariant,
            fontSize = 13.5.sp,
            lineHeight = 21.sp,
            fontFamily = ExFontFamily,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
            modifier = Modifier.fillMaxWidth(),
        )
        val collapsible = overflow || text.length > 200
        if (collapsible || expanded) {
            ExText(
                text = if (expanded) "收起" else "展开",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .exClick(onClick = { expanded = !expanded }, pressScale = 0.94f)
                    .padding(horizontal = 2.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun ExShowEpisodeRow(
    ep: ExShowEpisode,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.99f, highlight = 0.04f)
            .padding(vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText(text = ep.meta, size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
                    if (ep.hasTranscript) {
                        ExText(" · 文字稿", size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
                    }
                    if (ep.isSample) {
                        ExText(" · 无在线音频", size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
                    }
                    if (ep.finished) {
                        ExText(" · 已听完", size = 13.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
                    }
                    if (ep.playing) {
                        Spacer(Modifier.width(8.dp))
                        ExEqBars(playing = true, height = 11.dp)
                    }
                }
                ExText(
                    text = ep.title,
                    size = 16.sp,
                    weight = FontWeight.Bold,
                    maxLines = 2,
                    lineHeight = 21.sp,
                    color = if (ep.isCurrent) p.primary else p.onSurface,
                    modifier = Modifier.padding(top = 2.dp, end = 6.dp),
                )
                if (ep.partial) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 9.dp, end = 56.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.onSurface.copy(alpha = 0.12f))
                    ) {
                        if (ep.fraction > 0.001f) {
                            Box(
                                Modifier
                                    .fillMaxWidth(ep.fraction)
                                    .fillMaxHeight()
                                    .background(p.primary)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            val playingThis = ep.isCurrent && ep.playing
            val cd = when {
                playingThis -> "暂停 ${ep.title}"
                ep.partial -> "继续播放 ${ep.title}"
                else -> "播放 ${ep.title}"
            }
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (ep.isCurrent) p.primary else p.onSurface.copy(alpha = 0.08f))
                    .exClick(
                        onClick = {
                            if (ep.isCurrent) send(ExIntent.TogglePlay)
                            else send(ExIntent.PlayEpisode(ep.id, openPlayer = true))
                        },
                        pressScale = 0.92f,
                    )
                    .semantics { contentDescription = cd },
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(
                    kind = if (playingThis) MpIconKind.Pause else MpIconKind.Play,
                    modifier = Modifier.size(17.dp),
                    tint = if (ep.isCurrent) p.onPrimary else p.onSurface,
                )
            }
        }
    }
}