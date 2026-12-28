package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 单集详情正文四面板（对应经典 EpisodePanels / AsrUi）：广告区间、Podcasting 2.0 扩展、本集问答、离线语音转写。
 * 只用留白、字号字重与轻微色差分层，不加卡片描边与分隔线。
 */

private data class AskResultState(
    val noLines: Boolean,
    val idle: Boolean,
    val empty: Boolean,
)

/** 区块标题：19sp ExtraBold + 可选右侧状态小字。 */
@Composable
private fun PanelHead(title: String, state: String? = null, thinking: Boolean = false) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExText(
            text = title,
            size = 18.sp,
            weight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (!state.isNullOrBlank()) {
            if (thinking) {
                ExThinkingText(
                    text = state,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
                    dotSize = 4.5.dp,
                    dotGap = 4.dp,
                )
            } else {
                ExStateText(
                    text = state,
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                )
            }
        }
    }
}

/** 4dp 细进度条（主色填充）。 */
@Composable
private fun PanelBar(fraction: Float) {
    val p = exPalette()
    val shown by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = if (LocalExpressiveMotion.current) {
            tween(Motion.CONTROL, easing = Motion.Std)
        } else {
            snap()
        },
        label = "panelBarFraction",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(50))
            .background(p.onSurface.copy(alpha = 0.12f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(shown)
                .fillMaxHeight()
                .background(p.primary)
        )
    }
}

/** 次级文字动作：无容器，靠字重与色阶分主次。 */
@Composable
private fun PanelLinkText(label: String, tint: Color, onClick: () -> Unit) {
    ExText(
        text = label,
        size = 12.5.sp,
        weight = FontWeight.SemiBold,
        color = tint,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .minimumInteractiveComponentSize()
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.05f)
            .padding(horizontal = 8.dp, vertical = 7.dp),
    )
}

/* ------------------------------------------------------------------ 广告区间 */

