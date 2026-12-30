package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import com.myt.cover.ui.Motion
import com.myt.cover.ui.motion.Matter

/**
 * 底栏长按上下文菜单（对齐经典 DockMenu）：四类菜单内容与经典一一对应，只是换成表现力的玻璃卡片 + 无分隔线行。
 *
 * - 浏览（长按「播客」标签）：发现 / 排行榜 / 下载管理 / 收听统计(模块开) / 队列 / 收件箱 / 学习卡片(插件开) / 当前集视频；
 * - 电台（长按「电台」标签）：播客库 / 发现 / 排行榜 / 收听统计 / 下载管理 / 学习卡片；
 * - 搜索（长按「搜索」标签）：清空最近搜索 / 发现 / 排行榜 / 收件箱 / 队列 / 下载管理；
 * - 正在播放（长按迷你胶囊或「全部功能」标签）：
 *   直播电台 → 收藏电台 / 暂停·继续直播 / 打开播放页 / 分享电台；
 *   单集 → 睡眠定时 / 播放速度 / 收藏这一集 / 加入·移出播放队列 / 看文字稿 / 分享这一集 / 下载这一集 / 视频单集 / 查看节目 / 单集详情。
 *
 * 任一行先收起菜单再发意图（与经典菜单「先 onClose 再 vm.xxx」同序）；行尾值带计数（下载 N 集 / 队列 N 集 / 未读 N / 最近搜索 N 条等）。
 */
