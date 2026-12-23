> **历史，非规范。逐轮排查日志；现行有效结论与可复用排查法见 `android/ALIGNMENT.md`。**

# Android 对齐手机原型：状态与交互审计

对照对象：`D:\MyTranscript\prototypes\cover-tint-2026`
（`CONTRACT.md`、`app.js` 的 `FRAMES` / `S` 默认值 / `delegate()`、`data.js` 的 `SEARCH_TABS` / 设置分组数据）。

## 当前有效结论（2026-12-22）

> 本文按时间倒序/顺序保留历史收尾日志；下方旧条目中已被后续实现取代的口径**不再代表现状**，以本摘要为准：

- **在线 LLM / Gemini**：已落地 `data/AiGemini.kt` + `data/AiSecretStore.kt`（Key 加密、密码掩码、测试连接、AI 广告扫描 / 章节 / 本集问答 / 查词释义），并有 `scripts/ai-success.ps1` 回环 mock 30 项断言（见「收尾记录 · 十二」）。
- **外部插件包**：已落地 `data/PluginManifest.kt` 声明式清单（`.json`/`.zip` 校验、能力白名单、启停/移除）；仅登记清单与能力展示，**不执行第三方脚本**（见「收尾记录 · 十」）。
- **云同步 / 数据管理**：已落地 `data/WebDav.kt` + `data/WebDavSecretStore.kt`、自动备份（保留 7 份）、CSV/Markdown 导出；`scripts/webdav-sync.ps1` 回环 mock 18 项断言（见「收尾记录 · 十 / 十一」）。
- **明文网络策略**：现行主清单 `usesCleartextTraffic="true"` 且 `network_security_config.xml` 全局 `cleartextTrafficPermitted="true"`（公共 HTTP 电台可用，debug/release 一致）；凭据类请求（Gemini / WebDAV）在 `NetRoute` 中按 `NetKind.CREDENTIAL` 强制 HTTPS（2026-12-22 安全修复）。旧日志里「release `usesCleartextTraffic=false` / 仅 debug 放行回环」已失效。
- **测试口径**：2026-12-22 实测 `:app:testDebugUnitTest` 全工程 **487 条 / 69 suites / failures=0**；历史日志中的 120/166 等数字是当时快照。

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

## 核验结论（原线索，已逐项下结论）

- 墙格按压 scale .985：`WallScreen.kt` / `RadioScreen.kt` 墙格均使用 `cleanClick(pressScale = 0.985f)`，普通按钮 .96；`press-regression.ps1` 实测亮度比：wall-tile 1.094、radio-tile 1.043 PASS。
- 菜单入场 260ms：`Overlays.kt` DockMenu 使用 260ms 上浮+缩放+行级步进，已由 `menu-anim-mid.png` / `menu-anim-end.png` 中间帧与最终帧验证。
- 播放页 8 个芯片：`9605aad` 已补齐倍速/睡眠/章节/队列/译文/下载/分享/收藏，横向可滚动；`press-regression.ps1` player-chip 1.059 PASS。
- 发现页/排行榜/全部功能面板：`0c3fe26` 已实现 `DiscoverScreen.kt` + 全部功能面板 + 11 组设置深链；后续已接入真实 Apple Podcasts 公开 RSS 榜（22 地区 / 11 分类，心理取 Health & Fitness 1512 并标注；lookup 取 feedUrl 后订阅，远端封面带 LRU 缓存），发现页本地目录榜保留为“按集数”横滑。
- 空态/错误态与触摸目标脚本化：`state-matrix.ps1` 覆盖 17 项状态断言；`press-regression.ps1` 覆盖 9 个按压状态（含成对截图与亮度比报告）；`empty-error-states.ps1` 覆盖搜索无结果、队列/摘录/下载空态、Debug 强制错误页与重试恢复 6 项，实测 `pass=6 fail=0`。

## 修复进展（2026-12-20）

已逐项单独提交（不 push）：

| # | 状态 | 提交 / 说明 |
|---|---|---|
| 1 | 已修 | `d40449d` 按压 scale + `850cabc` 按压 brightness：API 31+ 叠 ColorMatrix/RenderEffect 亮度 1.14，实测墙格区域亮度 100.66→114.24 |
| 2 | 已修 | `8494e2f`：底栏菜单全屏透明 scrim 吞外点、260ms 上浮缩放入场、行级 22ms 步进、长按触感 |
| 3 | 已修 | `db24cb1`：节目页封面 → 最新一集，单集页封面 → 节目页 |
| 4 | 已修 | `ddd2485`：搜索 5 作用域、最近搜索可重搜/删除、试试搜索、底栏在搜索页之上保持可见并高亮 |
| 5 | 已修 | `74c01e5`：持久化播放队列（加入/移除/重排/清空），新增队列页，单集页「加入队列/已在队列」，我的页与播放页队列面板可进队列页 |
| 6 | 已修 | `1e4cdfb`：阅读页 5 标签；`7bb3f50`：查词模式点英文单词弹查词卡（词形提示/出处/可编辑释义/加入生词本），生词 tab 展示并按集记录学习/已掌握状态与移除，释义不编造 |
| 7 | 已修（与 #6 同批） | `933d712`：新增通用句子长按卡（复制/记一条笔记/加为书签/从这一句朗读/跳到这一句），阅读页长按由「复读 3 遍」改为弹句卡，视频页字幕同步接入 |
| 8 | 已修 | `3bbc43c`：新增收件箱页，汇总订阅节目最新一集，支持未读计数、标已读/未读、移除、进单集页；我的页快捷入口可进 |
| 11 | 已修 | `9605aad`：播放页 8 枚芯片，横向可滚动 62dp 最小宽，补齐下载（真实开始下载/已下载/下载中）、分享、收藏（已收藏高亮） |
| 9 | 已修 | `64c4619`：设置 11 组顺序对齐（播放/文字稿与字幕/外观/模块开关/本地模型/自动刷新/订阅与 RSS/AI 接口/插件/数据管理/关于）；模块开关真实门控文字稿/笔记书签/学习卡片/统计入口；自动刷新真实控制外部 RSS 间隔/收件箱范围/自动下载；外观新增底栏形态切换；未接入项明确标注不提供假开关 |
| 10 | 已修 | `281cfd3`：电台改为顶层封面墙（无返回箭头，自绘标题+我的/设置圆钮，分类 chips，3 列封面瓦片+每第 5 个跨 2 列宽格，live 薄荷环+音柱），点瓦片弹电台详情；截图 `out/mobile/radio-wall2.png`、`ui-radio-sheet.xml` |
| 12 | 已修 | `19b7dce`：浏览菜单移除与底栏重复的电台并补队列/收件箱；播放菜单补加入/移出队列；搜索菜单移除当前屏搜索与电台，改为清空最近搜索/收件箱/队列/下载管理；模块开关同步隐藏统计/卡片入口 |

待补验证：真机 60fps 逐帧复核（模拟器 gfxinfo 已建立基线）；其余全页面按压回归与 60fps 逐帧复核见下方 2026-12-20 收尾记录。

## 收尾记录（2026-12-20 晚）

- `7bb3f50` 生词查词与生词本（阅读页查词模式 + 词形提示/出处/可编辑释义 + 生词 tab 学习/已掌握切换与移除）。
- `850cabc` 按压亮度 1.14（API 31+ RenderEffect；无按压时不常驻离屏层；实测亮度比 1.135×）。
- `281cfd3` 电台顶层封面墙，加载完成后显示“24 个台 · 直播”和 3 列瓦片，点瓦片打开电台详情（收听直播/收藏）。
- `19b7dce` 底栏长按菜单逐屏去重并接入队列/收件箱/清空最近搜索。
- `64c4619` 设置 11 组对齐 + 模块开关/自动刷新/底栏形态真实行为。
- `88ea4e0` 新增 `android/scripts/state-matrix.ps1`：12 项状态矩阵 UIAutomator 断言，实测 `pass=12 fail=0`（封面墙、设置 11 组滚动、展开三段底栏、电台墙、浏览菜单去重、搜索 5 作用域、搜索菜单去重、我的快捷入口、队列页、收件箱页）。
- 60fps 连续操作抽查：`screenrecord --time-limit 10` 录制滚动/展开底栏/搜索/长按菜单/我的面板，`out/mobile/ops-60fps.mp4` 共 91 帧，活跃帧中位间隔 16.7ms；长间隔出现在脚本停顿和静态画面未产生新帧的区间，未观察到连续动画期间的异常掉帧（该统计不等同于逐帧人工复核）。
- `e4934f3` 新增 `android/scripts/press-regression.ps1`：`motionevent DOWN` → 截屏 → `CANCEL`，覆盖 wall-tile / dock-tab / radio-tile / episode-action / episode-chip / player-chip / reader-chip / search-scope / settings-row 九态，输出 `out/mobile/press/report.txt` 与成对截图；8 项中心亮度比 1.034–1.094 PASS，白底主按钮 episode-action 亮度饱和（1.011，CHECK），截图确认按下缩放生效。
- `0c3fe26` 发现页（`DiscoverScreen.kt`）+ 排行榜面板 + 我的「全部功能」面板 + 11 组设置深链；底栏浏览/电台/搜索菜单新增发现/排行榜；`state-matrix.ps1` 扩至 17 项断言并实测 `pass=17 fail=0`。
- 60fps `screenrecord` / `gfxinfo` 复核：`ops-60fps-v3.mp4` 16s/96 帧、中位间隔 17ms、p95 333ms（MuMu 模拟器出帧不稳定，前几秒可能无帧），ffmpeg contact sheet 逐帧核对无空白帧/花屏/层级错乱；连续操作后 `dumpsys gfxinfo com.myt.cover`：Total 133、Janky 27（20.30%）、90th 117ms、95th 150ms、High input latency 128、Slow UI thread 27、Slow bitmap uploads 0、Slow issue draw commands 1。此为模拟器软件渲染基线，后续若要压 jank 需再做真机或渲染管线优化对比。

## 收尾记录（2026-12-20 晚 · 二）

- Apple Podcasts 真实公开榜：新增 `data/ChartRepository.kt` 与 `ChartParsingTest.kt`（4 项 JVM 单测），22 地区 / 11 分类（科技 1318、设计 1402、心理→Health & Fitness 1512、历史 1487、犯罪 1488、商业 1321、科学 1533、音乐 1310、社会 1324、喜剧 1303），`ChartSheet` 自动加载、刷新、加载中/错误重试/空态、远端封面 `produceState` + LRU，订阅走 lookup `feedUrl` → 现有外部 RSS 订阅流水线；`state-matrix.ps1` 的 `discover-chart` 等待真实 `The Daily` 并断言入口/地区/分类，17 项实测 `pass=17 fail=0`。
- 空态/错误态自动化：新增 `android/scripts/empty-error-states.ps1`，覆盖 `search-no-results / queue-empty / excerpts-empty / downloads-empty / error-screen / error-retry-recovers`；`AppViewModel.debugForceError` + Debug Intent extra 仅调试构建可用；实测 `pass=6 fail=0`。
- 性能基线脚本：新增 `android/scripts/perf-gfxinfo.ps1`，分别重置并统计 `wall-scroll / search-open-close / dock-expand / settings-scroll` 的 frames / janky / 百分位 / inputLatency / slowUi / missedVsync / slowDraw，输出 `out/mobile/perf/gfxinfo-report.txt`。
- 封面墙平移优化试验：`WallScreen` 可见范围改 `derivedStateOf` 格桶、格桶内单元格静态定位，整面墙平移只更新单层 `graphicsLayer` translation；`CommonUi` 按压缩放/提亮层改为仅在按下或动画未归位时挂载（未按下不常驻 RenderNode）。`press-regression.ps1` 复跑 9 项全部 PASS（1.031–1.135）；最新 perf：wall 19 帧 / janky 6（31.58%）/ p50 113ms / slowUi 6、search 23 帧 / 1（4.35%）、dock 21 帧 / 2（9.52%）、settings 128 帧 / 0（0.00%）。janky 帧较初测 8–11/19 下降，但 p50 仍 >100ms，判断瓶颈在 MuMu 软件渲染绘制整屏位图瓦片，真机 60fps 待实测。
- 文档同步：本页与 `android/README.md` 上述条目更新；`state-matrix=17/17`、`empty-error=6/6`、`press=9/9` 全部在最终代码上复跑通过。

## 收尾记录（2026-12-20 晚 · 三）

- 订阅状态持久化：`ChartParsing.encodeFeedMap/decodeFeedMap` + `PrefsStore.chartFeedMap`（`chart_feeds`）保存 `appleId → 规范化 feedUrl`；`AppViewModel` 启动时载入映射，榜单订阅 lookup 后立即落盘。MuMu 实测：美国总榜第 1 行 The Daily 点击订阅 → 按钮变「已订阅」、`myt_cover_prefs.xml` 出现 `external_feeds` / `chart_feeds`；force-stop 重启（且模拟器冷重启后）再开排行榜仍显示「已订阅」。
- 榜单离线缓存：新增纯逻辑 `ChartCache`（`chart-json` 原子写盘、网络失败/空响应回退缓存、坏缓存忽略），`ChartRepository` 接入 JSON 缓存与封面磁盘缓存（`chart-art`，上限 300 张按时间清理，内存 LRU 16MB）。`ChartParsingTest` 增至 7 项（缓存/映射编解码、离线回退/坏档），JVM 全部 104 项单测通过（failures=0）。MuMu 实测线上打开榜单后 `cache/chart-cache/chart-json/us-top.json` 与 `chart-art/*.img` 落盘；在系统快捷设置打开飞行模式后点「刷新」，等待后榜单仍显示 The Daily 及封面列表且无错误态，随后已关闭飞行模式恢复网络。
- 最终回归：安装包含缓存/持久化的 APK 后 `state-matrix.ps1` `pass=17 fail=0`、`empty-error-states.ps1` `pass=6 fail=0`、`press-regression.ps1` 9 项全部 PASS（亮度比 1.031–1.135）；`ChartParsingTest` 7 项、全工程 JVM 104 项单测 failures=0。

## 收尾记录（2026-12-20 晚 · 四）

