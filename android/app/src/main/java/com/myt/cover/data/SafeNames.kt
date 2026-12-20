package com.myt.cover.data

/** 把单集 id 映射成稳定、单射且有长度上限的文件名 stem。 */
internal object SafeNames {
    private fun hash64(text: String): Long {
        var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis (0xcbf29ce484222325)
        for (b in text.toByteArray(Charsets.UTF_8)) {
            h = h xor (b.toLong() and 0xffL)
            h *= 0x100000001b3L
        }
        return h
    }

    fun stem(id: String): String {
        val simple = id.isNotEmpty() && id.length <= 80 && id.all {
            (it.code < 128 && (it.isLetterOrDigit() || it == '-' || it == '_'))
        }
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
}