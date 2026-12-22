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

### 2.1 Android（Kotlin / Compose + 共享 Rust 内核）

Android 端在 `android/`，采用「Compose 薄壳 + feature Controller 状态机 + data 仓库 + 共享 Rust 内核」：

```
┌──────────────────────────────────────────────────────────┐
│ ui/（30 文件）     LocalFilesScreen 等 Compose 屏幕      │  只读状态、发 Intent，不直接改存档/起 IO
├──────────────────────────────────────────────────────────┤
│ feature/           XxxController + 不可变 XxxState       │  按 radio/playback/ai/downloads/library/files/settings/charts/ui 9 域分包；状态机、协程、取消、状态迁移单测 │
├──────────────────────────────────────────────────────────┤
│ data/（37 文件）   Repository / Codec / Rules / NetRoute │  平台与 IO 边界、schema 编解码
├──────────────────────────────────────────────────────────┤
│ rust/              RustCore JNI 适配                     │  调用 crates/mt-mobile-jni → mt-mobile / mt-core
└──────────────────────────────────────────────────────────┘
```

硬规则：

| 层 | 允许依赖 | 禁止 |
|---|---|---|
| `ui/` | Compose、ViewModel 的只读状态与无副作用 Intent 方法 | 直接 `SharedPreferences` 写入、直接文件 IO/网络请求、在重组里起业务协程 |
| `feature/` | Kotlin 标准库、协程、`data/` 规则与数据类型 | Compose/UI 类型、`Activity`/窗口状态；平台能力一律经 Gateway/端口接口注入 |
| `data/` | Android 平台 API、`rust/`、JSON 编解码、规则纯函数 | 依赖 `ui/`；绕过 `NetRoute`/`NetKind` 白名单直接开连接；明文保存密钥 |
| `rust/` | `RustCore`/JNI 导出 | 在调用方写死平台业务规则；静默吞掉 JNI 失败（需日志化，见待办） |

**Controller 模板（首个样板：`LocalFilesController`，提交 `131e4cb`）**

- `data class XxxState(...)` 全部字段带默认值，状态整体替换；Controller 只在注入的 `CoroutineScope`（生产为 `viewModelScope`，主线程）上改 `state`。
- 业务域按 `feature/<domain>/` 分包：`radio`、`playback`、`ai`、`downloads`、`library`、`files`、`settings`、`charts`、`ui`（`GlassQuality`、`LiquidGlass`、`ChromeVisibility`、`ShareCardSaver`、`ProgressController`）。跨域只允许引用对方公开类型/端口接口（如 `SyncPayload` 只引用各域快照类型，不直接改其他 Controller 内部状态）；新文件必须先选择域包，禁止继续在 `feature/` 根目录平铺。
- 状态快照口径：每个域一份不可变 `XxxState`/`SettingsState`，由 Controller `onChange` 写回 `AppViewModel` 内该域唯一的 `mutableStateOf` 接收端，ViewModel 对外只暴露只读 getter/委托，不保留可写镜像字段；不把 14 个域合并成一个全量 `UiState`，避免任一域更新放大为全页面重组。
- 平台能力抽成阻塞式 `XxxGateway` / 平台端口（如 `LocalFilesGateway`、`LocalRecorderSession`），Controller 统一经 `withContext(io)` / `runInterruptible(io)` 调用；`CancellationException` 原样上抛，不转成失败 toast。
- 平台实现放 `AndroidXxxGateway`（本项为 `AndroidLocalFilesGateway`），负责 SAF Uri、`NetRoute.open(link, NetKind.AUDIO)`、`MediaMetadataRetriever`、Vosk 转写、私有目录落盘；Controller 不导入 Android UI/`Uri` 类型（SAF Uri 以字符串进入端口）。
- 持久化与提示通过构造参数注入：`persist: (List<LocalAudio>) -> Unit`、`toast: (String) -> Unit`、`onChange: (State) -> Unit`；生产把 `onChange` 贴到 Compose `mutableStateOf`，`AppViewModel` 保留同名只读代理属性/委托方法供现有 Screen 使用，boot 时调用 `controller.restore(...)`。
- 单测不新增联网依赖：`CoroutineScope(SupervisorJob() + 内联 CoroutineDispatcher)` + `FakeGateway` + `CompletableDeferred`/`CountDownLatch`；当前 `LocalFilesControllerTest` 19 条，覆盖导入/直链/删除/批量转写进度与部分失败/录音开始-停止-取消/忙与模型未就绪分支。

**平台出口约定**

- 文件：SAF 导入由 `AndroidLocalFilesGateway` 复制到 `filesDir/local_audio/`，文字稿写 `filesDir/local_transcripts/<id>.json`；删除条目同时清理音频与文字稿。
- 网络：统一 `NetRoute.open(url, NetKind.*)`，`NetKind.mirrorable` 白名单决定链式/直连策略；直链下载校验 HTTP 状态、Content-Type 非 HTML/音频上限 512 MB。
- 录音/离线转写：`OfflineAsrRepository` 提供 `openLiveSession()`/`isModelReady()`/`transcribe()`；模型未就绪时给出设置入口提示，批量转写与 `asrJob` 互斥。
- 密钥：`AiSecretStore` / `WebDavSecretStore` 走 AndroidKeyStore 加密；不写明文 Prefs。

**验证命令（本机离线缓存）**

```powershell
$env:GRADLE_USER_HOME='D:\gradle-home'; $env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'; $env:ANDROID_HOME='D:\Android\Sdk'
cd android
.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug --offline -q
```

**当前状态与待办（2026-12-21）**

| 项 | 状态 |
|---|---|
| `AppViewModel` 抽取 | 已完成 21 个域控制器/解析器抽取（含 BackupSync、Downloads、AI、Notes、Radio、AdSkip、Plugin、FloatingSubtitle、Settings、ListenStats、Progress、TranscriptCache、PlaybackFlow、PlaybackCoordinator、Video、LibraryResolver 等）；`AppViewModel.kt` **1,901 行**（目标 <2,000 达成），偏好适配器集中在 `AndroidPrefsAdapters.kt` |
| 测试与门禁 | Android JVM 测试 **487 条 / 69 suites** 全绿（2026-12-22 实测，`cd android && .\gradlew.bat :app:testDebugUnitTest`；新增用例后请同步本行）、`compileDebugKotlin`/`lintDebug` 通过；桌面 `mt-core` 含 `portable` 单测；JNI 双向导出契约测试通过 |
| 数据契约 | `PrefsStore` 尚无 `schema_version`/`migrate`；`SyncCodec` 独立 `SyncSnapshot`/`SyncPrefs` v1；待与桌面 `Saved` 统一到 `mt-core::PortableSnapshot` 并补双端 golden fixture |
| 共享内核 | `mt-mobile` 的 `ask`/`excerpt`/`podcast` 重复实现与 JNI 静默回退待收口（P1-3） |
| UI 边界 | 当前仍有 20/30 个 `ui/` 文件直接依赖 `data/reader/playback/rust`，待随各域 Controller 抽取逐步收口（P2-4） |

## 3. 模块地图（当前）

