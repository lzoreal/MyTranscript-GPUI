package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.theme.store.ThemeStore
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
    val ctx = LocalContext.current
    val storeState = ThemeStore.state
    val intro = detail.show.description.trim()
    var bulkMenu by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            ExTopBar(
                title = "",
                backContentDescription = "返回",
                onBack = { send(ExIntent.Back) },
                trailingShift = 10.dp,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExIconButton(
                            icon = MpIconKind.Sliders,
                            contentDescription = "节目设置",
                            onClick = { send(ExIntent.OpenShowSettings) },
                            size = 40.dp,
                            iconSize = 18.dp,
                            glass = false,
                            tint = if (state.showPinned) p.primary else p.onSurfaceVariant,
                        )
                        ExIconButton(
                            icon = MpIconKind.Share,
                            contentDescription = "分享节目",
                            onClick = { send(ExIntent.ShareShow(detail.id)) },
                            size = 40.dp,
                            iconSize = 18.dp,
                            glass = false,
                            tint = p.onSurfaceVariant,
                        )
                        if (detail.episodes.isNotEmpty()) {
                            // 批量已听 / 未听收进顶栏「更多」，筛选芯片行只留 4 枚排序 / 筛选 tab，不会再被挤出屏幕。
                            Box {
                                ExIconButton(
                                    icon = MpIconKind.More,
                                    contentDescription = "更多操作",
                                    onClick = { bulkMenu = true },
                                    size = 40.dp,
                                    iconSize = 18.dp,
                                    glass = false,
                                    tint = p.onSurfaceVariant,
                                )
                                DropdownMenu(expanded = bulkMenu, onDismissRequest = { bulkMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("全部标为已听") },
                                        onClick = {
                                            bulkMenu = false
                                            send(ExIntent.MarkShowPlayed(true))
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("全部标为未听") },
                                        onClick = {
                                            bulkMenu = false
                                            send(ExIntent.MarkShowPlayed(false))
                                        },
                                    )
                                }
                            }
                        }
                    }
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
                Column(Modifier.padding(horizontal = ExPageGutter, vertical = 16.dp)) {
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
                    targetValue = if (subscribed) p.onSurface.copy(alpha = if (p.dark) 0.10f else 0.07f) else Color.Transparent,
                    animationSpec = colorSpec,
                    label = "showSubscribeBg",
                )
                val subBorder by animateColorAsState(
                    targetValue = p.onSurface.copy(alpha = if (p.dark) 0.16f else 0.14f),
                    animationSpec = colorSpec,
                    label = "showSubscribeBorder",
                )
                val subText by animateColorAsState(
                    targetValue = if (subscribed) p.onSurface else p.onSurfaceVariant,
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
        // 按节目绑定主题：在「默认 → 各自定义主题 → 默认」之间循环，仅本节目详情页生效。
        item(key = "show-theme-bind", contentType = "actions") {
            val boundId = storeState.bindings[detail.id]?.takeIf { id -> storeState.themes.any { it.id == id } }
            val boundName = boundId?.let { id -> storeState.themes.firstOrNull { it.id == id }?.name ?: id }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 32.dp, end = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExChip(
                    text = "主题：${boundName ?: "默认"}",
                    selected = boundId != null,
                    onClick = {
                        val ids = storeState.themes.map { it.id }
                        val idx = boundId?.let { ids.indexOf(it) } ?: -1
                        val next = when {
                            idx >= 0 && idx + 1 < ids.size -> ids[idx + 1]
                            idx == -1 && ids.isNotEmpty() -> ids[0]
                            else -> null
                        }
                        ThemeStore.bindShow(ctx, detail.id, next)
                    },
                    height = 30.dp,
                    horizontalPadding = 11.dp,
                )
            }
        }
        // 操作行紧邻节目信息：长简介折叠放在其后，避免首屏主操作被悬浮迷你条 / 底栏盖住。
        if (intro.isNotEmpty()) {
            item(key = "intro", contentType = "intro") {
                Column(Modifier.padding(start = 32.dp, end = 32.dp)) {
                    ExRichShowNotes(
                        html = detail.descriptionHtml.ifBlank { intro },
                        fallback = intro,
                        episodeId = "",
                        send = send,
                        topPadding = 10.dp,
                    )
                }
            }
        }
        if (detail.link.isNotBlank() || detail.supportUrl.isNotBlank()) {
            item(key = "show-links", contentType = "intro") {
                val uri = LocalUriHandler.current
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, start = 32.dp, end = 32.dp)
                        .exHScrollFade(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (detail.link.isNotBlank()) {
                        ExChip(text = "节目网站", onClick = { runCatching { uri.openUri(detail.link) } }, height = 30.dp, horizontalPadding = 11.dp)
                    }
                    if (detail.supportUrl.isNotBlank()) {
                        ExChip(text = "赞助节目", onClick = { runCatching { uri.openUri(detail.supportUrl) } }, height = 30.dp, horizontalPadding = 11.dp)
                    }
                }
            }
        }
        if (detail.totalCount > 0 || state.showQuery.isNotEmpty()) {
            item(key = "search", contentType = "search") {
                ExShowSearchField(
                    query = state.showQuery,
                    onQuery = { send(ExIntent.SetShowQuery(it)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        }
        item(key = "chips", contentType = "chips") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .exHScrollFade(),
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
            itemsIndexed(detail.episodes, key = { _, ep -> ep.id }, contentType = { _, _ -> "episode" }) { idx, ep ->
                Column(Modifier.animateItem()) {
                    val prevSeason = detail.episodes.getOrNull(idx - 1)?.season ?: 0
                    if (ep.season > 0 && ep.season != prevSeason) {
                        ExText(
                            text = "第 ${ep.season} 季",
                            size = 13.sp,
                            weight = FontWeight.SemiBold,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(top = if (idx == 0) 6.dp else 14.dp, bottom = 2.dp),
                        )
                    }
                    ExShowEpisodeRow(ep, send)
                }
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
                        ExStateText(text = "正在加载全部集数", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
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

/** 节目简介：默认折叠 4 行，超出可展开；不加卡片容器与标题。发现页榜单预览与节目详情共用。 */
@Composable
internal fun ExShowIntro(text: String) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    var expanded by remember(text) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Column(
        Modifier
            .padding(top = 10.dp)
            .then(
                if (motionOn) Modifier.animateContentSize(tween(Motion.BASE, easing = Motion.Std))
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ExShowEpisodeRow(
    ep: ExShowEpisode,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    var menu by remember(ep.id) { mutableStateOf(false) }
    Box(modifier) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
                onLongClick = { menu = true },
            )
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
                    if (ep.downloaded) {
                        Spacer(Modifier.width(6.dp))
                        MpIcon(MpIconKind.DownloadCircle, Modifier.size(13.dp), p.onSurfaceVariant)
                    }
                    if (ep.season > 0) {
                        Spacer(Modifier.width(6.dp))
                        ExText("S${ep.season}", size = 11.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint, maxLines = 1)
                    }
                    if (ep.explicit) {
                        Spacer(Modifier.width(5.dp))
                        Box(
                            modifier = Modifier
                                .size(width = 15.dp, height = 13.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(p.onSurfaceVariant.copy(alpha = 0.7f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            ExText("E", size = 8.5.sp, weight = FontWeight.Bold, color = p.surface)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!ep.finished && !ep.partial && !ep.isCurrent) {
                        Box(Modifier.padding(end = 7.dp).size(6.dp).clip(CircleShape).background(p.primary))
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
                }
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
                ExSwapContent(target = playingThis, contentAlignment = Alignment.Center) { isPlaying ->
                    MpIcon(
                        kind = if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                        modifier = Modifier.size(17.dp),
                        tint = if (ep.isCurrent) p.onPrimary else p.onSurface,
                    )
                }
            }
        }
    }
    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        DropdownMenuItem(
            text = { Text(if (ep.finished) "标为未听" else "标为已听") },
            onClick = {
                menu = false
                send(ExIntent.MarkEpisodePlayed(ep.id, !ep.finished))
            },
        )
        DropdownMenuItem(
            text = { Text("下一集播放") },
            onClick = {
                menu = false
                send(ExIntent.AddEpisodeToQueueNext(ep.id))
            },
        )
        DropdownMenuItem(
            text = { Text(if (ep.downloaded) "已下载" else "下载") },
            onClick = {
                menu = false
                send(ExIntent.DownloadEpisode(ep.id))
            },
        )
        DropdownMenuItem(
            text = { Text("分享") },
            onClick = {
                menu = false
                send(ExIntent.ShareEpisode(ep.id))
            },
        )
    }
    }
}

/** 节目页单集搜索框：胶囊底、无边框，清空键仅在有词时出现。 */
@Composable
private fun ExShowSearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(p.onSurface.copy(alpha = if (p.dark) 0.07f else 0.05f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(MpIconKind.Search, Modifier.size(17.dp), p.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                ExText("搜索本节目单集", size = 14.sp, weight = FontWeight.Normal, color = p.onSurfaceFaint, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = p.onSurface, fontSize = 14.sp, fontFamily = ExFontFamily),
                cursorBrush = SolidColor(p.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .exClick(onClick = { onQuery("") }, pressScale = 0.9f, highlight = 0.06f),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
            }
        }
    }
}

/** 按节目设置浮层：置顶、专属倍速、自动下载新单集、新单集通知、队列优先。 */
@Composable
internal fun ShowSettingsSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 4.dp).height(52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText("节目设置", size = 18.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭节目设置",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        @Composable
        fun toggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .exClick(onClick = { onToggle(!checked) }, pressScale = 0.985f, highlight = 0.04f)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(label, size = 15.sp, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Box(
                    Modifier
                        .size(width = 40.dp, height = 24.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (checked) p.primary else p.onSurface.copy(alpha = 0.24f)),
                    contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Box(
                        Modifier
                            .padding(horizontal = 3.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (checked) p.onPrimary else p.onSurfaceVariant)
                    )
                }
            }
        }
        toggleRow("置顶节目", state.showPinned) { send(ExIntent.SetShowPinned(it)) }
        toggleRow("自动下载新单集", state.showAutoDownload) { send(ExIntent.SetShowAutoDownload(it)) }
        toggleRow("新单集通知", state.showNotifyNew) { send(ExIntent.SetShowNotifyNew(it)) }
        toggleRow("入队排到下一集", state.showQueueFirst) { send(ExIntent.SetShowQueueFirst(it)) }
        Spacer(Modifier.height(8.dp))
        ExText("专属倍速", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        val override = state.showSpeedOverride
        Row(
            Modifier.fillMaxWidth().exHScrollFade(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExChip(
                text = "跟随全局",
                onClick = { send(ExIntent.SetShowSpeedOverride(null)) },
                selected = override == null,
                height = 36.dp,
            )
            val presets = listOf(0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f)
            presets.forEach { v ->
                val selected = override != null && kotlin.math.abs(override - v) < 0.001f
                ExChip(
                    text = if (kotlin.math.abs(v - v.toInt()) < 0.001f) "${v.toInt()}×" else "${v}×",
                    onClick = { send(ExIntent.SetShowSpeedOverride(v)) },
                    selected = selected,
                    height = 36.dp,
                    horizontalPadding = 11.dp,
                )
            }
        }
    }
}