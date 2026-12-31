package com.myt.cover.data

import android.content.Context
import android.content.SharedPreferences

/** 内置声明式音源开关（由插件管理统一控制）。 */
object AudioSourcePrefs {
    private const val PREFS = "myt_audio_sources"
    private const val K_DISABLED = "disabled_builtin_ids"

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun disabled(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(K_DISABLED, emptySet()).orEmpty().toSet()

    fun isEnabled(ctx: Context, id: String): Boolean = id !in disabled(ctx)

    fun setEnabled(ctx: Context, id: String, enabled: Boolean) {
        val next = disabled(ctx).toMutableSet()
        if (enabled) next.remove(id) else next.add(id)
        prefs(ctx).edit().putStringSet(K_DISABLED, next).apply()
    }
}
