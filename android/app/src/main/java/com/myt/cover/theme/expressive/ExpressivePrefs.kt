package com.myt.cover.theme.expressive

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 主题自有外观偏好（明暗 / 播放页样式 / 文字稿语言 / 动效 / 动态取色）。 */
data class ExpressiveLook(
    val appearance: ExAppearance = ExAppearance.Dark,
    /** 播放器样式（旧五套内置骨架）。 */
    val playerStyle: ExPlayerStyle = ExPlayerStyle.AppleMusic,
    /** 声明式播放器皮肤：auto 跟随主题包 `skin/scene.json`、none 关闭、builtin:<id> 或 theme:<id>。 */
    val playerSkin: String = PlayerSkinCatalog.PREF_AUTO,
    /** 歌词样式（Auto = 跟随播放页样式；默认对齐播放页）。 */
    val lyricStyle: ExLyricStyle = ExLyricStyle.Auto,
    val trLang: ExTrLang = ExTrLang.En,
    /** 文字稿逐词高亮（对齐 Windows prefs.word_mode；默认逐词）。 */
    val wordMode: Boolean = true,
    val motion: Boolean = true,
    /** 拟物（实体）动效：封面共享形变、浮层自 Dock 长出、电台转盘、波浪进度、唱片旋转、跳动条、低音呼吸。默认关，不强制启用。 */
    val matter: Boolean = false,
    val dynamicColor: Boolean = true,
    /** 液态玻璃外观滑杆位置（0 清透 / 50 标准 / 100 着色，5% 步进）；开关关闭后仍保留，重开时恢复。 */
    val glassStrength: Int = EX_GLASS_TINT_DEFAULT,
    /** 无障碍：提高文字/强调色/边框对比度。 */
    val highContrast: Boolean = false,
    /** 无障碍：E-Ink 模式（灰度化、高对比、关闭背景图/材质/特效）。 */
    val eink: Boolean = false,
    /** 无障碍：全局字体缩放（0.8–1.6，默认 1.0）。 */
    val fontScale: Float = 1.0f,
    /** 歌词排版微调（可选覆盖层）；默认空 = 完全跟随当前歌词样式包。 */
    val lyricTuning: ExLyricTuning = ExLyricTuning.NONE,
)

/**
 * 外观偏好与主题迁移的唯一持有者，落在独立 SharedPreferences 文件（`myt_expressive`）。
 *
 * 封面染主题已删除：App 只保留表现力主题，冷启动时把旧版本残留的 `theme=classic` 一次性改写成 `expressive`。
 * 液态玻璃开关不另存一份，直接复用主设置里的 `glassQuality`（关 = OFF，开 = 恢复上次档位，未记录则 AUTO）；
 * 这里额外记 `glass_last` 作「关 → 开」的档位恢复提示，以及本机外观偏好 `glass_tint`（0–100，关时保留当前值）。
 * 旧版本残留的 `glass_strength`（0–100 强度）在首次读取时按 ×0.5 迁移到 `glass_tint` 的清透半区
 * （旧默认 100 正好落到新默认 50），随后删除旧键。
 */
object ExpressivePrefs {
    /** 同步载荷兼容旧版本仍会出现 `classic`，本地不再存在该主题。 */
    const val THEME_EXPRESSIVE = "expressive"

    private const val FILE = "myt_expressive"
    private const val K_THEME = "theme"
    private const val K_APPEARANCE = "appearance"
    private const val K_STYLE = "player_style"
    private const val K_PLAYER_SKIN = "player_skin"
    private const val K_LYRIC_STYLE = "lyric_style"
    private const val K_TR_LANG = "tr_lang"
    private const val K_WORD_MODE = "word_mode"
    private const val K_MOTION = "motion"
    private const val K_MATTER = "matter"
    private const val K_DYNAMIC = "dynamic_color"
    /** 液态玻璃外观滑杆位置（0–100：清透 / 标准 / 着色）；关闭开关后仍保留，重开时恢复。 */
    private const val K_GLASS_TINT = "glass_tint"
    /** 旧版 0–100 玻璃强度键：只用于一次性迁移到 [K_GLASS_TINT]。 */
    private const val K_GLASS_STRENGTH_LEGACY = "glass_strength"
    /** 液态玻璃被主题关掉之前用户选的非 OFF 档位（只在主题里「关 → 开」时用于恢复原档）。 */
    private const val K_LAST_GLASS = "glass_last"
    private const val K_HIGH_CONTRAST = "high_contrast"
    private const val K_EINK = "eink"
    private const val K_FONT_SCALE = "font_scale"
    /** 歌词排版微调（key=value 用 `;` 连接，只存用户改过的字段；空 = 跟随样式）。 */
    private const val K_LYRIC_TUNING = "lyric_tuning"

