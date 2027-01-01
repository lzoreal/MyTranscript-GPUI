package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.reader.Intensive
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/* ------------------------------------------------------------------ 字幕页「更多」浮层 */

/** 浮层分段小标题：只靠字号字重与低对比表达，不加分隔线。 */
@Composable
private fun ReaderSheetLabel(text: String) {
    ExText(
        text = text,
        size = 11.5.sp,
        weight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = exPalette().onSurfaceFaint,
        modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter).padding(top = 12.dp, bottom = 4.dp),
    )
}

/** 浮层标题行：标题 + 关闭圆键。 */
@Composable
private fun ReaderSheetHeader(title: String, closeDescription: String, onClose: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = title,
            size = 18.sp,
            weight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = closeDescription,
            onClick = onClose,
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}

/** 浮层一行：标签 + 可选右侧值 / 选中主色；48dp 高。 */
@Composable
private fun ReaderSheetRow(
    label: String,
    value: String = "",
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val labelTint by animateColorAsState(
        targetValue = if (selected) p.primary else p.onSurface,
        animationSpec = colorSpec,
        label = "readerSheetLabel",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = label,
            size = 15.sp,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = labelTint,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotBlank()) {
            ExText(text = value, size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        }
        AnimatedVisibility(
            visible = selected,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(8.dp))
                MpIcon(MpIconKind.Check, Modifier.size(16.dp), p.primary)
            }
        }
    }
}

/**
 * 字幕页「更多」浮层（对齐经典 ReaderScreen moreSheet）：
 * 阅读（逐词高亮 · 本集内查找 · 阅读设置）/ 本集文字稿（复制全文 · 导出 SRT/JSON · 重新加载）/ 学习工具（精听 · 查词 · 复读 · 本集问答 ·
 * 广告区间 · 摘录当前句 · 打开摘录本）/ 离线（离线转写 Vosk）。
 */
@Composable
internal fun ReaderMoreSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val intensive = state.intensive
    val repeat = state.repeat
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 640.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 8.dp),
    ) {
        ReaderSheetHeader("更多", "关闭更多", onClose = { send(ExIntent.CloseSheet) })
        if (state.live.here(state.nowPlayingId)) {
            ReaderSheetLabel("实时识别")
            if (!state.live.err) {
                ReaderSheetRow(
                    label = "复制识别文本",
                    value = if (state.live.lines.isEmpty()) "暂无" else "${state.live.lines.size} 行",
                ) { send(ExIntent.LiveCopy) }
            }
            ReaderSheetRow(label = if (state.live.err) "关闭实时识别" else "停止实时识别") { send(ExIntent.LiveStop) }
        }
        ReaderSheetLabel("阅读")
        // 译文相关只保留两个互不矛盾的开关：
        // 「双语译文」= 是否显示译文（bilingual，与设置页「双语并排」同一个开关）；
        // 「译文排版」= 显示译文时的排法（原文+译文上下 / 仅译文，trLang）。
        // 旧版「字幕译文 简中」在已开双语但 trLang=En 时不勾选，看上去像坏了。
        ReaderSheetRow(
            label = "双语译文",
            value = if (state.bilingual) "开" else "关",
            selected = state.bilingual,
        ) { send(ExIntent.SetBilingual(!state.bilingual)) }
        ReaderSheetRow(
            label = "译文排版",
            value = if (!state.bilingual) "先开双语译文" else if (state.trLang == ExTrLang.Zh) "仅译文" else "上下对照",
            selected = state.bilingual && state.trLang == ExTrLang.Zh,
        ) {
            if (state.bilingual) send(ExIntent.SetTrLang(if (state.trLang == ExTrLang.Zh) ExTrLang.En else ExTrLang.Zh))
        }
        ReaderSheetRow(
            label = "逐词高亮",
            value = if (state.trWordMode) "逐词" else "逐句",
            selected = state.trWordMode,
        ) {
            send(ExIntent.SetTrWordMode(!state.trWordMode))
            send(ExIntent.CloseSheet)
        }
        ReaderSheetRow(label = "本集内查找") {
            send(ExIntent.CloseSheet)
            send(ExIntent.OpenTrSearch)
        }
        ReaderSheetRow(label = "阅读设置", value = exReaderFontText(state.readerFontSp)) {
            send(ExIntent.OpenReaderStyle)
        }
        ReaderSheetLabel("本集文字稿")
        ReaderSheetRow(label = "复制全文") { send(ExIntent.CopyTranscript) }
        if (state.transcript.isEmpty()) ReaderSheetSupporting("当前没有可复制的文字稿")
        ReaderSheetRow(label = "导出文字稿", value = "SRT / JSON") { send(ExIntent.OpenTrExport) }
        ReaderSheetRow(label = "重新加载文字稿") { send(ExIntent.ReloadTranscript) }
        ReaderSheetLabel("学习工具")
        ReaderSheetRow(
            label = if (intensive != null) "收起精听模式" else "精听模式",
            value = if (intensive != null) "进行中" else "",
            selected = intensive != null,
        ) { send(ExIntent.ToggleIntensive) }
        // 实时识别行始终逐词可查，不再显示可切换的「查词模式」。
        if (!state.live.here(state.nowPlayingId)) {
            ReaderSheetRow(
                label = if (state.trLookup) "退出查词" else "查词模式",
                value = if (state.trLookup) "已开启" else "",
                selected = state.trLookup,
            ) {
                send(ExIntent.SetTrLookup(!state.trLookup))
                send(ExIntent.CloseSheet)
            }
        }
        ReaderSheetRow(
            label = if (repeat != null) "停止复读" else "复读当前句",
            value = repeat?.let { "剩 ${it.left} 遍" } ?: "",
            selected = repeat != null,
        ) { send(ExIntent.ToggleRepeat) }
        ReaderSheetRow(label = "本集问答") { send(ExIntent.OpenTrAsk) }
        ReaderSheetRow(label = "广告区间") { send(ExIntent.OpenTrAd) }
        if (state.moduleNotes) {
            ReaderSheetRow(label = "摘录当前句", value = "${state.excerpts.size} 条") { send(ExIntent.CaptureExcerpt) }
            ReaderSheetRow(label = "打开摘录本") { send(ExIntent.OpenNotesAt(ExNoteTab.Excerpts)) }
        }
        ReaderSheetLabel("离线")
        ReaderSheetRow(label = "离线转写（Vosk）") { send(ExIntent.OpenTrAsr) }
    }
}

