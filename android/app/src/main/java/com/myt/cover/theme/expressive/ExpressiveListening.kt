package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import java.util.Locale

/**
 * 收听模式（对应经典 ListeningScreen）：收起其余界面，只留标题、节目名、进度与播放键；
 * 底部一颗「回到播客」主胶囊。无在播单集时居中提示。
 */
@Composable
fun ExListeningView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val l = state.listening
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExIconButton(
                icon = MpIconKind.ChevronDown,
                contentDescription = "退出收听模式",
                onClick = { send(ExIntent.Back) },
                size = 42.dp,
                iconSize = 19.dp,
            )
            ExText(
                text = "收听模式",
                size = 12.5.sp,
                weight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                color = p.onSurfaceVariant,
            )
        }
        if (l == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                ExText(
                    text = "当前没有正在播放的单集",
                    size = 14.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ExText(
                    text = l.title,
                    size = 24.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                    lineHeight = 31.sp,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
                ExText(
                    text = l.showName,
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Spacer(Modifier.height(40.dp))
                val fraction = (l.positionMs.toFloat() / l.durationMs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.12f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.primary)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ExText(
                        text = exListeningClock(l.positionMs),
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                    ExText(
                        text = "-${exListeningClock((l.durationMs - l.positionMs).coerceAtLeast(0L))}",
                        size = 11.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(32.dp))
                val playCd = if (l.playing) "暂停" else "播放"
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.94f, role = androidx.compose.ui.semantics.Role.Button)
                        .background(p.primary)
                        .semantics { contentDescription = playCd },
                    contentAlignment = Alignment.Center,
                ) {
                    MpIcon(
                        if (l.playing) MpIconKind.Pause else MpIconKind.Play,
                        Modifier.size(30.dp),
                        p.onPrimary,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .height(52.dp)
                .clip(RoundedCornerShape(50))
                .exClick(onClick = { send(ExIntent.Back) }, pressScale = 0.97f)
                .background(p.onSurface.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            ExText(text = "回到播客", size = 15.sp, weight = FontWeight.SemiBold, color = p.onSurface)
        }
    }
}

/** 收听模式时钟：不足一小时 `m:ss`，否则 `h:mm:ss`。 */
internal fun exListeningClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}