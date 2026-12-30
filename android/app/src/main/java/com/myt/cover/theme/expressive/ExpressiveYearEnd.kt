package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.feature.yearend.YearEndArchive
import com.myt.cover.feature.yearend.YearEndEntry
import com.myt.cover.feature.yearend.YearEndList
import com.myt.cover.feature.yearend.YearEndSection
import com.myt.cover.feature.yearend.YearEndShow
import com.myt.cover.feature.yearend.languageLabel
import com.myt.cover.feature.yearend.sourceTypeLabel
import com.myt.cover.feature.yearend.yearEndCardRank
import com.myt.cover.feature.yearend.yearEndDomain
import com.myt.cover.feature.yearend.yearEndIsNumericRank
import com.myt.cover.feature.yearend.yearEndEntryMeta
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIconKind
import java.util.Locale

/**
 * 发现 · 年度榜单档案（对齐 Windows `src/pages/discover/year_end.rs`，全部主题共用的档案逻辑）：
 * - 报头：年份范围 + 原榜 / 节目 / 提及三项统计；
 * - 年份条（全部 + 各年份，附当前语言/类型下的榜数）+ 来源类型 / 语言筛选；
 * - 「全部」按年份分列的纯文字目录（0 封面）；单年聚焦：纯文字榜单索引 + 当前榜头 + 分榜 + 列表懒加载；
 * - 卡片显示名次（排名 / 字母序 / 不排名）、封面（随列表懒加载）、节目资料、订阅态；
 * - 未解析到可用 feed 只读并按 feedStatus 标精确状态；有 show 可点开节目预览（档案资料 + 上榜记录 + RSS 最近 8 集）。
 */
