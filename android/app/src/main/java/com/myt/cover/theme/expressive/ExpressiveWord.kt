package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.SystemDictionary
import com.myt.cover.reader.VocabStatus
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.launch

/** 生词三态下划线色（对齐 Windows：学习中金 / 已掌握绿；已忽略不画线、整体降透明）。 */
internal fun exStudyMarkColor(status: VocabStatus, dark: Boolean): Color = when (status) {
    VocabStatus.Learning -> if (dark) Color(0xFFE2B45A) else Color(0xFFA36F18)
    VocabStatus.Known -> if (dark) Color(0xFF63C89B) else Color(0xFF2E8A64)
    VocabStatus.Ignored -> Color.Transparent
}

/**
 * 查词卡（对应经典 ui/WordLookupSheet，语义对齐 Windows 查词面板）：
 * 单词 + 出处句 + AI 释义 + 释义编辑 + 加入/更新生词本；
 * 生词本已有该词时给「学习中 / 已掌握 / 已忽略」三态胶囊与「移出生词本」，切三态不收起面板。
 * 沿用表现力主题的玻璃分层、粗字重与胶囊键，不加说明性文案与装饰线。
 */
@Composable
internal fun WordSheetBody(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    defineWord: suspend (ExWord) -> Result<String>,
    autoDefineWord: (suspend (ExWord) -> Result<String>)? = null,
) {
    val p = exPalette()
    val context = LocalContext.current
    val w = state.word ?: return
    // 换词重新开始：释义初值取已存释义，AI 状态归零。
    var meaning by remember(w.word, w.episodeId) { mutableStateOf(w.existingMeaning) }
    var aiLoading by remember(w.word, w.episodeId) { mutableStateOf(false) }
    var aiError by remember(w.word, w.episodeId) { mutableStateOf<String?>(null) }
    var lookupLoading by remember(w.word, w.episodeId) { mutableStateOf(false) }
    var lookupError by remember(w.word, w.episodeId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // 打开查词卡时自动查词（对齐 Windows word_open）：已存释义不重复查；
    // 走宿主的 smart 流程（AI 优先、词典兜底），只在未手动输入时回填。
    LaunchedEffect(w.word, w.episodeId, w.existingMeaning, autoDefineWord) {
        if (autoDefineWord == null || w.existingMeaning.isNotBlank() || meaning.isNotBlank()) {
            lookupLoading = false
            return@LaunchedEffect
        }
        lookupLoading = true
        lookupError = null
        val result = autoDefineWord(w)
        lookupLoading = false
        result.onSuccess { if (meaning.isBlank()) meaning = it }
            .onFailure { lookupError = it.message ?: it.javaClass.simpleName }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 6.dp).height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = "查词",
                size = 18.sp,
                weight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "关闭查词",
                onClick = { send(ExIntent.CloseWord) },
                size = 40.dp,
                iconSize = 18.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
            // 单词；生词状态由下方三态胶囊表达，避免同文案出现两处。
            ExText(
                text = w.word,
                size = 25.sp,
                weight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                maxLines = 2,
                lineHeight = 31.sp,
            )
            if (w.hint.isNotBlank()) {
                ExText(
                    text = "词形提示：${w.hint}",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 2,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            // 出处句
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .exGlass(RoundedCornerShape(18.dp), 18.dp)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                ExText(
                    text = w.sentenceEn,
                    size = 15.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 4,
                    lineHeight = 21.sp,
                )
                if (w.sentenceZh.isNotBlank()) {
                    ExText(
                        text = w.sentenceZh,
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 3,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 5.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ExChip(
                    text = when {
                        aiLoading -> "AI 释义中…"
                        lookupLoading -> "查词中…"
                        else -> "用 ${state.aiProviderLabel} 释义"
                    },
                    onClick = {
                        if (!aiLoading && !lookupLoading) {
                            aiLoading = true
                            aiError = null
                            lookupError = null
                            scope.launch {
                                val result = defineWord(w)
                                aiLoading = false
                                result.onSuccess { meaning = it }
                                    .onFailure { aiError = it.message ?: it.javaClass.simpleName }
                            }
                        }
                    },
                    height = 36.dp,
                    horizontalPadding = 13.dp,
                )
                ExChip(
                    text = "系统词典",
                    onClick = {
                        val dest = SystemDictionary.open(context, w.word)
                        when (dest) {
                            SystemDictionary.Destination.WEB -> Toast.makeText(
                                context, "未找到系统词典，已打开网页词典", Toast.LENGTH_SHORT,
                            ).show()
                            SystemDictionary.Destination.NONE -> Toast.makeText(
                                context, "未找到可用的词典", Toast.LENGTH_SHORT,
                            ).show()
                            SystemDictionary.Destination.SYSTEM -> Unit
                        }
                    },
                    height = 36.dp,
                    horizontalPadding = 13.dp,
                )
            }
            if (!w.aiConfigured) {
                ExText(
                    text = "未配置 ${state.aiProviderLabel}",
                    size = 12.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (lookupLoading) {
                ExThinkingText(
                    text = "正在查词",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            lookupError?.let { err ->
                ExText(
                    text = "查词失败：$err",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    maxLines = 3,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (aiLoading) {
                ExThinkingText(
                    text = "正在用 ${state.aiProviderLabel} 释义",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            aiError?.let { err ->
                ExText(
                    text = "AI 释义失败：$err",
                    size = 12.5.sp,
                    weight = FontWeight.Medium,
                    maxLines = 3,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            ExText(
                text = "释义 / 笔记",
                size = 11.5.sp,
                weight = FontWeight.Bold,
                letterSpacing = 1.4.sp,
                color = p.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp, max = 220.dp)
                    .exGlass(RoundedCornerShape(18.dp), 18.dp)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                if (meaning.isEmpty()) {
                    ExText("写一句自己的释义", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint)
                }
                BasicTextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp),
                    cursorBrush = SolidColor(p.primary),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "写一句自己的释义" },
                )
            }
            // 主操作：加入生词本 / 更新释义
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(50.dp))
                    .background(p.primary)
                    .exClick(
                        onClick = {
                            send(ExIntent.SaveWord(w.word, w.episodeId, w.sentenceEn, w.startSec, meaning))
                        },
                        pressScale = 0.97f,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = if (w.saved) "更新释义" else "加入生词本",
                    size = 15.sp,
                    weight = FontWeight.Bold,
                    color = p.onPrimary,
                )
            }
            if (w.saved) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val current = w.existingStatus
                    listOf(VocabStatus.Learning, VocabStatus.Known, VocabStatus.Ignored).forEach { status ->
                        val on = current == status
                        ExChip(
                            text = status.label,
                            onClick = { send(ExIntent.SetWordStatus(w.word, status)) },
                            selected = on,
                            height = 36.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.semantics { selected = on },
                        )
                    }
                }
                WordSecondaryButton(
                    text = "移出生词本",
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    onClick = { send(ExIntent.RemoveWord(w.word)) },
                )
            }
        }
    }
}

@Composable
private fun WordSecondaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = exPalette()
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(50.dp))
            .background(p.onSurface.copy(alpha = 0.10f))
            .exClick(onClick = onClick, pressScale = 0.97f),
        contentAlignment = Alignment.Center,
    ) {
        ExText(text = text, size = 13.5.sp, weight = FontWeight.SemiBold)
    }
}