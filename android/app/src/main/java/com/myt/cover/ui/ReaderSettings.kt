package com.myt.cover.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import com.myt.cover.reader.ReaderStyle
import kotlin.math.abs

/** 阅读设置面板内容：设置页「文字稿与字幕」与阅读页右上角 Aa 共用。 */
@Composable
fun ReaderSettingsContent(vm: AppViewModel) {
    SheetSectionLabel("字号")
    ReaderStyle.FONT_OPTIONS.forEach { opt ->
        val selected = abs(vm.readerFontSp - opt.sp) < 0.01f
        SheetRow(
            label = "${opt.label} · ${opt.sp.toInt()} pt",
            supporting = if (opt.label == "标准") "默认字号" else null,
            selected = selected,
            value = if (selected) "当前" else null,
        ) {
            vm.applyReaderFont(opt.sp)
        }
    }
    SheetSectionLabel("行距")
    ReaderStyle.LEAD_OPTIONS.forEach { opt ->
        val selected = abs(vm.readerLead - opt.multiplier) < 0.01f
        SheetRow(
            label = "${opt.label} · ${opt.multiplier} 倍",
            selected = selected,
            value = if (selected) "当前" else null,
        ) {
            vm.applyReaderLead(opt.multiplier)
        }
    }
    SheetSectionLabel("同步")
    ToggleRow(
        label = "跟随播放自动滚动",
        supporting = "播放推进时自动把当前句滚到屏幕上方；关闭后仍可手动滚动",
        checked = vm.autoScroll,
        onCheckedChange = { vm.applyAutoScroll(it) },
    )
    SheetSectionLabel("字幕")
    SheetRow(
        label = "双语并排",
        supporting = "英文原文 + 中文译文",
        selected = vm.bilingual,
    ) {
        vm.applyBilingual(true)
    }
    SheetRow(
        label = "仅英文",
        supporting = "只显示英文原文",
        selected = !vm.bilingual,
    ) {
        vm.applyBilingual(false)
    }
    Text(
        text = "文字稿优先读取应用内置的真实 JSON 或已缓存的离线 ASR 结果；其余单集按 catalog / 外部 RSS 的 transcript 地址在线拉取并缓存到本机。网络失败且没有离线 ASR 结果时显示示例稿并明确标注。",
        color = Tokens.T3,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
    )
}
