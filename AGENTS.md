# AGENTS.md — 给下一位接手者（人或 agent）的仓库手册

> 先读这一页，再读 `docs/ARCHITECTURE.md`。规则不是风格偏好，是踩过坑之后的最低成本路径。

## 1. 这是什么

`gpui-probe` 用 [GPUI 0.3](https://github.com/zed-industries/gpui) 复刻 MyTranscript 桌面端，
**18 个页面 + 设置 13 个 pane + 播放器/阅读器/浮层**，视觉与交互对照真壳 `D:\MyTranscript`
逐页验收。数据只读真壳的 `catalog.json`，不写回。

## 2. 命令（Windows / PowerShell）

```powershell
$env:CARGO_TARGET_DIR='D:\gpui-target'   # 目标目录必须纯 ASCII
cargo build --bin app                     # 构建
D:\gpui-target\debug\app.exe              # 运行（MYT_PAGE / MYT_THEME 等可落位，见 README）

cargo test -p mt-core                     # 领域层单测：0.0s，改逻辑先跑这个
cargo test --workspace                    # 全部单测
cargo fmt --all                           # 格式化（提交前必须）
cargo clippy --workspace --all-targets -- -D warnings   # 静态检查（有告警即失败）

pwsh -File tools/snap.ps1 -Page reader -Theme console -At 600 -Out out/probe/x.png -SettleMs 6000
node tools/gate.mjs --reuse               # 逐页叠图门禁（读 out/gate 已有截图，几秒）
node tools/gate.mjs                       # 重截全量门禁（约 2 分钟；单 pwsh 批次 + 默认 settle 1600ms）
node tools/stale.mjs                      # 截图是否比源码旧（--reuse 绿灯的前提）
pwsh -File tools/verify.ps1               # fmt + clippy -D warnings + test + audit + stale + gate 一条命令
```

## 3. 目录与依赖方向

```
crates/mt-core/       领域层：模型 / 解析 / 格式化 / 存档 schema+migrate
                      只允许 std + serde + serde_json；禁止 gpui / 网络 / fs / 全局可变状态
src/
  data.rs             读 catalog.json（IO），模型与解析 re-export 自 mt-core
  store.rs            原子写盘、坏档隔离（schema 在 mt-core）
  feed.rs             RSS / Apple 搜索 / radio-browser 纯网络解析（缓存/线程在 services/feed.rs）
  events.rs           后台线程 → UI 的**唯一**回传通道：`AppEvent` / `Task` / `Bus` / `StreamEnd`
  audio.rs / asr.rs / translate.rs / video.rs / audiograph.rs / art.rs
                      媒体与外设服务（线程 + 通道，不碰 UI 树）；art/asr 的状态是实例（Art / Engine 探测），挂在 Runtime
  motion.rs           动效表（hover/fade/ratio）：`Motion` 实例由 Runtime.motion 持有，不再用模块级静态表
  error.rs / probe.rs 统一错误 `AppError` / `AppResult`；环境变量统一走 `probe::var/var_os/on/flag/num`
  theme.rs / ui.rs / icons.rs / layout.rs / place.rs / form.rs / floatwin.rs / winchrome.rs / sharecard.rs
                      UI 基础设施：语义色板、组件、几何、输入法、窗口装饰
  state/              prefs（落盘偏好）/ library（内容库）：可脱离窗口构造，落盘映射唯一入口
  pages/              每页的 `impl AppState` 渲染函数 + 页面通用组件 common.rs
  settings.rs         设置页 13 个 pane（含 OPML 导入导出）
  player.rs           全屏播放器 / 阅读器 / 单集页 / 浮层
  app.rs              应用外壳：AppState、路由、顶栏侧栏、播放状态机、tick、save/restore
  app/dispatch.rs     收 `AppEvent` 的唯一分发点（`drain_events` / `on_event`）
```

依赖只能向下：`pages/player/settings/app` → `ui 基础设施` → `services` → `mt-core`。
反向引用（mt-core 依赖 gpui、store 依赖页面）一律拒绝。

## 4. 状态所有权

`AppState` 是唯一根视图，但字段按域分组（进行中，见 `docs/ARCHITECTURE.md` §4）：

- **prefs**：用户偏好，必须能完整映射进 `store::Saved`（落盘 JSON 形状由 mt-core 定）；
- 访问器：`x()` 读、`x_mut()` 写，都在 `src/state/{prefs,library,ui,runtime}.rs`；
- **data**：目录 / 队列 / 订阅 / 书签 / 笔记 / 播放列表，纯数据，可直接构造做测试；
- **ui**：页面 / 浮层 / 焦点 / 草稿 / 几何快照，**不落盘**，换窗口可丢；
- **runtime**：音频线程、通道、定时器、封面缓存（`rt.art`）、动效表（`rt.motion`）、网络缓存（`rt.feed`）、译文缓存（`rt.tr_cache`）、写档器（`rt.writer`）、ASR 引擎缓存（`rt.asr_engine()`），只允许外壳层碰；全部是实例，可脱离窗口/测试独立构造。

四个域结构体的字段**全部私有**，只经各自 state 文件末尾的访问器读写：读 `self.prefs.speed()`、
写 `*self.prefs.speed_mut() = v`（集合用 `self.library.queue_mut().push(..)`，嵌套字段如
`self.ui.study_mut().open = true`）。新增状态字段照同一模式补访问器（`cargo check` 会拦住绕过）。
嵌套会话结构体（`StudySheet` / `Practice` / `AskPanel` 等）仍是普通数据，字段保持 `pub`。

页面函数只读状态 + 调 `self.xxx()` 方法改状态；禁止在页面里直接 `store::save()`、
直接开线程、直接发网络请求。

## 5. 改一页的流程（DoD）

1. **量**：真壳 CSS 选择器 / 截图为唯一事实源（`shots/*-1120.png`），不靠目测。
2. **写**：一次只动一个可验收面；颜色走 `Palette`，尺寸走 `layout.rs`，不写裸十六进制/裸 1120。
3. **单测**：纯算法必须能在 `cargo test -p mt-core` 或 `--lib` 里覆盖。
4. **门禁**：`node tools/gate.mjs --only=<ref>` → 全量 `--reuse` 不劣化。
5. **交互实测**：坐标点击 + 截图，确认「点了有反应、值真的变了、浮层能开能关」。
6. 快照留在 `out/gate/`，不提交；`shots/` 只有真壳参考图，别混入我们自己的截图；唯一例外是 `shots/self/`（无真壳参考帧的**回归基线**，文件名带 `self-` 前缀，用 `node tools/gate.mjs --update-self` 重写）。

## 6. 调试

- `MYT_GEO=1`：打印视口/侧栏/可用宽，排查版心被裁。
- `MYT_*` 环境变量表见 README「跑起来」；注入值**不写回** `state.json`。
- 坏档：`%LOCALAPPDATA%\myt-gpui\state.json.bad-<ts>` 是隔离下来的原文，不要删。
- 崩溃/卡顿先看 stderr 的 `[T]` 启动分段计时（catalog / state / restore）。

## 7. 不要做的事

- 不要在 `mt-core` 里 `use gpui` 或读文件；不要把 `AppState` 再塞新的全局字段。
- 不要在页面里写死 `1120/1440/1068` 或色值；`layout.rs` / `theme.rs` 是唯一出口。
- 不要新增 `OnceLock<Mutex<...>>` / `static Mutex` 式全局可变缓存：进程级状态做成结构体实例挂 `Runtime`（`rt.art` / `rt.motion` / `rt.feed` / `rt.tr_cache` / `rt.writer`），测试可独立构造；`OnceLock` 只留给纯不可变/初始化闩（`store::dir()` 路径缓存、`Writer` 的 `worker` 闩、启动计时 `T0`）。
- 不要为新的后台任务再开 `mpsc`：加一个 `AppEvent` 变体（`src/events.rs`）+ `app/dispatch.rs`
  里一个 `match` 分支；需要「在飞」判断就加 `Task` 变体。多块流用 `StreamEnd` 发结束事件，
  不要靠「发送端断开」。
- 不要为了「看起来对」调门禁阈值；先怀疑门禁的 crop / 背景是否同态。
- 不要把一次性脚本、截图、日志放在仓库根；`out/` 是唯一垃圾场（已 gitignore）。

## 8. 安卓壳（`android/`）

Kotlin/Compose 薄壳与共享内核同仓；Rust 纯逻辑在 `crates/mt-core` / `crates/mt-mobile` / `crates/mt-mobile-jni`，界面按 `D:\MyTranscript\prototypes\cover-tint-2026` 原型。

```powershell
pwsh -File tools/build-mobile-core.ps1 -Abis x86_64,aarch64 -Profile release   # 交叉编译 .so → android/app/src/main/jniLibs（gitignore）
cd android; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --offline -q # JVM 单测 + APK
cargo test -p mt-mobile; cargo clippy -p mt-mobile -p mt-mobile-jni --all-targets -- -D warnings
```

- `jniLibs/*.so` 与本机 gradle 缓存、`app/build` 都不入库，一律由上面的脚本重新生成。
- Android 侧每个能力都先走 `RustCore`，失败 / JVM 单测无 `.so` 时回退 `*Kotlin()`；新增能力保持同一模式并补 `RustSelfCheck` 真机对比项。
- 共享解析口径以 `mt-core` 为准，别在 Kotlin 回退里另立规则。

## 9. UI 巡检协议（结构化双图对照）

> 每次 UI 巡检 / 打磨 / 验收都按这个 prompt 工作，避免只看"大概像"。

**角色**：资深设计工程师 + 视觉 QA。以真壳为唯一设计参照，同时查看真壳截图与实现截图，结合真壳 CSS / DOM / JS 源码验证，不凭印象。

**六维逐项检查**（每项标 OK / 需修 / 问题）：
1. **布局与网格**：容器宽高、padding / margin / gap、列宽比例、对齐、首屏折叠位置、响应式断点。
2. **字体与层级**：字号、行高、字重、字距、标题/正文/辅助信息层级、截断与换行。
3. **颜色与材质**：背景、玻璃、边框、圆角、阴影、不透明度、hover 色；主题之间分别取 token（LiquidGlass 深玻璃 ≠ Glass2 浅玻璃）。
4. **组件与状态**：按钮、输入框、卡片、列表行、空态、加载、错误、禁用、选中、hover / focus。
5. **内容边界**：超长标题、空数据、单条 / 大量条目、无图回退、特殊字符。
6. **交互与动效**：可点性、状态反馈、转场衔接、60fps 流畅度、键盘/焦点可达性。

**输出格式**：
- 精确匹配项；
- 偏差表：`位置 | 真壳 | 当前实现 | 严重度(Critical/High/Medium/Low) | 具体修法`；
- 缺失项 / 多余项；
- 保真度评分 X/10；
- Top 3 优先修复（影响 × 成本排序）。

**硬规则**：
- 每条结论必须能从截图或真壳源码验证；缺输入就标注待确认，不脑补。
- 保留的自定义功能也必须对齐真壳视觉语言，不能用"功能不同"跳过样式对照。
- 修复后必须回归：`fmt` → `clippy` → `test` → `build` → 同尺寸回归截图；连续操作按 60fps 逐帧抽查。
- 每项独立 commit，不自动 push。

### 9.1 质感增强层（1:1 对齐之后再叠加）

> 用于对齐完成后的"最后一公里"打磨；**保真优先于炫技**，仅采用不与真壳冲突的细节提升。

1. **玻璃/材质折射**：半透明面板不只靠透明度，加 1px 内高光/内阴影模拟边缘折射（如顶部 inset 高光）；面板透明度分层（5% / 8–12%），不把半透明卡嵌套进半透明卡；文字必须分别放到背景最亮/最暗处检查对比度。
2. **层级与阴影**：用 2–3 层柔和阴影（接触阴影 + 环境阴影 + 内高光）替代单一硬阴影；同心圆角（外圆角 = 内圆角 + 内边距）；双包边（outer shell + inner core）只在真壳确有此结构时使用。
3. **字体精度**：标题紧行高、正文松行高；大写微标签加字距；数字用等宽/表格数字保持列对齐；极性与字重对比拉开层级，不靠多加颜色。
4. **间距节奏**：统一 4/8px 节奏与区块大留白，图标与文字基线对齐，微调内边距让卡片"有呼吸"；对照真壳像素，不凭感觉放大。
5. **氛围背景**：在既有调色板内做柔和渐变/光晕，必要时叠 2–4% 透明度细颗粒；禁止引入网页模板常见"紫蓝 AI 渐变"、无关装饰和过多强调色。
6. **微交互**：悬停上浮 1–2px/轻微提亮、按下 scale 0.98 物理反馈、150–300ms 自定义缓动；入场 staggered 只用于有意义的首屏；全部改动必须 60fps 验证。
7. **红线**：不因"高级感"改字体族/主色/布局骨架；不照搬网上的具体 hex、字体与装饰；所有材质和动效都翻译回我们的 `Palette` token 与真壳 CSS 依据。

### 9.2 文案与去 AI slop 原则

> **Avoid unnecessary secondary labels and descriptions. Let the layout do the explaining.**

- 界面让标题、分段条、图标、状态值与布局自己表达信息；不要用副标题、口号、操作说明、空态教程、技术脚注弥补层级问题。
- 删除多余的 `supporting` / helper / description 文案：不重复解释控件、不把操作写成说明书、不暴露内部实现术语（RSS / GPU / VDOM 等）；保留功能性标签、真实错误、必要确认和可访问性描述。
- 空态只保留当前状态（如「还没有下载。」），不再教用户一步步怎么操作；允许布局和已有按钮自解释。
- 用户只说「丑 / 像说明书」时，优先做现有原型的文案减法与实现偏差修复，不自行另起视觉方向或换配色。
