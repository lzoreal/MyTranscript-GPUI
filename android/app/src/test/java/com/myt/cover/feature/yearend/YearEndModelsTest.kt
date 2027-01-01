package com.myt.cover.feature.yearend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 年度档案纯数据模型：解析 / 筛选 / 名次 / 覆盖口径 / 上榜记录 / schema 拒绝。 */
class YearEndModelsTest {
    private val sample = """
        {
          "schemaVersion": 1,
          "generatedAt": "2026-12-25T10:00:00Z",
          "lists": [
            {
              "id": "nyt-2025",
              "outlet": "The New York Times",
              "year": 2025,
              "title": "Best Podcasts of 2025",
              "url": "https://www.nytimes.com/2025/best-podcasts",
              "language": "en",
              "kind": "ranked",
              "sourceType": "editorial",
              "completeness": "complete",
              "coverage": {"collected": 2, "total": 2},
              "note": "",
              "sections": [
                {"name": "overall", "title": "", "ranked": true, "entries": [
                  {"rank": 1, "name": "Show A", "showId": "s1"},
                  {"rank": 2, "name": "Show B", "showId": "s2"}
                ]}
              ]
            },
            {
              "id": "guardian-2025",
              "outlet": "The Guardian",
              "year": 2025,
              "title": "Best Culture Podcasts",
              "url": "https://www.theguardian.com/culture/podcasts",
              "language": "en",
              "kind": "unranked",
              "sourceType": "editorial",
              "completeness": "partial",
              "coverage": {"collected": 2, "total": 10},
              "sections": [
                {"name": "culture", "title": "Culture picks", "ranked": false, "entries": [
                  {"name": "Show C", "showId": "s3"}
                ]}
              ]
            },
            {
              "id": "douban-2024",
              "outlet": "豆瓣",
              "year": 2024,
              "title": "2024 年度播客",
              "url": "https://www.douban.com/podcasts",
              "language": "zh",
              "kind": "alphabetical",
              "sourceType": "industry_award",
              "completeness": "complete",
              "coverage": {"collected": 1, "total": 1},
              "sections": [
                {"name": "main", "title": "年度之选", "ranked": false, "entries": [
                  {"name": "Show A", "showId": "s1"}
                ]}
              ]
            }
          ],
          "shows": [
            {
              "id": "s1",
              "name": "Show A",
              "language": "en",
              "aliases": ["A 秀"],
              "feedUrl": "https://example.com/a/feed.xml",
              "artwork": "https://example.com/a.jpg",
              "author": "Host A",
              "genre": "小说",
              "episodeCount": 12,
              "appleId": 123456,
              "resolution": "resolved"
            },
            {
              "id": "s2",
              "name": "Show B",
              "language": "en",
              "feedUrl": null,
              "resolution": "unresolved"
            }
          ]
        }
    """.trimIndent()

    private fun archive(): YearEndArchive =
        requireNotNull(YearEndArchive.parse(sample)) { "sample should parse" }

    @Test
    fun parse_reads_lists_shows_and_aggregates_like_windows() {
        val a = archive()
        assertEquals(1, a.schemaVersion)
        assertEquals("2026-12-25T10:00:00Z", a.generatedAt)
        assertEquals(3, a.lists.size)
        assertEquals(2, a.shows.size)
        assertEquals(listOf(2025, 2024), a.years())
        assertEquals(listOf("The New York Times", "The Guardian", "豆瓣"), a.outlets())
        assertEquals(4, a.entryCount)
        assertEquals(1, a.unresolvedShows)
        assertEquals(listOf("editorial", "industry_award"), a.presentSourceTypes())

        val show = a.show("s1")
        assertNotNull(show)
        show!!
        assertEquals("Show A", show.name)
        assertEquals(listOf("A 秀"), show.aliases)
        assertEquals("https://example.com/a/feed.xml", show.feedUrl)
        assertEquals(12, show.episodeCount)
        assertEquals(123456L, show.appleId)
        assertTrue(show.subscribable)
        assertFalse(a.show("s2")!!.subscribable)
        assertNull(a.show("missing"))
    }

