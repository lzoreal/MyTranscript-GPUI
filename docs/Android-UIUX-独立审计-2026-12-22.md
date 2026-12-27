# Android 版 UI/UX 独立审计（2026-12-22）

> 审计对象：`android/`（`com.myt.cover`）当前工作区代码 + `emulator-5554` 实机运行截图
> 审计基准：**仅**以实机截图、uiautomator 层级实测、源码、原型渲染图（`D:\MyTranscript\prototypes\cover-tint-2026`，`node shot.mjs --q "only=phone&route=…"`）为准；**不采信任何既有文档、审计矩阵或说明文档的结论**。
> 评判尺：`ui-ux-pro-max`（Accessibility / Touch & Interaction / Layout & Responsive / Typography & Color / Animation / Forms & Feedback / Navigation）+ AGENTS.md §9 双图对照六维协议。
> 设备参数：1080×1920 @3x = **360×640dp**；复核了一轮系统字体 1.3× 与系统动画关闭（`Motion.enabled()`）两档。
> 证据目录：`out/android-audit/`（实机截图 + `ui-*.xml` 层级 + `proto/*.png` 原型渲染图 + `contrast*.py` 对比度取样脚本）

---

## 1. 结论摘要

整体视觉语言（深色封面染色、Mint 强调色、玻璃胶囊、海报墙拼接、悬浮 Dock）与原型方向一致，多数列表/空态/加载态、动效 token 化（含关闭系统动画的降级）与 48dp 命中区做得扎实；但**浮层材质、播放器自适应布局、电台可识别性、首页可读性**四处存在成片的结构性问题，且都是单点改动能覆盖大面积的高杠杆项。

| 维度 | 评分 | 说明 |
|---|---|---|
| 保真度（对原型） | **6.5 / 10** | 骨架与配色对齐；浮层材质、播放器比例、电台瓦片、设置信息架构偏离 |
| UI/UX 质量（对规则） | **6.0 / 10** | 等级分布：**Critical 0 · High 6 · Medium 12 · Low 6** |

---

## 2. 精确匹配项（无需动）

- 海报墙 4 列错落拼接（`ROWS` 5 种行型 + 2×2 hero + 2 格宽卡）、继续收听 hero、右下悬浮 Dock（网格 / 「正在播放」胶囊 + 进度线 / 搜索圆钮）与原型结构一致。
- 播放器头图、标题/节目名、进度条 + 剩余时间、`−15″ / 播放键 / +30″ / 上下集` 的布局顺序与原型一致；大播放键 66dp 白底黑图标对比清晰。
- 阅读器双语逐句（当前句白色加粗 + 单词选中态、其余句与中文译文降级但实测对比度 5.7–8.3:1 达标）、5 个 tab、词查模式。
- 「我的」页本月收听卡（大字 3 组 + 7 日柱）、4 个快捷卡（收件箱/队列/历史/下载 + 角标）在 1.3× 字体下仍不破版。
- 设置搜索、分组、13 个 pane 的入口与返回手势（`BackHandler` 覆盖 Sheet）。
- 动效 token 化（FAST 140 / BASE 240 / SLOW 360 / PAGE 420 / STEP 26ms），`Motion.enabled()` 在系统动画缩放为 0 时去掉位移与回弹；按压为原地缩放 + 提亮（不改变布局边界）。
- 图标为自绘矢量 `MpIcon`，无 emoji 充当结构图标；状态栏/导航栏 inset 与 Dock 避让有处理（`statusBarsPadding` / `navigationBarsPadding`）。
- 多数列表有明确空态与出路（本地文件：导入音频 / 批量转写；队列：提示去单集页加入；搜索：最近搜索 + 上限说明）；加载/失败有反馈（阅读器加载、章节加载失败可重试）。
- 实测命中区多数达标 48dp（搜索「取消」48×47.7dp、清除 48×48dp、收件箱「✕」48×48dp 等）。

---

## 3. 偏差表

### High（6 项）

