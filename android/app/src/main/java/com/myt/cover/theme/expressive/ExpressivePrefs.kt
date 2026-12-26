package com.myt.cover.theme.expressive

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 主题自有外观偏好（明暗 / 播放页样式 / 文字稿语言 / 动效 / 动态取色）。 */
data class ExpressiveLook(
    val appearance: ExAppearance = ExAppearance.Dark,
    val playerStyle: ExPlayerStyle = ExPlayerStyle.Expressive,
    val trLang: ExTrLang = ExTrLang.En,
    val motion: Boolean = true,
    val dynamicColor: Boolean = true,
)

/**
 * 表现力主题开关与外观偏好的唯一持有者，落在独立 SharedPreferences 文件（`myt_expressive`）。
 *
 * 只存主题自己的东西：是否启用、明暗模式、播放页样式、文字稿语言、界面动效、封面动态取色。
 * 液态玻璃不另存一份开关，直接复用主设置里的 `glassQuality`（关 = OFF，开 = 恢复上次档位，未记录则 AUTO），避免两处开关打架；
 * 这里只额外记一个 `glass_last` 作为「关 → 开」时的档位恢复提示。
 * 整包删除本主题时这个文件自然失效，不会残留脏数据到主偏好。
 */
object ExpressivePrefs {
    const val THEME_CLASSIC = "classic"
    const val THEME_EXPRESSIVE = "expressive"

    private const val FILE = "myt_expressive"
    private const val K_THEME = "theme"
    private const val K_APPEARANCE = "appearance"
    private const val K_STYLE = "player_style"
    private const val K_TR_LANG = "tr_lang"
    private const val K_MOTION = "motion"
    private const val K_DYNAMIC = "dynamic_color"
    /** 液态玻璃被主题关掉之前用户选的非 OFF 档位（只在主题里「关 → 开」时用于恢复原档）。 */
    private const val K_LAST_GLASS = "glass_last"

    private var sp: SharedPreferences? = null

    /** 主题是否启用（表现力接管整屏）；Compose 状态，设置页切换后 AppRoot 立即响应。 */
    var enabled by mutableStateOf(false)
        private set

    /** 外观偏好；Compose 状态，改动即落盘。 */
    var look by mutableStateOf(ExpressiveLook())
        private set

    /** 进程内首次读取磁盘偏好；重复调用无副作用。 */
    fun ensure(context: Context) {
        if (sp != null) return
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        sp = prefs
        // 新装默认直接进表现力主题；显式选过「封面染」才落回经典。
        enabled = prefs.getString(K_THEME, THEME_EXPRESSIVE) == THEME_EXPRESSIVE
        look = ExpressiveLook(
            appearance = enumOr(prefs.getString(K_APPEARANCE, null), ExAppearance.Dark),
            playerStyle = enumOr(prefs.getString(K_STYLE, null), ExPlayerStyle.Expressive),
            trLang = enumOr(prefs.getString(K_TR_LANG, null), ExTrLang.En),
            motion = prefs.getBoolean(K_MOTION, true),
            dynamicColor = prefs.getBoolean(K_DYNAMIC, true),
        )
    }

    fun enable(context: Context) {
        ensure(context)
        ExpressiveUiHolder.reset()
        enabled = true
        sp?.edit()?.putString(K_THEME, THEME_EXPRESSIVE)?.apply()
    }

    fun disable(context: Context) {
        ensure(context)
        ExpressiveUiHolder.reset()
        enabled = false
        sp?.edit()?.putString(K_THEME, THEME_CLASSIC)?.apply()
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

    fun setTrLang(context: Context, lang: ExTrLang) {
        ensure(context)
        if (look.trLang == lang) return
        look = look.copy(trLang = lang)
        sp?.edit()?.putString(K_TR_LANG, lang.name)?.apply()
    }

    fun setMotion(context: Context, on: Boolean) {
        ensure(context)
        if (look.motion == on) return
        look = look.copy(motion = on)
        sp?.edit()?.putBoolean(K_MOTION, on)?.apply()
    }

    fun setDynamicColor(context: Context, on: Boolean) {
        ensure(context)
        if (look.dynamicColor == on) return
        look = look.copy(dynamicColor = on)
        sp?.edit()?.putBoolean(K_DYNAMIC, on)?.apply()
    }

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
        val on = theme == THEME_EXPRESSIVE
        if (enabled != on) {
            ExpressiveUiHolder.reset()
            enabled = on
        }
        val next = ExpressiveLook(
            appearance = enumOr(appearance, ExAppearance.Dark),
            playerStyle = enumOr(playerStyle, ExPlayerStyle.Expressive),
            trLang = enumOr(trLang, ExTrLang.En),
            motion = motion,
            dynamicColor = dynamicColor,
        )
        if (look == next && sp?.getString(K_THEME, null) == (if (on) THEME_EXPRESSIVE else THEME_CLASSIC)) return
        look = next
        sp?.edit()
            ?.putString(K_THEME, if (on) THEME_EXPRESSIVE else THEME_CLASSIC)
            ?.putString(K_APPEARANCE, next.appearance.name)
            ?.putString(K_STYLE, next.playerStyle.name)
            ?.putString(K_TR_LANG, next.trLang.name)
            ?.putBoolean(K_MOTION, next.motion)
            ?.putBoolean(K_DYNAMIC, next.dynamicColor)
            ?.apply()
    }

    /** 仅测试用：清掉进程内缓存，模拟「冷启动重新从磁盘读取」。 */
    internal fun resetForTests() {
        sp = null
        enabled = false
        look = ExpressiveLook()
    }

    private inline fun <reified T : Enum<T>> enumOr(raw: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == raw } ?: fallback
}