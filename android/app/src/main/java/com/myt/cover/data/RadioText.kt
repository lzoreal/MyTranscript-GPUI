package com.myt.cover.data

private val StationWordSplit = Regex("\\s+")

/**
 * 电台封面上的 1-2 个字母缩写。
 *
 * 必须按 Unicode 码点处理：电台目录里存在以 emoji 开头的台名（如「📻Radio ...」），
 * 直接对 String 做 `take(1)` 会截断代理对，留下孤立高代理项，既显示成 ，
 * 也会让 Accessibility 序列化界面 XML 时抛 `Bad surrogate pair`。
 */
internal fun stationMono(name: String): String {
    val words = name.trim().split(StationWordSplit).filter { it.isNotBlank() }
    val initials = mutableListOf<String>()
    for (word in words) {
        var found: Int? = null
        var i = 0
        while (i < word.length) {
            val cp = word.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) { found = cp; break }
            i += Character.charCount(cp)
        }
        if (found != null) {
            initials += String(Character.toChars(found))
            if (initials.size == 2) return initials.joinToString("").uppercase()
        }
    }
    if (initials.size == 1) {
        // 只有一个有意义的词：跟旧行为一致，取该台名前两个字母/数字（按码点）。
        val letters = ArrayList<Int>(2)
        var i = 0
        while (i < name.length && letters.size < 2) {
            val cp = name.codePointAt(i)
            if (Character.isLetterOrDigit(cp)) letters += cp
            i += Character.charCount(cp)
        }
        return letters.joinToString("") { String(Character.toChars(it)) }.uppercase()
    }
    // 完全没有字母/数字（纯符号或纯 emoji）：按码点取前两个，绝不拆代理对。
    val cps = ArrayList<Int>(2)
    var i = 0
    val trimmed = name.trim()
    while (i < trimmed.length && cps.size < 2) {
        val cp = trimmed.codePointAt(i)
        cps += cp
        i += Character.charCount(cp)
    }
    return cps.joinToString("") { String(Character.toChars(it)) }.uppercase()
}