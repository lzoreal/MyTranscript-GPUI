package com.myt.cover.plugin

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 主进程与 :plugin_host 之间的业务能力快照 / 写命令桥。 */
object PluginPlatformCapabilities {
    fun update(context: Context, snapshot: JSONObject): JSONObject =
        PluginHostClient.shared(context).call(
            "updateCapabilities",
            JSONObject().put("snapshot", snapshot),
            timeoutMs = 5_000,
        )

    fun drainCommands(context: Context): JSONArray {
        val result = PluginHostClient.shared(context).call("drainCommands", timeoutMs = 5_000)
        if (!result.optBoolean("ok")) return JSONArray()
        return result.optJSONArray("value") ?: JSONArray()
    }

    fun emitEvent(context: Context, topic: String, payload: JSONObject = JSONObject()): JSONObject =
        PluginHostClient.shared(context).call(
            "emitEvent",
            JSONObject().put("topic", topic).put("payload", payload),
            timeoutMs = 10_000,
        )
}