| 位置 | 职责 | 备注 |
|---|---|---|
| `crates/mt-core/src/models.rs` | `Show/Episode/Catalog/CustomShow/Station/Hit/Rank` | 纯数据，可自由构造；`PartialEq` 供测试 |
| `crates/mt-core/src/catalog.rs` | `parse_catalog`、`demo`、日期/时长格式化、`LIB_ORDER` | 不碰 fs |
| `crates/mt-core/src/store/` | `mod`（`Saved`、`SCHEMA=3`、`parse`、`migrate`、老形状容错反序列化）/ `items`（笔记、书签、摘录、片段、播放列表、`VideoItem`/`PosItem`/`CueFav`/`ListenEntry`）/ `tests` | 迁移用老档 JSON 直接测；条目结构与 `Saved` 本体分文件 |
| `crates/mt-core/src/study_store.rs` | `StudyStore`（`Cache` + `AskStore`）：键值缓存（上限 300 键按时间淘汰）、按集的问答线程（40 集 × 16 条） | 纯逻辑，无 IO；落盘在 `src/store.rs` 的独立文件 |
| `crates/mt-core/src/llm.rs` | 7 家服务商的协议层：`Protocol`/`Provider`/`chat_url`/`models_url`/`auth_headers`/`chat_body`/`parse_chat`/`parse_models` | 不碰网络；请求体与解析可单测 |
| `crates/mt-core/src/study_ai/` | `model`（类型）/ `parse`（宽松 JSON）/ `prompt`（提示词）/ `episode`（`EpisodeAcc`、广告合并、整集提示词与 `episode_text`）/ `chapter`（章节金句：分段、提示词、解析、合并）/ `term`（术语匹配）/ `tests`（23 条） | 与真壳 `study/ui.js` 逐字对齐；无 IO；按职责分文件，`mod.rs` 只做 `pub use` |
| `crates/mt-core/src/time.rs` | `fmt_hours`、`ymd` | 纯函数 |
| `crates/mt-core/src/hash.rs` | FNV-1a 稳定指纹；本机缓存/下载文件名 `safe_id` / `legacy_safe_id`（桌面与 Android 同口径） | 封面缓存键/slug/缓存文件名 |
| `crates/mt-core/src/text.rs` | `clip_utf8` 多字节安全截断 | RSS/封面文案共用 |
| `src/data.rs` | 目录路径候选、读盘、`merge_extra` | re-export `mt-core`，老代码路径不变 |
| `src/store.rs` | 原子写（tmp → 备份上一版 → rename）、`.bad-<ts>` 隔离、`.bak` 恢复、不可解密文 sidecar、`dir()/path()/study_path()` | schema 不在这里 |
| `src/events.rs` | `AppEvent`（全部后台结果）/ `Task`（在飞任务）/ `Bus`（一条通道）/ `StreamEnd`（多块流的 RAII 结束符）/ `DlMsg` | 后台线程只往这里发；分发在 `src/app/dispatch.rs` |
| `src/app/writer.rs` | 单通道写队列：`push_state` / `push_study` / `flush`、降级同步写 | 唯一允许起「写线程」的地方（ADR 0004） |
| `src/feed.rs`（+`feed/radio.rs`） | RSS 解析、Apple 搜索、radio-browser 的**纯**网络与解析（无状态） | 缓存/线程协调在 `services/feed.rs`（旧的 `feed/search.rs` 全局槽位已删） |
| `src/services/feed.rs` | `FeedService`：榜单/电台/搜索三份缓存 + 后台线程（owned by `Runtime.feed`） | 唯一持有可变缓存的地方 |
| `src/audio.rs`（+`audio/{source,engine}.rs`） | 音源（HTTP Range/本地文件）、播放引擎（命令/输出线程）、解码会话 | 通过 `Shared` 原子量回传 |
| `src/art.rs` / `asr.rs` / `translate.rs` / `video.rs` / `audiograph.rs` | 封面缓存（`Art`）/ 本机 ASR（`detect()` + `Runtime::asr_engine()` 缓存）/ 翻译缓存（`TranslateCache`）/ 抽帧 / 音频图 | 都按实例挂 `Runtime`（`rt.art` / `rt.tr_cache` / `rt.asr_engine()`），不用模块级 `OnceLock`；结果走 `events::Bus`，由 `tick` 消费 |
| `src/ai.rs` | LLM 的 HTTP 层：`LlmConfig`、`chat`、`models`、`test_connection` | 同步 ureq，跑在后台线程；错误统一 `AppError::ai` |
| `src/error.rs` | `AppError`（Io/Net/Parse/Audio/Ai/NotFound/Other）+ `AppResult` | 跨层错误分类名稳定，供日志/UI 复用 |
| `src/log.rs` | 日志门面 `Level` + `MYT_LOG` + `log_info!/log_warn!/log_error!/log_debug!` | crate 根导出宏；不引第三方 tracing |
| `src/app/`（按功能拆分 + `study_ai/` 目录） | `mod.rs` 路由/`run`、`boot`、`theme`、`chrome_nav`、`chrome_bar`（console 播控台）、`chrome_top`（44 顶栏）、`chrome_mini`、`ai`、`feed_ops`、`video`、`tick`、`tick_study`（学英语后台消息泵）、`persist`、`writer`（单通道写档）、`share`、`playback`、`float`、`playlists`、`marks`、`render`、`search_docs`（搜索页文字稿库后台缓存）、`study_ai/{mod,config,current,ask,episode,quote,extra}`（一屏一文件） | 原 4259 行 `app.rs` 按功能切分 |
| `src/pages/*` | 每页 `impl AppState` 渲染 | `common.rs` 放跨页小部件 |
| `src/player/`（16 文件 + `studysheet/` 目录） | `overlay`、`live`、`drawer_tools`、`chapters`、`drawer_episodes`、`typesheet`、`sheet(_arms_a/_arms_b)`、`reader_page/full/top`、`episode(_console)`、`wordpanel`（查词面板，挂窗口根）、`studysheet/{mod,actions,frame,widgets,vocab,review,card,practice,current,ask,episode,quote_card}`（AI 学英语浮层：动作 / 骨架 / 共用小件 + 一屏一文件） | `sheet_overlay` 拆成 title/body(13 arms)/frame；`studysheet/widgets.rs` 的 `study_annotated` 是术语高亮的唯一入口 |
| `src/word.rs` | 查词客户端 + 词典响应解析 + 老 `vocab.json` 迁移（`clean_word`/`lookup`/`parse`/`meaning_of`/`import_legacy_vocab`） | 12s 超时；解析可脱离网络单测；`clean_word` 与 `mt-core::study::clean` 同一套规则 |
| `crates/mt-core/src/study.rs` | 生词本 + 三态 + SRS（SM-2 变体，逐行移植真壳 `study/engine.js`）+ 老档 `vocab.json` 归一 | 纯逻辑，无 IO；5 条单测覆盖 clean/去重/四档评分/到期队列/老档默认值 |
| `crates/mt-core/src/practice.rs` | 逐句练习算法：比较口径 `norm`、挖空目标词、挖空串、填空判定、听写逐位正确率（真壳 `00-kernel.js:13` + `study/ui.js:935/1000`） | 纯逻辑；6 条单测 |
| `src/settings/`（9 文件） | `mod`（PANES/PAGE_MODULES + model_*）、`layout`、`page`、`ops` + 5 个 `pane_*` | 原 2914 行按 pane 切分 |
| `src/theme.rs`（+`theme/{pack,css,impls,tokens}.rs`）/ `motion.rs`（`Motion` 实例）/ `ui.rs`（+`ui/{chips,covers,parts}.rs`）/ `layout.rs` / `form.rs`（+`form/{ime,text,input}.rs`） | 语义色板、主题包、固定色令牌 `theme::tokens`、组件、动效表 `Motion`、命名几何常量、文本输入（`input.rs` = 四种 `input_row*` 行族） | 页面禁止裸色值/裸宽度（固定色只经 `theme::tokens`；`node tools/color-audit.mjs` 扫描生产代码，排除 `src/theme.rs`、`src/theme/**` 与 `#[cfg(test)]`，当前 0 处）；输入法只走 `form::ime` |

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

