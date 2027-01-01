# 动效审计 Rubric

用于让 AI 审计 MyTranscript（GPUI 桌面端 + Android）的动效。配套工具：

- `node tools/motion-audit.mjs [--json]`：静态契约体检（确定性规则，已进 `tools/verify.ps1`，零设备依赖）。
- `node tools/motion-evidence.mjs [选项]`：真机/模拟器场景证据采集（录屏、逐帧图、接触表、逐帧差值曲线、`gfxinfo framestats` 指标、AI 可读报告）。

AI 不直接看单张截图猜运动，也不做“好不好看”的自由评审；只对照下面的 rubric，对**帧序列 + 数值曲线 + 源码**下结论，每条结论必须带证据。品味类问题（节奏、夸张度）以现有 `Motion.*` token 与同角色既有实现为准（历史克制原型见 `out/motion-restraint-prototype-2026-12-27/index.html`，若存在）。

## 1. 采集证据

```powershell
# 静态规则（每次提交必跑；verify.ps1 已包含）
node tools/motion-audit.mjs

# 采集场景：默认 tools/motion-scenarios.json；--both = 每个场景跑 normal + reduced 两遍
node tools/motion-evidence.mjs --device=emulator-5554 --out=out/motion-audit --both

# 只跑某个场景 / 只跑减弱动效
node tools/motion-evidence.mjs --only=tab-switch --reduced
```

场景文件优先用语义定位（`text` / `textContains` / `desc` / `descContains`，脚本通过 `uiautomator dump` 找节点中心，可用 `dx` / `dy` 按屏幕宽高比例偏移锚点，例如以迷你条按钮为锚点退到条身；同文案出现在多处时可用 `yMin` / `yMax`（0..1 屏幕高度比例）限定纵向区域，例如底部导航与页面内容同名），同时保留 0..1 相对屏幕坐标 `x`/`y` 作跨设备回退；不写死像素。动作支持 `tap` / `longpress` / `swipe` / `key` / `inputText`（`value` 为 ASCII 文本，输入到当前焦点控件）/ `sleep`，录制前会先预演动作序列缓存语义坐标（避免录制中 dump 的空档拉长视频），新场景先用 `--only=<name>` 单跑确认命中。脚本自动完成：保存/恢复系统动画倍率 → 强制停止并启动 App → 重置 `gfxinfo` → `screenrecord` → 按脚本执行操作 → 拉取视频 → 抽帧 / 接触表 / 逐帧差值 → 解析 `framestats` → 输出报告；真机 `screenrecord` 若提前截断（视频盖不到最后动作）会判失败并自动重试一次。

每个场景变体输出到 `out/motion-audit/<场景>/<normal|reduced>/`：

| 文件 | 用途 |
|---|---|
| `report.md` | 给 AI 的场景说明 + 自动指标 + 审计问题 |
| `contact.jpg` | 带时间戳的接触表（默认 5×4，最多 20 格），看连续性、方向、层次、残影 |
| `frames/f-0001.jpg` … | 30fps 抽帧（360 宽），需要逐帧核对时按 `frames.tsv` 取 |
| `frames.tsv` | 帧号、相对时间（ms）、文件名 |
| `activity.tsv` | 相邻帧差值曲线（`tblend` + 亮度绝对差 YAVG）：首动 / 落位 / 跳变 / 残影的数值证据 |
| `metrics.json` | 视频信息、帧耗时分位、掉帧数（超 `FrameDeadline`）、活跃帧间隔、画面变化峰值/活跃终点、操作时间线 |
| `framestats.txt` / `gfxinfo-summary.txt` | 原始帧统计与系统汇总 |
| `timeline.json` | 操作相对录制起点的毫秒时间线（约 ±200ms） |
| `logcat-errors.txt` | 录制窗口内 FATAL / AndroidRuntime / ANR 等错误行 |

顶栏 `out/motion-audit/index.md` 汇总所有场景，可直接和 `docs/motion-rubric.md`、相关源码一起交给 AI。

## 2. 动效 token 基线

