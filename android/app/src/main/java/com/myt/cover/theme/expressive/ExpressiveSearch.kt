package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Image
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind
import kotlinx.coroutines.delay

/** 在线目录检索的输入防抖（同经典 SearchOverlay 的 SEARCH_ONLINE_DEBOUNCE_MS）。 */
private const val SEARCH_ONLINE_DEBOUNCE_MS = 420L

/** 搜索输入占位与无障碍文案：音乐插件关闭时不提音乐 / 歌手 / 专辑。 */
internal fun exSearchPlaceholder(musicAvailable: Boolean): String =
    if (musicAvailable) "搜索音乐、歌手、专辑、节目" else "搜索节目、单集、电台"

/**
 * 搜索页（对齐经典 SearchOverlay）：
 * - 顶栏：关闭搜索 / 玻璃输入框（占位「搜索节目、单集、电台」/ 清除）/ 主色「搜索」胶囊（回车同效）；
 * - 范围芯片：全部 / 节目 / 单集 / 电台 / 在线；
 * - 空关键词：最近搜索（点按即搜 / 单条删除 / 空态）+ 试试搜索（过滤掉已在最近搜索里的词）；
 * - 有词：本地三类命中（节目 / 单集 / 电台，各自 56dp 行 + 右侧类型标签）+ 在线目录命中（右侧「订阅 / 订阅中 / 已订阅」）+
 *   在线等待 / 失败 / 未命中空态；输入停顿 420ms 自动发起在线检索，点最近词 / 点搜索立即发起。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExSearchView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val q = state.searchQuery.trim()
    val musicAvailable = state.extras.musicHomeAvailable
    val collectionDetail = if (musicAvailable) state.searchMusic.detail else null
    val scopes = remember(musicAvailable) {
        ExSearchScope.entries.filter { musicAvailable || !it.isMusicScope }
    }
    val effectiveScope = if (!musicAvailable && state.searchScope.isMusicScope) ExSearchScope.All else state.searchScope
    // 进入搜索页或再次点底栏搜索钮（tick 递增）时聚焦输入框（对齐经典 SearchOverlay 的 FocusRequester）。
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val submitAndDismiss = {
        if (q.isNotEmpty()) send(ExIntent.SubmitSearch(state.searchQuery))
        // 回车 / 点「搜索」提交后收起键盘，结果列表直接露出，不用再手动按返回。
        focusManager.clearFocus()
        keyboard?.hide()
    }
    LaunchedEffect(state.searchFocusTick) { runCatching { focusRequester.requestFocus() } }
    // 输入停顿 420ms 自动在线检索：已对齐（含刚提交 / 点了最近词）或空词时不重复发起。
    LaunchedEffect(q, state.searchOnlineMatched) {
        if (q.isEmpty() || state.searchOnlineMatched) return@LaunchedEffect
        delay(SEARCH_ONLINE_DEBOUNCE_MS)
        send(ExIntent.SearchOnline(q))
    }
    // 音乐走 music-home 插件跨来源检索，与在线目录同样的输入防抖；插件关闭时不发请求、不显示错误。
    LaunchedEffect(q, state.searchMusicMatched, musicAvailable) {
        if (!musicAvailable || q.isEmpty() || state.searchMusicMatched) return@LaunchedEffect
        delay(SEARCH_ONLINE_DEBOUNCE_MS)
        send(ExIntent.SearchMusic(q))
    }
    LaunchedEffect(collectionDetail != null) {
        if (collectionDetail != null) {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    if (collectionDetail != null) {
        MusicCollectionDetailView(
            detail = collectionDetail,
            send = send,
            contentPadding = contentPadding,
            modifier = modifier,
        )
        return
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = "关闭搜索",
                onClick = { send(ExIntent.Back) },
                size = 48.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
            // 对齐 SimpMusic SearchBar：56dp 高、8dp 圆角、surfaceContainerHigh 实底；占位 labelMedium 16sp Bold。
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(p.surfaceHigh)
                    .padding(start = 12.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MpIcon(MpIconKind.Search, Modifier.size(20.dp), p.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        ExText(exSearchPlaceholder(musicAvailable), size = 16.sp, weight = FontWeight.Bold, color = p.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = { send(ExIntent.SetSearchQuery(it)) },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = ExFontFamily, color = p.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Normal),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submitAndDismiss() }),
                        cursorBrush = SolidColor(p.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .semantics { contentDescription = exSearchPlaceholder(musicAvailable) },
                    )
                }
                AnimatedVisibility(
                    visible = state.searchQuery.isNotEmpty(),
                    enter = if (motionOn) {
                        fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
                            expandHorizontally(tween(Motion.CONTROL, easing = Motion.Decel))
                    } else {
                        EnterTransition.None
                    },
                    exit = if (motionOn) {
                        fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                            shrinkHorizontally(tween(Motion.EXIT, easing = Motion.Accel))
                    } else {
                        ExitTransition.None
                    },
                ) {
                    ExIconButton(
                        icon = MpIconKind.Close,
                        contentDescription = "清除搜索",
                        onClick = { send(ExIntent.SetSearchQuery("")) },
                        size = 48.dp,
                        iconSize = 16.dp,
                        glass = false,
                        tint = p.onSurfaceVariant,
                    )
                }
            }
            SearchSubmitPill(enabled = q.isNotEmpty(), modifier = Modifier.testTag("ex-search-pill")) {
                submitAndDismiss()
            }
        }
        // 范围芯片：只列真实可过滤的五档（对齐 SimpMusic 搜索筛选行：top 10、横向 4dp 间距）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(top = 10.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            scopes.forEach { scope ->
                ExChip(
                    text = scope.label,
                    onClick = { send(ExIntent.SearchScope(scope)) },
                    modifier = Modifier.testTag("ex-search-scope-${scope.key}"),
                    selected = effectiveScope == scope,
                )
            }
        }
        // 最近搜索 ↔ 结果列表、范围芯片切换：内容区交叉淡化 + 轻微纵向换位；关闭「界面动效」时直切。
        val bodyKey = if (q.isEmpty()) "recent" else "results:${effectiveScope.key}"
        var lastQuery by remember { mutableStateOf(q) }
        if (q.isNotEmpty()) lastQuery = q
        val bodyModifier = Modifier.fillMaxWidth().weight(1f)
        if (!motionOn) {
            if (q.isEmpty()) {
                SearchRecentList(state, send, bodyModifier)
            } else {
                SearchResultList(state, send, q, effectiveScope, bodyModifier)
            }
        } else {
            AnimatedContent(
                targetState = bodyKey,
                modifier = bodyModifier,
                transitionSpec = {
                    (
                        fadeIn(tween(Motion.BASE, easing = Motion.Decel)) +
                            slideInVertically(tween(Motion.BASE, easing = Motion.Decel)) { it / 28 }
                        ) togetherWith (
                        fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
                            slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { -it / 36 }
                        )
                },
                label = "exSearchBody",
            ) { key ->
                if (key == "recent") {
                    SearchRecentList(state, send, Modifier.fillMaxSize())
                } else {
                    val scope = scopes.firstOrNull { it.key == key.removePrefix("results:") } ?: effectiveScope
                    SearchResultList(state, send, lastQuery, scope, Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** 空关键词：最近搜索（可单条删除）+ 试试搜索芯片。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchRecentList(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "recent-label", contentType = "label") { SearchSectionLabel("最近搜索") }
        if (state.searchRecent.isEmpty()) {
            item(key = "recent-empty", contentType = "status") { SearchStatus("还没有搜索记录") }
        } else {
            items(state.searchRecent, key = { "recent:$it" }, contentType = { "recent" }) { term ->
                SearchRecentRow(
                    term = term,
                    onClick = { send(ExIntent.SubmitSearch(term)) },
                    onDelete = { send(ExIntent.DeleteRecentSearch(term)) },
                    modifier = exAnimateItem(),
                )
            }
        }
        if (state.searchTries.isNotEmpty()) {
            item(key = "tries-label", contentType = "label") { SearchSectionLabel("试试搜索") }
            item(key = "tries-chips", contentType = "tries") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.Top,
                ) {
                    state.searchTries.forEach { term ->
                        ExChip(
                            text = term,
                            onClick = { send(ExIntent.SubmitSearch(term)) },
                            height = 32.dp,
                            horizontalPadding = 12.dp,
                        )
                    }
                }
            }
        }
    }
}

/** 有词结果：按范围过滤的本地命中（节目 / 单集 / 电台）+ 在线命中与等待/失败/空态。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResultList(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    query: String,
    scope: ExSearchScope,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val showsVisible = if (scope == ExSearchScope.All || scope == ExSearchScope.Podcasts) state.searchShows else emptyList()
        val episodesVisible = if (scope == ExSearchScope.All || scope == ExSearchScope.Episodes) {
            state.searchEpisodeHits ?: state.searchResults
        } else {
            emptyList()
        }
        val stationsVisible = if (scope == ExSearchScope.All || scope == ExSearchScope.Radio) state.searchStations else emptyList()
        val onlineRaw = if (scope == ExSearchScope.All || scope == ExSearchScope.Online) state.searchOnline.hits else emptyList()
        // 「全部」里本地已订阅节目优先：在线目录中同名节目不再重复列一遍（切到「在线」仍可看原始目录结果）。
        val onlineVisible = if (scope == ExSearchScope.All) {
            val subscribed = state.searchShows.map { it.name.trim().lowercase() }.toSet()
            onlineRaw.filterNot { it.name.trim().lowercase() in subscribed }
        } else {
            onlineRaw
        }
        val transcriptVisible = if (scope == ExSearchScope.All || scope == ExSearchScope.Episodes) state.searchTranscriptHits else emptyList()
        val transcriptLoading = (scope == ExSearchScope.All || scope == ExSearchScope.Episodes) && state.searchTranscriptLoading
        val musicAvailable = state.extras.musicHomeAvailable
        val musicState = state.searchMusic
        val artistsRaw = if (musicAvailable && (scope == ExSearchScope.All || scope == ExSearchScope.Artists)) musicState.artists else emptyList()
        val albumsRaw = if (musicAvailable && (scope == ExSearchScope.All || scope == ExSearchScope.Albums)) musicState.albums else emptyList()
        // 「全部」里三类音乐结果各自限量，避免挤占播客 / 单集 / 电台结果；切到对应范围看全部。
        val artistsVisible = if (scope == ExSearchScope.All) artistsRaw.take(3) else artistsRaw
        val albumsVisible = if (scope == ExSearchScope.All) albumsRaw.take(5) else albumsRaw
        val musicRaw = if (musicAvailable && (scope == ExSearchScope.All || scope == ExSearchScope.Music)) musicState.hits else emptyList()
        val musicVisible = if (scope == ExSearchScope.All) musicRaw.take(5) else musicRaw
        val musicWaiting = musicAvailable && state.searchMusicWaiting
        val musicError = if (musicAvailable) musicState.error else null
        val localEmpty = showsVisible.isEmpty() && episodesVisible.isEmpty() && stationsVisible.isEmpty()
        val onlineWaiting = state.searchOnlineWaiting
        val onlineError = state.searchOnline.error
        val musicAllEmpty = artistsVisible.isEmpty() && albumsVisible.isEmpty() && musicVisible.isEmpty()
        val musicScopeVisibleEmpty = when (scope) {
            ExSearchScope.Music -> musicVisible.isEmpty()
            ExSearchScope.Artists -> artistsVisible.isEmpty()
            ExSearchScope.Albums -> albumsVisible.isEmpty()
            else -> false
        }
        val musicScopeBlocking = (scope == ExSearchScope.Music || scope == ExSearchScope.Artists || scope == ExSearchScope.Albums) &&
            musicScopeVisibleEmpty && (musicWaiting || musicError != null)

        items(showsVisible, key = { "show:${it.id}" }, contentType = { "show" }) { card ->
            SearchHitRow(
                title = card.name,
                meta = card.meta,
                tag = "节目",
                onClick = { send(ExIntent.OpenShow(card.id)) },
                modifier = exAnimateItem(),
                leading = {
                    ExCover(show = card.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
                },
            )
        }
        items(episodesVisible, key = { "ep:${it.id}" }, contentType = { "episode" }) { ep ->
            SearchHitRow(
                title = ep.episode.title,
                meta = listOf(ep.show.name, ep.episode.dateLabel, ExFormat.clock(ep.durationMs))
                    .filter { it.isNotBlank() }
                    .joinToString(" · "),
                tag = "单集",
                titleMaxLines = 2,
                onClick = { send(ExIntent.OpenEpisodeDetail(ep.id)) },
                modifier = exAnimateItem(),
                leading = {
                    ExCover(show = ep.show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 13.sp)
                },
            )
        }
        items(stationsVisible, key = { "radio:${it.id}" }, contentType = { "radio" }) { station ->
            SearchHitRow(
                title = station.name,
                meta = station.meta.ifBlank { "网络电台" },
                tag = "电台",
                onClick = { send(ExIntent.PlayStation(station.id)) },
                modifier = exAnimateItem(),
                leading = {
                    ExStationTile(
                        name = station.name,
                        artworkUrl = station.artworkUrl,
                        size = 48.dp,
                        monoSize = 15.sp,
                        container = if (station.isLive) p.primary else p.surfaceTop,
                        content = if (station.isLive) p.onPrimary else p.onSurface,
                    )
                },
            )
        }

        // ---- 歌手 ----
        if ((scope == ExSearchScope.All || scope == ExSearchScope.Artists) && artistsVisible.isNotEmpty()) {
            item(key = "artists-label", contentType = "label") { SearchSectionLabel("歌手") }
        }
        if (scope == ExSearchScope.Artists && artistsVisible.isEmpty() && musicWaiting) {
            item(key = "artists-loading", contentType = "status") { SearchStatus("正在搜索歌手…") }
        } else if (scope == ExSearchScope.Artists && artistsVisible.isEmpty() && musicError != null) {
            item(key = "artists-error", contentType = "status") { SearchStatus(musicError) }
        }
        items(artistsVisible, key = { "artist:${it.key}" }, contentType = { "artist" }) { artist ->
            MusicArtistRow(
                artist = artist,
                onClick = {
                    send(
                        ExIntent.OpenMusicArtist(
                            provider = artist.provider,
                            id = artist.id,
                            name = artist.name,
                            coverUrl = artist.coverUrl,
                            subtitle = artist.subtitle,
                        ),
                    )
                },
                modifier = exAnimateItem(),
            )
        }
        if (scope == ExSearchScope.All && artistsRaw.size > artistsVisible.size) {
            item(key = "artists-more", contentType = "status") {
                MusicMoreLink("全部 ${artistsRaw.size} 位歌手") { send(ExIntent.SearchScope(ExSearchScope.Artists)) }
            }
        }

        // ---- 专辑 ----
        if ((scope == ExSearchScope.All || scope == ExSearchScope.Albums) && albumsVisible.isNotEmpty()) {
            item(key = "albums-label", contentType = "label") { SearchSectionLabel("专辑") }
        }
        if (scope == ExSearchScope.Albums && albumsVisible.isEmpty() && musicWaiting) {
            item(key = "albums-loading", contentType = "status") { SearchStatus("正在搜索专辑…") }
        } else if (scope == ExSearchScope.Albums && albumsVisible.isEmpty() && musicError != null) {
            item(key = "albums-error", contentType = "status") { SearchStatus(musicError) }
        }
        items(albumsVisible, key = { "album:${it.key}" }, contentType = { "album" }) { album ->
            MusicAlbumRow(
                album = album,
                onClick = {
                    send(
                        ExIntent.OpenMusicAlbum(
                            provider = album.provider,
                            id = album.id,
                            name = album.name,
                            coverUrl = album.coverUrl,
                            subtitle = album.subtitle,
                        ),
                    )
                },
                modifier = exAnimateItem(),
            )
        }
        if (scope == ExSearchScope.All && albumsRaw.size > albumsVisible.size) {
            item(key = "albums-more", contentType = "status") {
                MusicMoreLink("全部 ${albumsRaw.size} 张专辑") { send(ExIntent.SearchScope(ExSearchScope.Albums)) }
            }
        }

        // ---- 歌曲 ----
        if ((scope == ExSearchScope.All || scope == ExSearchScope.Music) && musicVisible.isNotEmpty()) {
            item(key = "music-label", contentType = "label") { SearchSectionLabel("音乐") }
        }
        if (scope == ExSearchScope.All && localEmpty && musicAllEmpty && musicWaiting) {
            item(key = "music-loading", contentType = "status") { SearchStatus("正在搜索音乐…") }
        } else if (scope == ExSearchScope.All && localEmpty && musicAllEmpty && musicError != null) {
            item(key = "music-error", contentType = "status") { SearchStatus(musicError) }
        }
        if (scope == ExSearchScope.Music && musicVisible.isEmpty() && musicWaiting) {
            item(key = "music-loading", contentType = "status") { SearchStatus("正在搜索音乐…") }
        } else if (scope == ExSearchScope.Music && musicVisible.isEmpty() && musicError != null) {
            item(key = "music-error", contentType = "status") { SearchStatus(musicError) }
        }
        items(musicVisible, key = { "music:${it.key}" }, contentType = { "music" }) { hit ->
            MusicHitRow(
                hit = hit,
                onClick = { send(ExIntent.PlayMusicSearchHit(hit.key)) },
                modifier = exAnimateItem(),
            )
        }
        if (scope == ExSearchScope.All && musicRaw.size > musicVisible.size) {
            item(key = "music-more", contentType = "status") {
                MusicMoreLink("全部 ${musicRaw.size} 首音乐") { send(ExIntent.SearchScope(ExSearchScope.Music)) }
            }
        }

        if ((scope == ExSearchScope.All || scope == ExSearchScope.Episodes) && (transcriptVisible.isNotEmpty() || transcriptLoading)) {
            item(key = "transcript-label", contentType = "label") { SearchSectionLabel("文字稿") }
        }
        if (transcriptLoading && transcriptVisible.isEmpty()) {
            item(key = "transcript-loading", contentType = "status") { SearchStatus("正在检索文字稿…") }
        }
        items(transcriptVisible, key = { "transcript:${it.episodeId}:${it.startSec}" }, contentType = { "transcript" }) { hit ->
            SearchTranscriptRow(
                hit = hit,
                query = query,
                onClick = { send(ExIntent.PlayChapter(hit.episodeId, hit.startSec.toInt())) },
                modifier = exAnimateItem(),
            )
        }
        if ((scope == ExSearchScope.All || scope == ExSearchScope.Online) && onlineVisible.isNotEmpty()) {
            item(key = "online-label", contentType = "label") { SearchSectionLabel("在线节目") }
        }
        if (onlineWaiting && (scope == ExSearchScope.Online || localEmpty)) {
            item(key = "online-loading", contentType = "status") { SearchStatus("正在检索在线目录「$query」…") }
        } else if (onlineError != null && (scope == ExSearchScope.Online || localEmpty)) {
            item(key = "online-error", contentType = "status") { SearchStatus("在线检索失败：$onlineError") }
        }
        items(onlineVisible, key = { "online:${it.feedUrl}" }, contentType = { "online" }) { hit ->
            OnlineHitRow(
                hit = hit,
                onSubscribe = { send(ExIntent.SubscribeOnline(hit.feedUrl)) },
                modifier = exAnimateItem(),
            )
        }

        val allEmpty = localEmpty && transcriptVisible.isEmpty() && !transcriptLoading &&
            onlineVisible.isEmpty() && !onlineWaiting && onlineError == null &&
            artistsVisible.isEmpty() && albumsVisible.isEmpty() &&
            musicVisible.isEmpty() && !musicWaiting && musicError == null
        val emptyInScope = when (scope) {
            ExSearchScope.Online -> onlineVisible.isEmpty() && !onlineWaiting && onlineError == null
            ExSearchScope.Music -> musicVisible.isEmpty() && !musicScopeBlocking
            ExSearchScope.Artists -> artistsVisible.isEmpty() && !musicScopeBlocking
            ExSearchScope.Albums -> albumsVisible.isEmpty() && !musicScopeBlocking
            ExSearchScope.All -> allEmpty
            ExSearchScope.Episodes -> localEmpty && transcriptVisible.isEmpty() && !transcriptLoading
            else -> localEmpty
        }
        if (emptyInScope) {
            item(key = "empty", contentType = "status") {
                Column {
                    SearchStatus("没有匹配「$query」的结果")
                    val showCount = state.searchShows.size
                    val episodeCount = (state.searchEpisodeHits ?: state.searchResults).size +
                        state.searchTranscriptHits.size
                    val stationCount = state.searchStations.size
                    val onlineCount = state.searchOnline.hits.size
                    val musicCount = if (musicAvailable) musicState.hits.size else 0
                    val artistCount = if (musicAvailable) musicState.artists.size else 0
                    val albumCount = if (musicAvailable) musicState.albums.size else 0
                    if (scope != ExSearchScope.All &&
                        (showCount + episodeCount + stationCount + onlineCount + musicCount + artistCount + albumCount) > 0
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (artistCount > 0 && scope != ExSearchScope.Artists && artistsVisible.isEmpty()) {
                                ExChip(text = "歌手 $artistCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Artists)) }, height = 32.dp)
                            }
                            if (albumCount > 0 && scope != ExSearchScope.Albums && albumsVisible.isEmpty()) {
                                ExChip(text = "专辑 $albumCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Albums)) }, height = 32.dp)
                            }
                            if (musicCount > 0 && scope != ExSearchScope.Music && musicVisible.isEmpty()) {
                                ExChip(text = "音乐 $musicCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Music)) }, height = 32.dp)
                            }
                            if (showCount > 0 && scope != ExSearchScope.Podcasts && showsVisible.isEmpty()) {
                                ExChip(text = "节目 $showCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Podcasts)) }, height = 32.dp)
                            }
                            if (episodeCount > 0 && scope != ExSearchScope.Episodes && episodesVisible.isEmpty() && transcriptVisible.isEmpty()) {
                                ExChip(text = "单集 $episodeCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Episodes)) }, height = 32.dp)
                            }
                            if (stationCount > 0 && scope != ExSearchScope.Radio && stationsVisible.isEmpty()) {
                                ExChip(text = "电台 $stationCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Radio)) }, height = 32.dp)
                            }
                            if (onlineCount > 0 && scope != ExSearchScope.Online && onlineVisible.isEmpty()) {
                                ExChip(text = "在线节目 $onlineCount", onClick = { send(ExIntent.SearchScope(ExSearchScope.Online)) }, height = 32.dp)
                            }
                            ExChip(text = "全部", onClick = { send(ExIntent.SearchScope(ExSearchScope.All)) }, height = 32.dp)
                        }
                    }
                }
            }
        }
    }
}

/** 文字稿命中行：时间 + 高亮片段 + 出处（单集 · 节目）；点击从该秒开始播放。 */
@Composable
private fun SearchTranscriptRow(
    hit: ExSearchTranscriptHit,
    query: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val secondary = hit.snippetZh.takeIf { it.isNotBlank() }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 4.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExText(hit.clock, size = 12.5.sp, weight = FontWeight.Bold, color = p.primary)
            Spacer(Modifier.width(8.dp))
            ExText(
                text = listOf(hit.title, hit.showName).filter { it.isNotBlank() }.joinToString(" · "),
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = highlightSnippet(hit.snippet, query, p.primary),
            color = p.onSurface,
            fontSize = 14.5.sp,
            lineHeight = 21.sp,
            fontFamily = ExFontFamily,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        if (secondary != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = highlightSnippet(secondary, query, p.onSurfaceVariant),
                color = p.onSurfaceVariant,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                fontFamily = ExFontFamily,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 在片段中高亮关键词（忽略大小写），其余保持常规字重。 */
private fun highlightSnippet(text: String, query: String, accent: Color): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var i = 0
        val lower = text.lowercase()
        val ql = q.lowercase()
        while (i < text.length) {
            val idx = lower.indexOf(ql, i)
            if (idx < 0) {
                append(text.substring(i))
                break
            }
            if (idx > i) append(text.substring(i, idx))
            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) {
                append(text.substring(idx, idx + q.length))
            }
            i = idx + q.length
        }
    }
}

