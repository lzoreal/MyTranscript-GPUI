package com.myt.cover.ui

import com.myt.cover.*

import androidx.compose.ui.layout.positionInRoot

import androidx.compose.ui.layout.onGloballyPositioned

import com.myt.cover.feature.ui.liquidGlassBackdrop

import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassBackdrop
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality


import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.myt.cover.AppViewModel
import com.myt.cover.feature.ui.liquidGlassSurface
import com.myt.cover.SLEEP_OPTIONS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.myt.cover.model.Episode
import com.myt.cover.model.Screen
import com.myt.cover.model.Show
import com.myt.cover.playback.ListenOverview
import com.myt.cover.data.OnlinePodcastHit
import com.myt.cover.data.RadioStation
import com.myt.cover.feature.search.LocalSearchResult
import com.myt.cover.feature.search.SearchMatcher

@Composable
fun MeScreen(vm: AppViewModel, onClose: () -> Unit, onOpenSettings: () -> Unit) {
    var showAllFunctions by remember { mutableStateOf(false) }
    val currentShow = vm.currentShow()
    val progressKey = vm.progressMapRevision
    val listenedCount = remember(vm.progress, progressKey) { vm.progress.count { it.value > 5_000L } }
    val feedKey = vm.externalFeedStates
    val dataKey = vm.data
    val overview = remember(vm.listenLog) { vm.listenOverview() }
    val inboxUnread = remember(dataKey, feedKey, vm.subscriptions, vm.inboxReadIds, vm.inboxRemovedIds, vm.autoInbox, vm.inboxSubsOnly) {
        vm.inboxItems().count { it.first.id !in vm.inboxReadIds }
    }
    val historyCount = remember(vm.listenLog) { vm.listenHistory().size }
    BackHandler(enabled = !showAllFunctions, onBack = onClose)
    // M7：记住 Me 列表滚动位置，从子页返回时恢复原处。
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = vm.meScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.meScrollOffset,
    )
    DisposableEffect(Unit) {
        onDispose { vm.saveMeScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    }
        Box(Modifier.fillMaxSize()) {
        InkCanvas {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 108.dp),
            ) {
                item(key = "me-head") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(start = Space.M, end = 18.dp, top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "我的",
                                color = Tokens.T1,
                                fontSize = TypeScale.DisplaySize,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-1.1).sp,
                                lineHeight = 36.sp,
                            )
                        }
                        CircleButton(
                            icon = MpIconKind.Gear,
                            contentDescription = "设置",
                            onClick = onOpenSettings,
                            size = 38.dp,
                            iconSize = 19.dp,
                        )
                    }
                }
                item(key = "me-month") { MeMonthHero(overview) }
                item(key = "me-grid") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.M)
                            .padding(top = 18.dp)
                            .height(78.dp)
                            .clip(RoundedCornerShape(Radius.Card))
                            .background(Tokens.Surface),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MeStatShortcut("$inboxUnread", "收件箱", inboxUnread > 0, Modifier.weight(1f)) { vm.openInbox() }
                        MeStatDivider()
                        MeStatShortcut("${vm.queueIds.size}", "队列", false, Modifier.weight(1f)) { vm.openQueue() }
                        MeStatDivider()
                        MeStatShortcut("$historyCount", "历史", false, Modifier.weight(1f)) { vm.openHistory() }
                        MeStatDivider()
                        MeStatShortcut("${vm.downloadedIds.size}", "下载", false, Modifier.weight(1f)) { vm.openDownloads() }
                    }
                }
                item(key = "me-browse") {
                    MeSection("浏览") {
                        MeLibraryRow(MpIconKind.Grid, "首页", divider = false) { vm.showCoverWall() }
                        MeLibraryRow(MpIconKind.List, "播客库") { vm.selectLibraryView("grid") }
                        if (vm.moduleDiscover) {
                            MeLibraryRow(MpIconKind.Chart, "发现") { vm.openDiscover() }
                        }
                    }
                }
                item(key = "me-library") {
                    MeSection("资料") {
                        MeLibraryRow(MpIconKind.Star, "收藏", vm.favorites.size, divider = false) {
                            vm.openFavorites()
                        }
                        if (vm.moduleNotes) {
                            MeLibraryRow(MpIconKind.Bookmark, "书签", vm.bookmarks.size) {
                                vm.openBookmarks()
                            }
                            MeLibraryRow(MpIconKind.Note, "笔记", vm.notes.size) {
                                vm.openNotes()
                            }
                        }
                    }
                }
                if (vm.moduleStats) {
                    item(key = "me-stats") {
                        MeSection("数据") {
                            MeLibraryRow(MpIconKind.Chart, "统计与回顾", divider = false) {
                                vm.openStats()
                            }
                        }
                    }
                }
                item(key = "me-tools") {
                    MeSection("工具") {
                        if (vm.moduleLocal) {
                            MeLibraryRow(MpIconKind.Folder, "本地文件", divider = vm.moduleLocal) { vm.openLocalFiles() }
                        }
                        MeLibraryRow(MpIconKind.Speed, "收听模式", divider = false) { vm.openListening() }
                    }
                }
                item(key = "me-app") {
                    MeSection("应用") {
                        MeLibraryRow(MpIconKind.Palette, "主题外观", divider = false) {
                            vm.openSettingsPane("theme")
                        }
                        MeLibraryRow(MpIconKind.Gear, "设置") {
                            onOpenSettings()
                        }
                        MeLibraryRow(MpIconKind.More, "全部功能") { showAllFunctions = true }
                    }
                }
            }
        }
        if (showAllFunctions) {
            // M7：从「全部功能」跳转不关闭 Me 层——navigate() 会记录 reopenMeOnBack，子页返回回到 Me。
            AllFunctionsSheet(
                vm = vm,
                onDismiss = { showAllFunctions = false },
                onDismissForJump = { showAllFunctions = false },
            )
        }
    }
}

