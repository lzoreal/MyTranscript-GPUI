package com.myt.cover.feature.settings

import com.myt.cover.data.InstalledPlugin
import com.myt.cover.data.PluginRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class PluginControllerTest {
    private val validJson = """{"id":"demo.cards","name":"例句卡片","version":"1.2.0","capabilities":["ui.page"]}"""

    private class FakeGateway : PluginGateway {
        var files = mutableListOf<ByteArray>()
        var uriBytes: ByteArray = ByteArray(0)
        var writeOk = true
        var written = mutableListOf<Pair<String, String>>()
        var deleted = mutableListOf<String>()
        override fun scanPluginFiles(): List<ByteArray> = files.toList()
        override fun readUri(uri: String): ByteArray = uriBytes
        override fun writeManifest(id: String, content: String): Boolean {
            written += id to content
            return writeOk
        }
        override fun deletePluginFiles(id: String) { deleted += id }
    }

    private class FakePrefs : PluginPrefs {
        override var pluginCardsEnabled: Boolean = false
        override var pluginsJson: String = ""
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class Harness(
        prefs: FakePrefs = FakePrefs(),
        gateway: FakeGateway = FakeGateway(),
    ) {
        val prefs = prefs
        val gateway = gateway
        val toasts = mutableListOf<String>()
        val controller = PluginController(
            scope = CoroutineScope(SupervisorJob() + InlineDispatcher()),
            gateway = gateway,
            prefs = prefs,
            io = InlineDispatcher(),
            toast = { toasts += it },
            onChange = {},
            now = { 100L },
        )
    }

    private fun plugin(id: String, enabled: Boolean = true) = InstalledPlugin(
        id = id,
        name = "插件 $id",
        version = "1.0.0",
        author = "作者",
        description = "描述",
        capabilities = listOf("ui.page"),
        enabled = enabled,
        installedAt = 1L,
    )

    @Test fun applyCardsPersistsAndToasts() {
        val h = Harness()
        h.controller.applyCards(true)
        assertTrue(h.controller.state.cardsEnabled)
        assertTrue(h.prefs.pluginCardsEnabled)
        assertEquals("已启用学习卡片插件", h.toasts.last())
        h.controller.applyCards(false)
        assertFalse(h.controller.state.cardsEnabled)
        assertFalse(h.prefs.pluginCardsEnabled)
        assertTrue(h.toasts.last().contains("已停用"))
    }

    @Test fun scanInstalledMergesPrefsAndFilesDedup() {
        val h = Harness()
        h.prefs.pluginsJson = PluginRules.encodeInstalled(listOf(plugin("from.prefs")))
        h.gateway.files += validJson.toByteArray()
        h.gateway.files += validJson.toByteArray() // 同 id 不重复
        h.gateway.files += "{oops".toByteArray()
        val list = h.controller.scanInstalled()
        assertEquals(2, list.size)
        assertTrue(list.any { it.id == "from.prefs" })
        assertTrue(list.any { it.id == "demo.cards" })
        assertEquals(list, PluginRules.decodeInstalled(h.prefs.pluginsJson))
    }

    @Test fun restoreAndSummary() {
        val h = Harness()
        assertEquals("内置插件", h.controller.summary())
        h.controller.restore(listOf(plugin("demo.a"), plugin("demo.b")))
        assertEquals(2, h.controller.state.installed.size)
        assertEquals("内置插件 + 2 个外部", h.controller.summary())
    }

    @Test fun installFromUriStoresManifestAndUpdatesState() {
        val h = Harness()
        h.gateway.uriBytes = validJson.toByteArray()
        h.controller.installFromUri("content://plugins/demo")
        assertEquals(1, h.controller.state.installed.size)
        assertEquals("demo.cards", h.controller.state.installed.single().id)
        assertEquals("demo.cards", h.gateway.written.single().first)
        assertTrue(PluginRules.decodeInstalled(h.prefs.pluginsJson).any { it.id == "demo.cards" })
        assertTrue(h.toasts.last().contains("已安装插件：例句卡片"))
    }

    @Test fun installRejectsInvalidDuplicateAndOverflow() {
        val h = Harness()
        h.gateway.uriBytes = "{oops".toByteArray()
        h.controller.installFromUri("content://bad")
        assertTrue(h.toasts.last().contains("安装插件失败"))
        assertTrue(h.controller.state.installed.isEmpty())

        h.controller.restore(listOf(plugin("demo.cards")))
        h.gateway.uriBytes = validJson.toByteArray()
        h.controller.installFromUri("content://dup")
        assertTrue(h.toasts.last().contains("已安装同 id 插件"))

        val max = (1..PluginRules.MAX_PLUGINS).map { plugin("demo.p$it") }
        h.controller.restore(max)
        h.gateway.uriBytes = """{"id":"new.one","name":"新","version":"1"}""".toByteArray()
        h.controller.installFromUri("content://max")
        assertTrue(h.toasts.last().contains("最多安装"))
    }

    @Test fun installWriteFailureDoesNotMutateState() {
        val h = Harness()
        h.gateway.uriBytes = validJson.toByteArray()
        h.gateway.writeOk = false
        h.controller.installFromUri("content://demo")
        assertTrue(h.controller.state.installed.isEmpty())
        assertTrue(h.toasts.last().contains("无法写入本机插件目录"))
    }

    @Test fun togglePersistsEnabledState() {
        val h = Harness()
        h.controller.restore(listOf(plugin("demo.a", enabled = true)))
        h.controller.toggle("demo.a")
        assertFalse(h.controller.state.installed.single().enabled)
        assertFalse(PluginRules.decodeInstalled(h.prefs.pluginsJson).single().enabled)
        assertTrue(h.toasts.last().contains("已停用插件"))
        h.controller.toggle("demo.a")
        assertTrue(h.controller.state.installed.single().enabled)
        assertTrue(h.toasts.last().contains("已启用插件"))
        h.controller.toggle("missing")
        assertEquals(1, h.controller.state.installed.size)
    }

    @Test fun removeDeletesManifestAndFiles() {
        val h = Harness()
        h.controller.restore(listOf(plugin("demo.a"), plugin("demo.b")))
        h.controller.remove("demo.a")
        assertEquals(listOf("demo.b"), h.controller.state.installed.map { it.id })
        assertEquals(listOf("demo.a"), h.gateway.deleted)
        assertEquals(listOf("demo.b"), PluginRules.decodeInstalled(h.prefs.pluginsJson).map { it.id })
        assertTrue(h.toasts.last().contains("已移除插件"))
        h.controller.remove("missing")
        assertEquals(1, h.controller.state.installed.size)
    }
}