@Composable
fun ExYearEndView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val archive = state.yearEndArchive
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("ex-year-end"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "topbar", contentType = "topbar") {
            ExTopBar(
                title = "",
                backContentDescription = "返回发现",
                onBack = { send(ExIntent.Back) },
                gutter = ExPageGutter,
            )
        }
        if (archive == null) {
            item(key = "loading") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(exAnimateItem())
                        .padding(horizontal = ExPageGutter)
                        .padding(top = 10.dp)
                        .testTag("ye-loading")
                        .semantics { contentDescription = "正在加载年度档案" },
                ) {
                    val wave = rememberExSkeletonWave()
                    Column(Modifier.fillMaxWidth().testTag("ex-skeleton")) {
                        // 报头：标题独立，三项统计的「数字+标签」各自合并为一块。
                        ExSkeletonBlock(
                            modifier = Modifier.width(128.dp).height(23.dp),
                            wave = wave,
                            phase = 0,
                            shape = RoundedCornerShape(6.dp),
                        )
                        Spacer(Modifier.height(13.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            ExSkeletonBlock(Modifier.width(54.dp).height(14.dp), wave = wave, phase = 1, shape = RoundedCornerShape(5.dp))
                            ExSkeletonBlock(Modifier.width(48.dp).height(14.dp), wave = wave, phase = 2, shape = RoundedCornerShape(5.dp))
                            ExSkeletonBlock(Modifier.width(52.dp).height(14.dp), wave = wave, phase = 3, shape = RoundedCornerShape(5.dp))
                        }
                        Spacer(Modifier.height(20.dp))
                        // 年份筛选芯片行：只保留胶囊形，不画文字/描边。
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExSkeletonBlock(Modifier.width(66.dp).height(28.dp), wave = wave, phase = 4, shape = RoundedCornerShape(50))
                            ExSkeletonBlock(Modifier.width(52.dp).height(28.dp), wave = wave, phase = 5, shape = RoundedCornerShape(50))
                            ExSkeletonBlock(Modifier.width(58.dp).height(28.dp), wave = wave, phase = 6, shape = RoundedCornerShape(50))
                            ExSkeletonBlock(Modifier.width(50.dp).height(28.dp), wave = wave, phase = 7, shape = RoundedCornerShape(50))
                        }
                        Spacer(Modifier.height(14.dp))
                        // 榜单行：省略名次数字与订阅键但保留列宽，封面独立，右侧只留标题/元信息两条文字块。
                        val titleWidths = listOf(0.76f, 0.62f, 0.70f)
                        val metaWidths = listOf(0.46f, 0.40f, 0.50f)
                        repeat(3) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Spacer(Modifier.width(28.dp))
                                ExSkeletonBlock(
                                    modifier = Modifier.size(46.dp),
                                    wave = wave,
                                    phase = 8 + row * 3,
                                    shape = RoundedCornerShape(4.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    ExSkeletonBlock(
                                        modifier = Modifier.fillMaxWidth(titleWidths[row]).height(13.dp),
                                        wave = wave,
                                        phase = 9 + row * 3,
                                        shape = RoundedCornerShape(5.dp),
                                    )
                                    ExSkeletonBlock(
                                        modifier = Modifier.fillMaxWidth(metaWidths[row]).height(10.dp),
                                        wave = wave,
                                        phase = 10 + row * 3,
                                    )
                                }
                                Spacer(Modifier.width(52.dp))
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }
        val years = archive.years()
        val lang = state.yeLanguage
        val source = state.yeSourceType
        val subject = state.yeSubject.ifEmpty { "show" }
        val currentYear = if (!state.yeAllYears && state.yeYear != 0 && state.yeYear in years) {
            state.yeYear
        } else {
            years.firstOrNull() ?: 0
        }

        item(key = "masthead") {
            Box(Modifier.fillMaxWidth().then(exAnimateItem())) { ExYeMasthead(archive, years) }
        }
        item(key = "filters") {
            Box(Modifier.fillMaxWidth().then(exAnimateItem())) {
                ExYeFilters(
                    archive = archive,
                    years = years,
                    allYears = state.yeAllYears,
                    currentYear = currentYear,
                    lang = lang,
                    source = source,
                    subject = subject,
                    send = send,
                )
            }
        }

        if (state.yeAllYears) {
            // 「全部」：按年份分列的纯文字目录（0 封面）；点任意一行回到该年并聚焦该榜。
            val filtered = archive.lists.filter {
                it.subjectKey == subject &&
                    (lang.isEmpty() || it.language == lang) &&
                    (source.isEmpty() || it.sourceType == source)
            }
            if (filtered.isEmpty()) {
                item(key = "dir-empty") { ExYeEmpty("该筛选下暂无原榜") }
            } else {
                years.forEach { y ->
                    val rows = filtered.filter { it.year == y }
                    if (rows.isNotEmpty()) {
                        item(key = "dir-head-$y", contentType = "dir-head") {
                            Box(Modifier.fillMaxWidth().then(exAnimateItem())) {
                                ExYeDirectoryHeader(y, rows.size)
                            }
                        }
                        items(rows, key = { "dir-${it.id}" }) { list ->
                            ExYeDirectoryRow(list, send, modifier = exAnimateItem())
                        }
                    }
                }
            }
            return@LazyColumn
        }

        val rail = archive.lists.filter {
            it.year == currentYear &&
                it.subjectKey == subject &&
                (lang.isEmpty() || it.language == lang) &&
                (source.isEmpty() || it.sourceType == source)
        }
        if (rail.isEmpty()) {
            item(key = "rail-empty") { ExYeEmpty("该筛选下暂无原榜") }
            return@LazyColumn
        }
        val selIdx = rail.indexOfFirst { it.id == state.yeListId }.takeIf { it >= 0 } ?: 0
        val list = rail[selIdx]

        item(key = "rail") {
            Box(Modifier.fillMaxWidth().then(exAnimateItem())) {
                ExYeRail(
                    year = currentYear,
                    rail = rail,
                    selIdx = selIdx,
                    send = send,
                )
            }
        }
        if (list.sections.isEmpty()) {
            item(key = "nocontent") { ExYeEmpty("暂无榜单内容") }
            return@LazyColumn
        }
        val sections = list.sections
        val secIdx = state.yeSection.coerceIn(0, sections.size - 1)
        val section = sections[secIdx]

        item(key = "focus-head-${list.id}") {
            Box(Modifier.fillMaxWidth().then(exAnimateItem())) {
                ExYeFocusHead(
                    list = list,
                    rail = rail,
                    selIdx = selIdx,
                    send = send,
                )
            }
        }
        if (sections.size > 1) {
            item(key = "sections-${list.id}") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(exAnimateItem())
                        .exHScrollFade()
                        .padding(horizontal = ExPageGutter)
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    sections.forEachIndexed { i, s ->
                        ExChip(
                            text = "${s.displayTitle ?: "总榜"} ${s.entries.size}",
                            selected = i == secIdx,
                            onClick = { send(ExIntent.SelectYearEndSection(i)) },
                            height = 32.dp,
                            horizontalPadding = 12.dp,
                            modifier = Modifier.testTag("ye-sec-$i"),
                        )
                    }
                }
            }
        }
        // 每行一个 LazyColumn item：仅组合可视区附近的条目并按需加载封面，长榜不再分页。
        itemsIndexed(
            section.entries,
            key = { globalIdx, _ -> "ye-card-${list.id}-$secIdx-$globalIdx" },
            contentType = { _, _ -> "ye-card" },
        ) { globalIdx, entry ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExPageGutter)
                    .then(exAnimateItem())
            ) {
                ExYeCard(
                    list = list,
                    section = section,
                    entry = entry,
                    show = archive.show(entry.showId),
                    globalIdx = globalIdx,
                    top = secIdx == 0 && globalIdx == 0,
                    onFeeds = state.yeOnFeeds,
                    send = send,
                )
            }
        }
    }
}

