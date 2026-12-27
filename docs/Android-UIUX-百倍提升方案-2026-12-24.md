# Android UI/UX「百倍提升」方案（证据版）

> 2026-12-24 · 状态：**方案稿，未改任何代码** · 证据与可复现脚本：`out/android-redesign-evidence/`
> 约束：不增加资源（CPU / GPU / 内存 / 包体 / 新依赖 / 新字体文件），不牺牲功能、正确性、稳定性、可维护性。

---

## 0. 结论（TL;DR）

1. **痛点不在"特效不够"，而在"没有设计系统层"。** 页面级 UI 有 17,491 行、32 个文件；里面有 432 处字号字面量（18 种字号）、1,798 处 dp 字面量（81 种间距值）、142 处圆角字面量（13 种半径）、46 处十六进制颜色、104 处 `Color.White/Black.copy(alpha=…)`（26 种白透明度）——而设计 token（`TypeScale` / `Radius`）被引用只有 19 / 23 次。设计语言在单点上正确，在面上失控。
2. **材质模型用反了。** 原型的不变量是「全应用只有一层玻璃、只在浮于内容之上时出现」；实现里同一屏可以同时叠 4 层玻璃/模糊件（顶栏重绘+blur、玻璃圆钮、分段条 AGSL、底栏 backdrop+AGSL），顶栏还把封面重绘第二遍再糊掉，产出画面顶部那条"色带蒙版"。代码注释自己记录了真机实测：大半径离屏模糊把 P50 CPU 从 10ms 推到 29ms+。
3. **颜色被压成同一缸蓝灰。** 15 个内置节目主色在 OKLCH 上明度全部挤在 0.345–0.501（均值 0.367）、彩度均值 0.082；再加上 6% 白卡、10% 玻璃、模糊层，设置页 / 我的 / 电台 / 阅读器全是同一张封面的蓝灰。——**色相在，但个性的对比度被洗掉了**；而且工具页（设置/我的/队列/下载）也在继承当前播放封面的颜色，颜色不再携带语义。
4. **可读性有一条真实的裂缝。** 原型守门是 `c1` 相对亮度 ≤0.045（白字 11:1）；`CoverTint` 的动态取色守门是 `MIN_CONTRAST = 8.0`（亮度 ≈0.081，宽了 80%）。在最亮的合法染色上，T3（66% 白）只有 **4.60:1**，叠 6% 卡 / 10% 玻璃后跌破 AA；`seed` 里 `prag` 一例已经是 6.6:1（靠运行时 `ensureReadable` 兜底）。同时 UI 里还有 **79 处 <12sp 文本**。
5. **有肉眼可见的层级事故（Critical）。** 展开底栏后，三枚 tab（播客/电台/搜索）是**没有底、不占位**的浮层：节目页、单集页正文直接透上来撞字（`show.png`、`episode.png`）。"正在播放"模糊胶囊压在白色封面上时被洗白（`wall-font13.png`）。
6. **字体缩放 1.3 直接崩布局。** 封面墙在 `font_scale=1.3` 下 hero 标题被右缘裁断、底栏胶囊压住瓦片、整屏只剩 2 列（`wall-font13.png`）。
7. **性能不是 GPU 瓶颈，是"每帧重录 + UI 线程尖刺"。** 模拟器实测：首滚 P90 69ms / P95 85ms / P99 97ms（janky 8.96%），热身后 P90 18–19ms 但仍有 46–48ms 的 P99 尖刺；玻璃开关对**滚动期**帧统计无显著差异——因为滚动时模糊已被暂停，真正的成本在"静止时每帧录整页"和"停手后恢复模糊"的那一帧。所以**这次改造不需要新增任何 GPU 预算，反过来应当把省出来的预算还给排版、留白与克制的材质**。
8. **"100 倍"翻译成可验收的两条口径**（不做文字游戏）：
   - **缺陷量级降两个数量级**：设计系统违规实例 ≈2,632 处 → ≤20 处（−99%）；同屏模糊层 4 → ≤1；<12sp 文本 79 → 0；每屏字号种类 ≤4。
   - **综合品质分 VQI（0–10）5.5 → 9.2**（定义见 §1.2，六维加权），即从「能用的原型移植」到「可当设计标杆」。
9. **建议动作顺序**（影响×成本）：① 修浮层撞字 + 单玻璃层（Critical，约 1 天，立刻见效且顺便降成本）→ ② 色板与守门统一（2 天）→ ③ 排版系统（2–3 天）→ ④ 表面阶梯与组件库（分批）→ ⑤ 逐屏收敛 + 自动化门禁。

---

## 1. 第一性原理：美观到底是什么，怎么度量

### 1.1 七条公理

| # | 公理 | 在 UI 上的推论 | 可度量的代理指标 |
|---|---|---|---|
| A1 | **可读性是底线，不是风格** | 文字与背景的对比、字号下限、遮罩，在任何"效果"之前 | 文本/背景对比度 ≥4.5:1（正文）/ ≥3:1（大字）；<12sp 文本数；fontScale 1.3 裁切数 |
| A2 | **层级来自尺度差，不来自装饰** | 每屏 1 个主角；层级用字号/字重/留白/颜色表达，不是给每样东西都加边框和玻璃 | 每屏字号种类；同屏使用不同表面级数；每屏主操作个数 |
| A3 | **节奏 = 少数数字的高频重复** | 间距/圆角/字号取 4–8 的少量档位，重复才产生秩序 | 字面量 vs token 引用比；distinct 值个数 |
| A4 | **一致性 = 唯一来源** | 同一角色在任何屏长得一样；组件只有一份实现 | 违规实例数；重复实现个数；组件复用率 |
| A5 | **材质要少而有意义** | 模糊/玻璃 = "我浮在会变的内容之上"的信号；不是墙纸 | 同屏模糊层数；每帧离屏层录制数 |
| A6 | **动效是状态变化的说明书** | 短（≤300ms）、有因果、可打断、可关 | 页面进入可交互延时；过渡时长；无限动画数 |
| A7 | **性能是体感的一部分** | 掉帧、首帧空等、触控延迟都会被读成"廉价" | P90/P99 帧时间、jank%、冷启、PSS |

### 1.2 VQI（Visual Quality Index）定义

六维 0–10 分，权重：可读性 25%、层级与排版 20%、一致性与工艺 20%、材质与色彩 15%、动效 10%、性能体感 10%。
评分依据**只允许来自**：截图抽检、对比度脚本、token 审计、`gfxinfo` / macrobenchmark、uiautomator dump（不凭感觉）。

| 维度 | 现状（证据见 §2） | 目标 | 主要证据项 |
|---|---|---|---|
| 可读性 | **5.5** | 9.5 | 外部封面 T3 4.60:1；79 处 <12sp；fontScale 1.3 崩；底栏撞字 |
| 层级与排版 | **5.0** | 9.0 | 18 种字号；无字族角色；8 个等权 chip；三屏 chrome 占 28% |
| 一致性与工艺 | **5.5** | 9.5 | 432 字号 / 142 圆角 / 81 间距 / 26 白 alpha / 4 种描边宽 / 13 种图标尺寸 |
| 材质与色彩 | **5.0** | 9.0 | 4 层同时模糊；全屏 layer record；15 个主色 L 均值 0.367、C 均值 0.082；工具页继承封面色 |
| 动效 | **6.5** | 9.0 | 推入 420+120ms；列表错峰最迟 568ms；token 齐全但仅 25 处引用 |
| 性能体感 | **6.0** | 8.5 | 首滚 P90 69ms / jank 8.96%；热态 P99 46–48ms；冷启 1.28–2.33s（debug/模拟器） |
| **加权 VQI** | **5.5** | **9.2** | |

