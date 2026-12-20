package com.myt.cover.data

import com.myt.cover.rust.RustCore

/** 把单集 id 映射成稳定、单射且有长度上限的文件名 stem。 */
internal object SafeNames {
    fun stem(id: String): String = RustCore.safeNameStem(id) ?: stemKotlin(id)

    /** 内核不可用（JVM 单测 / 异常）时的 Kotlin 回退，口径与 Rust 保持一致。 */
    internal fun stemKotlin(id: String): String {
        val simple = id.isNotEmpty() &&
            id.toByteArray(Charsets.UTF_8).size <= 80 &&
            id.all { it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_') }
        if (simple) return id
        val prefix = StringBuilder()
        for (ch in id) {
            if (prefix.length >= 24) break
            if (ch.code < 128 && (ch.isLetterOrDigit() || ch == '-' || ch == '_')) prefix.append(ch)
        }
        if (prefix.isEmpty()) prefix.append("ep")
        val hex = java.lang.Long.toHexString(hash64(id)).padStart(16, '0')
        return "$prefix~$hex"
    }

    private fun hash64(text: String): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis (0xcbf29ce484222325)
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xffL)
            h *= 0x100000001b3L
        }
        return h
    }
}