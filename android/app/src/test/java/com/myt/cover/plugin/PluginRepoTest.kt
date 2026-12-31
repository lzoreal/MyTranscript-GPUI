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
}