    @Test
    fun counts_and_filters_use_year_language_and_source_type() {
        val a = archive()
        assertEquals(2, a.countForYear(2025))
        assertEquals(2, a.countForYear(2025, language = "en", sourceType = "editorial"))
        assertEquals(0, a.countForYear(2025, language = "zh"))
        assertEquals(2, a.countFor("", "editorial"))
        assertEquals(1, a.countFor("zh"))
        assertEquals(3, a.countFor())

        val filter = YearEndFilter(year = 2025, language = "en", sourceType = "editorial")
        assertEquals(listOf("nyt-2025", "guardian-2025"), filterYearEndLists(a, filter).map { it.id })
        assertEquals(listOf("douban-2024"), filterYearEndLists(a, YearEndFilter(year = 2024)).map { it.id })
        assertEquals(listOf("nyt-2025", "douban-2024"), filterYearEndLists(a, null, "", "").filter { it.kind == "ranked" || it.kind == "alphabetical" }.map { it.id })
        assertEquals(listOf("nyt-2025"), filterYearEndLists(a, null, "en", "editorial").filter { it.year == 2025 && it.entryCount > 1 }.map { it.id })
    }

    @Test
    fun coverage_and_labels_match_windows_copy() {
        val a = archive()
        val complete = a.lists[0]
        val partial = a.lists[1]
        val zh = a.lists[2]

        assertFalse(complete.partial)
        assertEquals(2, complete.coveredCount)
        assertEquals(2, complete.totalCount)
        assertEquals("2 条", complete.coverageText())
        assertEquals("排名", complete.kindLabel)
        assertEquals("英文", complete.languageLabel)
        assertEquals("媒体评选", complete.sourceTypeLabel)

        assertTrue(partial.partial)
        assertEquals(2, partial.coveredCount)
        assertEquals(10, partial.totalCount)
        assertEquals("2 / 10 条", partial.coverageText())
        assertEquals("不排名", partial.kindLabel)

        assertEquals("字母序", zh.kindLabel)
        assertEquals("中文", zh.languageLabel)
        assertEquals("行业奖项", zh.sourceTypeLabel)
        assertEquals("Culture picks", a.lists[1].sections[0].displayTitle)
        assertNull(a.lists[0].sections[0].displayTitle)
        assertEquals("年度之选", a.lists[2].sections[0].displayTitle)
    }

    @Test
    fun card_rank_rules_cover_ranked_unranked_alphabetical_and_missing_rank() {
        val a = archive()
        val ranked = a.lists[0].sections[0]
        assertEquals("01", yearEndCardRank(ranked.entries[0], ranked, a.lists[0], 0))
        assertTrue(yearEndIsNumericRank("01"))

        val unranked = a.lists[1].sections[0]
        assertEquals("01", yearEndCardRank(unranked.entries[0], unranked, a.lists[1], 0))
        assertEquals("12", yearEndCardRank(unranked.entries[0], unranked, a.lists[1], 11))

        val alpha = a.lists[2].sections[0]
        assertEquals("·", yearEndCardRank(alpha.entries[0], alpha, a.lists[2], 0))
        assertFalse(yearEndIsNumericRank("·"))

        val missingRank = YearEndEntry(rank = null, name = "Gap", showId = "s9")
        val rankedSection = YearEndSection(name = "overall", ranked = true)
        assertEquals("–", yearEndCardRank(missingRank, rankedSection, a.lists[0], 0))
        assertEquals("–", yearEndRankLabel(missingRank, rankedSection, a.lists[0]))
        assertEquals("7", yearEndRankLabel(YearEndEntry(rank = 7, name = "X"), rankedSection, a.lists[0]))
    }

    @Test
    fun ranks_for_show_lists_up_to_three_mentions_in_list_order() {
        val a = archive()
        assertEquals(
            listOf("The New York Times 2025 · 第 1 名", "豆瓣 2024 · 年度之选"),
            a.ranksFor("s1", limit = 3),
        )
        assertEquals(listOf("The New York Times 2025 · 第 1 名"), a.ranksFor("s1", limit = 1))
        // 档案条目里的 showId 即使未解析进 shows，也保留其上榜记录（详情页显示「老壳只读」）
        assertEquals(listOf("The Guardian 2025 · Culture picks"), a.ranksFor("s3"))
        assertTrue(a.ranksFor("unknown").isEmpty())
    }