---

## 2. 证据

### 2.1 静态（代码）审计

命令均可复现（正则计数，`ui/*.kt` 32 个文件、17,491 行；`feature/ui/*.kt` 6 个文件、688 行；6 个大文件 8,616 行 = 49%：`Overlays.kt` 2062、`WallScreen.kt` 1387、`SettingsScreen.kt` 1380、`ReaderScreen.kt` 1365、`PlayerScreen.kt` 1361、`RadioScreen.kt` 1061）。

| 指标 | 实测 | 健康线 | 结论 |
|---|---|---|---|
| `fontSize = N.sp` 字面量 | **432** 处，**18** 种（9…34） | ≤4 档角色字阶的 token 引用 | `TypeScale` 仅被引用 **19** 次；95.6% 文本绕过字阶 |
| `RoundedCornerShape(N.dp)` 字面量 | **142** 处，**13** 种 | 4–5 档 | `Radius` 仅 23 次；87 处 `clip(RoundedCornerShape())` 同样手写 |
| `X.dp` 字面量 | **1,798** 处，**81** 种 | 4pt 栅格 ~10 档 | 没有间距系统 |
| 十六进制颜色 `Color(0x…)` | **46** 处 | 0（全部进 token） | 散在 Wall/Overlays/Player 等 |
| `Color.White/Black.copy(alpha)` | **104** 处，白 alpha **26** 种（0.04–0.92） | 6 档表面叠层 | 原型规定 6 个数，实现在手调 |
| 描边宽度 | 0.6×1 / 0.75×14 / 0.8×14 / 1.0×3 | 1 种 | 同一角色 4 种线宽 |
| 图标尺寸 | **13** 种（11–26dp） | 5 档 | 与图标网格不成体系 |
| `FontWeight.` 字面量 | **200** 处 | 4 档 | 字重失控 |
| `lineHeight =` 字面量 | 103 处 / 408 处 `Text(` | 角色内建 | 75% 文本无行高 |
| `<12sp` 文本 | **79** 处（EpisodePanels 22、Overlays 8、Radio 8…） | 0（元信息 ≥11sp 且仅数字/英文） | 13sp 以下放中文正文会糊 |
| `tnum`（等宽数字） | 4 处（Episode×2、Queue、Stats） | 所有时间/时长/计数 | 播放器时间、列表时长、月卡数字没对齐 |
| `GlassSheet(` 调用 | **49** 处（Settings 22、Overlays 9、Player 6…） | 一个 `MtSheet` | 浮层实现与状态散落 |
| `TintBackground(` 调用 | **28** 处 | 规则化 | 连工具页也套当前播放封面色 |
| `liquidGlassBackdrop` / `liquidGlassSurface` 调用 | 3 处后景采样（圆钮 / 底栏 / Sheet）+ 9 处 AGSL 表面 | 见 §3.5 | 叠层无上限 |
| 中文字符串字面量（`ui/*.kt`） | **1,182** 条（810 条不同） | — | `strings.xml` 只有 `app_name`（可维护性债，非本轮核心） |
| Compose 编译器指标（release 报告） | 167 个 composable，**94% skippable / restartable** | — | 基础好：**不需要重写 Compose 结构** |
| 依赖 | Compose BOM 2025.10.01 + material3 + media3 + baselineprofile；无图标/字体/截图库 | 不新增 | 方案不引新依赖 |
| `res/` | 14 个文件，**无字体、无图标资源** | — | 字体方案必须走系统字族 |
| 主题 | 无 `MaterialTheme` / `Typography` / `Shapes`；唯一 `FontFamily` 是 `Monospace`（LiveAsrUi） | — | 所有文本吃默认 sans + 手写 size |

**关键守门不一致（数值可复算）**：

| 染色顶色亮度 | 对应白字对比 | T2(78% 白) | T3(66% 白) | T4(28% 白) |
|---|---|---|---|---|
| 0.045（原型不变量，11:1） | 11.0:1 | **7.46:1** | **5.88:1** | — |
| 0.081（`CoverTint.MIN_CONTRAST=8.0` 上限） | 8.0:1 | 5.62:1 | **4.60:1** | 2.06:1（仅非文本 ✓） |

- `SeedData` 15 个内置节目：14 个 `c1` 亮度 0.0444–0.0457（≈11:1）✓；`prag`（`0xFFB61E20`）亮度 0.1098 → 6.6:1，靠 `ensureReadable` 运行时压暗。
- 内置主色 OKLCH：L 0.345–0.501（均值 0.367），C 0.048–0.186（均值 0.082），15 个色相分布从 5° 到 266° —— **色相丰富、彩度偏低、明度被压在同一窄带**。
- `CoverTint.kt:32` `MIN_CONTRAST = 8.0`；`Ui.kt:87-90` T1–T4 = 1 / .78 / .66 / .28；`Ui.kt:186-190` `Sliders` 图标的挖孔写死 `Tokens.DefaultDeep(#0B1F2E)`（非主题感知，在浅色/玻璃背景上会露出蓝点）。
- 页面推入：`Motion.PAGE=420` + `delayMillis=120`（`MainActivity.kt:453-454`）→ 详情页**先静止 120ms 再淡入 420ms**，共 540ms；列表进场 `fadeUpEnter` 最迟 `8×26+360=568ms`（`Motion.kt:65-96`）。

### 2.2 运行时（adb 实测）

设备与包：`emulator-5554`（Android 15 / API 35，1080×1920 @ 480dpi = 360×640dp，60Hz，GPU 报告 Adreno 640，宿主直通）；`com.myt.cover 0.1.0-mvp` 为 **DEBUGGABLE** 调试包。**以下绝对值不能等同真机 release**；用于同口径前后对比与找方向。

| 场景 | 实测 | 说明 |
|---|---|---|
| 冷启 `am start -W`（force-stop 后 3 次） | **2329 / 1370 / 1277 ms** | 首启含冷页缓存；`MtStartup`：process+384 ViewModel.init → +755 `reload.dataReady` → +832 `wall.composed`（`catalog.load.start→loaded` 约 370ms） |
| 封面墙滚动（首滚，玻璃自动） | 134 帧，janky **12 (8.96%)**；P90 **69ms**、P95 **85ms**、P99 **97ms**；slow UI **12** | 8 次 `input swipe`（4 上 3 下），`gfxinfo reset` 后读 |
| 封面墙滚动（热态，玻璃自动 ×2） | 142/101 帧；jank **2.82% / 2.97%**；P50 6 / 6；P90 18 / 19；P95 19 / 21；P99 **46 / 48** | 仍有 46–48ms 尖刺 |
| 封面墙滚动（热态，玻璃关闭 ×2） | 116/112 帧；jank **6.90% / 6.25%**；P50 17 / 6；P90 18 / 20；P95 34 / 48；P99 69 / 73 | **与自动档无显著差异**（样本噪声大） |
| 内存 `dumpsys meminfo` | **PSS 175.9 MB**（Native 40.0 MB、Dalvik 32.1 MB） | 滚动后的稳定值 |
| 字体缩放 1.3 | 封面墙布局崩：hero 标题右缘裁断、底栏胶囊压瓦片、只剩 2 列（`wall-font13.png`） | 无障碍可用性硬伤 |
| 展开底栏后进入节目/单集页 | tab 条无底、不占位，正文透上来撞字（`show.png`、`episode.png`） | **Critical** |
| 顶栏（封面墙/节目页） | 封面被整条重绘进离屏层再 blur → 顶部出现"色带蒙版"（`home.png`、`show.png`） | 观感 + 成本双输 |
| 底栏胶囊压在亮封面 | 玻璃被洗白，"How We …" 失去对比（`wall-font13.png`） | 玻璃对亮底没兜底 |

