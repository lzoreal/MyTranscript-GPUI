package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIconKind

/**
 * 单集分享面板（对应经典 ui/ShareSheet 的 EpisodeShareSheet，四行）：
 * 复制单集链接（短显） / 复制当前位置（m:ss，短显） / 系统分享 / 生成分享卡。
 * 剪贴板由界面写入，其余动作发意图由桥接与宿主完成；沿用表现力主题的行式浮层与玻璃底，不加说明文案。
 */
@Composable
internal fun ShareSheetBody(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val s = state.share ?: return
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp).height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = "分享",
                size = 21.sp,
                weight = FontWeight.ExtraBold,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.weight(1f),
            )
            ExIconButton(
                icon = MpIconKind.Close,
                contentDescription = "关闭分享",
                onClick = { send(ExIntent.CloseSheet) },
                size = 40.dp,
                iconSize = 18.dp,
                glass = false,
                tint = p.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ShareRow(label = "复制单集链接", supporting = s.linkShort) {
                clipboard.setText(AnnotatedString(s.link))
                send(ExIntent.ShareCopyLink)
            }
            ShareRow(label = "复制当前位置（${s.stamp}）", supporting = s.atLinkShort) {
                clipboard.setText(AnnotatedString(s.atLink))
                send(ExIntent.ShareCopyAt)
            }
            ShareRow(label = "系统分享", supporting = "") { send(ExIntent.ShareSystem) }
            ShareRow(label = "生成分享卡", supporting = "") { send(ExIntent.ShareCard) }
        }
    }
}

@Composable
private fun ShareRow(label: String, supporting: String, onClick: () -> Unit) {
    val p = exPalette()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 12.dp, vertical = if (supporting.isBlank()) 15.dp else 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ExText(text = label, size = 15.sp, weight = FontWeight.Medium)
        if (supporting.isNotBlank()) {
            ExText(
                text = supporting,
                size = 11.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceFaint,
                lineHeight = 16.sp,
            )
        }
    }
}