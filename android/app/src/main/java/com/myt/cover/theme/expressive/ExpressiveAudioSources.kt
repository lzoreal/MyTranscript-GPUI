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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 插件化音源：搜索音乐 / 有声书、筛选媒体与来源、作品详情音轨播放。
 * 留白与字重分层，不加装饰分隔线；协议与 Windows 端共享同一份内置 JSON。
 */
@Composable
fun ExAudioSourcesView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val plugins = state.audioPlugins
    val pluginFilter = state.audioPluginFilter
    val mediaFilter = state.audioMediaFilter
    val detail = state.audioDetail
    val listState = remember(detail?.pluginId, detail?.id) { LazyListState() }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            ExTopBar(
                title = "音源",
                backContentDescription = "返回设置",
                onBack = { send(ExIntent.Back) },
            )
        }
        if (detail != null) {
            item(key = "detail-head", contentType = "detail-head") {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Row(
                        modifier = Modifier
                            .exClick(onClick = { send(ExIntent.CloseAudioDetail) }, pressScale = 0.96f, highlight = 0.05f)
                            .padding(vertical = 8.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MpIcon(MpIconKind.Back, Modifier.size(15.dp), p.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        ExText("返回结果", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                    }
                    ExText(
                        text = detail.title,
                        size = 21.sp,
                        weight = FontWeight.Bold,
                        maxLines = 3,
                        lineHeight = 27.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    val meta = listOf(detail.artist, detail.album, detail.pluginName)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        ExText(
                            text = meta,
                            size = 13.sp,
                            color = p.onSurfaceVariant,
                            maxLines = 2,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            when {
                state.audioDetailLoading -> item(key = "detail-loading", contentType = "state") {
                    ExThinkingText(
                        text = "正在加载音轨…",
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
                state.audioDetailError != null -> item(key = "detail-error", contentType = "state") {
                    ExText(
                        text = state.audioDetailError.orEmpty(),
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 6,
                        lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
                    )
                }
                state.audioDetailTracks.isEmpty() -> item(key = "detail-empty", contentType = "state") {
                    ExText(
                        text = "没有找到可播放的音轨。",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
                    )
                }
                else -> itemsIndexed(
                    state.audioDetailTracks,
                    key = { i, t -> "track:${t.pluginId}:${t.workId}:${t.id}:$i" },
                    contentType = { _, _ -> "track" },
                ) { index, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .exClick(
                                onClick = { send(ExIntent.PlayAudioTrack(track.pluginId, track.workId, track.id)) },
                                pressScale = 0.985f,
                                highlight = 0.04f,
                            )
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExText(
                            text = (index + 1).toString().padStart(2, '0'),
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            tabularNums = true,
                            modifier = Modifier.width(30.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            ExText(
                                text = track.title,
                                size = 15.sp,
                                weight = FontWeight.SemiBold,
                                maxLines = 2,
                                lineHeight = 20.sp,
                            )
                            val meta = listOf(track.artist, track.durationLabel)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotEmpty()) {
                                ExText(
                                    text = meta,
                                    size = 12.sp,
                                    color = p.onSurfaceVariant,
                                    maxLines = 1,
                                    modifier = Modifier.padding(top = 3.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        MpIcon(MpIconKind.Play, Modifier.size(18.dp), p.primary)
                    }
                }
            }
        } else {
            item(key = "search", contentType = "search") {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(p.surfaceHigh)
                                .padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            MpIcon(MpIconKind.Search, Modifier.size(17.dp), p.onSurfaceVariant)
                            Box(Modifier.weight(1f)) {
                                if (state.audioQuery.isEmpty()) {
                                    ExText(
                                        text = "搜索音乐或有声书…",
                                        size = 14.sp,
                                        color = p.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = state.audioQuery,
                                    onValueChange = { send(ExIntent.SetAudioQuery(it)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { send(ExIntent.SearchAudioSources) }),
                                    textStyle = TextStyle(
                                        fontFamily = ExFontFamily,
                                        color = p.onSurface,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Normal,
                                    ),
                                    cursorBrush = SolidColor(p.primary),
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "搜索音乐或有声书" },
                                )
                            }
                            if (state.audioQuery.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .exClick(onClick = { send(ExIntent.SetAudioQuery("")) }, pressScale = 0.92f, highlight = 0.05f)
                                        .semantics { contentDescription = "清除搜索" },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    MpIcon(MpIconKind.Close, Modifier.size(15.dp), p.onSurfaceVariant)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(50.dp))
                                .background(p.primary)
                                .exClick(onClick = { send(ExIntent.SearchAudioSources) }, pressScale = 0.96f)
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExText("搜索", size = 14.sp, weight = FontWeight.Bold, color = p.onPrimary)
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .exHScrollFade(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExChip("全部", { send(ExIntent.SetAudioMediaFilter("")) }, selected = mediaFilter.isEmpty())
                        ExChip("音乐", { send(ExIntent.SetAudioMediaFilter("music")) }, selected = mediaFilter == "music")
                        ExChip("有声书", { send(ExIntent.SetAudioMediaFilter("audiobook")) }, selected = mediaFilter == "audiobook")
                    }
                    val mediaPlugins = if (mediaFilter.isEmpty()) plugins else plugins.filter { it.media == mediaFilter }
                    if (mediaPlugins.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .exHScrollFade(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExChip("全部音源", { send(ExIntent.SetAudioPluginFilter("")) }, selected = pluginFilter.isEmpty())
                            mediaPlugins.forEach { plugin ->
                                ExChip(
                                    text = plugin.name,
                                    onClick = { send(ExIntent.SetAudioPluginFilter(plugin.id)) },
                                    selected = pluginFilter == plugin.id,
                                )
                            }
                        }
                    }
                }
            }
            when {
                state.audioLoading -> item(key = "loading", contentType = "state") {
                    ExThinkingText(
                        text = "正在搜索…",
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
                else -> {
                    val errorText = state.audioError
                    if (errorText != null) {
                        item(key = "error", contentType = "state") {
                            ExText(
                                text = errorText,
                                size = 13.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                maxLines = 6,
                                lineHeight = 19.sp,
                                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            )
                        }
                    }
                    if (state.audioWorks.isNotEmpty()) {
                        itemsIndexed(
                            state.audioWorks,
                            key = { i, w -> "work:${w.pluginId}:${w.id}:$i" },
                            contentType = { _, _ -> "work" },
                        ) { _, work ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .exClick(
                                        onClick = { send(ExIntent.OpenAudioWork(work.pluginId, work.id)) },
                                        pressScale = 0.985f,
                                        highlight = 0.04f,
                                    )
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(p.surfaceHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ExText(
                                        text = work.title.trim().take(1).ifEmpty { "音" },
                                        size = 17.sp,
                                        weight = FontWeight.SemiBold,
                                        color = p.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    ExText(
                                        text = work.title,
                                        size = 15.sp,
                                        weight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        lineHeight = 20.sp,
                                    )
                                    val meta = listOf(work.artist, work.album, work.pluginName, work.durationLabel)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                    if (meta.isNotEmpty()) {
                                        ExText(
                                            text = meta,
                                            size = 12.sp,
                                            color = p.onSurfaceVariant,
                                            maxLines = 2,
                                            lineHeight = 17.sp,
                                            modifier = Modifier.padding(top = 3.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                if (work.stream.isNotBlank()) {
                                    MpIcon(MpIconKind.Play, Modifier.size(17.dp), p.primary)
                                } else {
                                    MpIcon(MpIconKind.ChevronRight, Modifier.size(17.dp), p.onSurfaceFaint)
                                }
                            }
                        }
                    } else if (errorText == null && state.audioSearched) {
                        item(key = "empty", contentType = "state") {
                            ExText(
                                text = "没有找到结果。",
                                size = 13.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                            )
                        }
                    } else if (!state.audioSearched) {
                        item(key = "hint", contentType = "state") {
                            val names = plugins.joinToString("、") { it.name }
                            ExText(
                                text = if (names.isEmpty()) "暂无可用音源。" else "可用音源：$names",
                                size = 12.5.sp,
                                color = p.onSurfaceVariant,
                                maxLines = 4,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}