**诚实备注（方法学教训）**：第一次"玻璃关"测量发生在 force-stop 重启后的首滚，解码冷开销污染了结果（P50 17ms vs 首滚 69ms）；第二轮热态对照后差异消失。所以**不能用模拟器滚动统计给玻璃成本定性**——方向应参考代码路径（静止时每帧录制整页）与项目自己的真机注释（`WallScreen.kt:360-361`：离屏大半径模糊把 P50 CPU 10→29ms+）。真机 release + Perfetto / macrobenchmark 是最终裁判（已有 `:baselineprofile` 与 `:macrobenchmark` 模块可复用）。

### 2.3 视觉证据速览（截图均在 `out/android-redesign-evidence/`）

| 文件 | 画面 | 关键问题 |
|---|---|---|
| `home.png` / `wall-now.png` | 封面墙 | 顶栏色带蒙版；分段条与顶部双圆钮 3 个玻璃件；四层信息密度不一；hero 标题压亮封面无稳定 scrim |
| `wall-programs.png` | 节目墙 | 同上；"继续收听"浮动 pill 悬空在中下部 |
| `show.png` | 节目详情 | **展开底栏 tab 直接叠在单集卡上**（"播放/队列"与"播客/电台/搜索"重合）；头部大块模糊斑 |
| `episode.png` | 单集详情 | **tab 条压住"问这一集 / AI 问答 / 检索原话"**；4 枚次级 chip 挤到右缘；章节区大片空白 + "正在加载章节…" |
| `reader.png` | 阅读器 | 顶栏 + 5 tab + 状态行 = 3 层 chrome 占 ~27% 视口；正文排版是全 app 最好的部分（20/24sp 英文 + 14sp 中文） |
| `settings.png` | 设置 | 9 张同质卡片 + 9 个同质 icon 方块；蓝灰一缸；组内 divider 全宽；字重层级靠"摘要值"一个层级勉强撑住 |
| `me2.png` | 我的 | 月卡 0/0/0 空洞；卡片与背景对比弱；大数字无 tnum；quick 卡片与统计卡同质 |
| `radio-wall.png` | 电台墙（展开底栏） | 玻璃 pill 盖住大半瓦片；behind-glass 色块透上来；底部三段 tab 叠在瓦片上 |
| `radio-now.png` | 电台详情浮层 | 本次最好的一屏：层次、对比、按钮主次都成立——可作"克制材质"的基准样例 |
| `wall-font13.png` | fontScale 1.3 | 布局崩坏（见 §2.2） |

### 2.4 根因树

```
"廉价感"
├── RC1 没有设计系统层：Tokens 是平铺常量袋；无 MtTheme / 类型角色 / 形状 / 动效 / 材质语义
│        └→ 432 字号、142 圆角、81 间距、26 白 alpha、4 种线宽（症状）
├── RC2 材质模型错：玻璃被当皮肤贴在任意组件（按钮/分段条/顶栏/卡）
│        └→ 同屏 4 层模糊、整页 layer record、顶部色带、亮底洗白、真机 CPU 翻倍
├── RC3 颜色模型过压 + 无作用域：所有封面压进 L 0.345–0.50 窄带；工具页也吃当前封面
│        └→ 全 app 蓝灰、颜色不表意、封面个性丢失
├── RC4 排版缺角色：无字体族选择、无光学字号、无数字排印、中英行高不分
│        └→ 层级只能靠"加粗/加白/加边框"硬拉；<12sp 与 18 种字号
├── RC5 分页各自为政：每屏自写顶栏/边距/进入动画/浮层
│        └→ 底栏崩溃撞字、fontScale 崩、540ms 推入、49 个 GlassSheet
├── RC6 图标是手写 when：39 个 Canvas path，同 draw 内重建 Path，挖孔写死色，语义复用（队列=SkipNext）
└── RC7 没有设计门禁：只有人工走查 + 单测；无截图回归、无 token lint、无性能基线
```

---

## 3. 方案：Cover-Tint 2.0 设计系统

### 3.1 立场：保留什么、质疑什么、明确不做

**保留（是差异化资产）**
- 封面染色引擎（OKLCH 取色 + 对比守门 + 动态取色）——这是产品签名，不换。
- 单深色主题、"颜色只来自封面"的哲学（原型 `theme.css` 明确无浅色模式）。
- 现有信息架构：18 屏 + 13 pane、全部功能入口与交互挂点不动。
- Compose 架构与状态管理（94% skippable，Wall 已有窗口桶 + 绘制期读 state 的正确做法）。

**质疑并改**
- 把"玻璃"从**皮肤**降为**层级信号**：只有浮在变化内容之上的表面才允许模糊，且同屏 ≤1。
- 把颜色从"1 套染色 + 26 种白 alpha"改为**三层色板 + 5 级表面阶梯（实色混合，不用 alpha 叠罗汉）**；工具页改中性墨色画布。
- 把排版从"默认 sans + 每处手调"改为**三字族 + 11 角色 + 数字排印**（全部用系统字族，零新增资源）。
- 把图标从"手写 when + 每次 draw 新建 Path + 写死挖孔色"改为**统一几何 + 变体 + 缓存 Path + 主题感知**（不引图标库）。
- 把动效从"420+120ms 推入 / 逐项错峰"改为**≤300ms、无延迟、容器级一次**。
- 把"每屏自写布局"收进 `MtTheme` + `MtScaffold` + 10 个原语；旧 API 做兼容 wrapper，逐屏替换。

**明确不做**
- 不新增字体文件、图标库、图片资源、三方 UI 库、新依赖（APK 体积不增）。
- 不做浅色模式（违反"颜色只来自封面"）；不做"换一套皮肤"的表面活。
- 不改任何数据流、播放、ASR、电台、下载、同步逻辑；不牺牲任何入口与功能。
- 不重写 Compose 工程，不做一次性大重构——每一步独立 commit，可单独 revert。

### 3.2 颜色系统（Palette v2）

**三层色板**
1. **Canvas（画布）**：`c1→c2` 染色渐变 + 顶部 4% 雾；**实体页**用实体本身的封面（节目页→该节目；单集/播放/阅读→所属节目；电台→电台色）；**工具页**（设置、我的、下载、队列、收件箱、历史、搜索、本地文件）改用**中性墨色画布**（`Ink #0B1F2E → InkDeep #071520`），仅顶部留 4% 当前播放色雾（可选）。
2. **Surface（表面阶梯，全部为实色混合：`mix(canvas, white, p)` 预计算为 ARGB，不再运行时叠 alpha）**