/** 广告区间：自动跳过 / 级别 / AI 语义扫描 / 疑似区间（跳过这段 · 听开头 · 忽略）/ 从当前时间手动标记。 */
@Composable
internal fun ExAdPanelItem(ad: ExAdPanel, episodeId: String, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val stateText = when {
        ad.aiBusy -> "正在用 AI 分析…"
        ad.ranges.isEmpty() -> if (ad.aiHasResult) "AI 未发现广告段" else "未发现广告段"
        ad.ranges.any { it.ai } -> "疑似 ${ad.ranges.size} 段 · 含 AI"
        else -> "疑似 ${ad.ranges.size} 段"
    }
    val aiLabel = when {
        ad.aiBusy -> "AI 扫描中…"
        ad.aiHasResult -> "AI 重新扫描"
        else -> "AI 语义扫描"
    }
    Column(Modifier.fillMaxWidth()) {
        PanelHead("广告区间", stateText, thinking = ad.aiBusy)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExChip(
                text = if (ad.autoSkip) "自动跳过 · 开" else "自动跳过 · 关",
                onClick = { send(ExIntent.ToggleAdAutoSkip) },
                selected = ad.autoSkip,
            )
            ExChip(
                text = "级别：${ad.levelLabel}",
                onClick = { send(ExIntent.CycleAdSkipLevel) },
            )
            ExChip(
                text = aiLabel,
                onClick = { if (!ad.aiBusy) send(ExIntent.AdScanWithAi(episodeId)) },
            )
        }
        if (!ad.aiConfigured) {
            ExText(
                text = "需先配置 Gemini",
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (ad.aiError != null) {
            ExText(
                text = "AI 扫描失败：${ad.aiError}",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 2,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        val rangesBody: @Composable (Boolean) -> Unit = { empty ->
            if (empty) {
                ExText(
                    text = "未发现明显广告",
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 10.dp),
                )
            } else {
                Column(Modifier.fillMaxWidth()) {
                    ad.ranges.forEachIndexed { index, r ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(p.onSurface.copy(alpha = 0.05f))
                                .padding(start = 13.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ExText(
                                    text = "${ExFormat.chapterClock(r.startSec)}–${ExFormat.chapterClock(r.endSec)}",
                                    size = 12.5.sp,
                                    weight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(8.dp))
                                ExText(
                                    text = r.tagLabel + (if (r.ai) " · AI" else "") + (if (r.strong) " · 强" else ""),
                                    size = 11.5.sp,
                                    weight = FontWeight.SemiBold,
                                    color = p.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .exClick(onClick = { send(ExIntent.AdRemoveRange(episodeId, index)) }, pressScale = 0.90f, highlight = 0.05f)
                                        .semantics { contentDescription = "移除区间" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
                                }
                            }
                            ExText(
                                text = r.why,
                                size = 12.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                lineHeight = 17.sp,
                                maxLines = 2,
                                modifier = Modifier.padding(top = 3.dp, end = 7.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ExChip(
                                    text = "跳过这段",
                                    onClick = { if (ad.enabled) send(ExIntent.AdSkipRange(episodeId, index)) },
                                    height = 32.dp,
                                    horizontalPadding = 12.dp,
                                )
                                ExChip(
                                    text = "听开头",
                                    onClick = { if (ad.enabled) send(ExIntent.AdJumpRange(episodeId, index)) },
                                    height = 32.dp,
                                    horizontalPadding = 12.dp,
                                )
                                Box(Modifier.weight(1f))
                                PanelLinkText("忽略", p.onSurfaceFaint) { send(ExIntent.AdRemoveRange(episodeId, index)) }
                            }
                        }
                    }
                }
            }
        }
        if (motionOn) {
            AnimatedContent(
                targetState = ad.ranges.isEmpty(),
                transitionSpec = {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exAdRanges",
            ) { empty -> rangesBody(empty) }
        } else {
            rangesBody(ad.ranges.isEmpty())
        }
        val markBody: @Composable (Int?) -> Unit = { mark ->
            if (mark == null) {
                ExChip(
                    text = "从当前时间标记广告",
                    onClick = { send(ExIntent.AdMarkBegin) },
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExText(
                        text = "起点 ${ExFormat.chapterClock(mark)}",
                        size = 12.5.sp,
                        weight = FontWeight.Bold,
                        color = p.primary,
                        modifier = Modifier.weight(1f),
                    )
                    ExChip(text = "到此为止", onClick = { send(ExIntent.AdMarkFinish) }, height = 32.dp, horizontalPadding = 12.dp)
                    ExChip(text = "取消", onClick = { send(ExIntent.AdMarkCancel) }, height = 32.dp, horizontalPadding = 12.dp)
                }
            }
        }
        if (motionOn) {
            AnimatedContent(
                targetState = ad.markStartSec,
                transitionSpec = {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exAdMark",
            ) { mark -> markBody(mark) }
        } else {
            markBody(ad.markStartSec)
        }
    }
}

/* ------------------------------------------------------------------ Podcasting 2.0 */

/** 谁在这集里 / 这一集的其他音源；两者都空不渲染（由 [ExExtras] 为空表达）。 */
@Composable
internal fun ExExtrasItem(extras: ExExtras, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth()) {
        if (extras.persons.isNotEmpty()) {
            PanelHead("谁在这集里", "${extras.persons.size} 位")
            extras.persons.forEach { person ->
                Column(Modifier.padding(top = 10.dp)) {
                    ExText(text = person.name, size = 14.5.sp, weight = FontWeight.SemiBold)
                    if (person.sub.isNotBlank()) {
                        ExText(
                            text = person.sub,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
        if (extras.alternates.isNotEmpty()) {
            PanelHead("这一集的其他音源", "${extras.alternates.size} 个")
            extras.alternates.forEach { alt ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText(text = alt.title, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 20.sp)
                        ExText(
                            text = alt.meta,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    ExChip(
                        text = "复制直链",
                        onClick = {
                            val ok = alt.uri.isNotBlank() && runCatching {
                                clipboard.setText(AnnotatedString(alt.uri))
                                true
                            }.getOrDefault(false)
                            send(ExIntent.CopyAlternateLink(alt.uri, ok))
                        },
                        height = 32.dp,
                        horizontalPadding = 12.dp,
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ 本集问答 */

/** 本集问答：输入框 + 检索原话 + AI 回答（引用可跳）+ 本地命中（高亮词，点行跳到原话）。 */
@Composable
internal fun ExAskPanelItem(ask: ExAskPanel, episodeId: String, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    Column(Modifier.fillMaxWidth()) {
        PanelHead("本集问答")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(46.dp)
                .exGlass(RoundedCornerShape(20.dp), 20.dp)
                .padding(start = 16.dp, end = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (ask.query.isEmpty()) {
                    ExText("问这一集", size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
                BasicTextField(
                    value = ask.query,
                    onValueChange = { send(ExIntent.AskQueryChange(episodeId, it)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "问这一集" },
                )
            }
            AnimatedVisibility(
                visible = ask.query.isNotEmpty(),
                enter = if (motionOn) {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                        scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.7f)
                } else {
                    EnterTransition.None
                },
                exit = if (motionOn) {
                    fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                        scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.7f)
                } else {
                    ExitTransition.None
                },
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .exClick(onClick = { send(ExIntent.AskQueryChange(episodeId, "")) }, pressScale = 0.90f, highlight = 0.05f)
                        .semantics { contentDescription = "清除提问" },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(MpIconKind.Close, Modifier.size(14.dp), p.onSurfaceVariant)
                }
            }
            ExChip(
                text = "检索原话",
                onClick = { send(ExIntent.AskSearchNow(episodeId)) },
                horizontalPadding = 13.dp,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val aiLoading = ask.ai?.loading == true
            ExChip(
                text = if (aiLoading) "AI 回答中…" else "AI 回答",
                onClick = { if (!aiLoading) send(ExIntent.AskAiNow(episodeId)) },
            )
            val hint = when {
                !ask.aiConfigured -> "需先配置 Gemini"
                !ask.hasLines -> "文字稿加载后可用"
                else -> null
            }
            if (hint != null) {
                ExText(text = hint, size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
            }
        }
        val ai = ask.ai
        if (ai != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                ExText(
                    text = "AI 回答 · ${ai.question.take(28)}",
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    color = p.primary,
                    letterSpacing = 0.3.sp,
                )
                when {
                    ai.loading -> ExThinkingText(
                        text = "正在组织回答…",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    ai.error.isNotBlank() -> ExText(
                        text = "AI 回答失败：${ai.error}",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        lineHeight = 19.sp,
                        maxLines = 4,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    else -> {
                        ExText(
                            text = ai.answer,
                            size = 14.sp,
                            lineHeight = 22.sp,
                            maxLines = 12,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (ai.citations.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ExText("引用", size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                                ai.citations.forEach { c ->
                                    ExChip(
                                        text = "跳到 ${c.label}",
                                        onClick = { send(ExIntent.AskJump(episodeId, c.sec)) },
                                        height = 30.dp,
                                        horizontalPadding = 11.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        val resultState = AskResultState(
            noLines = !ask.hasLines,
            idle = !ask.searched,
            empty = ask.hits.isEmpty(),
        )
        val resultBody: @Composable (AskResultState) -> Unit = { result ->
            when {
                result.noLines -> ExText(
                    text = "文字稿尚未加载",
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 10.dp),
                )
                result.idle -> Unit
                result.empty -> ExText(
                    text = "没有找到相关原话",
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 10.dp),
                )
                else -> {
                    ExText(
                        text = "命中 ${ask.hits.size} 条",
                        size = 12.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                    )
                    ask.hits.forEach { hit ->
                        val marked = remember(hit.text, ask.query) { markAskHit(hit.text, ask.query, p.primary) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(p.onSurface.copy(alpha = 0.05f))
                                .exClick(onClick = { send(ExIntent.AskJump(episodeId, hit.startSec)) }, pressScale = 0.985f, highlight = 0.04f)
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                        ) {
                            ExText(text = hit.clock, size = 11.5.sp, weight = FontWeight.Bold, color = p.primary)
                            Text(
                                text = marked,
                                color = p.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = ExFontFamily,
                                lineHeight = 21.sp,
                                maxLines = 3,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                            if (hit.zh.isNotBlank()) {
                                ExText(
                                    text = hit.zh,
                                    size = 12.sp,
                                    weight = FontWeight.Medium,
                                    color = p.onSurfaceVariant,
                                    lineHeight = 18.sp,
                                    maxLines = 2,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (motionOn) {
            AnimatedContent(
                targetState = resultState,
                transitionSpec = {
                    fadeIn(tween(Motion.BASE, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exAskResult",
            ) { result -> resultBody(result) }
        } else {
            resultBody(resultState)
        }
    }
}

/** 命中原文里的查询词高亮（主色 + 淡主色底）。 */
private fun markAskHit(text: String, query: String, accent: Color): AnnotatedString {
    val ranges = EpisodeAsk.highlightRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var cursor = 0
        ranges.forEach { r ->
            if (r.first > cursor) append(text.substring(cursor, r.first))
            val end = (r.last + 1).coerceAtMost(text.length)
            if (end > r.first) {
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold, background = accent.copy(alpha = 0.16f))) {
                    append(text.substring(r.first, end))
                }
                cursor = end
            }
        }
        if (cursor < text.length) append(text.substring(cursor))
    }
}

/* ------------------------------------------------------------------ 离线语音转写 */

/** 离线语音转写（Vosk 英文小模型）：模型未就绪给下载 / 进度；就绪后按本机音频四态给转写入口与进度。 */
@Composable
internal fun ExAsrPanelItem(asr: ExAsrPanel, episodeId: String, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth()) {
        PanelHead("离线语音转写", if (asr.modelReady) "已就绪 · ${asr.modelSizeLabel}" else null)
        if (!asr.modelReady) {
            if (asr.modelDownloading) {
                ExAnimatedCounter(
                    value = (asr.modelFraction * 100).toInt(),
                    prefix = "${asr.modelStage} · ",
                    suffix = "%",
                    color = p.onSurfaceVariant,
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 10.dp),
                )
                PanelBar(asr.modelFraction)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExChip(
                        text = "暂停下载",
                        onClick = { send(ExIntent.CancelAsrModelDownload) },
                    )
                    ExText("约 42 MB", size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
            } else {
                if (asr.modelError != null) {
                    ExText(
                        text = "上次下载失败：${asr.modelError}",
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 2,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = if (asr.modelError != null) 8.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExChip(
                        text = if (asr.modelError != null) "重试下载模型" else "下载离线模型",
                        onClick = { send(ExIntent.DownloadAsrModel) },
                        leading = { MpIcon(MpIconKind.Download, Modifier.size(14.dp), p.onSurface) },
                    )
                    ExText("约 42 MB", size = 11.5.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
            }
            return@Column
        }
        if (!asr.local) {
            if (asr.downloadFraction != null) {
                ExAnimatedCounter(
                    value = (asr.downloadFraction * 100).toInt(),
                    prefix = "下载本集音频 ",
                    suffix = "%",
                    color = p.onSurfaceVariant,
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 10.dp),
                )
                PanelBar(asr.downloadFraction)
            } else {
                ExText(
                    text = "需先下载本集音频",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(top = 10.dp),
                )
                ExChip(
                    text = if (asr.hasAudio) "下载本集音频" else "本集没有可下载音频",
                    onClick = { if (asr.hasAudio) send(ExIntent.DownloadEpisode(episodeId)) },
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            return@Column
        }
        if (asr.transcribing) {
            ExAnimatedCounter(
                value = (asr.fraction * 100).toInt(),
                prefix = "${asr.stage} · ",
                suffix = "%",
                color = p.onSurfaceVariant,
                size = 12.5.sp,
                weight = FontWeight.Medium,
                modifier = Modifier.padding(top = 10.dp),
            )
            PanelBar(asr.fraction)
            ExChip(
                text = "取消转写",
                onClick = { send(ExIntent.CancelTranscribe(episodeId)) },
                modifier = Modifier.padding(top = 10.dp),
            )
            return@Column
        }
        val status = when {
            asr.resultCount != null -> "已生成 · ${asr.resultCount} 句"
            asr.hasCache -> "已有离线文字稿"
            else -> "已下载 · ${asr.downloadedLabel}"
        }
        ExStateText(
            text = status,
            size = 12.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (asr.error != null) {
            ExText(
                text = "上次转写失败：${asr.error}",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 2,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        ExChip(
            text = if (asr.resultCount != null || asr.hasCache) "重新转写" else "离线转写本集",
            onClick = { send(ExIntent.TranscribeOffline(episodeId)) },
            modifier = Modifier.padding(top = 10.dp),
            leading = { MpIcon(MpIconKind.Mic, Modifier.size(14.dp), p.onSurface) },
        )
    }
}