## 4. `AppState` 的域划分（核心重构）

现状：186 个 `pub` 字段，`app/pages/player/settings` 四个大文件直接读写，字段改名会牵动全仓。
目标：根视图仍是一个 `AppState`（GPUI 的 `Context<Self>` 不变），但字段按域收进子结构，
每块有明确的生命周期与序列化边界：

| 域 | 内容 | 生命周期 | 落盘 |
|---|---|---|---|
| `prefs` | 主题、播放/阅读/翻译/ASR/模块开关、音量上限 | 全局 | 是（`Saved` 的设置半区） |
| `data` | catalog、队列、订阅、下载、收藏、书签、笔记、播放列表、收听流水 | 全局 | 部分 |
| `ui` | page、sheet、tab、query、focus、时钟/提示、几何快照、草稿 | 每次交互 | 否 |
| `runtime` | audio、graph、rx 通道、定时器、封面注册表、窗口外框状态 | 进程 | 否 |

迁移规则：

1. 先建子结构 + `Default`，字段**原样搬**，不改名；用 `self.data.queue` 这类路径替换 `self.queue`。
2. 每搬一个域，`cargo test --workspace` + `gate --reuse` 必须全绿，才搬下一个。
3. 搬完后再收紧可见性：页面只读 `pub(crate)`，写入统一走方法（`fn enqueue(&mut self, ...)`）。
4. `save()`/`restore()` 是 `prefs+data` 与 `Saved` 的唯一映射点，禁止别处拼 JSON。

> 当前状态（2026-12-14）：四域全部落地（`prefs` 55 字段 / `library` 39 / `ui` 50 / `runtime` 44），
> `AppState = prefs + library + ui + rt`。`ui` 由 `Ui::new(cx)` 构造，`runtime` 由 `Runtime::new()` 构造并持有
> `feed: FeedService`（线程与缓存不再是全局 `static`）。`save()/restore()` 仍只经 `Prefs::fill_saved / from_saved`
> 与 `Saved` 映射，别处禁止拼 JSON。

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

### 7.1 动效契约（2026-12-14 起）

| 场景 | 时长/曲线 | 实现 |
|---|---|---|
| 换页 | 180ms `ease_out_quint`，淡入 + 上移 8px | `render.rs`：`body.with_animation(("page-in", ui.page_gen))` |
| 阅读页 / 播放器展开 | 220ms，淡入 + 上移 10–12px | 同上，key 走 `page_gen` |
| 浮层（sheet） | 面板 200ms 上浮 14px、背板 160ms 淡入 | `player/sheet.rs`，key 走 `sheet_gen` |
| toast | 220ms 淡入 + 上浮 10px | `chrome_mini.rs`，key 走 `toast_gen` |
| 播放进度 | 20fps（`tick_delay` 50ms） | 进度条按 `elapsed` 重绘 |
| 导航 hover | 临界阻尼 180ms 洗底淡入淡出 | `motion.rs`：`Motion::set_hovered` 写 `Runtime.motion` 实例表 + `with_spring(eid, spring(target))`，`chrome_nav.rs` / `chrome_bar.rs` 用绝对定位 overlay 画底色 |
| 导航按下 | 即时一档（无过渡） | `.active()` 叠一层 `ink 4%`，只做点击确认 |
| 播放进度条 | 50ms 线性补间（两次 tick 之间插值） | `ui::meter_anim`：上一帧比例 → 本次比例，`Motion::ratio` 存状态并给每次变化一个新的 animation id |
| 控件 hover（描边/字色） | 约 180ms 指数逼近 | `motion.hover_fade(key, 边框from/to, 字色from/to)`（`self.rt.motion`）：进度存在 `Motion` 的 fade 表，`tick` 调 `self.rt.motion.advance(0.05)` 推进，`tick_delay` 在动画期间切 16ms；元素仍是 `Div` |

规则：

1. **动画世代字段**（`ui.page_gen / sheet_gen / toast_gen`）只在 `render()` 头部比较并自增，
   不要在 24 个 `ui.page = ...` 调用点各写一遍（必漏）。
2. 动画只用 `with_animation`，禁止在 `render()` 里 `spawn` 定时器或 `sleep`；
   动画结束态必须与无动画时**像素一致**（`opacity=1`、偏移归零），否则门禁会漂。
3. 新增浮层必须给唯一的 animation key（带 `sheet_gen`），否则同一浮层开着会反复播。
4. 动画默认 `< 250ms`，不做弹簧过冲（门禁按像素比对，过冲会扫到相邻元素）。
5. **hover 渐变不能用 `.hover()`**（它是样式瞬切）：
   - 洗底：`motion.hover_wash(key, color, radius)`（`self.rt.motion`，自由函数里传 `&Motion`），父元素 `.relative()`，overlay 作为第一个 child；
   - 描边/字色：`motion.hover_fade(key, 边框from/to, 字色from/to)(div()...)`，工厂包最外层，
     它内部挂一层透明 `hover_probe` 接鼠标（`on_hover` 只能挂在 Stateful 上，探针保证主角仍是 `Div`）。
   闭包必须 `'static`：颜色先拷成局部 `Hsla`，不能把 `&Palette` 借进去。
6. **进度条别用裸 `flex_grow` 逐 tick 跳**：播控条一律用 `ui::meter_anim`（线性补间，结束态与 `meter` 像素一致）。
   `motion::ratio` 的 key 在同一屏只能对应一个进度条，复用了会互相抢「上一帧值」。
7. **列表内的 hover 键必须带索引或标签**：`hover_wash` 的 key 在 `Runtime.motion` 的表里是全局键空间，循环里共用同一个键会让整列同时点亮
   （`format!("cs-item-{i}")`、`format!("tool-{label}")`）。
8. **条件态按钮只渐变描边，字色别跟着动**：`text_color` 由 `if on {..} else {..}` 决定时，
   字色的 from/to 传同一个值即可，`hover_fade(key, line, ink, fg, fg)` 退化成常量插值
   （`settings/pane_model.rs` 的「已选用/设为实时」、「转写当前集」）。
9. **独立窗口自己推渐变**：`floatwin` 迷你窗不在主窗 `tick` 里，`Mini::new` 的循环里自己调
   `motion::advance(dt)`，并把间隔从 120ms 收到 16ms —— 少了这步，窗口内的 hover 永远停在 0。
10. **`position:fixed` 语义的浮层挂窗口根，不挂页面内**：阅读页的长稿会把页面根撑到内容高，
    挂在里面的 `bottom:109px` 会落到视口外（查词面板第一版就是这么丢的）。做法：浮层由
    `render()` 在最外层 `root.child(self.xxx_layer(...))` 挂载，页面函数里不出现它。