| 级 | 用途 | 配方 | 描边 |
|---|---|---|---|
| S0 | 画布 | 染色 / 墨色 | — |
| S1 | 内容卡、列表容器 | `mix(canvas, #FFF, 6%)` | 0.75dp @ 8% |
| S2 | 抬起的控件（次按钮、chip、输入框） | `mix(canvas, #FFF, 12%)`；按下 18% | 0.75dp @ 14% |
| S3 | 浮动层（底栏胶囊、Sheet、播放条） | 玻璃：快照 blur 26dp + sat 1.8 + 白 10% + AGSL 1px 顶高光/bevel | 顶沿高光，无外描边 |
| S4 | 模态遮罩 | 黑 40%，无模糊 | — |

3. **Ink（文字与语义）**：`T1=#FFF`、`T2=80%`、`T3=72%`（12sp 下限，叠层后仍 ≥4.5:1）、`T4=32%`（仅非文本，如分隔线/图标底）；语义色只有 3 个：`Accent`（薄荷，只给"正在播放/选中/进度"）、`Live`（电台直播红点/直播标）、`Danger`（删除/错误）。
4. **守门统一**：动态取色也按原型不变量——`c1` 相对亮度 ≤0.045、`c2` ≤0.012（白字 11:1），守门从 `8.0` 提到 `11.0`；`ensureReadable` 对种子数据同样生效。叠层校验：S1 卡 + S3 玻璃后 T3 仍需 ≥4.5:1（脚本验证）。
5. **移除**：46 处 hex、26 种白 alpha → 全部改为 `MtColors` 字段（约 24 个 token：5 表面 + 4 文字 + 3 语义 + 6 描边/高光 + 6 固定色）。

**收益**：所有页面从"一缸蓝灰"变成"封面各有其色 + 工具页稳重墨色"；对比度从贴线 4.60:1 回到 ≥5.5:1；颜色重新携带语义。
**风险**：工具页改墨色后与内容页的切换是否有"跳色"感 → 用 160ms 颜色过渡 + 共用 Ink 底；由截图对比验证。

### 3.3 排版系统（Type v2）

**字族（零新增资源）**：`Sans`（系统默认 = Roboto/Noto Sans CJK）、`Serif`（`FontFamily.Serif`，模拟器已确认 `/system/fonts/NotoSerifCJK-Regular.ttc` 存在，中文有衬线）、`Mono`（`FontFamily.Monospace`，时间/时长/编号/计数）。
> 真机风险：个别厂商 ROM 的 Serif CJK 字重/字形有差异 → 验收时在真机截图核对；如缺字，回退 `Sans ExtraBold`（一个开关，不改调用点）。

**11 个角色（对齐原型 `--fs-1..11`，只允许这些字号）**

| 角色 | 字号/行高 | 字重 | 字族/特性 | 用途 |
|---|---|---|---|---|
| Display | 32 / 36 | ExtraBold | Sans，ls −0.6 | 大数字（月卡总时长）、空态主角 |
| Title | 24 / 30 | Bold | **Serif** | 播放器/节目/单集主标题（编辑感） |
| Heading | 20 / 26 | Bold | Sans | 页面大标题（"播客""设置"） |
| Subhead | 17 / 24 | SemiBold | Sans | 卡片标题、列表主行 |
| Body | 15 / 22 | Regular | Sans | 正文、列表副行（长文 1.5 行高） |
| BodySm | 13 / 18 | Regular/Medium | Sans | 辅助说明、摘要值 |
| Label | 12 / 16 | SemiBold | Sans | 按钮字、tab、chip |
| Meta | 11 / 14 | Medium | **Mono** `tnum` | 时间、时长、计数、期数、序号 |
| Kicker | 10 / 13 | Bold，ls +0.4 | Sans 大写 / Mono | 分类、栏目眉题 |
| Overlay | 13 / 16 | SemiBold | Sans | 瓦片封面上的标题（配 scrim） |
| Reader | 24/20/16（英）· 16/14/12（中） | 由 `ReaderStyle` 管 | 保持现状 | 阅读器（已是最佳） |

**规则**
- **每屏 ≤4 个角色**；**中文正文 ≥13sp、元信息 ≥11sp 且只放数字/英文**（消灭 79 处 <12sp）。
- 字重只用 4 档：400 / 500 / 600 / 800（现在是 200 处自由字面量）。
- 所有数字（时间、进度、时长、计数、年份柱）用 `fontFeatureSettings="tnum"`，Mono 或 Sans 均可。
- 中英混排：中文行高系数 1.5、英文 1.45；标题紧行高（0.92–1.1）、正文松行高。
- 实现：`MtText(role = …, text = …)` 取代裸 `Text(fontSize=…)`；`TypeScale` 变为内部表，屏幕文件禁止出现 `.sp` 字号字面量。

**收益**：层级靠"字号阶 + 字族对比"自然出现（Serif 标题 vs Sans 正文 vs Mono 元信息是全 app 最便宜的"高级感"来源，且 0 资源）；每屏字号 ≤4，视觉噪音直接砍半。
**验收**：`fontSize` 字面量 432 → ≤10（都在 token 文件）；每屏角色种类 ≤4；fontScale 1.0/1.3 截图无裁切。

### 3.4 间距、形状、线条（Space & Shape v2）

| token | 值 | 说明 |
|---|---|---|
| `Space.XS/S/M/L/XL/XXL` | 4 / 8 / 12 / 16 / 24 / 32 | 4pt 栅格；屏幕左右边距 20；区块间 24–28;行内 12 |
| 行高 | 56（单行列表）/ 64（带副行）/ 48（触控最小） | 48dp 是命中区下限，不再出现"视觉 32dp 触控 48dp"混搭 |
| `Radius.XS/S/M/L/Pill` | 6（chip 内）/ 10（控件）/ 14（卡片）/ 20（Sheet、播放封面）/ 999 | 13 → 5 档；wall 瓦片从 7 改 10 |
| `Hairline` | 0.75dp（统一） | 4 种线宽 → 1 |
| 图标尺寸 | 14 / 16 / 18 / 20 / 24 | 13 种 → 5 档；图标线宽 1.75（24 网格） |
| Divider | 1px hairline，start inset = 图标右缘（16+20+12） | 不再全宽切线 |

### 3.5 材质与层级（Material v2，性能同降）

**规则（"一层玻璃原则"）**
1. 屏幕上任意时刻**模糊层 ≤1**（dock 胶囊 / Sheet / 播放条三选一，互不叠加）；**滚动时 0 个**（用 S3 实色兜底，沿用已有 `backdropPaused` 思路）。
2. **顶栏不再是玻璃层**：用 3 段实色 scrim 渐变（0 → 60% 处 62% 墨色 → 100% 透明）+ 底部 hairline；删除 `WallHeaderBackdrop` 这条"把封面重绘进离屏层再 blur"的路径。
3. **分段条、圆钮、chip 不再是玻璃**：改 S2 实色 + 0.75 hairline；省掉 4 处 `liquidGlassBackdrop`（每个都是一次离屏层录制 + blur）与相应 AGSL。
4. **Sheet**：保留玻璃，但用**静止快照**（打开瞬间录一帧，之后只 blur 快照，内容滚动不重录）——沿用 `glassSheetBackdrop` 思路但不逐帧录。
5. **玻璃质感不丢**：S3 保留 AGSL 镜面高光 + 1px 顶沿 bevel（成本是每帧 1 个片元 shader，不录层）；亮底兜底：玻璃下垫 28% 墨色（而不是让白封面穿透洗白）。
6. **`AppRoot` 去掉 `backdropLayer` 全屏录制**（`MainActivity.kt:265-267, 332-333`）——这块离屏层只在"有玻璃浮在会变内容上"时才需要，而改成第 1/4 条后该条件只在打开 Sheet 时成立，且不再需要逐帧录。

