package com.myt.cover.feature.settings

import com.myt.cover.data.PluginRules
import com.myt.cover.data.InstalledPlugin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 学习卡片开关与外部插件清单。 */
data class PluginState(
    val cardsEnabled: Boolean = false,
    val installed: List<InstalledPlugin> = emptyList(),
)

interface PluginPrefs {
    var pluginCardsEnabled: Boolean
    var pluginsJson: String
}

interface PluginGateway {
    /** 插件目录内 ≤2 MB 的清单文件字节（按文件名排序）。 */
    fun scanPluginFiles(): List<ByteArray>
    /** 读取 SAF 选择文件，超过 2 MB 抛错。 */
    fun readUri(uri: String): ByteArray
    fun writeManifest(id: String, content: String): Boolean
    fun deletePluginFiles(id: String)
}

class PluginController(
    private val scope: CoroutineScope,
    private val gateway: PluginGateway,
    private val prefs: PluginPrefs,
    private val io: CoroutineDispatcher,
    private val toast: (String) -> Unit,
    private val onChange: (PluginState) -> Unit,
    initial: PluginState = PluginState(cardsEnabled = prefs.pluginCardsEnabled),
    private val now: () -> Long = System::currentTimeMillis,
) {
    var state: PluginState = initial
        private set

    private fun emit(next: PluginState) {
        state = next
        onChange(next)
    }

    /** 从偏好与插件目录恢复清单（纯 IO，供启动后台线程调用）；写回已归一化清单。 */
    fun scanInstalled(): List<InstalledPlugin> {
        val restored = PluginRules.decodeInstalled(prefs.pluginsJson).toMutableList()
        val known = restored.map { it.id }.toMutableSet()
        val wall = now()
        runCatching {
            gateway.scanPluginFiles().forEach { bytes ->
                if (restored.size >= PluginRules.MAX_PLUGINS) return@forEach
                val res = PluginRules.parseBytes(bytes, wall)
                if (res is PluginRules.Result.Ok && res.plugin.id !in known) {
                    restored.add(res.plugin)
                    known.add(res.plugin.id)
                }
            }
        }
        val result = restored.take(PluginRules.MAX_PLUGINS)
        prefs.pluginsJson = PluginRules.encodeInstalled(result)
        return result
    }

    fun restore(installed: List<InstalledPlugin>) {
        emit(state.copy(installed = installed))
    }

    fun applyCards(value: Boolean) {
        prefs.pluginCardsEnabled = value
        emit(state.copy(cardsEnabled = value))
        toast(if (value) "已启用学习卡片插件" else "已停用学习卡片插件")
    }

    fun summary(): String =
        if (state.installed.isEmpty()) "内置插件" else "内置插件 + ${state.installed.size} 个外部"

    /** 从文件选择插件清单（.json 或含 plugin.json 的 .zip）；只登记清单与宿主能力授权，不执行任何脚本。 */
    fun installFromUri(uri: String) {
        scope.launch {
            val parsed = withContext(io) {
                runCatching { PluginRules.parseBytes(gateway.readUri(uri), now()) }
                    .getOrElse { PluginRules.Result.Invalid(it.message ?: "无法读取插件清单") }
            }
            when (parsed) {
                is PluginRules.Result.Invalid -> toast("安装插件失败：${parsed.message}")
                is PluginRules.Result.Ok -> {
                    val plugin = parsed.plugin
                    if (state.installed.any { it.id == plugin.id }) {
                        toast("已安装同 id 插件：${plugin.id}（先移除旧版再安装）")
                        return@launch
                    }
                    if (state.installed.size >= PluginRules.MAX_PLUGINS) {
                        toast("最多安装 ${PluginRules.MAX_PLUGINS} 个外部插件")
                        return@launch
                    }
                    val stored = withContext(io) {
                        runCatching { gateway.writeManifest(plugin.id, PluginRules.encodeManifest(plugin)) }.getOrDefault(false)
                    }
                    if (!stored) {
                        toast("安装插件失败：无法写入本机插件目录")
                        return@launch
                    }
                    val next = state.installed + plugin
                    prefs.pluginsJson = PluginRules.encodeInstalled(next)
                    emit(state.copy(installed = next))
                    toast("已安装插件：${plugin.name} v${plugin.version}")
                }
            }
        }
    }

    fun toggle(id: String) {
        val next = state.installed.map { if (it.id == id) it.copy(enabled = !it.enabled) else it }
        val changed = next.firstOrNull { it.id == id } ?: return
        prefs.pluginsJson = PluginRules.encodeInstalled(next)
        emit(state.copy(installed = next))
        toast(if (changed.enabled) "已启用插件：${changed.name}" else "已停用插件：${changed.name}")
    }

    fun remove(id: String) {
        val target = state.installed.firstOrNull { it.id == id } ?: return
        val next = state.installed.filterNot { it.id == id }
        prefs.pluginsJson = PluginRules.encodeInstalled(next)
        emit(state.copy(installed = next))
        scope.launch {
            withContext(io) { runCatching { gateway.deletePluginFiles(id) } }
        }
        toast("已移除插件：${target.name}")
    }
}