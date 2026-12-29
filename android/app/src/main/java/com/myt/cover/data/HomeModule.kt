package com.myt.cover.data

/** 添加组件画廊的分类。 */
enum class HomeModuleCategory(val key: String, val label: String) {
    Content("content", "内容"),
    Data("data", "数据"),
    Review("review", "回顾"),
    Tools("tools", "工具"),
}

/** 同一模块的视觉样式变体；默认样式 key 为 [HomeLayoutRules.DEFAULT_STYLE_KEY]。 */
data class HomeVariant(val key: String, val label: String, val description: String = "")

/** 无变体模块使用的唯一占位变体。 */
private val SINGLE_VARIANT = HomeVariant("default", "标准")

/**
 * 表现力首页可开关、可排序的模块。枚举声明顺序即默认展示顺序。
 * 持久化只用 [name]（不存序号、不存文案），以后新增模块会自动补到默认顺序末尾，已有用户的自定义顺序与开关不丢。
 * 新增模块是否默认开启由 [defaultOn] 决定：默认关闭的新模块由 [HomeLayoutRules.DEFAULT_HIDDEN] 与版本迁移兜底。
 * [variants] 第一项是默认样式；[usesStats] 模块依赖统计页数据（统计模块关闭时禁用，适配器也据此计算 ExStats）。
 */
enum class HomeModule(
    val label: String,
    val defaultOn: Boolean = true,
    val category: HomeModuleCategory = HomeModuleCategory.Content,
    val description: String = "",
    val variants: List<HomeVariant> = emptyList(),
    val usesStats: Boolean = false,
) {
    Hero("顶部主卡", description = "正在播放、续播或最新一集的大封面主卡"),
    Resume(
        "继续收听",
        description = "听到一半的在库单集",
        variants = listOf(
            HomeVariant("cards", "横滑卡片", "封面卡横滑，带进度与剩余时长"),
            HomeVariant("stack", "叠页主卡", "大封面叠页，突出最该续播的一集"),
            HomeVariant("compact", "紧凑列表", "单行进度，一次看更多"),
        ),
    ),
    Queue(
        "接下来播放",
        description = "队列里排在当前集后面的单集",
        variants = listOf(
            HomeVariant("list", "队列列表", "紧凑三行队列"),
            HomeVariant("cards", "横滑卡片", "封面卡横滑预览"),
        ),
    ),
    Inbox("待听摘要", description = "订阅节目里待听的新集总数"),
    Shows("你的节目", description = "已订阅节目的封面横滑"),
    Latest("最近更新", description = "每个节目最新一集"),
    Replay("再听一遍", description = "已听完的单集，回温或重听"),
    Shortcuts("收藏与下载", category = HomeModuleCategory.Tools, description = "收藏与已下载的快捷入口"),
    Discover("发现新节目", description = "进入发现页"),
    Calendar(
        "更新日历",
        defaultOn = false,
        category = HomeModuleCategory.Tools,
        description = "最近即将更新的节目预告",
        variants = listOf(
            HomeVariant("list", "更新列表", "最近三期预测"),
            HomeVariant("week", "近 7 天周历", "按日期排布的更新预告"),
        ),
    ),
    Stats(
        "收听小结",
        defaultOn = false,
        category = HomeModuleCategory.Data,
        description = "本周收听、连续天数与本月听完",
        usesStats = true,
        variants = listOf(
            HomeVariant("metrics", "三列指标", "本周 / 连续 / 本月听完"),
            HomeVariant("ring", "单项半环", "本周时长与本月进度"),
            HomeVariant("bars", "七日柱状", "最近 7 天收听节奏"),
        ),
    ),
    Vocab("复习生词", defaultOn = false, category = HomeModuleCategory.Review, description = "从文字稿收藏的学习中生词"),
    Heatmap(
        "收听日历",
        defaultOn = false,
        category = HomeModuleCategory.Data,
        description = "最近 18 周每天是否收听",
        usesStats = true,
    ),
    Milestone(
        "收听里程碑",
        defaultOn = false,
        category = HomeModuleCategory.Data,
        description = "累计收听、听完与连续天数",
        usesStats = true,
    ),
    Categories(
        "常听类型",
        defaultOn = false,
        category = HomeModuleCategory.Data,
        description = "听得最多的节目类型分布",
        usesStats = true,
    ),
    Achievements(
        "收听成就",
        defaultOn = false,
        category = HomeModuleCategory.Review,
        description = "连续与累计收听徽章",
        usesStats = true,
    ),
    YearMonths(
        "月度节奏",
        defaultOn = false,
        category = HomeModuleCategory.Review,
        description = "今年每个月的收听起伏",
        usesStats = true,
    ),
    RandomPick(
        "随机推荐",
        defaultOn = false,
        category = HomeModuleCategory.Review,
        description = "随机挑一期，可随时换一期",
    ),
    ;

    /** 补齐单变体模块的唯一变体。 */
    val allVariants: List<HomeVariant> get() = variants.ifEmpty { listOf(SINGLE_VARIANT) }

    val defaultStyle: String get() = allVariants.first().key

    fun variant(key: String?): HomeVariant = allVariants.firstOrNull { it.key == key } ?: allVariants.first()

    companion object {
        fun fromKey(key: String?): HomeModule? = entries.firstOrNull { it.name == key }
    }
}