| # | 位置 | 原型 / 原则 | 当前实现（证据） | 严重度 | 具体修法 |
|---|---|---|---|---|---|
| H1 | 全部 `GlassSheet` 浮层：设置 13 pane（21 处）、播放器 8 处、阅读器 6 处、「全部功能」、分享、词表、视频等共 **47 处调用**（+1 处定义） | Scrim + 浮层必须隔离前景，底层文字不得与前景重叠（pro-max: `Scrim and modal legibility — measure the composed result`） | 截图 `s-play.png` / `s-ai.png` / `40-player-more.png` / `37-allfunc.png`：底层「本地模型 / 订阅与 RSS / 设置 / MyTranscript」与前景「默认倍速 / 1.2× 倍速 / 资料与工具」逐行叠字，眼镜可直接读出。源码 `CommonUi.kt:381-416`：scrim 仅 `Black 0.50`，sheet 填充 `0xE61A222A → 0xD40E1319`（83–90% 不透明）**再叠** `liquidGlassSurface`，等于把背后内容“洗”进前景 | **High** | 把 sheet 填充改为近实色（如 `0xFA10161C → 0xFA0A0F14`）或去掉 `liquidGlassSurface` 的内透叠层，只保留 top/bottom 高光边；scrim 提到 `0.62`；若想保留“玻璃感”，对 sheet 自身做 `glassBlur(24.dp)` 而非透底；改完在「设置→播放」「全部功能」「播放器更多」三处截图复核底层文字不可辨认 |
| H2 | 播放器底部动作条（`39-player.png`） | 原型 5 个动作块（倍速/睡眠/章节/队列/译文）在 390px 宽一屏完整展示；360dp 屏不得横向溢出 | 截图：第 5 块「译文」只露出左半，文字被切在屏幕右缘。源码 `PlayerScreen.kt:245-318`：每块固定 `width(62.dp)`、间距 8dp、外层左右 24dp（L106）→ 5 块需 `5×62+4×8+48 = 390dp > 360dp`，必然溢出 | **High** | 主操作条改 `Row(fillMaxWidth)` + 每块 `Modifier.weight(1f)`（去横向滚动）；超过 5 项才横滑，并补 `contentPadding(end = 16.dp)` + `endEdgeFade(24.dp)`。**验收**：360dp 与 390dp 两档 5 块完整无裁切 |
| H3 | 电台首页瓦片（`38-radio.png` vs `proto/radio.png`） | 原型每块都有品牌字标/台名（FIP、BBC World Service、NPR News…）；可识别性是信息流底线 | 首屏 15 块瓦片**仅 2 块**显示台名（NPO 3FM、Sveriges Radio P2）。其余只显示 24% 透明度的 2 字母缩写（`RP / NR / SW / DE / 国际 / SR…`），部分还压在瓦片边缘（`SR` 右半被裁、`国际` 左半被裁）。源码 `RadioScreen.kt:427` `showText = Big || (Mid && wide)`，`L481` 缩写 `alpha 0.24`——Mid 密度下窄块永远没有台名 | **High** | 所有瓦片底部常显台名（1 行 ellipsis，12sp 粗体 + 底部 0.58 黑渐变已有），缩写只做装饰并加 `fit`（`TextMeasurer` 按块宽缩字号，避免裁切）；宽块保留“正在播”次要行 |
| H4 | 海报墙「主播」分段（`23-wall-tab-shows.png` 对照 `25-wall-tab-hosts.png`） | 标签 = 内容；导航可预期（pro-max: `Predictable back / nav`） | 点「主播」后列表标题是 **「全部节目 · 15 个」**，行副标题是 `Audacy · 每天 · 美国`、`The New York Times · 每个工作日 · 新闻` 这类**出版方 / 频率 / 地区**，不是主播。源码 `WallScreen.kt:1441-1451` 与 `1562` 直接把 `WallSegment.Hosts` 映射到全部 `shows`，副标题取 `show.host/show.freq/show.cat` | **High** | 二选一：① 把该分段改名为「节目/全部节目」并让「节目」分段承担墙；② 真正按主播聚合（`show.host` 去重 → 主播行 + 节目数 + 最近更新），标题改「主播 · N 位」。必须让标签、标题、行内容三者语义一致 |
| H5 | 首页（「节目」墙）顶栏副标题、未选中分段、「继续收听」卡白字（`23-wall-tab-shows.png`） | WCAG 1.4.3：普通文字 ≥4.5:1；动态封面场景需强 scrim | 实测（`contrast.py`）：副标题「5 个新单集 · 5 个节目有更新」**3.39:1**；「继续收听」**3.44:1**；未选中分段「新 5」**4.37:1**。原因：顶栏暗化 `0xB3→0x8A`（`WallScreen.kt:93-98`）在亮红/白封面上不够；继续收听卡 scrim 顶部仅 0.55（`L111-115`）压在亮黄封面上 | **High** | 顶栏暗化提到 `0xD9→0xCC→0` 并把副标题/未选中项改用 `Tokens.T1`；继续收听卡顶部 scrim 提到 0.72 或给文案区单独加 `verticalGradient(0xCC000000→0)`；改后用同样取样脚本复测三处 ≥4.5:1。同步检查 `WallOverlayFadeBrushOff` 降级路径 |
| H6 | 播放进度条 `SeekBar`（`PlayerScreen.kt:720-774`） | pro-max: 语义原生控件、可访问性焦点可操作；Android 命中 ≥48dp | `Canvas + pointerInput` 手写：无 `semantics`、无 `progressBarRangeInfo`、无 `setProgress` 动作，TalkBack 完全读不到、也拖不了；命中高度仅 `30.dp`（L730）。拖动本身可用（手动实测） | **High** | 换成 Material3 `Slider`（`track`/`thumb` 自绘保持现有外观）或补 `Modifier.semantics { contentDescription="播放进度"; progressBarRangeInfo=…; setProgress{…} }`；外层触摸高度 ≥48dp；拖动时 `contentDescription` 读当前时间 |

