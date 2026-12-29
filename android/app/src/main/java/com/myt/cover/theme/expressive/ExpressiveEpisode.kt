package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign

/**
 * 单集详情（对应经典 EpisodeScreen）：首屏是封面锚点 + 节目标题与元信息，主胶囊「播放 / 继续播放 / 暂停」+
 * 「读文字稿」并列；次级动作一行无框图标键（加入队列 / 下载 / 收藏 / 分享 / 视频）；正文先给单集简介，再排章节（四态 + 当前章高亮）、
 * 文字稿前三行（点行进阅读页定位那一句）、广告区间 / Podcasting 2.0 / 本集问答 / 离线语音转写四面板。
 * 留白与字重分层，不加卡片容器与分隔线。
 */
@Composable
fun ExEpisodeView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val d = state.episodeDetail ?: return
    val p = exPalette()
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
            )
        }
        item(key = "hero", contentType = "hero") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                EpisodeHeroCover(
                    d = d,
                    modifier = Modifier
                        .size(104.dp)
                        .semantics { contentDescription = "打开节目：${d.showName}" }
                        .exClick(onClick = { send(ExIntent.OpenShow(d.show.id)) }, pressScale = 0.97f),
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ExText(
                            text = d.showName.uppercase(),
                            size = 14.sp,
                            weight = FontWeight.SemiBold,
                            letterSpacing = 0.4.sp,
                            color = p.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (d.explicit) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(width = 17.dp, height = 15.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(p.onSurfaceVariant.copy(alpha = 0.75f))
                                    .semantics { contentDescription = "含敏感内容" },
                                contentAlignment = Alignment.Center,
                            ) {
                                ExText("E", size = 9.5.sp, weight = FontWeight.Bold, color = p.surface)
                            }
                        }
                    }
                    ExText(
                        text = d.title,
                        size = 25.sp,
                        weight = FontWeight.Bold,
                        maxLines = 4,
                        lineHeight = 31.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    ExText(
                        text = d.meta,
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
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.primary)
                        .exClick(onClick = { send(ExIntent.PlayEpisodeAction(d.id)) }, pressScale = 0.96f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    ExSwapContent(target = d.playing, contentAlignment = Alignment.Center) { isPlaying ->
                        MpIcon(
                            kind = if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                            modifier = Modifier.size(17.dp),
                            tint = p.onPrimary,
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    ExStateText(text = d.playLabel, size = 15.sp, weight = FontWeight.SemiBold, color = p.onPrimary)
                }
                if (state.moduleTranscript) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .exGlass(RoundedCornerShape(50), 24.dp)
                            .exClick(onClick = { send(ExIntent.ReadEpisode(d.id)) }, pressScale = 0.96f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(text = "读文字稿", size = 15.sp, weight = FontWeight.SemiBold, color = p.onSurface)
                    }
                }
            }
        }
        item(key = "secondary", contentType = "secondary") {
            val actions = buildList {
                add(
                    GhostSpec(
                        icon = if (d.inQueue) MpIconKind.Check else MpIconKind.QueueAdd,
                        label = if (d.inQueue) "已在队列" else "加入队列",
                        active = d.inQueue,
                    ) {
                        if (d.inQueue) send(ExIntent.RemoveFromQueue(d.id)) else send(ExIntent.AddEpisodeToQueue(d.id))
                    }
                )
                if (d.hasAudio) {
                    add(GhostSpec(MpIconKind.Play, "下一集播") { send(ExIntent.AddEpisodeToQueueNext(d.id)) })
                }
                add(
                    GhostSpec(
                        icon = if (d.downloaded) MpIconKind.Check else MpIconKind.DownloadCircle,
                        label = d.downloadLabel,
                        active = d.downloaded,
                    ) { send(ExIntent.DownloadEpisode(d.id)) }
                )
                add(
                    GhostSpec(
                        icon = if (d.isFavorite) MpIconKind.StarFilled else MpIconKind.Star,
                        label = if (d.isFavorite) "已收藏" else "收藏",
                        active = d.isFavorite,
                    ) { send(ExIntent.ToggleEpisodeFavorite(d.id)) }
                )
                add(
                    GhostSpec(
                        icon = if (d.isPlayed) MpIconKind.Check else MpIconKind.Clock,
                        label = if (d.isPlayed) "已听" else "标已听",
                        active = d.isPlayed,
                    ) { send(ExIntent.MarkEpisodePlayed(d.id, !d.isPlayed)) }
                )
                if (d.hasAudio && (d.partial || d.isPlayed || d.isCurrent)) {
                    add(GhostSpec(MpIconKind.Play, "从头播放") { send(ExIntent.PlayFromStart(d.id)) })
                }
                add(GhostSpec(MpIconKind.Share, "分享") { send(ExIntent.ShareEpisode(d.id)) })
                if (d.hasVideo && state.moduleVideo) {
                    add(GhostSpec(MpIconKind.Play, "视频") { send(ExIntent.OpenVideo(d.id)) })
                }
            }
            // 动作超过一行时按 4 列折行，不再横向滚动把「分享 / 视频」裁成半个字。
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                actions.chunked(4).forEachIndexed { rowIndex, row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = if (rowIndex == 0) 0.dp else 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        row.forEach { a ->
                            ExGhostAction(
                                icon = a.icon,
                                label = a.label,
                                active = a.active,
                                modifier = Modifier.weight(1f),
                                onClick = a.onClick,
                            )
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (d.link.isNotBlank() || d.showLink.isNotBlank() || d.showSupportUrl.isNotBlank()) {
            item(key = "external-links", contentType = "secondary") {
                val uri = LocalUriHandler.current
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).exHScrollFade(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d.link.isNotBlank()) {
                        ExChip(text = "单集页面", onClick = { runCatching { uri.openUri(d.link) } }, height = 30.dp, horizontalPadding = 11.dp)
                    }
                    if (d.showLink.isNotBlank()) {
                        ExChip(text = "节目网站", onClick = { runCatching { uri.openUri(d.showLink) } }, height = 30.dp, horizontalPadding = 11.dp)
                    }
                    if (d.showSupportUrl.isNotBlank()) {
                        ExChip(text = "赞助节目", onClick = { runCatching { uri.openUri(d.showSupportUrl) } }, height = 30.dp, horizontalPadding = 11.dp)
                    }
                }
            }
        }
        if (d.description.isNotBlank()) {
            item(key = "desc-head", contentType = "section") {
                ExText(
                    text = "单集简介",
                    size = 19.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    modifier = Modifier.padding(top = 20.dp),
                )
            }
            item(key = "desc", contentType = "section") {
                ExRichShowNotes(
                    html = d.descriptionHtml.ifBlank { d.description },
                    fallback = d.description,
                    episodeId = d.id,
                    send = send,
                )
            }
        }
        item(key = "chapters-head", contentType = "section") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExText(
                    text = "章节",
                    size = 19.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    modifier = Modifier.weight(1f),
                )
                when {
                    d.aiBusy -> Unit
                    d.chapterError != null -> {
                        ExChip(
                            text = "重试",
                            onClick = { send(ExIntent.RefreshEpisodeChapters(d.id)) },
                            height = 32.dp,
                            horizontalPadding = 11.dp,
                        )
                        ExChip(
                            text = "AI 生成章节",
                            onClick = { send(ExIntent.GenerateEpisodeChapters(d.id)) },
                            height = 32.dp,
                            horizontalPadding = 11.dp,
                        )
                    }
                    d.chaptersEmptyChecked -> ExLinkText("重新检查", primary = false) {
                        send(ExIntent.RefreshEpisodeChapters(d.id))
                    }
                    d.chapters.isNotEmpty() -> {
                        ExChip(
                            text = if (d.aiOrigin) "恢复 RSS" else "刷新",
                            onClick = { send(ExIntent.RefreshEpisodeChapters(d.id)) },
                            height = 32.dp,
                            horizontalPadding = 11.dp,
                        )
                        ExChip(
                            text = if (d.aiOrigin) "AI 重新生成" else "AI 生成",
                            onClick = { send(ExIntent.GenerateEpisodeChapters(d.id)) },
                            height = 32.dp,
                            horizontalPadding = 11.dp,
                        )
                    }
                }
            }
        }
        if (d.chaptersEmptyChecked) {
            item(key = "chapters-empty", contentType = "section") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText(
                        text = "这一集没有章节",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    ExChip(
                        text = "AI 生成章节",
                        onClick = { send(ExIntent.GenerateEpisodeChapters(d.id)) },
                        horizontalPadding = 12.dp,
                    )
                }
            }
        } else {
            item(key = "chapters-state", contentType = "section") {
                Column(Modifier.padding(top = 6.dp)) {
                    if (d.aiBusy) {
                        ExThinkingText(
                            text = d.chaptersStateText,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            dotSize = 4.5.dp,
                            dotGap = 4.dp,
                        )
                    } else {
                        ExStateText(
                            text = d.chaptersStateText,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                        )
                    }
                    if (d.aiError != null) {
                        ExText(
                            text = "生成章节失败：${d.aiError}",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (d.chapterError != null) {
                        ExText(
                            text = "章节加载失败：${d.chapterError}",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            itemsIndexed(
                items = d.chapters,
                key = { i, _ -> "ch-$i" },
                contentType = { _, _ -> "chapter" },
            ) { _, ch ->
                val loader = LocalExpressiveArtwork.current
                val uri = LocalUriHandler.current
                Row(
                    modifier = Modifier
                        .then(exAnimateItem())
                        .fillMaxWidth()
                        .exClick(
                            onClick = { send(ExIntent.PlayChapter(d.id, ch.startSec)) },
                            pressScale = 0.99f,
                            highlight = 0.04f,
                        )
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (ch.img.isNotBlank()) {
                        val art by produceState<ImageBitmap?>(initialValue = null, key1 = ch.img) {
                            value = runCatching { loader.load(ch.img) }.getOrNull()
                        }
                        if (art != null) {
                            Image(
                                bitmap = art!!,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)),
                            )
                        } else {
                            ExText(
                                text = "${ch.index}",
                                size = 12.5.sp,
                                weight = FontWeight.Bold,
                                color = if (ch.active) p.primary else p.onSurfaceVariant,
                                modifier = Modifier.width(22.dp),
                            )
                        }
                    } else {
                        ExText(
                            text = "${ch.index}",
                            size = 12.5.sp,
                            weight = FontWeight.Bold,
                            color = if (ch.active) p.primary else p.onSurfaceVariant,
                            modifier = Modifier.width(22.dp),
                        )
                    }
                    ExText(
                        text = ch.title,
                        size = 15.sp,
                        weight = if (ch.active) FontWeight.Bold else FontWeight.Normal,
                        color = if (ch.active) p.primary else p.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    ExText(
                        text = ch.clock,
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                    )
                    if (ch.url.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .exClick(onClick = { runCatching { uri.openUri(ch.url) } }, pressScale = 0.92f, highlight = 0.06f)
                                .padding(5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MpIcon(MpIconKind.Share, Modifier.size(14.dp), p.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (state.moduleTranscript && d.lines.isNotEmpty()) {
            item(key = "transcript-head", contentType = "section") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExText(
                        text = "文字稿",
                        size = 19.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.weight(1f),
                    )
                    ExLinkText("读全文", primary = true) { send(ExIntent.ReadEpisode(d.id)) }
                }
            }
            itemsIndexed(
                items = d.lines,
                key = { i, _ -> "line-$i" },
                contentType = { _, _ -> "line" },
            ) { _, line ->
                Column(
                    modifier = Modifier
                        .then(exAnimateItem())
                        .fillMaxWidth()
                        .exClick(
                            onClick = { send(ExIntent.ReadEpisode(d.id, line.startSec)) },
                            pressScale = 0.99f,
                            highlight = 0.04f,
                        )
                        .padding(vertical = 8.dp),
                ) {
                    ExText(
                        text = line.en,
                        size = 15.sp,
                        lineHeight = 22.sp,
                        maxLines = 6,
                    )
                    if (d.bilingual && line.zh.isNotBlank()) {
                        ExText(
                            text = line.zh,
                            size = 12.5.sp,
                            lineHeight = 19.sp,
                            color = p.onSurfaceVariant,
                            maxLines = 4,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
        }
        // ---- 正文四面板（与经典 EpisodeScreen 同序：广告区间 → Podcasting 2.0 → 本集问答 → 离线语音转写）----
        val panels = state.episodePanels
        if (panels?.ad != null) {
            item(key = "ad-panel", contentType = "panel") { ExAdPanelItem(panels.ad, d.id, send) }
        }
        if (panels?.extras != null) {
            item(key = "extras-panel", contentType = "panel") { ExExtrasItem(panels.extras, send) }
        }
        if (panels?.ask != null) {
            item(key = "ask-panel", contentType = "panel") { ExAskPanelItem(panels.ask, d.id, send) }
        }
        if (panels?.asr != null) {
            item(key = "asr-panel", contentType = "panel") { ExAsrPanelItem(panels.asr, d.id, send) }
        }
        }
}

/** 单集简介正文：默认折叠 6 行，超出时给「展开 / 收起」；不加卡片容器。 */
@Composable
private fun ExSynopsis(text: String) {
    val p = exPalette()
    var expanded by remember(text) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Column(Modifier.padding(top = 8.dp)) {
        Text(
            text = text,
            color = p.onSurfaceVariant,
            fontSize = 14.5.sp,
            lineHeight = 23.sp,
            fontFamily = ExFontFamily,
            maxLines = if (expanded) Int.MAX_VALUE else 6,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
            modifier = Modifier.fillMaxWidth(),
        )
        if (overflow || expanded) {
            ExLinkText(if (expanded) "收起" else "展开", primary = false) { expanded = !expanded }
        }
    }
}

/** 无框次级动作：图标 19 + 标签 11.5sp；激活态用主色。 */
private data class GhostSpec(
    val icon: MpIconKind,
    val label: String,
    val active: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun ExGhostAction(
    icon: MpIconKind,
    label: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val tint by animateColorAsState(
        targetValue = if (active) p.primary else p.onSurfaceVariant,
        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "ghostActionTint",
    )
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onClick, pressScale = 0.94f)
            .semantics { contentDescription = label }
            .padding(horizontal = 2.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MpIcon(kind = icon, modifier = Modifier.size(19.dp), tint = tint)
        ExText(
            text = label,
            size = 11.sp,
            weight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** 文字动作键：无容器，靠字重与主色分主次；热区靠内边距撑到 36dp 高。 */
@Composable
private fun ExLinkText(label: String, primary: Boolean, onClick: () -> Unit) {
    val p = exPalette()
    ExText(
        text = label,
        size = 13.sp,
        weight = FontWeight.SemiBold,
        color = if (primary) p.primary else p.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .exClick(onClick = onClick, pressScale = 0.94f)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    )
}

/** 单集专属封面：优先 episode.artworkUrl，缺失 / 加载失败回退节目封面。 */
@Composable
private fun EpisodeHeroCover(d: ExEpisodeDetail, modifier: Modifier = Modifier) {
    val loader = LocalExpressiveArtwork.current
    val url = d.artworkUrl
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = url) {
        value = if (url.isBlank()) null else runCatching { loader.load(url) }.getOrNull()
    }
    val bitmap = art
    if (url.isNotBlank() && bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "打开节目：${d.showName}",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(4.dp)),
        )
    } else {
        ExCover(
            show = d.show,
            modifier = modifier,
            shape = RoundedCornerShape(4.dp),
            monoSize = 28.sp,
        )
    }
}