- **悬浮字幕（`bc1f217`）**：原型 `modfloat` 模块开关与插件页「悬浮字幕 内置 · 已启用」不再写成“暂未提供”。新增 `subtitle/FloatingSubtitleBus.kt` + `FloatingSubtitleService.kt`（前台 `specialUse` 服务 + `TYPE_APPLICATION_OVERLAY` 悬浮窗，`SYSTEM_ALERT_WINDOW` 权限）、`res/drawable/ic_stat_subtitle.xml`；`FloatingSubtitleText` 按当前播放秒数选句并生成英/中/时间三段，`AppViewModel` 500ms tick 更新，`moduleFloat` 落盘，启动时若权限与文字稿模块满足自动恢复，文字稿关闭时一并关闭。设置 → 模块开关与 设置 → 插件 均为真实 ToggleRow，未授权时拉起 `ACTION_MANAGE_OVERLAY_PERMISSION`，授权返回后开启；关闭立即 `stopService` 并移除窗口。
  - MuMu 实测：开启后悬浮窗覆盖桌面，英文 + 中文译文 + 时间区间排版正常；拖动从底部移到屏幕中部；播放后字幕从 `0:00–0:08` 推进到 `0:09–0:18`；force-stop 重启后服务自动恢复；关闭后服务与窗口消失且 `module_float=false`。截图 `out/mobile/float-enabled.png`、`float-home.png`、`float-drag.png`、`float-playing2.png`。
  - `FloatingSubtitleTextTest` 3 项 JVM 单测覆盖边界选句、双语开关、时间格式。
- **代理与镜像（`8fddd6a`）**：新增 `data/NetRoute.kt`（`NetMode` + `NetRouteRules` 纯规则 + `NetRoute` 统一连接出口），接入 Apple 榜单/封面、RSS 与章节、电台目录、在线文字稿；`PrefsStore` 新增 `net_mode` / `mirror_base`；设置 → 订阅与 RSS 新增「网络 → 代理与镜像」入口与独立面板：直连 / 走系统代理 / 自建镜像、镜像网关输入与保存校验、当前路由回显。原型提示为“代理只影响抓取 RSS 与封面，文字稿读的是本站镜像”；Android 无本站镜像服务器，落地为三种路由影响榜单/RSS/电台/封面/在线文字稿，音频下载与离线模型保持系统网络，并在面板中明示。
  - 自建镜像规则：`{url}` 占位符替换为 URL 编码原地址；以 `?url=` / `=` 结尾直接拼编码地址；否则作为路径前缀 `base/原地址`；未配置有效地址时点击自建镜像仅 toast 不切换。
  - 实测：未配置点击被拒；切「走系统代理」落盘 `net_mode=system` 且路由文案更新；切回直连；输入 `https://mirror.example.com` 保存后自动启用并落盘 `net_mode=mirror` / `mirror_base=...`；最后恢复直连。`NetRouteTest` 5 项 JVM 单测（含本地 `ServerSocket` 回环网关真实改写请求）通过；`android/scripts/floating-proxy.ps1` 16 项自动化断言 `pass=16 fail=0`，截图 `out/mobile/proxy-sheet.png`。
- **最终回归**：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 112 项 failures=0；`state-matrix.ps1` 17/17、`empty-error-states.ps1` 6/6、`press-regression.ps1` 9/9、`floating-proxy.ps1` 16/16。
- **仍未完成**：真机 60fps 逐帧复核（当前只有 MuMu 软件渲染基线，真机不可用；封面墙 p50 113ms 瓶颈判断为模拟器渲染）；其余逐屏视觉细节按双图六维巡检继续滚动处理。

## 收尾记录（2026-12-20 晚 · 五）

- **播客库固定形态（wall / grid / list）**：对照原型 `libraryScreen` 与 CONTRACT §2.1，发现 Android 只有封面墙、长按浏览菜单缺「网格视图 / 列表视图」且首次安装 `subscriptions` 为空（详情库/收件箱无默认订阅，与原型默认 6 个订阅不符）。
  - 新增纯逻辑 `data/LibraryRules.kt`：视图/筛选 chip 归一化、默认 6 个订阅（hwmym / 99pi / daily / office / hidden / prag）、按订阅与 chip（全部 / 最近更新 / 有未读 / 按分类中文 Collator 排序）过滤及节目名/主播大小写不敏感搜索；新增 `LibraryRulesTest.kt` 3 项 JVM 单测。
  - `PrefsStore` 新增 `lib_view`（默认 wall）与 `lib_chip`（默认 all）；`AppViewModel` 首次加载若从未落过 `subscriptions` 则写入原型默认 6 个订阅（之后用户取消全部不会被覆盖），新增 `libraryView / libraryChip / libraryQuery / libraryAddSheetOpen` 状态与 `selectLibraryView / toggleLibraryView / selectLibraryChip / updateLibraryQuery / openLibraryAddSheet / closeLibraryAddSheet / showCoverWall`；`goHome()` 保留当前库形态，只有菜单「封面墙」/全部功能「首页」/返回键回封面墙。
  - 新增 `ui/LibraryScreen.kt`：标题「播客」+「N 个订阅」、右上切换网格/列表与「＋」、搜索框（含清除钮）、4 个 `FilterChip`、2 列网格（封面 + 未读角标 + 集数 · 频率）与列表行（48dp 封面 + 集数 · 频率 + 箭头）；切换筛选/搜索自动回到顶部；「＋」添加订阅浮层（RSS/Atom 输入 + 订阅、OPML 导入跳设置、The Daily / Hidden Brain 推荐），浮层打开时隐藏底栏且非法地址留在浮层并 toast。`WallScreen` 在 `libraryView != wall` 时路由到 `LibraryScreen`。
  - 底栏浏览菜单与全部功能面板接入三种形态并显示「当前」；`MainActivity` 返回键在库网格/列表时先回封面墙。实测：默认 6 个订阅；按分类列表顺序 科技（How We Made Your Mother、The Pragmatic Engineer）→ 设计（99% Invisible）→ 喜剧（Office Ladies）→ 心理（Hidden Brain）→ 新闻（The Daily）；搜索 `hidden` 只剩 Hidden Brain、`pragmatic` +「有未读」显示「没有匹配的播客。」；进节目详情/切电台再切回仍为列表；添加订阅非法地址 toast 且不落盘；重启后 `lib_view` / `lib_chip` 恢复。
  - 新增 `android/scripts/library-view.ps1` 29 项自动化断言，在最终 APK 上 `pass=29 fail=0`；截图 `out/mobile/lib-grid.png`、`lib-list2.png`、`lib-addsheet.png`、`lib-toast.png`。全工程 JVM 单测升至 115 项（22 suites，failures=0）；回归 `library-view=29/29`、`state-matrix=17/17`、`empty-error=6/6`、`press=9/9`、`floating-proxy=16/16`。同时修正 README / AUDIT 中 `NetRouteTest` 数量笔误（4 → 5）。
- **仍未完成**：真机 60fps 逐帧复核（无真机，MuMu 为软件渲染基线）；其余逐屏视觉/交互细节继续按双图六维巡检滚动处理。
## 收尾记录（2026-12-20 晚 · 六）

- **菜单与插件挂点补齐（`dd1e97e`）**：播放页底栏长按菜单新增「分享这一集」与直播态「分享电台」（系统分享 Chooser）；电台底栏长按菜单「播客库」改走 `selectLibraryView("grid")` 强制把 `lib_view` 落为 `grid`，对齐原型 `dockMenuAct('library')`；设置 → 插件新增「文字稿库 / 内置 · 已启用」真实入口行，点击关闭面板并打开当前集的文字稿阅读页。新增 `android/scripts/polish-menus.ps1` 13 项自动化断言（含分享 Chooser、菜单返回恢复、先切列表再从电台菜单进播客库强制回网格并落盘、插件行与阅读页标签），实测 `pass=13 fail=0`；截图 `out/mobile/polish-player-menu.png`、`polish-share-chooser.png`、`polish-plugin-pane.png`、`polish-plugin-reader.png`、`polish-radio-menu.png`。
- **电台封面墙改为可捏合无限墙，播客墙同步镜头几何与密度（`f06aa23`）**：
  - 对照原型 `app.js` 的 `geo()` / `zoomAbout()` / `WALL_COLS` / `densityOf` 与 `screens.css` 的 `.wall-cells[data-density]` 段，新增 `data/WallRules.kt`：6 档镜头 `8/6/5/4/3/2`、拼贴块固定 `BLOCK_COLS=4`（`cell=(W-3gap)/4*(4/cols)`，缝不随镜头缩放）、密度阈值 `<=74dp Tiny` / `>=118dp Big` / 其余 `Mid`、锚点缩放守恒公式、互质步长与电台内容索引；`WallRulesTest.kt` 5 项 JVM 单测。
  - 修复两处真实问题：① 新电台墙在 `stations` 为空且加载中时访问空列表会崩溃退桌面，改为先判空显示「正在加载电台目录…」或 `EmptyHint`；② 旧播客墙/新电台墙用 `activeCols` 当拼贴块宽，6 栏时只铺到屏幕左侧 4 列，改为统一按 `BLOCK_COLS=4` 取块索引与起始列。
  - `RadioScreen.kt` 移除 `LazyVerticalGrid` 与底部队列条，改为自绘无限 2D 墙：`ROWS` 4 格拼贴块在行/列上无限重复，`pointerInput` 在 `PointerEventPass.Initial` 处理单指平移与双指缩放，松手按手势中心用 `anchoredOffset` 保持锚点并吸附到 6 档；共享 `wall_cols` 落盘。格子按密度分级：Tiny 只留居中缩写、当前台为 2dp 内描边 + 右下音柱；Mid 单格只留左下圆形电台徽标、2 格宽显示台名；Big 显示 34dp 徽标、两行台名与一行频道格式（由 tags 或「24 小时网络直播」生成，不伪造节目单）。每格仍画 5 圈同心声波细线与品牌色渐变。
  - `WallScreen.kt` 接入 `WallRules.cellPx/pitchPx` 与 4 格块索引，删除缩放后强制回首页 hero 的重置；捏合时记录手势质心、松手按 `anchoredOffset` 保持锚点再 `applyWallCols`。播客墙同步密度分级：Tiny 不再渲染编辑卡、封面角标/音柱隐藏，hero 进入紧凑态（按原型 CSS 隐藏 title/show/play，只留「继续收听 / 全部」与进度行）；Mid 保持分类/节目名/时长；Big 编辑卡放大并增加最新一集标题（3 行节目名 + 2 行集名 + 时长）、封面角标放大。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 120 项 / 23 suites / failures=0；MuMu 实测 4 栏 Mid（2 宽格带台名）、6 栏 Tiny 铺满、2 栏 Big（两行台名 + 格式行），以及 `sendevent /dev/input/event4` 注入双指捏合使 `wall_cols` 由 2 落盘为 5 且锚点内容不跳回首页；播客墙实测 8 栏纯封面、2 栏 Big 编辑卡含最新集标题与时长。截图 `out/mobile/radio-wall-v2-4cols.png`、`radio-wall-v2-6cols-fixed.png`、`radio-wall-v2-2cols.png`、`radio-pinch-after.png`、`wall-podcast-8cols-density.png`、`wall-podcast-2cols-density.png`。
- **最终回归**：`polish-menus=13/13`、`library-view=29/29`、`state-matrix=17/17`、`empty-error=6/6`、`press=9/9`（亮度比 1.03–1.13）、`floating-proxy=16/16`。运行 `press-regression.ps1` 前需 `pm grant com.myt.cover android.permission.POST_NOTIFICATIONS`（`pm clear` 会收回该运行时权限并弹系统通知授权框）。
- **仍未完成（已过期，见顶部「当前有效结论」）**：真机 60fps 逐帧复核（无真机，MuMu 为软件渲染基线，封面墙 p50 113ms / janky 31.58%）；其余逐屏视觉/交互细节继续按双图六维巡检滚动处理；~~在线 LLM/Gemini、外部插件包加载、云同步仍为文档明确限制~~（均已落地：Gemini 见「十二」、外部插件清单见「十」、WebDAV 见「十/十一」）；电台 Big 档「正在播的那档」暂用频道 tags/固定文案，`RadioStation` 尚无真实节目单字段。

## 收尾记录（2026-12-20 晚 · 七）

