# 架构与维护约定（gpui-probe / MyTranscript 桌面端 + Android）

> 本文是「长期维护」的合同：分层、状态所有权、持久化、测试与调试。
> 与代码冲突时，以本文为准；改本文必须同时给出迁移步骤。

## 1. 目标与非目标

**目标**

1. 后续 agent 能在 10 分钟内定位「改这个功能要动哪几个文件」，改完能自证没坏。
2. 依赖方向单一：领域逻辑不依赖 UI，UI 不依赖具体存储实现。
3. 出问题能二分：领域/IO/渲染三层各自有独立、秒级的验证手段。

**非目标**

- 不追求把 18 个页面改成 18 个 `Entity`（收益低、迁移风险高）。
- 不引入 `gpui-component` 等分叉组件库（会换掉整套 `Window/App/Element` 类型）。
- 不为「架构好看」而拆 crate；每次拆分必须换来可测性或编译隔离。

## 2. 分层与依赖规则

```
┌──────────────────────────────────────────────┐
│ src/app/ · pages/ · src/settings/ · src/player/  │  外壳与页面（唯一能碰 Context/Window）
├──────────────────────────────────────────────┤
│ theme · ui · icons · layout · place · form    │  UI 基础设施（无业务状态）
├──────────────────────────────────────────────┤
│ services/feed · audio · asr · translate · video │  服务（线程/网络/解码，用通道回传）
├──────────────────────────────────────────────┤
│ data.rs · store.rs（IO 边界）                 │  只决定「读哪、写哪、坏了怎么办」
├──────────────────────────────────────────────┤
│ crates/mt-core                                │  模型 / 解析 / 格式化 / 存档 schema
└──────────────────────────────────────────────┘
```

硬规则（CI/Review 检查）：

| 层 | 允许依赖 | 禁止 |
|---|---|---|
| `mt-core` | `std`、`serde`、`serde_json` | `gpui`、`ureq`、`std::fs`、`OnceLock<Mutex>` |
| `data.rs` / `store.rs` | `mt-core`、`std::fs`、`serde_json` | `gpui`、页面模块 |
| 服务层 | `mt-core`、网络/解码库、`std::sync` | `gpui`（`video.rs` 的 `RenderImage` 是已知例外） |
| UI 基础设施 | `gpui`、`mt-core`（只读模型） | `AppState`、存储/网络 |
| 页面/外壳 | 全部 | 在页面里开线程、发网络、直接写盘 |

> 分层规则由闸口机械执行：`tools/core-audit.mjs`（mt-core 纯度 + Cargo 依赖白名单）、`tools/arch-audit.mjs`（pages/settings/player 禁 fs/线程/网络/写档；hover 禁用原生 `.hover()`）、`tools/color-audit.mjs`、`tools/literal-audit.mjs`。表里的「禁止」列不再是口头约定，违反即红。

### 2.1 Android（Kotlin / Compose + 共享 Rust 内核）

Android 端在 `android/`，采用「Compose 薄壳 + feature Controller 状态机 + data 仓库 + 共享 Rust 内核」：

```
┌──────────────────────────────────────────────────────────┐
│ ui/              LocalFilesScreen 等 Compose 屏幕        │  只读状态、发 Intent，不直接改存档/起 IO
├──────────────────────────────────────────────────────────┤
│ feature/         XxxController + 不可变 XxxState         │  按 radio/playback/ai/downloads/library/files/settings/charts/ui 9 域分包；状态机、协程、取消、状态迁移单测
├──────────────────────────────────────────────────────────┤
│ data/            Repository / Codec / Rules / NetRoute   │  平台与 IO 边界、schema 编解码
├──────────────────────────────────────────────────────────┤
│ rust/            RustCore JNI 适配                       │  调用 crates/mt-mobile-jni → mt-mobile / mt-core
└──────────────────────────────────────────────────────────┘
```

硬规则：

| 层 | 允许依赖 | 禁止 |
|---|---|---|
| `ui/` | Compose、ViewModel 的只读状态与无副作用 Intent 方法 | 直接 `SharedPreferences` 写入、直接文件 IO/网络请求、在重组里起业务协程 |
| `feature/` | Kotlin 标准库、协程、`data/` 规则与数据类型 | Compose/UI 类型、`Activity`/窗口状态；平台能力一律经 Gateway/端口接口注入 |
| `data/` | Android 平台 API、`rust/`、JSON 编解码、规则纯函数 | 依赖 `ui/`；绕过 `NetRoute`/`NetKind` 白名单直接开连接；明文保存密钥 |
| `rust/` | `RustCore`/JNI 导出 | 在调用方写死平台业务规则；静默吞掉 JNI 失败（需日志化） |