@Composable
private fun AllFunctionsSheet(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onDismissForJump: () -> Unit,
) {
    val current = vm.currentEpisode()
    GlassSheet(title = "全部功能", onDismiss = onDismiss) {
        // L5：只保留「我的」没有的不常用入口（电台/摘录/卡片/插件/关于），不再重复收藏/书签/笔记/下载/统计/设置。
        SectionLabel("快捷")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AllFuncPill("播放速度 ${formatSpeed(vm.speed)}", MpIconKind.Speed, Modifier.weight(1f)) {
                val opts = AppViewModel.SPEED_OPTIONS
                val next = opts[(opts.indexOfFirst { kotlin.math.abs(it - vm.speed) < 0.01f }.coerceAtLeast(0) + 1) % opts.size]
                vm.applySpeed(next)
                vm.toast("播放速度 ${formatSpeed(next)}")
            }
            AllFuncPill("分享单集", MpIconKind.Share, Modifier.weight(1f)) {
                if (current != null) {
                    onDismissForJump()
                    vm.openEpisodeShare(current.id)
                } else {
                    vm.toast("当前没有正在播放的单集")
                }
            }
            AllFuncPill("添加 RSS", MpIconKind.Plus, Modifier.weight(1f)) {
                onDismissForJump()
                vm.openLibraryAddSheet()
            }
        }

        val nowPlaying = buildList {
            add(AllFuncItem("播放页", MpIconKind.Play) {
                onDismissForJump()
                if (current != null) vm.openPlayer() else vm.toast("当前没有正在播放的单集")
            })
            if (vm.moduleTranscript) {
                add(AllFuncItem("阅读页", MpIconKind.Book) {
                    onDismissForJump()
                    if (current != null) vm.openReader(current.id) else vm.toast("当前没有正在播放的单集")
                })
            }
            if (vm.moduleVideo) {
                add(AllFuncItem("视频播放", MpIconKind.Play) {
                    onDismissForJump()
                    if (current != null) vm.openVideo(current.id) else vm.toast("当前没有正在播放的单集")
                })
            }
        }
        val more = buildList {
            add(AllFuncItem("电台", MpIconKind.Radio) { onDismissForJump(); vm.openRadio() })
            if (vm.moduleNotes) {
                add(AllFuncItem("摘录与笔记", MpIconKind.Quote) { onDismissForJump(); vm.openExcerpts() })
            }
            if (vm.pluginCardsEnabled) {
                add(AllFuncItem("学习卡片页", MpIconKind.Book) { onDismissForJump(); vm.openPluginCards() })
            }
            add(AllFuncItem("内置插件", MpIconKind.Plug) { onDismissForJump(); vm.openSettingsPane("plugin") })
            add(AllFuncItem("关于与诊断", MpIconKind.Info) { onDismissForJump(); vm.openSettingsPane("about") })
        }

        SectionLabel("正在播放")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            nowPlaying.forEach { item ->
                AllFuncPill(item.label, item.icon, Modifier.weight(1f), onClick = item.onClick)
            }
        }
        SectionLabel("更多")
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Space.M)) {
            more.forEachIndexed { index, item ->
                AllFuncRow(item, showDivider = index < more.lastIndex)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

private data class AllFuncItem(val label: String, val icon: MpIconKind, val onClick: () -> Unit)

@Composable
private fun AllFuncRow(item: AllFuncItem, showDivider: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .cleanClick(pressScale = 0.99f) { item.onClick() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MpIcon(item.icon, Modifier.size(18.dp), Tokens.T3)
            Spacer(Modifier.width(14.dp))
            Text(
                text = item.label,
                color = Tokens.T1,
                fontSize = TypeScale.Body,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.1).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (showDivider) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
    }
}

@Composable
private fun AllFuncPill(label: String, icon: MpIconKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(Radius.Pill))
            .background(Tokens.A10)
            .cleanClick(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        MpIcon(icon, Modifier.size(13.dp), Tokens.Accent)
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = Tokens.T1,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 无卡片化分组：仅用留白 + 发丝线分隔，内容本身建立层级。 */
@Composable
private fun MeSection(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.L),
    ) {
        Text(
            text = title,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
            modifier = Modifier.padding(start = Space.M, bottom = 6.dp),
        )
        Column(Modifier.fillMaxWidth(), content = { content() })
    }
}

@Composable
private fun MeLibraryRow(
    icon: MpIconKind,
    label: String,
    count: Int? = null,
    divider: Boolean = true,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (divider) {
            Box(
                Modifier
                    .padding(start = 52.dp, end = Space.M)
                    .fillMaxWidth()
                    .height(0.75.dp)
                    .background(Tokens.Hairline)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .cleanClick(pressScale = 0.985f, onClick = onClick)
                .padding(start = Space.M, end = Space.M),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MpIcon(icon, Modifier.size(18.dp), Tokens.T3)
            Text(
                text = label,
                color = Tokens.T1,
                fontSize = TypeScale.Subtitle,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.15).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (count != null) {
                Text(
                    text = "$count",
                    color = Tokens.T3,
                    fontSize = TypeScale.Label,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
            MpIcon(MpIconKind.Back, Modifier.size(13.dp).rotateChevron(), Tokens.T4)
        }
    }
}

/** 四等分捷径：大数字 + 功能标签，单块表面，不再拆成四张描边卡。 */
@Composable
private fun MeStatShortcut(
    value: String,
    label: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .cleanClick(pressScale = 0.96f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = value,
            color = if (highlight) Tokens.Accent else Tokens.T1,
            fontSize = TypeScale.Headline,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.6).sp,
            lineHeight = 26.sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(
            text = label,
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

@Composable
private fun MeStatDivider() {
    Box(
        Modifier
            .width(0.75.dp)
            .height(28.dp)
            .background(Tokens.Hairline)
    )
}

/** 我的页主视觉：去卡片化的大号等宽数字 + 极细 7 日脉冲 + 四列摘要。 */
@Composable
private fun MeMonthHero(overview: ListenOverview) {
    val totalMinutes = (overview.monthTotalMs / 60_000.0).roundToInt().toLong().coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    val maxMs = overview.weekBars.maxOfOrNull { it.totalMs }?.coerceAtLeast(1L) ?: 1L
    val weekTotalMs = overview.weekBars.sumOf { it.totalMs }
    val weekHours = weekTotalMs / 3_600_000L
    val weekMinutes = ((weekTotalMs % 3_600_000L) / 60_000L).toInt()
    val weekValue = if (weekHours > 0) "${weekHours}时${weekMinutes}分" else "${weekMinutes} 分"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Space.M, end = Space.M, top = Space.M),
    ) {
        Text(
            text = "本月收听",
            color = Tokens.T3,
            fontSize = TypeScale.Meta,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
        Row(
            modifier = Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = "$hours",
                color = Tokens.T1,
                fontSize = TypeScale.Metric,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-2f).sp,
                lineHeight = 54.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "小时",
                color = Tokens.T3,
                fontSize = TypeScale.Caption,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 5.dp, end = 16.dp, bottom = 9.dp),
            )
            Text(
                text = "$minutes",
                color = Tokens.T1,
                fontSize = TypeScale.Metric,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-2f).sp,
                lineHeight = 54.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            Text(
                text = "分钟",
                color = Tokens.T3,
                fontSize = TypeScale.Caption,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 5.dp, bottom = 9.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            overview.weekBars.forEach { bar ->
                val hot = bar.today
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.height(38.dp), contentAlignment = Alignment.BottomCenter) {
                        val frac = (bar.totalMs.toFloat() / maxMs).coerceIn(0f, 1f)
                        val h = if (bar.totalMs <= 0L) 4.dp else (8f + frac * 30f).dp
                        Box(
                            Modifier
                                .width(4.dp)
                                .height(h)
                                .clip(RoundedCornerShape(Radius.Pill))
                                .background(if (hot) Tokens.Accent else Color.White.copy(alpha = 0.20f))
                        )
                    }
                    Text(
                        text = bar.label,
                        color = if (hot) Tokens.Accent else Tokens.T4,
                        fontSize = TypeScale.Meta,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    )
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
                .height(0.75.dp)
                .background(Tokens.Hairline)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
        ) {
            listOf(
                weekValue to "本周",
                "${overview.monthFinished} 集" to "听完",
                "${overview.streakDays} 天" to "连续",
                "${overview.monthRead}" to "读过",
            ).forEach { (value, label) ->
                Column(Modifier.weight(1f)) {
                    Text(
                        text = value,
                        color = Tokens.T1,
                        fontSize = TypeScale.Subtitle,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = label,
                        color = Tokens.T3,
                        fontSize = TypeScale.Meta,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = Tokens.T3,
        fontSize = TypeScale.Meta,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.4.sp,
        modifier = Modifier.padding(start = Space.M, end = Space.M, top = 18.dp, bottom = 6.dp),
    )
}