- **真实收听日志（`ListenLog`）与我的/历史/统计页对齐**：
  - 原型 `meScreen` 的「本月收听」月卡（小时/分、7 天柱、听完的集/连续天数/读过文字稿）与 `historyScreen`（收听历史）在 Android 原先缺失，`statsScreen` 也只按每集当前进度估算累计值。
  - 新增 `playback/ListenLog.kt`：`ListenDay(date,totalMs,showMs)` / `LastPlayed` / `ListenDayBar` / `ListenOverview` 不可变数据；`ListenLog.recordPlay` 按传入 now 落当天桶、按节目拆分真实播放毫秒并在进度进入最后 15 秒时记录听完时间（只记一次），`recordRead` 记录打开文字稿时间；`ListenLogRules` 提供最近 7 天柱（真实星期标签/今天标记）、连续天数（从今天或昨天倒推）、本月完听/读过数、本月节目榜（Top 5）与收听历史（倒序、过滤不足 5 秒）；`ListenLogCodec` JSON 编解码并容错坏档。`ListenLogTest.kt` 覆盖累计、跨月计数、周柱标签、连续天数、月榜、历史过滤、编解码坏档共 7 项 JVM 单测。
  - `PrefsStore.listenLogJson` 持久化 `listen_log`；`AppViewModel.tickListenLog()` 在 500ms 循环里按 `SystemClock.elapsedRealtime()` 墙钟增量计入（只在 connected + isPlaying + 非直播单集时累计，上限 1.2s/次防切后台跳变），`persistListenLog()` 随进度保存（5 秒节流 / 暂停 / onCleared）落盘，清空收听进度时同步清空日志并重置 `lastListenTickAt`；`openReader()` 记录读过文字稿；新增 `listenOverview()`/`listenHistory()`/`openHistory()` 与 `Screen.History`。真实播放实测落盘 `{"days":{"2026-12-20":{"total":...,"shows":{"hwmym":...}}},"last":{...}}`。
  - 我的页：快捷入口改为原型 4×2 宫格（收件箱/队列/历史/下载 | 统计/电台/卡片/摘录），带未读数/队列数/历史条数/已下载数徽标；当月真实播放时长 >0 时在统计概览下显示「本月收听」月卡（`MeMonthCard`，分钟四舍五入与 `StatsRules.formatListened` 同口径），无记录时保持原概览与空态不变。
  - 新增 `ui/HistoryScreen.kt`：CrumbBar「收听历史」+ 复用封面/标题行，副标题 `节目 · 听到 mm:ss` 或 `已听完`，点击 `openEpisode`，空态说明；MainActivity 路由 `Screen.History`。
  - `ui/StatsScreen.kt`：有本月真实数据时优先显示本月时长/听完/连续三格、「最近 7 天」可点柱状图（点柱标题栏显示 `N 日 · 总时长` 或 `没有收听`，选中柱用强调色）、「本月听最多的节目」榜；下方保留「累计收听（按当前进度估算）」与全部节目榜，底部说明两种口径；无本月数据时与旧版一致。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 127 项 / 24 suites / failures=0；新增 `android/scripts/listen-stats.ps1` 9 项断言（空态无月卡、历史空态、注入今日 45s+昨日 180s 日志后月卡 0 小时 4 分/连续 2/历史徽标 1、历史行与点行进单集、统计本月 4 分钟/7 天/点今天显示 1 分钟/点空日显示没有收听、重启后仍保留）`pass=9 fail=0`；`state-matrix.ps1`（队列/收件箱/全部功能改用文本节点动态定位）17/17、`empty-error-states.ps1`（全部功能动态定位）6/6、`library-view.ps1` 29/29、`polish-menus.ps1` 13/13 全部通过。截图 `out/mobile/me-grid-new.png`、`me-month-card.png`、`history-screen.png`、`stats-month-week.png`、`stats-day-selected.png`、`stats-day-empty.png`、`listen-player-10s.png`、`listen-player-retry.png`。
- **资料库独立页（收藏 / 书签 / 笔记）对齐**：
  - 原型已有独立的 `favoritesScreen` / `bookmarksScreen` / `notesScreen` 与引用卡 `noteCards`，Android 原先只有 Me 内嵌收藏列表与阅读页内的书签/笔记 tab，缺少独立页面。
  - 新增 `Screen.Favorites / Bookmarks / Notes` 与 `ui/LibraryScreens.kt`：收藏页行显示封面/标题/节目与右侧除移按钮，取消最后一集后显示空态「还没有收藏」；书签页与笔记页复用 `QuoteCard`（左侧薄荷竖条、引号标题、英文原句/中文译句或自定义正文、底部出处与第 N 秒/日期）；Me 在「全部功能」与「收藏单集」之间增加「资料」三段入口卡片，`AllFunctionsSheet` 登记收藏单集/书签/笔记。
  - `AppViewModel` 新增 `openFavorites/openBookmarks/openNotes`、`openReaderAt(episodeId, startSec)` 与 `readerJumpTargetSec/readerJumpSignal/consumeReaderJump`; `ReaderScreen` 在稿件与目标均就绪后用 `LaunchedEffect` 调 `findLineIndex` 滚到对应句；书签与笔记卡点击可直达阅读页并定位。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 127 项 / 24 suites / failures=0；新增 `android/scripts/library-collections.ps1` 7 项断言（Me 资料入口与收藏单集、收藏行、取消收藏空态、书签引用卡、书签跳阅读页命中 We couldn't be happier. 且不显示首句、笔记引用卡、笔记进阅读页）使用内置 SmartLess 真实稿离线可复现，`pass=7 fail=0`；截图 `out/mobile/me-library-section.png`、`favorites-screen.png`、`favorites-empty-after-remove.png`、`bookmarks-screen.png`、`bookmark-jump-reader.png`、`notes-screen.png`。
- **年度回顾 12 个月横滑卡对齐**：
  - 原型 `statsScreen` 底部有「年度回顾」12 个月横滑卡（每月总时长、听了 X 集、平均每天 Y 分钟、当前月高亮），Android 原先只到「节目收听时长」与 7 天柱缺失整段。
  - `ListenDay` 新增 `episodes: Set<String>` 记录当天听过的去重单集；`recordPlay` 在有效时长增量时写入；`ListenLogCodec` 以 `eps` 数组编解码并兼容旧档（缺 `eps` 时年度集数按该日 `showMs` 节目数兜底）。`ListenLogRules.overview` 新增 `year` 与 `yearMonths: List<ListenMonthCard>`（month、totalMs、episodes 当月跨天去重、activeDays、averageDailyMs 按当月已过天数均摊、current）。
  - `StatsScreen.kt` 底部新增「年度回顾 {year} ›」及 `LazyRow` 等价的 `horizontalScroll` 卡片排：168dp 圆角卡、当前月 `Tokens.A14` 背景 + 强调色 1dp 描边、非当前月 `Tokens.A10`，大字时长（不足 1 小时显示分钟，小时整数或 1 位小数）+ 两行「听了 N 集 / 平均每天 M 分钟」避免单位换行断裂；空月份显示 0 分钟 / 0 集 / 0 分钟。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，JVM 单测 129 项 / 24 suites / failures=0（`ListenLogTest` 新增 `yearMonthsAggregateRealDaysDistinctEpisodesAndAverage`、`legacyDayWithoutEpisodeIdsFallsBackToShowCount`）；`listen-stats.ps1` 注入上月 3 分钟含 2 个 `eps` 的日志后新增断言（年度标题与 1 月首卡、横滑生效、11 月 3 分钟 2 集、12 月 4 分钟 1 集）`pass=13 fail=0`；截图 `out/mobile/stats-year.png`、`stats-year-scrolled.png`。
- **本地文件页对齐（`localScreen`）**：
  - 原型 `meScreen` 工具区有 `local` 入口，`localScreen` 提供「导入音频 / 批量转写」、行（图标 + 文件名 + `时长 · 已转写/待转写` + × 移除）、空态与「本地文件不经过服务器」说明；Android 原先没有该入口与页面。
  - 新增 `data/LocalFiles.kt`：`LocalAudio(id,name,audioPath,durationMs,done,transcriptPath,addedAt)`、`LocalFilesCodec`（容错坏/重复条目）、`LocalFilesRules`（名称归一 120 字上限、安全扩展名、`local-<ts>` 去重 id、待转写筛选）；`LocalFilesTest.kt` 3 项 JVM 单测。`PrefsStore.localFilesJson` 落盘 `local_files`，启动时过滤已不存在的音频并回写。
  - `AppViewModel`：`openLocalFiles`、`importLocalAudio` 用 ContentResolver 复制系统选择器所选音频到 `files/local_audio`，用 MediaMetadataRetriever 读真实时长；`transcribeLocalFiles` 调 `OfflineAsrRepository.transcribe`（Vosk 英文小模型）逐条真实转写、解析并在回写 done 后落盘，`AsrTranscriptCodec` 存 `files/local_transcripts/<id>.json`；支持进度/取消/失败提示；`removeLocalAudio` 删除音频与文字稿并更新 prefs；`onCleared` 取消批任务。
  - `ui/LocalFilesScreen.kt` 对齐原型：`CrumbBar「本地文件」`、薄荷主按钮「导入音频」（`ActivityResultContracts.OpenMultipleDocuments`，`audio/*`）与浅玻璃「批量转写」（运行中切换为「取消转写」）、转写进度卡（阶段 + 百分比 + 细进度条）、文件行（Folder/Radio 图标风格、名称两行截断、真实时长用 `StatsRules.formatListened`、状态色区分）、× 移除、空态「还没有导入本地文件。」与 GlassNote 原文说明；`AllFunctionsSheet` 工具组新增「本地文件」，`Screen.LocalFiles` 路由接入 `MainActivity`。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 132 项 / 25 suites / failures=0；新增 `android/scripts/local-files.ps1` 8 项断言（干净空态、预置 Vosk 模型与真实语音样例待转写、批量转写后行变已转写、文字稿含 `offline transcription engine` 与 `welcome to the show`、`done=true` 与文字稿路径落盘、重启后仍已转写、点 × 后空态、音频与文字稿文件清理）`pass=8 fail=0`。另实测系统文件选择器导入 `Download/第二段.wav` 落盘并显示「第二段.wav / 0 分钟 · 待转写」；非人声 wav 转写失败提示「离线识别没有产生文字（音频可能无人声或格式不受支持）」不伪造成功。截图 `out/mobile/local-empty.png`、`local-imported.png`、`local-running.png`、`local-done.png`、`local-empty-after-remove.png`。
- **收听模式对齐（`listeningScreen`）**：
  - 原型 `meScreen` 工具区有 `listening` 入口，`listeningScreen` 只有一段说明「收听模式：只留播放键与进度，其余界面收起，适合走路或通勤时听。」与「回到播客」主按钮；Android 原先无此入口与页面。
  - 新增 `Screen.Listening`、`AppViewModel.openListening()`、`MainActivity` 路由；`AllFunctionsSheet` 工具组新增「收听模式」。`ui/ListeningScreen.kt` 复用 CrumbBar「收听模式」+ GlassNote 原文说明；为让说明中的「只留播放键与进度」真实可用，有当前单集时展示居中两行标题、节目名、细进度条、已播/剩余时间（等宽格式 mm:ss / h:mm:ss）与白色大播放/暂停按钮（`vm.togglePlay()`，contentDescription 随播放态切换）；无当前单集时显示「当前没有正在播放的单集…」空态。底部居中 PrimaryPill「回到播客」调 `vm.showCoverWall()` 回封面墙。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 132 项 / 25 suites / failures=0；新增 `android/scripts/listening-mode.ps1` 3 项断言（从我的→全部功能→收听模式可见说明/当前单集标题/节目名/0:00/回到播客，点回到播客落回封面墙，返回后无收听模式残留）`pass=3 fail=0`；截图 `out/mobile/listening-mode.png`。
- **全部功能面板（`sheetHTML`）补齐**：
  - 原型「收听」组含收件箱、播放队列、收听历史、收藏、书签、笔记、统计与回顾；Android 原先漏「收听历史」且「收藏」写作「收藏单集」，还把「学习卡片」放在收听组。现补齐「收听历史」、改名「收藏」、保留自定义「摘录与笔记」入口。
  - 「资料与工具」顺序对齐为本地文件 → 下载管理 → 收听模式 → 设置；「正在播放」补齐「笔记」「分享当前单集」（用系统分享发送当前单集标题与节目名），保留视频播放。
  - 新增「插件」分组：内置插件（打开设置 → 插件 pane）、学习卡片页（`pluginCardsEnabled` 时）；底部新增「＋ 添加 RSS」按钮，点击关闭面板并打开添加订阅浮层。`AddFeedSheet` 从 `LibraryScreen` 上提到 `MainActivity` 全局渲染，避免从封面墙进入时为了显示浮层而把 `lib_view` 切到 grid；库内「＋」仍走同一浮层，封面墙/库视图不被改写。
  - 验证：`state-matrix.ps1` 由 17 项扩到 19 项（首屏校验新增 收听历史/收藏/本地文件/收听模式；新增滑动到底校验 内置插件/学习卡片页/＋ 添加 RSS；点击 ＋ 添加 RSS 后断言 添加订阅/订阅这个地址/从 OPML 导入），同时把模块开关深链从固定坐标改为按文本动态定位；`pass=19 fail=0`。回归 `library-view=29/29`、`local-files=8/8`、`listening-mode=3/3`、`empty-error-states=6/6`；JVM 单测 133 项 / 25 suites / failures=0。
- **「我的」页分组入口补齐**：
  - 原型 `meScreen` 直接提供「浏览」（首页/播客库/发现）、「工具」（本地文件/收听模式）、「应用」（主题外观/设置/全部功能）三组行；Android 之前这些页面只能从「全部功能」绕行，`MeScreen` 上缺三组。
  - `Overlays.kt` 的 `MeScreen` 在资料与收藏单集行之后补 `MeSectionCard` 三张卡：浏览（`showCoverWall` / `selectLibraryView("grid")` / `openDiscover`）、工具（`openLocalFiles` / `openListening`）、应用（`openSettingsPane("theme")` / `openSettings`）；`MeLibraryRow` 的 `count` 改为可空，无计数的行不显示 0。保留原有快捷宫格、月卡、资料卡与订阅列表。
  - 验证：`state-matrix.ps1` 新增 `me-sections`（进入我的后上滑一次断言 浏览/首页/播客库/发现/工具/本地文件/收听模式/应用/主题外观/设置），扩到 20 项 `pass=20 fail=0`；`library-collections.ps1` 回归 `pass=7 fail=0`；截图 `out/mobile/me-sections.png`。
- **封面自动取色优化（背景染色）**：
  - 之前所有页面的背景渐变直接用静态 seed 色 `Show.c1/c2`，不会反映真实封面；本次新增纯算法 `data/CoverTint.kt` 从本机封面缩略图自动取色。
  - 算法要点：sRGB→OKLab/OKLCH；过滤低彩度（C<0.042）、过暗/过亮像素；按 24 个 15° 色相桶累计 `亮度权重(中间调优先) × 彩度^1.8 × 肤色降权(32°–78° 且低彩度亮暖色×0.35)`，再做 ±1 邻桶平滑选主簇；副色簇与主色相距 35°–150° 且权重≥22% 时让底色向它偏移 60%（限幅 ±26°），否则按冷暖关系偏移 −12°/+10°；顶色目标 L 0.435±0.08（夹 0.385–0.49）、C 0.07–0.155，底色 L 顶色−0.16（夹 0.22–0.28）、C 顶色×0.62（夹 0.045–0.095）；OKLCH→sRGB 时彩度逐级 ×0.92 做 gamut 映射；顶色计算白字对比度，不足 4.5:1 每次 L−0.02 最多 10 次；灰阶或空输入返回 null。
  - `CoverRepository.tint(id)` 用 `BitmapFactory.Options.inSampleSize=8` 解码封面缩略图并取像素，结果缓存在 `ConcurrentHashMap`；`TintBackground` 用 `produceState` 异步取色、首帧读 `peekTint` 避免回退闪烁，并用 `animateColorAsState(tween(380))` 平滑过渡。无本地资产封面的外链 RSS 节目回退现有 c1/c2。
  - 测试与验收：`CoverTintTest` 5 项 JVM 单测（红封面取深红且对比度≥4.5/底色更暗/结果稳定、蓝封面保蓝色相、荧光黄被压暗、紫+青封面底部色相偏移、灰阶与空输入返回 null 并回退）；全工程 JVM 单测 138 项 / 26 suites / failures=0。MuMu 实机截图 `out/mobile/tint-show-hwmym.png`（蓝）、`tint-show-office.png`（深红；加肤色降权前为棕橙，降权后改取红衫）、`tint-show-casefile.png`（石板蓝灰）、`tint-library.png`；`state-matrix.ps1` 20/20、`empty-error-states.ps1` 6/6 通过。