/** 行下方的低对比补充说明（空稿时解释该行为何不可用），不加容器。 */
@Composable
private fun ReaderSheetSupporting(text: String) {
    ExText(
        text = text,
        size = 11.5.sp,
        weight = FontWeight.Medium,
        color = exPalette().onSurfaceFaint,
        modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter).padding(bottom = 4.dp),
    )
}

/**
 * 导出文字稿格式选择浮层（对齐经典 exportSheet）：SRT 字幕 / JSON 数据；空稿只提示不导出（由桥接 toast）。
 */
@Composable
internal fun ReaderExportSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val hasLines = state.transcript.isNotEmpty()
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        ReaderSheetHeader("导出文字稿", "关闭导出", onClose = { send(ExIntent.CloseSheet) })
        ReaderSheetLabel("选择格式")
        ReaderSheetRow(label = "SRT 字幕", value = if (hasLines) ".srt" else "") { send(ExIntent.ExportTranscript(true)) }
        if (!hasLines) ReaderSheetSupporting("当前没有可导出的文字稿")
        ReaderSheetRow(label = "JSON 数据", value = if (hasLines) ".json" else "") { send(ExIntent.ExportTranscript(false)) }
        if (!hasLines) ReaderSheetSupporting("当前没有可导出的文字稿")
    }
}

/**
 * 「更多」内的本集面板子浮层：复用单集正文四面板（[ExAskPanelItem] / [ExAdPanelItem] / [ExAsrPanelItem]）。
 * 对应经典 ReaderScreen 的 askSheet / adSheet（AdRangesPanel，空稿给提示）/ asrSheet（AsrPanel）。
 */