### Medium（12 项）

| # | 位置 | 原型 / 原则 | 当前实现（证据） | 严重度 | 具体修法 |
|---|---|---|---|---|---|
| M1 | 横向滚动行末项：单集页动作条（`28-episode-or-tap.png`）、发现页分类 chips（`17-discover.png`）、电台 chips（`38-radio.png`）、搜索 chips（`09-search.png`）与卡片横滑（`17-discover.png`） | 无“切一半”的不可读控件；横滑需有端部提示/内边距（pro-max: `No horizontal scroll` 的移动端等价原则 + 视觉完整性） | 单集页「收藏」星星被切在右缘；发现页「商业」、电台「谈话」、搜索「文字稿库」贴边或裁切；发现页第 3 张榜单卡被切且标题剩 `The Dai…`。根因：`Row.horizontalScroll` + 左右 16dp padding 后**没有末尾留白/渐隐**（`DiscoverScreen.kt:132-144`、`Overlays.kt:1283-1294`）；单集页同理（`EpisodeScreen.kt:128`）；只有播放器加了 `endEdgeFade`（还因 H2 仍被切） | Medium | chips 行统一封装 `ChipRow`：`LazyRow(contentPadding = PaddingValues(horizontal=16.dp), arrangement=spacedBy(8.dp))`，保留 16dp 尾距；若 5–6 个能折行则改 `FlowRow`（发现页 6 个分类最合适）；卡片横滑统一在容器加 `endEdgeFade(28.dp)` 且首尾 `contentPadding(16.dp)` |
| M2 | 发现页「排行榜」卡片（`17-discover.png`） | 同一行卡片同字段对齐、基线稳定（pro-max: `Consistent spacing / alignment`） | 3 张卡标题 1 行 vs 2 行，导致「科技/喜剧/新闻」分类与「已订阅」按钮上下错位 1 行（约 44px），按钮高低不齐。源码 `DiscoverScreen.kt` `DiscoverRankCard`：`Text(maxLines=2)` 无固定占位，后面直接跟 `cat` 与 `PrimaryPill` | Medium | 标题区固定 `minLines = 2` + `heightIn(min = 32.dp)`（12sp×2 行），或整卡 `Column(Modifier.height(IntrinsicSize.Max))` 并把分类/按钮 `Spacer(weight(1f))` 推到底对齐；订阅按钮统一固定高度并底对齐 |
| M3 | 系统字体 1.3× 下的海报墙（`50-font130-wall.png` vs `23-wall-tab-shows.png`） | pro-max: `Dynamic Type / 最大系统字号支持不破版` | 瓦片标题被硬断词：`SmartLes` / 单独一行 `s`；`Casefile True Cri…`、`Programming Throwdown` 只露 `Programming`；「继续收听」标题与暂停按钮、「全部 ›」重叠，进度文字挤到边角（瓦片标题 `maxLines=2`、无自适应缩字；继续收听文案列未避让右侧按钮） | Medium | 瓦片标题用 `BoxWithConstraints + autoSize`（`TextMeasurer` 在 1–2 行内缩字号，最小 11sp 后 ellipsis）；「继续收听」文案列加 `padding(end = 72.dp)` 避让暂停键与「全部 ›」；1.3× 档回归首页/继续收听/单集行三处 |
| M4 | 面向用户的开发/实现文案 | pro-max `UX writing`：用用户语言表达状态与利益，不暴露内部字段与实现 | ① 发现页正文：`本页横滑为本地目录榜（按集数）；右上角可看 Apple Podcasts 22 地区公开榜。`（`DiscoverScreen.kt:184`）；② 下载页整段：`存储位置：fields/downloads · 文件名格式… · 未完成下载以 .part 文件名留存…HTTP Range…同步更新 tasks.json 与索引`（`35-downloads.png`）；③ 电台顶条：`使用本地离线电台目录 · 点此刷新在线目录`（`RadioScreen.kt:216`）；④ 设置 AI 接口：`密钥用 Android Keystore 的 AES-GCM 加密后只存本机…`（`s-ai.png`）；⑤ 自动刷新 pane：`enclosure / podcast:chapters / psc:chapter / feed URL / slug / OPML`（`s-rss.png`、`s-refresh.png`）；⑥ 阅读器：`在线真实文字稿`；⑦ 下载提示：`连文字稿一起存（files/transcripts）` | Medium | ①②③ 删掉技术说明（或改成一句用户收益：如「下载的音频保存在本机，删除任务同时删除文件」）；④ 改「密钥已加密保存在本机，界面不可查看，只在你点 AI 按钮时使用」；⑤ 改「有文字稿的集自动拉取」「用 OPML 导入其他播客应用」；⑥ 改「文字稿已就绪」；⑦ 去掉括号内路径。技术细节移到「关于→诊断信息」折叠区 |
| M5 | 图标语义复用与错配（`37-allfunc.png`、`16-me-scrolled.png`） | 同一层级图标一一对应语义（pro-max: `Contextual Semantics / Consistent icon family`） | 「笔记」用 **Info ⓘ**；「收件箱」与「收听历史」同用 Info ⓘ；「书签」与「摘录与笔记」同用 Book；「设置」与「主题外观」同用 Sliders；「全部功能」里"资料与工具"的收录纸也再用 Info | Medium | 在 `MpIconKind` 补齐并换用：收件箱→Tray/Inbox、收听历史→Clock、笔记→Note/Edit、摘录→Quote、书签→Bookmark、设置→Gear、主题外观→Palette；同一 glyph 只在同一含义出现 |
| M6 | 选中态 chip / 分段（`CommonUi.kt:251`、`43-search-typed.png`、`23-wall-tab-shows.png`） | 原型 `.seg button.on` 与选中的分类 chip 为 **白底 #fff + 黑字 #0a0a0b**；选中态必须一眼可辨（不能只靠极细底色差） | `FilterChip` 选中 = `White 0.16` 底 + T1 字 + 白 0.22 描边；未选中 = `Tokens.Card` + T2 字。实测底槽亮度：选中 (54,70,84) vs 未选中 (29,47,62)，区分弱，且选中项文字对比（9.7:1）反而低于未选中（12.7:1），视觉重心没有落在选中项；墙分段选中态同样是 `0x2BFFFFFF` 白字 | Medium | chip/分段选中态对齐原型：背景 `Tokens.T1`、前景 `Tokens.Ink`、描边去掉；`animateColorAsState` 保留 140ms；`popWhenSelected` 保留。改完复核首页分段、发现页分类、搜索 5 chips、单集筛选 4 chips |
| M7 | 「我的」→ 队列 / 历史 / 统计 / 本地文件 / 收听模式 → 返回（实测 `33-queue.png` 后按返回） | pro-max `Predictable back / Back behavior`：返回上一层，不跳层 | 返回直接回到海报墙首页，**「我的」被一起关掉**；用户想连看两个统计/功能必须重新点开「我的」再滚到原位置。根因：从 Me 跳转前调用了关闭 Me（`vm.closeOverlay()` 类逻辑），Me 不在返回栈 | Medium | 进二级页时保留 Me 层（只把 `Screen` 设为子页），子页返回回到 Me 并恢复其滚动位置；若确实要关 Me，则二级页左上角返回应给明确「返回首页」语义而不是箭头 |
| M8 | 设置首页列表（`07-settings.png` vs `proto/settings.png`） | 原型：单张分组卡，行 = 图标方块 + 标题 + **右侧单行摘要** + `›`；信息密度高、一眼扫完 | Android：12 行平铺无分组卡、无右侧摘要，标题下方挂第二行说明（`更多分组、开启后显示、多字段…` 等被 `…` 截断），首屏 8 行只露出 7 行半，最后一行被底边切一半 | Medium | 对齐原型：把设置项包进 1–2 张圆角分组卡；状态摘要挪到右侧单行（≤6 字：`1.0× · 睡眠关`、`6 个节目`、`已配置`）；删掉每行第二行说明或只在当前值需要时展示；首屏完整显示整行，底部给 `20dp` 余量 |
| M9 | 播放器封面与竖向节奏（`39-player.png` vs `proto/lyrics.png`） | 原型封面 ≈ 屏宽 81%（316/390）、占屏高 37%；播放器首屏由封面主导 | Android 封面 `318dp.coerceAtMost(maxWidth-48).coerceAtMost(maxHeight*0.34f)`（`PlayerScreen.kt:97-99`）→ 在 360×640dp 实机只有 **217dp（60% 宽）**；屏幕底部（动作条以下）留出约 50dp 空带，主体偏小、重心下坠 | Medium | 上限改为 `maxWidth - 48.dp` 与 `maxHeight * 0.42f` 取小（360×640 下约 269dp，≈75% 宽），`Column` 改用 `Arrangement.SpaceBetween` 把动作条锚到底部（保留 `navigationBarsPadding`），减少底部死区；改完同尺寸双图对照原型 |
| M10 | 收件箱「✕」移除按钮（`ui-inbox.xml`） | 图标按钮必须有可读名称（pro-max: `Icon controls have an accessible name`） | 实测节点 `text=["✕"] content-desc=[] clickable=true [883,427][1027,571]`；TalkBack 会读成“乘号”，不说明动作是“忽略/移除” | Medium | 加 `contentDescription = "忽略这条更新"`（行内多个时带节目标题），视觉保持 ✕；队列里的移除按钮（`33-queue` 说明里提到 ✕）同样复核 |
| M11 | 阅读器「查词模式」提示（`01-now.png`） | 悬浮提示/Toast 不应长期遮挡正文且需可关闭（pro-max: `Sticky UI and overlays do not obscure content / focus`） | 白色胶囊 `查词模式：点文字稿里的任意英文单词` 常驻阅读区下方，盖住 3 行正文（`world… / b…` 被完全挡住），左侧图标像一个未勾选复选框（实为模式示意），且无关闭按钮（`vm.toast` 驱动，实测到第二次截屏仍在） | Medium | 改为 2.5s 自动消失的 Snackbar，位置放在 tab 栏下方/顶部状态条而不是正文上；或改成可点击关闭的 mode bar（「查词中 · 点击退出」），图标换成真正的词/词典图标，不要用方块 |
| M12 | 底部 Dock / 搜索 FAB 在静止首屏遮挡可点内容（`18-discover-scrolled.png`、`28-episode-or-tap.png`、`39-player.png` 无） | pro-max: 固定栏与内容共存：滚动内容不得被固定条遮住操作（`Scroll and fixed element coexistence`） | 发现页「本站目录」行右侧的「已订阅」按钮正好压在搜索圆钮下方（不可见亦不可点）；单集页首屏「重新检索章节 / AI 生成章节」两枚按钮整排被 Dock 胶囊压住；海报墙底部瓦片文字被 Dock 遮挡 | Medium | 单集页把「章节」区操作按钮上移/在首屏留出 Dock 高度安全区（初始 `paddingBottom` 由 Dock 高度驱动，而非仅列表末尾 132dp）；发现页本站目录行改为左文右按钮时按钮右缘再内收（`end = 84.dp`）避开 FAB；或把搜索按钮并入 Dock 胶囊内，取消独立 FAB |