- **当前统计口径边界**：7 天柱按天保存总时长、按节目时长与逐集时长（`epms`；旧档缺少逐集数据时以 `show:<id>` 按节目兜底）；点柱后展示按真实时长倒序的当天逐集明细，可「收起」。逐集明细不单独保存标题快照，展示时按目录解析标题（目录没有时回退单集 id）；「累计收听」仍是按当前进度估算值；收听日志随本机数据导出导入一起备份。

## 收尾记录（2026-12-20 晚 · 八）

- **外链 RSS 远程封面落盘 + 自动取色**：
  - 之前 `CoverRepository` 只读 `assets/covers/<id>.jpg`，外链 RSS 节目没有资产封面只显示渐变字母占位并用哈希调色板，节目页背景也只能回退 `c1/c2`，与原型「封面自动染色」不一致。
  - `CoverRepository.kt`：资产封面优先；外部源（`show.external` 且 `imageUrl` 为 http/https）经 `NetRoute.open(url, NetKind.COVER)` 下载（10s 连接 / 20s 读取、跟随重定向、`MAX_COVER_BYTES=8MiB`、32KiB 分块并响应线程中断），写 `files/covers/remote-<stableHash(url,20)>.img.tmp` 后原子改名，已有非空文件直接复用；`load(Show)`/`tint(Show)` 复用 `decodeCover(show, opts)`，`tint` 用 `inSampleSize=8` 取像素交给 `CoverTint.extract`；`forgetRemote(show)` 移除源时清内存封面、取色缓存与磁盘文件。取色缓存键对外部源为 `show.id|imageUrl`，`TintBackground` 的 `produceState` key 加 `imageUrl`，RSS 更新封面后重新取色不复用旧色。
  - `Ui.kt`：`CoverImage` 改用 `repo.peek(show)` / `repo.load(show)`，`TintBackground` 改用 `repo.peekTint(show)` / `repo.tint(show)` 并保留首帧缓存 + 380ms 颜色过渡；`AppViewModel.removeExternalFeed` 调 `coverRepository.forgetRemote(it)`，远程封面随源移除清理。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 138 项 / 26 suites / failures=0。新增 `android/scripts/remote-cover.ps1`（默认真实 HTTPS 源 NPR Planet Money `https://feeds.npr.org/510289/podcast.xml`）：`pm clear` 后冷启动默认封面墙 → 我的 → 播客库 → ＋ 添加订阅 → 输入 URL 并订阅 → 库网格第 7 个订阅出现 `Planet Money / 300 集 · RSS 订阅` 且远程封面可见（`out/mobile/remote-cover-grid.png`）→ `files/feeds/feed-*.xml` 与 `files/covers/remote-*.img`（174890 bytes）落盘 → 进入节目页显示 `npr.org · RSS 订阅 · 外部源`，背景取到封面绿色主簇（像素 `(15,1000)` 为 RGB 40,79,36，非哈希调色板棕底；截图 `out/mobile/remote-cover-tint.png`）→ 冷启动后封面缓存文件集合/大小不变、卡片直接复用远程封面（`out/mobile/remote-cover-cached.png`）。实测 `pass=12 fail=0`；重复运行走已订阅跳过路径 `pass=10 fail=0`。
  - 边界（已过期，见顶部「当前有效结论」）：~~清单 `android:usesCleartextTraffic="false"`~~（后续已改为全局明文放行，以现行为准）；远程封面验收仍使用 HTTPS 源，且脚本依赖模拟器可访问公网。
- **当前统计口径边界**：7 天柱按天保存总时长、按节目时长与逐集时长（`epms`；旧档缺少逐集数据时以 `show:<id>` 按节目兜底）；点柱后展示按真实时长倒序的当天逐集明细，可「收起」。逐集明细不单独保存标题快照，展示时按目录解析标题（目录没有时回退单集 id）；「累计收听」仍是按当前进度估算值；收听日志随本机数据导出导入一起备份。

## 收尾记录（2026-12-20 晚 · 九）

- **在线 AI 能力接入 Gemini（设置 / 广告语义扫描 / AI 章节 / 本集问答 / 生词释义）**：
  - 之前 Android 设置页「AI 接口」只标注未接入，单集页广告与本集问答没有 LLM，查词释义必须手输；本次落地用户要求的 Gemini 在线增强，同时保持 Key 密码掩码、不可查看、加密保存。
  - 新增 `data/AiGemini.kt`：`AiKeyRules`（trim、12–256 位可打印 ASCII、掩码只露末四位）、`GeminiProtocol`（默认 `gemini-2.5-flash`，候选 `gemini-2.5-pro` / `gemini-2.0-flash`；endpoint `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent`；请求头 `x-goog-api-key`，不进 URL/日志；解析 response 跳过 `thought:true` part；中文错误码映射 400/401/403/404/429/5xx，错误详情中的 `AIza...` 脱敏；章节/广告/单词释义 JSON 解析与上限，广告 tag 含 `ad/promo/filler` 且统一 `ai=true`）、`GeminiPrompts`（文字稿均匀抽样保留首尾；广告/章节/释义/测试提示词）、`GeminiClient`（`NetRoute.open(endpoint, NetKind.API)`，默认连接 10s / 读取 60s，响应上限 2MiB，`ByteArrayOutputStream` 整块 UTF-8 解码避免截断多字节字符）、`AiChapterCodec`（按集 id → 章节列表编解码）与 `AiAnswerState`。
  - 新增 `data/AiSecretStore.kt`：AndroidKeyStore 别名 `myt_cover_gemini_key_v1`，AES-256-GCM 加密；`PrefsStore` 的 `ai_key_cipher` 只存 `Base64(iv(12B)+ciphertext)`，失败返回 false 绝不回退明文，`clear()` 写空串。
  - `PrefsStore` 增 `ai_key_cipher / ai_model / ai_ads / ai_chapters`；`AppViewModel` 启动解密恢复配置，新增 `saveAiKey / clearAiKey / applyAiModel / testAiConnection`、`aiAdsBusy/aiAdsError/scanAdsWithAi`（规则命中与 AI 区间经 `AdScan.mergeAdRanges` 合并后再套手动修正，结果按集持久化 `ai_ads`）、`aiChaptersBusy/aiChapterError/generateAiChapters`（`chapterStates` 回退读取 AI 章节并标来源，`refreshChapters` 取消 AI 任务清缓存恢复 RSS）、`askAiNow`（用 `EpisodeAsk.pickContextLines` 挑最多 `ASK_TOP` 条命中原话，仅将片段与问题交给 Gemini，换集/改查询取消任务）与 `aiDefineWord`（JSON 模式释义）。
  - 设置 → AI 接口 → 在线模型服务：密码掩码输入（`PasswordVisualTransformation` + `KeyboardType.Password`，保存后清空输入且 UI 树无明文）、只读状态行、3 个模型选项、测试连接、清除密钥、隐私与代理提示；设置行 summary 显示「在线模型 未配置 / 在线模型 Gemini 已配置 · …末四位」。单集页章节区（AI 生成/重新生成/恢复 RSS）、广告区间面板（AI 语义扫描/重新扫描、AI 行标「 · AI」）、本集问答（AI 回答按钮、加载/错误/回答卡、`[m:ss]` 点击跳转胶囊）、查词卡（用 Gemini 释义，结果填入可编辑释义框不自动保存）均已接线；关于/代理/模型说明同步更新。
  - 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过，全工程 JVM 单测 **158 项 / 29 suites / failures=0**（新增 `AiGeminiTest` 17 项）；新增 `android/scripts/ai-settings.ps1` 30 项自动化断言（未配置→密码输入→非法 Key 保存被拒→合法假 Key 仅圆点、保存后 `已配置 · …abcd · gemini-2.5-flash`、UI 树无明文、`ai_key_cipher` 长度≥32 且非明文、冷启动恢复、切模型落盘、测试连接失败可读且不泄露 Key、清除后恢复未配置）实测 `pass=30 fail=0`，截图 `out/mobile/ai-sheet-before.png`、`ai-input.png`、`ai-settings.png`、`ai-settings-cleared.png`。手工模拟器验证：单集页切到 AI 广告扫描出现“AI 扫描中…”后失败显示 GlassNote 可读错误并恢复按钮（`ai-adscan-failed.png`）；本集问答输入 `stuck` 命中 2 条原话，点「AI 回答」进入加载后失败提示并可恢复（`ai-ask-failed.png`）；无章节单集点「AI 生成章节」进入生成态后失败提示且不写假章节；均无 Key 泄露或崩溃。回归 `state-matrix.ps1` `pass=20 fail=0`。
  - 仍有限制：MuMu 模拟器直连 `generativelanguage.googleapis.com:443` 超时（无系统代理），因此仅验证了配置/加密/掩码与各入口失败路径，真实 Gemini 成功响应需在可访问 Google 或配置系统代理/自建镜像的真机上验收；测试后已 `pm clear` 并撤销测试用假 Key。

## 收尾记录（2026-12-20 夜 · 十）

- **补齐原型被忽略的「设置 → 插件」「设置 → 数据管理」「关于」挂点（第三方插件清单 / 自动备份 / CSV·Markdown 导出 / WebDAV 跨设备同步 / 清除数据二次确认 / 开源许可与项目主页）**：
  - 原型 `app.js` 中设置「插件」有「安装插件 从文件」（`sheet='pluginInstall'`，说明插件只走宿主 api、不执行插件代码），「数据管理」有自动备份、跨设备同步、导出全部数据（JSON / 收听记录 CSV / 笔记与书签 Markdown）与清除本地数据（清除收听记录 / 清除全部数据，均需二次确认）；此前 Android 插件页只有内置项并明确写「不加载外部插件包」，数据页只有 JSON 导出/导入与直接清空进度，没有自动备份、WebDAV、CSV/Markdown 导出与清除 sheet。
  - **外部插件清单**：新增 `data/PluginManifest.kt`：`InstalledPlugin` + `PluginRules`，支持 `.json` 或含 `plugin.json`/`manifest.json` 的 `.zip`（≤64 KB），校验 id（2–40 位小写字母数字点横下划线）、名称/版本/作者/说明；能力只允许宿主白名单 `ui.page / library.read / transcript.read / player.read / notes.read / network.fetch`，未知/越权能力（如 `secrets.read`）拒绝；编解码最多 20 个。`AppViewModel` 启动从 `prefs.plugins` 与 `files/plugins/` 恢复清单；`installPluginFromUri` 经 SAF 读文件校验后规范化写 `files/plugins/<id>.json`（重复 id 拒绝、超 20 拒绝）；`toggleInstalledPlugin` / `removeInstalledPlugin` 持久化并清理文件；`pluginSummary` 显示「内置插件 / 内置插件 + N 个外部」。设置 → 插件 sheet 新增「安装插件 / 从文件」与已安装外部插件区（名称版本、说明、宿主能力摘要、作者、启停 ToggleRow、状态与「移除」）。不执行任何插件脚本。
  - **自动备份**：`data/DataExports.kt` 新增 `BackupRules`（`dateKey / shouldRun / fileName / prune` 保留最近 7 份）与 `DataExports`（`listenCsv` 按天输出 `date,total_seconds,total_minutes,episodes,shows` 并做 CSV 转义；`notesMarkdown` 输出精听复述笔记与句子书签标题、时间、原文/译文）。`PrefsStore` 新增 `plugins`、`auto_backup`（默认 true）、`last_backup_date`、`sync_enabled`、`webdav_url`、`webdav_user`、`webdav_password_cipher`、`last_sync_at` 与 `clearAll()`。`AppViewModel` 在 reload 完成后与每 60s tick 检查 `maybeAutoBackup`，写 `files/backups/backup-YYYY-MM-DD.json`（临时文件原子替换，清理超过 7 份的旧备份），状态显示当前份数与最近日期。
  - **CSV / Markdown 导出**：`SettingsScreen` 数据管理新增「导出全部数据」→ `export` sheet（全部数据 JSON / 收听记录 CSV / 笔记与书签 Markdown），CSV 与 Markdown 分别走系统 `CreateDocument` 保存并实测写入 `/sdcard/Download/myt-listen-log.csv` 表头正确。
  - **WebDAV 跨设备同步**：新增 `data/WebDav.kt`（`WebDavRules` 仅接受 http/https 目录且不能带 query/fragment，固定同步文件名 `mytranscript-sync.json`；`WebDavClient` 经 `NetRoute.open(..., NetKind.API)` 发 GET/PUT、Basic 认证头只在内存拼接、超时 10s/30s、响应上限 2 MB、401/403 给中文认证失败提示、其他非 2xx 给状态码，网络异常包装中文提示）与 `data/WebDavSecretStore.kt`（AndroidKeyStore AES-256-GCM，别名 `myt_cover_webdav_password_v1`，偏好只存 IV+密文，界面只显示「已保存密码」）。`AppViewModel` 提供 `saveWebDavConfig`（非法地址拒绝、密码留空保留已存密码、密码加密失败不落配置）、`applySyncEnabled`、`syncNow`（GET 远端→有则 `SyncCodec.merge`→PUT 合并结果→应用到本机；远端为空则上传本机；失败保留本机并给出 `同步失败：…`）。设置 → 数据管理新增「WebDAV 配置」sheet（目录地址/用户名/掩码应用密码/保存、当前配置说明、启用开关、立即同步、状态/错误文案）并在数据面板展示同步状态。
  - **清除本地数据**：新增 `wipe` sheet：先列出「清除收听记录」「清除全部数据」均标「需二次确认」，点击进入确认态显示后果说明与「确认清除…」「取消」；确认清除收听记录调用 `clearProgress()`（进度、继续收听、历史与统计，保留订阅收藏笔记下载）；确认清除全部数据调用 `wipeAllLocalData()`：先把 `shared_prefs/myt_cover_prefs.xml` 原文拷到 `files/broken/prefs-bad-<ts>.json`，清空偏好、Gemini 与 WebDAV 密钥、保留 `broken` 并删除其余私有目录与缓存文件，最后以 `NEW_TASK|CLEAR_TASK` 重启 `MainActivity`（新 Activity 显示「已清除全部本地数据，应用已重置」toast）。设置页摘要更新为「插件：内置插件 / 内置插件 + N 个外部」「数据管理：自动备份 开/关 · 跨设备同步 未配置/已配置未开启/host」；关于 sheet 新增「开源许可（MIT · 2026）」→ 许可内页（MIT 全文 + 第三方依赖清单）与「项目主页（在浏览器打开 github.com/lzoreal/MyTranscript）」，代理/模型说明同步。
  - 验证：新增 `DataManagementTest.kt` 8 项 JVM 单测（插件清单合法性/越权能力拒绝/zip/编解码、CSV、Markdown、备份规则、WebDAV 规则、本地 HTTP ServerSocket 实测 PUT/GET 往返与 401 认证失败），全工程 **166 项 / 30 suites / failures=0**；新增 `android/scripts/settings-data.ps1` 37 项模拟器断言（自动备份启动落盘与内容、设置摘要、数据 sheet 行、自动备份开关写盘、导出 sheet 与 CSV 真实保存、WebDAV 非法地址拒绝/密码掩码且 UI 无明文/密文落盘/同步失败可读且不泄露密码、插件面板内置与安装入口/目录清单恢复/停用写盘/移除清理、清除 sheet 二次确认/取消返回/确认清除全部后偏好与插件清空且保留 broken 备份并重启回全新封面墙、关于页「开源许可 / 项目主页」与 MIT 许可内页）实测 `pass=37 fail=0`，截图 `out/mobile/settings-data.png`、`settings-export.png`、`settings-webdav.png`、`settings-webdav-failed.png`、`settings-plugins.png`、`settings-wipe-done.png`；另外手工经系统文件选择器选中 `plugin-demo.json` 安装成功并显示在已安装列表；回归 `state-matrix.ps1` `pass=20 fail=0`、`polish-menus.ps1` `pass=13 fail=0`；脚本与手工操作后均 `pm clear` 清理测试数据。
  - 仍有限制：第三方插件只支持声明式清单登记与能力展示，不提供脚本运行时；没有官方账号后端，WebDAV 需用户自备目录且仅手动/开启时同步，不含音频/下载/文字稿/密钥，也不含书签/生词/收听日志（可单独导出 Markdown/CSV）；模拟器无外网 WebDAV，公网 WebDAV 成功往返未在模拟器实测（JVM 本地 HTTP 已测 PUT/GET/401）。