- Controller 模板、平台出口约定、能力接入模式 → [`android/CONVENTIONS.md`](../android/CONVENTIONS.md)
- 运行/验证命令（JDK、`GRADLE_USER_HOME`、离线构建）→ `android/README.md`（唯一口径）
- 当前对齐现状与待办 → `android/ALIGNMENT.md`

## 3. 模块地图

> 逐文件职责读源码 / `rustdoc`；这里只保留「改这个动哪几个文件」速查（模块清单会漂移，不再手抄）。

## 3.1 「改这个要动哪几个文件」速查

| 想改的东西 | 起点 | 通常会连带 |
|---|---|---|
| 某个页面的视觉 | `src/pages/<页>/{page,console,…}.rs` | `theme.rs`（色）、`layout.rs`（几何）、`ui/`（组件） |
| 壳层（顶栏 / 侧栏 / 迷你窗） | `src/app/chrome_{bar,nav,mini}.rs` | `motion.rs`（hover）、`layout.rs` |
| 播放器 / 阅读页 | `src/player/*`、`src/app/playback.rs` | `audio.rs`、`tick.rs` |
| 设置面某一项 | `src/settings/pane_*.rs` + `settings/layout.rs` | `settings/spec.rs`（声明式表）、`state/prefs.rs` |
| AI 学英语某一屏 | `src/player/studysheet/<屏>.rs` + `src/app/study_ai/<屏>.rs` | `mt-core/study_ai/{prompt,parse}`、`study_store.rs` |
| 提示词 / 模型协议 | `crates/mt-core/src/{llm,study_ai/prompt}.rs` | `src/ai.rs`（HTTP 层） |
| 存档形状 / 迁移 | `crates/mt-core/src/store/{mod,items}.rs` | `src/store.rs`（IO）、`src/app/persist.rs` |
| 写盘时机 / 丢档 | `src/app/writer.rs`（ADR 0004） | `persist.rs::save/study_save` |
| 增量功能的第 1 步 | **先看真壳**：`D:\MyTranscript\apps\windows\builtin-plugins/<id>/` | `README.md` 的能力对照表 |

## 4. `AppState` 的域划分

根视图仍是一个 `AppState`（GPUI 的 `Context<Self>` 不变），字段按域收进四个子结构，每个字段**私有**，读写只走访问器（`x()` / `x_mut()`，`*x.f_mut() = v`）——绕过访问器编译器直接拦：

| 域 | 内容 | 生命周期 | 落盘 |
|---|---|---|---|
| `prefs` | 主题、播放/阅读/翻译/ASR/模块开关、音量上限 | 全局 | 是（`Saved` 的设置半区） |
| `data` | catalog、队列、订阅、下载、收藏、书签、笔记、播放列表、收听流水 | 全局 | 部分 |
| `ui` | page、sheet、tab、query、focus、时钟/提示、几何快照、草稿 | 每次交互 | 否 |
| `runtime` | audio、graph、rx 通道、定时器、封面注册表、窗口外框状态 | 进程 | 否 |

- 加域/搬字段的规则见 [`docs/adr/0002-appstate-domains.md`](adr/0002-appstate-domains.md)；`save()`/`restore()` 是 `prefs+data` 与 `Saved` 的唯一映射点，别处禁止拼 JSON。
- `Runtime` 持有 `feed: FeedService`、`art`、`motion`、`writer` 等实例；不再新增模块级 `static` 缓存（`tools/state-audit.mjs` 守卫）。

## 5. 状态变更与异步

- **单写入口**：页面只发「意图」（`self.play_index(i, cx)`），状态机在外壳层。
- **异步一律通道**：线程只 `Send` 结果，`tick` 统一消费并 `cx.notify()`。
  页面/服务都不得持有 `Context`。
- **tick 节奏自适应**（`start_clock`）：播放/迷你窗 50ms，空闲 400ms；`tick()` 返回
  `dirty`，只有「可见状态变了」或正在播放才 `notify()`，空闲另有 0.25Hz 安全重绘兜底。
  旧版每 100ms 无条件 notify，等于每秒重建 10 次整棵树（实测空闲 11% 单核），是「全局卡顿」主因。
- **写档走单通道队列**（ADR 0004）：`AppState::save()` / `study_save()` 只把快照
  `push_state / push_study` 进 `app::writer` 的队列（每类只留最新一份），一个后台线程串行落盘；
  关窗路径先 `flush_store()`（最多 1.5s）再 `quit()`。没有 `AtomicBool` 门闩，也不会「跳过本轮」。