    @Test
    fun parse_rejects_bad_or_future_schema_and_accepts_missing_version() {
        assertNull(YearEndArchive.parse("not json"))
        assertNull(YearEndArchive.parse("""{"schemaVersion":0,"lists":[],"shows":[]}"""))
        assertNull(YearEndArchive.parse("""{"schemaVersion":2,"lists":[],"shows":[]}"""))

        val noVersion = YearEndArchive.parse("""{"generatedAt":"x","lists":[{"id":"a","outlet":"O","year":2024,"sections":[]}],"shows":[]}""")
        assertNotNull(noVersion)
        assertEquals(YearEndSchema.VERSION, noVersion!!.schemaVersion)
        assertEquals(2024, noVersion.lists[0].year)
        assertNull(noVersion.lists[0].sections.firstOrNull())

        val minimal = YearEndArchive.parse("{}")
        assertNotNull(minimal)
        assertTrue(minimal!!.lists.isEmpty())
        assertTrue(minimal.shows.isEmpty())
    }

    @Test
    fun show_meta_and_domain_and_labels_have_windows_fallbacks() {
        val a = archive()
        assertEquals("小说 · 12 集 · Host A", yearEndShowMeta(a.show("s1")))
        assertEquals("暂无节目资料", yearEndShowMeta(a.show("s2")))
        assertEquals("暂无节目资料", yearEndShowMeta(null))
        assertEquals("小说 · Host A", yearEndShowMeta(a.show("s1")!!.copy(episodeCount = 0)))
        assertEquals("未关联节目档案", yearEndEntryMeta(null, YearEndEntry(name = "x")))
        assertEquals("未关联节目档案", yearEndEntryMeta(a.show("s1"), YearEndEntry(name = "x", entryType = "episode")))
        assertEquals("小说 · 12 集 · Host A", yearEndEntryMeta(a.show("s1"), YearEndEntry(name = "Show A")))

        assertEquals("nytimes.com", yearEndDomain("https://www.nytimes.com/2025/best-podcasts"))
        assertEquals("example.com", yearEndDomain("http://example.com"))
        assertEquals("", yearEndDomain("/local/path"))

        assertEquals("平台榜单", sourceTypeLabel("platform_chart"))
        assertEquals("受众数据", sourceTypeLabel("audience_metric"))
        assertEquals("听众选择", sourceTypeLabel("audience_choice"))
        assertEquals("类型精选", sourceTypeLabel("genre_selection"))
        assertEquals("媒体评选", sourceTypeLabel(""))
        assertEquals("其他", sourceTypeLabel("weird"))
        assertEquals("未标注", languageLabel(""))
        assertEquals("其他", languageLabel("ja"))
        assertEquals("原榜", kindLabel(""))
    }