## 收尾记录（2026-12-20 夜 · 十一）

- **WebDAV 同步成功路径端到端验收（debug-only 回环网络配置 + 本机 mock WebDAV）**：
  - 新增 `app/src/debug/AndroidManifest.xml` 与 `app/src/debug/res/xml/network_security_config.xml`：仅 debug 构建挂 `networkSecurityConfig`，`base-config` 保持禁止明文，只对 `127.0.0.1 / localhost / 10.0.2.2` 放行 HTTP，用于连宿主机 mock WebDAV；~~release 清单仍为 `usesCleartextTraffic="false"`~~（已过期：后续为播放公共 HTTP 电台改为全局明文放行，见顶部「当前有效结论」；凭据类请求由 `NetRoute` 强制 HTTPS）。
  - 新增 `scripts/mock-webdav.py`：Python 标准库单文件服务，仅监听 `127.0.0.1:<port>`，实现 `GET/PUT /dav/mytranscript-sync.json`，Basic 认证 `alice:secret123`，错误凭据返回 401 + `WWW-Authenticate`，原子写 store 并记录请求日志。
  - 新增 `scripts/webdav-sync.ps1`（`adb reverse tcp:18080 tcp:18080`，测试结束移除 reverse、停止 mock 服务并 `pm clear`）：18 项断言 `pass=18 fail=0`——回环地址保存成功且密码只存密文、开启「跨设备同步」后首次 GET 404 → PUT 201 上传完整快照（含 `app/version/prefs`）并落盘 `sync_enabled=true` 与 `last_sync_at`、往远端预置 `99pi:7ad3e14f-f99c-4988-a755-44af989cfd74` 的进度 `12345` 与收藏后点「立即同步」显示「已合并远端与本机数据并上传」且本机 `progress`/`favorites` 实际生效、第二次 PUT 内容仍为合法快照、UI 与偏好不泄露密码、重启后配置恢复且密码输入框为空、改错密码后真实 401 显示「同步失败：WebDAV 认证失败（HTTP 401，请检查用户名与应用密码）」且不泄露密码。截图 `out/mobile/settings-webdav-success.png`、`settings-webdav-merged.png`、`settings-webdav-401.png`。
  - 说明：这是本机回环 mock 的成功路径验收，公网第三方 WebDAV（坚果云/Nextcloud 等）仍受模拟器外网限制未实测；同步仍为开启时/手动触发，不含后台常驻或增量。

## 收尾记录（2026-12-21 凌晨 · 十二）

- **Gemini 成功响应端到端验收（debug-only 回环自建镜像 + 本机 mock Gemini）**：
  - 新增 `scripts/mock-gemini.py`：Python 标准库单文件服务，仅监听宿主机 `127.0.0.1:18081`，只支持 `POST ...:generateContent`；校验 `x-goog-api-key` 请求头（错误返回 Gemini 形态 HTTP 400），按提示词识别测试连接 / 广告扫描 / 章节 / 本集问答 / 生词释义并返回对应 Gemini REST 响应（`candidates[0].content.parts[0].text`，广告 `ads`、章节 `chapters`、释义 `meaning` 为 JSON 文本）；非 Gemini 的 GET（镜像后的 RSS / 章节）按路径里的原始 URL 透传，避免启用自建镜像后其它请求被打断；请求日志 `out/mobile/ai-mock-gemini.jsonl` 只记录解码路径、模型、authOk、kind、status，不记录 Key。
  - 新增 `scripts/ai-success.ps1`（启动 mock → `adb reverse tcp:18081 tcp:18081` → 界面把「代理与镜像」设为 `http://127.0.0.1:18081` 并保存 → 测试 Key 保存 → 测试连接 → 单集页 AI 广告扫描 → AI 生成章节 → 本集问答 AI 回答 → 阅读页查词 AI 释义；结束移除 reverse、停止 mock 并 `pm clear`）：**30 项断言 `pass=30 fail=0`**。核实真实链路与界面结果：测试连接显示「连接成功 · gemini-2.5-flash 可用」，mock 收到 `/https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent` 且 `authOk=true`、UI 不含 Key；AI 广告扫描落盘 `ai_ads` 含 `AI 模拟：开场赞助口播` 与 `ai:true`，列表显示「0:00–0:05 自我推广 · AI」与「AI 重新扫描 / 已合并 AI 结果」；AI 生成章节落盘 `ai_chapters` 含「开场寒暄 / 嘉宾趣谈 / 幕后花絮」，标题区显示「AI 章节 · 3 段 · 来源：Gemini 生成（AI 章节）」并可滚动到第 3 章；本集问答输入 `funny` 点「AI 回答」显示完整模拟回答与「引用 / 跳到 0:05」胶囊；阅读页「查词」→ 点英文单词 →「用 Gemini 释义」后 mock 返回的释义填入可编辑释义框并显示「加入生词本」。截图 `out/mobile/ai-mock-proxy.png`、`ai-mock-connection-success.png`、`ai-mock-adscan-success.png`、`ai-mock-chapters-success.png`、`ai-mock-ask-success.png`、`ai-mock-word-success.png`。
  - 说明：这是客户端成功响应路径的本机 mock 验收，仍不访问真实 Google，也不需要真实 Gemini Key；真实 Google 公网响应仍受模拟器直连 443 不通与无有效 Key 限制，留待可访问网络/真机实测。~~debug 网络配置与 release 保持原样（release `usesCleartextTraffic=false`）~~（已过期，见顶部「当前有效结论」）。

## 收尾记录（2026-12-21 · 十三）

- **修正错误提示中的「代理与镜像」入口路径**：`data/AiGemini.kt`、`data/WebDav.kt` 的网络异常文案与 `ui/SettingsScreen.kt` 的 Gemini 提示、WebDAV 当前配置说明此前写成「设置 → 数据管理 → 代理与镜像」或省略中间层，实际入口在「设置 → 订阅与 RSS → 代理与镜像」；统一改为完整路径，避免用户在错误分组里找不到入口。同步在 `scripts/settings-data.ps1` 的 WebDAV 面板断言里加入 `*订阅与 RSS → 代理与镜像*`，并在模拟器实际打开 Gemini 面板与 WebDAV 面板确认新文案显示正确。回归 `:app:testDebugUnitTest :app:assembleDebug` 通过（166 项 / 30 suites / failures=0），`settings-data.ps1` `pass=37 fail=0`。

## 收尾记录（2026-12-21 · 十四）

- **节目详情补齐「已下载」筛选与搜索入口**：对照原型 `showScreen`，`ShowScreen` 原本只有 最新/最早/未听/已听完 四个筛选，缺少原型明确给出的「已下载」和搜索按钮。`ShowScreen` 新增 `onSearch` 参数并接入 `MainActivity` 的全局 `SearchOverlay`；筛选行新增「已下载」（`vm.isDownloaded`）与搜索圆钮（`contentDescription="搜索节目与单集"`），已下载空态提示「还没有下载这一集的音频。」。新增 `scripts/show-filters.ps1` 8 项断言：筛选芯片齐全、搜索入口存在、已下载空态且不显示未下载单集、经 `run-as` 预置 `files/downloads/seed.audio` + `.audio.id` 后重启只显示对应已下载单集、搜索按钮打开搜索页且有关闭入口；实测 `pass=8 fail=0`。
- **测试脚本修复通知权限弹窗误报**：`state-matrix.ps1`、`press-regression.ps1`、`listening-mode.ps1`、`remote-cover.ps1`、`perf-gfxinfo.ps1` 未在启动前授予 `POST_NOTIFICATIONS`，在 `pm clear` 之后首次启动会被系统通知权限弹窗挡住，导致 `state-matrix.ps1` 大面积误报失败。五个脚本统一在启动前 `pm grant $Package android.permission.POST_NOTIFICATIONS`；在 `pm clear` 后的干净状态复跑 `state-matrix.ps1` `pass=20 fail=0`。
- 验证：`:app:testDebugUnitTest :app:assembleDebug` 通过（166 项 / 30 suites / failures=0），`show-filters.ps1` 8/8，`state-matrix.ps1` 20/20；测试后 `pm clear` 清理应用数据。

## 收尾记录（2026-12-21 · 十五）

- **设置 → 播放补齐「无缝接续（跳过片尾）」**：对照原型 `SET_PANES`（`gapless` 默认 `false`），此前 Android 播放面板只有自动连播与跳过片头，缺少无缝接续。新增 `PrefsStore.gapless`、`AppViewModel.gapless` / `applyGapless`，播放设置面板新增真实 `ToggleRow`；`PlaybackRules.shouldGaplessAdvance` 纯规则判定「开启无缝接续 + 自动连播 + 非播完本集睡眠 + 时长 ≥60 秒 + 位置进入最后 15 秒」，`tickGapless` 在 500ms tick 中把当前集进度记为 duration（视为听完）并调用已有自动连播选择下一集；`gapless` 同步纳入 `SyncPrefs` / `SyncCodec` / `RustCore` 与 `crates/mt-mobile/src/sync.rs`（旧 JSON 缺字段按 `false`），Rust `mt-mobile` 57 项单测通过并重编 `x86_64/aarch64` `.so`。
- **验证**：`PlaybackRulesTest` 新增 2 项（条件与阈值边界、短片/未知时长忽略），`SyncCodecTest` 覆盖 `gapless=true` 往返与旧 JSON 默认 `false`，全工程 JVM 单测 168 项 / 30 suites / failures=0；新增 `scripts/play-settings.ps1` 5 项 UI 断言（面板显示开关、默认关闭、打开落盘 `true`、重启保留、关闭落盘 `false`）`pass=5 fail=0`；重新安装 APK 到 MuMu 并清理应用数据。

## 收尾记录（2026-12-21 · 十六）

- **电台详情补齐「打开电台主页」**：`RadioStation.homepage` 此前只解析不展示，详情面板只剩流地址。新增 `RadioParsing.homepageUrl`（仅接受无空白/控制字符、带有效主机的 `http/https` 链接，拒绝 `javascript:`、`ftp:`、空串与无主机），`StationSheet` 在有合法主页时渲染「打开电台主页」按钮，通过 `Intent.ACTION_VIEW` 打开系统浏览器，失败时 toast「没有可打开网页的应用」。为内置兜底台补齐可确认的官方主页（SomaFM Groove Salad / Lush / Deep Space One / Drone Zone、Radio Paradise、NPO Radio 1、SWR3、Deutschlandfunk、中国之声），国际新闻保留空主页不伪造。
- **验证**：`RadioParsingTest` 新增主页校验用例（合法 http/https、空白裁剪、拒绝危险 scheme/无主机/空白）并使编解码往返包含 `homepage`，全工程 JVM 单测 169 项 / 30 suites / failures=0；MuMu 实测 radio-browser 加载的 SWR3 详情面板显示「打开电台主页」与流地址。

## 收尾记录（2026-12-21 · 十七）

