package com.myt.cover.theme.expressive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Locale

/** 歌词排版微调摘要：显示当前生效值（跟随样式 + 用户覆盖合并后）。 */
private fun exLyricTuningSummary(base: ExLyricVisual, tuning: ExLyricTuning): String {
    val eff = effectiveExLyricTuning(base, tuning)
    val layout = when (eff.layout ?: ExLyricLayout.Scroll) {
        ExLyricLayout.Scroll -> "滚动"
        ExLyricLayout.Focus -> "专注"
        ExLyricLayout.Split -> "分栏"
        ExLyricLayout.Paper -> "纸张"
    }
    val align = if ((eff.align ?: ExLyricAlign.Center) == ExLyricAlign.Start) "左对齐" else "居中"
    val gap = String.format(Locale.US, "%.2f", eff.lineGapScale ?: 1f)
    return "$layout · $align · 行距 $gap×"
}

/**
 * 设置页「歌词样式」区块底部的排版微调入口：无边框行，左侧摘要，右侧调整 / 恢复。
 */
@Composable
internal fun ExLyricTuningEntry(
    base: ExLyricVisual,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val p = exPalette()
    var showSheet by remember { mutableStateOf(false) }
    val tuning = ExpressivePrefs.look.lyricTuning
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("ex-lyric-tuning-entry"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            ExText("歌词排版", size = 14.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            ExText(
                text = exLyricTuningSummary(base, tuning),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 2,
                modifier = Modifier.testTag("ex-lyric-tuning-summary"),
            )
        }
        if (!tuning.isDefault) {
            TuningPillButton("恢复", onClick = { ExpressivePrefs.clearLyricTuning(ctx) }, modifier = Modifier.testTag("ex-lyric-tuning-reset"))
        }
        TuningPillButton("调整", onClick = { showSheet = true }, modifier = Modifier.testTag("ex-lyric-tuning-open"))
    }
    ExLyricTuningSheet(
        visible = showSheet,
        baseVisual = base,
        onDismiss = { showSheet = false },
    )
}

/**
 * 设置页使用的底部弹层（独立 Dialog 窗口，不依赖页面滚动容器）。
 * 歌词页自身则使用 [ExLyricTuningOverlay] 在页面内叠加，避免沉浸歌词隐藏系统状态栏时被 Dialog 窗口重新唤出。
 */
@Composable
internal fun ExLyricTuningSheet(
    visible: Boolean,
    baseVisual: ExLyricVisual,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            ExLyricTuningPanel(baseVisual = baseVisual, onDismiss = onDismiss)
        }
    }
}

/**
 * 歌词页内嵌的排版面板层：画在页面根 Box 的最后，不创建新窗口。
 * 沉浸歌词隐藏状态栏时打开面板不会闪回系统栏，面板后方的歌词也能随控件实时变化。
 */