### Low（6 项）

| # | 位置 | 原型 / 原则 | 当前实现（证据） | 严重度 | 具体修法 |
|---|---|---|---|---|---|
| L1 | 返回/分享圆钮与 FilterChip 命中区（`ui-show.xml` 实测） | Android 命中区 ≥48×48dp（pro-max Touch Target） | 返回/分享 `48×43dp`；页内 chips `52×45dp`、`65×45dp`；墙分段每项 40dp 高（可点但低于 48） | Low | 统一 `Modifier.heightIn(min = 48.dp)` 或外层 `minimumInteractiveComponentSize()` 包一层不改视觉尺寸；分段把行高从 40dp 提到 44dp、用 `padding` 补足命中区 |
| L2 | 阅读器加载态（`41-reader.png`） | 同一状态只出现一次、有明确进度感 | 顶部状态条 `How We Made Your Mother · 正在加载文字稿…` 与页面中央 `正在加载文字稿…` 重复展示；中央只有 spinner 无骨架 | Low | 顶部只显示来源（`文字稿 · 加载中`），中央给 3 行文本骨架占位；加载完成后再显示「文字稿已就绪」状态条 |
| L3 | 队列空态说明（`33-queue.png`） | 指引应指向真实可用控件（pro-max `Forms & Feedback`） | 文案 `点 ≡ 或 ↑↓ 可调整顺序，✕ 移出队列` 使用文本符号描述实际不存在的图标（列表为空时也无从验证） | Low | 改为「长按拖动排序 · 左滑移除」并在有内容时直接展示对应图标按钮；若无手势就提供真实按钮 |
| L4 | 统计页柱状图（`30-stats.png`） | 图表基本可读：坐标/数值/空值不靠交互 | 7 根柱无刻度无数值，6 天为 0 只画一条灰色短横线，与极小值无法区分；说明写「点柱子看当天合计」需点击才可读 | Low | 柱顶显示分钟数（或选中态默认展示今天）；0 值统一用浅灰空槽而非短横线；给 y 轴上限标注一个刻度 |
| L5 | 「全部功能」面板与「我的」列表入口重复（`37-allfunc.png`、`16-me-scrolled.png`） | 信息架构去重：同一目的地一个主入口 | 笔记/书签/摘录/下载/设置/统计与回顾/收藏/收件箱/历史在「我的」与「全部功能」两处重复出现，且图标还各用一套 | Low | 保留「我的」四大分组（浏览/资料/数据/应用）为唯一主入口；「全部功能」只放不常用的（插件、词表、关于、诊断），或直接删去该面板入口 |
| L6 | 电台头计数与杂项（`38-radio.png`） | 数字格式与简洁 | `37438 个台 · 直播` 无千分位；`全部 37438` chip 同样；刷新提示条在原型中不存在 | Low | 改 `37,438 个台`；刷新动作收进右上角「…」菜单或下拉刷新，删掉常驻提示条 |

