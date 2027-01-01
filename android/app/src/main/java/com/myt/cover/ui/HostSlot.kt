package com.myt.cover.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.myt.cover.plugin.PluginHostClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 宿主插槽通用渲染：拉取指定 slot 的已挂载插件 UI 树，并把组件事件回传给插件。 */
@Composable
internal fun HostSlot(slot: String, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    val client = remember { PluginHostClient.shared(appContext) }
    val scope = rememberCoroutineScope()
    var mounts by remember(slot) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var refresh by remember(slot) { mutableIntStateOf(0) }

    LaunchedEffect(slot, refresh) {
        val res = withContext(Dispatchers.IO) {
            runCatching { client.call("renderSlot", JSONObject().put("slot", slot)) }.getOrNull()
        }
        val arr = res?.takeIf { it.optBoolean("ok") }?.optJSONArray("value")
        mounts = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    runCatching { add(arr.getJSONObject(i)) }.getOrNull()
                }
            }
        }
    }

    if (mounts.isEmpty()) return
    Column(modifier) {
        mounts.forEach { mount ->
            val pid = mount.optString("pluginId")
            Text(
                text = "插件 · ${mount.optString("pluginName", pid)} · $slot",
                color = Tokens.T3,
                fontSize = TypeScale.Caption,
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
            mount.optJSONObject("tree")?.let { tree ->
                PluginUiTree(tree) { event ->
                    scope.launch {
                        val handled = withContext(Dispatchers.IO) {
                            client.call(
                                "invoke",
                                JSONObject()
                                    .put("id", pid)
                                    .put("method", "ui.event")
                                    .put("params", event.put("slot", slot)),
                            )
                        }
                        if (handled.optBoolean("ok")) refresh += 1
                    }
                }
            }
        }
    }
}
