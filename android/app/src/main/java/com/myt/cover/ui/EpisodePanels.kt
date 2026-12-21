package com.myt.cover.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.PodcastExtras
import com.myt.cover.reader.SkipLevel

/** 面板外壳：与单集页/阅读页的玻璃卡片同一套 Tokens，不写裸色值。 */
@Composable
private fun PanelCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 7.dp)
            .surfaceCard(RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        content()
    }
}

@Composable
private fun PanelHead(title: String, sub: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            color = Tokens.T1,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = sub,
            color = Tokens.T3,
            fontSize = 11.sp,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 单集页顶部「广告区间」面板（对齐 gpui-probe `src/player/adspanel.rs`）：
 * 只有加载到文字稿才渲染；每段可「跳过」「听开头」「忽略」，支持手动标记与自动跳过开关。
 * 文本启发式为底；配置 Gemini 后可做「AI 语义扫描」，结果合并进同一列表并标明 AI。
 */
@Composable
fun AdRangesPanel(vm: AppViewModel, ep: Episode, lines: List<TranscriptLine>, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    // 广告扫描是 O(文字稿行数) 的正则/启发式计算，只在输入变化时重算，不随重组重跑。
    val ranges = remember(ep.id, lines, vm.adEdits, vm.aiAdRanges[ep.id]) {
        vm.adRangesForLines(lines, ep.id)
    }
    val aiCount = ranges.count { it.ai }
    val aiBusy = vm.aiAdsBusy(ep.id)
    val aiError = vm.aiAdsError(ep.id)
    val aiHasResult = vm.aiAdRanges.containsKey(ep.id)
    val sub = when {
        aiBusy -> "Gemini 正在分析上下文…"
        ranges.isEmpty() -> if (aiHasResult) "AI 已扫描 · 未发现广告段" else "没找到明显的广告段 · 文本启发式"
        aiCount > 0 -> "疑似 ${ranges.size} 段 · 规则 + AI（$aiCount 段含 AI）"
        else -> "疑似 ${ranges.size} 段 · 文本启发式"
    }
    val hasAudio = ep.hasAudio
    PanelCard(modifier) {
        PanelHead(title = "广告区间", sub = sub)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                text = if (vm.skipAds) "自动跳过 · 开" else "自动跳过 · 关",
                selected = vm.skipAds,
                onClick = { vm.toggleAdAutoSkip() },
            )
            FilterChip(
                text = "级别：${vm.skipLevel.label}",
                selected = false,
                onClick = {
                    val next = when (vm.skipLevel) {
                        SkipLevel.Ads -> SkipLevel.AdsPromo
                        SkipLevel.AdsPromo -> SkipLevel.All
                        SkipLevel.All -> SkipLevel.Ads
                    }
                    vm.applySkipLevel(next)
                },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryPill(
                text = when {
                    aiBusy -> "AI 扫描中…"
                    aiHasResult -> "AI 重新扫描"
                    else -> "AI 语义扫描"
                },
                primary = false,
                height = 30.dp,
                fontSize = 11.sp,
                enabled = !aiBusy,
                onClick = { vm.scanAdsWithAi(ep.id) },
            )
            Text(
                text = when {
                    !vm.aiConfigured -> "需先在 设置 → AI 接口 配置 Gemini"
                    aiBusy -> "只上传本集带时间戳文字稿，不上传音频"
                    aiHasResult -> "已合并 AI 结果；可再次扫描覆盖"
                    else -> "让 Gemini 结合上下文补找规则漏掉的广告/推广"
                },
                color = Tokens.T3,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
            )
        }
        if (aiError != null) {
            Spacer(Modifier.height(6.dp))
            GlassNote("AI 扫描失败：$aiError")
        }
        if (ranges.isEmpty()) {
            Text(
                text = "文字稿里没有出现「sponsored by / 本节目由…赞助」这类明确句式。规则宁可漏，不误杀；可点上方「AI 语义扫描」结合上下文补找，也可以在播放时手动标记。",
                color = Tokens.T3,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            ranges.forEachIndexed { index, r ->
                AdRangeRow(
                    range = r,
                    enabled = hasAudio,
                    onSkip = { vm.adSkipRange(ep.id, index) },
                    onJump = { vm.adJumpRange(ep.id, index) },
                    onRemove = { vm.adRemoveRange(ep.id, index) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val mark = vm.adMark?.takeIf { it.first == ep.id }
            if (mark == null) {
                PrimaryPill(
                    text = "从当前时间标记广告",
                    primary = false,
                    height = 32.dp,
                    fontSize = 12.sp,
                    onClick = { vm.adMarkBegin() },
                )
            } else {
                Text(
                    text = "起点 ${formatClock(mark.second.toLong())}",
                    color = Tokens.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                PrimaryPill(
                    text = "到此为止",
                    height = 32.dp,
                    fontSize = 12.sp,
                    onClick = { vm.adMarkFinish() },
                )
                PrimaryPill(
                    text = "取消",
                    primary = false,
                    height = 32.dp,
                    fontSize = 12.sp,
                    onClick = { vm.adMarkCancel() },
                )
            }
        }
        Text(
            text = "文本规则：sponsored by / 本节目由…赞助 / 优惠码 等命中广告，subscribe / patreon / 周边 等命中自我推广，开场客套命中寒暄；AI 语义扫描结果合并到同一列表并标「AI」，同样可跳过或忽略；自动跳过只在播放本集时生效。",
            color = Tokens.T4,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun AdRangeRow(
    range: AdRange,
    enabled: Boolean,
    onSkip: () -> Unit,
    onJump: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 9.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Tokens.A06)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${formatClock(range.start.toLong())}–${formatClock(range.end.toLong())}",
                color = Tokens.T1,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = AdScan.tagLabel(range.tagName()) + (if (range.ai) " · AI" else "") + if (range.strong) " · 强" else "",
                color = Tokens.Accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .iconDescription("移除区间")
                    .cleanClick(onClick = onRemove)
                    .clip(CircleShape)
                    .background(Tokens.A10),
                contentAlignment = Alignment.Center,
            ) {
                MpIcon(MpIconKind.Close, Modifier.size(12.dp), Tokens.T2)
            }
        }
        Text(
            text = range.why,
            color = Tokens.T2,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrimaryPill(
                text = "跳过这段",
                height = 30.dp,
                fontSize = 11.sp,
                enabled = enabled,
                onClick = onSkip,
            )
            PrimaryPill(
                text = "听开头",
                primary = false,
                height = 30.dp,
                fontSize = 11.sp,
                enabled = enabled,
                onClick = onJump,
            )
            Text(
                text = "忽略",
                color = Tokens.T3,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .cleanClick(onClick = onRemove)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * 单集页「本集问答」面板（对齐 gpui-probe `src/player/askpanel.rs` + `src/app/ask.rs`）。
 * 输入 350ms 防抖，本地检索命中原话；配置 Gemini 后可把命中片段交给模型生成带 [m:ss] 引用的回答。
 */
@Composable
fun AskPanel(vm: AppViewModel, ep: Episode, lines: List<TranscriptLine>, modifier: Modifier = Modifier) {
    val episodeId = ep.id
    LaunchedEffect(episodeId) { vm.resetAsk(episodeId) }
    val query = if (vm.askEpisodeId == episodeId) vm.askQuery else ""
    val searched = vm.askEpisodeId == episodeId && vm.askSearched
    val hits = if (vm.askEpisodeId == episodeId) vm.askHits else emptyList()
    val ai = vm.aiAnswer?.takeIf { it.episodeId == episodeId }
    PanelCard(modifier) {
        PanelHead(
            title = "本集问答",
            sub = if (vm.aiConfigured) "本地检索原话 · Gemini 可生成回答" else "本地检索原话 · 未配置 AI 接口",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 9.dp)
                .height(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Tokens.A10)
                .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(
                        text = "问这一集，例如：提到了什么工具？",
                        color = Tokens.T3,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { vm.onAskQueryChange(episodeId, it) },
                    singleLine = true,
                    textStyle = TextStyle(color = Tokens.T1, fontSize = 13.sp),
                    cursorBrush = SolidColor(Tokens.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Box(
                    modifier = Modifier.size(24.dp).iconDescription("清除提问").cleanClick { vm.onAskQueryChange(episodeId, "") },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Close, Modifier.size(12.dp), Tokens.T2)
                }
            }
            Spacer(Modifier.width(6.dp))
            PrimaryPill(
                text = "检索原话",
                height = 28.dp,
                fontSize = 11.sp,
                onClick = { vm.askSearchNow(episodeId) },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrimaryPill(
                text = if (ai?.loading == true) "AI 回答中…" else "AI 回答",
                primary = false,
                height = 30.dp,
                fontSize = 11.sp,
                enabled = ai?.loading != true,
                onClick = { vm.askAiNow(episodeId, lines) },
            )
            Text(
                text = when {
                    !vm.aiConfigured -> "需先在 设置 → AI 接口 配置 Gemini"
                    lines.isEmpty() -> "等文字稿加载完成可用"
                    query.isBlank() -> "先输入问题，再把命中片段交给 Gemini"
                    else -> "只上传命中原话片段，回答会带 [m:ss] 引用"
                },
                color = Tokens.T3,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.weight(1f),
            )
        }
        if (ai != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Tokens.A06)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "AI 回答 · ${ai.question.take(28)}",
                    color = Tokens.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    ai.loading -> Text(
                        text = "Gemini 正在根据命中片段组织回答…",
                        color = Tokens.T3,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    ai.error.isNotBlank() -> Text(
                        text = "AI 回答失败：${ai.error}",
                        color = Tokens.T2,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    else -> {
                        Text(
                            text = ai.answer,
                            color = Tokens.T1,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        val citations = remember(ai.answer) {
                            EpisodeAsk.splitCitations(ai.answer)
                                .mapNotNull { (label, sec) -> sec?.let { label to it } }
                                .distinctBy { it.first }
                                .take(6)
                        }
                        if (citations.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "引用",
                                    color = Tokens.T3,
                                    fontSize = 11.sp,
                                )
                                citations.forEach { (label, sec) ->
                                    PrimaryPill(
                                        text = "跳到 $label",
                                        primary = false,
                                        height = 28.dp,
                                        fontSize = 11.sp,
                                        onClick = { vm.askJump(episodeId, sec) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        when {
            lines.isEmpty() -> {
                Text(
                    text = "这一集还没有加载文字稿。先点「▶ 播放单集」，等字幕出来再问。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 9.dp),
                )
            }
            !searched -> {
                Text(
                    text = "本地检索不调用 AI：直接在本集文字稿里搜相关原话，点命中行跳到对应时间；配置 Gemini 后可点「AI 回答」生成带时间引用的回答。",
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 9.dp),
                )
            }
            hits.isEmpty() -> {
                Text(
                    text = if (EpisodeAsk.hasCjk(query)) {
                        "没有找到相关原话。中文检索只覆盖带中文译文的集；也可以换英文关键词试试。"
                    } else {
                        "没有找到相关原话。换个更短的说法试试。"
                    },
                    color = Tokens.T3,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 9.dp),
                )
            }
            else -> {
                Text(
                    text = "命中 ${hits.size} 条原话（最多展示 ${EpisodeAsk.HIT_ROWS} 条）· 点击跳转",
                    color = Tokens.T3,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 9.dp, bottom = 2.dp),
                )
                hits.forEach { hit ->
                    val marked = remember(hit.text, query) {
                        buildAnnotatedString {
                        val ranges = EpisodeAsk.highlightRanges(hit.text, query)
                        var cursor = 0
                        ranges.forEach { r ->
                            if (r.first > cursor) append(hit.text.substring(cursor, r.first))
                            val end = (r.last + 1).coerceAtMost(hit.text.length)
                            if (end > r.first) {
                                withStyle(
                                    SpanStyle(
                                        color = Tokens.Accent,
                                        fontWeight = FontWeight.Bold,
                                        background = Tokens.Accent.copy(alpha = 0.18f),
                                    )
                                ) { append(hit.text.substring(r.first, end)) }
                                cursor = end
                            }
                        }
                        if (cursor < hit.text.length) append(hit.text.substring(cursor))
                        }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .cleanClick { vm.askJump(episodeId, hit.start) }
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Tokens.A06)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = EpisodeAsk.clockLabel(hit.start),
                                color = Tokens.Accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "跳到 ${EpisodeAsk.clockLabel(hit.start)}",
                                color = Tokens.T3,
                                fontSize = 10.sp,
                            )
                        }
                        Text(
                            text = marked,
                            color = Tokens.T1,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        if (hit.zh.isNotBlank()) {
                            Text(
                                text = hit.zh,
                                color = Tokens.T2,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = "本地命中行可点击跳转；「AI 回答」只基于上方命中的原话片段作答，不会用片段外的知识补全。",
                    color = Tokens.T4,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** 复制到系统剪贴板（无第三方依赖）。 */
private fun copyPlain(context: Context, label: String, text: String): Boolean {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
    return runCatching {
        manager.setPrimaryClip(ClipData.newPlainText(label, text))
        true
    }.getOrDefault(false)
}

/**
 * Podcasting 2.0 扩展面板（对齐 gpui-probe `src/player/p20panel.rs`）：
 * 有 `podcast:person` 出「谁在这集里」，有 `podcast:alternateEnclosure` 出「这一集的其他音源」；
 * 两者都为空时整块不渲染。数据只来自 RSS 解析，不伪造人物或音源。
 */
@Composable
fun PodcastExtrasPanel(vm: AppViewModel, ep: Episode, modifier: Modifier = Modifier) {
    if (ep.persons.isEmpty() && ep.alternates.isEmpty()) return
    val context = LocalContext.current
    PanelCard(modifier) {
        if (ep.persons.isNotEmpty()) {
            PanelHead(title = "谁在这集里", sub = "${ep.persons.size} 位 · 来自 RSS podcast:person")
            ep.persons.forEach { person ->
                val sub = PodcastExtras.personSubtitle(person.role, person.group)
                Column(Modifier.padding(top = 7.dp)) {
                    Text(
                        text = person.name.ifBlank { "未具名" },
                        color = Tokens.T1,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (sub.isNotBlank()) {
                        Text(
                            text = sub,
                            color = Tokens.T3,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
            }
        }
        if (ep.alternates.isNotEmpty()) {
            if (ep.persons.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 11.dp)
                        .height(1.dp)
                        .background(Tokens.A06)
                )
            }
            PanelHead(
                title = "这一集的其他音源",
                sub = "${ep.alternates.size} 个 · 来自 RSS podcast:alternateEnclosure",
            )
            ep.alternates.forEach { alt ->
                val title = PodcastExtras.alternateTitle(alt)
                val bytes = PodcastExtras.formatAltBytes(alt.bytes)
                val meta = buildList {
                    add(if (alt.video) "视频" else "音频")
                    if (alt.kind.isNotBlank()) add(alt.kind)
                    if (bytes.isNotBlank()) add(bytes)
                }.joinToString(" · ")
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Tokens.T1,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = meta,
                            color = Tokens.T3,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    PrimaryPill(
                        text = "复制直链",
                        primary = false,
                        height = 30.dp,
                        fontSize = 11.sp,
                        onClick = {
                            if (alt.uri.isBlank()) {
                                vm.toast("这个音源没有直链地址")
                            } else {
                                val ok = copyPlain(context, "音源直链", alt.uri)
                                vm.toast(if (ok) "已复制直链" else "复制失败：剪贴板不可用")
                            }
                        },
                    )
                }
            }
        }
    }
}

/**
 * 精听四步面板（对齐 gpui-probe `src/player/intensive.rs`）：
 * 盲听 / 看稿 / 跟读 / 复述，进度按集存本机；第 4 步保存为复述笔记。
 */
@Composable
fun IntensivePanel(vm: AppViewModel, episodeId: String, lines: List<TranscriptLine>, modifier: Modifier = Modifier) {
    val steps = vm.intensiveStepsFor(episodeId)
    val done = com.myt.cover.reader.Intensive.doneCount(steps)
    val hint = com.myt.cover.reader.Intensive.hint(steps)
    val episodeNotes = remember(vm.notes, episodeId) { vm.notes.count { it.episodeId == episodeId } }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .surfaceCard(RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "精听四步",
                color = Tokens.T1,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$done/4",
                color = Tokens.Accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            if (episodeNotes > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "本集笔记 $episodeNotes 条",
                    color = Tokens.T3,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            PrimaryPill(
                text = "重来",
                primary = false,
                height = 28.dp,
                fontSize = 11.sp,
                onClick = { vm.resetIntensive(episodeId) },
            )
            Spacer(Modifier.width(6.dp))
            PrimaryPill(
                text = "收起",
                primary = false,
                height = 28.dp,
                fontSize = 11.sp,
                onClick = { vm.collapseIntensive() },
            )
        }
        Text(
            text = if (lines.isEmpty()) "文字稿还没加载出来；加载后四步提示与复读才会生效。" else hint,
            color = Tokens.T2,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.myt.cover.reader.Intensive.NAMES.forEachIndexed { index, name ->
                FilterChip(
                    text = "${index + 1} $name",
                    selected = steps.getOrNull(index) == true,
                    height = 30.dp,
                    onClick = { vm.intensiveStep(episodeId, index) },
                )
            }
        }
        if (steps.getOrNull(3) == true) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Tokens.A10)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (vm.intensiveNote.isEmpty()) {
                        Text(
                            text = "用一句话复述这一句的意思…",
                            color = Tokens.T3,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = vm.intensiveNote,
                        onValueChange = { vm.updateIntensiveNote(it) },
                        singleLine = true,
                        textStyle = TextStyle(color = Tokens.T1, fontSize = 12.sp),
                        cursorBrush = SolidColor(Tokens.Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PrimaryPill(
                    text = "存为笔记",
                    height = 36.dp,
                    fontSize = 12.sp,
                    onClick = { vm.saveIntensiveNote(episodeId) },
                )
            }
        }
    }
}

/** 阅读页/单集页共用：显示当前复读循环状态的一行提示。 */
@Composable
fun RepeatStatusRow(vm: AppViewModel, modifier: Modifier = Modifier) {
    val loop = vm.repeatLoop ?: return
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "复读中 ${formatClock(loop.startSec.toLong())}–${formatClock(loop.endSec.toLong())} · 剩 ${loop.left} 遍",
            color = Tokens.Accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        PrimaryPill(
            text = "停止复读",
            primary = false,
            height = 26.dp,
            fontSize = 11.sp,
            onClick = { vm.stopRepeat() },
        )
    }
}
