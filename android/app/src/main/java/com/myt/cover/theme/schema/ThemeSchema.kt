package com.myt.cover.theme.schema

import com.myt.cover.rust.RustCore
import org.json.JSONObject

/**
 * Android 主题 schema 入口：与桌面共用 `mt-core` 的 schema / 校验 / 解析规则。
 *
 * 真机上优先走共享 Rust 内核（`RustCore.themeSchema / themeCheck / themeResolve`）；
 * 内核不可用（JVM 单测、ABI 不符、JNI 调用失败）时自动回退 [ThemeSchemaKotlin]，
 * 两边字段、默认值、派生与校验问题一致。
 */
object ThemeSchema {
    const val SCHEMA_VERSION: Int = 2

    /** 当前版本（兼容 v1 的 v2）JSON Schema 文档（用于编辑器补全 / agent 校验）。 */
    fun schemaJson(): String = RustCore.themeSchema() ?: ThemeSchemaKotlin.schemaJson()

    /** 解析并校验一份 `theme.json`；返回 id/name、错误与警告。 */
    fun check(themeJson: String): ThemeCheck =
        RustCore.themeCheck(themeJson) ?: ThemeSchemaKotlin.check(themeJson)

    /** 全部问题（错误 + 警告）。 */
    fun validate(themeJson: String): List<ThemeIssue> = check(themeJson).issues

    /** 没有任何 `error` 级问题即可导入 / 解析（警告不阻断）。 */
    fun isValid(themeJson: String): Boolean = check(themeJson).ok

    /** 按指定模式解析成与桌面一致的完整 `ResolvedTheme` JSON；校验有 error 或解析失败返回 null。 */
    fun resolveRaw(themeJson: String, mode: ThemeMode): JSONObject? {
        val check = check(themeJson)
        if (!check.ok) return null
        RustCore.themeResolve(themeJson, mode.key)?.let { raw ->
            runCatching { JSONObject(raw) }.getOrNull()?.let { return it }
        }
        return ThemeSchemaKotlin.resolve(themeJson, mode)
    }

    /** 类型化解析结果：校验失败时带上全部错误，供设置页直接展示。 */
    fun resolve(themeJson: String, mode: ThemeMode): ThemeResolveResult {
        val check = check(themeJson)
        if (!check.ok) return ThemeResolveResult.Failed(check.errors)
        val raw = resolveRaw(themeJson, mode)
            ?: return ThemeResolveResult.Failed(listOf(ThemeIssue.error("", "主题解析失败")))
        val theme = ResolvedTheme.fromJson(raw)
            ?: return ThemeResolveResult.Failed(listOf(ThemeIssue.error("", "主题解析结果格式不匹配")))
        return ThemeResolveResult.Ok(theme)
    }
}