- **可取消/去重**：下载、翻译、ASR 都有「inflight」字段；重复请求必须复用，不允许并发同键。
- **超时**：网络请求带 15–20s 超时（`ureq::AgentBuilder`），失败落 `err` 字段给 UI 显示。

## 6. 持久化契约

- 文件：`%LOCALAPPDATA%\myt-gpui\state.json`（用户档）与 `study-cache.json`（学英语缓存 + 问答线程，
  可整份丢弃）；写：tmp → `.bak` → rename（原子），两份都由 `app::writer` 的同一条队列串行写（ADR 0004）。
- 版本：`mt-core::store::SCHEMA`；加字段用 `#[serde(default)]`，**语义变化**才升版本并写 `migrate` 分支。
  `study-cache.json` 自带 `V`，与 `SCHEMA` 无关（缓存丢 = 重算一次）。
- 读档失败：主档解析失败时，原文改名 `.bad-<ts>` 留证；若存在上一版 `state.json.bak` 则尝试从备份恢复并原子修回主档，备份也不可用才返回空档、界面回落默认值。主档缺失但有 `.bak` 时同样从备份恢复。DPAPI 解不开的密文不丢，追加保留到同目录的 `state.json.secrets-kept`。
- 测试要求：至少覆盖「v1 老档」「未知字段」「roundtrip」「坏档隔离」。

## 7. UI 契约

- 色值/圆角/字体只从 `Palette`（`theme.rs`）或固定色令牌 `theme::tokens` 取；`Kind` 与 `Pack` 决定形态，页面不写十六进制；`node tools/color-audit.mjs` 纳入 `verify.ps1` 守卫（口径：扫描 `src/**/*.rs` 生产代码，排除 `src/theme.rs`、`src/theme/**`、注释/字符串与 `#[cfg(test)]`）。
- 几何常量只从 `layout.rs` 取（`REF_W_1120` 等）；禁止页面裸 `1120/1440/1068`。
- 浮层定位只走 `place.rs`（翻转 + 夹边）；关闭判定按落点矩形，不在根节点无脑 `take()`。
- 可点元素三件套：`.id()`、`cursor_pointer`、hover 反馈。

### 7.1 动效契约

> 已拆出为按需文档：[`docs/contracts/ui-motion.md`](contracts/ui-motion.md)（动效表 + 11 条规则）。改 hover / 动画 / 浮层前先读这一份；`tools/arch-audit.mjs` 会拦 GPUI 原生 `.hover(|…)`。

## 8. 测试金字塔与提交门槛

| 层 | 命令 | 覆盖 | 预算 |
|---|---|---|---|
| L1 领域单测 | `cargo test -p mt-core` | 解析、迁移、格式化、哈希、重排 | <1s |
| L1b UI 纯函数 | `cargo test --lib` | `place`、`layout`、`form` UTF-16、`reorder` | 秒级 |
| L2 叠图门禁 | `node tools/gate.mjs --reuse` | 每页 / 每 pane / 浮层 / 自基线与真壳参考帧的平均差 | 几秒（复用） |
| L2b 全量门禁 | `node tools/gate.mjs` | 重截全部条目（`snap-batch.ps1` 串行截帧；`set-models` 单项 `settle: 11000`，冷盘别当回归） | ~2 分钟 |
| L3 交互 | `tools/shot.ps1` / `snap.ps1 -Click` | 「点了有反应、值变了、浮层开合」 | 分钟级 |

提交门槛只有一条命令：`pwsh -File tools/verify.ps1`（15 步，清单与含义见 `tools/README.md` 与脚本头注释；只跑桌面加 `-SkipAndroid`，快跑加 `-SkipClippy -SkipGate -SkipStale -SkipAndroid`）。条目数量、单测条数、漏洞公告条数这类会变的数字以脚本输出为准，不写进文档。

## 9. 调试与诊断

- 启动分段：`MYT_LOG=info` 看 `[INFO] app: ...`；`MYT_LOG=debug` 额外看 `feed` 条数、写档结果。
- 帧成本：`MYT_PROF=1 MYT_LOG=debug` 打印 `[DEBUG] render: <Page> build <us>`（每帧）；
  `tick` 超过 1.5ms 也会打点。排查「卡」的顺序：帧构建时长 → 写档线程 → 空闲唤醒频率。
