package com.myt.cover.data

/**
 * 表现力主题底栏可配置的一级页签。枚举声明顺序即默认展示顺序。
 * 持久化只用 [name]（不存序号、不存文案），以后新增页签会自动补到默认顺序末尾。
 * 播客（首页）是应用的固定落点：可调整位置，但不能隐藏。
 */
enum class DockItem(val label: String) {
    Home("播客"),
    Radio("电台"),
    Discover("发现"),
    Music("音乐"),
}

/** 底栏布局的纯规则：解析 / 归一化 / 保存编码 / 移动 / 显隐 / 搜索钮开关。UI 与偏好存储共用，不依赖 Android。 */
object DockLayoutRules {
    val DEFAULT_ORDER: List<DockItem> = DockItem.entries.toList()
    val DEFAULT_HIDDEN: Set<DockItem> = emptySet()
    const val DEFAULT_SEARCH_VISIBLE: Boolean = true

    /** 固定显示、不可隐藏的页签（应用首页落点）。 */
    val FIXED_ITEM: DockItem = DockItem.Home

    fun fromKey(key: String?): DockItem? = DockItem.entries.firstOrNull { it.name == key }

    /** 解析逗号分隔的页签键；未知键与重复键丢弃，缺失的页签按默认顺序补在末尾。 */
    fun parseOrder(raw: String?): List<DockItem> {
        if (raw.isNullOrBlank()) return DEFAULT_ORDER
        val parsed = raw.split(',').mapNotNull { fromKey(it.trim()) }.distinct()
        return normalizeOrder(parsed)
    }

    /** 归一化为「包含全部页签、无重复」的完整顺序：保留已有相对顺序，缺失的补在末尾。 */
    fun normalizeOrder(order: List<DockItem>): List<DockItem> {
        val known = order.distinct()
        return known + DEFAULT_ORDER.filter { it !in known }
    }

    fun encodeOrder(order: List<DockItem>): String =
        normalizeOrder(order).joinToString(",") { it.name }

    /** 解析已隐藏的页签；固定页签（播客）始终丢弃，避免脏数据把首页藏掉。 */
    fun parseHidden(raw: Set<String>?): Set<DockItem> =
        raw.orEmpty().mapNotNull { fromKey(it) }.filter { it != FIXED_ITEM }.toSet()

    fun encodeHidden(hidden: Set<DockItem>): Set<String> =
        hidden.filter { it in DEFAULT_ORDER && it != FIXED_ITEM }.map { it.name }.toSet()

    /** 当前实际可用的页签：播客 / 电台恒可用；发现跟随发现模块开关；音乐跟随插件音源是否可用。 */
    fun available(discoverOn: Boolean, musicOn: Boolean): Set<DockItem> = buildSet {
        add(DockItem.Home)
        add(DockItem.Radio)
        if (discoverOn) add(DockItem.Discover)
        if (musicOn) add(DockItem.Music)
    }

    /** 实际渲染顺序：按用户顺序过滤掉不可用与已隐藏的页签；固定页签始终保留。 */
    fun visibleOrder(order: List<DockItem>, hidden: Set<DockItem>, available: Set<DockItem>): List<DockItem> =
        normalizeOrder(order).filter { it in available && (it == FIXED_ITEM || it !in hidden) }

    /** 某个页签当前在底栏是否显示。 */
    fun isVisible(item: DockItem, order: List<DockItem>, hidden: Set<DockItem>, available: Set<DockItem>): Boolean =
        item in visibleOrder(order, hidden, available)

    /** 能否切换显隐：固定页签与当前不可用页签不可操作。 */
    fun canToggle(item: DockItem, available: Set<DockItem>): Boolean =
        item != FIXED_ITEM && item in available

    /** 切换单个页签显隐；固定页签或不可用页签原样返回。 */
    fun toggleHidden(hidden: Set<DockItem>, available: Set<DockItem>, item: DockItem): Set<DockItem> = when {
        !canToggle(item, available) -> hidden
        item in hidden -> hidden - item
        else -> hidden + item
    }

    /** 上移（delta < 0）/ 下移（delta > 0）若干位；到边界时原样返回。 */
    fun move(order: List<DockItem>, item: DockItem, delta: Int): List<DockItem> {
        val list = normalizeOrder(order).toMutableList()
        val index = list.indexOf(item)
        if (index < 0) return list
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return list
        list.removeAt(index)
        list.add(target, item)
        return list
    }
}
