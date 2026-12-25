package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** 设置：只保留本主题真正生效的项，不摆占位分类与假入口。 */
@Composable
fun ExSettingsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    onExitTheme: (() -> Unit)? = null,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("设置", size = 32.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp, modifier = Modifier.weight(1f))
            ExGlyphButton(
                glyph = if (state.dark) ExGlyphKind.Sun else ExGlyphKind.Moon,
                contentDescription = if (state.dark) "切换到亮色" else "切换到暗色",
                onClick = {
                    send(ExIntent.SetAppearance(if (state.dark) ExAppearance.Light else ExAppearance.Dark))
                },
                size = 42.dp,
                iconSize = 20.dp,
            )
        }
        Spacer(Modifier.height(18.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(26.dp), 26.dp)
                .padding(horizontal = 18.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(vertical = 10.dp)) {
                ExText("外观模式", size = 15.sp, weight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                ExSegment(
                    options = ExAppearance.entries,
                    selected = state.appearance,
                    onSelect = { send(ExIntent.SetAppearance(it)) },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                    trackHeight = 40.dp,
                    contentDescription = "外观模式",
                )
            }
            ExSwitchRow("封面动态取色", state.dynamicColor, onCheckedChange = { send(ExIntent.SetDynamicColor(it)) })
            ExSwitchRow("液态玻璃", state.glass, onCheckedChange = { send(ExIntent.SetGlass(it)) })
            ExSwitchRow("界面动效", state.motion, onCheckedChange = { send(ExIntent.SetMotion(it)) })
            ExSwitchRow("学习卡片", state.cardsEnabled, onCheckedChange = { send(ExIntent.SetPluginCards(it)) })
            Column(Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                ExText("播放页样式", size = 15.sp, weight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                ExSegment(
                    options = ExPlayerStyle.entries,
                    selected = state.playerStyle,
                    onSelect = { send(ExIntent.SetPlayerStyle(it)) },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                    trackHeight = 40.dp,
                    contentDescription = "播放页样式",
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        // 实时识别：模块开关 + 实时字幕提前量（改动对运行中的识别立即生效）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .exGlass(RoundedCornerShape(26.dp), 26.dp)
                .padding(horizontal = 18.dp, vertical = 6.dp),
        ) {
            ExSwitchRow("实时识别", state.live.moduleOn, onCheckedChange = { send(ExIntent.SetModuleLiveAsr(it)) })
            Column(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
                ExText("实时字幕提前量", size = 15.sp, weight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpressiveMapping.ADVANCE_OPTIONS.forEach { (sec, label) ->
                        ExChip(
                            text = label,
                            selected = state.live.leadSecs == sec,
                            onClick = { send(ExIntent.SetAdvanceSecs(sec)) },
                            height = 34.dp,
                            horizontalPadding = 12.dp,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        ExPaletteStrip(modifier = Modifier.padding(horizontal = 2.dp))
        if (onExitTheme != null) {
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .exGlass(RoundedCornerShape(26.dp), 26.dp)
                    .exClick(onClick = onExitTheme, pressScale = 0.98f)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MpIcon(MpIconKind.Palette, Modifier.size(19.dp), p.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                ExText("切换回封面染主题", size = 15.sp, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                MpIcon(
                    MpIconKind.ChevronDown,
                    Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
                    p.onSurfaceFaint,
                )
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

/** 当前封面取色的实时色带：只展示色板本身（主色 / 容器 / 表面），不写说明文字。 */
@Composable
private fun ExPaletteStrip(modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            p.primary, p.primaryContainer, p.surfaceHigh, p.surfaceLow, p.glowA, p.glowB,
        ).forEach { c ->
            Box(
                Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(c)
            )
        }
    }
}

/* ------------------------------------------------------------------ Sheets */

/**
 * 底部 Sheet：播放队列 / 全部功能。所有入口都有真实行为（由 [ExUiState] / [ExIntent] 驱动），
 * 不出现“演示占位”类入口。关闭动画期间保留上一个 Sheet 的内容，避免退场闪空。
 */
@Composable
fun ExSheetHost(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
    defineWord: suspend (ExWord) -> Result<String> = { Result.failure(IllegalStateException("AI 释义未接入")) },
) {
    val p = exPalette()
    var lastSheet by remember { mutableStateOf(ExSheet.Queue) }
    if (state.sheet != ExSheet.None) lastSheet = state.sheet
    AnimatedVisibility(
        visible = state.sheet != ExSheet.None,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(p.scrim)
                    .exClick(onClick = { send(ExIntent.CloseSheet) }, role = null, pressScale = 1f, highlight = 0f)
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .exGlass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), 30.dp, fill = if (p.dark) Color.White.copy(alpha = 0.10f) else p.sheet)
                    .navigationBarsPadding()
                    .padding(bottom = 10.dp),
            ) {
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.26f))
                )
                when (lastSheet) {
                    ExSheet.Queue -> QueueSheetBody(state, send)
                    ExSheet.Features -> FeaturesSheetBody(state, send)
                    ExSheet.Reader -> ReaderSheetBody(state, send)
                    ExSheet.Line -> LineSheetBody(state, send)
                    ExSheet.Word -> WordSheetBody(state, send, defineWord)
                    ExSheet.Share -> ShareSheetBody(state, send)
                    ExSheet.AddFeed -> AddFeedSheetBody(state, send)
                    ExSheet.None -> Unit
                }
            }
        }
    }
}