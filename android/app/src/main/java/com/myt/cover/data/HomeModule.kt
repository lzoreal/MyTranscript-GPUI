package com.myt.cover.data

/**
 * 表现力首页可开关、可排序的模块。枚举声明顺序即默认展示顺序（与历史固定版式一致）。
 * 持久化只用 [name]（不存序号、不存文案），以后新增模块会自动补到默认顺序末尾，已有用户的自定义顺序与开关不丢。
 */
enum class HomeModule(val label: String) {
    Hero("顶部主卡"),
    Resume("继续收听"),
    Queue("接下来播放"),
    Inbox("待听摘要"),
    Shows("你的节目"),
    Latest("最近更新"),
    Replay("再听一遍"),
    Shortcuts("收藏与下载"),
    Discover("发现新节目"),
    ;

    companion object {
        fun fromKey(key: String?): HomeModule? = entries.firstOrNull { it.name == key }
    }
}

/** 首页模块布局的纯规则：解析 / 归一化 / 保存编码 / 上下移。UI 与偏好存储共用，不依赖 Android。 */
object HomeLayoutRules {
    val DEFAULT_ORDER: List<HomeModule> = HomeModule.entries.toList()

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

    /** 实际渲染顺序：按用户顺序过滤掉已关闭的模块（数据为空 / 全局发现模块关闭由首页各自判定）。 */
    fun visibleLayout(order: List<HomeModule>, hidden: Set<HomeModule>): List<HomeModule> =
        normalizeOrder(order).filter { it !in hidden }
}