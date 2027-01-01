package com.myt.cover.theme.store

import android.app.Application
import com.myt.cover.theme.schema.ThemeSchema
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeStoreTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    private val paper = """
        {
          "schema": 1,
          "id": "morning-paper",
          "name": "晨间纸张",
          "author": "me",
          "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
          "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" }
        }
    """.trimIndent()

    private val night = """
        {
          "schema": 1,
          "id": "night-study",
          "name": "夜读",
          "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" }
        }
    """.trimIndent()

    private val withAsset = """
        {
          "schema": 1,
          "id": "paper-pack",
          "name": "纸张主题包",
          "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
          "assets": [
            { "id": "paper-bg", "kind": "image", "path": "backgrounds/bg.png" },
            { "id": "card-nine", "kind": "image", "path": "cards/nine.png" }
          ],
          "background": { "light": { "asset": "paper-bg", "fit": "cover", "opacity": 1, "blur": 0, "dim": 0.1 } },
          "style": { "card_background": { "asset": "card-nine", "slice": 24 } }
        }
    """.trimIndent()

    @Before
    fun fresh() {
        ThemeStore.resetForTests(app)
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out[e.name] = z.readBytes()
            }
        }
        return out
    }

    @Test
    fun importJsonPersistsAndAutoActivates() {
        val result = ThemeStore.importTheme(app, paper.toByteArray())
        assertTrue(result.error, result.ok)
        assertEquals("morning-paper", result.id)
        assertEquals("晨间纸张", result.name)
        assertEquals("morning-paper", ThemeStore.state.activeId)
        assertEquals(1, ThemeStore.state.themes.size)
        assertEquals("me", ThemeStore.state.themes.single().author)
        assertFalse(ThemeStore.state.themes.single().hasAssets)
        assertEquals(paper, ThemeStore.exportJson(app, "morning-paper"))

        // 冷启动重新从磁盘读取。
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("morning-paper", ThemeStore.state.activeId)
        assertEquals("晨间纸张", ThemeStore.state.themes.single().name)
    }

    @Test
    fun rejectingInvalidThemeKeepsExistingLibrary() {
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        val bad = paper.replace("#1c1a16", "1c1a16").replace("morning-paper", "bad-theme")
        val result = ThemeStore.importTheme(app, bad.toByteArray())
        assertFalse(result.ok)
        assertNotNull(result.error)
        assertNotNull(ThemeStore.lastError)
        assertEquals(1, ThemeStore.state.themes.size)
        assertEquals("morning-paper", ThemeStore.state.activeId)

        val notJson = ThemeStore.importTheme(app, "not json".toByteArray())
        assertFalse(notJson.ok)
    }

    @Test
    fun importZipExtractsDeclaredAssetsAndExportsBundle() {
        val bg = "fake-png-bytes".toByteArray()
        val card = "fake-card-bytes".toByteArray()
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to bg,
            "assets/cards/nine.png" to card,
            "assets/ignored/extra.txt" to "x".toByteArray(),
        )
        val result = ThemeStore.importTheme(app, bundle)
        assertTrue(result.error, result.ok)
        assertTrue(ThemeStore.state.themes.single().hasAssets)
        assertEquals("paper-pack", ThemeStore.state.activeId)
        val bgFile = ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")
        assertNotNull(bgFile)
        assertEquals("fake-png-bytes", bgFile!!.readText())
        // 未声明的多余资源不落地。
        assertNull(ThemeStore.assetFile(app, "paper-pack", "ignored/extra.txt")?.takeIf { it.exists() })
        // 越界路径拒绝。
        assertNull(ThemeStore.assetFile(app, "paper-pack", "../morning-paper/theme.json"))

        val exported = ThemeStore.exportBundle(app, "paper-pack")
        assertNotNull(exported)
        val entries = unzip(exported!!)
        assertTrue(entries.containsKey("theme.json"))
        assertTrue(entries.containsKey("manifest.json"))
        assertEquals("fake-png-bytes", entries.getValue("assets/backgrounds/bg.png").toString(Charsets.UTF_8))
        val manifest = JSONObject(entries.getValue("manifest.json").toString(Charsets.UTF_8))
        assertEquals("paper-pack", manifest.getString("id"))
        assertEquals(2, manifest.getJSONArray("assets").length())
        // 导出包可再次导入（含单层包裹目录的变体）。
        ThemeStore.remove(app, "paper-pack")
        val wrapped = zip(
            "paper-pack/theme.json" to withAsset.toByteArray(),
            "paper-pack/assets/backgrounds/bg.png" to bg,
            "paper-pack/assets/cards/nine.png" to card,
        )
        assertTrue(ThemeStore.importTheme(app, wrapped).ok)
        assertEquals("fake-card-bytes", ThemeStore.assetFile(app, "paper-pack", "cards/nine.png")!!.readText())
    }

    @Test
    fun missingDeclaredAssetFailsWithoutCreatingTheme() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "only-bg".toByteArray(),
        )
        val result = ThemeStore.importTheme(app, bundle)
        assertFalse(result.ok)
        assertTrue(result.error!!.contains("缺少资源"))
        assertTrue(ThemeStore.state.themes.isEmpty())
        assertNull(ThemeStore.state.activeId)
    }

    @Test
    fun overwriteReplacesAssetsAndRemovesStaleFiles() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "v1".toByteArray(),
            "assets/cards/nine.png" to "v1".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        val v2 = """
            {
              "schema": 1,
              "id": "paper-pack",
              "name": "纸张主题包",
              "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
              "assets": [
                { "id": "paper-bg", "kind": "image", "path": "backgrounds/bg.png" }
              ],
              "background": { "light": { "asset": "paper-bg", "fit": "cover", "opacity": 1, "blur": 0, "dim": 0.1 } }
            }
        """.trimIndent()
        val bundle2 = zip(
            "theme.json" to v2.toByteArray(),
            "assets/backgrounds/bg.png" to "v2".toByteArray(),
        )
        val replaced = ThemeStore.importTheme(app, bundle2)
        assertTrue(replaced.error, replaced.ok)
        assertEquals("v2", ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")!!.readText())
        val card = ThemeStore.assetFile(app, "paper-pack", "cards/nine.png")
        assertFalse(card != null && card.exists())
        assertEquals(1, ThemeStore.state.themes.size)
    }

    @Test
    fun activateDeactivateRemoveAndReload() {
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertTrue(ThemeStore.importTheme(app, night.toByteArray()).ok)
        assertEquals(2, ThemeStore.state.themes.size)
        assertEquals("night-study", ThemeStore.state.activeId)

        assertTrue(ThemeStore.activate(app, "morning-paper"))
        assertEquals("morning-paper", ThemeStore.state.activeId)
        assertFalse(ThemeStore.activate(app, "missing"))

        ThemeStore.deactivate(app)
        assertNull(ThemeStore.state.activeId)
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertNull(ThemeStore.state.activeId)
        assertEquals(2, ThemeStore.state.themes.size)

        assertTrue(ThemeStore.activate(app, "night-study"))
        assertTrue(ThemeStore.remove(app, "night-study"))
        assertNull(ThemeStore.state.activeId)
        assertEquals(listOf("morning-paper"), ThemeStore.state.themes.map { it.id })
        assertNull(ThemeStore.exportJson(app, "night-study"))
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals(listOf("morning-paper"), ThemeStore.state.themes.map { it.id })
    }

    @Test
    fun exportBundleFailsWhenAssetFileMissing() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "a".toByteArray(),
            "assets/cards/nine.png" to "b".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        assertTrue(ThemeStore.assetFile(app, "paper-pack", "cards/nine.png")!!.delete())
        assertNull(ThemeStore.exportBundle(app, "paper-pack"))
        assertTrue(ThemeStore.lastError!!.contains("缺少资源"))
    }

    @Test
    fun importVerifiesDeclaredAssetBytesAndSha256() {
        val data = "fake-png-bytes".toByteArray()
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }
        val themed = withAsset.replace(
            "{ \"id\": \"paper-bg\", \"kind\": \"image\", \"path\": \"backgrounds/bg.png\" }",
            "{ \"id\": \"paper-bg\", \"kind\": \"image\", \"path\": \"backgrounds/bg.png\", \"bytes\": " + data.size + ", \"sha256\": \"" + sha + "\" }",
        )
        val good = ThemeStore.importTheme(
            app,
            zip("theme.json" to themed.toByteArray(), "assets/backgrounds/bg.png" to data, "assets/cards/nine.png" to "c".toByteArray()),
        )
        assertTrue(good.error, good.ok)

        // 声明的大小不符：拒绝且不写盘。
        ThemeStore.resetForTests(app)
        val badBytes = themed.replace("\"bytes\": " + data.size, "\"bytes\": 999")
        val r1 = ThemeStore.importTheme(
            app,
            zip("theme.json" to badBytes.toByteArray(), "assets/backgrounds/bg.png" to data, "assets/cards/nine.png" to "c".toByteArray()),
        )
        assertFalse(r1.ok)
        assertTrue(r1.error, r1.error!!.contains("大小不符"))
        assertFalse(File(app.filesDir, "themes/paper-pack").exists())

        // 声明的 sha256 不符：同样拒绝。
        val badHash = themed.replace(sha, "0".repeat(64))
        val r2 = ThemeStore.importTheme(
            app,
            zip("theme.json" to badHash.toByteArray(), "assets/backgrounds/bg.png" to data, "assets/cards/nine.png" to "c".toByteArray()),
        )
        assertFalse(r2.ok)
        assertTrue(r2.error, r2.error!!.contains("sha256"))
    }

    @Test
    fun applySyncLibraryInstallsThemesPreservesAssetsAndSkipsInvalid() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        val good = night
        val invalid = paper.replace("\"name\"", "\"name\": ")
        val applied = ThemeStore.applySyncLibrary(
            app,
            listOf(
                "paper-pack" to withAsset.replace("纸张主题包", "同步改名"),
                "night-study" to good,
                "bad-theme" to invalid,
            ),
            activeId = "night-study",
        )
        assertEquals(2, applied)
        assertEquals("night-study", ThemeStore.state.activeId)
        assertEquals("同步改名", ThemeStore.theme("paper-pack")!!.name)
        assertEquals("夜读", ThemeStore.theme("night-study")!!.name)
        assertNull(ThemeStore.theme("bad-theme"))
        // 保留本地已有资源文件
        assertEquals("bg", File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").readText())
        // 激活 id 指向不存在主题 → 停用
        assertEquals(0, ThemeStore.applySyncLibrary(app, emptyList(), activeId = "missing"))
        assertNull(ThemeStore.state.activeId)
        // 空同步（旧备份合并后）不清掉本地主题定义
        assertEquals(2, ThemeStore.state.themes.size)
        assertNotNull(ThemeStore.theme("paper-pack"))
    }

    @Test
    fun syncThemesCarryAssetsAndApplyRestoresVerifiedFiles() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        val synced = ThemeStore.syncThemes(app)
        val pack = synced.first { it.id == "paper-pack" }
        assertEquals(setOf("backgrounds/bg.png", "cards/nine.png"), pack.assets.map { it.path }.toSet())
        ThemeStore.remove(app, "paper-pack")
        assertFalse(File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").exists())

        // 非法 base64 资源跳过写入，但主题声明仍写入
        val tampered = pack.copy(assets = pack.assets.map {
            if (it.path == "backgrounds/bg.png") it.copy(base64 = "%%%") else it
        })
        val applied = ThemeStore.applySyncThemes(app, listOf(tampered), activeId = "paper-pack")
        assertEquals(1, applied)
        assertEquals("paper-pack", ThemeStore.state.activeId)
        assertFalse(File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").exists())
        assertEquals("nine", File(app.filesDir, "themes/paper-pack/assets/cards/nine.png").readText())

        // 正常同步携带资源
        ThemeStore.remove(app, "paper-pack")
        assertEquals(1, ThemeStore.applySyncThemes(app, synced, activeId = "paper-pack"))
        assertEquals("bg", File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").readText())
        assertEquals("nine", File(app.filesDir, "themes/paper-pack/assets/cards/nine.png").readText())
    }

    @Test
    fun statsListAssetsAndUpdateThemePreservesAssets() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        val assets = ThemeStore.listAssets(app, "paper-pack")
        assertEquals(setOf("backgrounds/bg.png", "cards/nine.png"), assets.map { it.path }.toSet())
        assertTrue(assets.all { it.exists })
        assertEquals(2L + 4L, assets.sumOf { it.bytes })
        val stats = ThemeStore.stats(app)
        assertEquals(1, stats.themeCount)
        assertEquals(2, stats.assetCount)
        assertEquals(6L, stats.assetBytes)

        // 编辑 theme.json：校验失败不覆盖；成功后保留 assets/
        assertFalse(ThemeStore.updateThemeJson(app, "paper-pack", "{bad").ok)
        assertNotNull(ThemeStore.lastError)
        val renamed = withAsset.replace("纸张主题包", "纸张主题包 2")
        assertTrue(ThemeStore.updateThemeJson(app, "paper-pack", renamed).ok)
        assertEquals("纸张主题包 2", ThemeStore.theme("paper-pack")!!.name)
        assertEquals("bg", File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").readText())
        assertFalse(ThemeStore.updateThemeJson(app, "paper-pack", night).ok)
    }

    @Test
    fun addRemoveAndCleanupAssets() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        // 残留未声明文件
        val stray = File(app.filesDir, "themes/paper-pack/assets/stray.bin")
        stray.parentFile.mkdirs()
        stray.writeBytes("stray".toByteArray())
        assertEquals(1, ThemeStore.removeUnusedAssets(app, "paper-pack"))
        assertFalse(stray.exists())
        assertTrue(File(app.filesDir, "themes/paper-pack/assets/backgrounds/bg.png").exists())

        val rel = ThemeStore.addAsset(app, "paper-pack", "hero.png", "pngdata".toByteArray())
        assertNotNull(rel)
        assertEquals("imports/hero.png", rel)
        val assets = ThemeStore.listAssets(app, "paper-pack")
        assertTrue(assets.any { it.path == "imports/hero.png" && it.exists && it.bytes == 7L })
        val themeJson = ThemeStore.theme("paper-pack")!!.themeJson
        val root = JSONObject(themeJson)
        val declared = root.getJSONArray("assets")
        assertTrue((0 until declared.length()).any { declared.getJSONObject(it).optString("path") == "imports/hero.png" })
        assertTrue(ThemeSchema.check(themeJson).ok)
        // 同名校验失败/重复导入自动改名
        val rel2 = ThemeStore.addAsset(app, "paper-pack", "hero.png", "x".toByteArray())
        assertEquals("imports/hero-2.png", rel2)
        assertTrue(ThemeStore.removeAsset(app, "paper-pack", rel!!))
        assertFalse(File(app.filesDir, "themes/paper-pack/assets/imports/hero.png").exists())
        val after = JSONObject(ThemeStore.theme("paper-pack")!!.themeJson).getJSONArray("assets")
        assertFalse((0 until after.length()).any { after.getJSONObject(it).optString("path") == "imports/hero.png" })
        assertNull(ThemeStore.addAsset(app, "missing", "x.png", "x".toByteArray()))
    }

    @Test
    fun readonlyThemeRejectsOverwriteEditDeleteAndAssetWrites() {
        val locked = paper.replace("\"author\": \"me\",", "\"author\": \"me\",\n          \"readonly\": true,")
        val imported = ThemeStore.importTheme(app, locked.toByteArray())
        assertTrue(imported.error, imported.ok)
        val stored = ThemeStore.theme("morning-paper")!!
        assertTrue(stored.readonly)

        val edited = locked.replace("晨间纸张", "改名")
        assertFalse(ThemeStore.updateThemeJson(app, "morning-paper", edited).ok)
        assertTrue(ThemeStore.lastError!!.contains("只读"))
        assertEquals("晨间纸张", ThemeStore.theme("morning-paper")!!.name)

        assertFalse(ThemeStore.remove(app, "morning-paper"))
        assertNotNull(ThemeStore.theme("morning-paper"))

        val rel = ThemeStore.addAsset(app, "morning-paper", "x.png", "x".toByteArray())
        assertNull(rel)
        assertTrue(ThemeStore.lastError!!.contains("只读"))

        val bundle = zip(
            "theme.json" to withAsset.replace("\"name\": \"纸张主题包\",", "\"name\": \"纸张主题包\", \"readonly\": true,").encodeToByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        assertFalse(ThemeStore.removeAsset(app, "paper-pack", "backgrounds/bg.png"))
        assertNotNull(ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")?.takeIf { it.exists() })
        assertEquals(0, ThemeStore.removeUnusedAssets(app, "paper-pack"))
        // 覆盖导入只读主题被拒绝，旧内容不变。
        val overwrite = ThemeStore.importTheme(app, zip(
            "theme.json" to withAsset.replace("纸张主题包", "覆盖").encodeToByteArray(),
            "assets/backgrounds/bg.png" to "new".toByteArray(),
            "assets/cards/nine.png" to "new".toByteArray(),
        ))
        assertFalse(overwrite.ok)
        assertTrue(overwrite.error!!.contains("只读"))
        assertEquals("纸张主题包", ThemeStore.theme("paper-pack")!!.name)
        assertEquals("bg", ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")!!.readText())

        // 同步也不覆盖只读主题。
        assertEquals(0, ThemeStore.applySyncLibrary(app, listOf("paper-pack" to withAsset.replace("纸张主题包", "同步覆盖")), "paper-pack"))
        assertEquals("纸张主题包", ThemeStore.theme("paper-pack")!!.name)
    }

    @Test
    fun archiveExportsAndImportsMultipleThemesWithOptionalEncryption() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        assertTrue(ThemeStore.importTheme(app, night.toByteArray()).ok)
        ThemeStore.activate(app, "paper-pack")

        // 明文多主题归档。
        val plain = ThemeStore.exportArchive(app)
        assertNotNull(plain)
        assertEquals("myt-theme-archive", JSONObject(plain!!).getString("format"))
        assertEquals(2, JSONObject(plain).getJSONArray("themes").length())
        assertEquals("paper-pack", JSONObject(plain).getString("active"))
        assertTrue(plain.contains("morning-paper") || JSONObject(plain).getJSONArray("themes").length() == 2)

        // 加密归档：信封结构与 mt-core 一致，错误密码/缺密码拒绝。
        val encrypted = ThemeStore.exportArchive(app, password = "secret")
        assertNotNull(encrypted)
        val env = JSONObject(encrypted!!)
        assertEquals("myt-theme-envelope", env.getString("format"))
        assertEquals(1, env.getInt("version"))
        assertEquals("pbkdf2-hmac-sha256", env.getString("kdf"))
        assertEquals(60000, env.getInt("iterations"))
        assertEquals("aes-256-ctr", env.getString("cipher"))
        assertEquals("hmac-sha256", env.getString("mac"))
        assertFalse(encrypted.contains("paper-pack"))
        assertFalse(encrypted.contains("晨间纸张"))

        ThemeStore.resetForTests(app)
        val noPwd = ThemeStore.importArchive(app, encrypted, null)
        assertFalse(noPwd.ok)
        val wrong = ThemeStore.importArchive(app, encrypted, "wrong")
        assertFalse(wrong.ok)
        assertTrue(wrong.error!!.contains("密码"))

        val ok = ThemeStore.importArchive(app, encrypted, "secret")
        assertTrue(ok.error, ok.ok)
        assertEquals(2, ok.count)
        assertEquals("paper-pack", ok.activeId)
        assertEquals(setOf("night-study", "paper-pack"), ThemeStore.state.themes.map { it.id }.toSet())
        assertEquals("bg", ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")!!.readText())
        assertEquals("nine", ThemeStore.assetFile(app, "paper-pack", "cards/nine.png")!!.readText())
        assertEquals("paper-pack", ThemeStore.state.activeId)

        // 标记只读后导出 → 导入保留只读并可冷启动读取。
        val ro = ThemeStore.exportArchive(app, markReadonly = true)
        assertNotNull(ro)
        ThemeStore.resetForTests(app)
        val imported = ThemeStore.importArchive(app, ro!!)
        assertTrue(imported.error, imported.ok)
        assertTrue(ThemeStore.state.themes.all { it.readonly })
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertTrue(ThemeStore.state.themes.all { it.readonly })
        assertFalse(ThemeStore.remove(app, "paper-pack"))
        // 已存在只读主题时，导入同名归档整体拒绝且不落盘新主题。
        val bad = ThemeStore.importArchive(app, plain)
        assertFalse(bad.ok)
        assertTrue(bad.error!!.contains("只读"))
        assertEquals(2, ThemeStore.state.themes.size)
    }

    @Test
    fun decryptsRustEnvelopeVectorAndKeepsReadonly() {
        // mt-core encrypt_envelope(archive, "秘密-pass") 生成的确定性跨端测试向量。
        val envelope = """
            {
              "format": "myt-theme-envelope",
              "version": 1,
              "kdf": "pbkdf2-hmac-sha256",
              "iterations": 60000,
              "cipher": "aes-256-ctr",
              "mac": "hmac-sha256",
              "salt": "HcLi7FV1O9Mk3YAndHsPlA==",
              "iv": "vvlg7GuXzR8dFOJJWBrb7Q==",
              "data": "NjPflkifIDmESDTPhJzZPLfy4eQpsHeGazTrpxWyQI5g0CTsmV1Hn5IPoG7gSqzzXOtNUjp/9G/u0sY159COQXBc3IKOGDPsN+IJB9DD8/fpu0IBEjTjabhRRqYmT8CYVzYQbL4nrgr62qI3KepcY3rRuhgAk0+xZSdsbHSH17SNvp66AopeGDQxO7dMonnh4E2iTsuXKDo/ePAEzOa/P8eSIZQn0cyZFQ7vFan8Hbeu3xIqVohJYxZ8LB0t0FIYY1/YuuZg2qHsr7WFxmST76xh3MCPbgtoKPWfEu9IGcePWVTfaCk/H8uwpZHX1XEdUU6bdrKvOX+DM7nsFhOKEWT1JDSja5NrchPkUd2nTlWRHf86/9PbhTHdsHamT53CGq1HXCvYREQnBRH5mgobQCNXHDvhjKlQSB2+w5YoD3jtu28MjQgtMM1MRVDeFa5jiVObHQRDLICfcbWPZoN6Z3vREGy7U05dxUXuBWtyJQGkquHmyJ9Wf6Y=",
              "tag": "fZE+OfCRxJQzYFvshnuGamvk7jU880SbdR7jylrVxm0="
            }
        """.trimIndent()
        val wrong = ThemeStore.importArchive(app, envelope, "wrong")
        assertFalse(wrong.ok)
        assertTrue(wrong.error!!.contains("密码"))
        assertTrue(ThemeStore.state.themes.isEmpty())

        val ok = ThemeStore.importArchive(app, envelope, "秘密-pass")
        assertTrue(ok.error, ok.ok)
        assertEquals(2, ok.count)
        assertEquals("tiny-a", ok.activeId)
        assertEquals(setOf("tiny-a", "tiny-b"), ThemeStore.state.themes.map { it.id }.toSet())
        assertTrue(ThemeStore.state.themes.all { it.readonly })
        assertEquals("tiny-a", ThemeStore.state.activeId)
        assertEquals("#2255cc", JSONObject(ThemeStore.theme("tiny-a")!!.themeJson).getJSONObject("light").getString("accent"))
    }

    @Test
    fun archiveRejectsTamperedAssetAndDuplicateIds() {
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        val plain = ThemeStore.exportArchive(app)!!
        val arc = JSONObject(plain)
        val entry = arc.getJSONArray("themes").getJSONObject(0)
        entry.put("spec", JSONObject(paper.replace("#1c1a16", "1c1a16")))
        assertFalse(ThemeStore.importArchive(app, arc.toString()).ok)

        // 资源缺失/摘要不符拒绝。
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        ThemeStore.resetForTests(app)
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        val withAssets = JSONObject(ThemeStore.exportArchive(app)!!)
        val assets = withAssets.getJSONArray("themes").getJSONObject(0).getJSONObject("assets")
        assets.remove("backgrounds/bg.png")
        val bad = ThemeStore.importArchive(app, withAssets.toString())
        assertFalse(bad.ok)
        assertTrue(bad.error!!.contains("缺少资源"))
    }

    @Test
    fun resourceCenterCountsUnusedDeclaredAndCleanupRemovesThem() {
        val bundle = zip(
            "theme.json" to withAsset.toByteArray(),
            "assets/backgrounds/bg.png" to "bg".toByteArray(),
            "assets/cards/nine.png" to "nine".toByteArray(),
        )
        assertTrue(ThemeStore.importTheme(app, bundle).ok)
        // 新增一个声明了但未被背景/卡片引用的图片资源。
        val rel = ThemeStore.addAsset(app, "paper-pack", "hero.png", "hero".toByteArray())
        assertEquals("imports/hero.png", rel)
        val stray = File(app.filesDir, "themes/paper-pack/assets/stray.bin")
        stray.parentFile.mkdirs()
        stray.writeBytes("x".toByteArray())

        val center = ThemeStore.resourceCenter(app)
        assertEquals(1, center.themeCount)
        assertEquals(3, center.declaredCount)
        assertEquals(1, center.unusedDeclaredCount)
        assertEquals(4, center.diskFiles)

        assertEquals(2, ThemeStore.cleanupResources(app))
        assertNull(ThemeStore.assetFile(app, "paper-pack", "imports/hero.png")?.takeIf { it.exists() })
        assertFalse(stray.exists())
        assertNotNull(ThemeStore.assetFile(app, "paper-pack", "backgrounds/bg.png")?.takeIf { it.exists() })
        assertNotNull(ThemeStore.assetFile(app, "paper-pack", "cards/nine.png")?.takeIf { it.exists() })
        val after = ThemeStore.resourceCenter(app)
        assertEquals(2, after.declaredCount)
        assertEquals(0, after.unusedDeclaredCount)
        assertEquals(2, after.diskFiles)
    }

    @Test
    fun bindShowPersistsAndSurvivesReloadWhileOnlyAffectingBoundShow() {
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertTrue(ThemeStore.importTheme(app, night.toByteArray()).ok)
        assertTrue(ThemeStore.activate(app, "morning-paper"))
        assertTrue(ThemeStore.bindShow(app, "show-a", "night-study"))
        assertEquals("night-study", ThemeStore.bindingForShow("show-a"))
        assertEquals("night-study", ThemeStore.effectiveTheme("show-a")?.id)
        assertEquals("morning-paper", ThemeStore.effectiveTheme(null)?.id)
        assertEquals("morning-paper", ThemeStore.effectiveTheme("show-b")?.id)
        assertFalse(ThemeStore.bindShow(app, "show-a", "missing"))
        assertEquals("night-study", ThemeStore.bindingForShow("show-a"))

        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("night-study", ThemeStore.bindingForShow("show-a"))
        assertTrue(ThemeStore.unbindShow(app, "show-a"))
        assertNull(ThemeStore.bindingForShow("show-a"))

        assertTrue(ThemeStore.bindShow(app, "show-a", "night-study"))
        assertTrue(ThemeStore.remove(app, "night-study"))
        assertNull(ThemeStore.bindingForShow("show-a"))
        assertEquals("morning-paper", ThemeStore.effectiveTheme("show-a")?.id)
    }

    @Test
    fun mixMergesOverlayTokensAndFontsOntoBaseSkeleton() {
        val overlay = """
            {
              "schema": 1, "id": "night-study", "name": "夜读",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "dark": { "bg": "#101010", "panel": "#181818", "ink": "#f2f2f2", "accent": "#55aaee" },
              "style": { "font_ui": "SerifCustom" }
            }
        """.trimIndent()
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertTrue(ThemeStore.importTheme(app, overlay.toByteArray()).ok)
        assertTrue(ThemeStore.activate(app, "morning-paper"))
        assertFalse(ThemeStore.setMix(app, "morning-paper", "morning-paper"))
        assertTrue(ThemeStore.setMix(app, "morning-paper", "night-study"))
        val eff = ThemeStore.effectiveTheme()
        assertNotNull(eff)
        assertEquals("morning-paper", eff!!.id)
        val merged = JSONObject(eff.themeJson)
        assertEquals("morning-paper", merged.getString("id"))
        assertEquals("#55aaee", merged.getJSONObject("dark").getString("accent"))
        assertEquals("SerifCustom", merged.getJSONObject("style").getString("font_ui"))

        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("night-study", ThemeStore.state.mix?.overlay)
        assertEquals("#55aaee", JSONObject(ThemeStore.effectiveTheme()!!.themeJson).getJSONObject("dark").getString("accent"))
        ThemeStore.clearMix(app)
        assertNull(ThemeStore.state.mix)
        assertEquals(paper, ThemeStore.effectiveTheme()!!.themeJson)

        assertTrue(ThemeStore.setMix(app, "morning-paper", "night-study"))
        assertTrue(ThemeStore.remove(app, "night-study"))
        assertNull(ThemeStore.state.mix)
    }

    @Test
    fun independentStyleSlotsPersistFallbackAndClearOnDelete() {
        val styleProvider = """
            {
              "schema": 2, "id": "style-pack", "name": "样式包",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "player_style": { "archetype": "vinyl", "controls": ["like", "play"] },
              "lyric_style": { "layout": "focus", "align": "left" }
            }
        """.trimIndent()
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertTrue(ThemeStore.importTheme(app, styleProvider.toByteArray()).ok)
        assertTrue(ThemeStore.activate(app, "morning-paper"))
        assertTrue(ThemeStore.declaresStyle(ThemeStore.theme("style-pack")!!.themeJson, ThemeStyleSlot.Player))
        assertFalse(ThemeStore.declaresStyle(paper, ThemeStyleSlot.Lyric))
        assertNull(ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player))

        assertFalse(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "missing"))
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "style-pack"))
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Lyric, "style-pack"))
        val player = ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player)
        assertNotNull(player)
        assertEquals("style-pack", player!!.id)
        assertEquals("style-pack", player.assetsId)
        assertEquals("vinyl", JSONObject(player.themeJson).getJSONObject("player_style").getString("archetype"))
        assertEquals("morning-paper", ThemeStore.effectiveTheme()?.id)

        // 普通主题被选作槽位但未声明对应样式时回退为跟随当前主题。
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "morning-paper"))
        assertNull(ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player))

        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("morning-paper", ThemeStore.state.playerStyleId)
        assertEquals("style-pack", ThemeStore.state.lyricStyleId)

        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "style-pack"))
        assertTrue(ThemeStore.remove(app, "style-pack"))
        assertNull(ThemeStore.state.playerStyleId)
        assertNull(ThemeStore.state.lyricStyleId)
        assertNull(ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Lyric))

        assertTrue(ThemeStore.importTheme(app, styleProvider.toByteArray()).ok)
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "style-pack"))
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, null))
        assertNull(ThemeStore.state.playerStyleId)
    }

    @Test
    fun syncAndArchiveCarryIndependentStyleSlots() {
        val styleProvider = """
            {
              "schema": 2, "id": "style-pack", "name": "样式包",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "player_style": { "archetype": "vinyl", "controls": ["like", "play"] },
              "lyric_style": { "layout": "focus", "align": "left" }
            }
        """.trimIndent()
        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertTrue(ThemeStore.importTheme(app, styleProvider.toByteArray()).ok)
        assertTrue(ThemeStore.activate(app, "morning-paper"))

        val synced = ThemeStore.syncThemes(app)
        assertEquals(
            2,
            ThemeStore.applySyncThemes(
                app,
                synced,
                activeId = "morning-paper",
                playerStyleId = "style-pack",
                lyricStyleId = "style-pack",
            ),
        )
        assertEquals("style-pack", ThemeStore.state.playerStyleId)
        assertEquals("style-pack", ThemeStore.state.lyricStyleId)
        assertEquals("style-pack", ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player)?.id)
        // 来源主题未声明对应样式 → 槽位被清空，回退跟随当前主题。
        ThemeStore.applySyncThemes(
            app,
            synced,
            activeId = "morning-paper",
            playerStyleId = "morning-paper",
            lyricStyleId = "missing",
        )
        assertNull(ThemeStore.state.playerStyleId)
        assertNull(ThemeStore.state.lyricStyleId)
        assertNull(ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player))
        ThemeStore.applySyncThemes(app, synced, activeId = "morning-paper", playerStyleId = "style-pack", lyricStyleId = "style-pack")
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("style-pack", ThemeStore.state.playerStyleId)
        assertEquals("style-pack", ThemeStore.state.lyricStyleId)

        val plain = ThemeStore.exportArchive(app)!!
        val arc = JSONObject(plain)
        assertEquals("style-pack", arc.getString("playerStyleId"))
        assertEquals("style-pack", arc.getString("lyricStyleId"))
        ThemeStore.resetForTests(app)
        val imported = ThemeStore.importArchive(app, plain)
        assertTrue(imported.error, imported.ok)
        assertEquals("style-pack", ThemeStore.state.playerStyleId)
        assertEquals("style-pack", ThemeStore.state.lyricStyleId)
        assertEquals("style-pack", ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player)?.id)
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals("style-pack", ThemeStore.state.lyricStyleId)

        // 篡改槽位指向未声明样式的主题 → 拒绝且不落盘。
        val badArc = JSONObject(plain).put("playerStyleId", "morning-paper")
        ThemeStore.resetForTests(app)
        val bad = ThemeStore.importArchive(app, badArc.toString())
        assertFalse(bad.ok)
        assertTrue(bad.error!!.contains("未声明"))
        assertTrue(ThemeStore.state.themes.isEmpty())
    }

    @Test
    fun scheduleEvaluatesDailyWindowRandomModeAndPersists() {
        val day = ThemeScheduleConfig("07:00", "19:00")
        assertEquals("dark", ThemeStore.modeAt(day, 6 * 60 + 59))
        assertEquals("light", ThemeStore.modeAt(day, 7 * 60))
        assertEquals("light", ThemeStore.modeAt(day, 18 * 60 + 59))
        assertEquals("dark", ThemeStore.modeAt(day, 19 * 60))
        val tied = ThemeScheduleConfig("07:00", "07:00")
        assertEquals("light", ThemeStore.modeAt(tied, 7 * 60))
        assertEquals("light", ThemeStore.modeAt(tied, 23 * 60))
        // 跨夜：light_at > dark_at 时亮色区间为 [light_at, 24h) ∪ [00:00, dark_at)，与桌面一致。
        val overnight = ThemeScheduleConfig("22:00", "06:00")
        assertEquals("light", ThemeStore.modeAt(overnight, 23 * 60))
        assertEquals("light", ThemeStore.modeAt(overnight, 5 * 60 + 59))
        assertEquals("dark", ThemeStore.modeAt(overnight, 6 * 60))
        assertEquals("dark", ThemeStore.modeAt(overnight, 12 * 60))

        assertTrue(ThemeStore.importTheme(app, paper.toByteArray()).ok)
        assertFalse(ThemeStore.setSchedule(app, ThemeScheduleConfig("25:00", "19:00")))
        assertTrue(ThemeStore.setSchedule(app, ThemeScheduleConfig("07:00", "19:00", random = false)))
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val morning = java.util.GregorianCalendar(utc).apply {
            set(2026, java.util.Calendar.DECEMBER, 30, 8, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val evening = java.util.GregorianCalendar(utc).apply {
            set(2026, java.util.Calendar.DECEMBER, 30, 20, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(false, ThemeStore.scheduleDark(morning, utc))
        assertEquals(true, ThemeStore.scheduleDark(evening, utc))

        assertTrue(ThemeStore.setSchedule(app, ThemeScheduleConfig("07:00", "19:00", random = true)))
        val expected = ThemeStore.modeForDay(20261230L) == "dark"
        assertEquals(expected, ThemeStore.scheduleDark(evening, utc))
        ThemeStore.resetForTestsKeepData()
        ThemeStore.ensure(app)
        assertEquals(true, ThemeStore.state.schedule?.random)
        ThemeStore.clearSchedule(app)
        assertNull(ThemeStore.state.schedule)
        assertNull(ThemeStore.scheduleDark(evening, utc))
    }
}

/** 模拟进程重启：只清内存缓存，保留磁盘主题库。 */
private fun ThemeStore.resetForTestsKeepData() {
    clearMemoryForTests()
}
