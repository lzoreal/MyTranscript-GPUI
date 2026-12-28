package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.reader.VocabStore
import kotlinx.coroutines.launch

/** 查词卡的目标：被点到的单词 + 所在句。 */
data class WordTarget(
    val word: String,
    val episodeId: String,
    val sentenceEn: String,
    val sentenceZh: String,
    val startSec: Double,
)

/**
 * 查词卡：展示单词与出处句，可写释义加入生词本；已有生词可更新释义、标已掌握或移除。
 */
@Composable
fun WordLookupSheet(vm: AppViewModel, target: WordTarget, onDismiss: () -> Unit) {
    val existing = vm.findVocab(target.word)
    var meaning by remember(target.word) { mutableStateOf(existing?.meaning.orEmpty()) }
    var aiLoading by remember(target.word) { mutableStateOf(false) }
    var aiError by remember(target.word) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val hint = remember(target.word) { VocabStore.fallbackMeaning(target.word) }

    GlassSheet(title = "查词", onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.M, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = target.word,
                    color = Tokens.T1,
                    fontSize = TypeScale.DisplaySmall,
                    fontWeight = FontWeight.ExtraBold,
                )
                if (existing != null) {
                    Text(
                        text = if (existing.known) "已掌握" else "学习中",
                        color = if (existing.known) Tokens.Accent else Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                    )
                }
            }
            if (hint.isNotBlank()) {
                Text(
                    text = "词形提示：$hint",
                    color = Tokens.T3,
                    fontSize = TypeScale.Meta,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.S)
                    .clip(RoundedCornerShape(Radius.Control))
                    .background(Tokens.A06)
                    .padding(horizontal = Space.S, vertical = 10.dp),
            ) {
                Text(
                    text = target.sentenceEn,
                    color = Tokens.T1,
                    fontSize = TypeScale.Label,
                    lineHeight = 20.sp,
                )
                if (target.sentenceZh.isNotBlank()) {
                    Text(
                        text = target.sentenceZh,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrimaryPill(
                    text = if (aiLoading) "AI 释义中…" else "用 ${vm.aiProviderLabel} 释义",
                    primary = false,
                    height = 34.dp,
                    fontSize = TypeScale.Meta,
                    enabled = !aiLoading,
                    onClick = {
                        if (!aiLoading) {
                            aiLoading = true
                            aiError = null
                            scope.launch {
                                val result = vm.aiDefineWord(
                                    word = target.word,
                                    sentenceEn = target.sentenceEn,
                                    sentenceZh = target.sentenceZh,
                                )
                                aiLoading = false
                                result.onSuccess { meaning = it }
                                    .onFailure { aiError = it.message ?: it.javaClass.simpleName }
                            }
                        }
                    },
                )
                if (!vm.aiConfigured) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "需先在 设置 → AI 接口 配置 ${vm.aiProviderLabel}",
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        lineHeight = 17.sp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            if (aiError != null) {
                Text(
                    text = "AI 释义失败：$aiError",
                    color = Tokens.T2,
                    fontSize = TypeScale.Meta,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Text(
                text = "释义 / 笔记",
                color = Tokens.T2,
                fontSize = TypeScale.Meta,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .clip(RoundedCornerShape(Radius.Control))
                    .background(Tokens.A10)
                    .padding(horizontal = Space.S, vertical = 10.dp),
            ) {
                if (meaning.isEmpty()) {
                    Text("写一句自己的释义", color = Tokens.T3, fontSize = TypeScale.Caption)
                }
                BasicTextField(
                    value = meaning,
                    onValueChange = { meaning = it },
                    textStyle = TextStyle(color = Tokens.T1, fontSize = TypeScale.Label, lineHeight = 20.sp),
                    cursorBrush = SolidColor(Tokens.Accent),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "写一句自己的释义" },
                )
            }
            Spacer(Modifier.height(12.dp))
            PrimaryPill(
                text = if (existing != null) "更新释义" else "加入生词本",
                icon = MpIconKind.Plus,
                height = 44.dp,
                fontSize = TypeScale.Label,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    vm.addOrUpdateVocab(
                        word = target.word,
                        meaning = meaning,
                        episodeId = target.episodeId,
                        context = target.sentenceEn,
                        startSec = target.startSec,
                    )
                    onDismiss()
                },
            )
            if (existing != null) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    PrimaryPill(
                        text = if (existing.known) "改回学习中" else "标为已掌握",
                        primary = false,
                        height = 38.dp,
                        fontSize = TypeScale.Caption,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            vm.toggleVocabKnown(target.word)
                            onDismiss()
                        },
                    )
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    PrimaryPill(
                        text = "移出生词本",
                        primary = false,
                        height = 38.dp,
                        fontSize = TypeScale.Caption,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            vm.removeVocab(target.word)
                            onDismiss()
                        },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}