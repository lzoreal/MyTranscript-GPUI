package com.myt.cover.feature.yearend

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 随包内置年度档案真实快照与本地缓存回退（Robolectric 读取合并后的 assets）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YearEndAssetTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private fun readAsset(): String =
        app.assets.open(YearEndRepository.FILE_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun bundled_snapshot_matches_windows_archive_coverage() {
        val archive = requireNotNull(YearEndArchive.parse(readAsset())) { "bundled year-end asset must parse" }
        assertEquals(1, archive.schemaVersion)
        assertEquals("2026-12-29T13:48:53Z", archive.generatedAt)
        assertEquals(143, archive.lists.size)
        assertEquals(1419, archive.shows.size)
        assertEquals(2776, archive.entryCount)
        assertEquals(listOf(2026, 2025, 2024, 2023, 2022), archive.years())
        assertEquals(1363, archive.shows.count { it.subscribable })
        assertEquals(1363, archive.shows.count { it.feedStatus == "available" })
        assertEquals(4, archive.shows.count { it.feedStatus == "feed_broken" && !it.subscribable })
        assertEquals(24, archive.shows.count { it.feedStatus == "platform_only" })
        assertEquals(13, archive.shows.count { it.feedStatus == "private" })
        assertEquals(15, archive.shows.count { it.feedStatus == "feed_missing" })
        assertTrue(archive.shows.all { it.feedStatus.isNotEmpty() })
        val webby = archive.lists.first { it.id == "webby-2026" }
        val pieces = webby.sections.flatMap { it.entries }.filter { it.isPiece }
        assertEquals(17, pieces.size)
        assertTrue(pieces.all { it.showId.isEmpty() })
        assertEquals(14, pieces.count { it.entryType == "episode" })
        assertEquals(1, pieces.count { it.entryType == "live_recording" })
        assertEquals(1, pieces.count { it.entryType == "guest" })
        assertEquals(1, pieces.count { it.entryType == "soundtrack" })
        assertEquals(19, archive.lists.count { it.partial })
        assertEquals(163, archive.lists.sumOf { it.sections.size })
        assertEquals(4, archive.lists.count { it.subject == "episode" })
        assertEquals(3, archive.lists.count { it.subject == "channel" })
        assertTrue(archive.lists.filter { !it.isShowList }.all { l -> l.sections.all { s -> s.entries.all { it.showId.isEmpty() } } })

        // 6 类来源都存在且固定顺序
        assertEquals(
            listOf("editorial", "platform_chart", "audience_metric", "audience_choice", "industry_award", "genre_selection"),
            archive.presentSourceTypes(),
        )
        assertEquals(66, archive.countFor(sourceType = "editorial"))
        assertEquals(33, archive.countFor(sourceType = "platform_chart"))
        assertEquals(7, archive.countFor(sourceType = "audience_metric"))
        assertEquals(4, archive.countFor(sourceType = "audience_choice"))
        assertEquals(23, archive.countFor(sourceType = "industry_award"))
        assertEquals(10, archive.countFor(sourceType = "genre_selection"))
        // 语言与年份分布
        assertEquals(16, archive.countFor(language = "zh"))
        assertEquals(127, archive.countFor(language = "en"))
        assertEquals(48, archive.countForYear(2026))
        assertEquals(32, archive.countForYear(2025))
        assertEquals(23, archive.countForYear(2024))
        assertEquals(20, archive.countForYear(2023))
        assertEquals(20, archive.countForYear(2022))
        // 对象筛选口径：默认只看节目；单集/频道榜不计入节目年份条
        assertEquals(136, archive.countFor(subject = "show"))
        assertEquals(4, archive.countFor(subject = "episode"))
        assertEquals(3, archive.countFor(subject = "channel"))
        assertEquals(44, archive.countForYear(2026, subject = "show"))
        assertEquals(2, archive.countForYear(2026, subject = "episode"))
        assertEquals(2, archive.countForYear(2026, subject = "channel"))
        assertEquals(1, archive.countForYear(2025, subject = "channel"))
        // 筛选条口径：某年 + 语言下的原榜计数
        assertEquals(archive.lists.count { it.year == 2026 && it.language == "en" }, archive.countForYear(2026, "en"))
        assertEquals(archive.lists.count { it.year == 2026 && it.sourceType == "editorial" }, archive.countForYear(2026, "", "editorial"))

        // 字段完整性与标签
        assertTrue(archive.lists.all { it.id.isNotBlank() && it.outlet.isNotBlank() && it.title.isNotBlank() && it.year >= 2022 })
        assertTrue(archive.lists.all { it.sections.isNotEmpty() && it.entryCount > 0 })
        assertTrue(archive.lists.any { it.kind == "alphabetical" })
        assertTrue(archive.lists.any { it.kind == "unranked" })
        assertTrue(archive.lists.any { it.kind == "ranked" })
        assertTrue(archive.lists.any { it.kindLabel == "字母序" })

        // 至少一个 real 节目能解析上榜记录；未解析 show 也可通过 showId 查询不到（只读）
        val withRanks = archive.shows.firstOrNull { archive.ranksFor(it.id).isNotEmpty() }
        assertNotNull("snapshot should contain at least one ranked show", withRanks)
        assertTrue(archive.ranksFor(withRanks!!.id, limit = 3).size in 1..3)
        assertTrue(archive.ranksFor("not-a-real-show").isEmpty())
    }

    @Test
    fun repository_falls_back_to_asset_on_corrupt_cache_and_prefers_valid_cache() {
        val repo = YearEndRepository(app)
        val cache = File(app.filesDir, YearEndRepository.FILE_NAME)
        cache.delete()

        // 无缓存 → 读内置快照
        val fresh = requireNotNull(repo.loadLocal())
        assertEquals(143, fresh.lists.size)

        // 缓存损坏 → 回退内置快照
        cache.writeText("{broken", Charsets.UTF_8)
        val recovered = requireNotNull(repo.loadLocal())
        assertEquals(143, recovered.lists.size)

        // 缓存是更高版本的镜像 → 优先使用缓存
        cache.writeText(
            """{"schemaVersion":1,"generatedAt":"2026-12-26T00:00:00Z","lists":[],"shows":[]}""",
            Charsets.UTF_8,
        )
        val cached = requireNotNull(repo.loadLocal())
        assertEquals("2026-12-26T00:00:00Z", cached.generatedAt)
        assertTrue(cached.lists.isEmpty())

        // 缓存是更高 schema → 不能解析，继续回退内置快照
        cache.writeText("""{"schemaVersion":99,"lists":[],"shows":[]}""", Charsets.UTF_8)
        assertEquals(143, requireNotNull(repo.loadLocal()).lists.size)
        cache.delete()
    }

    @Test
    fun remote_snapshot_is_newer_only_when_generated_at_is_lexicographically_greater() {
        assertTrue(YearEndRepository.isNewer("2026-12-26T00:00:00Z", "2026-12-25T06:25:28Z"))
        assertFalse(YearEndRepository.isNewer("2026-12-25T06:25:28Z", "2026-12-25T06:25:28Z"))
        assertFalse(YearEndRepository.isNewer("2026-12-24T00:00:00Z", "2026-12-25T06:25:28Z"))
        assertTrue(YearEndRepository.isNewer("2026-12-25T00:00:00Z", ""))
        assertFalse(YearEndRepository.isNewer("", "2026-12-25T06:25:28Z"))
        assertFalse(YearEndRepository.isNewer("", ""))
    }
}