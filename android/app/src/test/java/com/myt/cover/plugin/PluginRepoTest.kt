package com.myt.cover.plugin

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PluginRepoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        PluginRepoStore.resetForTest(app)
    }

    @After
    fun tearDown() {
        PluginRepoStore.resetForTest(app)
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun catalogJson(vararg items: String): String =
        """{"schema":1,"updated_at":"2026-12-31T00:00:00Z","items":[${items.joinToString(",")}]}"""

    private fun itemJson(
        id: String,
        name: String,
        download: String,
        size: Int,
        hash: String,
        version: String = "0.1.0",
    ): String = """{"id":"$id","name":"$name","author":"MyTranscript","version":"$version",""" +
        """"description":"示例插件","download":"$download","size":$size,"sha256":"$hash"}"""

    private class FakeFetcher(private val files: MutableMap<String, ByteArray>) : PluginRepoFetcher {
        val requests = mutableListOf<String>()
        override suspend fun fetch(path: String, maxBytes: Long): ByteArray {
            requests += path
            val bytes = files[path] ?: throw IOException("HTTP 404")
            if (bytes.size > maxBytes) throw IOException("内容过大")
            return bytes
        }
    }

    private class FakeInstaller : PluginPackageInstaller {
        val installed = mutableListOf<File>()
        var fail: String? = null
        override suspend fun install(context: Context, zipFile: File): Result<String> {
            installed += zipFile
            val reason = fail
            return if (reason != null) Result.failure(IllegalStateException(reason))
            else Result.success("示例插件")
        }
    }

    @Test
    fun parseCatalog_skipsUnsafeAndDuplicateItems() {
        val aa = "a".repeat(64)
        val text = catalogJson(
            itemJson("demo", "示例插件", "packages/demo.zip", 10, aa),
            itemJson("demo", "重复", "packages/demo2.zip", 10, aa),
            itemJson("../evil", "坏 ID", "packages/evil.zip", 10, aa),
            itemJson("badpath", "坏路径", "../evil.zip", 10, aa),
            itemJson("notzip", "非压缩包", "packages/notzip.json", 10, aa),
            itemJson("badhash", "坏哈希", "packages/badhash.zip", 10, "deadbeef"),
        )
        val items = parsePluginCatalog(text)
        assertEquals(listOf("demo"), items.map { it.id })
        assertEquals("示例插件", items.first().name)
        assertTrue(parsePluginCatalog("""{"schema":1,"items":[]}""").isEmpty())
        for (bad in listOf("""{"schema":2,"items":[]}""", """{"items":[]}""")) {
            try {
                parsePluginCatalog(bad)
                throw AssertionError("expected IOException")
            } catch (_: IOException) {
            }
        }
    }

    @Test
    fun store_refreshInstallVerifyAndRejectTamperedPackage() = runBlocking {
        val goodZip = "PK\u0003\u0004demo-zip".toByteArray()
        val badZip = "PK\u0003\u0004bad-zip".toByteArray()
        val fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    itemJson("demo", "示例插件", "packages/demo.zip", goodZip.size, sha256(goodZip)),
                    itemJson("tampered", "被篡改", "packages/tampered.zip", badZip.size, sha256(goodZip)),
                ).toByteArray(),
                "packages/demo.zip" to goodZip,
                "packages/tampered.zip" to badZip,
            )
        )
        val installer = FakeInstaller()
        PluginRepoStore.fetcher = fetcher
        PluginRepoStore.installer = installer
        PluginRepoStore.refresh(app, force = true)
        assertEquals(2, PluginRepoStore.state.catalog.size)
        assertNull(PluginRepoStore.state.catalogError)
        assertTrue(File(app.filesDir, "plugin-repo/catalog.json").isFile)

        val demo = PluginRepoStore.state.catalog.first { it.id == "demo" }
        assertTrue(PluginRepoStore.install(app, demo))
        assertEquals(1, installer.installed.size)
        assertFalse("临时 zip 安装后应清理", installer.installed.first().exists())
        assertEquals(setOf("demo"), PluginRepoStore.state.installedIds)
        assertEquals(1, PluginRepoStore.state.revision)
        assertEquals("已安装：示例插件", PluginRepoStore.state.actionMessage)
        // 已安装的不重复安装
        assertFalse(PluginRepoStore.install(app, demo))
        assertEquals(1, installer.installed.size)

        val tampered = PluginRepoStore.state.catalog.first { it.id == "tampered" }
        assertFalse(PluginRepoStore.install(app, tampered))
        assertNotNull(PluginRepoStore.state.actionError)
        assertTrue(PluginRepoStore.state.actionError!!.contains("校验"))
        assertEquals(1, installer.installed.size)
    }

    @Test
    fun store_installerFailureIsReportedAndDoesNotMarkInstalled() = runBlocking {
        val zip = "PK\u0003\u0004demo".toByteArray()
        PluginRepoStore.fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(itemJson("demo", "示例插件", "packages/demo.zip", zip.size, sha256(zip))).toByteArray(),
                "packages/demo.zip" to zip,
            )
        )
        PluginRepoStore.installer = FakeInstaller().apply { fail = "插件清单无效" }
        PluginRepoStore.refresh(app, force = true)
        val item = PluginRepoStore.state.catalog.first()
        assertFalse(PluginRepoStore.install(app, item))
        assertTrue(PluginRepoStore.state.installedIds.isEmpty())
        assertTrue(PluginRepoStore.state.actionError!!.contains("插件清单无效"))
    }

    @Test
    fun versionCompare_normalizesPrefixAndComparesNumericSegments() {
        assertEquals("1.0.0", normalizePluginVersion("vv1.0.0"))
        assertEquals("1.2.0", normalizePluginVersion("  v1.2.0 "))
        assertTrue(comparePluginVersion("1.0.10", "1.0.9") > 0)
        assertEquals(0, comparePluginVersion("v1.2.0", "1.2.0"))
        assertTrue(comparePluginVersion("1.2.0", "1.2.0-beta") > 0)
        assertTrue(comparePluginVersion("2.0", "1.9.9") > 0)
        assertTrue(comparePluginVersion("1.0.0-beta.2", "1.0.0-beta.1") > 0)
    }

    @Test
    fun store_marksUpdateOnlyWhenCatalogIsNewerAndAllowsReinstallAsUpdate() = runBlocking {
        val zip = "PK\u0003\u0004demo-v9".toByteArray()
        val item = PluginRepoItem(
            id = "demo",
            name = "示例插件",
            version = "0.9.0",
            download = "packages/demo.zip",
            size = zip.size.toLong(),
            sha256 = sha256(zip),
        )
        val fetcher = FakeFetcher(mutableMapOf("packages/demo.zip" to zip))
        val installer = FakeInstaller()

        // 目录版本不高于本机：不显示可更新，也不允许重装
        PluginRepoStore.seedForTest(
            app,
            catalog = listOf(item),
            installedIds = setOf("demo"),
            installedVersions = mapOf("demo" to "0.9.0"),
        )
        assertFalse(pluginUpdateAvailable(item, PluginRepoStore.state))
        assertFalse(PluginRepoStore.install(app, item))
        assertTrue(installer.installed.isEmpty())

        // 本机 0.7.0、目录 0.9.0：可更新，安装后版本跟进且不再提示
        PluginRepoStore.seedForTest(
            app,
            catalog = listOf(item.copy(version = "0.7.0")),
            installedIds = setOf("demo"),
            installedVersions = mapOf("demo" to "0.7.0"),
        )
        PluginRepoStore.fetcher = fetcher
        PluginRepoStore.installer = installer
        assertFalse(pluginUpdateAvailable(PluginRepoStore.state.catalog.first(), PluginRepoStore.state))
        assertTrue(pluginUpdateAvailable(item, PluginRepoStore.state))
        assertTrue(PluginRepoStore.install(app, item))
        assertEquals("已更新：示例插件", PluginRepoStore.state.actionMessage)
        assertEquals(mapOf("demo" to "0.9.0"), PluginRepoStore.state.installedVersions)
        assertFalse(pluginUpdateAvailable(item, PluginRepoStore.state))
        assertFalse(PluginRepoStore.install(app, item))
        assertEquals(1, installer.installed.size)
    }

    @Test
    fun syncInstalled_tracksVersionsAndPreservesThemForIdOnlyRefresh() {
        val zip = "PK\u0003\u0004demo".toByteArray()
        val item = PluginRepoItem(
            id = "demo",
            name = "示例插件",
            version = "1.0.0",
            download = "packages/demo.zip",
            size = zip.size.toLong(),
            sha256 = sha256(zip),
        )
        PluginRepoStore.seedForTest(app, catalog = listOf(item))
        PluginRepoStore.syncInstalled(mapOf("demo" to "v0.9.0", "blank" to " "))
        assertEquals(setOf("demo", "blank"), PluginRepoStore.state.installedIds)
        assertEquals(mapOf("demo" to "0.9.0"), PluginRepoStore.state.installedVersions)
        assertTrue(pluginUpdateAvailable(item, PluginRepoStore.state))
        // 只回填 id 时不清掉已知版本
        PluginRepoStore.syncInstalled(setOf("demo"))
        assertEquals(mapOf("demo" to "0.9.0"), PluginRepoStore.state.installedVersions)
        PluginRepoStore.syncInstalled(setOf("other"))
        assertTrue(PluginRepoStore.state.installedVersions.isEmpty())
    }

    @Test
    fun repoSetting_movesRepositoryPriorityAndRejectsOutOfRange() {
        val repoA = "https://github.com/owner/plugins-a"
        val repoB = "https://mirror.example.com/plugins-b"
        assertTrue(PluginRepoStore.savePluginRepo(app, repoA))
        assertTrue(PluginRepoStore.addPluginRepo(app, repoB))
        assertTrue(PluginRepoStore.movePluginRepo(app, repoB, -1))
        assertEquals(listOf(repoB, repoA), PluginRepoStore.pluginRepos(app))
        assertFalse(PluginRepoStore.movePluginRepo(app, repoB, -1))
        assertTrue(PluginRepoStore.movePluginRepo(app, repoB, 1))
        assertEquals(listOf(repoA, repoB), PluginRepoStore.pluginRepos(app))
        assertFalse(PluginRepoStore.movePluginRepo(app, repoB, 1))
        assertFalse(PluginRepoStore.movePluginRepo(app, "https://unknown.example.com/repo", 1))
        assertFalse(PluginRepoStore.movePluginRepo(app, repoA, 0))
    }

    @Test
    fun repoSetting_normalizesValidatesPersistsAndResetsCatalog() = runBlocking {
        assertEquals("https://github.com/lzoreal/MyTranscript-Plugins", PluginRepoStore.pluginRepo(app))
        assertFalse(PluginRepoStore.savePluginRepo(app, "http://example.com/repo"))
        assertEquals("https://github.com/lzoreal/MyTranscript-Plugins", PluginRepoStore.pluginRepo(app))

        val custom = "https://github.com/owner/custom-plugins"
        assertTrue(PluginRepoStore.savePluginRepo(app, "$custom/"))
        assertEquals(custom, PluginRepoStore.pluginRepo(app))

        val zip = "PK\u0003\u0004demo".toByteArray()
        PluginRepoStore.fetcher = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(itemJson("demo", "示例插件", "packages/demo.zip", zip.size, sha256(zip))).toByteArray(),
            )
        )
        PluginRepoStore.refresh(app, force = true)
        assertEquals(1, PluginRepoStore.state.catalog.size)
        // 切换仓库清空旧目录，避免展示另一个仓库的内容
        assertTrue(PluginRepoStore.savePluginRepo(app, "https://mirror.example.com/plugins"))
        assertTrue(PluginRepoStore.state.catalog.isEmpty())
        assertEquals("https://mirror.example.com/plugins", PluginRepoStore.pluginRepo(app))
        // 空输入恢复默认 GitHub 仓库
        assertTrue(PluginRepoStore.savePluginRepo(app, "  "))
        assertEquals("https://github.com/lzoreal/MyTranscript-Plugins", PluginRepoStore.pluginRepo(app))
    }

    @Test
    fun multiRepo_mergesCatalogsDedupesByPriorityAndInstallsFromOwningRepo() = runBlocking {
        val repoA = "https://github.com/owner/plugins-a"
        val repoB = "https://mirror.example.com/plugins-b"
        val zipA = "PK\u0003\u0004demo-a".toByteArray()
        val zipB = "PK\u0003\u0004extra-b".toByteArray()
        val zipSharedB = "PK\u0003\u0004shared-b".toByteArray()
        val fetcherA = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    itemJson("demo", "A 示例", "packages/demo.zip", zipA.size, sha256(zipA)),
                    itemJson("shared", "A 优先", "packages/shared-a.zip", zipA.size, sha256(zipA)),
                ).toByteArray(),
                "packages/demo.zip" to zipA,
            )
        )
        val fetcherB = FakeFetcher(
            mutableMapOf(
                "catalog.json" to catalogJson(
                    itemJson("shared", "B 被覆盖", "packages/shared.zip", zipSharedB.size, sha256(zipSharedB)),
                    itemJson("extra", "B 独有", "packages/extra.zip", zipB.size, sha256(zipB)),
                ).toByteArray(),
                "packages/extra.zip" to zipB,
            )
        )
        assertTrue(PluginRepoStore.savePluginRepo(app, repoA))
        assertTrue(PluginRepoStore.addPluginRepo(app, repoB))
        assertEquals(listOf(repoA, repoB), PluginRepoStore.pluginRepos(app))
        // 非法 / 重复添加不改配置
        assertFalse(PluginRepoStore.addPluginRepo(app, "http://example.com/plugins"))
        assertFalse(PluginRepoStore.addPluginRepo(app, "   "))
        assertTrue(PluginRepoStore.addPluginRepo(app, repoB))
        assertEquals(listOf(repoA, repoB), PluginRepoStore.pluginRepos(app))

        PluginRepoStore.fetcherForRepo = { repo -> if (repo == repoA) fetcherA else fetcherB }
        PluginRepoStore.installer = FakeInstaller()
        PluginRepoStore.refresh(app, force = true)
        assertNull(PluginRepoStore.state.catalogError)
        assertEquals(listOf("demo", "shared", "extra"), PluginRepoStore.state.catalog.map { it.id })
        val shared = PluginRepoStore.state.catalog.first { it.id == "shared" }
        assertEquals("A 优先", shared.name)
        assertEquals(repoA, shared.repoUrl)
        val extra = PluginRepoStore.state.catalog.first { it.id == "extra" }
        assertEquals(repoB, extra.repoUrl)
        assertEquals(2, File(app.filesDir, "plugin-repo/repos").listFiles()?.size)

        // 安装第二个仓库的插件：必须从它所属的仓库取包
        assertTrue(PluginRepoStore.install(app, extra))
        assertTrue(fetcherB.requests.contains("packages/extra.zip"))
        assertFalse(fetcherA.requests.contains("packages/extra.zip"))

        // 第二个仓库断网：保留它自己的目录缓存，只标记失败仓库，不拖累第一个仓库
        PluginRepoStore.fetcherForRepo = { repo ->
            if (repo == repoA) fetcherA else object : PluginRepoFetcher {
                override suspend fun fetch(path: String, maxBytes: Long): ByteArray = throw IOException("offline")
            }
        }
        PluginRepoStore.refresh(app, force = true)
        assertEquals(listOf("demo", "shared", "extra"), PluginRepoStore.state.catalog.map { it.id })
        assertEquals(listOf(repoB), PluginRepoStore.state.failedRepos)
        assertNull(PluginRepoStore.state.catalogError)

        // 移除仓库：目录清空，配置只剩另一个；全部移除后回落默认仓库
        assertTrue(PluginRepoStore.removePluginRepo(app, repoB))
        assertEquals(listOf(repoA), PluginRepoStore.pluginRepos(app))
        assertTrue(PluginRepoStore.state.catalog.isEmpty())
        PluginRepoStore.fetcherForRepo = { repo -> if (repo == repoA) fetcherA else fetcherB }
        PluginRepoStore.refresh(app, force = true)
        assertEquals(listOf("demo", "shared"), PluginRepoStore.state.catalog.map { it.id })
        assertTrue(PluginRepoStore.removePluginRepo(app, repoA))
        assertEquals(listOf("https://github.com/lzoreal/MyTranscript-Plugins"), PluginRepoStore.pluginRepos(app))
    }
}