---

## 4. 缺失项 / 多余项

**缺失**
- 播放器进度条的无障碍语义与可调节动作（H6）。
- 电台瓦片的台名（H3）；广播瓦片的“正在播”只在宽块出现（原型每块均有名称）。
- 设置项右侧摘要（原型有，Android 没有，M8）。
- 取消/关闭/忽略类图标按钮的统一可读名称（M10 的收件箱 ✕；其余已覆盖）。
- 加载骨架（阅读器等，L2）。

**多余**
- 发现页「本页横滑为本地目录榜…」整行说明（M4）。
- 下载页 `fields/downloads / .part / tasks.json` 开发说明卡（M4）。
- 电台顶部「使用本地离线电台目录 · 点此刷新在线目录」常驻条（M4 / L6）。
- 「全部功能」与「我的」重复的功能格子（L5）。
- 阅读器顶栏与页面中央重复的加载文案（L2）。

---

## 5. Top 3 优先修复（影响 × 成本）

1. **GlassSheet 材质实色化 / 自带模糊（H1）** — 1 个公共组件、47 处调用一次收敛；当前所有设置面板、播放器/阅读器菜单都在“透字”，是整 App 质感与可读性最大扣分项。成本：低（改 `CommonUi.kt:381-416` + 回归 3 张截图）。
2. **播放器首屏修正（H2 + H6 + M9）** — 同一文件内完成：动作条 5 等分（不再切「译文」）、SeekBar 换可访问实现、封面尺寸上限放宽到 `maxHeight * 0.42`。核心页一次解决溢出、无障碍、比例三件事。成本：中（`PlayerScreen.kt`，需双尺寸截图 + TalkBack 冒烟）。
3. **首页 / 电台首屏可读性与识别性（H5 + H3）** — 墙顶栏/继续收听 scrim 提暗 + 电台瓦片台名常显（含缩写自适应不裁切）。这是用户打开 App 最先看到的两个页面，且都能用“取样脚本 + 同尺寸截图”客观验收。成本：中低。