    @Test
    fun feed_status_and_entry_type_are_precise_and_backward_compatible() {
        val a = archive()
        assertTrue(a.show("s1")!!.subscribable)
        assertEquals("available", a.show("s1")!!.effectiveFeedStatus)
        assertEquals("订阅", a.show("s1")!!.feedStatusLabel)
        assertEquals("unresolved", a.show("s2")!!.effectiveFeedStatus)
        assertEquals("待匹配", a.show("s2")!!.feedStatusLabel)

        val broken = YearEndShow(
            id = "b", name = "Broken", feedUrl = "https://example.com/b.xml",
            feedStatus = "feed_broken", feedStatusNote = "HTTP 403",
        )
        assertFalse(broken.subscribable)
        assertEquals("源失效", broken.feedStatusLabel)
        assertEquals("HTTP 403", broken.feedStatusNote)
        assertFalse(YearEndShow(id = "p", name = "Private", feedStatus = "private").subscribable)
        assertEquals("私有源", YearEndShow(id = "p", name = "Private", feedStatus = "private").feedStatusLabel)

        assertEquals("平台限定", feedStatusLabel("platform_only"))
        assertEquals("待查找", feedStatusLabel("feed_missing"))
        assertEquals("作品条目", feedStatusLabel("non_show"))
        assertEquals("已停止更新", feedStatusLabel("discontinued"))
        assertEquals("待匹配", feedStatusLabel("unknown"))

        val parsed = requireNotNull(YearEndArchive.parse(
            """
            {"schemaVersion":1,"generatedAt":"2026-12-29T00:00:00Z","lists":[
              {"id":"w","outlet":"Webby","year":2026,"title":"Webby","language":"en","sourceType":"industry_award",
               "sections":[{"name":"overall","title":"","ranked":false,"entries":[
                 {"name":"Piece","entryType":"episode"},
                 {"name":"Live","entryType":"live_recording"},
                 {"name":"Guest","entryType":"guest"},
                 {"name":"Score","entryType":"soundtrack"},
                 {"name":"Show"}]}]}
            ],"shows":[{"id":"s","name":"S","feedUrl":"https://example.com/s.xml","feedStatus":"feed_broken"}]}
            """.trimIndent()
        ))
        val entries = parsed.lists[0].sections[0].entries
        assertEquals("episode", entries[0].entryType)
        assertTrue(entries[0].isPiece)
        assertEquals("单集作品", entries[0].entryTypeLabel)
        assertEquals("现场录音", entries[1].entryTypeLabel)
        assertEquals("嘉宾作品", entries[2].entryTypeLabel)
        assertEquals("原创配乐", entries[3].entryTypeLabel)
        assertEquals("show", entries[4].entryType)
        assertFalse(entries[4].isPiece)
        assertEquals("", entries[4].entryTypeLabel)
        assertEquals("源失效", parsed.show("s")!!.feedStatusLabel)
        assertFalse(parsed.show("s")!!.subscribable)
    }

    @Test
    fun subject_filter_keeps_show_episode_and_channel_lists_separate() {
        val mixed = YearEndArchive.parse(
            """
            {"schemaVersion":1,"generatedAt":"2026-12-25T10:00:00Z","lists":[
              {"id":"show-2025","outlet":"O","year":2025,"title":"节目榜","language":"en","sourceType":"editorial",
               "sections":[{"name":"overall","title":"","ranked":true,"entries":[{"rank":1,"name":"Show A","showId":"s1"}]}]},
              {"id":"ep-2025","outlet":"O","year":2025,"title":"单集榜","language":"en","sourceType":"editorial","subject":"episode",
               "sections":[{"name":"overall","title":"","ranked":true,"entries":[{"rank":1,"name":"Episode A"}]}]},
              {"id":"ch-2025","outlet":"O","year":2025,"title":"频道榜","language":"zh","sourceType":"platform_chart","subject":"channel",
               "sections":[{"name":"overall","title":"","ranked":true,"entries":[{"rank":1,"name":"频道 A","subtitle":"制作方"}]}]}
            ],"shows":[]}
            """.trimIndent()
        )
        assertNotNull(mixed)
        mixed!!
        assertEquals(1, mixed.countFor(subject = "show"))
        assertEquals(1, mixed.countFor(subject = "episode"))
        assertEquals(1, mixed.countFor(subject = "channel"))
        assertEquals(0, mixed.countFor(sourceType = "editorial", subject = "channel"))
        assertEquals(0, mixed.countForYear(2024, subject = "episode"))
        assertEquals(2, mixed.countFor(language = "en", subject = "show") + mixed.countFor(language = "en", subject = "episode"))
        assertEquals(listOf("ep-2025"), filterYearEndLists(mixed, null, subject = "episode").map { it.id })
        assertEquals(listOf("ch-2025"), filterYearEndLists(mixed, null, language = "zh", subject = "channel").map { it.id })
        assertTrue(YearEndFilter(subject = "channel").matches(mixed.lists[2]))
        assertFalse(YearEndFilter(subject = "show").matches(mixed.lists[2]))
        assertEquals("单集", mixed.lists[1].subjectLabel)
        assertEquals("频道", mixed.lists[2].subjectLabel)
        assertFalse(mixed.lists[2].isShowList)
    }
}