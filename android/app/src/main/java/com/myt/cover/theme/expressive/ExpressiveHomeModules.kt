package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/** 设置「功能模块」卡内的「首页模块」入口：显示已开启数量，点开顺序与开关浮层。 */
@Composable
internal fun ExHomeModulesEntry(
    state: ExUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val total = HomeModule.entries.size
    val enabled = HomeModule.entries.count {
        it !in state.homeHidden && exHomeModuleBlockedLabel(it, state) == null
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .testTag("ex-home-modules-entry")
            .semantics { contentDescription = "首页模块，已开启 $enabled 个，共 $total 个" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "首页模块",
            size = 16.sp,
            weight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        ExText(
            text = "$enabled/$total",
            size = 13.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            tabularNums = true,
        )
        MpIcon(MpIconKind.ChevronRight, Modifier.padding(start = 2.dp).size(18.dp), p.onSurfaceVariant)
    }
}

/**
 * 「首页模块」浮层：按当前顺序列出全部表现力首页区块。
 * 每行左侧点按切换开关，右侧 ↑ / ↓ 调整顺序（首尾禁用对应方向）；顶部「恢复默认」在自定义后出现。
 * 关闭或调整即时发送意图，由 VM 落偏好，首页同步重排。
 */
@Composable
internal fun HomeModulesSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val order = HomeLayoutRules.normalizeOrder(state.homeModules)
    val enabled = order.count {
        it !in state.homeHidden && exHomeModuleBlockedLabel(it, state) == null
    }
    val changed = order != HomeLayoutRules.DEFAULT_ORDER || state.homeHidden != HomeLayoutRules.DEFAULT_HIDDEN
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            ExText(text = "首页模块", size = 18.sp, weight = FontWeight.SemiBold)
            ExText(
                text = "已开启 $enabled/${order.size}",
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                tabularNums = true,
            )
        }
        if (changed) {
            ExText(
                text = "恢复默认",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .exClick(onClick = { send(ExIntent.ResetHomeModules) }, pressScale = 0.94f, highlight = 0.05f)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("ex-home-mod-reset")
                    .semantics { contentDescription = "恢复默认首页模块" },
            )
        }
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "关闭首页模块",
            onClick = { send(ExIntent.CloseSheet) },
            size = 40.dp,
            iconSize = 18.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp)
            .padding(top = 4.dp, bottom = 12.dp)
            .testTag("ex-home-module-sheet-list"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        order.forEachIndexed { index, module ->
            val hidden = module in state.homeHidden
            val blockedLabel = exHomeModuleBlockedLabel(module, state)
            val blocked = blockedLabel != null
            val off = hidden || blocked
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("ex-home-mod-${module.name}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .exClick(
                            onClick = { send(ExIntent.ToggleHomeModule(module)) },
                            enabled = !blocked,
                            pressScale = 0.985f,
                            highlight = 0.04f,
                        )
                        .padding(start = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        ExText(
                            text = module.label,
                            size = 15.sp,
                            weight = FontWeight.SemiBold,
                            color = if (off) p.onSurfaceFaint else p.onSurface,
                            maxLines = 1,
                        )
                        if (blockedLabel != null) {
                            ExText(
                                text = blockedLabel,
                                size = 11.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                            )
                        }
                    }
                }
                ExHomeModuleMoveButton(
                    up = true,
                    contentDescription = "上移${module.label}",
                    enabled = index > 0,
                    onClick = { send(ExIntent.MoveHomeModule(module, -1)) },
                    tag = "ex-home-mod-up-${module.name}",
                )
                ExHomeModuleMoveButton(
                    up = false,
                    contentDescription = "下移${module.label}",
                    enabled = index < order.lastIndex,
                    onClick = { send(ExIntent.MoveHomeModule(module, 1)) },
                    tag = "ex-home-mod-down-${module.name}",
                )
                Switch(
                    checked = !off,
                    onCheckedChange = { if (!blocked) send(ExIntent.ToggleHomeModule(module)) },
                    enabled = !blocked,
                    modifier = Modifier.testTag("ex-home-mod-switch-${module.name}"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = p.onPrimary,
                        checkedTrackColor = p.primary,
                        checkedBorderColor = Color.Transparent,
                        uncheckedThumbColor = p.onSurface.copy(alpha = 0.92f),
                        uncheckedTrackColor = p.surfaceHigh,
                        uncheckedBorderColor = p.onSurfaceFaint.copy(alpha = 0.5f),
                    ),
                )
            }
        }
    }
}

/** 父模块关闭时首页模块不可开启的原因文案；无父模块依赖返回 null。 */
private fun exHomeModuleBlockedLabel(module: HomeModule, state: ExUiState): String? = when (module) {
    HomeModule.Discover -> if (state.moduleDiscover) null else "发现模块已关闭"
    HomeModule.Stats -> if (state.moduleStats) null else "收听统计已关闭"
    HomeModule.Vocab -> if (state.moduleTranscript) null else "文字稿与字幕已关闭"
    else -> null
}

/** 模块行内的紧凑上 / 下移键（32dp 命中区，箭头线宽与全站图标一致）。 */
@Composable
private fun ExHomeModuleMoveButton(
    up: Boolean,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String,
) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.92f, highlight = 0.05f)
            .testTag(tag)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        MpIcon(
            kind = MpIconKind.ChevronDown,
            modifier = Modifier.size(16.dp).rotate(if (up) 180f else 0f),
            tint = if (enabled) p.onSurfaceVariant else p.onSurfaceFaint.copy(alpha = 0.35f),
        )
    }
}