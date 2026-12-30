package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.model.Show
import com.myt.cover.reader.VocabStatus
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private val PageShape = RoundedCornerShape(28.dp)

/**
 * 首页，对齐 SimpMusic HomeScreen 骨架：
 * 56dp 顶栏（头像 → 我的、筛选胶囊、外观切换）
 * + Hero（正在播放 / 继续收听 / 新单集 / 最近更新，按状态自动选片）
 * + 继续收听 / 接下来播放 / 待听聚合 / 新单集 / 你的节目 / 最近更新 / 再听一遍
 * + 收藏与已下载快捷入口 / 发现新节目；筛选态进入对应全量单集列表（仍懒加载）。
 */
@Composable
fun ExHomeView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val theme = LocalExTheme.current
    val (themeOrder, themeHidden) = themeHomeLayout(theme, state.homeModules, state.homeHidden)
    val visibleModules = HomeLayoutRules.visibleLayout(themeOrder, themeHidden)
    val hero = state.hero
    val all = state.homePool
    val heroId = hero?.id
    val used = HashSet<String>().apply {
        heroId?.let(::add)
    }
    // 继续收听：收听日志里听到一半的在库单集，按最近收听倒序最多 5 条（不含 Hero 已在推的那一集）。
    val resumeItems = state.resumeHistory.mapNotNull { it.episode }.filter { it.id !in used }.take(5)
    // 接下来播放：队列里当前集之后的条目（到队尾则从头补），最多 3 条。
    val queueNext = run {
        val q = state.queue
        val curIdx = q.indexOfFirst { it.id == state.nowPlayingId }
        val after = if (curIdx >= 0) q.drop(curIdx + 1) else q
        (after + q.take(curIdx.coerceAtLeast(0))).filter { it.id != state.nowPlayingId }.distinctBy { it.id }.take(3)
    }
    val shows = all.map { it.show }.distinctBy { it.id }
    // 最近更新：每个节目取最新一集（排除 Hero 已推的那一集）。不再另铺「新单集」横滑，
    // 否则同一批节目封面会在 Hero / 新单集 / 你的节目 / 最近更新 里重复出现四次。
    val latest = all.groupBy { it.show.id }.values.mapNotNull { group -> group.firstOrNull { it.id != heroId } }.take(6)
    val replay = state.replayEpisodes.filter { it.id !in used && it.id != heroId }.take(5)
    val newShowCount = all.filter { it.isNew }.map { it.show.id }.distinct().size
    val favCount = state.count(ExHomeFilter.Favorites)
    val dlCount = state.count(ExHomeFilter.Downloaded)
    val filtered = state.homeEpisodes
    // 底栏再点「播客」：列表回到顶部（不重建状态）。
    val listState = rememberLazyListState()
    LaunchedEffect(state.homeScrollTopTick) {
        if (state.homeScrollTopTick > 0) runCatching { listState.scrollToItem(0) }
    }
    // 切筛选：新列表没有「上次看到哪」的语义，回到顶部；旧区段淡出、新区段淡入由各 item 的 exAnimateItem 过渡。
    var lastFilter by remember { mutableStateOf(state.homeFilter) }
    LaunchedEffect(state.homeFilter) {
        if (lastFilter != state.homeFilter) {
            lastFilter = state.homeFilter
            runCatching { listState.scrollToItem(0) }
        }
    }
    // 真实目录 14 节目 × 20 集 = 280 集：必须懒加载，不能整表组合。
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("ex-home-list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(start = ExPageGutter, end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 头像位（SimpMusic HomeAccountButton）：36dp 圆形 → 「我的」。
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(p.surfaceHigh)
                            .exClick(onClick = { send(ExIntent.OpenMe) }, pressScale = 0.94f)
                            .semantics { contentDescription = "我的" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ExGlyph(ExGlyphKind.Headphones, Modifier, p.onSurface, 19.dp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(
                        modifier = Modifier.weight(1f).exHScrollFade(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ExHomeFilter.entries.forEach { f ->
                            ExChip(
                                text = "${f.label} ${state.count(f)}",
                                selected = state.homeFilter == f,
                                onClick = { send(ExIntent.SetFilter(f)) },
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    // 右圆钮（对齐 SimpMusic 顶栏 CreateActions 圆钮）：自定义首页模块 + 外观切换。
                    ExHomeModulesButton(
                        state = state,
                        onClick = { send(ExIntent.OpenHomeModules) },
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(p.surfaceHigh)
                            .exClick(
                                onClick = {
                                    send(
                                        ExIntent.SetAppearance(
                                            if (state.dark) ExAppearance.Light else ExAppearance.Dark
                                        )
                                    )
                                },
                                pressScale = 0.94f,
                            )
                            .semantics { contentDescription = if (state.dark) "切换到亮色" else "切换到暗色" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ExGlyph(
                            kind = if (state.dark) ExGlyphKind.Sun else ExGlyphKind.Moon,
                            modifier = Modifier,
                            tint = p.onSurfaceVariant,
                            size = 18.dp,
                        )
                    }
                }

                // Hero 与筛选态列表互斥：切到「新单集 / 收藏 / 已下载」时列表本身就是完整视图，
                // 不再顶一张与筛选无关的 Hero 卡；筛选态下模块区整体让位给筛选结果。
            }
        }
        if (state.homeFilter != ExHomeFilter.All) {
            item(key = "filter-head", contentType = "section") {
                Column(Modifier.fillMaxWidth().then(exAnimateItem())) {
                    ExSectionHeader(
                        title = state.homeFilter.label,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    if (filtered.isEmpty()) {
                        ExText(
                            "暂无单集",
                            color = p.onSurfaceFaint,
                            size = 13.sp,
                            weight = FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 12.dp),
                        )
                    }
                }
            }
            items(filtered, key = { it.id }, contentType = { "episode" }) { ep ->
                val active = ep.id == state.nowPlayingId
                ExEpisodeRow(
                    episode = ep,
                    active = active,
                    playing = active && state.isPlaying,
                    progress = state.progressOf(ep),
                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                    onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                )
            }
        } else if (all.isEmpty()) {
            item(key = "empty", contentType = "section") {
                Box(Modifier.then(exAnimateItem())) { ExHomeEmpty(state, send) }
            }
        } else {
            // 模块区按用户自定义顺序与开关渲染（默认顺序与历史固定版式一致）。
            var shortcutsShown = false
            visibleModules.forEach { module ->
                when (module) {
                    HomeModule.Hero -> if (hero != null) {
                        item(key = "hero", contentType = "hero") {
                            Box(Modifier.fillMaxWidth().padding(top = 4.dp).then(exAnimateItem())) {
                                ExHeroCard(
                                    episode = hero,
                                    state = state,
                                    onClick = { send(ExIntent.PlayEpisode(hero.id, openPlayer = true)) },
                                    onTogglePlay = {
                                        if (hero.id == state.nowPlayingId) send(ExIntent.TogglePlay)
                                        else send(ExIntent.PlayEpisode(hero.id, openPlayer = false))
                                    },
                                )
                            }
                        }
                    }
                    HomeModule.Resume -> if (resumeItems.isNotEmpty()) {
                        item(key = "resume-head", contentType = "section") {
                            ExSectionHeader(
                                title = "继续收听",
                                modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                trailing = { ExSectionAction("历史", onClick = { send(ExIntent.OpenHistory) }) },
                            )
                        }
                        item(key = "resume-shelf", contentType = "shelf") {
                            when (themeHomeStyle(theme, HomeModule.Resume, state.homeStyles)) {
                                "stack" -> ExHomeResumeStackCard(resumeItems, state, send, modifier = exAnimateItem())
                                "compact" -> ExHomeResumeCompactList(resumeItems, state, send, modifier = exAnimateItem())
                                else -> ExHomeResumeShelf(resumeItems, state, send, modifier = exAnimateItem())
                            }
                        }
                    }
                    HomeModule.Queue -> if (queueNext.isNotEmpty()) {
                        item(key = "queue-head", contentType = "section") {
                            ExSectionHeader(
                                title = "接下来播放",
                                modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                trailing = { ExSectionAction("队列", onClick = { send(ExIntent.OpenQueue) }) },
                            )
                        }
                        item(key = "queue-strip", contentType = "card") {
                            if (themeHomeStyle(theme, HomeModule.Queue, state.homeStyles) == "cards") {
                                ExHomeQueueCards(queueNext, send, modifier = exAnimateItem())
                            } else {
                                ExHomeQueueStrip(queueNext, send, modifier = exAnimateItem())
                            }
                        }
                    }
                    HomeModule.Inbox -> if (state.inboxUnread > 0 && newShowCount > 0) {
                        item(key = "inbox-card", contentType = "card") {
                            ExHomeInboxCard(
                                shows = newShowCount,
                                unread = state.inboxUnread,
                                onClick = { send(ExIntent.OpenInbox) },
                                modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 12.dp).then(exAnimateItem()),
                            )
                        }
                    }
                    HomeModule.Shows -> if (shows.isNotEmpty()) {
                        item(key = "shows-head", contentType = "section") {
                            ExSectionHeader(
                                title = "你的节目",
                                modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                trailing = { ExSectionAction("全部", onClick = { send(ExIntent.OpenAllShows) }) },
                            )
                        }
                        item(key = "shows-shelf", contentType = "shelf") {
                            ExHomeShowShelf(shows, send, modifier = exAnimateItem())
                        }
                    }
                    HomeModule.Latest -> if (latest.isNotEmpty()) {
                        item(key = "latest-head", contentType = "section") {
                            ExSectionHeader(
                                title = "最近更新",
                                modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                trailing = { ExSectionAction("全部", onClick = { send(ExIntent.OpenAllShows) }) },
                            )
                        }
                        itemsIndexed(latest, key = { _, ep -> "latest-${ep.id}" }, contentType = { _, _ -> "episode" }) { _, ep ->
                            val active = ep.id == state.nowPlayingId
                            ExEpisodeRow(
                                episode = ep,
                                active = active,
                                playing = active && state.isPlaying,
                                progress = state.progressOf(ep),
                                modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                            )
                        }
                    }
                    HomeModule.Replay -> if (replay.isNotEmpty()) {
                        item(key = "replay-head", contentType = "section") {
                            ExSectionHeader(
                                title = "再听一遍",
                                modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                            )
                        }
                        item(key = "replay-shelf", contentType = "shelf") {
                            ExHomeEpisodeShelf(replay, state, send, modifier = exAnimateItem())
                        }
                    }
                    HomeModule.Shortcuts -> if (favCount > 0 || dlCount > 0) {
                        shortcutsShown = true
                        item(key = "shortcuts", contentType = "card") {
                            ExHomeShortcuts(
                                favorites = favCount,
                                downloads = dlCount,
                                onFavorites = { send(ExIntent.OpenFavorites) },
                                onDownloads = { send(ExIntent.OpenDownloads) },
                                modifier = Modifier.padding(start = ExPageGutter, end = ExPageGutter, top = 12.dp).then(exAnimateItem()),
                            )
                        }
                    }
                    HomeModule.Discover -> if (state.moduleDiscover) {
                        item(key = "discover", contentType = "card") {
                            ExHomeDiscoverEntry(
                                onClick = { send(ExIntent.OpenDiscover) },
                                modifier = Modifier
                                    .padding(start = ExPageGutter, end = ExPageGutter, top = if (shortcutsShown) 10.dp else 12.dp)
                                    .then(exAnimateItem()),
                            )
                        }
                    }
                    HomeModule.Calendar -> {
                        val cal = state.calendar
                        if (cal.predictions.isNotEmpty()) {
                            item(key = "calendar-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "更新日历",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("日历", onClick = { send(ExIntent.OpenCalendar) }) },
                                )
                            }
                            item(key = "calendar-card", contentType = "card") {
                                if (themeHomeStyle(theme, HomeModule.Calendar, state.homeStyles) == "week") {
                                    ExHomeCalendarWeekCard(
                                        predictions = cal.predictions,
                                        todayMs = cal.todayMs,
                                        onOpenShow = { send(ExIntent.OpenShow(it)) },
                                        onOpenCalendar = { send(ExIntent.OpenCalendar) },
                                        modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                    )
                                } else {
                                    ExHomeCalendarCard(
                                        predictions = cal.predictions,
                                        todayMs = cal.todayMs,
                                        onOpenShow = { send(ExIntent.OpenShow(it)) },
                                        modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                    )
                                }
                            }
                        }
                    }
                    HomeModule.Stats -> {
                        val st = state.stats
                        val hasData = st != null && (
                            st.monthTotalMs > 0L || st.monthFinished > 0 || st.streakDays > 0 ||
                                st.weekBars.any { it.totalMs > 0L }
                            )
                        if (state.moduleStats && st != null && hasData) {
                            item(key = "stats-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "收听小结",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "stats-card", contentType = "card") {
                                when (themeHomeStyle(theme, HomeModule.Stats, state.homeStyles)) {
                                    "ring" -> ExHomeStatsRingCard(
                                        stats = st,
                                        onClick = { send(ExIntent.OpenStats) },
                                        modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                    )
                                    "bars" -> ExHomeStatsBarsCard(
                                        stats = st,
                                        onClick = { send(ExIntent.OpenStats) },
                                        modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                    )
                                    else -> ExHomeStatsCard(
                                        stats = st,
                                        onClick = { send(ExIntent.OpenStats) },
                                        modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                    )
                                }
                            }
                        }
                    }
                    HomeModule.Vocab -> {
                        val learning = if (state.moduleTranscript) {
                            state.vocab.filter { it.status == VocabStatus.Learning }
                        } else {
                            emptyList()
                        }
                        if (learning.isNotEmpty()) {
                            item(key = "vocab-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "复习生词",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("复习", onClick = { send(ExIntent.OpenVocabReview) }) },
                                )
                            }
                            item(key = "vocab-card", contentType = "card") {
                                ExHomeVocabCard(
                                    learning = learning,
                                    onClick = { send(ExIntent.OpenVocabReview) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.Heatmap -> {
                        val st = state.stats
                        if (state.moduleStats && st != null && st.heatDays.any { it.totalMs > 0L }) {
                            item(key = "heatmap-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "收听日历",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "heatmap-card", contentType = "card") {
                                ExHomeHeatmapCard(
                                    heat = st.heatDays,
                                    streakDays = st.streakDays,
                                    onClick = { send(ExIntent.OpenStats) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.Milestone -> {
                        val st = state.stats
                        val hasData = st != null && (st.totalMs > 0L || st.listenedCount > 0 || st.finishedCount > 0)
                        if (state.moduleStats && hasData) {
                            item(key = "milestone-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "收听里程碑",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "milestone-card", contentType = "card") {
                                ExHomeMilestoneCard(
                                    stats = st!!,
                                    onClick = { send(ExIntent.OpenStats) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.Categories -> {
                        val st = state.stats
                        if (state.moduleStats && st != null && st.topShows.isNotEmpty()) {
                            item(key = "categories-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "常听类型",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "categories-card", contentType = "card") {
                                ExHomeCategoriesCard(
                                    topShows = st.topShows,
                                    onClick = { send(ExIntent.OpenStats) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.Achievements -> {
                        val st = state.stats
                        val hasData = st != null && (st.totalMs > 0L || st.listenedCount > 0 || st.finishedCount > 0 || st.streakDays > 0)
                        if (state.moduleStats && hasData) {
                            item(key = "achievements-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "收听成就",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "achievements-card", contentType = "card") {
                                ExHomeAchievementsCard(
                                    stats = st!!,
                                    onClick = { send(ExIntent.OpenStats) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.YearMonths -> {
                        val st = state.stats
                        if (state.moduleStats && st != null && st.yearMonths.any { it.totalMs > 0L }) {
                            item(key = "yearmonths-head", contentType = "section") {
                                ExSectionHeader(
                                    title = "月度节奏",
                                    modifier = Modifier.padding(horizontal = 6.dp).then(exAnimateItem()),
                                    trailing = { ExSectionAction("统计", onClick = { send(ExIntent.OpenStats) }) },
                                )
                            }
                            item(key = "yearmonths-card", contentType = "card") {
                                ExHomeYearMonthsCard(
                                    stats = st,
                                    onClick = { send(ExIntent.OpenStats) },
                                    modifier = Modifier.padding(horizontal = ExPageGutter).then(exAnimateItem()),
                                )
                            }
                        }
                    }
                    HomeModule.RandomPick -> {
                        item(key = "random-pick", contentType = "card") {
                            ExHomeRandomPickBlock(state, send, modifier = exAnimateItem())
                        }
                    }
                }
            }
        }
    }
}

/** 首页空态：未订阅 → 去发现；已订阅但目录暂无单集 → 全部节目。 */
@Composable
private fun ExHomeEmpty(state: ExUiState, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val unsubscribed = state.subscriptionsCount == 0
    // 发现模块关闭时，未订阅空态改指搜索（仍能搜节目并订阅），不把用户带到一个被关掉的页面。
    val toDiscover = unsubscribed && state.moduleDiscover
    val emptyAction = when {
        unsubscribed && state.moduleDiscover -> ExIntent.OpenDiscover
        unsubscribed -> ExIntent.OpenSearch
        else -> ExIntent.OpenAllShows
    }
    Column(
        modifier = Modifier.fillMaxWidth().exEmptyAppear(unsubscribed).padding(horizontal = ExPageGutter, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ExText(
            text = if (unsubscribed) "还没有订阅节目" else "已订阅的节目暂无单集",
            size = 15.sp,
            weight = FontWeight.SemiBold,
            color = p.onSurface,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(p.primary)
                .exClick(
                    onClick = { send(emptyAction) },
                    pressScale = 0.96f,
                )
                .padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = if (toDiscover) "发现节目" else if (unsubscribed) "搜索节目" else "全部节目",
                size = 13.sp,
                weight = FontWeight.SemiBold,
                color = p.onPrimary,
            )
        }
    }
}

/** 首页「继续收听」横滑卡：封面 + 标题 + 进度条 + 剩余时长，点击续播。 */
@Composable
private fun ExHomeResumeShelf(
    items: List<ExEpisode>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    LazyRow(
        modifier = modifier.fillMaxWidth().testTag("ex-home-resume"),
        contentPadding = PaddingValues(horizontal = ExPageGutter),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(items, key = { it.id }, contentType = { "resume" }) { ep ->
            val progress = state.progressOf(ep)
            val elapsed = state.progressMsOf(ep)
            val remain = (ep.durationMs - elapsed).coerceAtLeast(0L)
            val active = ep.id == state.nowPlayingId
            Column(
                modifier = Modifier
                    .width(220.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (active) p.surfaceTop else p.surfaceHigh)
                    .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.97f, highlight = 0.04f)
                    .padding(10.dp)
                    .then(exAnimateItem()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExCover(
                        show = ep.show,
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.size(52.dp),
                        monoSize = 13.sp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        ExText(ep.episode.title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 17.sp)
                        Spacer(Modifier.height(2.dp))
                        ExText(ep.show.name, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ExText(
                        text = if (progress > 0f) ExFormat.remaining(remain) else ExFormat.clock(ep.durationMs),
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    if (ep.isDownloaded) {
                        MpIcon(
                            MpIconKind.Download,
                            Modifier.size(12.dp).semantics { contentDescription = "已下载" },
                            p.primary,
                        )
                    }
                }
            }
        }
    }
}

/** 接下来播放：队列紧凑条（最多 3 条），点任意一条即播。 */
@Composable
private fun ExHomeQueueStrip(
    items: List<ExEpisode>,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .padding(horizontal = ExPageGutter)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceLow)
            .testTag("ex-home-queue")
            .padding(vertical = 4.dp),
    ) {
        items.forEach { ep ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.99f, highlight = 0.04f)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExCover(
                    show = ep.show,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.size(32.dp),
                    monoSize = 10.sp,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    ExText(ep.episode.title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 1)
                    ExText(ep.show.name, size = 11.sp, color = p.onSurfaceVariant, maxLines = 1)
                }
                Spacer(Modifier.width(8.dp))
                ExText(ExFormat.clock(ep.durationMs), size = 11.sp, color = p.onSurfaceVariant)
            }
        }
    }
}

/** 待听聚合卡：订阅节目里的未读新集总数，点开收件箱。 */
@Composable
private fun ExHomeInboxCard(
    shows: Int,
    unread: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(p.secondaryContainer)
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .testTag("ex-home-inbox")
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(
            text = "$shows 个节目有 $unread 集未听",
            size = 14.sp,
            weight = FontWeight.SemiBold,
            color = p.onSecondaryContainer,
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        ExText("查看", size = 12.sp, weight = FontWeight.Bold, color = p.primary)
    }
}

/** 收藏 / 已下载的紧凑数字快捷入口（替代原先两条等宽大横滑架；筛选胶囊仍保留全量列表入口）。 */
@Composable
private fun ExHomeShortcuts(
    favorites: Int,
    downloads: Int,
    onFavorites: () -> Unit,
    onDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ExHomeShortcut(
            count = favorites,
            label = "收藏",
            tag = "ex-home-fav-shortcut",
            onClick = onFavorites,
            modifier = Modifier.weight(1f),
        )
        ExHomeShortcut(
            count = downloads,
            label = "已下载",
            tag = "ex-home-dl-shortcut",
            onClick = onDownloads,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExHomeShortcut(
    count: Int,
    label: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.97f, highlight = 0.04f)
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(count.toString(), size = 22.sp, weight = FontWeight.Bold, color = p.onSurface)
        Spacer(Modifier.width(8.dp))
        ExText(label, size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

/** 发现新节目入口卡。 */
@Composable
private fun ExHomeDiscoverEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(p.surfaceHigh)
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .testTag("ex-home-discover")
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(MpIconKind.Grid, Modifier.size(18.dp), p.primary)
        Spacer(Modifier.width(10.dp))
        ExText("发现新节目", size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        ExText("浏览", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
    }
}

/** 首页横向单集卡（新单集 / 再听一遍）：封面 + 标题 + 节目与日期 + 状态（未读点 / 剩余或时长 / 已下载）。 */
@Composable
private fun ExHomeEpisodeShelf(
    episodes: List<ExEpisode>,
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = ExPageGutter),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(episodes, key = { it.id }, contentType = { "card" }) { ep ->
            val active = ep.id == state.nowPlayingId
            val playing = active && state.isPlaying
            val progress = state.progressOf(ep)
            val elapsed = state.progressMsOf(ep)
            val remain = (ep.durationMs - elapsed).coerceAtLeast(0L)
            Column(
                modifier = Modifier
                    .width(140.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .exClick(onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) }, pressScale = 0.97f, highlight = 0.04f)
                    .then(exAnimateItem()),
            ) {
                Box(Modifier.size(140.dp)) {
                    ExCover(show = ep.show, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxSize(), monoSize = 24.sp)
                    if (progress > 0f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(Color.Black.copy(alpha = 0.28f))
                        ) {
                            Box(
                                Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                                    .background(p.primary)
                            )
                        }
                    }
                    if (active) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(p.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            ExSwapContent(target = playing, contentAlignment = Alignment.Center) { isPlaying ->
                                MpIcon(
                                    kind = if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                                    modifier = Modifier.size(15.dp),
                                    tint = p.onPrimary,
                                )
                            }
                        }
                    }
                }
                ExText(
                    text = ep.episode.title,
                    size = 14.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 2,
                    lineHeight = 19.sp,
                    letterSpacing = (-0.1).sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                ExText(
                    text = listOf(ep.show.name, ep.episode.dateLabel).filter { it.isNotBlank() }.joinToString(" · "),
                    size = 11.5.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 3.dp),
                )
                Row(
                    modifier = Modifier.padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ep.isNew) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                        Spacer(Modifier.width(5.dp))
                    }
                    ExText(
                        text = if (progress > 0f) ExFormat.remaining(remain) else ExFormat.clock(ep.durationMs),
                        size = 11.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (ep.isDownloaded) {
                        Spacer(Modifier.width(6.dp))
                        MpIcon(
                            MpIconKind.Download,
                            Modifier.size(12.dp).semantics { contentDescription = "已下载" },
                            p.primary,
                        )
                    }
                }
            }
        }
    }
}

/** 首页横向节目卡（你的节目）：封面 + 两行节目名，点开节目详情。 */
@Composable
private fun ExHomeShowShelf(shows: List<Show>, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = ExPageGutter),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(shows, key = { it.id }, contentType = { "show" }) { show ->
            Column(
                modifier = Modifier
                    .width(104.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .exClick(onClick = { send(ExIntent.OpenShow(show.id)) }, pressScale = 0.97f, highlight = 0.04f)
                    .then(exAnimateItem()),
            ) {
                ExCover(show = show, shape = RoundedCornerShape(8.dp), modifier = Modifier.size(104.dp), monoSize = 20.sp)
                ExText(
                    text = show.name,
                    size = 13.sp,
                    weight = FontWeight.SemiBold,
                    maxLines = 2,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * Hero 主卡：全出血封面 + 底部 scrim + 状态行（正在播放 / 继续收听 / 新单集 / 最近更新，带进度条与剩余时长）
 * + 20sp Bold 标题/13sp 副标题 + 右下 48dp 播放键。
 * 换片（点了另一集、播完自动接下一条）时新旧两张卡交叉淡入淡出、新卡自下轻抬 10dp；
 * 只有当前（目标）卡的封面保留「封面接力」共享 key，退场旧卡不占 key，避免同屏重复。
 */
@Composable
private fun ExHeroCard(
    episode: ExEpisode,
    state: ExUiState,
    onClick: () -> Unit,
    onTogglePlay: () -> Unit,
) {
    val heroShape = RoundedCornerShape(28.dp)
    val frame = ExHeroFrame(episode, state.heroReason)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ExPageGutter)
            .height(248.dp)
            .clip(heroShape)
            .exClick(onClick = onClick, pressScale = 0.99f, highlight = 0.04f),
    ) {
        if (!LocalExpressiveMotion.current) {
            ExHeroBody(frame, current = true, state = state, onTogglePlay = onTogglePlay)
        } else {
            AnimatedContent(
                targetState = frame,
                contentKey = { it.episode.id },
                transitionSpec = {
                    (
                        fadeIn(tween<Float>(Motion.BASE, easing = Motion.Decel)) +
                            slideInVertically(tween<IntOffset>(Motion.BASE, easing = Motion.Decel)) { it / 24 }
                        ) togetherWith fadeOut(tween<Float>(Motion.EXIT, easing = Motion.Accel))
                },
                label = "exHero",
            ) { shown ->
                ExHeroBody(shown, current = shown.episode.id == episode.id, state = state, onTogglePlay = onTogglePlay)
            }
        }
    }
}

/** Hero 的一帧：片子 + 当时的状态标签（旧卡退场期间仍显示它自己的标签，不被新状态改写）。 */
private data class ExHeroFrame(val episode: ExEpisode, val reason: ExHeroReason)

@Composable
private fun ExHeroBody(
    frame: ExHeroFrame,
    current: Boolean,
    state: ExUiState,
    onTogglePlay: () -> Unit,
) {
    val p = exPalette()
    val episode = frame.episode
    val playingThis = episode.id == state.nowPlayingId
    val playing = playingThis && state.isPlaying
    val show = episode.show
    val elapsed = state.progressMsOf(episode)
    val progress = state.progressOf(episode)
    val remain = (episode.durationMs - elapsed).coerceAtLeast(0L)
    val label = when (frame.reason) {
        ExHeroReason.Playing -> "正在播放"
        ExHeroReason.Resume -> "继续收听"
        ExHeroReason.New -> "新单集"
        ExHeroReason.Latest -> "最近更新"
    }
    val heroShape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxSize().testTag("ex-hero")) {
        ExCover(
            show = show,
            shape = heroShape,
            modifier = Modifier.fillMaxSize().exCoverMorph(show, enabled = current),
            monoSize = 44.sp,
        )
        // 底部 scrim（对齐 SimpMusic smoothScrimBrush 0 → 0.78，startFraction 0.45）。
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Transparent,
                    0.72f to Color.Black.copy(alpha = 0.42f),
                    1f to Color.Black.copy(alpha = 0.78f),
                )
            )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 20.dp, end = 76.dp, bottom = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExText(
                    label,
                    color = Color.White.copy(alpha = 0.82f),
                    size = 13.sp,
                    weight = FontWeight.Normal,
                )
                Spacer(Modifier.weight(1f))
                ExText(
                    text = if (progress > 0f) ExFormat.clock(elapsed) + " · " + ExFormat.remaining(remain) else ExFormat.clock(episode.durationMs),
                    color = Color.White.copy(alpha = 0.82f),
                    size = 11.sp,
                    weight = FontWeight.Normal,
                )
            }
            if (progress > 0f) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.28f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            ExText(
                text = episode.episode.title,
                color = Color.White,
                size = 20.sp,
                weight = FontWeight.Bold,
                maxLines = 2,
                lineHeight = 26.sp,
            )
            ExText(
                text = listOf(show.name, episode.numberLabel).filter { it.isNotEmpty() }.joinToString(" • "),
                color = Color.White.copy(alpha = 0.72f),
                size = 13.sp,
                weight = FontWeight.Normal,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // 右下 48dp 主色播放键（SimpMusic Hero 为封面右下圆形播放）。
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = onTogglePlay, pressScale = 0.94f)
                .semantics { contentDescription = if (playing) "暂停这一集" else "播放这一集" },
            contentAlignment = Alignment.Center,
        ) {
            ExSwapContent(target = playing, contentAlignment = Alignment.Center) { isPlaying ->
                MpIcon(
                    kind = if (isPlaying) MpIconKind.Pause else MpIconKind.Play,
                    modifier = Modifier.size(22.dp),
                    tint = p.onPrimary,
                )
            }
        }
    }
}

/**
 * 单集行，对齐 SimpMusic PodcastEpisodeFullWidthItem：50dp 封面、16sp Bold 标题一行、13sp 副标题一行；
 * 未读新集带主色圆点，下载态带下载图标，有半途进度时在副标题下显示进度条。
 */
@Composable
fun ExEpisodeRow(
    episode: ExEpisode,
    active: Boolean,
    playing: Boolean,
    modifier: Modifier = Modifier,
    progress: Float = 0f,
    onClick: () -> Unit,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp)) {
            ExCover(show = episode.show, modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (episode.isNew && !active) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.primary))
                    Spacer(Modifier.width(6.dp))
                }
                ExText(
                    text = episode.episode.title,
                    size = 16.sp,
                    weight = FontWeight.Bold,
                    maxLines = 1,
                    color = if (active) p.primary else p.onSurface,
                )
            }
            Spacer(Modifier.height(1.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ExText(
                    text = episode.show.name + (if (episode.episode.dateLabel.isNotEmpty()) " • ${episode.episode.dateLabel}" else ""),
                    size = 13.sp,
                    weight = FontWeight.Normal,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (episode.isDownloaded) {
                    Spacer(Modifier.width(6.dp))
                    MpIcon(
                        MpIconKind.Download,
                        Modifier.size(12.dp).semantics { contentDescription = "已下载" },
                        p.primary,
                    )
                }
            }
            if (progress > 0.001f) {
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50)).background(p.surfaceTop)) {
                    Box(
                        Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(2.dp)
                            .clip(RoundedCornerShape(50)).background(p.primary)
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        if (active) {
            ExEqBars(playing = playing, tint = p.primary, height = 16.dp)
        } else {
            ExText(
                text = ExFormat.clock(episode.durationMs),
                size = 11.sp,
                weight = FontWeight.Normal,
                color = p.onSurfaceVariant,
            )
        }
    }
}

/** 迷你播放胶囊：固定悬浮在 Dock 上方，封面 + 进度 + 上一集/播放/下一集。 */
/**
 * 迷你胶囊：对齐 SimpMusic 平底迷你播放器 —— 64dp 实心椭圆胶囊（surfaceHigh/surfaceTop）、
 * 30dp 圆形封面外包 44dp 进度环、标题/节目名两行；右侧 42dp 圆底喜欢键 + 44dp 主色播放键。
 * 左右滑动切上一集/下一集，长按打开底栏菜单，点按回播放页。
 */
@Composable
fun ExMiniBar(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val ep = state.nowPlaying
    // 正在播电台（或电台页已有在播台）时，胶囊必须跟随电台，不能残留上一次播客进度。
    val radioActive = state.radioOnAir != null &&
        (ep == null || state.isPlaying || state.view == ExView.Radio)
    if (ep == null || radioActive) {
        ExRadioMiniBar(state = state, send = send, modifier = modifier)
        return
    }
    val shape = CircleShape
    val pull = LocalExPlayerPull.current
    // 清透玻璃迷你胶囊：不再铺实心白底，真实后景模糊 + 薄白纱 + 细亮边；
    // 喜欢键与搜索钮用同口径的同色系淡叠层，整体像参考稿一样浮在页面上。
    val miniActionFill = if (p.dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.055f)
    val swipeDx = remember(ep.id) { floatArrayOf(0f) }
    val progress = state.progress.coerceIn(0f, 1f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .exMiniPullUp(pull = pull, send = send) { ExIntent.PlayEpisode(ep.id, openPlayer = true) }
            .exFloatingGlass(shape = shape)
            .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .pointerInput(ep.id) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeDx[0] = 0f },
                        onDragEnd = {
                            if (swipeDx[0] > 80f) send(ExIntent.PrevEpisode)
                            else if (swipeDx[0] < -80f) send(ExIntent.NextEpisode)
                            swipeDx[0] = 0f
                        },
                        onDragCancel = { swipeDx[0] = 0f },
                    ) { change, drag ->
                        swipeDx[0] += drag
                        change.consume()
                    }
                }
                .exLongClick(
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Player)) },
                    onClick = { send(ExIntent.PlayEpisode(ep.id, openPlayer = true)) },
                    pressScale = 0.99f,
                    highlight = 0f,
                )
                .testTag("ex-mini-bar-main"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 3.dp.toPx()
                    val arcSize = Size(size.width - sw, size.height - sw)
                    val topLeft = Offset(sw / 2f, sw / 2f)
                    drawArc(
                        color = Color.White.copy(alpha = if (p.dark) 0.18f else 0.55f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = sw, cap = StrokeCap.Round),
                    )
                    if (progress > 0.002f) {
                        drawArc(
                            color = p.primary,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = sw, cap = StrokeCap.Round),
                        )
                    }
                }
                // 牵引：迷你胶囊封面与播放页封面共用同一个共享 key；首页 Hero 恰好是同一档节目时让 Hero 占 key，避免同屏重复。
                val shareWithPlayer = state.view != ExView.Home || state.hero?.show?.id != ep.show.id
                ExCover(
                    show = ep.show,
                    modifier = Modifier.size(30.dp).exCoverMorph(ep.show, enabled = shareWithPlayer),
                    shape = CircleShape,
                    monoSize = 11.sp,
                )
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                ExText(ep.episode.title, size = 14.5.sp, weight = FontWeight.SemiBold, maxLines = 1, lineHeight = 17.sp)
                Spacer(Modifier.height(2.dp))
                ExText(ep.show.name, size = 11.5.sp, color = p.onSurfaceVariant, maxLines = 1, lineHeight = 14.sp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(miniActionFill)
                .exClick(onClick = { send(ExIntent.ToggleLiked) }, pressScale = 0.92f)
                .semantics { contentDescription = if (state.liked) "迷你条取消喜欢" else "迷你条喜欢" },
            contentAlignment = Alignment.Center,
        ) {
            val likedTint by animateColorAsState(
                targetValue = if (state.liked) p.primary else p.onSurface,
                animationSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap(),
                label = "miniLikeTint",
            )
            ExSwapContent(target = state.liked, contentAlignment = Alignment.Center) { liked ->
                ExGlyph(
                    if (liked) ExGlyphKind.HeartFilled else ExGlyphKind.Heart,
                    Modifier,
                    likedTint,
                    20.dp,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        val miniPlayActive = state.isPlaying || state.playStarting
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(p.primary)
                .exClick(onClick = { send(ExIntent.TogglePlay) }, pressScale = 0.92f)
                .semantics { contentDescription = if (miniPlayActive) "迷你条暂停" else "迷你条播放" },
            contentAlignment = Alignment.Center,
        ) {
            ExSwapContent(target = miniPlayActive, contentAlignment = Alignment.Center) { playing ->
                MpIcon(if (playing) MpIconKind.Pause else MpIconKind.Play, Modifier.size(21.dp), p.onPrimary)
            }
            if (state.playStarting) {
                ExPlaySpinnerRing(
                    active = true,
                    color = p.onPrimary,
                    modifier = Modifier.matchParentSize().padding(2.dp),
                    strokeWidth = 1.5.dp,
                )
            }
        }
    }
}

/** 底部导航：主标签胶囊（播客 / 电台 / 发现）+ 独立圆形搜索钮，对齐 SimpMusic 底栏轮廓。 */
@Composable
fun ExDock(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val shape = RoundedCornerShape(32.dp)
    val onHome = state.view == ExView.Home
    val onRadio = state.view == ExView.Radio
    val onDiscover = state.view == ExView.Discover
    val onMusic = state.view == ExView.Music
    val showDiscover = state.moduleDiscover
    val showMusic = state.extras.musicHomeAvailable
    val tabCount = 2 + (if (showDiscover) 1 else 0) + (if (showMusic) 1 else 0)
    val onSearch = state.view == ExView.Search
    val unread = state.inboxUnread
    // 收纳锚点：底栏各图标在根坐标里的位置，浮层与长按菜单从对应图标长出/收回。
    val anchors = LocalExTuckAnchors.current
    val motionOn = LocalExpressiveMotion.current
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val searchTint by animateColorAsState(
        targetValue = if (onSearch) p.primary else p.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "exDockSearchTint",
    )
    // 底栏拆两层：底层是静态实底轨道（ExDockTrackLayer），上层是整枚可移动玻璃（ExDockGlassLens）。
    // 玻璃的位移 / 形变 / 倾角 / 内部高光滞后共用一套阻尼弹簧物理（见 ExpressiveDockGlass.kt），
    // 由同一枚胶囊在三格间连续滑动；从非一级页返回时直接在新格淡入，不横穿整条底栏。
    Row(
        modifier = modifier.fillMaxWidth().height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val activeTab = when {
            onHome -> 0
            onRadio -> 1
            onDiscover && showDiscover -> 2
            onMusic && showMusic -> if (showDiscover) 3 else 2
            else -> -1
        }
        val lensScope = rememberCoroutineScope()
        val lens = remember { ExDockLensDynamics(activeTab.coerceAtLeast(0).toFloat(), lensScope) }
        val presence = remember { Animatable(if (activeTab >= 0) 1f else 0f) }
        LaunchedEffect(activeTab, motionOn) {
            if (activeTab < 0) {
                if (motionOn) {
                    presence.animateTo(0f, tween(Motion.FAST, easing = Motion.Accel))
                } else {
                    presence.snapTo(0f)
                }
            } else {
                val target = activeTab.toFloat()
                if (presence.value < 1f) {
                    // 从非一级页回来：直接在新格淡入，不拖着一枚看不见的玻璃横穿底栏。
                    lens.snapTo(target)
                    if (motionOn) {
                        presence.animateTo(1f, tween(Motion.CONTROL, easing = Motion.Decel))
                    } else {
                        presence.snapTo(1f)
                    }
                } else if (motionOn) {
                    // 位移弹簧先落位；拉伸/倾角/高光滞后等形变脉冲在独立 scope 收尾，中途改目标自动续接。
                    lens.animateTo(target)
                } else {
                    lens.snapTo(target)
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(64.dp),
        ) {
            // 底层：静态底栏轨道（清透玻璃 + 外部柔和投影），不参与移动。
            ExDockTrackLayer(
                shape = shape,
                palette = p,
                modifier = Modifier.matchParentSize(),
            )
            // 上层：轨道内 6dp 横向留白里放可移动玻璃 + 图标文字（文字始终压在玻璃之上，保证可读）。
            BoxWithConstraints(
                modifier = Modifier
                    .matchParentSize()
                    .padding(horizontal = 6.dp)
                    .selectableGroup()
                    .pointerInput(showDiscover, showMusic, activeTab, motionOn) {
                        // 按住底栏左右拖动：玻璃跟手在格间移动，松手吸附到最近格并切换页面。
                        val count = tabCount
                        var dragPos = activeTab.coerceAtLeast(0).toFloat()
                        var lastTime = 0L
                        var dragging = false
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                                dragPos = lens.startDrag()
                                lastTime = 0L
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                if (!dragging) return@detectHorizontalDragGestures
                                change.consume()
                                val slotPx = size.width.toFloat() / count
                                if (slotPx <= 0f) return@detectHorizontalDragGestures
                                dragPos = (dragPos + dragAmount / slotPx).coerceIn(0f, (count - 1).toFloat())
                                val now = change.uptimeMillis
                                val dt = if (lastTime == 0L) 16f else (now - lastTime).coerceIn(1L, 64L).toFloat()
                                lastTime = now
                                val velocity = if (motionOn) (dragAmount / slotPx) / (dt / 1000f) else 0f
                                lens.dragMove(dragPos, velocity)
                            },
                            onDragEnd = {
                                if (dragging) {
                                    dragging = false
                                    val target = dragPos.roundToInt().coerceIn(0, count - 1)
                                    lensScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        lens.endDrag(target.toFloat(), motionOn)
                                    }
                                    if (target != activeTab) {
                                        when (target) {
                                            0 -> send(ExIntent.OpenHome)
                                            1 -> send(ExIntent.OpenRadio)
                                            else -> when {
                                                target == 2 && showDiscover -> send(ExIntent.OpenDiscover)
                                                showMusic -> send(ExIntent.OpenMusic)
                                                else -> send(ExIntent.OpenHome)
                                            }
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                if (dragging) {
                                    dragging = false
                                    val back = activeTab.coerceAtLeast(0).toFloat()
                                    lensScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        lens.endDrag(back, motionOn)
                                    }
                                }
                            },
                        )
                    }
                    .testTag("ex-dock-track"),
                contentAlignment = Alignment.CenterStart,
            ) {
                val slotW = maxWidth / tabCount
                ExDockGlassLens(
                    dynamics = lens,
                    presence = presence,
                    slotWidth = slotW,
                    palette = p,
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                ExDockTab(
                    label = "播客",
                    active = onHome,
                    onClick = { send(ExIntent.OpenHome) },
                    modifier = Modifier.weight(1f).exTuckAnchor(anchors, "podcasts"),
                    icon = { tint -> ExGlyph(ExGlyphKind.Headphones, Modifier, tint, 20.dp) },
                    tint = if (onHome) p.primary else p.onSurfaceVariant,
                    labelColor = if (onHome) p.primary else p.onSurfaceVariant,
                    tag = "ex-dock-podcasts",
                    dot = unread > 0,
                    contentDescription = if (unread > 0) "播客，有 $unread 集未听" else "播客",
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Library)) },
                )
                ExDockTab(
                    label = "电台",
                    active = onRadio,
                    onClick = { send(ExIntent.OpenRadio) },
                    modifier = Modifier.weight(1f).exTuckAnchor(anchors, "radio"),
                    icon = { tint -> MpIcon(MpIconKind.Radio, Modifier.size(19.dp), tint) },
                    tint = if (onRadio) p.primary else p.onSurfaceVariant,
                    labelColor = if (onRadio) p.primary else p.onSurfaceVariant,
                    tag = "ex-dock-radio",
                    contentDescription = "电台",
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Radio)) },
                )
                // 「全部功能」从底栏移到「我的」页（仍保留完整入口浮层），底栏第三格给「发现」直达（模块关闭时收回两格）。
                if (showDiscover) {
                    ExDockTab(
                        label = "发现",
                        active = onDiscover,
                        onClick = { send(ExIntent.OpenDiscover) },
                        modifier = Modifier.weight(1f).exTuckAnchor(anchors, "discover"),
                        icon = { tint -> MpIcon(MpIconKind.Grid, Modifier.size(19.dp), tint) },
                        tint = if (onDiscover) p.primary else p.onSurfaceVariant,
                        labelColor = if (onDiscover) p.primary else p.onSurfaceVariant,
                        tag = "ex-dock-discover",
                        contentDescription = "发现",
                    )
                }
                if (showMusic) {
                    ExDockTab(
                        label = "音乐",
                        active = onMusic,
                        onClick = { send(ExIntent.OpenMusic) },
                        modifier = Modifier.weight(1f).exTuckAnchor(anchors, "music"),
                        icon = { tint -> MpIcon(MpIconKind.Music, Modifier.size(19.dp), tint) },
                        tint = if (onMusic) p.primary else p.onSurfaceVariant,
                        labelColor = if (onMusic) p.primary else p.onSurfaceVariant,
                        tag = "ex-dock-music",
                        contentDescription = "音乐",
                    )
                }
                }
            }
        }
        if (!onSearch) Box(
            modifier = Modifier
                .size(56.dp)
                .exTuckAnchor(anchors, "search")
                .exFloatingGlass(shape = CircleShape)
                .exLongClick(
                    onLongClick = { send(ExIntent.OpenDockMenu(ExDockMenu.Search)) },
                    onClick = { send(ExIntent.OpenSearch) },
                    role = androidx.compose.ui.semantics.Role.Tab,
                    pressScale = 0.94f,
                    highlight = 0.05f,
                )
                .testTag("ex-dock-search")
                .semantics {
                    contentDescription = "搜索"
                    selected = onSearch
                },
            contentAlignment = Alignment.Center,
        ) {
            MpIcon(
                MpIconKind.Search,
                Modifier.size(22.dp),
                searchTint,
            )
        }
    }
}

@Composable
private fun ExDockTab(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit,
    tint: Color,
    labelColor: Color,
    tag: String = "",
    onLongClick: (() -> Unit)? = null,
    dot: Boolean = false,
    contentDescription: String? = null,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val spec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    // 选中图标在指示器滑到下方时轻微放大（1.05，ζ0.78 约 2% 过冲），只让焦点有一点点呼吸感。
    val iconScale by animateFloatAsState(
        targetValue = if (active) 1.05f else 1f,
        animationSpec = if (motionOn) Motion.Spring.Snappy else snap(),
        label = "exDockTabScale",
    )
    // 选中底块由 ExDock 的共享滑动指示器绘制，这里只负责图标 / 文字的着色过渡。
    val iconTint by animateColorAsState(targetValue = tint, animationSpec = spec, label = "exDockTabTint")
    val textTint by animateColorAsState(targetValue = labelColor, animationSpec = spec, label = "exDockTabLabel")
    val base = modifier
        .height(56.dp)
        .clip(RoundedCornerShape(28.dp))
        .semantics {
            selected = active
            if (contentDescription != null) this.contentDescription = contentDescription
        }
    val interaction = if (onLongClick != null) {
        base.exLongClick(
            onLongClick = onLongClick,
            onClick = onClick,
            role = androidx.compose.ui.semantics.Role.Tab,
            pressScale = 0.95f,
            highlight = 0.05f,
        )
    } else {
        base.exClick(onClick = onClick, role = androidx.compose.ui.semantics.Role.Tab, pressScale = 0.95f, highlight = 0.05f)
    }
    Column(
        modifier = interaction.then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                Modifier.graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            ) { icon(iconTint) }
            ExPresenceDot(visible = dot, color = p.primary)
        }
        Spacer(Modifier.height(3.dp))
        ExText(
            text = label,
            color = textTint,
            size = 10.5.sp,
            weight = if (active) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}
