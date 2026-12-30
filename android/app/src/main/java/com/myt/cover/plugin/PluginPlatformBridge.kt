package com.myt.cover.plugin

import android.content.Context

/** 共享 Rust 插件平台的 Android JNI 入口；只在 :plugin_host 进程中被调用。 */
object PluginPlatformBridge {
    init {
        System.loadLibrary("mt_plugin_android")
    }

    external fun nativeAbiVersion(): Int
    external fun nativeStart(
        context: Context,
        pluginsDir: String,
        dataDir: String,
        legacyDir: String,
    ): String
    external fun nativeShutdown(): String
    external fun nativeHostRunning(): Boolean
    external fun nativeList(): String
    external fun nativeInstallSample(): String
    external fun nativeInstallMusicHome(): String
    external fun nativeInstallDir(dir: String): String
    external fun nativeInstallZip(zip: String): String
    external fun nativeInstallLxScript(path: String): String
    external fun nativeInstallBuiltinLxScript(): String
    external fun nativeEnable(pluginId: String, permissionsJson: String): String
    external fun nativeDisable(pluginId: String): String
    external fun nativeUpdatePermissions(pluginId: String, permissionsJson: String): String
    external fun nativeUninstall(pluginId: String, deleteData: Boolean): String
    external fun nativeInvoke(pluginId: String, method: String, paramsJson: String): String
    external fun nativeRenderUi(pluginId: String, paramsJson: String): String
    external fun nativeRenderSlot(slot: String, paramsJson: String): String
    external fun nativeRenderOverlays(): String
    external fun nativeLogs(pluginId: String): String
    external fun nativeClearLogs(pluginId: String): String
    external fun nativeRestartHost(): String
    external fun nativeUpdateCapabilities(snapshotJson: String): String
    external fun nativeDrainCommands(): String
    external fun nativePumpTriggers(nowUnixMs: Long): String
    external fun nativeNextTriggerDueMs(): String
    external fun nativeTrustPolicy(): String
    external fun nativeSetRequireSignature(require: Boolean): String
    external fun nativeAddTrustedKey(key: String): String
    external fun nativeRemoveTrustedKey(key: String): String
    external fun nativeEmitEvent(topic: String, payloadJson: String): String
}