- **单集页补齐文字稿预览（对齐原型 `episodeScreen`）**：Android 单集页此前只有顶部「读文字稿」按钮，章节后直接进入广告区间/工具/简介，缺少原型的文字稿预览段落。`EpisodeScreen` 在章节下方新增「文字稿 + 读全文」区：展示 `lines.take(3)` 的真实英文句，开启双语且译文非空时追加中文；「读全文」调用 `vm.openReader(ep.id)`，点任意句调用 `vm.openReaderAt(ep.id, startSec)` 带时间定位；无文字稿时不渲染空壳。
- **验证**：新增 `android/scripts/episode-preview.ps1` 5 项 UI 断言（节目页打开单集、文字稿/读全文/首句真实稿出现、点读全文进入阅读页并显示「本地真实文字稿」、返回单集后预览仍在）`pass=5 fail=0`，使用内置 SmartLess 真实稿离线复现；全工程 JVM 单测保持 169 项 / 30 suites / failures=0；测试后已清理应用数据。

## 收尾记录（2026-12-21 · 十八）

- **下载时同步缓存文字稿（离线可读）**：对齐原型 `downloadsScreen`「下载的单集会连文字稿一起存下来，离线也能读」，此前 Android 只下载音频/视频，在线文字稿只有在用户主动打开文字稿后才会缓存。现在 `AppViewModel.startDownloadInternal` 在下载成功后，若该集带内置 `transcriptAsset` 或在线 `transcriptUrl`，顺带调用 `TranscriptRepository.load(ep, force = false)` 把在线稿落盘到 `files/transcripts`；`TranscriptRepository` 的在线稿写缓存改为 `.tmp` + `AtomicFiles.replace` 原子替换。下载页说明同步更新。
- **验证**：新增 `android/scripts/mock-podcast.py`（回环 RSS + 64 KB 假音频 + 远程文字稿 JSON）与 `android/scripts/download-transcript.ps1` 13 项断言：添加订阅 → 进入外部节目页时确认 `files/transcripts` 尚为空 → 点「最新一集」只播放不打开单集页 → 从「我的 → 下载 → 下载当前单集」触发下载 → 校验 `files/downloads/*.audio` 与 `files/transcripts/*.json` 均存在且含真实转写正文 → 移除 `adb reverse` 并停 mock、重启应用后从节目页点「文字稿」仍显示「已缓存的在线真实文字稿」与两句缓存正文，实测 `pass=13 fail=0`；截图 `out/mobile/download-transcript-cached.png`、`download-transcript-offline-reader.png`；测试后已清理应用数据与反向代理。

## 收尾记录（2026-12-21 · 十九）

- **阅读页「更多文字稿操作」补齐原型 `rdmore`**：阅读页顶栏原先直接摆着「离线转写」「重新加载」两个图标，缺少原型中的统一「文字稿」更多面板与复制/导出能力。现在顶栏改为保留「Aa」与「在本集里查找」，新增 `contentDescription="更多文字稿操作"` 的 More 按钮；点击打开「文字稿」面板，含「复制全文」（剪贴板并 toast「已复制 N 段」）、「导出文字稿」（SRT / JSON）、「书签列表」（切到书签 tab）、「阅读设置」、「离线转写（Vosk）」、「重新加载文字稿」。
- **真实导出与格式化**：新增 `reader/TranscriptExport.kt`（`plain` / `srt` / `json` 纯函数，按双语偏好决定是否附中文；SRT 标准 cue 编号与毫秒时间戳，结束时间不小于开始时间 +1ms）；导出面板选格式后经系统 `CreateDocument` 保存器真实写入用户选择的位置并 toast 文件名，失败给可读 toast。新增 `TranscriptExportTest` 3 项 JVM 单测。
- **验证**：`android/scripts/reader-more.ps1` 10 项 UI 断言：更多面板展示六项功能；复制全文后在查找框粘贴可看到真实首句「Are you prepared to have your mind expanded…」；导出 SRT/JSON 经系统保存器落盘，`/sdcard/Download/_RE-RELEASE_ Bill Hader_.srt` 头为 `1 / 00:00:01,040 --> 00:00:14,380 / Are you prepared...`，JSON 含 `version: 1`、`bilingual: true`、首句 `text`，实测 `pass=10 fail=0`；截图 `out/mobile/reader-more.png`。回归 `episode-preview.ps1` 5/5、`state-matrix.ps1` 20/20；全工程 JVM 单测 176 项 / 32 suites / failures=0；测试后清理应用数据与临时导出文件。

## 收尾记录（2026-12-21 · 二十）

- **下载页补齐「只在 Wi-Fi 下下载」（对齐原型 `dlwifi` 默认开启）**：此前 Android 下载不受网络类型限制。新增 `data/DownloadNetworkRules.kt` 纯规则（`shouldBlock(wifiOnly, onUnmeteredTransport)`，Wi-Fi 或以太网放行，移动网络/无网时拦截）与 2 项 JVM 单测；`PrefsStore.wifiOnlyDownload` 默认 `true`（key `wifi_only_download`），`AppViewModel.startDownload` 发起新下载前读取 `ConnectivityManager` 活动网络能力，不满足时 toast「已开启只在 Wi-Fi 下下载，请连接 Wi-Fi 后重试」并返回；已在进行中的下载不被打断。下载页顶部新增真实 `ToggleRow("只在 Wi-Fi 下下载")`。
- **验证**：新增 `android/scripts/download-wifi.ps1` 5 项界面断言（下载页显示开关与说明、默认开启、关闭落盘 `wifi_only_download=false`、重启保留关闭状态、再点打开落盘 `true`）实测 `pass=5 fail=0`；回归 `download-transcript.ps1` 13/13 在默认开启且模拟器 Wi-Fi 下正常下载并缓存文字稿；全工程 JVM 单测 178 项 / 33 suites / failures=0；测试后已清理应用数据。

## 收尾记录（2026-12-21 · 二十一）

- **播放器 / 底栏播放菜单补齐「查看节目」**：对照原型 `pcmore`，底栏胶囊长按菜单与播放页更多面板在「单集详情」前新增「查看节目」，调用 `AppViewModel.openShowAndClosePlayer(ep.showId)` 关闭播放器浮层并进入当前节目页（保留正在播放状态）。新增 `scripts/player-show-jump.ps1` 6 项 UI 断言实测 `pass=6 fail=0`，截图 `out/mobile/player-menu-view-show.png`、`player-show-jump.png`。
- **修复 Debug 包截图全黑的验收盲区**：`MainActivity` 自 `50f7dac` 起无条件加 `FLAG_SECURE`，导致 `50f7dac` 之后的 `screencap` 证据图全部变成黑色（UIAutomator 断言正常但与视觉验收不符）。现改为仅 `!BuildConfig.DEBUG` 时启用：发布包继续禁止截屏/最近任务缩略图，Debug 包恢复真实截图。修复后重截的截图文件大小恢复至 0.6–1.2 MB，可正常肉眼对照原型。

## 收尾记录（2026-12-21 · 二十二）

- **单集分享面板补齐原型 `SHEETS.share`**：此前各入口（底栏长按「分享这一集」、播放页分享芯片/more 面板、单集页/视频页分享、全部功能「分享当前单集」）直接调系统文本分享。现在统一打开 `EpisodeShareSheet` 四行面板：复制单集链接、复制当前位置（m:ss）、系统分享、生成分享卡；新增 `ShareRules` 纯规则（真实音频 URL → feed → 标题文本降级；真实 URL 追加 `t=秒`）与 3 项 JVM 单测；分享卡用原生 Canvas 真实绘制 1080×1080 PNG 并落盘 `cache/share-cards`，经 `FileProvider` + `share_paths.xml` 以图片分享，Release 不允许截屏的隐私约束不受影响。
- **验证**：新增 `scripts/share-sheet.ps1` 11 项断言（四行齐全、复制单集链接粘贴搜索框得到真实 `simplecastaudio.com` 地址、复制当前位置带 `t=`、分享卡拉起系统 Chooser、PNG 落盘/大小/魔数）实测 `pass=11 fail=0`；截图 `out/mobile/share-sheet.png`、`share-card.png`、`share-card-chooser.png`；`polish-menus.ps1` 更新并 `pass=14 fail=0`；全工程 JVM 单测 185 项 / 35 suites / failures=0。

## 收尾记录（2026-12-21 · 二十三）

- **下载页补齐「连文字稿一起存」（对齐原型 `dlsub` 默认开）**：此前下载完成后无条件缓存在线文字稿，缺少原型开关。现在 `PrefsStore` 持久化 `download_transcript`（默认 `true`），`AppViewModel.startDownloadInternal` 仅在 `downloadTranscript` 开启时调用 `TranscriptRepository.load` 缓存文字稿；下载页在「只在 Wi-Fi 下下载」上方新增真实 `ToggleRow("连文字稿一起存")` 并更新说明文案。新增 `scripts/download-transcript-toggle.ps1` 5 项 UI 断言实测 `pass=5 fail=0`；Debug 构建与全工程 JVM 单测通过。

## 收尾记录（2026-12-21 · 二十四）

- **设置 → AI 接口补齐独立「缓存」面板（对齐原型 `SHEETS.cache`）**：此前「缓存」行点击即清空且不显示占用。现在 `TranscriptRepository.cacheInfo()` 统计 `files/transcripts` 与 `files/transcripts_asr`，`CoverRepository.remoteCacheInfo()` / `clearRemoteCovers()` 统计并清空 `files/covers/remote-*.img` 与内存封面缓存；`AppViewModel.refreshCacheInfo()` / `clearAllCaches()` 在 IO 线程统计与清理并刷新面板。设置 → AI 接口 → 缓存打开 `GlassSheet("缓存")`，分「磁盘占用」「清理」两组：文字稿 / 译文缓存（文件数 · 真实大小）、封面临时文件（张数 · 真实大小）、清空缓存（保留已下载音频、离线语音模型、订阅、笔记与书签）；小文件按 B/KB/MB/GB 显示，不再四舍五入成 0.0 MB。
- **验证**：新增 `android/scripts/cache-panel.ps1` 6 项断言（种入 2 个文字稿/转写缓存文件共 3.0 KB、1 张远程封面 3.0 KB 与一份 777 B 已下载音频 → 面板显示「2 个 · 3.0 KB」「1 张 · 3.0 KB」→ 点清空后显示「0 个 · 0 B」「0 张 · 0 B」→ 两类缓存文件真实删除 → 已下载音频保留）实测 `pass=6 fail=0`；截图 `out/mobile/settings-cache.png`、`settings-cache-cleared.png`；全工程 JVM 单测与 Debug 构建通过。

## 收尾记录（2026-12-21 · 二十五）

- **本地文件补齐原型 `SHEETS.import` 三种导入方式**：「导入音频」按钮不再直接拉起文件选择器，而是打开与原型一致的三行面板：从文件选择（mp3 / m4a / wav）、从链接导入（直链或分享链接）、录一段（边录边转写），底部附「导入的文件只存在本机，文字稿可以在本机用 Vosk 离线转」提示。
- **从链接导入**：新增 `data/LocalImportRules.kt` 纯规则（仅接受无空白/控制字符且有主机的 http/https 链接；从 URL 路径或 Content-Type 推导安全文件名与音频扩展名；拒绝 text/html、application/json 等非音频响应；`LocalImportRulesTest` 4 项 JVM 单测）与 `NetKind.AUDIO`；`AppViewModel.importLocalAudioFromLink` 在 IO 线程真实下载到 `files/local_audio/<id>.<ext>`（512 MB 上限、`.tmp` 中转、失败清理），用 `MediaMetadataRetriever` 读真实时长并落盘 `local_files`；面板内联展示失败原因，下载期间按钮显示「下载中…」且禁止误关。
- **录一段（边录边转写）**：新增 `data/LocalRecorder.kt` 用 `AudioRecord` 采集 16 kHz 单声道 PCM16，实时写临时 PCM 并在停止时封装标准 WAV（44 字节 RIFF 头，仅剩临时 PCM 会被清理）；`OfflineAsrRepository.openLiveSession()` 返回 `VoskLiveSession`，录音时把 PCM 边喂给 Vosk，节流刷新实时英文文本，停止后直接产出离线文字稿并写入 `local_transcripts`（模型未下载时如实提示只录音，保存后仍可批量转写）；录音会话提供计时、取消（删除临时文件不留列表行）、保存（加入本地列表并持久化）。`AndroidManifest` 新增 `RECORD_AUDIO`，点击时按需申请权限，拒绝时给出可读提示。
- **验证**：新增 `android/scripts/mock-local-import.py`（回环音频直链 / HTML 分享页）与 `android/scripts/local-import.ps1` 14 项断言（三行面板与提示、链接面板、真实下载 38444 字节 WAV 并落盘 `local_files`、HTML 页拒绝保存且不多出文件、Vosk 模型就绪时录音面板显示「边录边转写」、计时推进、停止保存出「录音 …」行且 WAV 带 RIFF 头、取消不留文件并回到列表）实测 `pass=14 fail=0`；截图 `out/mobile/local-import-sheet.png`、`local-import-link.png`、`local-import-html-error.png`、`local-recording-live.png`、`local-recording-saved.png`；全工程 JVM 单测（含新增 `LocalImportRulesTest` 4 项）与 Debug 构建通过。

## 收尾记录（2026-12-21 · 二十六）

