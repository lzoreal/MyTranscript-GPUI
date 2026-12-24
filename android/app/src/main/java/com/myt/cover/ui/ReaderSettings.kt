package com.myt.cover.ui

import com.myt.cover.*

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
        checked = vm.autoScroll,
        onCheckedChange = { vm.applyAutoScroll(it) },
    )
    SheetSectionLabel("字幕")
    SheetRow(
        label = "双语并排",
        selected = vm.bilingual,
    ) {
        vm.applyBilingual(true)
    }
    SheetRow(
        label = "仅英文",
        selected = !vm.bilingual,
    ) {
        vm.applyBilingual(false)
    }
}
