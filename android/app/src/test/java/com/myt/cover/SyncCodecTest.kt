package com.myt.cover

import com.myt.cover.data.SyncCodec
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.SyncTheme
import com.myt.cover.data.SyncThemeAsset
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.SkipLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncCodecTest {

    @Test
    fun encodeDecodeRoundTripsAllFields() {
        val snapshot = SyncSnapshot(
            version = 1,
            exportedAt = 1_700_000_000_000L,
            progress = mapOf("ep1" to 123_000L, "ep2" to 456_000L, "zero" to 0L),
            subscriptions = setOf("smartless", "office"),
            favorites = setOf("smartless:abc"),
            playerStyleId = "vinyl-pack",
            lyricStyleId = "focus-pack",
            prefs = SyncPrefs(
                speed = 1.5f,
                bilingual = false,
                autoNext = false,
                skipIntro = false,
                gapless = true,
                seekBackSec = 30,
                seekForwardSec = 45,
                readerFontSp = 24f,
                readerLead = 1.65f,
                readerParaDp = 32f,
                autoScroll = false,
                wallCols = 6,
                wallpaper = "noir",
                tintStrength = 1.25f,
                expressiveTheme = "expressive",
                expressiveAppearance = "Light",
                expressivePlayerStyle = "Circle",
                expressiveTrLang = "Zh",
                expressiveMotion = false,
                expressiveDynamicColor = false,
            ),
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(snapshot))
        assertEquals(snapshot.exportedAt, decoded.exportedAt)
        assertEquals(mapOf("ep1" to 123_000L, "ep2" to 456_000L), decoded.progress)
        assertEquals(snapshot.subscriptions, decoded.subscriptions)
        assertEquals(snapshot.favorites, decoded.favorites)
        assertEquals("vinyl-pack", decoded.playerStyleId)
        assertEquals("focus-pack", decoded.lyricStyleId)
        assertEquals(snapshot.prefs, decoded.prefs)
    }

    @Test
    fun decodeToleratesMissingOptionalFields() {
        val decoded = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1}""")
        assertEquals(emptyMap<String, Long>(), decoded.progress)
        assertEquals(emptySet<String>(), decoded.subscriptions)
        assertNull(decoded.playerStyleId)
        assertNull(decoded.lyricStyleId)
        assertEquals(SyncPrefs(), decoded.prefs)
    }

    @Test
    fun mergeKeepsMaxProgressUnionsSetsAndUsesIncomingPrefs() {
        val local = SyncSnapshot(
            progress = mapOf("a" to 100L, "b" to 500L),
            subscriptions = setOf("s1"),
            favorites = setOf("f1"),
            playerStyleId = "local-player",
            lyricStyleId = "local-lyric",
            prefs = SyncPrefs(speed = 1f, wallpaper = "tint"),
        )
        val incoming = SyncSnapshot(
            progress = mapOf("a" to 300L, "b" to 200L, "c" to 50L),
            subscriptions = setOf("s2"),
            favorites = setOf("f2"),
            playerStyleId = "incoming-player",
            prefs = SyncPrefs(speed = 2f, wallpaper = "dusk", wallCols = 3),
        )
        val merged = SyncCodec.merge(local, incoming)
        assertEquals(mapOf("a" to 300L, "b" to 500L, "c" to 50L), merged.progress)
        assertEquals(setOf("s1", "s2"), merged.subscriptions)
        assertEquals(setOf("f1", "f2"), merged.favorites)
        assertEquals("incoming-player", merged.playerStyleId)
        assertEquals("local-lyric", merged.lyricStyleId)
        assertEquals(incoming.prefs, merged.prefs)
    }

    @Test
    fun encodeDecodeRoundTripsNewAdExcerptAndIntensiveFields() {
        val excerpt = Excerpt(
            id = "dst-abc-1a2b",
            episodeId = "smartless:ep1",
            title = "Episode 1",
            showName = "SmartLess",
            start = 12.5,
            end = 19.0,
            text = "Hello   world",
            at = 1_700_000_000_000L,
            clip = "",
        )
        val prefs = SyncPrefs(
            skipAds = true,
            skipLevel = SkipLevel.All.key,
            excerpts = listOf(excerpt),
            adEdits = mapOf(
                "smartless:ep1" to AdEdit(
                    added = listOf(AdRange(100f, 120f, "手动标记", strong = true, tag = "ad")),
                    hidden = listOf(10f to 20f),
                )
            ),
            intensiveProgress = mapOf("smartless:ep1" to listOf(true, false, true, false)),
            intensiveCollapsed = false,
            notes = listOf(NoteItem("smartless:ep1", "精听复述", "一句话复述", 123L)),
        )
        val snapshot = SyncSnapshot(
            exportedAt = 1_700_000_000_000L,
            progress = mapOf("smartless:ep1" to 60_000L),
            prefs = prefs,
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(snapshot))
        assertEquals(SkipLevel.All.key, decoded.prefs.skipLevel)
        assertTrue(decoded.prefs.skipAds)
        assertFalse(decoded.prefs.intensiveCollapsed)
        assertEquals(listOf(excerpt), decoded.prefs.excerpts)
        assertEquals(prefs.adEdits, decoded.prefs.adEdits)
        assertEquals(prefs.intensiveProgress, decoded.prefs.intensiveProgress)
        assertEquals(prefs.notes, decoded.prefs.notes)
    }

    @Test
    fun decodeOldJsonDefaultsNewFields() {
        val decoded = SyncCodec.decode(
            """{"app":"MyTranscript-Android","version":1,"prefs":{"speed":1.5}}"""
        )
        assertEquals(1.5f, decoded.prefs.speed, 0.0001f)
        assertFalse(decoded.prefs.gapless)
        assertFalse(decoded.prefs.skipAds)
        assertEquals(SkipLevel.AdsPromo.key, decoded.prefs.skipLevel)
        assertTrue(decoded.prefs.excerpts.isEmpty())
        assertTrue(decoded.prefs.adEdits.isEmpty())
        assertTrue(decoded.prefs.intensiveProgress.isEmpty())
        assertTrue(decoded.prefs.intensiveCollapsed)
        assertTrue(decoded.prefs.notes.isEmpty())
        // 旧备份没有段间距 → 默认 18dp
        assertEquals(18f, decoded.prefs.readerParaDp, 0.001f)
    }

    @Test
    fun paragraphSpacingClampsOnDecode() {
        val low = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":2}}""")
        assertEquals(6f, low.prefs.readerParaDp, 0.001f)
        val high = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":99}}""")
        assertEquals(36f, high.prefs.readerParaDp, 0.001f)
        val bogus = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":"oops"}}""")
        assertEquals(18f, bogus.prefs.readerParaDp, 0.001f)
    }

    @Test
    fun decodeToleratesInvalidNestedFields() {
        val decoded = SyncCodec.decode(
            """{"app":"MyTranscript-Android","version":1,"prefs":{"skipLevel":"bogus","excerpts":"oops","adEdits":{},"intensiveProgress":{},"notes":[]}}"""
        )
        assertEquals(SkipLevel.AdsPromo.key, decoded.prefs.skipLevel)
        assertTrue(decoded.prefs.excerpts.isEmpty())
        assertTrue(decoded.prefs.adEdits.isEmpty())
        assertTrue(decoded.prefs.intensiveProgress.isEmpty())
        assertTrue(decoded.prefs.notes.isEmpty())
    }

    @Test
    fun expressiveThemePrefsRoundTripDefaultsAndNormalize() {
        // 非默认值整圈往返（Kotlin 编解码路径；Rust 同口径由 cargo test 守）
        val prefs = SyncPrefs(
            expressiveTheme = "expressive",
            expressiveAppearance = "System",
            expressivePlayerStyle = "Immersive",
            expressiveTrLang = "Zh",
            expressiveMotion = false,
            expressiveDynamicColor = false,
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(SyncSnapshot(prefs = prefs)))
        assertEquals(prefs.expressiveTheme, decoded.prefs.expressiveTheme)
        assertEquals(prefs.expressiveAppearance, decoded.prefs.expressiveAppearance)
        assertEquals(prefs.expressivePlayerStyle, decoded.prefs.expressivePlayerStyle)
        assertEquals(prefs.expressiveTrLang, decoded.prefs.expressiveTrLang)
        assertFalse(decoded.prefs.expressiveMotion)
        assertFalse(decoded.prefs.expressiveDynamicColor)

        // 旧备份里没有这些字段 → 默认值（保持经典主题，不把老设备导入直接切主题）
        val old = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1,"prefs":{"speed":1.5}}""")
        assertEquals("classic", old.prefs.expressiveTheme)
        assertEquals("Dark", old.prefs.expressiveAppearance)
        assertEquals("Expressive", old.prefs.expressivePlayerStyle)
        assertEquals("En", old.prefs.expressiveTrLang)
        assertTrue(old.prefs.expressiveMotion && old.prefs.expressiveDynamicColor)

        // 非法取值回落默认；合法值两侧空白（或任意类型被 stringify）不污染取值域
        val bad = SyncCodec.decode(
            """{"app":"MyTranscript-Android","version":1,"prefs":{"expressiveTheme":" neon ","expressiveAppearance":"Neon","expressivePlayerStyle":"3D","expressiveTrLang":"Fr"}}"""
        )
        assertEquals("classic", bad.prefs.expressiveTheme)
        assertEquals("Dark", bad.prefs.expressiveAppearance)
        assertEquals("Expressive", bad.prefs.expressivePlayerStyle)
        assertEquals("En", bad.prefs.expressiveTrLang)
        val trimmed = SyncCodec.decode(
            """{"app":"MyTranscript-Android","version":1,"prefs":{"expressiveTheme":" expressive ","expressiveAppearance":"Light","expressivePlayerStyle":"Classic","expressiveTrLang":"Zh"}}"""
        )
        assertEquals("expressive", trimmed.prefs.expressiveTheme)
        assertEquals("Light", trimmed.prefs.expressiveAppearance)
        assertEquals("Classic", trimmed.prefs.expressivePlayerStyle)
        assertEquals("Zh", trimmed.prefs.expressiveTrLang)

        // 合并：偏好全以导入文件为准，主题开关跟 incoming 走
        val local = SyncSnapshot(prefs = SyncPrefs())
        val merged = SyncCodec.merge(local, SyncSnapshot(prefs = prefs))
        assertEquals("expressive", merged.prefs.expressiveTheme)
        assertEquals("Immersive", merged.prefs.expressivePlayerStyle)
    }

    @Test
    fun rejectsForeignJson() {
        assertThrows(IllegalArgumentException::class.java) {
            SyncCodec.decode("""{"app":"OtherApp","version":1}""")
        }
    }

    @Test
    fun themeLibraryMetadataRoundTripsDefaultsAndMerges() {
        val paper = """{"schema":1,"id":"paper","name":"Paper"}"""
        val midnight = """{"schema":1,"id":"midnight","name":"Midnight"}"""
        val snapshot = SyncSnapshot(
            themes = listOf(SyncTheme("paper", paper), SyncTheme("midnight", midnight)),
            activeThemeId = "paper",
        )
        val raw = SyncCodec.encode(snapshot)
        val decoded = SyncCodec.decode(raw)
        // 输出按 id 排序，避免跨端编码顺序差异
        assertEquals(listOf("midnight", "paper"), decoded.themes.map { it.id })
        assertEquals(midnight, decoded.themes[0].themeJson)
        assertEquals(paper, decoded.themes[1].themeJson)
        assertEquals("paper", decoded.activeThemeId)

        // 旧备份没有主题元数据 → 空主题库、无激活主题
        val old = SyncCodec.decode("""{"app":"MyTranscript-Android","version":1}""")
        assertTrue(old.themes.isEmpty())
        assertNull(old.activeThemeId)

        // 重复 id 后者覆盖，空白 id 丢弃，非对象条目忽略
        val messy = SyncCodec.decode(
            """{"app":"MyTranscript-Android","version":1,"themes":[{"id":"a","themeJson":"1"},{"id":" ","themeJson":"x"},"oops",{"id":"a","themeJson":"2"},{"id":"b","themeJson":"3"}],"activeThemeId":" a "}"""
        )
        assertEquals(listOf("a", "b"), messy.themes.map { it.id })
        assertEquals("2", messy.themes[0].themeJson)
        assertEquals("a", messy.activeThemeId)

        // 合并：主题并集、同 id 以导入文件为准；激活 id 导入文件有值则覆盖，缺省保留本地
        val local = SyncSnapshot(
            themes = listOf(SyncTheme("local", "L"), SyncTheme("paper", "old")),
            activeThemeId = "local",
        )
        val incoming = SyncSnapshot(
            themes = listOf(SyncTheme("paper", "new")),
            activeThemeId = null,
        )
        val merged = SyncCodec.merge(local, incoming)
        assertEquals(listOf("local", "paper"), merged.themes.map { it.id })
        assertEquals("new", merged.themes[1].themeJson)
        assertEquals("local", merged.activeThemeId)
        val mergedActive = SyncCodec.merge(local, SyncSnapshot(activeThemeId = "paper"))
        assertEquals("paper", mergedActive.activeThemeId)
    }

    @Test
    fun themeAssetsRoundTripAndMergePreservesLocalWhenIncomingEmpty() {
        val asset = SyncThemeAsset("bg/hero.png", "aGVsbG8=")
        val local = SyncSnapshot(
            themes = listOf(SyncTheme("paper", "{\"id\":\"paper\"}", listOf(asset))),
        )
        val raw = SyncCodec.encodeKotlin(local)
        assertTrue(raw.contains("\"assets\"[") || raw.contains("\"assets\""))
        val decoded = SyncCodec.decodeKotlin(raw)
        assertEquals(listOf(asset), decoded.themes.single().assets)
        assertTrue(SyncCodec.encodeKotlin(SyncSnapshot(themes = listOf(SyncTheme("plain", "{}"))))
            .contains("\"themeJson\":\"{}\""))

        val incoming = SyncSnapshot(themes = listOf(SyncTheme("paper", "{\"id\":\"paper\",\"name\":\"v2\"}")))
        val merged = SyncCodec.mergeKotlin(local, incoming)
        assertEquals(listOf(asset), merged.themes.single().assets)
        assertEquals("{\"id\":\"paper\",\"name\":\"v2\"}", merged.themes.single().themeJson)
        // 旧快照缺 assets 字段
        val old = SyncCodec.decodeKotlin("""{"app":"MyTranscript-Android","themes":[{"id":"paper","themeJson":"{}"}]}""")
        assertTrue(old.themes.single().assets.isEmpty())
    }
}