以 `android/app/src/main/java/com/myt/cover/ui/Motion.kt` 与 `src/motion.rs` 为唯一真源，本表只做审计对照（token 变更时同步本表）：

| 角色 | Android token | 参考值 | 60Hz 中间帧预期 |
|---|---|---|---|
| 按压反馈 | `Motion.PRESS` | 140ms | ≥ 8 帧 |
| 原子微交互 | `Motion.FAST` | 150ms | ≥ 9 帧 |
| 退出 | `Motion.EXIT` | 180ms | ≥ 10 帧 |
| 控件状态 | `Motion.CONTROL` | 200ms | ≥ 12 帧 |
| 内容变化 | `Motion.CONTENT` | 220ms | ≥ 13 帧 |
| 页面/转场 | `Motion.BASE` / `PAGE` | 280ms | ≥ 16 帧 |
| 骨架→内容 | `Motion.REVEAL` | 300ms | ≥ 18 帧 |
| 列表入场 | `Motion.SLOW` | 400ms | ≥ 24 帧 |
| 主题/染色 | `Motion.TINT` | 460ms | ≥ 27 帧 |
| 进度/拖动跟随 | `Motion.SEEK` | 540ms | Linear，仅跟随 |
| 空态进入 | `Motion.EMPTY_IN` | 360ms | ≥ 21 帧 |
| 循环 | `AMBIENT_LOOP` 1800 / `DOT_LOOP` 620 / `BREATH` 560 / `WAVE_LOOP` 2400 | — | 持续任务用；关闭动效必须静止 |

- 缓动：`Motion.Std`（ease-in-out）、`Decel`（进入/落位）、`Accel`（退出）、`Breathe`（对称循环）、`Emphasized`（弹层/菜单）、`Linear`（仅进度/循环/旋转）。
- 弹簧：`Motion.Spring.Snappy` 0.78/500、`Settle` 0.86/300、`Drag` 1.0/300、`Bouncy` 0.60/400；Matter `Enter` 0.86/190、`Settle` 0.92/270、`Drag` 0.80/210。
- 错峰：`Motion.STEP` 16ms，`MAX_STAGGER` 4（总错峰 ≤ 64ms）；`REST_DELAY` ≤ 260ms。
- GPUI：hover 弹簧 520/46（约 200ms 落位、近临界阻尼），chrome/海报墙 300/34，`spring_fill(t)` 把 0.4s 弹簧压缩进任意窗口且端点精确；hover 渐变时间常数 0.044s、收尾窗口 0.30s。
- 指尖/按压态：`animateContentSize` 等尺寸动画应带 `animationSpec`（`Motion.Spring.SettleSize` / `Motion.BASE`）且受动效开关保护；存量无参 `animateContentSize()` 尚未纳入静态门禁，审计发现按 P2 记录。

## 3. 场景分类与判据

对每个场景只按它所属的类别检查对应条目，不要把反馈类硬套成页面转场。

### A. 反馈（press / hover / toast / badge / 选中态）

- 必须有中间帧：按压/微交互在 60Hz 下 ≥ 8 帧，不允许 1–2 帧瞬切（除非 reduced-motion）。
- 时长落在 token 期望内：`PRESS`/`FAST`/`EXIT` 约 140–200ms，不允许 > 300ms 的“黏手”反馈。
- 抬起 / 移出后必须回落到常态，终态与无动效时像素一致（无明显残影、色差）。
- 快速连点 / 快速移入移出：状态跟最近一次意图，不卡在中间态，不叠加重复动画。
- GPUI 悬停只允许 `motion::hover_wash` / `hover_fade` / `hover_color` / `hover_lerp`（`arch-audit.mjs` 守原生 `.hover()`），同屏描边、字色、洗底同速。

### B. 状态切换（toggle / 选中 / 筛选 / 文字稿逐词 / 进度条）

- 目标变化后从**当前进度**继续，不回到 0 重播；中途反向不跳变。
- 首帧不弹（首次出现的元素直接落在终态或按入场规则），末帧不硬跳（末帧增量 ≤ 总量 8%）。
- 文字稿逐词 / 跟读：词边界即时切换；下划线/高亮跟随不滞后超过 1 个词，暂停时停在快照位置。
- 进度条拖动用 `SEEK` + `Linear`；拖动中不插值回弹（`scrubbing` 时 `snap()`）。