11. **子元素要吃掉一次点击，就在 `on_mouse_down` 里 `stop_propagation`**：GPUI 的 `ClickEvent`
    没有 `stop_propagation`，父级的 `on_click` 靠自己的 mouse-down 记录判定；子元素停掉 down，
    父级就不会 emit click（点单词查词不 seek 整句，就是靠这条）。
    浮层本身要接住内部点击，也在自己的根上挂一张 `on_mouse_down` + `stop_propagation`。

## 8. 测试金字塔

| 层 | 命令 | 覆盖 | 预算 |
|---|---|---|---|
| L1 领域单测 | `cargo test -p mt-core` | 解析、迁移、格式化、哈希、重排 | <1s |
| L1b UI 纯函数 | `cargo test --lib` | `place`、`layout`、`form` UTF-16、`reorder` | 秒级 |
| L2 叠图门禁 | `node tools/gate.mjs --reuse` | 45 项：每页/每 pane 对真壳的平均差，其中 2 项是「自基线」（见下） | 几秒（复用） |
| L2b 全量门禁 | `node tools/gate.mjs` | 重截 45 项（19 页 + 13 设置 pane + 视频 2 裁切 + 书签/播放器覆盖层/7 浮层 + 学英语章节/金句 2 自基线） | ~2 分钟（`snap-batch.ps1` 单 pwsh 串行截帧，默认 settle 1600ms；`set-models` 单项 11s） |
| L3 交互 | `tools/shot.ps1` + 坐标点击 | 「点了有反应、值变了、浮层开合」 | 分钟级 |

> `set-models` 会扫模型目录，冷盘时 6.5s 内列表还没出来（历史上两次批量首项都恰好 29.51，单独复跑 10.05）。
> 该项在 `gate.mjs` 里单独给了 `settle: 11000`，别再把冷盘抖动当回归。

提交门槛：`pwsh -File tools/verify.ps1` 十一步全绿（fmt / clippy `-D warnings` / test / cargo-audit / import-audit / schema-audit / color-audit / arch-audit / stale / gate `--reuse` / android `testDebugUnitTest + lintDebug`；只跑桌面可加 `-SkipAndroid`）；cargo-audit 查 RustSec 依赖漏洞（本机缺工具时硬失败并提示 `cargo install cargo-audit --locked`，CI 由 `taiki-e/install-action` 安装；2026-12-22 实测 1,673 条公告 / 665 个依赖：**0 vulnerability**，5 条 unmaintained 警告——`paste 1.0.15`、`ttf-parser 0.25.1`、`zbus_names 3.0.0`、`zvariant 4.2.0`、`zvariant_derive 4.2.0`，均为传递依赖且无修复版本，默认不挡门禁）；Android 依赖漏洞由 CI push 时的 Gradle dependency-submission（提交依赖图给 GitHub Dependabot alerts）+ `.github/dependabot.yml` 的 cargo/gradle/github-actions 周期更新覆盖；改视觉必须重截并附 `out/gate/` 说明。`arch-audit` 禁止页面/设置/播放器层出现 `std::fs::`、`std::process::Command`、`thread::spawn`、`task::spawn`、`ureq::`、`std::net::`、`reqwest::`；`color-audit` 禁止生产代码裸色值（只允许 `src/theme.rs`/`src/theme/**`）。

> `gate --reuse` 只比对 `out/gate/` 里的旧图，改完代码不重截也会绿。所以第 5 步 `tools/stale.mjs`
> 会核「最新源码 mtime vs 最新门禁 `g-*.png` 截图 mtime」（默认容忍窗 0，路径从脚本位置推导），
> 过期直接失败并给出重截命令。这就是「绿色承诺」不落空的机制。
日常一条命令：`pwsh -File tools/verify.ps1`（`fmt --check` → `clippy` → `test --workspace` → `cargo audit` → `import-audit --strict` → `schema-audit` → `color-audit` → `arch-audit` → `stale` → `gate --reuse` → `android :app:testDebugUnitTest :app:lintDebug`；只想快跑加 `-SkipClippy -SkipGate -SkipStale -SkipAndroid`）。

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

## 10. 已知技术债与路线图

