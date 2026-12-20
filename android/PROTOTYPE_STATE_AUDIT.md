# Android 对齐手机原型：状态与交互审计

对照对象：`D:\MyTranscript\prototypes\cover-tint-2026`
（`CONTRACT.md`、`app.js` 的 `FRAMES` / `S` 默认值 / `delegate()`、`data.js` 的 `SEARCH_TABS` / 设置分组数据）。

## 为什么之前漏掉「底栏展开态」

逐页截图只能覆盖「路由 × 默认状态」。原型里有大量**只在交互后出现的状态**：
底栏 `dock=compact|tabs`、长按菜单 `dockMenu`、面板 `sheet2`、句子长按 `lineMenu`、
队列/收件箱的空态与非空态、搜索初始态与有结果态。只看页面默认渲染，这些分支永远不会进入视野。

## 可复用的全量排查法

1. **状态维度清单**（从 `app.js` 的 `S` 默认值 + `FRAMES` 提取）
   - 路由：`route` 全部取值（含 `search`、`queue`、`inbox`、`bookmarks`、`notes`、`favorites`、`history`、`local`、`station`、`live` 等）。
   - 每个路由上可变的 UI 状态：`dock`、`dockMenu`、`seg/wseg/rseg/libChip/libView`、`setPane`、`sheet2`、`chart`、`rdTab`、`pcs`、`lineMenu`、`scope`、`q`、`epFilter`、`stDay`。
   - 每个状态的全部取值（例如 `SEARCH_TABS` 5 个、`SET_PANES` 11 组、`FRAMES` 32 帧），不只测默认值。
2. **挂点清单**（从 `app.js` / `CONTRACT.md` 提取全部 `data-*`）
   - 每个挂点记录：触发手势（点击 / 长按 460ms / 450ms / 拖拽 / 双指）、状态变化、DOM/视觉反射（`.on`、`data-state`、行数、文案、toast）。
   - Android 侧逐条标注：`已实现 / 部分 / 缺失 / 刻意不做`，并附代码位置与真机验收用例。
3. **交互态专项**（截图最容易漏的）
   - 按下反馈、长按菜单外的点击吞没、菜单进入动效与行级步进、返回键与来源页、空态/错误态/加载态、长文本截断、触摸目标 ≥32dp。
   - 跨页入口：封面即入口、胶囊/播放器/阅读页互跳、底栏当前屏高亮与再点收起。
4. **假入口与死代码扫描**
   - 搜 `cleanClick {}`、`onClick = {}`、`TODO`、没有 `onClick` 的视觉按钮、定义了但没人调用的 ViewModel 方法。
5. **自动化验收**
   - UIAutomator dump + 截图脚本按「状态矩阵」逐条跑：断言关键文本/节点出现或消失、点击后状态增量、`[data-stub]` 对应的假按钮为 0。
   - Compose 单测覆盖纯状态逻辑（toggleDock/搜索 scope 过滤/队列增删排序/最近搜索去重）。
   - 每条修复后用真机按键序列回归，并在提交说明里列出对应的原型挂点。

## 本轮已核实的缺口（按优先级）