**代价与收益**
- 去掉：每帧 1 次全屏 `GraphicsLayer` 录制（非滚动态）、顶栏 1 次整条重绘 + `RenderEffect`、4 个圆钮的 backdrop 采样、分段条 AGSL。→ 直接回应 `WallScreen.kt:360-361` 记下的真机 P50 CPU 10→29ms。
- 新增成本：0（scrim 是 1 个 `Brush` 背景；实色 mix 是常量）。
- 观感：顶栏不再糊成"色带"；内容从玻璃噪声里解放出来；玻璃只留在真正"浮起"的底栏与浮层，质感反而更贵。

### 3.6 图标（Icon v2）

- 维持 24 网格、1.75 线宽、圆头圆角；**统一描边族**，填充变体只用于"激活态/实心状态"（如 StarFilled 仅收藏后、播放中）。
- `MpIcon` 内 `Path()` 改为按图标 kind **懒加载缓存**（`remember` / 顶层 map），draw 阶段零分配；`MpIconKind.Sliders` 等的"挖孔"从写死 `Tokens.DefaultDeep` 改为**用剪裁/擦除实现**（不画底色）或读主题参数。
- 语义纠正：`队列` 从 `SkipNext` 换成 `List` 变体；检查所有同形异义（先做一次 icon↔功能对照表）。
- 尺寸只用 5 档；`contentDescription` 覆盖率 100%（当前 84 处 desc / 38 处 semantics，可脚本查缺）。

### 3.7 动效（Motion v2）

| 场景 | 现状 | 新规 |
|---|---|---|
| 触控微反馈 | 140ms，scale 0.98 | 90ms scale 0.98 + 亮度 1.04（保持） |
| 选态（chip/seg/tab） | animateColor 140–240ms | 160ms `Std` 曲线 |
| 页面推入 | **420ms + 120ms 延迟**（`MainActivity.kt:453-454`） | **240ms** 无延迟（位移 0.12× 宽 + fade），返回 200ms |
| 列表进场 | 逐项 `fadeUpEnter` 26ms×8 + 360ms = 最迟 **568ms** | 容器级一次 180ms（不做逐项错峰） |
| Sheet | 240ms 推入 | 240ms 进 / 180ms 出，遮罩 160ms |
| 进度条 | 480ms tween | 保持（线性追帧） |
| 无限动画 | 等化器 1 处（播放中） | 保持，仅限"正在播放"标记 |
| 减弱动效 | 有 `Motion.enabled()`（读动画缩放） | 保留并扩展：时长归零、只留透明度 |

**验收**：页面进入可交互 ≤300ms；动画期间 janky <1%；非播放态无 infinite animation；无 `LaunchedEffect { delay(...) }` 式入场延迟。

### 3.8 组件库（MtComponents）

新增 `ui/mt/` 包，**不改业务调用点先并行存在**，按屏替换：

| 原语 | 替换 | 说明 |
|---|---|---|
| `MtTheme`（CompositionLocal：colors / type / shape / space / motion） | `Tokens` 全局对象 | 默认值 = 旧 Token 数值，保证未迁移屏不变 |
| `MtScaffold` + `MtTopBar`（Large / Compact / Crumb） | 16 处 `CrumbBar` + 各屏自写顶栏 | **统一底部 inset = dock 高度**（compact 120 / expanded 188+56）→ 根治 tab 撞字 |
| `MtText(role, text)` | 408 处 `Text(fontSize=…)` | 禁 `.sp` 字面量 |
| `MtSurface(level)` | `surfaceCard()` + 104 处白 alpha | S0–S4 |
| `MtRow`（single / two-line / trailing / toggle / select） | `SheetRow` / `ToggleRow` / `SettingsRow` 等 N 份实现 | 行高 56/64、divider inset |
| `MtButton`（primary / secondary / ghost / icon / pill） | `PrimaryPill`（~78 处）+ `CircleButton`（~25 处）+ `PlayerChip` | 高度 48 / 40 / 36 三档，字体 Label |
| `MtChip`（filter / action / toggle） | 各处 chip | 48dp 命中区 + S2 底 |
| `MtSheet`（item list / form / custom） | 49 处 `GlassSheet` | 玻璃 + 快照 blur + 统一 head/close/拖拽 |
| `MtTile`（cover / card / hero / radio / station） | wall/radio 的 5 种 Cell | 瓦片规格 + scrim + badge + 标题 clamp |
| `MtEmpty` / `MtSkeleton` / `MtToast` | `EmptyHint` / 各处 loading / toast | 统一空态与加载态 |
| `MtDock` | `AppDock`（Overlays.kt） | 折叠/展开两态；tab 条有 S3 底与 hairline；展开时不再遮内容 |

**迁移策略**：`MtTheme` 默认值 = 旧数值 → 新原语与原组件并存 → 每屏一个 commit 迁到新原语 → 该屏的 `fontSize/hex/alpha` 清零 → 旧组件无引用后删除。编译器 + 单测兜底，无 flag 分支。

### 3.9 屏幕级重设计（8 个核心 + 合并项）——按 2026-12-24 定稿样张回写

> 样张：`out/android-ui-mockups-2026-12-24/index.html`（8 屏，已发布在线版）。下表为**定稿口径**，并标注真机落地状态；与初版草案不同的地方以本表为准。