    const val FONT_SCALE_MIN = 0.8f
    const val FONT_SCALE_MAX = 1.6f

    fun clampFontScale(value: Float): Float =
        if (!value.isFinite()) 1.0f else value.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)

    private var sp: SharedPreferences? = null

    /** 主题恒为启用（封面染主题已删除）；保留只读状态供既有调用点判断。 */
    var enabled: Boolean = true
        private set

    /** 外观偏好；Compose 状态，改动即落盘。 */
    var look by mutableStateOf(ExpressiveLook())
        private set

    /** 进程内首次读取磁盘偏好；重复调用无副作用。IO 预载与首帧组合可能并发进入，加锁保证只读盘一次。 */
    @Synchronized
    fun ensure(context: Context) {
        if (sp != null) return
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        sp = prefs
        // 封面染主题已删除：旧版选中过 classic 的用户直接迁移到表现力，并改写落盘值。
        enabled = true
        ExpressiveUiHolder.reset()
        if (prefs.getString(K_THEME, null) != THEME_EXPRESSIVE) {
            prefs.edit().putString(K_THEME, THEME_EXPRESSIVE).apply()
        }
        // Apple Music 成为默认播放样式：旧版未显式改过样式时磁盘里存的是旧默认 Expressive，一并迁移。
        val savedStyle = prefs.getString(K_STYLE, null)
        val migratedStyle = if (savedStyle == null || savedStyle == ExPlayerStyle.Expressive.name) {
            if (savedStyle != null) prefs.edit().putString(K_STYLE, ExPlayerStyle.AppleMusic.name).apply()
            ExPlayerStyle.AppleMusic
        } else {
            enumOr(savedStyle, ExPlayerStyle.AppleMusic)
        }
        look = ExpressiveLook(
            appearance = enumOr(prefs.getString(K_APPEARANCE, null), ExAppearance.Dark),
            playerStyle = migratedStyle,
            playerSkin = prefs.getString(K_PLAYER_SKIN, null)?.takeIf { it.isNotBlank() }
                ?: PlayerSkinCatalog.PREF_AUTO,
            lyricStyle = enumOr(prefs.getString(K_LYRIC_STYLE, null), ExLyricStyle.Auto),
            trLang = enumOr(prefs.getString(K_TR_LANG, null), ExTrLang.En),
            wordMode = prefs.getBoolean(K_WORD_MODE, true),
            motion = prefs.getBoolean(K_MOTION, true),
            matter = prefs.getBoolean(K_MATTER, false),
            dynamicColor = prefs.getBoolean(K_DYNAMIC, true),
            glassStrength = readGlassTint(prefs),
            highContrast = prefs.getBoolean(K_HIGH_CONTRAST, false),
            eink = prefs.getBoolean(K_EINK, false),
            fontScale = clampFontScale(prefs.getFloat(K_FONT_SCALE, 1.0f)),
            lyricTuning = decodeLyricTuning(prefs.getString(K_LYRIC_TUNING, null)),
        )
    }

    
    /** 上次被主题关掉的玻璃档位（"auto" / "high" / "standard"）；没有记录或为 off 时返回 null（恢复时回落自动档）。 */
    fun lastGlassQuality(context: Context): String? {
        ensure(context)
        val raw = sp?.getString(K_LAST_GLASS, null) ?: return null
        return raw.takeIf { it.isNotEmpty() && it != "off" }
    }

    fun setLastGlassQuality(context: Context, key: String) {
        ensure(context)
        if (key.isEmpty() || key == "off") return
        sp?.edit()?.putString(K_LAST_GLASS, key)?.apply()
    }

    fun setAppearance(context: Context, mode: ExAppearance) {
        ensure(context)
        if (look.appearance == mode) return
        look = look.copy(appearance = mode)
        sp?.edit()?.putString(K_APPEARANCE, mode.name)?.apply()
    }

    fun setPlayerStyle(context: Context, style: ExPlayerStyle) {
        ensure(context)
        if (look.playerStyle == style) return
        look = look.copy(playerStyle = style)
        sp?.edit()?.putString(K_STYLE, style.name)?.apply()
    }

    fun setPlayerSkin(context: Context, selection: String) {
        ensure(context)
        val next = selection.trim().ifBlank { PlayerSkinCatalog.PREF_AUTO }
        if (look.playerSkin == next) return
        look = look.copy(playerSkin = next)
        sp?.edit()?.putString(K_PLAYER_SKIN, next)?.apply()
    }

    fun setLyricStyle(context: Context, style: ExLyricStyle) {
        ensure(context)
        if (look.lyricStyle == style) return
        look = look.copy(lyricStyle = style)
        sp?.edit()?.putString(K_LYRIC_STYLE, style.name)?.apply()
    }

    fun setTrLang(context: Context, lang: ExTrLang) {
        ensure(context)
        if (look.trLang == lang) return
        look = look.copy(trLang = lang)
        sp?.edit()?.putString(K_TR_LANG, lang.name)?.apply()
    }

    fun setWordMode(context: Context, on: Boolean) {
        ensure(context)
        if (look.wordMode == on) return
        look = look.copy(wordMode = on)
        sp?.edit()?.putBoolean(K_WORD_MODE, on)?.apply()
    }

    fun setMotion(context: Context, on: Boolean) {
        ensure(context)
        if (look.motion == on) return
        look = look.copy(motion = on)
        sp?.edit()?.putBoolean(K_MOTION, on)?.apply()
    }

    fun setMatter(context: Context, on: Boolean) {
        ensure(context)
        if (look.matter == on) return
        look = look.copy(matter = on)
        sp?.edit()?.putBoolean(K_MATTER, on)?.apply()
    }

    fun setDynamicColor(context: Context, on: Boolean) {
        ensure(context)
        if (look.dynamicColor == on) return
        look = look.copy(dynamicColor = on)
        sp?.edit()?.putBoolean(K_DYNAMIC, on)?.apply()
    }

    fun setGlassStrength(context: Context, value: Int) {
        ensure(context)
        val next = ExpressiveMapping.snapGlassStrength(value)
        if (look.glassStrength == next) return
        look = look.copy(glassStrength = next)
        sp?.edit()?.putInt(K_GLASS_TINT, next)?.apply()
    }

    /**
     * 读取液态玻璃外观位置；首次遇到旧版 `glass_strength` 时按 ×0.5 迁移到新键并删除旧键。
     * 旧默认 100 → 新默认 50（标准），旧 0 → 0（清透），不会让老用户升级后直接落到着色端。
     */
    private fun readGlassTint(prefs: SharedPreferences): Int {
        if (prefs.contains(K_GLASS_TINT)) {
            return ExpressiveMapping.snapGlassStrength(prefs.getInt(K_GLASS_TINT, EX_GLASS_TINT_DEFAULT))
        }
        if (prefs.contains(K_GLASS_STRENGTH_LEGACY)) {
            val legacy = prefs.getInt(K_GLASS_STRENGTH_LEGACY, 100).coerceIn(0, 100)
            val migrated = ExpressiveMapping.snapGlassStrength(legacy * 0.5f)
            prefs.edit().putInt(K_GLASS_TINT, migrated).remove(K_GLASS_STRENGTH_LEGACY).apply()
            return migrated
        }
        return EX_GLASS_TINT_DEFAULT
    }

    fun setHighContrast(context: Context, on: Boolean) {
        ensure(context)
        if (look.highContrast == on) return
        look = look.copy(highContrast = on)
        sp?.edit()?.putBoolean(K_HIGH_CONTRAST, on)?.apply()
    }

    fun setEink(context: Context, on: Boolean) {
        ensure(context)
        if (look.eink == on) return
        look = look.copy(eink = on)
        sp?.edit()?.putBoolean(K_EINK, on)?.apply()
    }

    fun setFontScale(context: Context, value: Float) {
        ensure(context)
        val next = clampFontScale(value)
        if (look.fontScale == next) return
        look = look.copy(fontScale = next)
        sp?.edit()?.putFloat(K_FONT_SCALE, next)?.apply()
    }

    /** 更新歌词排版微调：在已解析样式上实时生效并落盘；字段为空表示继续跟随当前样式包。 */
    fun setLyricTuning(context: Context, tuning: ExLyricTuning) {
        ensure(context)
        if (look.lyricTuning == tuning) return
        look = look.copy(lyricTuning = tuning)
        val editor = sp?.edit() ?: return
        if (tuning.isDefault) {
            editor.remove(K_LYRIC_TUNING).apply()
        } else {
            editor.putString(K_LYRIC_TUNING, encodeLyricTuning(tuning)).apply()
        }
    }

    /** 恢复歌词排版完全跟随当前样式包的默认值。 */
    fun clearLyricTuning(context: Context) = setLyricTuning(context, ExLyricTuning.NONE)

    private fun encodeLyricTuning(t: ExLyricTuning): String = buildList {
        t.layout?.let { add("layout=${it.name}") }
        t.align?.let { add("align=${it.name}") }
        t.highlight?.let { add("highlight=${it.name}") }
        t.effect?.let { add("effect=${it.name}") }
        t.effectIntensity?.let { add("intensity=$it") }
        t.currentScale?.let { add("current=$it") }
        t.otherScale?.let { add("other=$it") }
        t.lineGapScale?.let { add("gap=$it") }
    }.joinToString(";")

    private fun decodeLyricTuning(raw: String?): ExLyricTuning {
        if (raw.isNullOrBlank()) return ExLyricTuning.NONE
        val map = raw.split(';').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
        }.toMap()
        fun float(key: String): Float? = map[key]?.toFloatOrNull()?.takeIf { it.isFinite() }
        return ExLyricTuning(
            layout = enumOrNull<ExLyricLayout>(map["layout"]),
            align = enumOrNull<ExLyricAlign>(map["align"]),
            highlight = enumOrNull<ExLyricHighlight>(map["highlight"]),
            effect = enumOrNull<ExLyricEffect>(map["effect"]),
            effectIntensity = float("intensity")?.coerceIn(0f, 1f),
            currentScale = float("current")?.coerceIn(ExLyricTuning.CURRENT_MIN, ExLyricTuning.CURRENT_MAX),
            otherScale = float("other")?.coerceIn(ExLyricTuning.OTHER_MIN, ExLyricTuning.OTHER_MAX),
            lineGapScale = float("gap")?.coerceIn(ExLyricTuning.GAP_MIN, ExLyricTuning.GAP_MAX),
        )
    }

    private inline fun <reified T : Enum<T>> enumOrNull(raw: String?): T? =
        enumValues<T>().firstOrNull { it.name == raw }

    /**
     * 导入同步快照 / 云端回填：主题开关与外观偏好一次性落盘并立即生效。
     * 只有开关真的变化时才重置界面状态（避免清掉当前页内状态）；未知档位回落默认值。
     */
    fun applyImportedSync(
        context: Context,
        theme: String,
        appearance: String,
        playerStyle: String,
        trLang: String,
        motion: Boolean,
        dynamicColor: Boolean,
    ) {
        ensure(context)
        val storedClassic = sp?.getString(K_THEME, null) != THEME_EXPRESSIVE
        if (storedClassic) ExpressiveUiHolder.reset()
        enabled = true
        val next = ExpressiveLook(
            appearance = enumOr(appearance, ExAppearance.Dark),
            playerStyle = enumOr(playerStyle, ExPlayerStyle.AppleMusic),
            playerSkin = look.playerSkin,
            lyricStyle = look.lyricStyle,
            trLang = enumOr(trLang, ExTrLang.En),
            wordMode = look.wordMode,
            motion = motion,
            // 拟物动效与玻璃强度是本机外观偏好，不随同步快照改写。
            matter = look.matter,
            dynamicColor = dynamicColor,
            glassStrength = look.glassStrength,
            highContrast = look.highContrast,
            eink = look.eink,
            fontScale = look.fontScale,
            lyricTuning = look.lyricTuning,
        )
        if (look == next && !storedClassic) return
        look = next
        sp?.edit()
            ?.putString(K_THEME, THEME_EXPRESSIVE)
            ?.putString(K_APPEARANCE, next.appearance.name)
            ?.putString(K_STYLE, next.playerStyle.name)
            ?.putString(K_TR_LANG, next.trLang.name)
            ?.putBoolean(K_MOTION, next.motion)
            ?.putBoolean(K_MATTER, next.matter)
            ?.putBoolean(K_DYNAMIC, next.dynamicColor)
            ?.putInt(K_GLASS_TINT, next.glassStrength)
            ?.putBoolean(K_HIGH_CONTRAST, next.highContrast)
            ?.putBoolean(K_EINK, next.eink)
            ?.putFloat(K_FONT_SCALE, next.fontScale)
            ?.apply()
    }

    /** 仅测试用：清掉进程内缓存，模拟「冷启动重新从磁盘读取」。 */
    internal fun resetForTests() {
        sp = null
        enabled = true
        look = ExpressiveLook()
    }

    private inline fun <reified T : Enum<T>> enumOr(raw: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == raw } ?: fallback
}