| 优先级 | 债 | 影响 | 处理 |
|---|---|---|---|
| ~~P0~~ | ~~`AppState` 186 扁平字段~~ | — | 已完成：四域 `prefs/library/ui/rt`（ADR 0002） |
| ~~P1~~ | ~~`feed.rs` 全局缓存~~ | — | 已完成：`FeedService`（ADR 0003） |
| ~~P2~~ | ~~无统一错误类型 / 日志~~ | — | 已完成：`AppError` + `log` 宏（ADR 0003） |
| ~~P1~~ | ~~`pages/inbox.rs 2180`~~ | — | 已完成：`pages/inbox/{console,modes,modes_parts,pages_a,pages_b,stats}.rs`，`modes.rs 512` |
| ~~P1~~ | ~~`pages/home.rs 1934` / `discover.rs 1604` / `library.rs 1122` / `list.rs 831`~~ | — | 已完成：按页面族拆成子模块；`pages` 下最大文件 `search/page_search.rs 303` |
| ~~P2~~ | ~~`pages` 下 hover 瞬切~~ | — | 已完成：`src/pages` 的 `.hover(` 归零（32 处 → `hover_wash` / `hover_color`+`hover_probe`，`7649843`） |
| ~~P2~~ | ~~壳层裸 `.hover()`~~ | — | 已完成：`src` 全域 `.hover(` 归零（只剩 `motion.rs` 工厂内部 3 处 + `chrome_nav.rs` 一行注释）。最后一轮清 22 处：`floatwin` 2（迷你窗自推 `advance`）、`settings/{page,layout,pane_model,pane_play}` 9、`player/{sheet,episode_console}` 2、`ui/{parts,chips}` 3（`pill_button` / `pv_chip` 工厂，键 `pill-{label}` / `pv-{icon}-{label}`）；顺手删掉 `src/bin/home.rs`、`src/bin/player.rs` 两个早期探针 bin（前者与 `pages/home` 重复，后者连 `[[bin]]` 都没有、从不编译） |
| ~~P3~~ | ~~子模块 `use super::*` 与显式导入重复（约 120 条 unused 警告）~~ | — | 已完成：`import-audit` 增「提供者保护」档（子模块靠 `super::*` 取符号的文件不删），glob 34→0、非提供者文件 unused 导入 43→0，unused 告警 121→60（余下是变量/不可达）。**2026-12-15 收尾**：修掉两处误报（测试子模块里的 `use super::*;` 不再污染整份文件；`use ... as _` 不再当成名字），glob 归零并挂进 `tools/verify.ps1` 第 4 步（`--strict`，非零即失败） |
| ~~P2~~ | ~~`settings` 表单 `Pick/Slide/Togg` 与字段手写映射~~ | — | 已完成（2026-12-15）：三张声明式表在 `settings/spec.rs`（`PICK_SPECS` / `slide_spec` / `togg_spec`），pane 只传枚举；本轮补上 `Pick::ALL` / `Slide::ALL` / `Togg::ALL_FIXED` 与覆盖测试 `spec_cover_all`（加变体忘进表直接红），并删掉测试里的本地 `ALL` 副本 |
| ~~P1~~ | ~~`pages/search.rs 575` / `pages/discover/console.rs 574`~~ | — | 已完成：`pages/search/{mod,search_console,page_search}.rs`（311/303）、`pages/discover/console/{mod,head,rank,search,catalog}.rs`（286 最大） |
| ~~P2~~ | ~~overlay 20 段进度条硬跳~~ | — | 已完成：保留 20 段刻度，段内按 `(ratio*20-k)` 从轨道色插值到 ink（`98db92f`） |
| P3 | 列表未虚拟化（inbox/home/discover/library 全量构树） | 数据量大时会掉帧 | **2026-12-14 实测**：Home 1.5–2.4ms、Library/Inbox 1.1–1.3ms、Discover 1.3–1.6ms（`MYT_PROF=1`），当前数据量下构树不是瓶颈，暂缓；等单页 >4ms 或行数上千再做 |
| ~~P1~~ | ~~阅读页没有查词（点单词无反应）~~ | — | 已完成：`src/word.rs`（dictionaryapi.dev + 解析 + `vocab.json` 落盘，4 条单测）+ `player/wordpanel.rs`（面板 UI）+ 窗口根挂载（`word_panel_layer`）。点词不触发整句 seek（`on_mouse_down` 停冒泡）、点面板外关闭、`本词 MM:SS` 胶囊 seek 并关面板、`查不到这个词（离线词典源不可用）。`/`这个词在词典里没有释义。` 与真壳逐字一致 |
| ~~P2~~ | ~~查词面板缺「生词本 / 学习状态」一行~~ | — | 已完成（**内建降级，不是插件**）：`mt-core/study.rs`（生词本 + 三态 + SM-2 变体，移植真壳 `study/engine.js`，5 条单测）+ 面板底部 `.word-status` 三胶囊与「＋生词本/已在生词本」+ 正文 `.word.study-*` 记号（学习中琥珀下划线、已掌握绿下划线、忽略 0.55 透明度）。老 `vocab.json` 启动时自动迁移并改名 `.imported` |
| ~~P2~~ | ~~真壳 `vocab-mark` / `study-kind-*`（生词在正文加粗+按类型着色）未做~~ | — | 已完成：`mt_core::study_ai` 的 `terms_of_data`/`kind_class`/`match_terms`（两遍：单词记号 + 2–6 词窗口短语覆盖）+ `player/wordpanel.rs::word_term_mark`（分类色 slang/idiom/phrasal/collocation/phrase > 术语表 accent 72% > 三态金/绿，ignored 再乘 0.55）+ `AppState::study_term_map`（生词本 + `cur:` 前缀命中缓存 + `ep:`/`ep::partial`）。**key 口径对齐宿主 `cleanWord`**（`site/player/05-transport-transcript-nav.js:912`：只留字母/撇号/连字符 → 空格被删，所以短语 key 是 `bestfriends`/`andi'm` 连写），`reader_full` 与 `reader_page` 两处渲染都已接入，截图 `mark3.png` 实证五色分层 |
| ~~P3~~ | ~~仍有无 `#[serde(default)]` 的新字段风险~~ | 老档读不出 | 已完成（2026-12-16）：新增 `tools/schema-audit.mjs`（逐条校验 `Saved` 字段带 `#[serde(default...)]` 且 `Default` 显式初始化，当前 90/90），挂进 `tools/verify.ps1` 第 5 步；迁移分支由 `store::tests` 的往返/旧档用例兜底 |
| ~~P2~~ | ~~AI 学英语只有外壳（生词本/复习）~~ | — | 已完成：`mt-core/llm.rs` 协议层 + `mt-core/study_ai.rs`（提示词/解析/`EpisodeAcc`/`ask_context`）+ `src/ai.rs` HTTP 层 + `studysheet/{current,ask,episode}` + 设置面「AI 接口」pane；54 条 mt-core 单测、mock LLM 端到端验收 |
| ~~P2~~ | ~~AI 学英语还缺「章节 / 金句」与结果落盘~~ | — | 已完成：`mt-core/study_store.rs`（`Cache`/`AskStore`，300 集上限 / 40 集问答 / 16 轮）统一落 `study-cache.json`；整集按块写 partial、重开自动续做；`study_ai.rs` 的 `chunk_count`/`chunk_spans`/`parse_chapters`/`parse_quotes`/`merge_*` 对齐真壳 `studyAnalyzeChapters`/`studyAnalyzeQuotes`（键 `ch:` / `q:`，±2 range，截断 18/8）|
| ~~P2~~ | ~~精听复读（`playRange` 循环 / 听本句 / 听原句）~~ | — | 已完成：`StudySheet.loop_range`/`loop_armed` + `tick` 复读分支（对齐 `study/runtime.js:101-149`）+ `study_play_range`/`study_play_item`。**起播阶段必须钉住 `elapsed`**：音频线程未起来时 `seek` 会丢，`pos()=0` 把 `elapsed` 拉回开头会让练习 key 被判成换句（`loop7.log` 已无「换句重建」）。另修：打开整集屏按需从缓存回填章节 / 金句（真壳渲染即读 `studyChapterEntry()`），失败态文案对齐真壳 `第 N / T 块失败。已保留前 K / T 块。点「继续剩余块」只重试第 M 块。` + 「从头开始」（`study_episode_fresh` 删 `ep:<id>:partial` 后重算）；`status_label` 的 ignored 改「已忽略」；章节空标题兜底「未命名章节」 |
| ~~P2~~ | ~~摘录本（distill 插件）整块没做，播放器「摘录」按钮误接分享卡~~ | — | 已完成：`mt-core/excerpt.rs`（`cue_index_at` + `window` 取窗，4 条单测）+ `mt-core/store.rs::Excerpt`（`excerpts` 带 `serde(default)`，老档兼容，上限 500）+ `src/app/excerpts.rs`（捕获/删除/清空/导出/跳集）+ `src/pages/excerpts.rs`（DISTILL 页 + 清空确认层）。**顺带修掉一个真 bug**：`render.rs` 里 reader 分支的外层 wrapper 少了 `.flex().flex_col()`，`reader_full` 的 `flex_1` 失效 → 贴底 95 dock 一直被推出视口（截图 `dx2.png` 无 dock、`dx3.png` 修复后出现），修完 player 门禁反而从 9.80 降到 9.29（更贴真壳）。验收：`dx4.log`（摘录 4.11..9.41）、`dx5/dx10.png`（列表）、导出 566B、`dx7`（跳集 + 00:04）、`dx8.png`（确认层）、`dx11.log`（删单条） |
| ~~P2~~ | ~~广告区间（adscan 插件）：只有设置页三个开关，没有扫描/面板/自动跳过~~ | — | 已完成：`mt-core/adscan.rs`（13 条赞助句式的无 regex 等价判定 + 强句式 + 合并/过滤/截断/外扩，5 条单测）+ `src/app/adscan.rs`（`ad_ranges`/`ad_skip_range`/`ad_jump_range`/`ad_auto_toggle`/`ad_auto_tick`）+ `src/player/adspanel.rs`（单集页 `episode.body.before` 面板）。**防重复跳**：`rt.ad_skipped` 记住刚跳过的区间，无音频源时 `pos()` 会把 `elapsed` 拉回起点，否则同一段会来回跳（真壳有音频不存在这条路）。验收：`ads3.png`（2 段）、`ads6.png`（自动跳过开 + toast）、`ads7.png`（跳过 → 00:23 + toast「已跳过 00:20」）、`ads8_time.png`（听开头 → 00:02）、`ads11.log`（自动跳过只打一次）、`ads15.png`（无赞助句空态）、`ads16.png`（单集页空态按真壳重画） |
| ~~P2~~ | ~~Podcasting 2.0 扩展（podcast20）：嘉宾/其他音源整块没做~~ | — | 已完成：`mt-core` 的 `Person`/`Alternate` + `catalog::parse_persons`/`parse_alternates`（两种字段名都认，老 catalog 无字段时为空）+ `src/player/p20panel.rs`（单集页 `episode.body.before`：谁在这集里 / 这一集的其他音源 / 复制直链）。两样都没有时整块不渲染，与真壳 `innerHTML=''` 同口径。验收：`p20_1.png`（三颗人物药丸 + 三条音源，视频源带 accent 标签）、`p20_2.log`（复制直链 → toast「已复制直链」） |
| ~~P3~~ | ~~金句卡版式与真壳 canvas 未对齐~~ | — | 已完成（2026-12-15）：`sharecard` 增 `Kind::Quote`（1080×1350，按真壳 `studyOpenQuoteCard` 逐条坐标：三色渐变 / 金色光晕 / 眉标 / 58px 衬线金句 7 行 / 36px 中文 4 行 / 900×2 金线 / 时间戳 30px / 集名 2 行 / 站点名截 34 字）；换行改成真壳 `studyWrapCanvasText` 同口径（有空格按词断、超行裁字补 `…`）；canvas baseline → `DrawString` top 用字体族 `GetCellAscent` 换算。预览浮层按真壳 `.quote-card` 收到 420px、图 3:4。平台近似写在函数注释：衬线落 `SimSun`（Windows 无 Noto Serif SC）。验收：`out/probe/quote/quote-smoke.png`、`out/probe/quote_card.png`、单测 `two_kinds_render_at_their_canvas_sizes`（直接读 PNG IHDR 断言画布尺寸）+ 环境钩子 `MYT_QUOTE=<句下标>` |
| ~~P3~~ | ~~章节 / 金句两屏与真壳的细节差~~ | — | 已完成（2026-12-15）：成功 toast「已生成 N 个章节。」/「已挑出 N 句金句。」（3000ms）、失败 toast 7000ms、空结果按真壳当失败抛「模型没有返回可用的章节。/金句。」、标题/摘要/理由走 `study_annotated`（术语表命中处 1px accent 62% 下划线）。两处平台近似写在函数注释里：GPUI 无 `text-decoration:dotted`、`CursorStyle` 无 `help` |
| — | `shots/` 里 `subs` / `subs2` / `subs3` / `subtitles` 四张是**旧版真壳首页**（导航还带已下线的「字幕中心」格），不是当前页面的参考帧 | 留着只作历史，不进 gate | 别拿它们当基线；现行字幕页参考帧是 `subs4-1120.png` |
| ~~P3~~ | ~~章节 / 金句屏未进叠图门禁~~ | 已用**自基线**覆盖（2026-12-15） | 真壳侧出不了这两屏的参考帧，所以 `gate.mjs` 新增 `--update-self` 与 `shots/self/`：比对「我们自己上一版」，闸口 3.0，只防回归。灵敏度已实测：换一份存档（章节内容不同）差 **13.80**，远超闸口。文案/版式仍按真壳 `ui.js` 逐条核对 |
| P3 | 真壳章节/金句参考帧仍缺：**卡点不在截图脚本，在 web 演示版没有字幕/学英语插件** | 自基线兜着，不阻塞 | 2026-12-15 已把 `refshot.mjs` 补到「能点、能前置注入、能换字幕」：`--pre-file`（批量塞 `localStorage`）、`--pre <js>`（可多次）、`--js`（可多次，按序执行）、`--scroll <y>`、`--transcript`（CDP `Fetch.fulfillRequest` 把 `catalog.json` 里 `transcript.url` 的 GitHub raw 响应换成本地 JSON）。实测能打开浮层骨架（`#studyBtn` → `[data-study-view=episode]`，`#studySheet` 类名有回显），**但 `#studySheet` 的 body 永远空、`hidden` 还在**，根因是 `12-subtitle.js:184` 的 `subtitlePluginOn()` 为假：`PluginHost` 在 `site/` 里没有 `subtitles` / `study` 插件（不是缺字幕——`--transcript` 注入后连 `Fetch.requestPaused` 都没触发，`cueEls=0`、页面仍是「本集只播放音频」占位）。下次出真帧只剩一条路：**用真壳桌面 exe**（`apps/windows/dist/ci/portable/mytranscript-desktop.exe`，自带 `builtin-plugins/*`）+ mock LLM（`out/scripts/mock_llm.py 8777`）手动跑一次，再 `--js` 点击取帧；脚本侧钩子已经就位 |
| ~~P3~~ | ~~`sharecard::render_to` 里按 `Kind` 累分支~~ | — | 已完成（2026-12-15）：抽成 `Spec { w, h, script }` + `static SPECS` 注册表 + `Kind::ALL`；`render_to` 只剩 `card.kind.spec()` 两行，加卡型 = 加变体 + 写 `*_script` + 加一行 SPECS。单测改成遍历 `Kind::ALL` 并断言 `Kind::ALL.len() == SPECS.len()`，同时核每个卡的 PNG IHDR 与 `Spec.w/h` 一致（`registered_kinds_render_at_their_spec_sizes`） |

