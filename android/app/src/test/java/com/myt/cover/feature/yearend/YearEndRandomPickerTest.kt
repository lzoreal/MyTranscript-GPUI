package com.myt.cover.feature.yearend

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YearEndRandomPickerTest {
    private fun show(id: String, art: String? = "https://example.invalid/$id.jpg", name: String = "Podcast $id") =
        YearEndShow(id = id, name = name, artwork = art)

    @Test
    fun picks_fixed_count_and_never_repeats_previous_round_when_enough_fresh() {
        val archive = YearEndArchive(shows = (1..12).map { show("s$it") })
        val first = pickDiscoverYearEndShows(archive, emptyList(), count = 5, random = Random(1))
        assertEquals(5, first.size)
        assertEquals(5, first.toSet().size)
        val second = pickDiscoverYearEndShows(archive, first, count = 5, random = Random(2))
        assertEquals(5, second.size)
        assertTrue("第二次进入应与上一轮完全不重复：$first vs $second", second.none { it in first })
    }

    @Test
    fun skips_shows_without_artwork_or_name() {
        val archive = YearEndArchive(
            shows = listOf(
                show("ok1"),
                show("noart", art = null),
                show("blankart", art = "  "),
                show("noname", name = " "),
                show("ok2"),
            )
        )
        repeat(10) { seed ->
            val picked = pickDiscoverYearEndShows(archive, emptyList(), count = 5, random = Random(seed))
            assertEquals(setOf("ok1", "ok2"), picked.toSet())
            assertEquals(2, picked.size)
        }
    }

    @Test
    fun keeps_fresh_candidates_first_and_fills_from_rest_when_pool_is_small() {
        val archive = YearEndArchive(shows = (1..6).map { show("s$it") })
        val previous = listOf("s1", "s2", "s3")
        val picked = pickDiscoverYearEndShows(archive, previous, count = 5, random = Random(3))
        assertEquals(5, picked.size)
        assertEquals(5, picked.toSet().size)
        assertTrue("未展示过的候选应优先入选：$picked", listOf("s4", "s5", "s6").all { it in picked })
    }

    @Test
    fun empty_archive_or_non_positive_count_returns_empty() {
        assertTrue(pickDiscoverYearEndShows(YearEndArchive(), emptyList()).isEmpty())
        val archive = YearEndArchive(shows = listOf(show("s1")))
        assertTrue(pickDiscoverYearEndShows(archive, emptyList(), count = 0).isEmpty())
    }
}