> 紧随其后：H4「主播」Tab 语义错配（改名或真聚合，决策成本 > 实现成本）；M6 选中态白底黑字（一次改 `FilterChip` + 墙分段，4 处页面齐变）。

---

## 6. 证据索引

| 类别 | 文件 |
|---|---|
| 实机截图（1920×1080） | `out/android-audit/00-current.png` … `43-search-typed.png`、`50-font130-wall.png`、`51-font130-me.png`、`s-*.png`（设置 8 个 pane） |
| 原型渲染（390×844） | `out/android-audit/proto/wall.png`、`lyrics.png`、`radio.png`、`settings.png`、`discover.png`、`show.png`、`episode.png`、`me.png`、`stats.png` |
| UI 层级（uiautomator） | `out/android-audit/ui-*.xml`（me / discover / show / stats / localfiles / inbox / radio / reader-more / search） |
| 对比度取样 | `out/android-audit/contrast.py`、`contrast2.py`（WCAG 相对亮度公式，取文字框最亮像素 vs 邻近背景中位数） |
| 关键源码 | `ui/CommonUi.kt`（GlassSheet 342-416、FilterChip 251、cleanClick 108）、`ui/PlayerScreen.kt`（artSize 97-99、动作条 245-318、SeekBar 720-774）、`ui/WallScreen.kt`（顶栏 93-115 / 238-289、Hosts 1441-1451 / 1562）、`ui/RadioScreen.kt`（提示 216、瓦片 427 / 481）、`ui/DiscoverScreen.kt`（chips 132-144、说明 184、RankCard）、`ui/EpisodeScreen.kt`（动作条 128、底部 81）、`ui/Overlays.kt`（搜索 1215-1294） |
| 复现命令 | `node shot.mjs --q "only=phone&route=wall" out.png`（原型）；`adb -s emulator-5554 exec-out screencap -p > x.png`；`python out/android-audit/contrast.py` |