| 屏 | 定稿结论（样张） | 落地状态（真机截图 `out/android-dock2-evidence/`） |
|---|---|---|
| **封面墙** `WallScreen` | **保留当前 App 封面墙 AS-IS**（瓦片 4 形态、masthead、分段与底栏结构均沿现有实现）；只通过 Dock 2.0 统一底栏规格 | 未改 `WallScreen.kt`；样张 01 = 现网 1:1 复刻 |
| **Dock / 底栏** `Overlays.AppDock` | Dock 2.0：收起态 50dp（6+38+6），胶囊左右圆钮与胶囊顶底对齐；38dp 圆封面；13sp 标题 + 10.5sp 副题（收起态也显示）；34dp 播放钮带白 10% 圆底；贴底 2.5dp 薄荷进度线；直播红点改封面角标 | ✅ `10933f1`；uiautomator 实测 `[222,1722][858,1872]` / 左右圆钮 150px 顶底对齐 |
| **电台墙** `RadioScreen` | 4 栏密排（独立 `radioCols` 默认 4，不写回播客墙），单格台名 11sp，直播格「正在播」9sp 薄荷小标；wide/Big 显示在播节目名 | ✅ `fdb530b` + 单测 `radioUniformIndexFillsDenseFourColumnRowsInOrder` |
| **字幕页** `ReaderScreen` | 状态行并进顶栏副题（6dp 薄荷点 + 11sp 等宽）；三圆钮 36dp；tab 左对齐（激活 14 ExtraBold + 2dp 薄荷下划线）；贴底 `ReaderTimeBar`（28dp 手势区 + 3dp 轨道 + 10dp 拇指 + 左右等宽时钟），无迷你播放条 | ✅ `9c72852`；实测拖拽 seek 0:00→51:15/−31:37 |
| **播放器** `PlayerScreen` | 封面 0.38 maxHeight；标题 22sp ExtraBold；主操作 5 个无框 icon+Label（激活 Accent）+ hairline + 3 个 ghost；进度条 4dp 薄荷填充 + 12dp 拇指；时间 11sp 等宽 | ✅ `461a314` |
| **节目详情** `ShowScreen` | 顶栏 36dp 圆钮；头部 96dp 封面 + 24sp 标题 + 12.5sp meta；2 枚等宽 44dp 主按钮独立成行；36dp 筛选 chip + 搜索圆钮；单集卡 Meta(等宽 11sp)/16sp 标题/动作行（播放 + 队列 + More） | ✅ `be2d3c6` |
| **单集详情** `EpisodeScreen` | 2 枚等宽主按钮（播放 / 读文字稿）；次级动作改无框 icon+Label 行（加入队列/下载/视频/收藏/分享）；章节空态收敛为 1 句 + 1 按钮「AI 生成章节」，「重新检查」收进标题行 | ✅ `b140281` |
| **设置** `SettingsScreen` | 中性墨色画布（不再继承封面染色）；组标题卡外 10.5sp 大写感；组卡 14dp + 0.75dp 细边；行 54dp / icon 19 无底框 / 分割线缩进 46dp / 摘要值 T3 | ✅ `a47e6ec` |
| **我的** `MeScreen` | 同墨色画布；月卡 32sp Display 等宽数字 + 单位基线对齐 + 7 柱（4 档高、7dp 宽、今天薄荷）+ 基线 + 一行等宽摘要；额度 2×2 卡（38dp 熏染图标 + 标题/副题 + 薄荷角标）；列表 54dp 行同设置 | ✅ `8d64a27` |
| **发现 / 统计 / 本地文件 / 队列 / 收件箱 / 历史 / 下载 / 收藏 / 笔记 / 摘录 / 视频 / 插件卡 / 播放聚焦** | 统一到墨色画布 `InkCanvas` + 36dp `CrumbBar` + 14dp `MpGroupCard` + 10.5sp 分组 kicker + 108dp 底栏留白；内容页保留 `TintBackground` | ✅ 已落地：`CommonUi` 共享原语 `3e33aed`；`History dee6a31` / `Inbox 12e1d2a` / `Queue d758153` / `Downloads a9d122f` / `Excerpts 4e7bb58` / `PluginCards 6b85fd1` / `Library 2ee1674` / `LocalFiles 971245c` / `Stats d9388e4` / `Listening e2526f6` / `Video f5f128f` / `Discover 7a96f1e` / `Settings+Me 复用 InkCanvas 8893973`；模拟器截图 `me-ink.png`/`history-ink.png`/`stats-ink.png` |
| **搜索浮层** `SearchOverlay` | 对齐桌面海报墙版检索台（`src/pages/search/search_console.rs`）：墨色底、45dp 扁平输入框（白 4.5% 底 + 白 10% 1dp 边）、右侧主按钮「搜索」、扁平文字 tab + 2dp 薄荷下划线、56dp 无卡命中行（36dp 封面 + 13.5sp 标题 + 右侧 10.5sp 类型标签 + 白 6% 细分隔线）；保留最近搜索/推荐词/电台范围 | ✅ `37e6d7f`；截图 `search-empty.png`/`search-query.png`/`search-episodes.png` |
| **其余二级浮层** | 逐浮层巡检；头部圆钮去玻璃、统一扁平 | ✅ `76e54b7`（「我的」/播客库头圆钮）；`ba604a4` 播客库字段/tab/列表对齐桌面检索台，已记入上表；余下 `.liquidGlassSurface` 仅保留在 Dock 与播放器聚焦玻璃层，属有意保留 |

---

## 4. 性能：真正的极限在哪里

### 4.1 现状成本结构（按帧）

| 来源 | 触发条件 | 每帧成本 | 处置 |
|---|---|---|---|
| `AppRoot` 全屏 `backdropLayer` 录制 | 玻璃开启且非滚动 | 1 次全屏 `GraphicsLayer` 记录 + 1 次 draw | **删除**（只留 Sheet 打开瞬间的快照） |
| `WallHeaderBackdrop` | 封面墙静止 | ~5 行封面的第 2 次 draw + 离屏层 + blur（σ≈85px） | **删除** → scrim Brush |
| 4 个玻璃圆钮 backdrop | 静止 | 每个 1 次区域录制 + blur | **删除** → S2 实色 |
| 底栏胶囊 backdrop + AGSL | 静止 | 1 次区域录制 + blur + shader | 保留 1 个（唯一玻璃） |
| 分段条 AGSL + inner highlight | 静止 | 1 个 shader（+ highlight 读底层） | **删除** → S2 实色 |
| 等化器无限动画 | 播放中 | 3 个 `infiniteRepeatable` | 仅播放中，保留 |
| 播放 tick 500ms | 播放中 | 已下沉到 `PlayerTransport`/`HeroProgressRow` 子组合 | 保留 |
| 首屏 15 张封面解码 | 冷启/首滚 | IO 解码 + 主线程贴图 | 首滚 P90 69ms 主因之一；预取前 6 张 + 解码尺寸降到瓦片 2× 内 |

### 4.2 预算（Definition of Perf Done）

| 指标 | 现状（模拟器 debug） | 目标（真机 release，macrobenchmark 口径） | 验证工具 |
|---|---|---|---|
| 封面墙滚动 frameTiming P90 | 首滚 69ms；热 18–19ms | **≤16.7ms** | `:macrobenchmark` `wallScroll` + `gfxinfo` 脚本 |
| janky frame（>16.7ms） | 首滚 8.96%；热 2.8–6.9% | **<1%** | 同上 |
| 页面推入 → 可交互 | 540ms（代码口径） | **≤300ms** | `Motion.PAGE` + 录屏抽帧 |
| 冷启 TotalTime | 1277–2329ms（debug） | <500ms（沿用性能审计目标） | `am start -W` + `MtStartup` |
| PSS | 175.9 MB（debug） | **不高于现基线的 release 值** | `dumpsys meminfo` |
| 同屏离屏 layer 录制（静止） | 2–5 次/帧 | **≤1**（仅 Sheet 打开瞬间） | 代码走查 + Perfetto |
| 每帧 AGSL 玻璃 shader | 3–7 个 | **≤2** | 代码走查 |

### 4.3 方法学结论（写给未来的自己）
- 模拟器 debug 的 `gfxinfo` 只能看**相对趋势**，且必须**预热后多轮取中位**；首滚会被解码冷开销污染（本次已踩坑）。
- 玻璃成本要用**静止态**测（例如停在封面墙不动，对比开/关玻璃的 `gfxinfo` 与 Perfetto 的 RenderThread 耗时），滚动期测不到（已暂停）。
- 所有预算结论以真机 release + Baseline Profile 为准。

---

## 5. 收益评估