### C. 空间转场（页面 / 播放页 / 浮层 / 抽屉 / Hero / 换片）

- 约 280ms（`BASE`/`PAGE`），60Hz 下 ≥ 16 帧；不允许 < 100ms 的瞬移或 > 560ms 的拖沓。
- 方向与层级一致：新页不透明推入盖旧页、旧页视差让位；退出用 `Accel`/`EXIT`，进入用 `Decel`/`BASE`；同一手势不可半路换方向。
- 单帧位移 ≤ 总位移的 40%（出现“瞬移帧”= 中间帧缺失或掉帧）。
- 可中断：转场中途返回/点别的入口，最终停在最新目标页，不出现半透明叠层、旧页残留、按钮可点但不可见。
- 浮层下滑关闭：跟手阶段 1:1 跟手；松手看速度/距离决定关闭或回弹，回弹走 `Settle`/临界阻尼；关闭后背景无遮罩残留。

### D. 持续动效（loading / 实时识别 / 骨架 / 均衡器 / 转圈）

- 必须受动效开关保护（`Motion.enabled()` / `LocalExpressiveMotion` / `LocalExpressiveMatter` / `exMicroMotionOn` / `Motion.enabled` 等），静态规则 `android-loop-gate` 已拦截裸循环。
- 关闭动效或系统 `animator_duration_scale=0` 时：退化为静态态（点/骨架/图标静止），内容完整、按钮仍可用，不得残留任何 `rememberInfiniteTransition` / `Animatable` 循环。
- 循环节奏用 `AMBIENT_LOOP` / `DOT_LOOP` / `BREATH` / `WAVE_LOOP`，相邻元素错峰且幅度克制（不整屏闪烁）。
- 任务结束立即停止，不留下不可见图层继续逐帧重绘；禁止多个无限动画互相抢焦点。

### E. 减弱动效（reduced-motion，第一类公民）

- 系统动画倍率为 0（`--reduced` / `--both`）时：所有时长压到 1ms 或直接 `snap`/落终态；`frames` 中不出现需要多帧的过渡。
- 状态仍正确：页面/播放器/文字稿/设置/弹层内容与功能完整，不空白、不卡死、不出现只能靠动画结束才显示的隐藏态。
- GPUI：`Animation::new` 的时长全部经 `motion::anim_dur(...)`，`with_spring` 用 `motion::spring(...)`（静态规则 `gpui-anim-dur`/`gpui-spring` 守），`MYT_REDUCED_MOTION=1` 与设置页开关等效。
- Android：动效 token 走 `Motion.*`，`tween`/`spring`/缓动不得在页面裸写（静态规则 `android-*` 守）。

## 4. 硬指标（通用闸口）

| 指标 | 判定 | 数据来源 |
|---|---|---|
| 时长 / 中间帧 | 符合类别与 token；60Hz 下不低于表中帧数 | `contact.jpg` + `frames.tsv` |
| 连续性 | 无单帧瞬移（单帧位移 > 总位移 40%）；无末帧硬跳（最后有效帧增量 > 8%） | 逐帧图 / `activity.tsv` |
| 过冲 | 默认不弹；`Bouncy`/`Enter` 允许 ≤ 9% 过冲且只回弹一次 | 逐帧图 / 源码 role |
| 卡顿 | 场景窗口内掉帧（`FrameCompleted > FrameDeadline`，与系统 gfxinfo `Janky frames` 同口径）为 0；60Hz 下 p90 帧耗时（`FrameCompleted - IntendedVsync`）≤ 2×帧间隔（约 33ms）；活跃帧间隔无 >34ms 的连续空洞 | `metrics.json` / `framestats.txt` / `gfxinfo-summary.txt` |
| 首帧延迟 | 操作时间线与首动帧间隔 ≤ 100ms（不含转场本身）；无“点了没反应”超过 200ms | `timeline.json` + `activity.tsv` |
| 终态 | 落位后画面静止（活动差值回落到噪声基线），与无动效基线一致，无残影/叠层 | `activity.tsv` 尾部 + 末帧 |
| 开关 | normal 与 reduced 两套都通过；reduced 无多帧过渡、无残留循环 | `--both` 报告 |

