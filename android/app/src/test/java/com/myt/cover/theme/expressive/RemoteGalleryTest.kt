package com.myt.cover.theme.expressive

import android.util.Base64
import com.myt.cover.theme.store.ThemeStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36])
class RemoteGalleryTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        RemoteGalleryStore.resetForTest(app)
        ThemeStore.resetForTests(app)
    }

    @After
    fun tearDown() {
        RemoteGalleryStore.resetForTest(app)
        ThemeStore.resetForTests(app)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun catalogJson(vararg items: String): String =
        """{"schema":1,"updated_at":"2026-12-31T00:00:00Z","items":[${items.joinToString(",")}]}"""

    private fun catalogItem(
        kind: String,
        id: String,
        name: String,
        download: String,
        size: Int,
        hash: String,
        preview: String = "previews/$kind/$id.webp.json",
    ): String = """{"kind":"$kind","id":"$id","name":"$name","author":"MyTranscript","version":1,""" +
        """"preview":"$preview","download":"$download","size":$size,"sha256":"$hash"}"""

    private class FakeFetcher(private val files: MutableMap<String, ByteArray>) : GalleryFetcher {
        val requests = mutableListOf<String>()
        override suspend fun fetch(path: String, maxBytes: Long): ByteArray {
            requests += path
            val bytes = files[path] ?: throw IOException("HTTP 404")
            if (bytes.size > maxBytes) throw IOException("内容过大")
            return bytes
        }
    }

    @Test
    fun parseCatalog_skipsUnsafeAndKeepsValidItems() {
        val text = catalogJson(
            catalogItem("player", "circle", "圆封面", "packages/player/circle.json", 10, "aa"),
            catalogItem("lyric", "../evil", "坏条目", "packages/lyric/x.json", 10, "aa"),
            catalogItem("unknown", "foo", "未知", "packages/x.json", 10, "aa"),
            catalogItem("theme", "paper-moon", "纸月", "packages/theme/paper-moon.json", 20, "bb"),
            // 重复 key 只保留第一条
            catalogItem("player", "circle", "重复", "packages/player/other.json", 10, "cc"),
        )
        val items = parseGalleryCatalog(text)
        assertEquals(listOf("player:circle", "theme:paper-moon"), items.map { it.key })
        assertTrue(parseGalleryCatalog("""{"schema":1,"items":[]}""").isEmpty())
        // schema 不兼容 / 缺失必须抛出
        for (bad in listOf("""{"schema":2,"items":[]}""", """{"items":[]}""", """{"schema":9,"items":[]}""")) {
            try {
                parseGalleryCatalog(bad)
                throw AssertionError("expected IOException")
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun parseRemotePackages_validateKindIdAndFollowSemantics() {
        val player = parseRemotePlayerStyle(
            """{"schema":1,"kind":"player","id":"circle","name":"圆封面","style":"circle",
               "player_style":{"cover":"disc","progress":"segmented","controls":["like","play"],"palette":"cover"}}""",
            "circle",
        )
        assertEquals(ExPlayerStyle.Circle, player.style)
        assertNotNull(player.spec)
        assertEquals("disc", player.spec?.cover)
        val visual = resolveExPlayerVisual(theme = null, userStyle = ExPlayerStyle.Classic, remote = player)
        assertEquals(ExPlayerStyle.Circle, visual.style)
        assertTrue(visual.styleFromTheme)
        assertEquals(ExCoverShape.Disc, visual.cover)
        assertEquals(ExProgressStyle.Segmented, visual.progress)

        val follow = parseRemoteLyricStyle(
            """{"schema":1,"kind":"lyric","id":"auto","name":"跟随播放器","style":"auto","follow_player":true}""",
            "auto",
        )
        assertTrue(follow.followPlayer)
        assertEquals(ExLyricStyle.Auto, follow.style)
        assertNull(follow.visual)

        val expressive = parseRemoteLyricStyle(
            """{"schema":1,"kind":"lyric","id":"expressive","name":"表现力","style":"expressive",
               "lyric_style":{"layout":"split","align":"left","highlight":"word_sweep","effect":"glow"}}""",
            "expressive",
        )
        assertTrue(!expressive.followPlayer)
        val lyricVisual = resolveExLyricVisual(
            theme = null,
            userStyle = ExLyricStyle.Classic,
            playerStyle = ExPlayerStyle.AppleMusic,
            remote = expressive,
        )
        assertEquals(ExLyricLayout.Split, lyricVisual.layout)
        assertEquals(ExLyricAlign.Start, lyricVisual.align)
        assertEquals(ExLyricHighlight.WordSweep, lyricVisual.highlight)
        assertEquals(ExLyricEffect.Glow, lyricVisual.effect)

        // id 不匹配必须拒绝
        try {
            parseRemotePlayerStyle("""{"schema":1,"kind":"player","id":"other","style":"circle"}""", "circle")
            throw AssertionError("expected IOException")
        } catch (_: IOException) {
        }
        try {
            parseRemoteLyricStyle("""{"schema":1,"kind":"player","id":"circle","style":"circle"}""", "circle")
            throw AssertionError("expected IOException")
        } catch (_: IOException) {
        }
    }

    @Test
    fun effectiveStyle_remoteOverridesFallback() {
        val remotePlayer = RemotePlayerStyle("immersive", "沉浸", ExPlayerStyle.Immersive)
        assertEquals(ExPlayerStyle.Immersive, effectiveExPlayerStyle(remotePlayer, ExPlayerStyle.Classic))
        assertEquals(ExPlayerStyle.Classic, effectiveExPlayerStyle(null, ExPlayerStyle.Classic))

        val follow = RemoteLyricStyle("auto", "跟随", ExLyricStyle.Auto, followPlayer = true, visual = null)
        assertEquals(ExLyricStyle.Circle, effectiveExLyricStyle(follow, ExLyricStyle.Classic, ExPlayerStyle.Circle))
        val fixed = RemoteLyricStyle("expressive", "表现力", ExLyricStyle.Expressive, followPlayer = false, visual = null)
        assertEquals(ExLyricStyle.Expressive, effectiveExLyricStyle(fixed, ExLyricStyle.Classic, ExPlayerStyle.Circle))
        assertEquals(ExLyricStyle.Classic, effectiveExLyricStyle(null, ExLyricStyle.Classic, ExPlayerStyle.Circle))
    }

    @Test
    fun previewPayload_decodesJsonWrapperAndPassesRawImage() {
        val raw = byteArrayOf(1, 2, 3, 4, 5)
        val wrapped = """{"schema":1,"mime":"image/webp","data":"${Base64.encodeToString(raw, Base64.NO_WRAP)}"}"""
            .toByteArray()
        assertArrayEquals(raw, RemoteGalleryStore.extractPreviewImageBytes(wrapped))
        assertArrayEquals(raw, RemoteGalleryStore.extractPreviewImageBytes(raw))
        try {
            RemoteGalleryStore.extractPreviewImageBytes("""{"schema":2,"data":"AQ=="}""".toByteArray())
            throw AssertionError("expected IOException")
        } catch (_: IOException) {
        }
        try {
            RemoteGalleryStore.extractPreviewImageBytes("""{"schema":1,"data":""}""".toByteArray())
            throw AssertionError("expected IOException")
        } catch (_: IOException) {
        }
    }

    @Test
    fun store_refreshDownloadApplyVerifyAndFallback() = runBlocking {
        val playerBytes = """{"schema":1,"kind":"player","id":"circle","name":"圆封面","style":"circle"}"""
            .toByteArray()
        val lyricBytes = """{"schema":1,"kind":"lyric","id":"classic","name":"经典","style":"classic"}"""
            .toByteArray()
        val themeBytes = """
            {"schema":2,"id":"paper-moon","name":"纸月",
             "light":{"bg":"#f4f1e8","panel":"#ebe6d8","ink":"#2b2a26","accent":"#8a6d3b"},
             "dark":{"bg":"#15141a","panel":"#1d1c24","ink":"#ece9e2","accent":"#c9a86a"}}
        """.trimIndent().toByteArray()
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            Base64.DEFAULT,
        )
        val previewBytes = """{"schema":1,"mime":"image/png","data":"${Base64.encodeToString(png, Base64.NO_WRAP)}"}"""
            .toByteArray()
        val fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    catalogItem("player", "circle", "圆封面", "packages/player/circle.json", playerBytes.size, sha256(playerBytes)),
                    catalogItem("player", "tampered", "被篡改", "packages/player/tampered.json", playerBytes.size, "deadbeef"),
                    catalogItem("lyric", "classic", "经典", "packages/lyric/classic.json", lyricBytes.size, sha256(lyricBytes)),
                    catalogItem("theme", "paper-moon", "纸月", "packages/theme/paper-moon.json", themeBytes.size, sha256(themeBytes)),
                ).toByteArray(),
                "packages/player/circle.json" to playerBytes,
                "packages/player/tampered.json" to playerBytes,
                "packages/lyric/classic.json" to lyricBytes,
                "packages/theme/paper-moon.json" to themeBytes,
                "previews/player/circle.webp.json" to previewBytes,
            )
        )
        RemoteGalleryStore.fetcher = fetcher
        RemoteGalleryStore.refresh(app, force = true)
        assertEquals(4, RemoteGalleryStore.state.catalog.size)
        assertEquals(1, RemoteGalleryStore.state.items(GalleryKind.Player).count { it.id == "circle" })
        assertTrue(File(app.filesDir, "gallery/catalog.json").isFile)

        val circle = RemoteGalleryStore.state.items(GalleryKind.Player).first { it.id == "circle" }
        RemoteGalleryStore.usePlayer(app, circle)
        assertEquals("circle", RemoteGalleryStore.state.selectedPlayerId)
        assertEquals(ExPlayerStyle.Circle, RemoteGalleryStore.state.playerPreset?.style)
        assertTrue("player:circle" in RemoteGalleryStore.state.installedStyleKeys)
        assertEquals(ExPlayerStyle.Circle, ExpressivePrefs.look.playerStyle)
        assertTrue(File(app.filesDir, "gallery/styles/player/circle.json").isFile)

        // 校验失败：保持原选择，不落盘，给出错误提示。
        val tampered = RemoteGalleryStore.state.items(GalleryKind.Player).first { it.id == "tampered" }
        RemoteGalleryStore.usePlayer(app, tampered)
        assertEquals("circle", RemoteGalleryStore.state.selectedPlayerId)
        assertEquals(GalleryKind.Player, RemoteGalleryStore.state.actionErrorKind)
        assertEquals("内容校验失败", RemoteGalleryStore.state.actionError)
        assertTrue(!File(app.filesDir, "gallery/styles/player/tampered.json").exists())
        RemoteGalleryStore.clearActionError(GalleryKind.Player)
        assertNull(RemoteGalleryStore.state.actionError)

        // 歌词样式
        val classic = RemoteGalleryStore.state.items(GalleryKind.Lyric).first()
        RemoteGalleryStore.useLyric(app, classic)
        assertEquals("classic", RemoteGalleryStore.state.selectedLyricId)
        assertEquals(ExLyricStyle.Classic, RemoteGalleryStore.state.lyricPreset?.style)
        assertEquals(ExLyricStyle.Classic, ExpressivePrefs.look.lyricStyle)

        // 已下载再次选择不重新联网
        val before = fetcher.requests.size
        RemoteGalleryStore.usePlayer(app, circle)
        assertEquals(before, fetcher.requests.size)

        // 主题：下载纯 theme.json 并导入激活
        val themeItem = RemoteGalleryStore.state.items(GalleryKind.Theme).first()
        RemoteGalleryStore.useTheme(app, themeItem)
        assertNull(RemoteGalleryStore.state.actionError)
        assertEquals("paper-moon", ThemeStore.state.activeId)
        assertTrue(ThemeStore.state.themes.any { it.id == "paper-moon" })

        // 预览图：JSON 封装里的 base64 被解码，磁盘缓存存的是解码后的图片字节
        val preview = RemoteGalleryStore.loadPreview(app, circle)
        assertNotNull(preview)
        assertNotNull(RemoteGalleryStore.state.previews[circle.previewKey])
        val cacheFile = File(app.filesDir, "gallery/previews/player_circle_v1.img")
        assertTrue(cacheFile.isFile)
        assertArrayEquals(png, cacheFile.readBytes())
    }

    @Test
    fun store_offlineKeepsCachedCatalogAndLoadsError() = runBlocking {
        val fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    catalogItem("player", "apple", "Apple", "packages/player/apple.json", 1, "aa"),
                ).toByteArray()
            )
        )
        RemoteGalleryStore.fetcher = fetcher
        RemoteGalleryStore.refresh(app, force = true)
        assertEquals(1, RemoteGalleryStore.state.catalog.size)

        // 断网强刷：保留已有目录，不抛异常，不出现目录错误阻塞界面。
        RemoteGalleryStore.fetcher = object : GalleryFetcher {
            override suspend fun fetch(path: String, maxBytes: Long): ByteArray = throw IOException("offline")
        }
        RemoteGalleryStore.refresh(app, force = true)
        assertEquals(1, RemoteGalleryStore.state.catalog.size)
        assertNull(RemoteGalleryStore.state.catalogError)

        // 冷启动恢复：只读本地预设文件与偏好，不联网。
        RemoteGalleryStore.resetForTest(app)
        val stylesDir = File(app.filesDir, "gallery/styles/player").apply { mkdirs() }
        File(stylesDir, "apple.json").writeText(
            """{"schema":1,"kind":"player","id":"apple","name":"Apple","style":"apple"}"""
        )
        app.getSharedPreferences("myt_remote_gallery", 0).edit().putString("player_id", "apple").apply()
        RemoteGalleryStore.ensureLoaded(app)
        assertEquals("apple", RemoteGalleryStore.state.selectedPlayerId)
        assertEquals(ExPlayerStyle.AppleMusic, RemoteGalleryStore.state.playerPreset?.style)
        assertTrue("player:apple" in RemoteGalleryStore.state.installedStyleKeys)
    }

    @Test
    fun store_emptyCatalogErrorOnFirstLoad() = runBlocking {
        RemoteGalleryStore.fetcher = object : GalleryFetcher {
            override suspend fun fetch(path: String, maxBytes: Long): ByteArray = throw IOException("offline")
        }
        RemoteGalleryStore.refresh(app, force = true)
        assertTrue(RemoteGalleryStore.state.catalog.isEmpty())
        assertEquals("无法连接主题仓库", RemoteGalleryStore.state.catalogError)
    }

    @Test
    fun themeRepo_settingNormalizesPersistsAndClearsOldCatalog() = runBlocking {
        assertEquals("https://github.com/lzoreal/MyTranscript-Themes", RemoteGalleryStore.themeRepo(app))
        assertTrue(!RemoteGalleryStore.saveThemeRepo(app, "http://github.com/a/b"))
        assertEquals("https://github.com/lzoreal/MyTranscript-Themes", RemoteGalleryStore.themeRepo(app))

        val custom = "https://github.com/owner/custom-themes"
        assertTrue(RemoteGalleryStore.saveThemeRepo(app, "$custom/"))
        assertEquals(custom, RemoteGalleryStore.themeRepo(app))

        val bytes = """{"schema":1,"kind":"player","id":"apple","name":"Apple","style":"apple"}""".toByteArray()
        RemoteGalleryStore.fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    catalogItem("player", "apple", "Apple", "packages/player/apple.json", bytes.size, sha256(bytes)),
                ).toByteArray(),
            )
        )
        RemoteGalleryStore.refresh(app, force = true)
        assertEquals(1, RemoteGalleryStore.state.catalog.size)
        assertTrue(File(app.filesDir, "gallery/catalog.json").isFile)

        // 切换仓库：清空旧目录与缓存，避免把上一仓库的目录展示给用户
        assertTrue(RemoteGalleryStore.saveThemeRepo(app, "https://mirror.example.com/themes"))
        assertTrue(RemoteGalleryStore.state.catalog.isEmpty())
        assertTrue(!File(app.filesDir, "gallery/catalog.json").isFile)
        assertEquals("https://mirror.example.com/themes", RemoteGalleryStore.themeRepo(app))

        // 空输入恢复默认 GitHub 仓库
        assertTrue(RemoteGalleryStore.saveThemeRepo(app, "   "))
        assertEquals("https://github.com/lzoreal/MyTranscript-Themes", RemoteGalleryStore.themeRepo(app))
    }
}