| 工作流 | 影响 | 感知收益 | 性能收益 | 主要风险 | 工作量 | 回退 |
|---|---|---|---|---|---|---|
| **W1 浮层/底栏修复 + 一层玻璃** | 全局（所有屏共享 dock/顶栏） | Critical 撞字消失；顶栏不再"色带"；玻璃更贵 | 每帧省：全屏录制 + 顶栏重绘/blur + 4 处圆钮 backdrop + 分段条 shader | 照护"玻璃质感变弱"的失落 → 靠 Sheet/底栏 AGSL 保留+亮底墨垫 | 1–1.5 天 | 单 commit revert |
| **W2 颜色系统 v2** | 全部 18 屏 | 每页有"自己的颜色"；工具页稳重；对比 ≥5.5:1 | 无（略降：少 alpha 叠层） | 墨色工具页与染色内容页切换的跳色 | 2 天 | 常量切换 |
| **W3 排版系统 v2** | 全部 18 屏 | 层级立现；Serif/Mono 的编辑感；数字对齐 | 无 | 厂商 Serif CJK 差异；标题变长溢出 | 2–3 天 | 字族开关回退 Sans |
| **W4 间距/形状/图标** | 全部 | 秩序感；图标不再有蓝孔；draw 期零分配 | 轻微↑（Path 缓存） | 图标重画的工作量 | 1.5 天 | 逐图标替换 |
| **W5 动效 v2 + 组件库** | 全部 | 快、准、不拖泥带水 | 导航等待 −45% | 大面积替换引入回归 → 每屏一 commit + 单测 | 2 天 + 每屏 0.5 天 | 逐屏 revert |
| **W6 逐屏收敛（P2/P3）** | 8 核心屏 + 其余 | 100× 的主战场 | 首滚 jank↓ | 布局细节反复 | 3–4 天 | 逐屏 revert |
| **W7 门禁（lint/截图/性能基线）** | 工程 | 防止回潮 | — | 脚本维护成本 | 1 天 | 直接删脚本 |

**量化预期（对照 §0 第 8 条）**

| 指标 | 现在 | 完成后 |
|---|---|---|
| 设计系统违规实例 | ≈2,632 | ≤20 |
| 字号字面量 / 种类 | 432 / 18 | ≤10 / 11（仅 token 文件） |
| 圆角字面量 / 半径档 | 142 / 13 | ≤10 / 5 |
| 白 alpha 种数 | 26 | ≤6 |
| 同屏模糊层 | 4 | ≤1 |
| <12sp 文本 | 79 | 0 |
| 每屏字号角色 | 最多 8 | ≤4 |
| 外部封面 T3 对比 | 4.60:1 | ≥5.5:1（11:1 守门 + T3=72%） |
| fontScale 1.3 | 布局崩 | 无裁切（截图矩阵） |
| 推入 → 可交互 | 540ms | ≤300ms |
| 首滚 P90 / jank（真机 release） | 待真机（模拟器 69ms / 8.96%） | ≤16.7ms / <1% |
| **VQI** | **5.5** | **9.2** |

---

## 6. 验证方法（可执行）

### 6.1 静态门禁（2026-12-25 回写：实际落地）
> 原方案设想 `android/tools/design_audit.py` 与 `MtTheme` / `MtText` 大规模改名；实际没有做改名，token 沿用 `Tokens` / `TypeScale` / `Radius` / `Motion` / `Space`，门禁拆成 `android/scripts/` 下两段（纯标准库、只读 `ui/*.kt`、退出码 0 = 通过）：

- `ui-audit.py`（token 级）：`fontSize = N.sp`、`Color(0x…)`、`RoundedCornerShape(N.dp)`、触控与动效（`tween` 必须走 `Motion.*` 且 ≤560ms）、玻璃边界 / 阴影边界等；基线预算 0，当前 PASS。
- `design-audit.py`（2026-12-25 新增）：
  1. **间距节奏**：`padding(...)` / `spacedBy(...)` 禁止直写 `12/20/28.dp`，必须走 `Space.S/M/L`（2–10dp 视觉微调保留字面量）；等值替换，不改像素。
  2. **空态**：每个 `EmptyHint(...)` 必须带 48dp `icon`；死胡同空态补 `actionText/onAction` 出路，顶部已有同一入口时不重复放按钮。
  3. **底栏避让**：`dockBottomInset` 只允许出现在底栏可见屏与叠在底栏上的浮层（`SearchOverlay` / `LibraryScreen` / `WallScreen`），且这些屏必须至少用一处（防 `RadioScreen` 底距回退）。
  4. **圆形按钮**：`CircleButton` size 白名单 `{36 二级页顶栏 / 38 一级页·浮层·行内（默认）/ 46 电台播放页两侧副操作 / 50 Dock 主圆钮}`，不允许 40 这类中间档回潮。
  5. **加载骨架**：`SkeletonBlock` 不得零调用；`ReaderScreen` 文字稿加载态必须走 `SkeletonBlock`。
  6. **原语唯一**：`EmptyHint / SkeletonBlock / PrimaryPill / CircleButton / MeSection / SettingGroupCard / SectionLabel / MeLibraryRow / QueueGroupLabel / CrumbBar` 在 `ui/` 下各只允许 1 份定义。
- 当前基线（2026-12-25）：两项均 PASS；`--json out/design-audit.json` 可存档（`out/` 不入库）。

### 6.2 视觉验收矩阵（截图 + 对比度 + 对比）
- **固定导航脚本**：`out/android-redesign-evidence/ui.ps1`（uiautomator 文本驱动，不写死坐标）→ 12 画面：墙（新/节目/单集/全部）、节目、单集、阅读器、播放器、电台墙、电台详情、设置、我的、搜索、Sheet。
- **三档设备条件**：360×640dp@1.0 / 360×640dp@1.3（fontScale）/ 412×915dp@1.0（真机或 `wm size`）。
- **检查**：① 像素 diff（阈值分级：token 级改动预期"大面积变化"，逐屏人工确认）；② 对比度脚本（`tokens-check.py` + 既有 `out/android-audit/contrast*.py` 口径）：正文 ≥4.5:1、大字 ≥3:1、通过率 100%；③ AGENTS.md 的双图对照六维评审（原型/样张 vs 实现截图，每屏输出保真度分）。
- **无障碍**：`uiautomator dump` 检查所有可点节点 bounds ≥48×48dp、有 `content-desc` 或文本；可用性冒烟：TalkBack 播报顺序。

### 6.3 性能验收
- **2026-12-24 真机批次回归（模拟器 debug，8 屏定稿落地后连续操作）**：封面墙 7 次滑动 → 进节目详情 2 次上滑 → 返回 → 我的 2 次上滑 → 设置 2 次上滑，合计 **439 帧，janky 14 (3.19%)，P50 5ms / P90 18ms / P95 22ms / P99 133ms，Missed Vsync 1**，与基线热滚（P90 18–20ms、janky 2.8–6.9%）持平无回退；原始输出 `out/android-dock2-evidence/gfxinfo-regression.txt`。
- 烟测（每批改完）：`dumpsys gfxinfo com.myt.cover reset` → 脚本 8 次 swipe → 读帧统计（本次已用）；`am start -W` ×3；`dumpsys meminfo`。
- 正式：真机 release + Baseline Profile 重生成 → `:macrobenchmark:connectedBenchmarkReleaseAndroidTest`（PerfBenchmark：cold/warm/hot、wallScroll、searchOpenClose、readerScroll、motionTransitions），如需加到电台墙/底栏展开用例。
- 静止态玻璃成本：Perfetto 或对比"开/关玻璃"停在墙上的 RenderThread 耗时。