`metrics.json` 中的自动指标只用于**定位**（例如指出峰值帧、卡顿帧、活跃终点），不替代 AI 对接触表与源码的判断；数值异常但画面合理时标 `uncertain` 并说明，不要硬判。

## 5. 给 AI 的输入与提问方式

- 一次只给**一个场景变体**：`report.md` + `contact.jpg`（需要时再看 `frames/` 指定帧）+ `metrics.json` / `activity.tsv` + 相关源码（diff 涉及的 Composable / GPUI 渲染函数 + `Motion.kt` / `motion.rs` 相关片段）。
- 场景描述里写清：操作序列、期望类别（A–E）、期望时长 token、是否 reduced。
- 只问可证伪的问题：
  1. 首动帧、落位帧、总时长各是多少？是否符合该类别的时长/帧数？
  2. 是否有单帧瞬移、末帧硬跳、回弹过冲、方向/层级错误、残影或叠层？
  3. 中途反向/打断/连点时，最终状态是否等于最后一次意图？
  4. 是否存在开关未覆盖的无限循环或未落终态的过渡？
  5. 卡顿/掉帧发生在哪一帧，属于 UI 线程还是 GPU（结合 `framestats.txt` 与 `metrics.json`）？
  6. 与同角色其他页面/组件是否同速同曲线？与原型/`Motion.*` 是否一致？
- 要求 AI 对每个结论给出：帧号或时间戳（来自 `frames.tsv`/`contact.jpg`）、数值证据（来自 `activity.tsv`/`metrics.json`）、源码位置（`file:line` 或函数名）。不确定就写 `uncertain`，禁止只看单帧截图推断运动。
- 一条 finding 必须分类：`bug`（硬指标/功能失败）、`perf`（掉帧/卡顿/主线程或 GPU 超时）、`taste`（节奏/幅度/层次，对照原型与 token）、`consistency`（与同角色不一致）。`taste` 不作为阻塞项单独要求改。

## 6. 输出格式（AI 审计报告）

```markdown
## 场景 <name> / <normal|reduced>

- 结论：pass | fail | uncertain
- 时间线：首动 xxx ms → 落位 xxx ms，总时长 xxx ms（对应 token：Motion.BASE 280ms）
- 自动指标：帧间隔 xx ms / p90 xx ms / max xx ms / 掉帧 x/y / 峰值差值 xx / 活跃终点 xxx ms

### Findings

1. [P1][bug] 末帧硬跳（weight 0.08 → 0.05 区）
   - 证据：contact 第 14 格（t≈0.42s）位移突增；activity.tsv 该帧 YAVG=…；源码 file:line 弹簧窗口压缩…
   - 期望：末帧增量 ≤ 总量 8%（rubric §4 连续性）
   - 建议：改用 spring_fill / Motion.Settle，或把窗口对齐到实际动画时长；补一条确定性测试…

2. [P2][taste] …（非阻塞）
   - 证据：…
   - 参考：原型 / token …
```

## 7. 闭环要求

- 每条 `P0/P1`（或任何 `bug`/`perf`）finding 必须落到以下之一：
  1. 一条确定性门禁：静态规则（`tools/motion-audit.mjs`）、单测 / Robolectric（`MotionTokensTest`、`ExpressiveMotionLoopTest`、`ExpressiveMotionAuditUiTest` 等同位扩展），或本 rubric 的硬指标；
  2. 明确的“不修”结论与理由（写进审计报告，不能只在对话里说）。
- 一次性证据、截图、视频、报告只放 `out/`，不进仓库根目录；仓库只提交脚本、场景定义、rubric 与确定性测试。
- 每轮优先审：最近改动的交互、用户主路径（启动 / 切页 / 打开播放器 / 文字稿 / 浮层）、历史卡顿或返工过的场景；不要一次把整个 App 所有页面塞给 AI。