| ~~P0~~ | ~~`verify.ps1` 第 5 步 `gate --reuse` 只比对旧截图，改完代码不重截也能绿~~ | — | 已完成（2026-12-15）：新增 `tools/stale.mjs`（源码最新 mtime vs `out/gate` 最新 `g-*.png`，根路径从脚本位置推导，默认容忍窗 **0**，需要缓冲显式传 `--max-age=<秒>`），`verify.ps1` 变成七步（fmt / clippy / test / import-audit / schema-audit / **stale** / gate），过期直接失败并给出重截命令 |
| ~~P0~~ | ~~clippy 不设防：只 `--quiet` 不 `-D warnings`，存量 ~160 条告警~~ | — | 已完成（2026-12-15）：`cargo clippy --fix` 清机械项（62 文件）+ 手工清类型/同块 if/冗余守卫/文档空行，`clippy --workspace --all-targets -- -D warnings` **0 告警**，已进 `verify.ps1`；`.github/workflows/verify.yml` 在 windows-latest 上跑 `verify.ps1 -SkipGate`（叠图门禁依赖真壳参考帧，只在本地跑） |
| ~~P1~~ | ~~文档漂移：`docs/开发方法论.md` 的数字全部失效；`eprintln!` 残留~~ | — | 已完成（2026-12-15）：过期文档顶部加「已被取代」横幅指向本文件 / `AGENTS.md` / ADR；4 处调试 `eprintln!`（启动分段、迷你窗 3 条、`MYT_GEO`）改走 `crate::log_*!`；`pages/search/mod.rs` 的 `#![allow(unused_imports)]` 已删，两个子模块改为各自显式导入 |
| ~~P1~~ | ~~71 个 `MYT_*`、75 处 `env::var` 散在 `src/`~~ | — | 已完成（2026-12-15）：新增 `src/probe.rs`（`var` / `var_os` / `on` / `flag` / `num`），`MYT_*`（含 `MYT_LOG` / `MYT_STATE_DIR` / `MYT_FFMPEG`）与 `boot` 的 9 个注入项全部走它；`tick.rs` 里那段 `OpenOptions` 直写 `graph-debug.log` 改成 `log_debug!`。`persist::write_allowed` 仍需扫描 `vars_os` 前缀，属于唯一的例外 |
| ~~P1~~ | ~~设置页把 6 套主题色 + 7 个包的三色又抄了一遍~~ | — | 已完成（2026-12-15）：`sw_of_kind` / `sw_of_pack` 搬成 `theme::Kind::swatch()` / `theme::Pack::swatch()`（注释写明这是真壳 `.swatch` 的 `--sw-bg/--sw-accent`，**不等于** `palette()`），设置页只调用 |
| ~~P1~~ | ~~裸色值仍有 42 处 / 18 文件~~ | — | 已完成（2026-12-15）：新增 `src/theme/tokens.rs` 固定色令牌（`white_91`/`poster_*`/`crt_*`/`practice_*`… 均返回 `Rgba`，带 `alpha_suffix_matches_channel` 单测），38 个文件的 `rgb(0xRRGGBB)`/`rgba(0xRRGGBBAA)` 全部替换；2026-12-15 曾声称 6/8 位裸 hex 计数 0（实际漏扫了 `src/app/theme.rs` 与多行 `rgba(\n 0x…)`）。2026-12-21 复核出生产代码回潮至 **1,037 处 / 44 个非主题文件**（重灾区 `player/wallpaper.rs` 366、`app/chrome_poster.rs` 105、`pages/home/poster.rs` 63），已全部收口进 `src/theme/tokens.rs`（新增 458 个固定色令牌，页面只调用令牌函数），并新增 `tools/color-audit.mjs` 接入 `verify.ps1`；当前生产代码裸色值 **0 处**（`node tools/color-audit.mjs` 退出码 0） |
| ~~P1~~ | ~~`tick()` 仍 352 行（原 460）~~ | — | 已完成（2026-12-15）：`tick.rs` 只留 ~60 行骨架（`float_sync` → `drain_events` → `poll_quote` → `poll_video` → `poll_practice` → `poll_toast` → `poll_tr_prime` → `poll_silence` → `poll_probe_hooks` → `poll_ads` → `poll_sleep` → `poll_audio_error` → `poll_art_motion` → 5s/20s 存盘），其余全部搬进 `tick_poll.rs` 的 `poll_*` 方法；听本句/复读的顺序敏感注释随代码一起搬走 |
| ~~P2~~ | ~~`skip_level`/`cont_mode`/`study_lang` 用 `u8`，`Saved` 里 `kind/pack/queue_order/lang` 用 `String` 存枚举~~ | — | 已完成（2026-12-15）：新增 `mt-core/store/enums.rs`（`SkipLevel`/`ContMode`/`StudyLang`/`LangMode`/`QueueOrder`/`ThemeKind`/`ThemePack`），手写 serde 保持线格式不变（数字枚举仍写 `u8`、字符串枚举仍写 id，越界走 `from_u8/from_id` 兜底），`Prefs`/`Saved` 与设置页 `spec` 全部枚举化；单测 `wire_shape_stays_legacy` / `numeric_enums_clamp_like_old_code` / `string_enums_roundtrip` |
| ~~P2~~ | ~~状态可见性只做了一半：`prefs/library/ui/rt` 仍全 `pub`~~ | — | 已完成（2026-12-15）：四个状态结构体字段全部私有，访问器（`x()` / `x_mut()`，Copy 类型按值、其余返回引用；`Runtime.writer` 为 `pub(crate)`）生成在各自 state 文件里；全仓 1573 处读、839 处写改走访问器（含 `settings/spec.rs` 的 `&Prefs` 参数；`Page` 补 `Copy`）。`_mut()` 直接赋值写作 `*x.f_mut() = v`；嵌套会话结构体（`StudySheet`/`AskPanel` 等）仍是普通数据，字段保持 `pub`。cargo fmt / clippy `-D warnings` / 单测全绿 |
| ~~P2~~ | ~~`Result<_, String>` 满天飞（`events.rs` 后台消息 / 服务层签名）~~ | — | 已完成（2026-12-15）：服务层与 `AppEvent` 统一 `AppResult<T>`（`src/error.rs::AppError`，含 `From<String>`/`From<&str>`）；`mt-core::llm` 自己定义 `LlmError`（`Display + Error`），`src/ai.rs` 映射成 `AppError::ai`。全仓 `Result<_, String>` 计数 0（除 `error.rs` 注释） |
| ~~P1~~ | ~~`OnceLock` 全局表：`art.rs` ×3 / `motion.rs` ×3 / `asr.rs::engine()` / `translate.rs` 缓存 / `writer` 全局 / `feed/search.rs` 槽位 / `winchrome.rs` `LAST`~~ | — | 已完成（2026-12-15）：`Art`（`rt.art`，39 处 `ui::cover*` 显式传句柄 + `FeedService`/迷你窗各持克隆）、`Motion`（`rt.motion`，字段全 `Arc`，事件回调/返回闭包拿 owned 克隆；`ui/chips.rs`/`ui/parts.rs` 加 `&Motion` 参数）、`asr::detect()` + `Runtime::asr_engine()` 懒探测缓存、`TranslateCache`（`rt.tr_cache`）、`Writer`（`rt.writer`）、删 `feed/search.rs`、删 `winchrome::LAST`。全仓 `OnceLock` 只剩 `T0` 启动计时、`Writer` 起线程闩、`store::dir()` 路径缓存 |