- 版心：`MYT_GEO=1` 打印 `vw/side/own_pad/avail/width`。
- 落位：`MYT_PAGE/THEME/PACK/SHEET/SEC/AT/...`（完整表见 README），注入值不写回存档。
- 交互验收：`tools/snap.ps1 -Click "x,y" -ClickWait 2500` 按**逻辑像素**点一次再截图
  （内部乘 1.5 转发 `WM_LBUTTONDOWN/UP`），用于「点了有反应」类验证；纯视觉门禁抓不到面板/浮层。
  查词面板另有 `MYT_WORD=<word> [MYT_WORD_AT=<秒>]` 启动即打开，省掉一次点击。
  要验「点了真的落盘」：`MYT_STATE_DIR=<临时目录> MYT_WRITE=1` —— 前者把存档目录整体挪走
  （不碰用户档），后者放开注入模式下的写档拦截。
- 坏档：`.bad-<ts>` 原文保留；`.bak` 是上一版。
- 崩溃：`run()` 安装 panic hook，把位置/消息/backtrace 写到存档目录 `logs/panic-<ts>.log`，并保留 stderr 输出。

## 10. 已知技术债（仅剩未完成项）

- **列表未虚拟化**（inbox/home/discover/library 全量构树）：实测当前数据量下构树 1.1–2.4ms，不是瓶颈，暂缓；等单页 >4ms 或行数上千再做。
- **`Saved.progress` 写盘但不回灌 `progress_seed`**：真壳首屏两条进度在叠图门禁里是固定基线，灌真实进度会让首页对不上参考帧；要接先决定「首页按真实进度渲染、参考帧重拍」。
- **真壳章节/金句参考帧仍缺**：web 演示版没有字幕/学英语插件，只剩真壳桌面 exe + mock LLM 手动取帧一条路；目前用 `shots/self/` 自基线兜底。
- **Android**：`ui/` 仍有多数文件直接依赖 `data/read/back/rust`（随 Controller 抽取逐步收口）；`PrefsStore` 尚无 `schema_version`（待与桌面 `Saved` 统一到 `mt-core::PortableSnapshot`）；`mt-mobile` 与 Kotlin 回退的重复实现待收口。进度看 `android/ALIGNMENT.md`。
- `shots/` 里 `subs` / `subs2` / `subs3` / `subtitles` 四张是旧版真壳首页，不是当前参考帧；现行字幕页参考帧是 `subs4-1120.png`。

## 11. 仓库卫生

- 根目录只允许 `tools/hygiene-audit.mjs` 白名单里的条目（工程入口 + 源码/资源目录）；新增根文件要显式登记进白名单。
- 生成物统一 `out/`（已 gitignore）：`out/shots/`、`out/gate/`、`out/probe/`、`out/logs/`；一次性脚本进 `out/scripts/legacy/`，不删但不进版本库。
- `shots/` 只放真壳参考图（`*-1120.png` + 指纹 JSON），**不要**混入我们自己的截图。

## 12. 参考的开源实现（选型依据）

- **Zed / GPUI 所有权模型**：所有模型与视图由顶层 `App` 拥有，通过 `Entity<T>` 句柄 + `Context<T>` 读写、`cx.notify()` 通知。
  本仓库的 `AppState + Context<Self>` 与之一致；没有把 18 个页面拆成 18 个 `Entity`，因为那会把一次状态变更拆成多份 Context 转发，
  与「逐页 1:1 验收」的迭代方式冲突。参考：<https://zed.dev/blog/gpui-ownership>
- **longbridge/gpui-component（现 GPUI Kit）**：分层为 `gpui-base`（无样式行为/状态）、`gpui-component`（有样式组件）、`gpui-shell`（JS 扩展），
  主题走语义 token，`RenderOnce` 无状态组件。**借鉴**其「行为与视觉分离、语义 token」；**不引入**的原因：
  1) 它 pin 自己配套的 GPUI 发布族并 re-export，接入等于替换我们正在对齐的 Element/主题层；
  2) 我们的 6 套主题来自官方 CSS（报纸/影集/播控台），不是 shadcn 风格，套组件库会同时改视觉与交互；
  3) 门禁按像素比对，组件库升级会带来不可控的整页漂移。参考：<https://crates.io/crates/gpui-component>、<https://gpui-kit.com/>
- **结论**：保持自研 `theme/ui/layout/place/form`，但按上述分层组织（行为在 layout/form/place，样式只在 theme），
  领域逻辑放 `mt-core` 以获得 Cargo 级别的边界。

## 13. ADR

- [0001 — 引入 mt-core 并把 IO 留在应用层](adr/0001-mt-core.md)
- [0002 — AppState 四域拆分（已落地）](adr/0002-appstate-domains.md)
- [0003 — 服务门面：FeedService / AppError / 日志](adr/0003-services-and-observability.md)
- [0004 — 单通道写档（state.json 与 study-cache.json 共用一条队列）](adr/0004-store-writer-channel.md)