| # | 原型要求 | Android 现状（已核实） | 严重度 |
|---|---|---|---|
| 1 | 任意可点元素按下 `.is-press`：scale .96（卡片/墙格 .985）+ brightness 1.14，布局零位移（CONTRACT §2.6） | `cleanClick` / `cleanCombinedClick` 均为 `indication = null`，无按压缩放或提亮；`CircleButton` 直接 `clickable(indication=null)`；全工程没有按压反馈实现（67 处 cleanClick 调用） | High |
| 2 | 长按底栏弹出 `#dockMenu`：菜单外任意点击**只收起菜单并吞掉该次点击**；260ms `dmIn` 上浮+缩放入场、行级 24ms 步进（CONTRACT §2.1/§4） | `AppDock` 里菜单只是 Column 内的普通子项，没有全屏透明遮罩吞点击；无入场动画/步进/触感反馈（`Overlays.kt` 468–709） | High |
| 3 | 封面即入口：单集页封面 → 节目页；节目页封面 → 最新一集（CONTRACT §2.6 明确注明 `.mp-epart` 真机当时无挂点、搬应用时同批补） | `EpisodeScreen.kt:86`、`ShowScreen.kt:134` 的 `CoverImage` 均无可点修饰符 | High |
| 4 | 搜索初始态：5 个作用域 chip（全部/节目/单集/文字稿/文字稿库）、最近搜索（可点重搜、逐条 × 删除）、有结果态分组；点底栏搜索 tab 时底栏保持并高亮搜索 | `Overlays.kt:711` `SearchOverlay` 只有输入框 + 单集/节目/主播列表；无作用域、无最近搜索、空查询直接显示全部节目；`MainActivity` 全屏渲染时底栏不可见 | High |
| 5 | 队列：单集 `data-queue-episode` 加入队列、播放页 `queue` 进队列页、支持移除与重排（CONTRACT §2.3/§2.4/§2.6） | 全工程无队列状态与增删改；`PlayerScreen.kt:478` 的「队列」面板只是当前节目的全部单集列表，点击即切集 | High |
| 6 | 阅读页 5 个标签：文字稿 / 笔记 / 标注 / 生词 / 系列（CONTRACT §2.5） | `ReaderScreen.kt` 没有标签栏，也没有笔记/书签/生词/系列面板；全工程无 bookmark/vocab 相关实现（仅有摘录本与精听笔记） | High |
| 7 | 视频页文字稿长按 450ms 弹句卡（复制/笔记/书签/朗读/跳句）（CONTRACT §2.5） | `VideoScreen.kt` 无 `combinedClickable` / 长按句卡（阅读页已有） | Medium |
| 8 | 收件箱 `route=inbox`：新单集进收件箱，可标已读/移除（CONTRACT §2.6） | 无收件箱状态与页面（grep 无 inbox 业务实现） | Medium |
| 9 | 设置 11 组（播放/文字稿/外观/模块开关/本地模型/自动刷新/订阅/AI/插件/数据/关于），外观含底栏形态；搜索零命中空态 | 设置列表为 9 行（play/reader/theme/asr/subs/data/plugin/ads/about），无「模块开关」「自动刷新」分组，无底栏形态开关；其余功能以独立分组承载，需确认哪些是产品差异 | Medium |
| 10 | 电台是顶层 tab：页面是电台封面墙、无返回箭头 | 已知遗留：`RadioScreen` 仍是带 `CrumbBar` 返回箭头的列表页 | Medium |
| 11 | 播放页底部芯片 8 枚：倍速 / 睡眠 / 章节 / 队列 / 翻译 / 下载 / 分享 / 收藏（CONTRACT §2.4） | `PlayerScreen.kt:317–345` 仅 5 枚（倍速 / 睡眠 / 章节 / 队列 / 译文）；下载、分享、收藏只在「更多」面板里，没有芯片 | Medium |
| 12 | 底栏长按菜单不重复当前屏已有入口 | 需对照当前屏逐项核验（例如已在电台页时「电台」菜单仍含播客库/统计/下载/学习卡片，当前屏无重复但播客库按钮语义需确认） | Low |

## 待核验（线索，尚未下结论）

- 墙格按压 scale 应为 .985（`screens.css:1310`），与普通按钮 .96 区分。
- 菜单入场 `dmIn` 260ms 及首帧更低（`motion-check.mjs` 有中间帧断言）。
- 播放页 8 个芯片：`PlayerScreen` 是否有「翻译/下载/分享/收藏」全部动作及图标顺序；`more` 面板入口是否与原型一致。
- 发现页/排行榜（`data-chart-*`）、全部功能面板（`data-mobile-more`）、主题外观/全部功能入口是否在 Android 有等价页面。
- 空态/错误态/横向溢出/触摸目标 ≥32dp 可脚本化为 UIAutomator 断言。