/** 首页模块布局的纯规则：解析 / 归一化 / 保存编码 / 移动 / 样式变体 / 默认关闭迁移。UI 与偏好存储共用，不依赖 Android。 */
object HomeLayoutRules {
    val DEFAULT_ORDER: List<HomeModule> = HomeModule.entries.toList()

    /** 新安装默认关闭的模块（升级老用户时也会并入隐藏集合，除非用户已显式开启过）。 */
    val DEFAULT_HIDDEN: Set<HomeModule> = HomeModule.entries.filterNot { it.defaultOn }.toSet()

    /** 默认关闭集合的迁移版本：升级到含新模块的版本时，把新增的默认关闭模块补进老用户的隐藏集合。 */
    const val HIDDEN_DEFAULTS_VERSION: Int = 2

    const val DEFAULT_STYLE_KEY: String = "default"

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

    /** 解析已保存的模块样式（`Module=style,Module=style`）；未知模块 / 无效变体 / 默认样式丢弃。 */
    fun parseStyles(raw: String?): Map<HomeModule, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<HomeModule, String>()
        raw.split(',').forEach { part ->
            val module = HomeModule.fromKey(part.substringBefore('=').trim()) ?: return@forEach
            val key = part.substringAfter('=', "").trim()
            if (module.allVariants.any { it.key == key } && key != module.defaultStyle) out[module] = key
        }
        return out
    }

    /** 只保存非默认样式，且按默认顺序输出，跨版本读回稳定。 */
    fun encodeStyles(styles: Map<HomeModule, String>): String =
        normalizeStyles(styles).entries
            .sortedBy { DEFAULT_ORDER.indexOf(it.key) }
            .joinToString(",") { "${it.key.name}=${it.value}" }

    fun normalizeStyles(styles: Map<HomeModule, String>): Map<HomeModule, String> =
        styles.mapNotNull { (module, key) ->
            val valid = module.allVariants.firstOrNull { it.key == key }?.key
            if (valid == null || valid == module.defaultStyle) null else module to valid
        }.toMap()

    fun styleOf(styles: Map<HomeModule, String>, module: HomeModule): String =
        normalizeStyles(styles)[module] ?: module.defaultStyle

    fun setStyle(styles: Map<HomeModule, String>, module: HomeModule, style: String): Map<HomeModule, String> {
        val valid = module.allVariants.firstOrNull { it.key == style }?.key ?: module.defaultStyle
        val next = normalizeStyles(styles).toMutableMap()
        if (valid == module.defaultStyle) next.remove(module) else next[module] = valid
        return next
    }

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

    /**
     * 在「可见布局」里按可见步数移动（拖动排序用）：[excluded] 是隐藏 / 被父模块禁用而不显示的行。
     * 定位到目标可见模块所在的完整顺序位置，保证跨过隐藏模块时视觉位移与预期一致。
     */
    fun moveVisible(
        order: List<HomeModule>,
        excluded: Set<HomeModule>,
        module: HomeModule,
        visibleDelta: Int,
    ): List<HomeModule> {
        val list = normalizeOrder(order).toMutableList()
        val visible = list.filter { it !in excluded }
        val fromVisible = visible.indexOf(module)
        if (fromVisible < 0) return list
        val toVisible = (fromVisible + visibleDelta).coerceIn(0, visible.lastIndex)
        if (toVisible == fromVisible) return list
        val targetModule = visible[toVisible]
        val from = list.indexOf(module)
        val to = list.indexOf(targetModule)
        if (from < 0 || to < 0 || from == to) return list
        list.removeAt(from)
        list.add(to, module)
        return list
    }

    /** 实际渲染顺序：按用户顺序过滤掉已关闭的模块（数据为空 / 父模块关闭由首页各自判定）。 */
    fun visibleLayout(order: List<HomeModule>, hidden: Set<HomeModule>): List<HomeModule> =
        normalizeOrder(order).filter { it !in hidden }
}