- **性能审计 45 条落地 + Macrobenchmark 仪器化复核**：`out/perf-report.txt` 的 3 Critical / 9 High / 22 Medium / 11 Low 已逐条处理并分项本地提交（启动下沉 IO 与 Splash/`reportFullyDrawn`、播放进度态下沉、常量 Brush/正则/TextStyle 记忆化、Lazy 列表稳定 key、Compose 编译器指标、Baseline Profile 生成与提交、Gemini 429 退避、WorkManager 后台续传与共享锁、release minify/shrink）。新增 `:macrobenchmark` 模块（`67761a1`），5 个用例在 MuMu API35 软件渲染 release 包上全部通过，且每个流程带搜索入口/浮层/文字稿节点就绪断言，避免空转：冷启动 TTID/TTFD 中位 413.8 / 517.4 ms，温启动 222.7 / 275.7 ms；海报墙滚动 82 帧（CPU P90 11.31 ms，帧超支 P90 -2.67 ms），搜索开→输入 `The`→关 24 帧（19.56 ms / +3.53 ms），文字稿阅读器滚动 84 帧（3.74 ms / -10.14 ms）。完整口径与 JSON/Perfetto 位置见 `android/PERF_BENCHMARK_RESULTS.md`。
- **修复 release R8 裁掉 WorkDatabase_Impl 构造导致启动崩溃（`114d3ee`）**：WorkManager 通过 Room 反射调用 `WorkDatabase_Impl.<init>()`，R8 full mode 将其视为未使用代码移除，release 启动在 `InitializationProvider → WorkManagerInitializer` 抛 `NoSuchMethodException`，并使 `DROP_SHADER_CACHE` 广播返回 0。`app/proguard-rules.pro` 增加保留所有 `RoomDatabase` 子类无参构造与 `WorkDatabase_Impl` 全员的规则；干净 worktree 重建 release 后冷启动正常、广播返回 14，之后 Macrobenchmark 全部跑通。
- **待做**：真机复跑同一套 Macrobenchmark 做 60fps/帧率验收；Hot start 用例尚未加入；Baseline Profile 提交版本基于 `879438c`，HEAD 之后仅新增共享锁与设置筛选缓存两处小改动，如需完全同步可在模拟器空闲时重新生成；逐屏双图六维巡检继续滚动推进。

## 收尾记录（2026-12-21 · 二十七）

- **电台真实节目单补齐**：此前因 radio-browser 目录无节目表数据而标注“不伪造”，电台面板缺少节目单。现在新增 `data/RadioSchedule.kt` 接入 4 个真实官方公开源：NPO Radio 1（`__NEXT_DATA__`）、Deutschlandfunk（`js-client-queries` BroadcastLines，排除 Kultur）、SWR3（服务端渲染节目卡片）、SomaFM Specials（节目表，太平洋时间）；统一解析为本地当天分钟区间，处理跨午夜、HTML 实体、时区与当前/下一档计算。仓库层走 `NetKind.CATALOG` 拉取，成功落盘 `cache/radio-schedule-cache/<provider>.json`（6 小时复用），失败回退当天缓存并标注，否则显示可读错误与重试；未适配电台明确提示不编造节目时间。
- **界面**：电台面板新增「今天节目单」区（当前节目高亮、还有 N 分钟、主持人、即将播出、全部节目行与状态、官方来源/时区）；直播播放页显示正在播出与接下来节目；电台封面墙补台名无障碍描述；每 30 秒按真实时钟刷新当前档。
- **验证**：`RadioScheduleTest` 7 项 JVM 单测；`scripts/radio-schedule.ps1` 连真实公网 8 项断言全过（SWR3 真实行、来源说明、缓存文件、直播页联动、未适配台 KRAL FM 空态），截图 `out/mobile/radio-schedule-swr3.png`、`radio-schedule-live.png`、`radio-schedule-unsupported.png`；全工程 JVM 单测 196 项 / 37 suites / failures=0，Debug 构建通过。

## 收尾记录（2026-12-21 · 二十八）

- **Macrobenchmark 全量复跑与真机验收阻塞**：补齐 `hotStartup`（TTID 中位 49.4 ms，44.0–56.8 ms），修正 `warmStartup` 准备阶段为 `pressBack()` 结束 Activity、断言海报墙节点消失且 `pidof com.myt.cover` 非空后，实测 TTID 187.4 ms / TTFD 230.9 ms；复跑 `coldStartup` TTID/TTFD 379.9 / 459.8 ms。帧率：`wallScrollFrames` 82 帧，帧超支 P90/P95/P99 -5.7/-3.7/-0.6 ms；`searchOpenCloseFrames` 24 帧，P90/P95/P99 -4.3/-1.0/+4.0 ms；`readerScrollFrames` 84 帧，P90/P95/P99 -12.2/-11.8/-10.0 ms（并行 UI 自动化抢占时首轮出现 +35.7 ms 尖刺，独占模拟器复跑恢复）。本机 `adb devices` 4 个端点全是 MuMu x86_64 软件渲染模拟器、`Get-PnpDevice` 无 USB Android 设备，无法完成实体手机复跑，真机 60fps/帧率验收保持待做，不把模拟器数据冒充真机。
- **Baseline Profile 基于最新 HEAD 重新生成（最终 `1b7e941`）**：修复生成器 `关闭搜索` 被 `minTop=h/10` 过滤、阅读器「在本集里查找」误按 text 查找、自仪器化模块 `GrantPermissionRule` 未授权被测包导致首启权限框遮挡海报墙三处问题（`1d266e8` / `e6feac2`）；改为 `@Before` 直接 `pm grant com.myt.cover POST_NOTIFICATIONS` 并对各旅程节点断言。在 `879438c` 旧版（23,299 行）之后先于 `1d266e8` 生成 24,185 行中间版（`e04d31b`），随后在含阅读页修复的最新 Android 代码 `3c7c637` 上重生成最终版 `baseline-prof.txt` / `startup-prof.txt` 22,775 行 / 2,445,062 字节（`1b7e941`；之后 `f116aac` 仅桌面 Rust 海报墙改动），覆盖 `SearchOverlay` 53、`ReaderScreen` 111、`PlayerScreen` 63、`WallScreen` 126、`AppViewModel` 468、`MiniPlayerBar` 1 与新增 `RadioSchedule` 6 条规则。
- **下一步**：继续逐屏双图六维视觉 / 交互细节巡检；真机到位后按 `PERF_BENCHMARK_RESULTS.md` 同一套 6 个用例复跑做 60fps 验收。

## 收尾记录（2026-12-21 · 二十九）· 双图六维巡检：阅读页

**对照对象**：`D:\MyTranscript\prototypes\cover-tint-2026` 原型 `lyrics`（`route=lyrics&rdopen=1`，参考图 `out/mobile/proto-reader.png`，390×844 @2x）vs Android Debug 实现 `The Daily` 文字稿（`out/mobile/audit-reader.png` 修复前 / `out/mobile/audit-reader-after.png` 修复后，1080×1920 @2.75）。

### 六维逐项

| 维度 | 结论 | 依据 |
|---|---|---|
| 1 布局与网格 | 需修 → 已修 | 顶栏/标签/来源行/正文缩进与原型一致；但修复前顶栏多一枚「双语」胶囊挤压标题，工具行与标签行同高同权形成双层 pill。 |
| 2 字体与层级 | 需修 → 已修 | 当前句 24sp / 普通句 20sp / 译文中 16/14sp、粗体、-0.4 字距与原型 `--fs-9/8/5` 对应；译文透明度 0.86 比原型 `.tl-zh{opacity:.8}` 略亮；远距句原型 `.tl-next.d2–d4` 带 0.5–1.8px 虚化，实现只做 T4 色阶。 |
| 3 颜色与材质 | 需修 → 已修 | 封面取色背景、白色选中胶囊、A10 未选中胶囊对齐；迷你播放条复用底栏玻璃胶囊（垂直渐变 + 1px 高光描边 + 进度条），未引入新色值。 |
| 4 组件与状态 | 需修 → 已修 | 标签 5 项、精听/查词/摘录/本集问答/广告区间等工具均有真实点击；修复前缺原型底部 `#miniPlayer`，阅读时无法暂停/进播放器。 |
| 5 内容边界 | OK | 长标题省略号截断，5 个标签在 392dp 内完整展示；工具行可横向滚动；搜索/空稿/错误态由既有状态机覆盖。 |
| 6 交互与动效 | 需修 → 已修 | 修复前阅读页无 transport；现迷你条播放/暂停 `contentDescription` 在「播放/暂停」间切换，点条体进入全屏播放器「正在播放」，返回仍见迷你条；工具行按压有缩放反馈。 |

### 偏差表与修复

| 位置 | 原型 | 修复前 | 严重度 | 修复 |
|---|---|---|---|---|
| 阅读页顶栏 | 返回 + 标题 + 搜索 + Aa + 更多（5 项） | 额外「双语/英文」胶囊，标题只剩 16 字符 | Medium | 移除顶栏双语胶囊（`Aa` 阅读设置已有「双语并排 / 仅英文」），标题可显示到 `The Ultraviolent, Wildly S…`；`8ebc1ec` |
| 工具行 | 无此扩展区，二级动作不抢主标签 | 与标签同为 32dp / 13sp / T1 双层 pill | Medium | `FilterChip` 增 `compact`，工具行 28dp / 12sp / T2 / 水平 11dp，纵向内边距 8→6dp；`8ebc1ec` |
| 阅读页底部 | `#miniPlayer`：40dp 封面 + 标题/节目名 + 播放键 + 进度条 | 仅复用底栏 `DockPill`，只有播放/进度 | High | 重排为 40dp 封面 + 标题/节目名 + 上一集/回退 15 秒/播放/下一集 + 62dp 进度与时间轨道；进入阅读页时把迷你条切到当前阅读单集；`a11aab8` |
| 译文行 | `.tl-zh{opacity:.8}` | `lineColor.alpha * 0.86` | Low | 改为 `* 0.8`；`8ebc1ec` |
| 迷你条控制键 | 上一集 / 后退 15 秒 / 播放 / 下一集 / 剩余时间轨道 | 仅播放/暂停 + 进度条 | Medium | 已修：`MiniPlayerBar` 扩展 `seekBy(-15000)`、`skipEpisode(-1/+1)` 与轨道时间；`reader-more.ps1` 增补节点/轨道断言；`a11aab8` |
| 远距句 | 远处句子 0.5–1.8px 轻微虚化 | 仅色阶 T4 | Low | 已修：`ReaderStyle.distantBlurDp` + `Modifier.blur` 对 offset 2/3/4+ 施加 0.5/1.1/1.8dp；`de5dcd5` |
| 工具行右缘 | 横向溢出有渐隐提示 | 硬裁切 | Low | 已修：仅 `canScrollForward` 时对最右缘施加 26dp `DstIn` 渐隐，滚到末尾恢复完整；`41df06d` |
| 来源行 | 无 | `SmartLess · 本地真实文字稿` 等来源提示 | Low（多余但保留） | 保留真实稿/在线稿来源提示，现有 4 个脚本依赖该文案 |

### 验证

- `:app:assembleDebug :app:testDebugUnitTest --offline -q` 通过。
- 模拟器交互实测：`展开播放控制` bounds `[36,1647][1044,1854]`；播放后延迟约 3 s 由缓冲态切为「暂停」，再点恢复「播放」；点条体图标进入全屏播放器（出现「正在播放」），`Back` 返回阅读页仍见迷你条；切双语后首句显示 `嗨，我是安德鲁·罗斯-索尔金。`。
- `android/scripts/reader-more.ps1`（`-Adb D:\Android\Sdk\platform-tools\adb.exe -Serial emulator-5554`）回归 `pass=10 fail=0`（首次运行被并行模拟器自动化打断，独占重跑全部通过）。
- 保真度：修复前 7.2/10 → 修复后 8.7/10。后续 Top 3：① 迷你条补齐上一集/后退 15 秒/下一集与剩余时间；② 远距句按原型加轻微虚化；③ 工具行右缘溢出渐隐提示。

## 收尾记录（2026-12-21 · 三十）

- **电台节目单扩源（11 个官方源）+ 内置台合并进在线电台墙**：新增 Sveriges Radio P1 / P2 / P3 / P4 Stockholm（官方开放 JSON API，`/Date(epochMs)/` UTC 转瑞典时间，按瑞典日期拉当天节目单），并复用现有解析器接入 NPO 3FM、NPO Klassiek（原 NPO Radio 4，`npoklassiek.nl/gids`）、Deutschlandfunk Kultur；`RadioScheduleProvider` / `providerFor` / `zoneLabel` / 缓存文件按源独立扩展，Nova 等未适配台仍返回 NONE 不伪造。`RadioParsing.mergeStations` 让在线目录成功后仍去重补入内置台（在线条目优先，归一化主页与台名去重，保持分类过滤），内置台共 17 个，电台墙 37 台；并修复切台时前一电台节目单串台的问题（不同电台先清空旧 `radioSchedule`）。
- **验证**：JVM 单测 205 项 / 38 suites / failures=0，Debug 构建通过；`scripts/radio-schedule.ps1` 真机/模拟器真实网络验收 **21 项全过**（SWR3、SR P1、NPO 3FM、NPO Klassiek、DLF Kultur 全部有真实节目单与缓存，SR P1 直播页显示当前/下一档，KRAL FM 诚实空态），截图 `radio-schedule-sr-p1.png`、`radio-schedule-sr-live.png`、`radio-schedule-npo3fm.png`、`radio-schedule-npo-klassiek.png`、`radio-schedule-dlf-kultur.png`。

## 收尾记录（2026-12-21 · 三十一）

- **阅读页迷你播放条补齐原型 #miniPlayer**：40dp 封面 + 标题/节目名 + 上一集 / 回退 15 秒 / 播放暂停 / 下一集 + 62dp 进度与时间轨道（`mm:ss / h:mm:ss`）；`MpIconKind.Back15` 绘制圆弧+箭头；进入阅读页时 `selectedEpisodeId` 切到当前阅读单集（播放其他集时先暂停），避免迷你条显示无关节目；`reader-more.ps1` 的 `Open-Reader` 改点大按钮「读文字稿」更稳，并增加迷你条传输键与轨道断言。提交 `a11aab8`。
- **文字稿远距句虚化**：`ReaderStyle.distantBlurDp(offset)` 按原型 `.tl-next.d2/d3/d4` 输出 0.5 / 1.1 / 1.8dp，offset≤1 与过去句为 0；`TranscriptRow` 用 `Modifier.blur(..., BlurredEdgeTreatment.Unbounded)`，`ReaderStyleTest` 新增 7 档断言。截图 `audit-reader-blur.png`。提交 `de5dcd5`。
- **工具行右缘渐隐**：`Modifier.endEdgeFade(26.dp)` 在 `canScrollForward` 时以 `DstIn` 水平渐变遮罩最后 26dp，滚动到末尾后移除遮罩；截图 `audit-reader-tools-fade.png`、`...-scrolled.png`。提交 `41df06d`。
- **验证**：`:app:assembleDebug :app:testDebugUnitTest --offline -q` 通过；`reader-more.ps1` 回归 **pass=15 fail=0**（含新增 2 条迷你条断言，模拟器 `emulator-5554`）；截图 `reader-mini-player.png`、`reader-tools-expanded.png`、`audit-reader-tools-fade-scrolled.png`。

