package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.AppViewModel
import java.util.Locale

/** 长按一句弹出的目标（阅读页与视频页共用）。 */
data class LineTarget(
    val episodeId: String,
    val en: String,
    val zh: String,
    val startSec: Double,
)

private fun fmtLineTime(sec: Double): String {
    val total = sec.coerceAtLeast(0.0).toInt()
    return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
}

/**
 * 句子长按卡（对齐原型 lineMenuHTML / 真机 mt-sht）：
 * 标题「第 m:ss 这句」+ 引用英中两句 + 复制/记笔记/加书签/从这一句朗读/跳到这一句。
 */
@Composable
fun LineActionSheet(vm: AppViewModel, target: LineTarget, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val ep = vm.episode(target.episodeId)
    val bookmarked = vm.isLineBookmarked(target.episodeId, target.startSec)

    fun jump(play: Boolean) {
        val episode = ep ?: run {
            vm.toast("找不到这一集")
            return
        }
        if (!episode.hasAudio) {
            vm.toast("该集没有可播放的音频或视频地址")
            return
        }
        val ms = (target.startSec.coerceAtLeast(0.0) * 1000.0).toLong()
        val state = vm.playbackState
        val sameEp = state.currentMediaId == episode.id && !state.ended
        if (sameEp) {
            vm.seekTo(ms)
            if (play && !state.isPlaying) vm.togglePlay()
        } else {
            vm.playAndSeek(episode, ms)
        }
    }

    GlassSheet(title = "第 ${fmtLineTime(target.startSec)} 这句", onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Tokens.Accent.copy(alpha = 0.08f))
                .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        ) {
            Text(
                text = target.en,
                color = Tokens.T1,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (target.zh.isNotBlank()) {
                Text(
                    text = target.zh,
                    color = Tokens.T2,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LineActRow(MpIconKind.Book, "复制这一句") {
                clipboard.setText(AnnotatedString(target.en))
                vm.toast("已复制这一句")
                onDismiss()
            }
            if (vm.moduleNotes) {
                LineActRow(MpIconKind.Info, "记一条笔记") {
                    val episode = ep
                    if (episode == null) {
                        vm.toast("找不到这一集")
                    } else {
                        vm.addLineNote(episode, target.en, target.zh)
                    }
                    onDismiss()
                }
                LineActRow(
                    icon = if (bookmarked) MpIconKind.StarFilled else MpIconKind.Star,
                    label = if (bookmarked) "已加为书签 · 点击移除" else "加为书签",
                    tint = if (bookmarked) Tokens.Accent else Tokens.T1,
                ) {
                    val episode = ep
                    if (episode == null) {
                        vm.toast("找不到这一集")
                    } else if (bookmarked) {
                        vm.removeLineBookmark(target.episodeId, target.startSec)
                    } else {
                        vm.addLineBookmark(episode, target.en, target.zh, target.startSec)
                    }
                    onDismiss()
                }
            }
            LineActRow(MpIconKind.Play, "从这一句朗读") {
                jump(play = true)
                onDismiss()
            }
            LineActRow(MpIconKind.Clock, "跳到这一句") {
                jump(play = false)
                onDismiss()
            }
        }
        Text(
            text = "长按句子即可再打开这张卡；点一下句子仍然是从这里播放。",
            color = Tokens.T3,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 4.dp),
        )
    }
}

@Composable
private fun LineActRow(
    icon: MpIconKind,
    label: String,
    tint: androidx.compose.ui.graphics.Color = Tokens.T1,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cleanClick(onClick = onClick)
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Tokens.A06),
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(icon, Modifier.size(18.dp), tint)
        }
        Text(
            text = label,
            color = tint,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        Text(
            text = "›",
            color = Tokens.T3,
            fontSize = 18.sp,
        )
    }
}