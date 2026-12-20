package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdCue
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.SkipLevel
import com.myt.cover.reader.TAG_AD
import com.myt.cover.reader.TAG_FILLER
import com.myt.cover.reader.TAG_PROMO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdScanTest {

    private fun line(index: Int, start: Double, end: Double, en: String) = TranscriptLine(
        index = index,
        startSec = start,
        endSec = end,
        en = en,
        zh = "",
        words = emptyList(),
    )

    @Test
    fun detectsAdPromoAndFillerWithTagPriority() {
        val cues = listOf(
            AdCue(10f, 16f, "This episode is sponsored by Acme."),
            AdCue(20f, 27f, "Please subscribe to our newsletter."),
            AdCue(30f, 38f, "How are you doing today?"),
            AdCue(40f, 48f, "We talk about Kotlin today."),
        )
        val ranges = AdScan.analyze(cues)
        assertEquals(listOf(TAG_AD, TAG_PROMO, TAG_FILLER), ranges.map { it.tagName() })
        // 两侧外扩 1 秒
        assertEquals(9f, ranges[0].start, 0.001f)
        assertEquals(17f, ranges[0].end, 0.001f)
        assertEquals(19f, ranges[1].start, 0.001f)
        assertEquals(28f, ranges[1].end, 0.001f)
        assertTrue(ranges[0].strong)
        assertFalse(ranges[1].strong)
        assertFalse(ranges[0].ai)
        assertTrue(ranges[0].why.contains("sponsored by"))
    }

    @Test
    fun chineseRulesDetectSponsorAndPromo() {
        assertTrue(AdScan.hit("本节目由某某品牌赞助播出"))
        assertTrue(AdScan.strong("本节目由某某品牌赞助播出"))
        assertTrue(AdScan.hit("感谢某某品牌对本节目的赞助"))
        assertTrue(AdScan.hit("输入优惠码 SAVE20"))
        assertTrue(AdScan.hit("广告时间到了"))
        assertTrue(AdScan.promoHit("欢迎关注我们并加入会员"))
        assertTrue(AdScan.fillerHit("说回正题吧"))
        val ranges = AdScan.analyze(listOf(AdCue(100f, 108f, "本节目由某某品牌赞助播出")))
        assertEquals(1, ranges.size)
        assertEquals(TAG_AD, ranges[0].tagName())
        assertTrue(ranges[0].strong)
        assertEquals("本节目由某某品牌赞助播出", ranges[0].why)
    }

    @Test
    fun whyTruncatesTo42CharsPlusEllipsis() {
        val long = "a".repeat(60)
        val why = AdScan.why(long)
        assertEquals(43, why.length)
        assertTrue(why.endsWith("…"))
        assertEquals("short", AdScan.why("short"))
    }

    @Test
    fun shortRangeKeptOnlyWhenStrongAd() {
        val cues = listOf(
            AdCue(10f, 13f, "Use code SAVE20 at checkout"), // 命中但不强，3 秒被丢
            AdCue(30f, 32.5f, "Brought to you by Acme"), // 强广告，2.5 秒保留
        )
        val ranges = AdScan.analyze(cues)
        assertEquals(1, ranges.size)
        assertEquals(29f, ranges[0].start, 0.001f)
        assertEquals(33.5f, ranges[0].end, 0.001f)
        assertTrue(ranges[0].strong)
    }

    @Test
    fun mergesSameTagWithinEightSecondsAndCapsPerTag() {
        val cues = listOf(
            AdCue(0f, 1.5f, "Brought to you by Acme"),
            AdCue(4f, 9f, "Sponsored by Acme"),
            AdCue(20f, 30f, "Advertisement one"),
        )
        val ranges = AdScan.analyze(cues)
        assertEquals(2, ranges.size)
        // 前两段合并：start 0 外扩仍为 0，end 9 + 1 = 10
        assertEquals(0f, ranges[0].start, 0.001f)
        assertEquals(10f, ranges[0].end, 0.001f)
        assertTrue(ranges[0].strong)

        val manyAds = (0 until 6).map { i ->
            AdCue(i * 20f, i * 20f + 10f, "Advertisement segment $i")
        }
        val capped = AdScan.analyze(manyAds)
        assertEquals(5, capped.size)

        val manyPromo = (0 until 5).map { i ->
            AdCue(i * 20f, i * 20f + 10f, "Subscribe to our newsletter $i")
        }
        assertEquals(4, AdScan.analyze(manyPromo).size)

        val manyFiller = (0 until 5).map { i ->
            AdCue(i * 20f, i * 20f + 10f, "Quick aside number $i")
        }
        assertEquals(4, AdScan.analyze(manyFiller).size)
    }

    @Test
    fun analyzeLinesUsesTranscriptTimings() {
        val ranges = AdScan.analyzeLines(
            listOf(
                line(0, 0.0, 4.0, "Welcome to the show."),
                line(1, 10.0, 18.0, "This episode is sponsored by Acme."),
            )
        )
        assertEquals(1, ranges.size)
        assertEquals(9f, ranges[0].start, 0.001f)
        assertEquals(19f, ranges[0].end, 0.001f)
    }

    @Test
    fun skipAllowedMatchesLevels() {
        assertTrue(AdScan.skipAllowed(SkipLevel.Ads, TAG_AD))
        assertFalse(AdScan.skipAllowed(SkipLevel.Ads, TAG_PROMO))
        assertFalse(AdScan.skipAllowed(SkipLevel.Ads, TAG_FILLER))
        assertTrue(AdScan.skipAllowed(SkipLevel.AdsPromo, TAG_PROMO))
        assertFalse(AdScan.skipAllowed(SkipLevel.AdsPromo, TAG_FILLER))
        assertTrue(AdScan.skipAllowed(SkipLevel.All, TAG_FILLER))
        assertEquals(SkipLevel.AdsPromo, SkipLevel.fromKey("unknown"))
        assertEquals("ads", SkipLevel.Ads.key)
        assertEquals("广告", AdScan.tagLabel(TAG_AD))
        assertEquals("自我推广", AdScan.tagLabel(TAG_PROMO))
        assertEquals("寒暄", AdScan.tagLabel(TAG_FILLER))
    }

    @Test
    fun mergeAdRangesMergesOverlapOrWithinOneSecondAndPrefersHeuristicWhy() {
        val base = listOf(AdRange(10f, 20f, "base why", strong = false, tag = TAG_AD))
        val ai = listOf(AdRange(20.5f, 30f, "ai why", strong = true, ai = true, tag = TAG_AD))
        val merged = AdScan.mergeAdRanges(base, ai)
        assertEquals(1, merged.size)
        assertEquals(10f, merged[0].start, 0.001f)
        assertEquals(30f, merged[0].end, 0.001f)
        assertTrue(merged[0].ai)
        assertTrue(merged[0].strong)
        assertEquals("base why", merged[0].why)

        val separate = AdScan.mergeAdRanges(
            listOf(AdRange(0f, 5f, "a", tag = TAG_AD)),
            listOf(AdRange(7f, 9f, "b", tag = TAG_AD)),
        )
        assertEquals(2, separate.size)
    }

    @Test
    fun applyAdEditsFiltersHiddenWithinToleranceThenAppendsAdded() {
        val auto = listOf(
            AdRange(10f, 20f, "first", tag = TAG_AD),
            AdRange(40f, 50f, "second", tag = TAG_AD),
        )
        val hidden = listOf(10.8f to 21.4f) // 起止差都在 1.0 / 1.5 容差内
        val added = listOf(AdRange(80f, 90f, "手动标记", strong = true, tag = TAG_AD))
        val edited = AdScan.applyAdEdits(auto, hidden, added)
        assertEquals(2, edited.size)
        assertEquals(40f, edited[0].start, 0.001f)
        assertEquals(80f, edited[1].start, 0.001f)

        val outside = AdScan.applyAdEdits(auto, listOf(11.2f to 21.5f), emptyList())
        assertEquals(2, outside.size)
    }

    @Test
    fun autoSkipTargetRespectsTimeWindowTagsAndLastSkipped() {
        val ranges = listOf(
            AdRange(10f, 20f, "ad", tag = TAG_AD),
            AdRange(30f, 40f, "promo", tag = TAG_PROMO),
            AdRange(50f, 60f, "filler", tag = TAG_FILLER),
        )
        assertNull(AdScan.autoSkipTarget(5f, ranges, SkipLevel.All, null))
        assertEquals(10f, AdScan.autoSkipTarget(10f, ranges, SkipLevel.AdsPromo, null)?.start)
        // 距结尾 ≤ 0.5 秒不再主动跳
        assertNull(AdScan.autoSkipTarget(19.6f, ranges, SkipLevel.AdsPromo, null))
        // 档位不允许
        assertNull(AdScan.autoSkipTarget(32f, ranges, SkipLevel.Ads, null))
        assertEquals(30f, AdScan.autoSkipTarget(32f, ranges, SkipLevel.AdsPromo, null)?.start)
        assertNull(AdScan.autoSkipTarget(52f, ranges, SkipLevel.AdsPromo, null))
        assertEquals(50f, AdScan.autoSkipTarget(52f, ranges, SkipLevel.All, null)?.start)
        // lastSkipped 命中的区间内不重复跳
        assertNull(AdScan.autoSkipTarget(12f, ranges, SkipLevel.All, 10f to 20f))
    }

    @Test
    fun encodesAndDecodesEditsRoundTrip() {
        val edits = mapOf(
            "ep1" to AdEdit(
                added = listOf(AdRange(100f, 120f, "手动标记", strong = true, tag = TAG_AD)),
                hidden = listOf(10f to 20f, 30.5f to 40f),
            ),
            "ep2" to AdEdit(hidden = listOf(5f to 9f)),
            "empty" to AdEdit(),
        )
        val decoded = AdScan.decodeEdits(AdScan.encodeEdits(edits))
        assertEquals(2, decoded.size)
        assertEquals(edits["ep1"], decoded["ep1"])
        assertEquals(edits["ep2"], decoded["ep2"])
        assertFalse(decoded.containsKey("empty"))
        assertTrue(AdScan.decodeEdits("not json").isEmpty())
        assertTrue(AdScan.decodeEdits(null).isEmpty())
        // 跳过 end <= start 的坏条目
        val bad = AdScan.decodeEdits("""{"ep":{"added":[{"start":5,"end":5,"why":"x"}],"hidden":[[1,2]]}}""")
        assertNotNull(bad["ep"])
        assertTrue(bad["ep"]!!.added.isEmpty())
        assertEquals(1, bad["ep"]!!.hidden.size)
    }
}