@Composable
internal fun ExLyricTuningOverlay(
    visible: Boolean,
    baseVisual: ExLyricVisual,
    onDismiss: () -> Unit,
    keepImmersive: Boolean = false,
) {
    if (!visible) return
    if (keepImmersive) {
        val view = LocalView.current
        DisposableEffect(Unit) {
            val window = tuningActivity(view.context)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val hide = Runnable { controller?.hide(WindowInsetsCompat.Type.statusBars()) }
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide.run()
            val handler = Handler(Looper.getMainLooper())
            // 顶部悬浮按钮紧贴系统手势区，抬手时系统可能瞬时唤出状态栏；面板打开后补两次隐藏收回。
            handler.postDelayed(hide, 80)
            handler.postDelayed(hide, 260)
            onDispose { handler.removeCallbacks(hide) }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .testTag("ex-lyric-tuning-overlay"),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        ExLyricTuningPanel(
            baseVisual = baseVisual,
            onDismiss = onDismiss,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * 面板正文：布局 / 对齐 / 高亮 / 特效 / 当前句与其余句字号 / 行距 / 特效强度。
 * 控件直接写 [ExpressivePrefs]，正在显示的歌词页会立即同步刷新；
 * 「恢复默认」清空全部覆盖，重新跟随当前歌词样式包。
 */
@Composable
private fun ExLyricTuningPanel(
    baseVisual: ExLyricVisual,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val p = exPalette()
    val tuning = ExpressivePrefs.look.lyricTuning
    val eff = effectiveExLyricTuning(baseVisual, tuning)
    val update: (ExLyricTuning) -> Unit = { ExpressivePrefs.setLyricTuning(ctx, it) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 640.dp)
            .clipSheet()
            .background(p.sheet)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 18.dp)
            .testTag("ex-lyric-tuning-sheet"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExText(
                text = "歌词排版",
                size = 18.sp,
                weight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (!tuning.isDefault) {
                TuningPillButton("恢复默认", onClick = { ExpressivePrefs.clearLyricTuning(ctx) })
            }
            ExIconButton(
                icon = com.myt.cover.ui.MpIconKind.Close,
                contentDescription = "关闭歌词排版",
                onClick = onDismiss,
                size = 38.dp,
                iconSize = 18.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))

        TuningChipGroup(
            label = "布局",
            options = listOf(
                ExLyricLayout.Scroll to "滚动",
                ExLyricLayout.Focus to "专注",
                ExLyricLayout.Split to "分栏",
                ExLyricLayout.Paper to "纸张",
            ),
            selected = eff.layout ?: ExLyricLayout.Scroll,
            onSelect = { update(tuning.copy(layout = it)) },
        )
        TuningChipGroup(
            label = "对齐",
            options = listOf(
                ExLyricAlign.Center to "居中",
                ExLyricAlign.Start to "左对齐",
            ),
            selected = eff.align ?: ExLyricAlign.Center,
            onSelect = { update(tuning.copy(align = it)) },
        )
        TuningChipGroup(
            label = "高亮",
            options = listOf(
                ExLyricHighlight.Line to "整行",
                ExLyricHighlight.Word to "逐词",
                ExLyricHighlight.WordSweep to "逐词扫亮",
                ExLyricHighlight.Gradient to "渐变",
            ),
            selected = eff.highlight,
            onSelect = { update(tuning.copy(highlight = it)) },
        )
        TuningChipGroup(
            label = "特效",
            options = listOf(
                ExLyricEffect.None to "无",
                ExLyricEffect.Glow to "光晕",
                ExLyricEffect.Snow to "飘雪",
                ExLyricEffect.Sand to "流沙",
                ExLyricEffect.Ripple to "涟漪",
                ExLyricEffect.Wave to "波浪",
            ),
            selected = eff.effect,
            onSelect = { update(tuning.copy(effect = it)) },
        )

        TuningSlider(
            label = "当前句字号",
            value = eff.currentScale ?: 1.15f,
            range = ExLyricTuning.CURRENT_MIN..ExLyricTuning.CURRENT_MAX,
            steps = 23,
            valueText = String.format(Locale.US, "%.2f×", eff.currentScale ?: 1.15f),
            onChange = { v ->
                update(tuning.copy(currentScale = snapTuning(v, ExLyricTuning.CURRENT_MIN)))
            },
        )
        TuningSlider(
            label = "其余句字号",
            value = eff.otherScale ?: 1.0f,
            range = ExLyricTuning.OTHER_MIN..ExLyricTuning.OTHER_MAX,
            steps = 18,
            valueText = String.format(Locale.US, "%.2f×", eff.otherScale ?: 1.0f),
            onChange = { v ->
                update(tuning.copy(otherScale = snapTuning(v, ExLyricTuning.OTHER_MIN)))
            },
        )
        TuningSlider(
            label = "行距",
            value = eff.lineGapScale ?: 1.0f,
            range = ExLyricTuning.GAP_MIN..ExLyricTuning.GAP_MAX,
            steps = 21,
            valueText = String.format(Locale.US, "%.2f×", eff.lineGapScale ?: 1.0f),
            onChange = { v ->
                update(tuning.copy(lineGapScale = snapTuning(v, ExLyricTuning.GAP_MIN)))
            },
        )
        if (eff.effect != ExLyricEffect.None) {
            val intensity = eff.effectIntensity ?: 0.5f
            TuningSlider(
                label = "特效强度",
                value = intensity,
                range = 0f..1f,
                steps = 19,
                valueText = "${(intensity * 100f).toInt()}%",
                onChange = { v ->
                    update(tuning.copy(effectIntensity = snapTuning(v, 0f)))
                },
            )
        }
    }
}

private tailrec fun tuningActivity(ctx: Context): Activity? = when (ctx) {
    is Activity -> ctx
    is ContextWrapper -> tuningActivity(ctx.baseContext)
    else -> null
}

private fun Modifier.clipSheet(): Modifier =
    clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))

/** 紧凑胶囊按钮（不描边，实底），用于排版入口与面板操作。 */
@Composable
private fun TuningPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(50))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.95f)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(label, size = 12.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
    }
}

private fun snapTuning(value: Float, origin: Float): Float {
    val snapped = ((value - origin) / 0.05f).toInt() * 0.05f + origin
    return String.format(Locale.US, "%.2f", snapped).toFloat()
}

@Composable
private fun <T> TuningChipGroup(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        ExText(label, size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (value, text) ->
                ExChip(
                    text = text,
                    onClick = { onSelect(value) },
                    selected = value == selected,
                    height = 32.dp,
                    horizontalPadding = 13.dp,
                    modifier = Modifier.semantics {
                        contentDescription = "$label：$text"
                    },
                )
            }
        }
    }
}

@Composable
private fun TuningSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onChange: (Float) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ExText(label, size = 14.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
            ExText(valueText, size = 14.sp, weight = FontWeight.SemiBold, color = p.primary)
        }
        ExSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            contentDescription = label,
            stateDescription = valueText,
            modifier = Modifier.fillMaxWidth(),
            valueRange = range,
            steps = steps,
        )
    }
}
