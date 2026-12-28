package com.myt.cover.data

/**
 * 表现力首页可开关、可排序的模块。枚举声明顺序即默认展示顺序。
 * 持久化只用 [name]（不存序号、不存文案），以后新增模块会自动补到默认顺序末尾，已有用户的自定义顺序与开关不丢。
 * 新增模块是否默认开启由 [defaultOn] 决定：默认关闭的新模块由 [HomeLayoutRules.DEFAULT_HIDDEN] 与版本迁移兜底。
 */
enum class HomeModule(val label: String, val defaultOn: Boolean = true) {
    Hero("顶部主卡"),
    Resume("继续收听"),
    Queue("接下来播放"),
    Inbox("待听摘要"),
    Shows("你的节目"),
    Latest("最近更新"),
    Replay("再听一遍"),
    Shortcuts("收藏与下载"),
    Discover("发现新节目"),
    Calendar("更新日历", defaultOn = false),
    Stats("收听小结", defaultOn = false),
    Vocab("复习生词", defaultOn = false),
    ;

    companion object {
        fun fromKey(key: String?): HomeModule? = entries.firstOrNull { it.name == key }
    }
}

/** 首页模块布局的纯规则：解析 / 归一化 / 保存编码 / 上下移 / 默认关闭迁移。UI 与偏好存储共用，不依赖 Android。 */
object HomeLayoutRules {
    val DEFAULT_ORDER: List<HomeModule> = HomeModule.entries.toList()

    /** 新安装默认关闭的模块（升级老用户时也会并入隐藏集合，除非用户已显式开启过）。 */
    val DEFAULT_HIDDEN: Set<HomeModule> = HomeModule.entries.filterNot { it.defaultOn }.toSet()

    /** 默认关闭集合的迁移版本：升级到含新模块的版本时，把新增的默认关闭模块补进老用户的隐藏集合。 */
    const val HIDDEN_DEFAULTS_VERSION: Int = 1

    /** 解析逗号分隔的模块键；未知键与重复键丢弃。 */
    fun parseOrder(raw: String?): List<HomeModule> {
        if (raw.isNullOrBlank()) return DEFAULT_ORDER
        val parsed = raw.split(',').mapNotNull { HomeModule.fromKey(it.trim()) }.distinct()
        return normalizeOrder(parsed)
    }

    /**
     * 归一化为「包含全部模块、无重复」的完整顺序：
     * 保留用户已有相对顺序，缺失的（首次安装 / 以后新增的模块）按默认顺序补在末尾。
     */
    fun normalizeOrder(order: List<HomeModule>): List<HomeModule> {
        val known = order.distinct()
        return known + DEFAULT_ORDER.filter { it !in known }
    }

    fun encodeOrder(order: List<HomeModule>): String =
        normalizeOrder(order).joinToString(",") { it.name }

    fun parseHidden(raw: Set<String>?): Set<HomeModule> =
        raw.orEmpty().mapNotNull { HomeModule.fromKey(it) }.toSet()

    fun encodeHidden(hidden: Set<HomeModule>): Set<String> =
        hidden.filter { it in DEFAULT_ORDER }.map { it.name }.toSet()

    /**
     * 兼容老版本已保存的隐藏集合：低版本数据里不含新模块，是因为它们当时还不存在；
     * 因此低版本升级时把 [DEFAULT_HIDDEN] 并进隐藏集合，避免新模块升级后自动冒出来。
     */
    fun migrateHidden(stored: Set<HomeModule>, storedVersion: Int): Set<HomeModule> =
        if (storedVersion < HIDDEN_DEFAULTS_VERSION) stored + DEFAULT_HIDDEN else stored

    /** 上移（delta < 0）/ 下移（delta > 0）若干位；到边界时原样返回。 */
    fun move(order: List<HomeModule>, module: HomeModule, delta: Int): List<HomeModule> {
        val list = normalizeOrder(order).toMutableList()
        val index = list.indexOf(module)
        if (index < 0) return list
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return list
        list.removeAt(index)
        list.add(target, module)
        return list
    }

    /** 实际渲染顺序：按用户顺序过滤掉已关闭的模块（数据为空 / 父模块关闭由首页各自判定）。 */
    fun visibleLayout(order: List<HomeModule>, hidden: Set<HomeModule>): List<HomeModule> =
        normalizeOrder(order).filter { it !in hidden }
}