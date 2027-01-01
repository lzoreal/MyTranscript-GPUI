package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIconKind

/**
 * 收藏单集（对应经典 `FavoritesScreen`）：目录顺序列出主设置 `favorites` 里的集。
 * 行 = 封面 + 标题（最多两行）+ 节目名 + 尾部取消收藏 ✕；点行起播并进入播放页。
 * 用留白与字重分层，不加卡片容器与分隔线；播放中的一集标题用主色标出。
 */
@Composable
fun ExFavoritesView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val items = state.favorites
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = ExPageGutter,
                end = ExPageGutter,
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
        ) {
            item(key = "header", contentType = "header") {
                ExTopBar(
                    title = "收藏",
                    backContentDescription = "返回播客",
                    onBack = { send(ExIntent.Back) },
                )
            }
            if (items.isEmpty()) {
                item(key = "empty") {
                    Column(
                            Modifier.exEmptyAppear().padding(top = 26.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                        ExText(
                            text = "还没有收藏的单集",
                            size = 14.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                        )
                        if (state.moduleDiscover) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .exGlass(RoundedCornerShape(50), 18.dp)
                                    .exClick(onClick = { send(ExIntent.OpenDiscover) }, pressScale = 0.96f)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ExText("去发现", size = 13.sp, weight = FontWeight.SemiBold, color = p.primary)
                            }
                        }
                    }
                }
            } else {
                item(key = "gap") { Spacer(Modifier.height(8.dp)) }
                items(items, key = { it.id }, contentType = { "favorite" }) { item ->
                    ExFavoriteRow(
                        item = item,
                        active = item.id == state.nowPlayingId,
                        onOpen = { send(ExIntent.PlayEpisode(item.id, openPlayer = true)) },
                        onRemove = { send(ExIntent.Unfavorite(item.id)) },
                        modifier = exAnimateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExFavoriteRow(
    item: ExEpisode,
    active: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val titleTint by animateColorAsState(
        targetValue = if (active) p.primary else p.onSurface,
        animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "favoriteTitleTint",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = onOpen, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExCover(show = item.show, modifier = Modifier.size(50.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = item.episode.title,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 19.5.sp,
                letterSpacing = (-0.15).sp,
                color = titleTint,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = listOf(item.show.name, item.numberLabel).filter { it.isNotEmpty() }.joinToString(" · "),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.size(4.dp))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "取消收藏",
            onClick = onRemove,
            size = 36.dp,
            iconSize = 15.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}