> 说明：系统字体缩放已恢复为 1.0；未改动任何业务代码；截图与脚本均在 `out/`（gitignore）。
---

## 4. 修复记录（2026-12-22 当日闭环，逐项独立 commit、未 push）

全部 High 6 / Medium 12 / Low 6 已落地，共 12 个 commit：

| 项 | 状态 | 提交 | 落地点 |
|---|---|---|---|
| H1 浮层半透明穿透 | 已修 | ecb9a65 | CommonUi GlassSheet 改实色渐变 + scrim 0.60 |
| H2 播放器动作条 | 已修 | 6b4d691 | PlayerScreen 主操作 5 等分 / 次操作 3 等分两行 |
| H3 电台瓦片台名 | 已修 | 5b147dc | RadioTile 台名常显 + monogram 换行缩字 |
| H4 「主播」分段语义 | 已修 | 386b3d9 | 改名「全部」，与「全部节目 · N 个」一致 |
| H5 墙顶栏对比度 | 已修并复测 | 386b3d9 / 945a992 | 副标题 9.65:1、未选中分段 6.29/11.75:1、继续收听 4.62:1、「全部›」改黑底承托 |
| H6 SeekBar 无障碍 | 已修 | 6b4d691 | 48dp + contentDescription/stateDescription/rangeInfo |
| M1 chips 统一折行 | 已修 | 5b147dc / c4f3fb1 / acc1534 / 7dd2fa9 | 电台、发现、单集、搜索范围与试试 chips 全 FlowRow |
| M2 榜单卡按钮不齐 | 已修 | c4f3fb1 | 标题 minLines=2 固定两行 |
| M3 1.3× 墙断词/撞键 | 已修 | 386b3d9 | AutoFitWallTitle 按宽缩字；HeroCell 右让 38dp |
| M4 开发文案 | 已修 | 5b147dc / 6b4d691 / acc1534 / c4f3fb1 / 706ff61 / 4b50bc7 / cf7e083 | 发现、下载、设置全 pane、关于、阅读器状态、单集、电台、播放器 |
| M5 图标语义 | 已修 | 7dd2fa9 | 新增 Inbox/Note/Bookmark/Quote/Palette/Gear 并替换 |
| M6 选中态对比 | 已修 | ecb9a65 / 386b3d9 | FilterChip 与墙分段均为白底 Ink 字 |
| M7 我的→子页返回 | 已修 | 7dd2fa9 | reopenMeOnBack 恢复 Me 层 + 列表滚动位置（实机验证） |
| M8 设置主列表 | 已修 | cf7e083 | 3 张分组圆角卡 + 右侧单行摘要 + › |
| M9 播放器封面比例 | 已修 | 6b4d691 | artSize ≤ maxHeight*0.42 |
| M10 收件箱 ✕ 语义 | 已修 | 706ff61 | contentDescription「忽略这条更新：集名」 |
| M11 查词 toast 遮挡 | 已修 | 4b50bc7 | 改顶部可关闭模式条 |
| M12 底栏遮挡 | 已修 | c4f3fb1 / acc1534 | 发现目录行右让 76dp；单集首屏上移、底部留白 156dp |
| L1 触控目标 | 已修 | 5d591bf | CircleButton/FilterChip 外层 48dp 命中区，分段行 44dp |
| L2 阅读器加载态 | 已修 | 4b50bc7 | 顶部只示来源，中央 3 行文本骨架 |
| L3 队列空态符号 | 已修 | 706ff61 | 箭头/✕ 补语义，假手柄 ≡ 改序号 |
| L4 统计柱状图 | 已修 | 706ff61 | 默认选今天、柱顶分钟数、0 值空槽、最高刻度（实机验证） |
| L5 全部功能重复 | 已修 | 7dd2fa9 | 只留不常用入口与正在播放快捷 |
| L6 计数格式 | 已修 | 5b147dc | formatCount 千分位 |

验收：:app:testDebugUnitTest :app:assembleDebug --offline 通过；emulator-5554 安装实机走查墙 / 我的（含子页返回与滚动恢复）/ 统计 / 设置主列表与播放面板 / 播放器，截图证据在 out/android-audit/v2-*.png。