@Composable
private fun ExYeMasthead(archive: YearEndArchive, years: List<Int>) {
    val p = exPalette()
    val lo = years.lastOrNull()
    val hi = years.firstOrNull()
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 2.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            ExText("年度档案", size = 25.sp, weight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp)
            if (lo != null && hi != null) {
                Spacer(Modifier.width(10.dp))
                ExText(
                    text = "$lo—$hi",
                    size = 11.sp,
                    weight = FontWeight.SemiBold,
                    color = p.primary,
                    letterSpacing = 0.4.sp,
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            ExYeStat("原榜", archive.lists.size)
            ExYeStat("节目", archive.shows.size)
            ExYeStat("提及", archive.entryCount)
        }
    }
}

@Composable
private fun ExYeStat(label: String, value: Int) {
    val p = exPalette()
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ExText(value.toString(), size = 20.sp, weight = FontWeight.Bold, color = p.onSurface)
        ExText(label, size = 10.5.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
    }
}

@Composable
private fun ExYeFilters(
    archive: YearEndArchive,
    years: List<Int>,
    allYears: Boolean,
    currentYear: Int,
    lang: String,
    source: String,
    subject: String,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val filteredTotal = archive.countFor(lang, source, subject)
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(horizontal = ExPageGutter),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("年份", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
            ExChip(
                text = "全部 $filteredTotal",
                selected = allYears,
                onClick = { send(ExIntent.SelectYearEndAll) },
                height = 32.dp,
                horizontalPadding = 11.dp,
                modifier = Modifier.testTag("ye-year-all"),
            )
            years.forEach { y ->
                val count = archive.countForYear(y, lang, source, subject)
                ExChip(
                    text = "$y $count",
                    selected = !allYears && currentYear == y,
                    onClick = { send(ExIntent.SelectYearEndYear(y)) },
                    height = 32.dp,
                    horizontalPadding = 11.dp,
                    modifier = Modifier.testTag("ye-year-$y"),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(horizontal = ExPageGutter)
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("类型", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
            ExChip(
                text = "全部",
                selected = source.isEmpty(),
                onClick = { send(ExIntent.SetYearEndSource("")) },
                height = 30.dp,
                horizontalPadding = 11.dp,
                modifier = Modifier.testTag("ye-source-all"),
            )
            archive.presentSourceTypes().forEach { type ->
                ExChip(
                    text = sourceTypeLabel(type),
                    selected = source == type,
                    onClick = { send(ExIntent.SetYearEndSource(type)) },
                    height = 30.dp,
                    horizontalPadding = 11.dp,
                    modifier = Modifier.testTag("ye-source-$type"),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(horizontal = ExPageGutter)
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("对象", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
            listOf("show" to "节目", "episode" to "单集", "channel" to "频道").forEach { (value, label) ->
                ExChip(
                    text = label,
                    selected = subject == value,
                    onClick = { send(ExIntent.SetYearEndSubject(value)) },
                    height = 30.dp,
                    horizontalPadding = 11.dp,
                    modifier = Modifier.testTag("ye-subject-$value"),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .exHScrollFade()
                .padding(horizontal = ExPageGutter)
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText("语言", size = 10.5.sp, weight = FontWeight.SemiBold, color = p.onSurfaceFaint)
            listOf("" to "全部", "zh" to "中文", "en" to "英文").forEach { (value, label) ->
                ExChip(
                    text = label,
                    selected = lang == value,
                    onClick = { send(ExIntent.SetYearEndLanguage(value)) },
                    height = 30.dp,
                    horizontalPadding = 11.dp,
                    modifier = Modifier.testTag("ye-lang-${value.ifEmpty { "all" }}"),
                )
            }
        }
    }
}

@Composable
private fun ExYeEmpty(text: String) {
    val p = exPalette()
    ExText(
        text = text,
        size = 12.5.sp,
        weight = FontWeight.Medium,
        color = p.onSurfaceFaint,
        modifier = Modifier.fillMaxWidth().exEmptyAppear(text).padding(horizontal = ExPageGutter, vertical = 40.dp),
    )
}

@Composable
private fun ExYeRail(
    year: Int,
    rail: List<YearEndList>,
    selIdx: Int,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    LazyRow(
        modifier = Modifier.fillMaxWidth().testTag("ye-rail"),
        contentPadding = PaddingValues(horizontal = ExPageGutter),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(rail, key = { "ye-rail-${it.id}" }) { list ->
            val idx = rail.indexOf(list)
            val active = idx == selIdx
            val motionOn = LocalExpressiveMotion.current
            val spec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
            val bg by animateColorAsState(
                targetValue = if (active) p.primary.copy(alpha = 0.14f) else Color.Transparent,
                animationSpec = spec,
                label = "yeRailBg",
            )
            val titleTint by animateColorAsState(
                targetValue = if (active) p.onSurface else p.onSurfaceVariant,
                animationSpec = spec,
                label = "yeRailTitle",
            )
            val outletTint by animateColorAsState(
                targetValue = if (active) p.primary else p.primary.copy(alpha = 0.68f),
                animationSpec = spec,
                label = "yeRailOutlet",
            )
            Column(
                modifier = Modifier
                    .then(exAnimateItem())
                    .widthIn(min = 128.dp, max = 168.dp)
                    .heightIn(min = 58.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .exClick(
                        onClick = { send(ExIntent.SelectYearEndList(list.id)) },
                        pressScale = 0.97f,
                        highlight = 0.04f,
                    )
                    .semantics { contentDescription = "${list.outlet} ${list.year} ${list.title}" }
                    .testTag("ye-rail-${list.id}")
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExText(
                        text = list.outlet.uppercase(Locale.ROOT),
                        size = 9.5.sp,
                        weight = FontWeight.Bold,
                        color = outletTint,
                        maxLines = 1,
                        letterSpacing = 0.3.sp,
                        modifier = Modifier.weight(1f),
                    )
                    ExText(
                        text = "${list.entryCount} 条",
                        size = 9.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                    )
                }
                ExText(
                    text = list.title.ifBlank { "${list.outlet} $year" },
                    size = 12.5.sp,
                    weight = FontWeight.SemiBold,
                    color = titleTint,
                    maxLines = 2,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun ExYeFocusHead(
    list: YearEndList,
    rail: List<YearEndList>,
    selIdx: Int,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val domain = yearEndDomain(list.url)
    val covered = list.coveredCount
    val total = list.totalCount
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 14.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(
                    text = list.outlet.uppercase(Locale.ROOT),
                    size = 10.5.sp,
                    weight = FontWeight.Bold,
                    color = p.primary,
                    maxLines = 1,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                ExText(
                    text = " · ${list.year}",
                    size = 10.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.primary.copy(alpha = 0.82f),
                    maxLines = 1,
                )
            }
            if (rail.size > 1) {
                ExText(
                    text = "%02d / %02d".format(selIdx + 1, rail.size),
                    size = 10.5.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.padding(start = 6.dp),
                )
                ExYeStepButton("‹", enabled = selIdx > 0, description = "上一份原榜", tag = "ye-prev-list") {
                    send(ExIntent.SelectYearEndList(rail[selIdx - 1].id))
                }
                ExYeStepButton("›", enabled = selIdx < rail.size - 1, description = "下一份原榜", tag = "ye-next-list") {
                    send(ExIntent.SelectYearEndList(rail[selIdx + 1].id))
                }
            }
        }
        ExText(
            text = list.title,
            size = 23.sp,
            weight = FontWeight.Bold,
            lineHeight = 28.sp,
            letterSpacing = (-0.3).sp,
            maxLines = 3,
            modifier = Modifier.padding(top = 5.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExText(
                text = "${list.languageLabel} · ${list.sourceTypeLabel} · ${list.kindLabel}",
                size = 10.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant,
                maxLines = 2,
                lineHeight = 14.sp,
                modifier = Modifier.weight(1f).padding(top = 4.dp),
            )
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                ExText(
                    text = "收录 $covered / $total",
                    size = 10.5.sp,
                    weight = FontWeight.SemiBold,
                    color = if (list.partial) p.primary else p.onSurfaceVariant,
                    maxLines = 1,
                )
                if (domain.isNotEmpty()) {
                    ExText(
                        text = "原榜 $domain ↗",
                        size = 10.5.sp,
                        weight = FontWeight.SemiBold,
                        color = p.primary.copy(alpha = 0.86f),
                        maxLines = 1,
                        modifier = Modifier
                            .testTag("ye-source-link")
                            .exClick(
                                onClick = { send(ExIntent.OpenYearEndLink(list.url)) },
                                pressScale = 0.96f,
                                highlight = 0.05f,
                            )
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExYeStepButton(glyph: String, enabled: Boolean, description: String, tag: String? = null, onClick: () -> Unit) {
    val p = exPalette()
    Box(
        modifier = Modifier
            .size(34.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .exClick(onClick = onClick, enabled = enabled, pressScale = 0.92f, highlight = 0.05f)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        ExText(
            text = glyph,
            size = 20.sp,
            weight = FontWeight.Medium,
            color = if (enabled) p.onSurface else p.onSurface.copy(alpha = 0.24f),
        )
    }
}

@Composable
private fun ExYeCard(
    list: YearEndList,
    section: YearEndSection,
    entry: YearEndEntry,
    show: YearEndShow?,
    globalIdx: Int,
    top: Boolean,
    onFeeds: Set<String>,
    send: (ExIntent) -> Unit,
) {
    val p = exPalette()
    val rankLabel = yearEndCardRank(entry, section, list, globalIdx)
    val numeric = yearEndIsNumericRank(rankLabel)
    val showList = list.isShowList
    val feed = show?.feedUrl.orEmpty()
    val canSub = showList && show?.subscribable == true
    val on = canSub && yearEndFeedKey(feed) in onFeeds
    val cardModifier = Modifier
        .fillMaxWidth()
        .then(
            if (showList && show != null) {
                Modifier.exClick(
                    onClick = { send(ExIntent.OpenYearEndShow(show.id)) },
                    pressScale = 0.99f,
                    highlight = 0.035f,
                )
            } else {
                Modifier
            }
        )
        .testTag("ye-card-$globalIdx")
        .padding(vertical = 7.dp)
    Row(
        modifier = cardModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExText(
            text = rankLabel,
            size = if (numeric) 18.sp else 15.sp,
            weight = if (numeric) FontWeight.Bold else FontWeight.Normal,
            color = if (top) p.primary else p.onSurfaceFaint,
            maxLines = 1,
            modifier = Modifier.width(28.dp),
        )
        ExYeCover(
            url = show?.artwork,
            name = entry.name,
            size = 46.dp,
            radius = 4.dp,
            large = false,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ExText(
                text = entry.name,
                size = 13.5.sp,
                weight = FontWeight.SemiBold,
                color = if (top) p.onSurface else p.onSurface.copy(alpha = 0.92f),
                maxLines = 2,
                lineHeight = 17.sp,
            )
            ExText(
                text = if (showList) yearEndEntryMeta(show, entry) else entry.subtitle.ifBlank { list.subjectLabel },
                size = 10.5.sp,
                weight = FontWeight.Medium,
                color = p.onSurfaceVariant.copy(alpha = 0.86f),
                maxLines = 1,
            )
        }
        val actionKey = when {
            !showList -> "subject"
            entry.isPiece -> "piece"
            !canSub -> "status"
            on -> "subscribed"
            else -> "subscribe"
        }
        Box(
            modifier = Modifier.widthIn(min = 48.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            ExSwapContent(target = actionKey, contentAlignment = Alignment.CenterEnd) { key ->
                when (key) {
                    "subject" -> ExText(
                        text = if (entry.isPiece) entry.entryTypeLabel else list.subjectLabel,
                        size = 10.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                    "piece" -> ExText(
                        text = entry.entryTypeLabel,
                        size = 10.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                    "status" -> ExText(
                        text = show?.feedStatusLabel ?: "待匹配",
                        size = 10.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceFaint,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                    "subscribed" -> ExText(
                        text = "已订阅",
                        size = 11.sp,
                        weight = FontWeight.SemiBold,
                        color = p.primary,
                        maxLines = 1,
                        modifier = Modifier.testTag("ye-subscribed-$globalIdx"),
                    )
                    else -> Box(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(p.primary.copy(alpha = 0.14f))
                            .exClick(
                                onClick = { send(ExIntent.SubscribeYearEndShow(feed, show?.name ?: entry.name)) },
                                pressScale = 0.94f,
                                highlight = 0.06f,
                            )
                            .testTag("ye-subscribe-$globalIdx")
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText("订阅", size = 11.5.sp, weight = FontWeight.Bold, color = p.primary, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExYeDirectoryHeader(year: Int, count: Int) {
    val p = exPalette()
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ExText(year.toString(), size = 22.sp, weight = FontWeight.Bold, letterSpacing = (-0.2).sp)
        ExText(
            text = "$count 份原榜",
            size = 10.5.sp,
            weight = FontWeight.Medium,
            color = p.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp),
        )
    }
}

@Composable
private fun ExYeDirectoryRow(list: YearEndList, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .exClick(
                onClick = { send(ExIntent.SelectYearEndList(list.id)) },
                pressScale = 0.99f,
                highlight = 0.035f,
            )
            .testTag("ye-dir-${list.id}")
            .padding(horizontal = ExPageGutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        ExText(
            text = list.title,
            size = 13.5.sp,
            weight = FontWeight.SemiBold,
            color = p.onSurface,
            maxLines = 2,
            lineHeight = 18.sp,
        )
        ExText(
            text = listOf(
                list.outlet,
                if (list.isShowList) "" else list.subjectLabel,
                list.languageLabel,
                list.sourceTypeLabel,
                list.coverageText(),
            ).filter { it.isNotBlank() }.joinToString(" · "),
            size = 10.5.sp,
            weight = FontWeight.Medium,
            color = if (list.partial) p.primary.copy(alpha = 0.86f) else p.onSurfaceVariant.copy(alpha = 0.86f),
            maxLines = 1,
        )
    }
}

/** 档案节目封面：有 http artwork 走统一封面加载源；加载中 / 无图落首两字母圆角标。 */
@Composable
internal fun ExYeCover(
    url: String?,
    name: String,
    size: Dp,
    radius: Dp,
    large: Boolean,
    decorative: Boolean = false,
) {
    val p = exPalette()
    val loader = LocalExpressiveArtwork.current
    val art by produceState<ImageBitmap?>(initialValue = null, key1 = url) {
        value = if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
            runCatching { loader.load(url) }.getOrNull()
        } else {
            null
        }
    }
    Box(
        modifier = Modifier
            .then(if (decorative) Modifier.clearAndSetSemantics {} else Modifier)
            .size(size)
            .clip(RoundedCornerShape(radius))
            .background(p.surfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        ExSwapContent(
            target = art,
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { image ->
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                ExText(
                    text = name.trim().take(2).uppercase(Locale.ROOT).ifBlank { "??" },
                    size = if (large) 26.sp else 15.sp,
                    weight = FontWeight.Bold,
                    color = p.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun yearEndFeedKey(raw: String): String =
    (ExternalFeedMapper.normalizeUrl(raw) ?: raw.trim()).lowercase(Locale.ROOT)

private fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * 年度榜单节目详情浮层（对齐 Windows `sheet_arm_podcast_detail`）：档案资料 + 上榜记录 + 最近 8 集，
 * 未订阅时只读预览；订阅后主操作变「查看节目」。关闭时保留上一份内容完成淡出。
 */
@Composable
fun ExYearEndShowSheet(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    navBottom: Dp,
) {
    val p = exPalette()
    var lastPreview by remember { mutableStateOf<ExYearPreview?>(null) }
    state.yearPreview?.let { lastPreview = it }
    ExOverlaySheet(
        visible = state.yearPreview != null,
        onDismiss = { send(ExIntent.CloseYearEndShow) },
        scrimModifier = Modifier.testTag("ye-preview-scrim"),
    ) {
        val preview = state.yearPreview ?: lastPreview ?: return@ExOverlaySheet
        val archive = state.yearEndArchive
        val show = archive?.show(preview.showId)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .exGlass(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp), 30.dp, fill = p.sheet, opaqueFill = true)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .testTag("ye-preview")
                .padding(bottom = 14.dp),
        ) {
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .align(Alignment.CenterHorizontally)
                        .size(width = 38.dp, height = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(p.onSurface.copy(alpha = 0.26f))
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = ExPageGutter, end = 6.dp, top = 2.dp).height(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    ExIconButton(
                        icon = MpIconKind.Close,
                        contentDescription = "关闭节目预览",
                        onClick = { send(ExIntent.CloseYearEndShow) },
                        size = 36.dp,
                        iconSize = 17.dp,
                        glass = false,
                        tint = p.onSurfaceVariant,
                    )
                }
                if (show == null) {
                    ExText(
                        text = "找不到这个节目",
                        size = 13.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 20.dp),
                    )
                    return@Column
                }
                ExYePreviewHero(
                    show = show,
                    ranks = archive?.ranksFor(show.id).orEmpty(),
                    send = send,
                )
                ExYePreviewAction(preview = preview, show = show, send = send)
                ExText(
                    text = "最近单集",
                    size = 11.sp,
                    weight = FontWeight.SemiBold,
                    color = p.onSurfaceVariant,
                    letterSpacing = 0.4.sp,
                    modifier = Modifier.padding(horizontal = ExPageGutter).padding(top = 20.dp, bottom = 4.dp),
                )
                val episodesKey = when {
                    !preview.hasFeed -> "no-feed"
                    preview.loading -> "loading"
                    preview.error != null -> "error"
                    preview.episodes.isEmpty() -> "empty"
                    else -> "episodes"
                }
                ExSwapContent(
                    target = episodesKey,
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopStart,
                ) { key ->
                    when (key) {
                        "no-feed" -> ExText(
                            text = show.feedStatusLabel,
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 8.dp),
                        )
                        "loading" -> ExThinkingText(
                            text = "正在获取最近单集…",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            maxLines = 1,
                            dotSize = 3.5.dp,
                            dotGap = 3.dp,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 8.dp),
                        )
                        "error" -> ExText(
                            text = preview.error.orEmpty(),
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 8.dp),
                        )
                        "empty" -> ExText(
                            text = "暂无单集",
                            size = 12.sp,
                            weight = FontWeight.Medium,
                            color = p.onSurfaceFaint,
                            modifier = Modifier.padding(horizontal = ExPageGutter, vertical = 8.dp),
                        )
                        else -> Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter)) {
                            preview.episodes.forEachIndexed { i, ep ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    ExText(
                                        text = "%02d".format(i + 1),
                                        size = 10.5.sp,
                                        weight = FontWeight.SemiBold,
                                        color = if (i == 0) p.primary else p.onSurfaceFaint,
                                        modifier = Modifier.width(20.dp).padding(top = 2.dp),
                                    )
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        ExText(
                                            text = ep.title,
                                            size = 13.sp,
                                            weight = if (i == 0) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (i == 0) p.onSurface else p.onSurface.copy(alpha = 0.90f),
                                            maxLines = 1,
                                        )
                                        val tail = listOfNotNull(
                                            ep.date.takeIf { it.isNotBlank() },
                                            formatDuration(ep.seconds).takeIf { it.isNotBlank() },
                                        ).joinToString("  ·  ")
                                        if (tail.isNotEmpty()) {
                                            ExText(
                                                text = tail,
                                                size = 10.5.sp,
                                                weight = FontWeight.Medium,
                                                color = p.onSurfaceVariant.copy(alpha = 0.86f),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun ExYePreviewHero(show: YearEndShow, ranks: List<String>, send: (ExIntent) -> Unit) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth().padding(horizontal = ExPageGutter).padding(top = 10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            ExYeCover(url = show.artwork, name = show.name, size = 96.dp, radius = 10.dp, large = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    show.genre?.trim()?.takeIf { it.isNotEmpty() }?.let { genre ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(p.primary)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            ExText(
                                text = genre.uppercase(Locale.ROOT),
                                size = 9.5.sp,
                                weight = FontWeight.Bold,
                                color = p.onPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                    if (show.episodeCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(p.surfaceHigh)
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                        ) {
                            ExText(
                                text = "${show.episodeCount} 集",
                                size = 9.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                ExText(
                    text = show.name,
                    size = 19.sp,
                    weight = FontWeight.Bold,
                    lineHeight = 24.sp,
                    letterSpacing = (-0.2).sp,
                    maxLines = 3,
                )
                show.author?.trim()?.takeIf { it.isNotEmpty() }?.let { author ->
                    ExText(
                        text = author,
                        size = 12.5.sp,
                        weight = FontWeight.Medium,
                        color = p.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        if (ranks.isNotEmpty()) {
            Column(
                modifier = Modifier.padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ranks.forEach { rank ->
                    ExText(
                        text = rank,
                        size = 11.sp,
                        weight = FontWeight.SemiBold,
                        color = p.primary.copy(alpha = 0.90f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExYePreviewAction(preview: ExYearPreview, show: YearEndShow, send: (ExIntent) -> Unit) {
    val p = exPalette()
    val shape = RoundedCornerShape(50)
    val base = Modifier
        .fillMaxWidth()
        .padding(horizontal = ExPageGutter)
        .padding(top = 14.dp)
        .height(44.dp)
    val actionKey = when {
        !preview.hasFeed -> "no-feed"
        preview.subscribedShowId != null -> "view"
        preview.pending -> "pending"
        else -> "subscribe"
    }
    ExSwapContent(
        target = actionKey,
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) { key ->
        when (key) {
            "no-feed" -> Box(
                modifier = base.clip(shape).background(p.surfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                ExText(show.feedStatusLabel, size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
            }
            "view" -> Box(
                modifier = base
                    .clip(shape)
                    .background(p.primary)
                    .exClick(
                        onClick = { send(ExIntent.OpenShow(preview.subscribedShowId.orEmpty())) },
                        pressScale = 0.98f,
                        highlight = 0.06f,
                    )
                    .testTag("ye-view-show"),
                contentAlignment = Alignment.Center,
            ) {
                ExText("查看节目", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary)
            }
            "pending" -> Box(
                modifier = base.clip(shape).background(p.surfaceHigh),
                contentAlignment = Alignment.Center,
            ) {
                ExStateText(text = "正在订阅…", size = 13.sp, weight = FontWeight.SemiBold, color = p.onSurfaceVariant)
            }
            else -> Box(
                modifier = base
                    .clip(shape)
                    .background(p.primary)
                    .exClick(
                        onClick = { send(ExIntent.SubscribeYearEndShow(preview.feedUrl, show.name)) },
                        pressScale = 0.98f,
                        highlight = 0.06f,
                    )
                    .testTag("ye-subscribe"),
                contentAlignment = Alignment.Center,
            ) {
                ExText("订阅节目", size = 13.sp, weight = FontWeight.Bold, color = p.onPrimary)
            }
        }
    }
}