/** 主色「搜索」胶囊（对齐经典 PrimaryPill「搜索」）。 */
@Composable
private fun SearchSubmitPill(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val bg by animateColorAsState(
        targetValue = if (enabled) p.primary else p.surfaceHigh,
        animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "searchPillBg",
    )
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.95f)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        ExText(
            text = "搜索",
            size = 13.sp,
            weight = FontWeight.Bold,
            color = if (enabled) p.onPrimary else p.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 分段小标题（最近搜索 / 试试搜索 / 在线节目）：低对比、大字距，不加分隔线。 */
@Composable
private fun SearchSectionLabel(text: String) {
    ExText(
        text = text,
        size = 11.5.sp,
        weight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = exPalette().onSurfaceFaint,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

/** 状态行（空记录 / 在线检索中 / 在线失败 / 未命中）：一行低对比文字，不加容器。 */
@Composable
private fun SearchStatus(text: String) {
    ExStateText(
        text = text,
        size = 13.sp,
        weight = FontWeight.Medium,
        color = exPalette().onSurfaceVariant,
        modifier = Modifier.padding(vertical = 10.dp),
    )
}

/** 最近搜索行：时钟 + 词 + 删除键；点行立即搜索。 */
@Composable
private fun SearchRecentRow(
    term: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(start = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MpIcon(MpIconKind.Clock, Modifier.size(16.dp), p.onSurfaceFaint)
        Spacer(Modifier.width(10.dp))
        ExText(
            text = term,
            size = 14.sp,
            weight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = "删除搜索记录",
            onClick = onDelete,
            size = 36.dp,
            iconSize = 14.dp,
            glass = false,
            tint = p.onSurfaceFaint,
        )
    }
}

/** 本地命中行：封面/圆标 + 标题 + 副信息 + 右侧类型标签（节目 / 单集 / 电台）。 */
@Composable
private fun SearchHitRow(
    title: String,
    meta: String,
    tag: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    titleMaxLines: Int = 1,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Column(Modifier.weight(1f)) {
            ExText(text = title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = titleMaxLines, lineHeight = 18.sp)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                ExText(text = meta, size = 11.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
        ExText(text = tag, size = 11.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint, maxLines = 1)
    }
}

@Composable
private fun MusicArtistRow(
    artist: ExMusicArtist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MusicCollectionRow(
        title = artist.name,
        meta = artist.subtitle,
        tag = artist.providerLabel,
        coverUrl = artist.coverUrl,
        fallback = artist.name.take(1),
        circular = true,
        onClick = onClick,
        modifier = modifier.testTag("ex-music-artist-${artist.key}"),
    )
}

@Composable
private fun MusicAlbumRow(
    album: ExMusicAlbum,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MusicCollectionRow(
        title = album.name,
        meta = album.subtitle,
        tag = album.providerLabel,
        coverUrl = album.coverUrl,
        fallback = album.name.take(1),
        circular = false,
        onClick = onClick,
        modifier = modifier.testTag("ex-music-album-${album.key}"),
    )
}

@Composable
private fun MusicCollectionRow(
    title: String,
    meta: String,
    tag: String,
    coverUrl: String,
    fallback: String,
    circular: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MusicRemoteArt(coverUrl = coverUrl, fallback = fallback, circular = circular)
        Column(Modifier.weight(1f)) {
            ExText(text = title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 18.sp)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                ExText(text = meta, size = 11.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
        ExText(text = tag, size = 11.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint, maxLines = 1)
    }
}

@Composable
private fun MusicMoreLink(text: String, onClick: () -> Unit) {
    val p = exPalette()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .exClick(onClick = onClick, pressScale = 0.98f, highlight = 0.04f)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExText(text, size = 12.5.sp, weight = FontWeight.SemiBold, color = p.primary)
    }
}

/** 歌手 / 专辑详情页：返回搜索结果、封面标题、加载态与曲目列表；点曲目起播整张列表队列。 */
@Composable
private fun MusicCollectionDetailView(
    detail: ExMusicCollectionDetail,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("ex-music-detail")
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExIconButton(
                icon = MpIconKind.Back,
                contentDescription = "返回搜索结果",
                onClick = { send(ExIntent.CloseMusicDetail) },
                size = 48.dp,
                iconSize = 20.dp,
                glass = false,
                tint = p.onSurface,
            )
            ExText(detail.kindLabel, size = 18.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "detail-header", contentType = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    MusicRemoteArt(
                        coverUrl = detail.coverUrl,
                        fallback = detail.name.take(1),
                        circular = detail.kind == "artist",
                        modifier = Modifier.size(96.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        ExText(detail.name, size = 20.sp, weight = FontWeight.Bold, maxLines = 2, lineHeight = 26.sp)
                        val meta = listOf(detail.subtitle, detail.providerLabel)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            ExText(meta, size = 12.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 2, lineHeight = 17.sp)
                        }
                    }
                }
            }
            item(key = "detail-label", contentType = "label") {
                SearchSectionLabel(if (detail.kind == "artist") "热门歌曲" else "专辑曲目")
            }
            when {
                detail.loading -> item(key = "detail-loading", contentType = "status") { SearchStatus("正在加载歌曲…") }
                detail.error != null -> item(key = "detail-error", contentType = "status") { SearchStatus(detail.error) }
                detail.tracks.isEmpty() -> item(key = "detail-empty", contentType = "status") { SearchStatus("暂无歌曲") }
                else -> items(detail.tracks, key = { "detail:${it.key}" }, contentType = { "music" }) { hit ->
                    MusicHitRow(
                        hit = hit,
                        onClick = { send(ExIntent.PlayMusicDetailTrack(hit.key)) },
                        modifier = exAnimateItem(),
                    )
                }
            }
        }
    }
}

/** 音乐搜索命中行：专辑封面 + 标题 + 歌手/专辑/时长 + 来源标签；点按起播该曲。 */
@Composable
private fun MusicHitRow(
    hit: ExMusicHit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val duration = if (hit.duration > 0) "${hit.duration / 60}:${(hit.duration % 60).toString().padStart(2, '0')}" else ""
    val meta = listOf(hit.artist, hit.album, duration).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onClick, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MusicHitArt(hit)
        Column(Modifier.weight(1f)) {
            ExText(text = hit.title, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 18.sp)
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                ExText(text = meta, size = 11.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
        ExText(text = hit.providerLabel, size = 11.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint, maxLines = 1)
    }
}

@Composable
private fun MusicHitArt(hit: ExMusicHit) {
    MusicRemoteArt(coverUrl = hit.coverUrl, fallback = hit.title.take(1), circular = false)
}

/** 音乐远程封面（歌曲 / 歌手 / 专辑共用）：加载失败或无图时显示首字占位。 */
@Composable
private fun MusicRemoteArt(
    coverUrl: String,
    fallback: String,
    circular: Boolean,
    modifier: Modifier = Modifier.size(48.dp),
) {
    val p = exPalette()
    val loader = LocalExpressiveArtwork.current
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = coverUrl) {
        value = if (coverUrl.isBlank()) null else runCatching { loader.load(coverUrl) }.getOrNull()
    }
    val shape = if (circular) RoundedCornerShape(50) else RoundedCornerShape(4.dp)
    Box(
        modifier = modifier.clip(shape).background(p.surfaceTop),
        contentAlignment = Alignment.Center,
    ) {
        val image = art
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ExText(
                text = fallback.ifBlank { "♪" },
                size = 16.sp,
                weight = FontWeight.Bold,
                color = p.onSurfaceVariant,
            )
        }
    }
}