**2026-12-15 Rust 机制评审落地（借用 / 解析 / 类型 / lint）**

| 优先级 | 债 | 影响 | 处理 |
|---|---|---|---|
| ~~P1~~ | ~~渲染期每帧 `catalog.shows.clone()` 深拷贝整张节目表~~ | — | 已完成：`Catalog.shows` 改为 `Arc<[Show]>`（`mt-core` 不需要 serde `rc`，Catalog 不序列化），11 处渲染克隆变 O(1)；只有 `merge` 真有新增时重建切片。`pages/library/{console,page,show_a}` 改为借用目录 + 自建订阅小 Vec（`show_a` 只 clone 命中的那一条） |
| ~~P1~~ | ~~`store::dir()` 每次调用读 env + `create_dir_all`；`writer` 测试用 `unsafe set_var("MYT_STATE_DIR")`~~ | — | 已完成：`store::dir()` 用 `OnceLock<PathBuf>` 只在首次解析；`writer.rs` 抽成 `Writer { slots, cv, dir, worker }` 实例，单测构造临时目录的 `Writer` 并走 `store::save_at` / `study_save_at`，不再改进程环境变量 |
| ~~P2~~ | ~~release `panic = "abort"` 与 `StreamEnd` 的 Drop 语义矛盾、崩溃无落盘；`resolver = "2"`~~ | — | 已完成：去掉 `panic = "abort"` 保留 unwind；`AppState::run` 安装 panic hook，把位置/消息/backtrace 写到存档目录 `logs/panic-<ts>.log` 并保留 stderr；`resolver = "3"` |
| ~~P2~~ | ~~`PickSpec::labels() -> Vec<&'static str>` 每次调用建 Vec~~ | — | 已完成：换成 `label_at(i)` / `len()` / `widest_chars()`，`settings/layout.rs` 的 select 壳与弹层都改成按下标查表，渲染期零分配 |
| ~~P2~~ | ~~`Library` 派生 `Clone` 却全仓 0 次调用~~ | — | 已完成：删掉 `Clone`，并在结构体注释写明"误克隆一次就是全量深拷贝，快照一律走 `persist::fill_saved`"。编译器从此拦住误用 |
| ~~P1~~ | ~~`store::parse` 每次都先建 `Value` 树再 `from_value`（双次解析）~~ | — | 已完成：加快速路径——`from_str::<Saved>` 成功且 `v == SCHEMA` 直接返回，失配才回落 `Value + migrate`。`store/tests.rs` 增 `parse_fast_path_keeps_current_schema`（当前档原样读、v1 仍迁移） |
| ~~P1~~ | ~~`motion.rs` 的 `ratio_table().lock().expect("poisoned")` 会让渲染路径 panic；`fade`/`hover` 表只增不删~~ | — | 已完成：毒锁降级 `unwrap_or_else(|p| p.into_inner())`；两张 `String` 键表加 `ANIM_TABLE_CAP = 4096`，超限整体 `clear()`（代价只是少量元素动画落终态，远优于长会话一直涨） |
| ~~P1~~ | ~~`Cargo.toml` 无 `[workspace.lints]`/`[profile.release]`，`rust-toolchain.toml` 无 `components`~~ | — | 已完成：`[workspace.lints]` 钉 `unsafe_op_in_unsafe_fn` 与 `clippy::{dbg_macro, print_stdout, todo, unimplemented} = "deny"`（`print_stdout` 逼停了 4 处调试 `println!`：2 处删、2 处 `#[allow]` 在 `src/bin/` 诊断工具上显式破例）；`[profile.release]` 加 thin LTO + `codegen-units=1` + `strip`；工具链补 `components = ["rustfmt","clippy"]` |
| ~~P1~~ | ~~`mt-core` 无集成测试，改内部模块时公共契约无人守~~ | — | 已完成：新增 `crates/mt-core/tests/public_api.rs`（6 条，只走 `pub`）：v1 档迁移不丢 `listen_log`、当前档 roundtrip、`{}` 当空档、坏 JSON 报错而非 panic、落盘字段名稳定、`clock`/`duration_label` 口径 |
| ~~P1~~ | ~~27 个 `unsafe` 块只有 1 条 `SAFETY`~~ | — | 已完成（`87a1e07`）：28 个块逐条补**真实不变量**（`winchrome.rs` 的 `EnumWindows` 回调 `lparam` 生命周期与 `SetWindowLongW` 线程约束、`audio.rs` 的 `waveOut` header 指向 `Session` 持不扩容的 `bufs`），`clippy::undocumented_unsafe_blocks = "deny"` 已开。上一轮"这轮不引 lint"的判断偏保守，被实测推翻 |
| ~~P2~~ | ~~13 个 `Option<Receiver<T>>` 各自 `try_recv`~~ | — | 已完成：`Runtime` 上 16 个 `Option<Receiver<_>>` 全部删除，换成 `bus: Bus` + `inflight: HashSet<Task>`；结果统一 `AppEvent`，tick 顶部一次 `drain_events`（`app/dispatch.rs`）。**三处语义细节**：① 事件自带 `ep`/`path`/`key`，换集后迟到的旧结果在分发处丢掉（以前靠把接收端置 `None` 作废）；② 多块流（整集/章节/金句）原来靠「发送端断开」判结束，改用 `StreamEnd` 守卫——`Drop` 才发结束，panic 也不会一直转圈；③ `graph_busy`/`asr_busy`/`ai_models_busy` 三个与 `Option<Receiver>` 重复的布尔一并删掉，改读 `busy(Task::X)`。单测 2 条（`StreamEnd` 在 `Drop` 发结束、单通道保序且空时 `Empty`） |
| ~~P2~~ | ~~27 个匿名 `thread::spawn`（只有 `writer` 具名）~~ | — | 已完成（`f6be07f`）：`src/task.rs::spawn(name, f)` 全仓替换 24 处（另 3 处是 `writer` 已具名与测试内线程），命名「域-动作」（`asr-run`/`download`/`feed-refresh`…），起线程失败打 `log_warn!`；单测 `spawned_thread_carries_its_name` 用 `thread::current().name()` 钉住 |
| ~~P2~~ | ~~`Saved` 每 5s 全量构造 + `to_string_pretty`~~ | — | 已测（2026-12-15）并维持现状：真实 `state.json` 29,582 B（compact 21,186 B）；`Saved::clone` 16µs、`to_string_pretty` 44µs（序列化在写线程，5s 一次），当前规模下 pretty 的可读性值这个钱；等 `state.json` 过 100 KB 再换 `to_writer` 紧凑写 |
| ~~P2~~ | ~~`Saved` 的 `progress`/`videos`/`video_pos`/`cue_favs`/`listen_log` 仍是元组~~ | — | 已完成：升 `SCHEMA=3`，五个字段换成 `VideoItem`/`PosItem`/`CueFav`/`ListenEntry`（`items.rs`）；`migrate` 的 `from < 3` 分支把元组数组抬成对象数组；反序列化仍**两种形状都认**（`entry_list`），所以半升级档、手改档都不会退成默认值。三条单测：v2 五字段搬迁、同表混合形状、v3 写出的是对象。**顺带修掉两个只写不读**：`cue_favs` 以前重启就空（收藏的句子存了看不见），现在 `restore` 回灌；`progress` 以前每 5s 就按队列就地重建、老档进度第一次存盘即丢，现在照 `video_pos` 的规矩在上一份档上增量更新 |
| P2 | `Saved.progress`（每集秒数）写盘但不回灌 `progress_seed` | 真壳重启后「继续收听」读的是它，我们读的是 demo 基线 | **这一轮刻意不接**：真壳首屏那两条进度在叠图门禁里是固定基线，灌真实进度会让首页对不上真壳参考帧。要接就先决定「首页按真实进度渲染、参考帧跟着重拍」——那是产品口径变更，不是重构 |

## 11. 仓库卫生

- 根目录只允许：`Cargo.toml`、`Cargo.lock`、`rust-toolchain.toml`、`README.md`、`AGENTS.md`、`src/`、`crates/`、`docs/`、`tools/`、`scripts/`、`data/`、`shots/`。
- 生成物统一 `out/`（已 gitignore）：`out/shots/`（我们截图）、`out/gate/`（门禁产物）、`out/probe/`（临时）、`out/logs/`。
- 一次性脚本进 `out/scripts/legacy/`，不删（保留溯源），但不进版本库。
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

## 14. 日志与错误速查

| 场景 | 写法 |
|---|---|
| 写档失败 | `if let Err(e) = store::save(&saved) { crate::log_error!("store", "写档失败：{e}"); }` |
| 读档坏档 | `crate::log_warn!("store", "坏档 {path}: {e}")`（原文另存 `.bad-<ts>`） |
| 后台抓取结果 | `crate::log_debug!("feed", "榜单 cn/{genre} -> {} 条", rows.len())` |
| 想看 debug | 启动前 `$env:MYT_LOG='debug'`（或 `info/warn/error/off`） |