@Composable
internal fun ReaderPanelSheetBody(state: ExUiState, send: (ExIntent) -> Unit, kind: ExSheet) {
    val panels = state.readerPanels
    val epId = state.nowPlayingId.orEmpty()
    val title = when (kind) {
        ExSheet.ReaderAsk -> "本集问答"
        ExSheet.ReaderAd -> "广告区间"
        else -> "离线转写（Vosk）"
    }
    val closeDesc = when (kind) {
        ExSheet.ReaderAsk -> "关闭本集问答"
        ExSheet.ReaderAd -> "关闭广告区间"
        else -> "关闭离线转写"
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        ReaderSheetHeader(title, closeDesc, onClose = { send(ExIntent.CloseSheet) })
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ExPageGutter)
                .padding(bottom = 8.dp),
        ) {
            when (kind) {
                ExSheet.ReaderAsk -> panels?.ask?.let { ExAskPanelItem(it, epId, send) }
                ExSheet.ReaderAd -> {
                    val ad = panels?.ad
                    if (ad != null) {
                        ExAdPanelItem(ad, epId, send)
                    } else {
                        ExText(
                            text = "这一集还没有加载文字稿，暂时无法按文本扫描广告区间。",
                            size = 13.5.sp,
                            weight = FontWeight.Medium,
                            color = exPalette().onSurfaceVariant,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                ExSheet.ReaderAsr -> panels?.asr?.let { ExAsrPanelItem(it, epId, send) }
                else -> Unit
            }
        }
    }
}

/* ------------------------------------------------------------------ 精听四步 / 复读状态行 */

/** 无框文字动作（重来 / 收起 / 停止复读）：热区靠内边距撑开，不加容器。 */
@Composable
private fun ExTextAction(label: String, onClick: () -> Unit) {
    val p = exPalette()
    ExText(
        text = label,
        size = 12.5.sp,
        weight = FontWeight.SemiBold,
        color = p.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .exClick(onClick = onClick, pressScale = 0.94f, highlight = 0.04f)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/**
 * 字幕页精听四步面板（对齐经典 IntensivePanel）：
 * 标题 + done/4 + 本集笔记 N 条 + 重来 / 收起；提示行（空稿「文字稿尚未加载。」）；
 * 四步芯片（盲听 / 看稿 / 跟读 / 复述）；第 4 步完成时给「复述这一句…」输入框 + 存为笔记。
 */
@Composable
internal fun ExIntensivePanel(state: ExUiState, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val panel = state.intensive ?: return
    val steps = Intensive.normalizeSteps(panel.steps)
    val done = Intensive.doneCount(steps)
    val hint = if (state.transcript.isEmpty()) "文字稿尚未加载。" else Intensive.hint(steps)
    Column(modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExText(text = "精听四步", size = 13.sp, weight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            ExText(text = "$done/4", size = 12.sp, weight = FontWeight.Bold, color = p.primary, maxLines = 1)
            if (panel.episodeNotes > 0) {
                Spacer(Modifier.width(8.dp))
                ExText(
                    text = "本集笔记 ${panel.episodeNotes} 条",
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.weight(1f))
            ExTextAction("重来") { send(ExIntent.ResetIntensive) }
            ExTextAction("收起") { send(ExIntent.CollapseIntensive) }
        }
        ExText(
            text = hint,
            size = 12.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            lineHeight = 18.sp,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Intensive.NAMES.forEachIndexed { index, name ->
                ExChip(
                    text = "${index + 1} $name",
                    onClick = { send(ExIntent.IntensiveStep(index)) },
                    selected = steps.getOrNull(index) == true,
                    height = 32.dp,
                    horizontalPadding = 12.dp,
                )
            }
        }
        AnimatedVisibility(
            visible = steps.getOrNull(3) == true,
            enter = if (motionOn) {
                fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                    expandVertically(tween(Motion.BASE, easing = Motion.Decel))
            } else {
                EnterTransition.None
            },
            exit = if (motionOn) {
                fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                    shrinkVertically(tween(Motion.EXIT, easing = Motion.Accel))
            } else {
                ExitTransition.None
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .exGlass(RoundedCornerShape(20.dp), 20.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (panel.note.isEmpty()) {
                            ExText(
                                text = "复述这一句…",
                                size = 13.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                maxLines = 1,
                            )
                        }
                        BasicTextField(
                            value = panel.note,
                            onValueChange = { send(ExIntent.SetIntensiveNote(it)) },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            cursorBrush = SolidColor(p.primary),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "复述这一句" },
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.primary)
                        .exClick(onClick = { send(ExIntent.SaveIntensiveNote) }, pressScale = 0.96f, highlight = 0.04f)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ExText(text = "存为笔记", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary, maxLines = 1)
                }
            }
        }
    }
}

/** 盲听遮稿提示（精听第 1 步生效时显示在正文上方，正文降到 16% 不透明）。 */
@Composable
internal fun ExBlindHint(modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text = "盲听中", size = 12.sp, weight = FontWeight.SemiBold, color = p.primary, maxLines = 1)
    }
}

/** 复读状态行（对齐经典 RepeatStatusRow）：「复读中 m:ss–m:ss · 剩 N 遍」+ 停止复读。 */
@Composable
internal fun ExRepeatRow(repeat: ExRepeat, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    val start = ExFormat.clock((repeat.startSec * 1000.0).toLong())
    val end = ExFormat.clock((repeat.endSec * 1000.0).toLong())
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "复读中 $start–$end · 剩 ${repeat.left} 遍",
            size = 12.sp,
            weight = FontWeight.Bold,
            color = p.primary,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ExTextAction("停止复读") { send(ExIntent.StopRepeat) }
    }
}