## 收尾记录（2026-12-21 · 三十二）

- **电台「正在播放」补齐 4 类来源**：Media3 把 ICY `IcyInfo` 下发到 `Player.Listener.onMetadata` 但不同步 `MediaController.mediaMetadata`；新增 `IcyMetadataBus` + `PlaybackService` 监听提取 StreamTitle（切台/停止清空），`AppViewModel` 解析后显示于直播页、电台面板与底栏；同时接入 SomaFM `channels.json`、Radio Paradise `now_playing`（含真实专辑封面）与 Sveriges Radio `playlists/rightnow`（只取当前 `song`），30 秒轮询、切回单集即取消，API 优先、ICY 兜底；SomaFM 用官方台标图、SR 无封面回退 `StationArt`，不伪造。
- **验证**：新增 `RadioNowPlayingTest` 12 项 JVM 单测；全工程 JVM 单测 **217 项 / 39 suites / failures=0**，Debug 构建通过；新增 `scripts/radio-now-playing.ps1` 真实公网验收 **pass=8 fail=0**（NPO 3FM ICY、SomaFM Groove Salad、Radio Paradise 封面/专辑、SR P2、底栏、电台面板），截图 `radio-now-icy.png`、`radio-now-somafm.png`、`radio-now-radioparadise.png`、`radio-now-sr-p2.png`、`radio-now-dock.png`、`radio-now-sheet.png`；`radio-schedule.ps1` 回归 **21/21**。

## 收尾记录（2026-12-21 · 三十三）

- **单集页双图六维巡检（原型 `proto-episode.png` vs Android `audit-episode-before.png` / `audit-episode-after.png`）**：
  - **操作芯片（High）**：对齐 `.mp-epchips` / `.mp-chip`，固定为 5 枚带 16dp 图标胶囊、顺序 `加入队列 / 下载 / 视频 / 收藏 / 分享`，高 34dp、水平 14dp、图标与文字间距 5dp、背景 `A10`、常态不反白；移除原型没有的 `从头播放 / 摘录当前句 / 摘录本` 入口（摘录当前句与摘录本仍在阅读页/我的可用）；新增 `MpIconKind.QueueAdd`、`DownloadCircle`；`FilterChip` 支持可选 `icon`。`press-regression.ps1` 的芯片定位从第 5 枚「分享」（现横向滚出屏外）改为首枚「加入队列」。
  - **章节列表（Medium）**：序号由 `01/02/03` 改为 `1/2/3` 且保持 T3，与会话时间统一等宽数字 `tnum`；时间不再随当前句变 Accent；章节名单行省略（去掉 2 行换行），行 padding 13→11dp、gap 10→12dp，当前句仅名称加粗。
  - **文字稿预览（Medium）**：去掉原型没有的逐句分隔线，行距/字号对齐 `.mp-txline`（英文 15sp/22.5sp、译文 13sp/19.5sp、行间 3dp、段间 12dp），`读全文` 改回常规字重 Accent。
  - **节目说明（Low）**：「简介」改回原型标题「节目说明」。
  - **顶部节奏（Low）**：封面顶距按 `.mp-eph` 从 30dp 调至 52dp，更贴近原型头部到封面的留白。
  - **底栏（High）**：`EpisodeDetail` 恢复原型底部悬浮底栏（与 Wall/Radio/Discover 相同的毛玻璃胶囊 + 左右圆按钮），无其它单集播放时进入单集页把底栏当前单集同步为当前查看单集；单集页滚动内容底部仍保留 132dp 让末项可滚出底栏。
- **验证**：`:app:assembleDebug` 与 `:app:testDebugUnitTest --offline -q` 通过（含并行工作区最新单测）；模拟器 `emulator-5554` 实测单集页顶部标题/封面/按钮/5 枚图标芯片与底栏位置，卡片收藏态文案、下载/视频入口；预置 The Rest Is History 723 四段章节缓存后实测副标题出现 `· 4 章`、列表首行 `1  开场：被删掉的那场戏  0:00`；截图 `out/mobile/audit-episode-after.png`、`out/mobile/audit-episode-chapters.png`。说明：当前模拟器同时被并行电台任务自动化占用，且海报墙瓦片每次冷启随机排布，固定坐标的 `episode-preview.ps1` 未作为本次门禁；本轮回归以构建、JVM 单测与界面树/截图实测为准。
## 收尾记录（2026-12-21 · 三十四）

- **节目详情页双图六维巡检（原型 `proto-show.png` vs Android `audit-show-before.png` / `audit-show-after.png`，以真壳 `site/player/21-mobile-shell.js` 的 `ctPodcastHTML` + `ctEpisodeCardHTML` 为准）**：
  - **首屏结构（High）**：移除封面染色主题真壳/原型都没有的节目简介段与「展开」入口，首屏恢复为 hero（84dp 封面 + 标题/meta + 最新一集/订阅）→ 筛选芯片 → 单集卡，筛选行从 y≈360dp 回到 y≈226dp，一屏可见 4 张卡。
  - **筛选行（Medium）**：按真壳去掉「已听完」多余芯片，保留 `最新 / 最早 / 未听 / 已下载` 4 枚；芯片高 32→30dp、水平 padding 14→13dp；搜索按钮改为 `.mp-chip.icon` 的 40×30dp 胶囊（`CircleButton` 新增可选 `width`），芯片行加 24dp 右缘渐隐（复用 `ReaderScreen.endEdgeFade` 并改为包内可见），与 `.mp-podchips` mask 对齐。
  - **单集卡（High）**：常态卡片去掉原型没有的 0.8dp 边框，仅当前播放卡保留 1dp / 22% 白描边；第二按钮由「文字稿」改回「队列」（`vm.addToQueue`）；右侧操作由收藏星改为 `.mp-epmore` 三点「更多」圆钮（`contentDescription="更多"`，进入单集详情）；动作行上距 8→7dp。
  - **底栏（High）**：`ShowDetail` 恢复原型底部悬浮底栏与毛玻璃胶囊处理（`MainActivity` 底栏显示条件 + `AppDock.dockFrosted` 覆盖 ShowDetail）。
  - **配套**：`show-filters.ps1` 断言从 5 枚筛选芯片改为真壳的 4 枚。
- **验证**：`:app:assembleDebug :app:testDebugUnitTest --offline -q` 通过；模拟器 `emulator-5554` 清洁安装后实测 SmartLess 节目页界面树：标题/`Simplecast · 每周一 · 喜剧`/`最新一集`/`订阅`，筛选 `最新 最早 未听 已下载` 齐全且搜索胶囊完整，首卡 `播放 / 队列` + 三点更多，底栏胶囊正常悬浮；截图 `out/mobile/audit-show-after.png`。提交 `65ccc6d`。
- **性能待做复核**：本机 `adb devices -l` 仍只有 `emulator-5554`（`ro.kernel.qemu=1`、`x86_64`），`adb mdns services` 无无线调试真机，`Get-PnpDevice` 的 `SAMSUNGDEVICE` 为 `BTHENUM` 蓝牙枚举设备而非 ADB/USB 手机，因此真机 60fps / 帧率验收继续阻塞，不把模拟器数据冒充真机；Hot start 用例（`c6d18a8`）与基于最新 Android HEAD 的 Baseline Profile（`1b7e941`，22,775 行 / 2,445,062 字节）均已在此前完成，不再是待做。

## 收尾记录（2026-12-21 · 三十五）

- **电台目录全网扩容到约 970 台**：SomaFM 官方 `channels.json` 全部 51 频道（HTTPS 128k MP3 + 离线种子），GitHub `deroverda/recommended-radio-streams`（CC0，jsDelivr 拉 `all-stations.m3u` + 16 分类 playlist），radio-browser 10 个查询切片（全球热门 2 页、中国、新闻/谈话/爵士/古典/电子/摇滚、中文）各 100 条；`RadioCatalogSources` / `RadioRepository` 并发聚合、单源失败隔离、12h 磁盘缓存、全失败回退 64 个内置 HTTPS 台与缓存，按 URL/主页/台名去重；`radioTotalCount` 保证切分类时「全部 N」不跳动，未适配节目单文案中性化。否决 IPRD（死链多）、junguler（无 LICENSE）、iptv-org（TV 非电台）。
- **大目录顺序铺排 + emoji 缩写修复**：`WallRules.radioContentIndex` 改为 `cellsBeforeRow` 逐行顺序取台，避免核心台散落到数百行外；新增 `RadioText.stationMono` 按 Unicode 码点取缩写，修复 emoji 台名截断代理对导致封面显示替换符与 `uiautomator` XML `Bad surrogate pair` 崩溃。
- **验证**：全工程 JVM 单测 **227 项 / 41 suites / failures=0**，Debug 构建通过；新增 `scripts/radio-catalog.ps1` **17/17**（在线聚合 972 台、缓存一致、SomaFM 51 / deroverda 309 / radio-browser 599、全 HTTPS 唯一、分类计数与全部 chip、Beat Blender 诚实空态与直播 now_playing）；`radio-now-playing.ps1` **8/8**、`radio-schedule.ps1` **22/22**；三个脚本 dump 改 `/data/local/tmp` 规避 `/sdcard` FUSE 0 字节，墙首行阈值 410→390，节目单未来档断言改为滚动后核对 `– HH:mm`。

## 收尾记录（2026-12-21 · 液态玻璃真实后景采样）

- **根页面 GraphicsLayer 捕获 + 底栏真实后景采样（`d7677f1`）**：`MainActivity` 将页面区域录制到 `GraphicsLayer`，通过 `LocalGlassBackdrop` 提供给位于捕获层之外的 `DockPill`；底栏按自身根坐标偏移采样页面层并做高斯模糊，滚动时模糊背景实时更新。页面子树显式注入 `LocalGlassBackdrop = null`，避免玻璃表面采样自身捕获层形成递归。
- **边缘折射 + 色散 + 原型增饱和（`b771c13` / `4776ef4` / `56175da`）**：API 33+ 使用 RenderEffect 链「blur(26) → ColorMatrix saturate(180%) → AGSL 折射」，AGSL 以玻璃圆角 SDF 梯度为法线，在边缘折射带外向偏移采样并按 10% 做 RGB 通道色散；中心保持清晰。折射着色器编译失败自动回退高斯模糊，API 31-32 仅模糊 + 增饱和，API <31 回退原有前景 AGSL。`RuntimeShader` 编译与 uniform 设置拆到 `@RequiresApi(33)` 辅助函数，通过 lint。
- **首页顶栏磨砂对齐原型（`7aab7eb`）**：`WallHeaderBackdrop` / `WallDockBackdrop` 改用 `glassSaturatedBlurEffect(26px, saturate 150%)`，对应原型 `.hdr::before`，避免模糊后封面发灰。
- **边界说明**：页面内部玻璃（顶栏分段、阅读/设置页 `GlassSheet`、页内 `CircleButton`）仍使用前景 AGSL 材质；实测让浮层内 `GlassSheet` 采样页面层会把下层页面（而非当前浮层）错误透出，因此未启用。若要全量真实采样，需要把玻璃表面提升到捕获层之外的独立 overlay 层。
- **验证**：JVM 单测 + `lintDebug` 通过；模拟器安装运行无 `RuntimeShader` / `RenderEffect` 崩溃，截图 `out/liquid/home-final.png`。

## 收尾记录（2026-12-21 · 玻璃材质分级设置）

- **档位与降级策略**：新增 `GlassQuality`（自动 / 极致 / 标准 / 关闭）与纯函数 `resolveGlassQuality(choice, sdk)`。自动按 API 收敛（33+ 极致、31-32 标准、更低关闭）；极致保留完整后景模糊 + 高饱和 + 边缘折射色散 + 完整 AGSL 高光纹理；标准保留真实后景模糊与高饱和，关闭后景折射并将前景 AGSL 的装饰层（色散/光带/光晕/颗粒）降至 35%；关闭跳过全部后景采样与着色器，使用更实的静态半透明底色保证可读性。未知偏好归一为自动。
- **持久化与设置 UI**：`PrefsStore.glassQuality`（`glass_quality`，默认 `auto`，仅本地保存、不参与跨端同步以免 GPU 较弱设备被覆盖）；`SettingsState` / `SettingsPrefs` / `AndroidSettingsPrefs` / `SettingsController.applyGlassQuality` 接线；设置「外观」摘要追加「玻璃X」，面板新增「玻璃材质」四档单选，自动档显示本机实际生效档位；`MainActivity` 通过 `LocalGlassQuality` 向全端下发当前档位。
- **全端玻璃接线**：`LiquidGlass.liquidGlassSurface` / `liquidGlassBackdrop` 接收 `quality`；底栏 `DockPill`（真实后景采样 + 折射）、`GlassSheet`、`CircleButton`、首页顶栏分段及选中态、「继续收听」胶囊、首页 `WallHeaderBackdrop` / `WallDockBackdrop` 均按档位生效/降级；标准档顶栏模糊 26→18dp、饱和 150%→125%；关闭档顶栏改为更实暗化渐隐、底栏与圆钮使用实色兜底。
- **原型同步**：`D:\MyTranscript\prototypes\cover-tint-2026` 外观面板新增「玻璃材质」入口与四档选择弹层，`.screen[data-glass]` 驱动 standard（18px/125%-140%）与 off（无 backdrop-filter + 实色底）样式。
- **验证**：`:app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --offline` 通过（含新增 `GlassQualityTest` 4 项与 `SettingsControllerTest` 新增持久化/归一/跨端导入不覆盖断言）；模拟器 `emulator-5554` 实测设置面板四档展示与切换、SharedPreferences 落盘 `glass_quality=off/standard/auto`，截图 `out/liquid/glass-quality-home.png`、`glass-quality-theme-top.png`、`glass-quality-theme-mid2.png`、`glass-quality-off-selected.png`、`glass-quality-home-off-polished.png`、`glass-quality-home-standard.png`、`glass-quality-home-auto-restored.png`。原型 `node --check app.js` 通过。