@Composable
fun ExDockMenuLayer(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    navBottom: Dp,
    modifier: Modifier = Modifier,
) {
    val stateMenu = state.dockMenu
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val matterOn = motionOn && LocalExpressiveMatter.current
    val anchors = LocalExTuckAnchors.current
    val ep = state.nowPlaying
    val live = state.radioOnAir?.takeIf { ep == null }
    // 记录最后一个菜单，退场动画期间继续用它的内容，避免闪空。
    var menu by remember { mutableStateOf(ExDockMenu.Library) }
    if (stateMenu != null) menu = stateMenu
    // 「正在播放」菜单只有在有内容（单集或直播）时才有行可列。
    val hasRows = menu != ExDockMenu.Player || ep != null || live != null
    val visible = stateMenu != null && (stateMenu != ExDockMenu.Player || ep != null || live != null)
    // 收纳（Tuck）：菜单从被长按的 Dock 图标处长出，关闭时收回同一点。
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    var present by remember { mutableStateOf(visible) }
    var lastVisible by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible == lastVisible) return@LaunchedEffect
        lastVisible = visible
        if (visible) {
            present = true
            if (matterOn) {
                progress.snapTo(0f)
                progress.animateTo(1f, Matter.Enter)
            } else if (motionOn) {
                progress.snapTo(0f)
                progress.animateTo(1f, tween(Motion.SLOW, easing = Motion.Decel))
            } else {
                progress.snapTo(1f)
            }
        } else {
            if (motionOn) progress.animateTo(0f, tween(Motion.EXIT, easing = Motion.Accel)) else progress.snapTo(0f)
            present = false
        }
    }
    if (!present || !hasRows) return
    val title = if (menu == ExDockMenu.Player && live != null) "正在直播" else menu.title

    // 先收起菜单再发意图；两段都是同步状态更新，不会闪一下旧页面。
    fun fire(intent: ExIntent) {
        send(ExIntent.CloseDockMenu)
        send(intent)
    }

    val doneDownloads = state.downloads.count { it.done }
    val doneValue = doneDownloads.takeIf { it > 0 }?.let { "$it 集" }
    val unread = state.inboxUnread
    val unreadValue = unread.takeIf { it > 0 }?.let { "$it 未读" }
    val queueValue = state.queue.size.takeIf { it > 0 }?.let { "$it 集" }
    val anchor = anchors.anchorFor(menu)
    var cardWidth by remember { mutableStateOf(1f) }
    var cardBottom by remember { mutableStateOf(0f) }

    ExNoBackdrop {
    Box(modifier.fillMaxSize()) {
        // 透明点按层：点菜单以外的地方收起（不加压暗，弹出菜单是轻量上下文操作）。
        Box(
            modifier = Modifier
                .matchParentSize()
                .testTag("ex-dock-menu-scrim")
                .exClick(onClick = { send(ExIntent.CloseDockMenu) }, role = null, pressScale = 1f, highlight = 0f),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 36.dp)
                .padding(bottom = navBottom + 80.dp)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    val bounds = coords.boundsInRoot()
                    cardWidth = bounds.width.coerceAtLeast(1f)
                    cardBottom = bounds.bottom
                },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val v = progress.value
                        if (matterOn) {
                            val frame = Matter.tuckFrame(v, anchor?.y ?: cardBottom, cardBottom)
                            transformOrigin = TransformOrigin(
                                if (anchor != null) (anchor.x / cardWidth).coerceIn(0f, 1f) else 0.5f,
                                1f,
                            )
                            scaleX = frame.scaleX
                            scaleY = frame.scaleY
                            translationY = frame.translationY
                            alpha = frame.alpha
                        } else {
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            translationY = (1f - v) * 10.dp.toPx()
                            alpha = v.coerceIn(0f, 1f)
                        }
                    }
                    .exGlass(RoundedCornerShape(20.dp), 20.dp)
                    .testTag("ex-dock-menu")
                    // 吞掉卡片空白处的点按，避免穿透到背后的点按层把菜单关掉。
                    .exClick(onClick = {}, role = null, pressScale = 1f, highlight = 0f)
                    .padding(top = 6.dp, bottom = 8.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp).height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(
                    text = title,
                    size = 12.sp,
                    weight = FontWeight.ExtraBold,
                    color = p.onSurfaceVariant,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                ExIconButton(
                    icon = MpIconKind.Close,
                    contentDescription = "关闭菜单",
                    onClick = { send(ExIntent.CloseDockMenu) },
                    size = 34.dp,
                    iconSize = 15.dp,
                    glass = false,
                    tint = p.onSurfaceVariant,
                )
            }
            when (menu) {
                ExDockMenu.Library -> {
                    if (state.moduleDiscover) {
                        ExDockMenuRow(MpIconKind.Grid, "发现") { fire(ExIntent.OpenDiscover) }
                        ExDockMenuRow(MpIconKind.Chart, "排行榜", "本站榜") { fire(ExIntent.OpenChart) }
                    }
                    ExDockMenuRow(MpIconKind.Download, "下载管理", doneValue) { fire(ExIntent.OpenDownloads) }
                    if (state.statsEnabled) {
                        ExDockMenuRow(MpIconKind.Clock, "收听统计") { fire(ExIntent.OpenStats) }
                    }
                    ExDockMenuRow(MpIconKind.List, "队列", queueValue) { fire(ExIntent.OpenQueue) }
                    ExDockMenuRow(MpIconKind.Inbox, "收件箱", unreadValue) { fire(ExIntent.OpenInbox) }
                    if (state.cardsEnabled) {
                        ExDockMenuRow(MpIconKind.Book, "学习卡片", "插件") { fire(ExIntent.OpenCards) }
                    }
                    if (ep != null && state.moduleVideo) {
                        ExDockMenuRow(MpIconKind.Play, if (ep.hasVideo) "播放视频" else "视频单集") {
                            fire(ExIntent.OpenVideo(ep.id))
                        }
                    }
                }
                ExDockMenu.Radio -> {
                    ExDockMenuRow(MpIconKind.List, "播客库") { fire(ExIntent.OpenLibrary) }
                    if (state.moduleDiscover) {
                        ExDockMenuRow(MpIconKind.Grid, "发现") { fire(ExIntent.OpenDiscover) }
                        ExDockMenuRow(MpIconKind.Chart, "排行榜", "本站榜") { fire(ExIntent.OpenChart) }
                    }
                    if (state.statsEnabled) {
                        ExDockMenuRow(MpIconKind.Clock, "收听统计") { fire(ExIntent.OpenStats) }
                    }
                    ExDockMenuRow(MpIconKind.Download, "下载管理", doneValue) { fire(ExIntent.OpenDownloads) }
                    if (state.cardsEnabled) {
                        ExDockMenuRow(MpIconKind.Book, "学习卡片", "插件") { fire(ExIntent.OpenCards) }
                    }
                }
                ExDockMenu.Search -> {
                    val recentCount = state.searchRecent.size
                    ExDockMenuRow(
                        MpIconKind.Close,
                        "清空最近搜索",
                        recentCount.takeIf { it > 0 }?.let { "$it 条" },
                    ) {
                        fire(ExIntent.ClearRecentSearch)
                    }
                    if (state.moduleDiscover) {
                        ExDockMenuRow(MpIconKind.Grid, "发现") { fire(ExIntent.OpenDiscover) }
                        ExDockMenuRow(MpIconKind.Chart, "排行榜", "本站榜") { fire(ExIntent.OpenChart) }
                    }
                    ExDockMenuRow(MpIconKind.Inbox, "收件箱", unreadValue) { fire(ExIntent.OpenInbox) }
                    ExDockMenuRow(MpIconKind.List, "队列", queueValue) { fire(ExIntent.OpenQueue) }
                    ExDockMenuRow(MpIconKind.Download, "下载管理", doneValue) { fire(ExIntent.OpenDownloads) }
                }
                ExDockMenu.Player -> if (live != null) {
                    val fav = live.isFavorite
                    ExDockMenuRow(
                        if (fav) MpIconKind.StarFilled else MpIconKind.Star,
                        if (fav) "取消收藏电台" else "收藏电台",
                    ) {
                        fire(ExIntent.ToggleRadioFavorite(live.id))
                    }
                    ExDockMenuRow(
                        if (state.isPlaying) MpIconKind.Pause else MpIconKind.Play,
                        if (state.isPlaying) "暂停直播" else "继续直播",
                    ) {
                        fire(ExIntent.TogglePlay)
                    }
                    ExDockMenuRow(MpIconKind.Radio, "打开播放页") { fire(ExIntent.OpenRadioPlayer) }
                    ExDockMenuRow(MpIconKind.Share, "分享电台") { fire(ExIntent.ShareStation) }
                } else if (ep != null) {
                    ExDockMenuRow(MpIconKind.Sleep, "睡眠定时", state.sleepLabel ?: "关闭") {
                        fire(ExIntent.ToggleSleepTimer)
                    }
                    ExDockMenuRow(MpIconKind.Speed, "播放速度", ExFormat.speedLabel(state.speed)) {
                        fire(ExIntent.CycleSpeed)
                    }
                    ExDockMenuRow(
                        if (state.liked) MpIconKind.StarFilled else MpIconKind.Star,
                        if (state.liked) "取消收藏这一集" else "收藏这一集",
                    ) {
                        fire(ExIntent.ToggleLiked)
                    }
                    ExDockMenuRow(
                        MpIconKind.List,
                        if (state.inQueue) "移出播放队列" else "加入播放队列",
                        if (state.inQueue) "已在队列" else null,
                    ) {
                        fire(ExIntent.ToggleQueue)
                    }
                    if (state.moduleTranscript) {
                        ExDockMenuRow(MpIconKind.Book, "看文字稿") { fire(ExIntent.OpenTranscript) }
                    }
                    ExDockMenuRow(MpIconKind.Share, "分享这一集") { fire(ExIntent.ShareEpisode(ep.id)) }
                    val dl = state.downloads.firstOrNull { it.id == ep.id }
                    val downloading = !ep.isDownloaded && dl?.downloading == true
                    val dlValue = when {
                        ep.isDownloaded -> "已下载"
                        downloading -> "${(dl!!.fraction.coerceIn(0f, 1f) * 100).toInt()}%"
                        else -> null
                    }
                    ExDockMenuRow(MpIconKind.Download, "下载这一集", dlValue) {
                        // 已下载 / 下载中与经典一致：只收起菜单，不删已下载文件、不重复起下载。
                        if (!ep.isDownloaded && !downloading) fire(ExIntent.ToggleDownload) else send(ExIntent.CloseDockMenu)
                    }
                    if (state.moduleVideo) {
                        ExDockMenuRow(MpIconKind.Play, if (ep.hasVideo) "播放视频" else "视频单集") {
                            fire(ExIntent.OpenVideo(ep.id))
                        }
                    }
                    ExDockMenuRow(MpIconKind.Info, "查看节目", ep.show.name) { fire(ExIntent.OpenShow(ep.show.id)) }
                    ExDockMenuRow(MpIconKind.Info, "单集详情") { fire(ExIntent.OpenEpisodeDetail(ep.id)) }
                }
            }
            }
        }
    }
    }
}

@Composable
private fun ExDockMenuRow(
    icon: MpIconKind,
    label: String,
    value: String? = null,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.05f)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(icon, Modifier.size(18.dp), p.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        ExText(label, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            ExText(value, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceFaint, maxLines = 1)
        }
    }
}