/** 在线目录命中行：首两字母圆角标 + 名称 + 作者大写 + 右侧「订阅 / 订阅中 / 已订阅」；点整行等同点订阅。 */
@Composable
private fun OnlineHitRow(hit: ExOnlineHit, onSubscribe: () -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    val canSubscribe = !hit.subscribed && !hit.busy
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .exClick(onClick = onSubscribe, enabled = canSubscribe, pressScale = 0.985f, highlight = 0.04f)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OnlineHitArt(hit)
        Column(Modifier.weight(1f)) {
            ExText(text = hit.name, size = 13.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 18.sp)
            if (hit.artist.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                ExText(text = hit.artist.uppercase(), size = 11.sp, weight = FontWeight.Normal, color = p.onSurfaceVariant, maxLines = 1)
            }
        }
        if (hit.subscribed) {
            ExText(text = "已订阅", size = 12.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant, maxLines = 1)
        } else {
            val subSpec = if (LocalExpressiveMotion.current) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
            val subBg by animateColorAsState(
                targetValue = if (hit.busy) p.surfaceLow else p.surfaceHigh,
                animationSpec = subSpec,
                label = "searchSubBg",
            )
            val subTint by animateColorAsState(
                targetValue = if (hit.busy) p.onSurfaceFaint else p.onSurface,
                animationSpec = subSpec,
                label = "searchSubTint",
            )
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(50))
                    .background(subBg)
                    .exClick(onClick = onSubscribe, enabled = canSubscribe, pressScale = 0.95f)
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                ExStateText(
                    text = if (hit.busy) "订阅中" else "订阅",
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = subTint,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 在线命中封面：有图走 [LocalExpressiveArtwork]（宿主用 vm.chartArtwork），无图 / 加载中落首两字母圆角标。 */
@Composable
private fun OnlineHitArt(hit: ExOnlineHit) {
    val p = exPalette()
    val loader = LocalExpressiveArtwork.current
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = hit.artworkUrl) {
        value = if (hit.artworkUrl.isBlank()) null else runCatching { loader.load(hit.artworkUrl) }.getOrNull()
    }
    Box(
        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(p.surfaceTop),
        contentAlignment = Alignment.Center,
    ) {
        val image = art
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            ExText(
                text = hit.name.trim().take(2).uppercase().ifBlank { "ON" },
                size = 13.sp,
                weight = FontWeight.Bold,
                color = p.onSurface,
                maxLines = 1,
            )
        }
    }
}