### 6.4 正确性与稳定性
- `:app:testDebugUnitTest` 全量通过（数据层零改动，单测即回归）；`assembleDebug --offline` 通过；每项改动单独 commit、不 push。
- 冒烟脚本覆盖关键操作链（打开单集→阅读器→生词→播放→队列→下载→设置改外观→返回）保证无功能丢失。
- 所有变更限定在 `ui/` / `feature/ui/` / `MainActivity`（仅表现层管线）/ `ui/mt/`；`data/`、`player/`、`asr/`、`rust/` 零改动（可用 `git diff --stat` 验收）。

### 6.5 完成定义（DoD，每批）
1. design_audit 该批目标项归零；2. 单测绿；3. 三档截图无裁切/撞字；4. 对比度 100% 通过；5. gfxinfo 烟测不退化（P90 / jank 不高于基线 + 噪声）；6. 六维评审该屏 ≥9；7. 单 commit 可 revert。

---

## 7. 分期路线

| 期 | 内容 | 交付物 | 验收 | 估时 |
|---|---|---|---|---|
| **P0 止血与地基** | W1（浮层 inset、一层玻璃、顶栏 scrim、删全屏录制）+ `MtTheme` 骨架 + design_audit 脚本 | 4–6 commit | 撞字消失；静止层录制 ≤1；audit 基线入库 | 1.5–2 天 |
| **P1 色与字** | W2 色板 v2（含 11:1 守门、工具页墨色）+ W3 排版 v2（`MtText` + 11 角色 + 首屏迁移） | 4–6 commit | 对比度 100%；字号违规清零在 4 核心屏 | 2–3 天 |
| **P2 核心四屏** | 封面墙、播放器、阅读器、电台墙 → `MtScaffold`/`MtTile`/`MtChip`/`MtSheet` | 每屏 1–2 commit | 每屏六维 ≥9；VQI ≥8.6 | 2–3 天 |
| **P3 其余屏** | 节目/单集/设置/我的/发现/统计/本地文件/队列/收件箱/历史/下载/收藏/笔记/摘录/视频/插件卡/搜索/浮层 | 每屏 1 commit | 违规总量 ≤20；VQI ≥9.2 | 2–3 天 |
| **P4 固化** | W7 门禁（audit + 截图脚本 + 真机 macrobenchmark 基线）+ 文档 | 1–2 commit | 门禁红/绿可复现 | 0.5–1 天 |

**合计约 8–11 个工作日、~25–35 个独立 commit**，每步可回退、可暂停在任何一期的"完成态"。

---

## 8. 风险、反方意见与边界

1. **为什么不重写？** Compose 指标 94% skippable、Wall 的窗口桶/绘制期读 state 已经是正确做法；问题在设计系统与材质模型，不在框架。重写会拿稳定性换不确定性。
2. **为什么不用 Material3 主题？** 其默认颜色/形状/字阶与"颜色只来自封面"冲突，且会把 token 拉成第二套。只借 Compose 原语，不引入第二套主题。
3. **为什么不用图标库/字体包？** 违反"不增加资源"；系统 Serif/Mono 已可用（模拟器确认 NotoSerifCJK 存在），真机需核验一次。
4. **Serif 标题的争议**：若真机字形不理想，一键回退 `Sans ExtraBold`；层级仍靠字阶与字距成立。
5. **墨色工具页的争议**：若觉得"跳色"，可退化为"墨色 85% + 当前色 15%"的混色；由截图对比决定（先做 A 版，采一版即可，不做两个长期分支）。
6. **删顶栏模糊后"不够炫"**：克制换来的是内容清晰与真机 CPU 回落到 10ms 级；玻璃的高光与 bevel 仍在底栏/浮层出现，且更显眼。
7. **可维护性净收益**：约 2,600 处手调 → token；6 个大文件里纯样式代码可显著瘦身（预计 `ui/` 行数 −15%~−25%）；新增屏的默认路径变成"拼原语"。

---

## 9. 待决策项

- **路线 A（推荐）**：按 §7 全量实施，保留 cover-tint 身份 + 上述编辑排版与材质规则。
- **路线 B**：先出 8 屏静态视觉样张（HTML/图）确认观感，再排期实施。
- **路线 C**：只做 P0（止血 + 一层玻璃 + 底栏/顶栏），色板与排版下一轮。

---

## 附录 A：本次测量命令与原始数据（可复现）

```powershell
# 设备
adb -s emulator-5554 shell wm size / wm density ; getprop ro.build.version.release (15) ; ro.product.cpu? (见 §2.2)
adb -s emulator-5554 shell dumpsys package com.myt.cover | Select-String 'versionName|DEBUGGABLE'

# 冷启 ×3
1..3 | ForEach-Object { adb shell am force-stop com.myt.cover; adb shell am start -W -n com.myt.cover/.MainActivity }
adb logcat -d -s MtStartup | Select-Object -Last 14

# 封面墙滚动帧统计（reset → 4 上滑 + 3 下滑 → 读）
adb shell dumpsys gfxinfo com.myt.cover reset
adb shell input swipe 540 1300 540 500 260   # ×4，间隔 500ms
adb shell input swipe 540 500 540 1300 260   # ×3
adb shell dumpsys gfxinfo com.myt.cover

# 内存
adb shell dumpsys meminfo com.myt.cover

# 字体缩放 1.3 实验（测完已复位 1.0）
adb shell settings put system font_scale 1.3 ; am force-stop ; am start ; screencap
adb shell settings put system font_scale 1.0

# 静态审计（PowerShell 单行示例：字号字面量）
(Select-String -Path app/src/main/java/com/myt/cover/ui/*.kt -Pattern 'fontSize\s*=\s*[0-9.]+\s*\.sp' -AllMatches)
```

| 轮次 | 设置 | 帧数 | janky | P50 | P90 | P95 | P99 | Slow UI |
|---|---|---|---|---|---|---|---|---|
| 首滚（启动后） | 自动 | 134 | 12 (8.96%) | — | 69 | 85 | 97 | 12 |
| 热 1 | 自动 | 142 | 4 (2.82%) | 6 | 18 | 19 | 46 | 4 |
| 热 2 | 自动 | 101 | 3 (2.97%) | 6 | 19 | 21 | 48 | 3 |
| 热 1 | 关闭 | 116 | 8 (6.90%) | 17 | 18 | 34 | 69 | 8 |
| 热 2 | 关闭 | 112 | 7 (6.25%) | 6 | 20 | 48 | 73 | 7 |
| 重启后 1 | 关闭 | 109 | 7 (6.42%) | 17 | 22 | 29 | 65 | 7 |
| 重启后 2 | 关闭 | 112 | 7 (6.25%) | 17 | 19 | 48 | 57 | 7 |

> 注：测量结束后已把「玻璃材质」复位为「自动」、字体缩放复位 1.0。

## 附录 B：证据文件清单（`out/android-redesign-evidence/`）

- 截图：`home.png`、`wall-now.png`、`wall-programs.png`、`show.png`、`episode.png`、`reader.png`、`settings.png`、`me2.png`、`radio-wall.png`、`radio-now.png`、`wall-font13.png`、`wall-glassauto.png`、`wall-glassoff.png`
- 脚本：`ui.ps1`（uiautomator 文本驱动点击/列节点）、`tokens-check.py`（主色 OKLCH 分布 + T1–T4 对比度复算）、`tint-lum.py`（种子 `c1` 亮度/对比分布）
- UI dump：`ui-*.xml`（各画面文本与 bounds，撞字/裁切证据）

