package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 全部节目（对应经典封面墙「全部」分段）：整份节目目录，一行一个节目——
 * 封面 + 名称 + 「主播 · 频率 · 分类」+ 未读新单集计数 + 进入箭头；点行进节目详情，返回回发现。
 */
@Composable
fun ExAllShowsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val list = state.allShows
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExIconButton(
                        icon = MpIconKind.Back,
                        contentDescription = "返回",
                        onClick = { send(ExIntent.Back) },
                        size = 42.dp,
                        iconSize = 20.dp,
                    )
                    ExText(
                        text = "全部节目",
                        size = 30.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.6).sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (list.isNotEmpty()) {
                        ExText(
                            text = "${list.size} 档",
                            size = 12.5.sp,
                            weight = FontWeight.Bold,
                            color = p.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (list.isEmpty()) {
                    ExText(
                        text = "还没有节目",
                        size = 14.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        items(list, key = { it.id }, contentType = { "show" }) { card ->
            ExShowListRow(card, onClick = { send(ExIntent.OpenShow(card.id)) })
        }
    }
}

/** 节目行（全部节目 / 我的播客共用）：封面 + 名称 + 副信息 + 未读计数 + 进入箭头。 */
@Composable
internal fun ExShowListRow(
    card: ExShowCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExCover(show = card.show, modifier = Modifier.size(56.dp), shape = RoundedCornerShape(16.dp), monoSize = 17.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = card.name,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = card.meta,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (card.unread > 0) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 22.dp, minHeight = 20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(p.primaryContainer)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = card.unread.toString(),
                    size = 11.5.sp,
                    weight = FontWeight.Bold,
                    color = p.onPrimaryContainer,
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        MpIcon(
            MpIconKind.ChevronDown,
            Modifier.size(16.dp).graphicsLayer { rotationZ = -90f },
            p.onSurfaceFaint,
        )
    }
}