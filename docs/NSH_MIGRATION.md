# MyTranscript → nsh 全量迁移说明

本文记录 MyTranscript 从「Android Kotlin/Compose + Windows Rust/GPUI 两套 UI」迁移到 [nsh](https://nsh.dev)（Rust 运行时 + TSX 界面）的最终架构、能力矩阵、数据迁移、全端打包方式与未完成边界。上一版“纯 TSX 子集”说明已由本文替换。

## 1. 结果摘要

- **一份界面代码**：Windows、Android、Web 共用 `nsh/App.tsx` 与 `nsh/src/**`（TSX + TypeScript），不再维护 Kotlin Compose 与 GPUI 两套 UI。
- **Rust 核心复用**：`nsh/ext/myt-core` 通过 nsh 原生模块（nshm）包装原 `crates/mt-core`，已接入 Hash/Text/Format/Lyrics/Color/Radio/RadioEdit/Theme/Plugin 以及媒体模块 MediaAudio/MediaVideo/MediaAsr，并新增基于真实 QuickJS 的 `QuickJs` 运行时模块（`src/quickjs.rs` / `quickjs_engine.rs` / `quickjs_stub.rs`）；类型声明由 `nsh check` 生成到 `nsh/.nsh/types/myt-core.d.ts`。
- **Android 原生宿主**：`nsh/android-host/` 提供 Kotlin 宿主库（AAR）+ TS 适配层 `src/platform/android.ts`，接入前台服务、MediaSession/通知播控、桌面小组件、锁屏/灵动岛/AOD 歌词桥接、深链、通知权限、文件选择与分享。
- **桌面壳**：`src/desktop.ts` 接入原生应用菜单、托盘、全局快捷键、窗口标题、任务栏进度与单实例。
- **媒体能力**：`src/media` 接入 Rust/symphonia 音频解码分析与 16 kHz 单声道采样、MP4/MOV/WebM/WAV/MP3/FLAC/OGG 元数据探测、ffmpeg 单帧抽取、faster-whisper 后台转写与 SRT 字幕；缺失 ffmpeg/Python 的平台明确降级，详见 `nsh/src/media/README.md`。
- **业务能力**：电台目录与同步、播客 RSS/OPML、音乐首页与 provider 契约、播放队列/倍速/定时关闭、主题 schema v2 与在线样式仓库、插件平台（本地导入/权限/签名/声明式运行时）、AI/转写/学习工具全部在 nsh 端有对应模块与页面。
- **全端产物**：Windows 安装器/便携包、Android APK、Web 静态站点均可由 `nsh package` 构建，Linux/macOS/iOS 由 GitHub `nsh-package` 工作流在对应 runner 构建并上传 artifact；Web 与 iOS 也已编入真实 QuickJS（`wasm32-unknown-unknown` / `aarch64-apple-ios`）。
- **并行方式**：本轮按 `docs/nsh-rewrite/PLAN.md` 拆成 core/plugins/content/ai/themes/android 六个独立 worktree 工作流并行开发，最终在 `nsh/integration` 汇总并解决共享文件冲突。

## 2. 工程结构

```
nsh/
├── nsh.json                      # 名称/ID/版本 0.1.1 (2)、单实例、myt-core 依赖、平台能力、Android 宿主 AAR
├── nsh.lock                      # myt-core 依赖锁文件
├── App.tsx                       # 根组件：启动、桌面/安卓宿主桥、主题同步、Sidebar/BottomTabs/MiniPlayer/Toast
├── assets/                       # 图标与内置试听「夜航」
├── ext/myt-core/                 # Rust nshm 扩展：包装 crates/mt-core + 媒体能力
│   └── src/{lib,color,plugin,radio,radio_edit,theme,media_util,media_probe,media_audio,media_video,media_asr}.rs
├── android-host/                 # Kotlin Android 宿主库与预构建 AAR、Gradle wrapper、构建脚本
│   ├── host/src/main/java/com/myt/nshhost/*.kt
│   ├── prebuilt/{nsh-android-host.aar,kotlin-stdlib.jar}
│   └── build.ps1 / README.md
└── src/
    ├── store.ts                  # 全局状态：导航、主题/资产、播放、队列、持久化、MediaSession 所有权护栏
    ├── desktop.ts                # 桌面菜单/托盘/全局快捷键/窗口标题/任务栏进度
    ├── ui.tsx                    # 基础组件与图标
    ├── pages/                    # 16 个页面（Home/Radio/Library/Me/Player/Themes/Plugins/About/Appearance/
    │                             #   MusicHome/Podcasts + 6 个 AI/转写/学习页面）
    ├── content/                  # 电台领域层、播客 RSS/OPML、LRC、mock provider
    ├── media/                    # 音频图/波形/采样、视频探测/抽帧、ASR 适配、SRT（见 README）
    ├── contracts/media.ts        # 音乐 provider / 曲目 / 搜索契约
    ├── theme/                    # schema v2 运行时、内置主题、资产、字体、主题包 zip/JSON
    ├── repos/                    # 多仓库在线主题/样式画廊、缓存、镜像与校验
    ├── plugins/                  # 插件平台（详见 src/plugins/README.md）
    ├── ai/                       # LLM 协议、问答、概览、导图、广告/学习解析、规则、状态
    ├── transcript/               # 转写文档、导出（docx/SRT/VTT/知识库）、翻译、词典、说话人、分享卡
    ├── study/                    # 生词 SRS、练习、摘录、年度回顾、存储适配
    └── platform/android.ts       # 安卓宿主 TS 适配层（含非安卓目标的无害回退）
```

## 3. 各工作流能力

### 3.1 桌面壳（`src/desktop.ts`）

- 原生应用菜单：文件（隐藏到后台/关闭/退出）、播放（播放暂停/上一首/下一首/快退 15s/快进 30s、标记此刻 `mod+alt+m`、摘录当前句 `mod+alt+e`、停止）、视图（各页面/主题/插件/外观、悬浮字幕窗 `mod+alt+h`、最小化/缩放/全屏）、帮助（检查更新… `mod+shift+u`、关于 MyTranscript）。
- 托盘图标与动态 tooltip；主窗口显示/隐藏/聚焦；托盘菜单含播放/标记此刻/摘录当前句/悬浮字幕窗/导航/设置/检查更新…。
- 全局快捷键：`mod+alt+W` 显示隐藏、`mod+alt+Space` 播放暂停、`mod+alt+←/→` 上/下一首、`mod+alt+shift+←/→` 后退 15s / 前进 30s、`mod+alt+M` 标记此刻、`mod+alt+E` 摘录当前句、`mod+alt+H` 悬浮字幕窗（Windows 上 `mod` 即 Ctrl）；快捷键注册状态在「关于」页展示。
- 窗口标题跟随当前曲目/电台，任务栏进度跟随播放进度；`nsh.json` 开启 `singleInstance`。
- SMTC / 系统媒体控件：`src/desktop.ts` 的 `applyMediaMetadata` 在曲目变化时把标题与副标题写入 `nsh MediaSession.metadata`（Windows SMTC 显示 title/artist），播放状态与 play/pause/stop 动作沿用 store 既有绑定；时间轴/封面/上下一首 nsh 0.12 无 API，交给可选原生桥（见 3.1.1）。
- 自动更新：`src/desktopUpdate.ts` 接入 `nsh/updater`（`checkForUpdate` / `downloadUpdate` / `installAndRestart` / `installOnQuit` / `promptForUpdate` / `shellInfo`），`nsh.json` 配置 `updater.github = lzoreal/MyTranscript-GPUI`；「关于 → 软件更新」展示检查/下载进度/安装/错误/重试，帮助与托盘菜单的「检查更新…」调用原生更新提示；未打包或未配置更新源时明确提示不可用，不伪造成功。桌面发布清单（`latest.json` / 签名 / 归档）要求见 `docs/auto-update.md`。
- 全局快捷键补齐到 9 项：原有 6 项不变，新增「标记此刻」`mod+alt+m`（当前播放句及相邻句存入摘录本）、「摘录当前句」`mod+alt+e`（当前转写/歌词句，未播放时回落到 AI/转写稿摘录路径）、「悬浮字幕窗」`mod+alt+h`；播放/视图菜单与托盘同步提供入口，关于页列出注册状态与悬浮字幕窗开关。标记/摘录逻辑在 `src/desktopActions.ts`（`captureTrackLineExcerpt` / `markMoment` / `excerptNow`），播放器转写面板的「标记此刻」「摘录当前句」与逐句「摘录」复用同一路径（逐句摘录对带转写的任意曲目开放，不再仅限演示曲）。
- 悬浮字幕窗：`src/floatingCaptions.tsx` 用 `nsh/desktop` 的 `Window.open(..., { kind: "overlay", ... })` 打开真实置顶字幕浮层（点击穿透、不抢焦点、不占任务栏；`nsh.json` 的 `windows` 能力授予 `normal` 与 `overlay`，`max: 4`）。内容跟随 `track()` / `playback()` 的当前转写或歌词行（有转写优先，其次歌词），无曲目/无字幕给出空态；非桌面或能力被拒时 toast 明确降级。字幕取行、摘录边界与纯函数在 `src/desktop/captions.ts`。限制：overlay 点击穿透、不可拖动，关闭只走快捷键/菜单/关于页开关，位置固定在屏幕居中；记住位置与拖动需后续 nsh 提供 overlay 命中测试/移动 API，或用普通置顶窗口 + 自绘拖拽区。
- 非桌面目标全部 API 走 `isAvailable=false` 降级，不污染 Web/Android 包。

#### 3.1.1 nsh 0.12 桌面能力核对、缺口与接入点

| 能力 | nsh 0.12 现状 | 本次处理 | 缺口 / 后续接入点 |
| --- | --- | --- | --- |
| 悬浮字幕窗 | 可用：`nsh/desktop` 多窗口 `Window.open(component, options)`、`Window.get`、`WindowRef.close/on`；`kind: "overlay"` 提供透明、点击穿透、不抢焦点、任务栏之上、跨工作区；需 `capabilities.windows` 的 `overlay: true` 与 kinds | **已实现**（`src/floatingCaptions.tsx`，真实窗口 + headless `windowIds()` 验证开关） | overlay 命中穿透、无边框不能拖动/改尺寸；`WindowRef.setBounds` 仅能程序定位。后续：记住位置并用 `setBounds` 放到上次位置；或新增 nsh API 支持 overlay 接收拖动、或改用 `kind:"panel"` + `level:"floating"` + 自绘拖拽区（可点击但有标题栏/焦点行为差异） |
| 桌面壁纸（WorkerW） | **不可用**：`nsh/desktop` 只管理自身顶层窗口；`WindowRef` 无原生 HWND/父窗口/SetParent；无 wallpaper 类窗口或桌面层嵌入 API；`windows()` 返回的 `WindowHandle` 也不暴露句柄 | **契约适配器**（`src/desktopNative.ts`：`attachDesktopWallpaper` / `detachDesktopWallpaper` / `installDesktopNativeBridge`），无桥时返回 `{ ok:false, supported:false, reason: DESKTOP_WALLPAPER_GAP_REASON }`，绝不伪造成功；未接入 UI | 所需 nsh/原生 API：① 取得某个 nsh 窗口的 Win32 HWND（如 `WindowRef.nativeHandle()` 或 host 侧 `AppView::hwnd()`）；② 嵌入 WorkerW（`FindWindow("Progman")` → `SendMessageTimeout(0x052C)` → 枚举 `SHELLDLL_DefView` 的父 `WorkerW` → `SetParent` + 调整 bounds），或在 nsh-platform-windows 增加 wallpaper window kind。接入点：给 `myt-core` 增 Windows nshm 模块（或 Rust host 插件）实现 `DesktopNativeBridge.attachWallpaper/detachWallpaper`，在 `App` 启动时 `installDesktopNativeBridge(...)`；随后在桌面关于页或视图菜单调用 `attachDesktopWallpaper({ windowId: "floating-captions" })` |
| SMTC | 部分可用：`nsh MediaSession` 在 Windows 映射 SMTC 的 `metadata { title, artist, album }`、`playbackState`、`setActionHandler("play"｜"pause"｜"stop")`；**无** `nexttrack/previous/seekto/seekforward/seekbackward`、无 `duration/position/playbackRate` timeline、`MediaMetadata.artwork` 未出现在类型里 | **已实现 nsh 能做的部分**：`applyMediaMetadata` 同步 title/artist，播放状态与 play/pause/stop 沿用 store 绑定 | 其余能力在 `desktopNative.ts` 的 `DesktopSmtcState` 契约中（artworkUrl / durationSec / positionSec / playing），经 `syncDesktopSmtc` 交给可选原生桥，无桥 no-op；`desktopSmtcStateFor` 已在 DesktopHost 每 tick 调用并做整秒去重。后续接入点：nsh 增加 `MediaSession.setPositionState` + `nexttrack/previous/seek*` action（或 Windows 原生 nshm 模块直接持有 `SystemMediaTransportControls`，通过 `DesktopNativeBridge.syncSmtc` 同步、再向 TSX 派发命令） |
| 自动更新 | 可用：`nsh/updater`（`checkForUpdate/downloadUpdate/installAndRestart/installOnQuit/promptForUpdate/shellInfo`），`nsh.json` `updater` 源；GitHub 源要求 Release 提供 `latest.json` | **已实现**（见 `docs/auto-update.md` 桌面端章节）；缺清单/未打包时如实报错或降级 | CI 需增加 Windows 打包 + `nsh update-manifest` 上传 `latest.json`（及 `.sig`）；如需强制校验签名则 `nsh keygen` 后把公钥写入 `updater.publicKey` |
| 全局快捷键 | 可用：`GlobalShortcut.register(accelerator, fn)` 异步注册返回是否成功；`Menu`/`Tray` 可用 | **已实现 9 项**（含 Ctrl+Alt+M/E/H），注册状态在关于页 | 被系统占用时仅显示「被占用」，后续可做改键/冲突提示 |

### 3.2 Rust 核心（`ext/myt-core`）

- 真实调用原 `mt-core`，不是 TS 重写占位；当前暴露 Hash/Text/Format/Lyrics、Color/Radio/RadioEdit/Theme/Plugin、`QuickJs` 以及 MediaAudio/MediaVideo/MediaAsr 模块。
- `QuickJs` 在桌面目标（Windows / macOS / Linux）、Android、iOS 与 Web（`wasm32-unknown-unknown`）目标编入真实 QuickJS 引擎（复用 nsh 自身的 `quickjs-jit` 0.15.5，别名 `rquickjs`；Android 经 `aarch64-linux-android` 等 Rust 目标编译进 `nsh-android-host.aar`/原生库，Web 使用 NDK clang 交叉编译、本机已实测 5m47s 产出 16.48MB 站点，iOS 经 `aarch64-apple-ios` 目标由 macOS runner 编译）。
- `nsh check` 检查并构建 Rust crate，生成 TS 类型声明；`nsh test src/core-native.test.ts` 验证基础调用，`src/plugins/quickjs-native.test.ts` 验证真实 QuickJS 执行、权限撤销、超时与错误隔离，`src/media/media.test.ts` 验证媒体能力。
- 媒体模块（`media_*.rs`）会读取本地媒体、在系统临时目录落盘，并调用本机 ffmpeg/Python 的本地子进程，但仍不联网、不碰 UI；纯计算模块保持零 IO。原 Android JNI/GPUI 的下载与在线音源仍未迁入。

### 3.3 内容与播放（`src/content`、`src/pages/MusicHome.tsx`、`Podcasts.tsx`）

- 电台：全量目录（内置数据 + 远程增量同步）、规范化、关键词搜索、按国家/语言/分类/排序的分面筛选与分组；状态 schema 从 v1 迁移到 v2，含目录缓存上限与大目录元数据同步。
- 播客：RSS 抓取与解析、OPML 导入导出、订阅持久化、单集列表与播放、章节/transcript 元数据；单集边界处理。
- 音乐首页：宿主页通过 `MediaProvider` 契约搜索曲目/艺人/专辑并播放，内置 mock provider；与插件 provider 门面（`media.home`）对接。
- 播放增强：播放队列（打开/跳转/移除/清空）、随机/顺序/循环模式、倍速（0.5×–2× 循环）、定时关闭（时长/播完当前曲）、LRC 解析、单曲/直播边界。

### 3.4 主题系统（`src/theme`、`src/repos`、`Themes.tsx`）

- 保留 `theme.json schema v2`：调色板、`style`、`player_style`、`lyric_style`、`effects`、背景图与叠加效果；主题运行时会解析为 `ResolvedTheme`，支持浅色/深色/跟随系统、高对比度、E-Ink、减少动效降级。
- 6 套内置主题（纸感、苹果播客、Spotify、播控台、海报墙、夜读）与独立播放器样式（cover/minimal/vinyl/poster）和歌词样式槽，可单独切换并实时预览。
- 主题包导入/导出：ZIP 与 JSON，附带资产（图片/字体）校验、大小限制、字体注册、`myt.nsh.theme-assets.v1` 持久化；导出走桌面保存对话框或剪贴板回退。
- 多仓库画廊：`src/repos/gallery.ts` 支持仓库优先级/添加/移除/上移下移、6 小时缓存、镜像/部分失败回退、在线主题/播放器样式/歌词样式预览与下载校验、过期请求丢弃；页面仍严格只保留远程样式，不建设插件市场。
- 页面：主题列表、当前主题与槽位选择、导入导出、在线样式（刷新/错误/空态/缓存回退）、主题仓库管理。

### 3.5 插件平台（`src/plugins`、`Plugins.tsx`）

详见 `src/plugins/README.md`。摘要：

- 协议：`manifestVersion: 1` 新清单与旧 JSON 音源清单迁移；版本规范化/semver/apiVersion 窗口；20 项权限目录、分组、高危标记与逐项授权确认。
- 本地导入：`.zip`（纯 TS raw DEFLATE/ZIP 解析，限额对齐 Rust）、manifest JSON、洛雪 `.js/.mjs` 头元数据包装；**没有也不建设在线插件市场/商店**。
- 包签名：Ed25519 校验（`signature.json`，路径排序摘要），受信公钥策略；强制签名开启后未签名本地导入被拒绝。
- 注册表：独立 `myt.nsh.plugins.v1` 持久化，旧 `myt.nsh.state.v1` 插件数组迁移；安装/更新/启停/权限撤销/移除生命周期与运行时错误展示。
- 运行时：声明式插件由宿主直接执行（首页插槽 + 声明式音源抓取）。原生 QuickJS 已接入桌面端（Windows / macOS / Linux）、Android、iOS 与 Web（wasm32）：`nsh/src/plugins/quickjs.ts` 调用 `myt-core` 的 `QuickJs` 模块，加载 `files[entry]` ES Module，注入 `mytranscript` 虚拟模块（`providers.register` / `sources.register` / `authorize`），经 `createPluginHostApi(pluginId)` 挂载宿主转发实现，支持 activate / deactivate / invoke、默认导出生命周期钩子、授权实时同步、超时中断与可读错误回传；`store.ts` 启动时调用 `registerNativeQuickJsRuntime()`，hydrate 后调用 `activateEnabledPlugins()` 恢复已启用的持久化脚本插件。`registerNativeQuickJsRuntime()` 在引擎不可用目标仍回到 `QuickJsFallbackRuntime`（页面状态“需 QuickJS 运行时 · quickjs”，启用返回 `RUNTIME_UNAVAILABLE`）。宿主桥已注册实现的 provider/source 仍可按契约调用（`media.home`、`sources.getStream`，仅 HTTPS）。
- 页面：插件列表、状态/权限标签/签名状态/错误、导入、权限确认面板（`plugin-auth-dialog-*`）、移除确认面板（`plugin-remove-dialog-*`）、空态；测试覆盖迁移与交互、QuickJS zip 插件导入启用及重启恢复运行。

### 3.6 AI / 转写 / 学习（`src/ai`、`src/transcript`、`src/study` 与 6 个页面）

完整能力矩阵见 `docs/nsh-rewrite/workstream-ai-capabilities.md`。摘要：

- AI：7 个服务商/OpenAI·Claude·Gemini 协议、仅 HTTPS/本机 loopback 的 URL 策略、单集与跨集问答检索、概览、思维导图、广告扫描、学习 AI 解析、智能规则；设置页配置模型/Key；无 Key 时明确空态不伪造回答。
- 转写：JSON/VTT/SRT 解析（SRT 支持 BOM/CRLF/双语/标签清洗）、双语合并、时间轴、说话人、翻译 4 引擎与缓存、词典、SRT/VTT/纯文本/Word(docx)/ZIP 导出、Markdown/Obsidian 知识库构建、1080 分享卡片 SVG 与保存；入口为播放器转写页与 `Transcript` 页，导入走剪贴板字幕；`Transcript` 页「转写音频」接入本地 ASR 后台作业（见 3.8）。
- 学习：生词 SRS 阶梯/到期队列/统计/CSV、练习判分、摘录定位与 Markdown 分组、年度回顾；存储键 `mt.nsh.*`（AI 配置/缓存/问答/历史、study、excerpts、transcript、yearReview）。
- 页面：`Ai`、`AiSettings`、`Transcript`、`Study`、`YearEnd`、`ShareCard`；入口在「我的」与播放器。

### 3.7 Android 原生宿主（`android-host/`、`src/platform/android.ts`）

详见 `nsh/android-host/README.md`。摘要：

- Kotlin 库 `com.myt.nshhost`（compileSdk 36、minSdk 26），连同 `kotlin-stdlib.jar` 由 `nsh.json` 的 `android.libraries` 合入 APK；资源动态 `getIdentifier` 取，不生成 R 类。
- 组件：`HostInitProvider`、`HostFileProvider`、`PlaybackService`（前台服务 + MediaSession + 耳机键 + noisy 暂停）、`TransportReceiver`、`PlaybackWidgetProvider`（桌面小组件）、`DeepLinkActivity`（`myt://`）、`HostPermissionActivity`、`HostPickerActivity`。
- 歌词桥接：`LyricsPublisher` + `HostLyricRules` 支持 HyperOS 焦点通知协议（legacy / focus_v3 探测）及兼容降级；状态接口返回能力与 limitations。
- TS 桥：`App.tsx` 中 `useAndroidHostBridge()` 同步播放会话与歌词、监听 transport/深链、首次播放请求通知权限；`store.ts` 在原生宿主激活时让出 `MediaSession` 所有权，避免与原生会话冲突；非安卓目标无害回退。
- 原生侧 JVM 单测（`HostLyricRulesTest` 等）已由 Android 工作流跑通；真机手感仍需回归。

### 3.8 媒体（`src/media`、`ext/myt-core` 的 `Media*`）

详见 `nsh/src/media/README.md`。摘要：

- nshm 原生面：`MediaAudio`（symphonia 解码 + 与原 `audiograph.rs` 同口径的 RMS 包络/均值/峰值/静音区间；流式线性重采样为 16 kHz 单声道 16-bit WAV，symphonia 解不了且本机有 ffmpeg 时回退转码）、`MediaVideo`（纯 Rust 解析 MP4/MOV/M4A/M4V/WebM/MKV/WAV/MP3/FLAC/OGG；ffmpeg 提取单帧 JPEG 并解析实际宽高；无 ffmpeg 返回 `ffmpeg_unavailable`）、`MediaAsr`（探测 Python 3.10 + faster-whisper，单并发后台线程作业，轮询进度/分段、可取消并终止子进程，`HF_HUB_OFFLINE=1` 离线模型）。
- TS 层：`audio.ts/video.ts/asr.ts/subtitles.ts`，输入统一支持 bytes/base64/file，失败统一 `{ ok:false, error:{ code, message } }`；`setAudioBackend/setVideoBackend/setAsrBackend` 可注入平台后端；`waveformFromPcm16` 与 `loudnessGain` 提供纯 TS 后备；ASR 失败区分 `engine_unavailable`/`busy`/`cancelled`/`transcription_failed` 等，不返回假识别结果。
- 平台矩阵：Windows 全可用（纯 Rust 探测/解码 + 本机 ffmpeg/Python）；Android 上纯 Rust 探测与 symphonia 覆盖的音频解码可用，但无 ffmpeg/Python，抽帧与 ASR 明确降级为 `ffmpeg_unavailable`/`engine_unavailable`（后续以 MediaCodec/MediaMetadataRetriever、Vosk 或远程后端注入对应后端接口（`AudioBackend`/`VideoBackend`/`AsrBackend`））；Web 无子进程，抽帧/ASR 降级，纯 TS 波形与 SRT 可用，含 symphonia 的 wasm 打包尚未验证。
- 页面接入：`Transcript` 页「转写音频」「取消转写」「导入字幕（SRT/VTT/JSON）」已接；播放器页波形与视频预览的 API/接入点已导出并记录在 README（当前 nsh 播放器无 PCM tap，未接播放器页面）。

## 4. 数据与迁移

| 存储键 | 内容 | 迁移 |
| --- | --- | --- |
| `myt.nsh.state.v2` | 外观、辅助显示、主题与槽位、自定义主题、订阅/收藏/历史、插件旧数组、电台排序/分组/缓存版本、播客订阅、播放倍速 | 启动优先读 v2，没有则读 v1 并写回 v2；电台收藏 ID 按目录迁移表映射 |
| `myt.nsh.theme-assets.v1` | 自定义主题资产（图片/字体） | 启动校验恢复并注册字体；损坏忽略 |
| `myt.nsh.plugins.v1` | 插件注册表 + 信任策略 | 读取旧 state 的 plugins 数组规范化迁移；新键损坏回退内置清单 |
| `myt.nsh.gallery.v1` / `previews.v1` / `repo.<hash>` | 仓库列表与在线样式缓存 | 6h 过期，离线/部分失败回退缓存 |
| `mt.nsh.ai.*`、`mt.nsh.study`、`mt.nsh.excerpts`、`mt.nsh.transcript`、`mt.nsh.yearReview` | AI 配置/缓存/问答/历史、生词 SRS、摘录、转写、年度回顾 | 各自解析校验，损坏回退默认值 |

## 5. 响应式约定（后续维护必读）

nsh 0.12 的组件函数只运行一次，信号读取需要绑定在 JSX/effect 或返回的渲染函数中：

1. 页面组件写成 `export function Page() { return () => { ... }; }`；组件体内读取的信号不会自动追踪。
2. 输入框/滑杆不要放进会随输入重建的组件体：搜索页把 `Input` 留在稳定外层，把结果区下沉到只读查询信号的子组件，避免失焦丢字；外观字号滑杆只在 JSX 绑定里读值。
3. 列表使用 JSX `.map` 而非 `Each`（`Each` 会缓存行闭包）；`key` 属性当前不受支持。
4. 高频播放进度只让叶子组件（`SeekBar`）读 `playback().current`；整页/行列表通过派生信号订阅：`PlayerScreen` 只读 `playbackActive()`/`playbackBuffering()`，`Controls`/`MiniPlayer`/`ContinueCard`/`StationRow` 只读 `playbackActive()` 或 `playbackStatus()`/`playbackError()`；`LyricsView` 用 `computed` 只派生当前行索引，`LyricRow` 逐行订阅（歌词结构/文案不再随 tick 重建）；`TranscriptView` 同理用 `activeCue` computed + `TranscriptRow`。新增组件需要播放状态时优先从这些窄选择器取值，不要整段读取 `playback()`。
5. `nsh/base` 的 `Switch`/`Slider` 无默认尺寸，必须显式给宽高并验证无障碍树与点击区域。
6. **effect 内不要写信号**（nsh debug 构建会报 "a signal was written in an effect" 并重入响应图）。主题同步已改为事件写入：`syncRuntimeTheme` 仅由 `applyRuntimeTheme` 调用，后者挂在 `setActiveTheme`/`installThemeSpec`/`removeCustomTheme`/`setAppearance`/`updateA11y`/`resetAppearance` 与 `bootstrap`（异步恢复状态之后）里；新增会改 `activeThemeId`/`themeSpecs`/`appearance`/`a11y` 的入口时必须同时调用 `applyRuntimeTheme()`。异步页面加载（如 `MusicHome.loadHome`）不要直接在 effect 中调用会在开始时同步写加载态的函数，应把触发放进 `queueMicrotask` 并用取消标志/请求序号丢弃过期结果；渲染期间也不得写信号（`AiSettings` 草稿改为渲染只读回退快照，用户编辑或重置时才写 `draft`）。

## 6. 测试与验证

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
Set-Location D:\gpui-probe\nsh
nsh check
nsh test                 # 全量 headless 测试

# 并行 worktree：独立 target 目录，避免与主工作区争用编译锁
$env:CARGO_TARGET_DIR='D:\gpui-target-qa'
Set-Location D:\gpui-worktrees\qa\nsh
nsh check
nsh test
```

2027-01-01 第二轮集成（`nsh/integration2`，`CARGO_TARGET_DIR=D:\gpui-target-integration2`）复跑：`nsh check` 通过；`nsh test` **198 项（197 通过、0 失败、1 跳过，约 2m19s）**。第二轮并行工作流各自在独立 worktree 验证：工作流 1（QuickJS 原生执行）`nsh test` **130 项全部通过（0 失败，约 10s）**；工作流 3（媒体，`CARGO_TARGET_DIR=D:\gpui-target-media`）`nsh test` **158 项（157 通过、0 失败、1 跳过，约 43s）**，其中媒体新增 15 项；工作流 5（QA，`CARGO_TARGET_DIR=D:\gpui-target-qa`）`nsh test` **129 项全部通过（0 失败），全量连续 5 次 129/129、0 条 nsh debug 告警**，`nsh check` 通过，新增 3 项回归测试（外观切换重绘调色板、AI 设置页回显持久化配置、歌词当前行派生只在行索引变化时重建行）；基线（修复前）126 项通过但刷出 109 条 effect/render 写信号告警（`syncRuntimeTheme` 84、`MusicHome.loadHome`/effect 24、`AiSettings` 渲染写 1），详见 `docs/nsh-rewrite/qa-report.md`。此前集成工程 `nsh test` **126 项全部通过（0 失败，约 1m13s）**。覆盖：

- 页面/流程：`App.test.tsx`、`Themes.test.tsx`、`Content.test.tsx`、`AiFlow.test.tsx`、`PluginsPage.test.tsx`（启动/导航/播放器/主题/插件/外观/宽屏布局、主题仓库与导入导出、内容与音乐宿主、AI/转写/学习流程、插件页迁移与 QuickJS 插件启用/重启恢复）。
- 领域逻辑：`Theme.test.ts`、`src/ai/ai.test.ts`、`src/study/study.test.ts`、`src/transcript/transcript.test.ts`、`src/content/radio.test.ts`、`src/content/podcast.test.ts`、`src/plugins/core.test.ts`、`packaging.test.ts`、`platform.test.ts`、`src/platform/android.test.ts`。
- 媒体：`src/media/media.test.ts`（15 项：PCM16 波形/静音/响度增益、原生 WAV 分析与 44.1k 立体声→16k 单声道重采样、真实 MP4/WAV 探测、ffmpeg 抽帧或明确 `ffmpeg_unavailable`、SRT 解析、ASR 可注入后端的成功/失败/忙/取消/无模型、原生引擎检测）；Rust 扩展 `cargo test --manifest-path nsh/ext/myt-core/Cargo.toml --offline` 24 项通过（媒体 11 项；`live_transcribe_file` 默认 ignore，已用真实 faster-whisper 手动跑通）。
- 原生：`src/core-native.test.ts` 真实调用 `myt-core` nshm 的 Hash/Text/Format/Lyrics/Color/Radio/RadioEdit/Theme/Plugin；`src/plugins/quickjs-native.test.ts` 验证真实 QuickJS 引擎、本地 zip 插件执行 `media.home.search` / `sources.getStream`、权限撤销拒绝、超时与坏插件错误隔离。
- Android 宿主 Kotlin JVM 单测：`HostLyricRulesTest` 等（`nsh/android-host/build.ps1 -Tests`）。
- 桌面工作流补充：`Desktop.test.tsx`（更新面板降级/检查/下载/退出时安装/重启未退出报错/错误重试/打开发布页、菜单·托盘·快捷键表、`GlobalShortcut.register` 绑定、Ctrl+Alt+M/E/H 实际效果、悬浮字幕窗开关）、`src/desktopUpdate.test.ts`（更新状态文案、字节/百分比、错误分类）、`src/desktopNative.test.ts`（字幕取行与摘录边界、SMTC 元数据/状态、WorkerW 与 SMTC 原生桥契约的 no-op 与桥接行为）。

桌面工作流 2 在独立 worktree（`D:\gpui-worktrees\desktop2`，`CARGO_TARGET_DIR=D:\gpui-target-desktop2`）复跑：`nsh check` 无类型错误；`nsh test` **142 项全部通过（0 失败，约 49s）**，即原 126 项 + 桌面新增 16 项。

## 7. 全端打包

完整前置依赖、环境变量、签名/公证、产物清单与校验、以及平台适配 API 缺口见 **`docs/nsh-rewrite/packaging.md`**（工作流 6 维护）。统一入口是跨平台脚本 `scripts/nsh-package.ps1`（pwsh 7，Windows/Linux/macOS 通用），CI 为 `.github/workflows/nsh-check.yml` 与 `.github/workflows/nsh-package.yml`。

前置摘要：nsh CLI 0.12.0；Rust 1.100.1；Windows 安装器由 nsh 0.12.0 生成 `.iss` 后编译（缺失时脚本查找 Inno Setup 6 的 `ISCC.exe`，都没有则明确跳过安装器）；Android 需要 JDK 21、Android SDK（platform/build-tools 36）、NDK 28.2.13676358、Rust 目标 `aarch64-linux-android` / `armv7-linux-androideabi` / `x86_64-linux-android`、`libclang`；Web 需要 `wasm32-unknown-unknown` + `clang`/`wasm-ld`（`CC_wasm32_unknown_unknown`/`AR_wasm32_unknown_unknown`）；Linux 需要 GTK 4.14+ 开发库（`libgtk-4-dev` 等）；macOS/iOS 需要 macOS + Xcode + Rust。

```powershell
cd D:\gpui-worktrees\platforms
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
$env:CARGO_TARGET_DIR = 'D:\gpui-target-platforms'

# 统一入口（推荐；自动校验产物、写 package-info.json 与 SHA256SUMS.txt、记录跳过的签名）
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target android   # ubuntu runner（推荐）或本机按下方 ASCII RUSTC 环境
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target web
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target linux     # 仅 Linux 宿主
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target macos     # 仅 macOS 宿主
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target ios,ios-simulator   # 仅 macOS 宿主
```

签名 secrets 全部可选（Android keystore、Apple 证书/描述文件/公证、Windows 证书）；缺失时脚本明确写 `[skip]` 与 `package-info.json.skipped` 并只降级构建（Android debug key、macOS ad-hoc、iOS 真机 unsigned `.app`、Windows 未签名），不会失败或伪造签名包。

本机 Windows Android 交叉编译历史环境（脚本在同一 shell 下可直接复用；CI 用 ubuntu-latest 避开第 4 条问题）：

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
$env:ANDROID_HOME='D:\Android\Sdk'; $env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:ANDROID_NDK_HOME='D:\JDK\ndk\28.2.13676358'; $env:ANDROID_NDK_ROOT=$env:ANDROID_NDK_HOME
$env:LIBCLANG_PATH='<libclang.dll 所在目录>'
$env:RUSTC='D:\rusttc\1.100.1-x86_64-pc-windows-msvc\bin\rustc.exe'   # 本机用户名含中文，NDK lld 无法打开非 ASCII sysroot 路径
```

本机 Android 打包额外踩坑记录：

1. nsh 默认向 `ANDROID_HOME/ndk` 找 NDK，本机 NDK 在 `D:\JDK\ndk\28.2.13676358`，需显式设 `ANDROID_NDK_HOME`/`ANDROID_NDK_ROOT`。
2. `mt-core` 依赖 rquickjs，Android 交叉编译需要 Rust Android targets；用 `rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android` 安装。
3. rquickjs 的 bindgen 需要 `libclang.dll`：本机通过 `pip install libclang` 获得并设 `LIBCLANG_PATH`。
4. 用户名含中文导致 `ld.lld` 无法打开 `C:\Users\游梦\.rustup\...` 下的 std rlib；把工具链复制到纯 ASCII 路径 `D:\rusttc\...` 并用 `RUSTC` 指向该 `rustc.exe`。
5. 首次构建会编译 nsh Android runner 与 mt-core（含 quickjs），耗时较长；`dist/` 已 gitignore。

产物位置（本地构建与 GitHub Actions `nsh-package` run `53155718225` 最终产物；CI 产物需从该 run 的 artifact 下载）：

| 平台 | 路径 / Artifact | 说明 |
| --- | --- | --- |
| Windows | 本地 `nsh/dist/windows/`；CI artifact `MyTranscript-windows`（70,164,166 B）；Release `v0.1.3` 的 `MyTranscript-0.1.3-windows-x86_64-setup.exe`（14,663,677 B）与 `-windows-x86_64.zip`（18,311,551 B） | Inno Setup 安装器 + 免安装便携版/更新归档；无证书 secrets → 未签名（`signing=unsigned`），nsh 0.12.0 自动编译安装器 |
| Android | CI artifact `MyTranscript-android`（180,517,237 B，含多 ABI APK） | arm64-v8a + armeabi-v7a + x86_64；无 keystore secrets 时 debug key 签名（`signing=debug-key`）；真机验收待设备就绪后用 `scripts/verify-android-emulator.ps1` |
| Web | 本地 `nsh/dist/web/MyTranscript/`（CI artifact 已覆盖 `dist/web`）；CI artifact `MyTranscript-web`（11,852,572 B，`totalBytes=17,279,816`） | CI 与本地 NDK clang 均可构建；已用 Chromium 完成首页/插件页烟测。部署需 CSP `script-src 'self' 'wasm-unsafe-eval'`、`img-src 'self' blob: data:` |
| Linux | CI artifact `MyTranscript-linux`（51,374,679 B，含 `MyTranscript/` 与 `*.tar.gz`） | Ubuntu runner（GTK 4.14）构建成功；本机 Windows 无 GTK 宿主不重复构建 |
| macOS | CI artifact `MyTranscript-macos`（90,541,153 B，含 `MyTranscript.app` 与更新归档） | `macos-latest` 构建成功；无 Developer ID secrets → `--sign -` ad-hoc，不公证 |
| iOS | CI artifact `MyTranscript-ios`（13,747,039 B，unsigned `.app`）与 `MyTranscript-ios-simulator`（13,796,170 B，模拟器 `.app`） | 均已成功；真机签名需 Apple 证书 + `com.myt.cover.nsh` 的 Provisioning Profile，缺少时只产出 unsigned `.app` 并记录 skip；设备包图标使用 `nsh/assets/icon-ios.svg`（不透明） |
| Android 宿主库 | `nsh/android-host/prebuilt/nsh-android-host.aar`、`kotlin-stdlib.jar` | 改动 Kotlin 后用 `pwsh -File nsh/android-host/build.ps1 -Tests` 重新导出 |

平台适配层（工作流 6）：`nsh/src/platform/adaptation.ts` 集中各 OS 能力矩阵（菜单/托盘/文件对话框/媒体会话/后台播放/通知/深链/安全区）、OS 字体栈与通知权限计划；`runtime.ts` 排版按 OS 选 CJK 回退栈；`App.tsx` 在所有平台（不再只限 Android 宿主）经 `useAppLinkBridge()` 路由 `myt://`，并按平台请求通知权限；`nsh.json` 声明 `schemes:["myt"]` 与 `ios.infoPlist.UIBackgroundModes:["audio"]`。API 缺口与未验证项见 `docs/nsh-rewrite/packaging.md` 第 8 节（Linux 应用菜单栏不可见、移动端/Web 无保存对话框、iOS 后台播放与 AVAudioSession 需真机验收等）。

## 8. 已知限制与后续路线

1. **QuickJS 脚本执行**：桌面端（Windows / macOS / Linux）、Android、iOS 与 Web（wasm32）均已由 `myt-core` 原生 QuickJS + `src/plugins/quickjs.ts` 真正执行 QuickJS 清单插件，支持本地导入 zip / 洛雪 `.js`、启用、`media.home` 与 `sources.getStream` 调用、权限撤销与重启恢复；Web 站点已用 NDK clang 构建并通过 Chromium 首页/插件管理烟测（`已启用 2 · 声明式 2 · QuickJS 1`），iOS 模拟器与设备包均已由 macOS CI runner 构建成功。真实第三方洛雪脚本的网络请求与宿主桥（`fetch` / 账号登录）仍待按需补齐。
2. **AI/网络外部依赖**：LLM/翻译/词典/问答需要运行时网络与用户 Key，测试只注入假传输；真实网络在 nsh 各平台的可用性需真机验证。
3. **ASR 与音视频解码**：Windows 端已迁入 `src/media`（见 3.8）：symphonia 音频分析与 16k 采样、容器探测、ffmpeg 抽帧、faster-whisper 后台转写与 SRT 字幕，并已对真实语音 WAV 跑通转写；Android 端由 `nsh/android-host` 的 `HostMedia.kt`（MediaExtractor/MediaMetadataRetriever/MediaCodec，支持 probe/frame/analyze/wav16k）与 `HostAsr.kt`（优先 Vosk 反射模型 `files/vosk/model`，否则 API 33+ 系统/离线 SpeechRecognizer；缺少引擎时如实返回 `engine_unavailable`）提供原生桥，经 `src/media/android.ts` 的 `myt.android.media.*` / `myt.android.asr.*` 命令接入。剩余：Web 已能打包 wasm 运行时（含 QuickJS），但浏览器无子进程/本地解码器，播放器页尚未接 PCM tap 波形与视频预览 UI；base64/文件输入上限 320 MB，ASR 同时仅 1 个作业。
4. **桌面高级特性**：悬浮字幕窗已用 `nsh/desktop` 的 overlay 窗口真实实现；Ctrl+Alt+M/E/H 已补齐并接到摘录/字幕/窗口逻辑；SMTC 的 title/artist 与 play/pause/stop 经 nsh MediaSession 生效，时间轴/封面/上下首仍缺 nsh API；桌面壁纸 WorkerW 因 nsh 0.12 无窗口句柄/嵌入接口只建立 `src/desktopNative.ts` 契约适配器（无桥明确 no-op，不声称已实现），缺口与后续接入点见 3.1.1。自动更新已接入 nsh updater 并在「关于 → 软件更新」、帮助与托盘提供入口；`release.yml` 已成功发布 `v0.1.3` 的 Windows 更新归档与 unsigned `latest.json`（`notes.md` 随 Release 发布；因未配置 `NSH_UPDATE_SIGN_KEY_BASE64` 且 `nsh.json` 无 `updater.publicKey`，清单未签名，正式启用签名更新前需按 `docs/auto-update.md` 补 key）。
5. **分享卡片与回顾**：分享卡片已支持 1080 SVG/文本导出与 PNG 入口（PNG 仍依赖平台画布/导出边界提示）；年度回顾已接入真实收听历史聚合，无真实记录时才显示明确标注的示例。
6. **AI 学习能力**：跨集问答资料库、智能规则、说话人重命名、知识库导出与字幕导入已接入 UI 与持久化；外部 LLM/翻译/词典/问答仍需运行时网络与用户 Key，真实网络与各平台权限需真机验证。
7. **宿主验证**：Android 真机（HyperOS 焦点通知/AOD 歌词、后台保活、小组件、返回手势、边到边）、Windows 安装器安装后运行、Web 真实音频播放、iOS 真机 `myt://` 深链/后台音频/通知权限需回归验收；本轮已完成 headless 测试、Web 桌面 Chromium 首页/「我的」/插件页烟测、任务栏/Windows 打包与 v0.1.3 Release 发布；Android 因本机无在线设备/AVD，已提供 `scripts/verify-android-emulator.ps1` 待设备就绪后执行。各平台适配能力与 nsh 0.12 API 缺口见 `docs/nsh-rewrite/packaging.md` 第 8 节。
8. **Linux/macOS/iOS**：`scripts/nsh-package.ps1` 与 `.github/workflows/nsh-package.yml` 已由 CI 实际执行成功（run `53155718225`，六端全部 success，含 Linux、macOS、iOS 模拟器与 unsigned iOS 设备 `.app`）；本机为 Windows，未在本地重复这些目标构建。已知缺口：Linux GTK 不显示 nsh 应用菜单栏、移动端/Web 无保存对话框、iOS 后台播放依赖 `UIBackgroundModes=audio` 并需真机签名验收。
9. **性能/警告（第二轮 QA 已处理）**：`syncRuntimeTheme` 不再由 App effect 调用，改由状态变更入口/启动恢复后事件写入；`MusicHome.providerSlot` 改为 `computed`，`loadHome` 通过 `queueMicrotask` 在 effect 之外调度并带取消保护；`AiSettings` 不再在渲染中写草稿信号；`LyricsView` 只派生当前行索引并下沉到 `LyricRow` 逐行订阅，`TranscriptView` 同理；`PlayerScreen`/`Controls`/`MiniPlayer`/`ContinueCard`/`StationRow`/`LiveStatus`/`ErrorBlock` 改读 `playbackActive/playbackStatus/playbackBuffering/playbackError` 窄选择器，不再随进度 tick 整页/整列表重建。全量测试 0 告警。仍保留的每 tick 订阅：`SeekBar`（需要进度）、桌面 `DesktopHost` 任务栏进度 effect、`ShareCard` 页面渲染读取当前时间、原生 Android 宿主桥的位置同步（均属预期）。headless 假播放器不产生周期 progress 事件，`workCounts` 回归只能用同句/跨句 seek 模拟 tick，真机高刷下的帧率/耗电仍需真机冒烟复核。

## 9. 迁移经验

- 输入框保持稳定外层，否则响应式重建会丢焦点/丢字。
- `Switch`/`Slider` 显式尺寸，headless 测试要断言 `accessibility()` 与 `press()`。
- 共享文件（`App.tsx`、`store.ts`、`nsh.json`）是并行工作流的主要冲突点；集成时按语义合并：屏幕路由/导入取并集、`ScreenId` 取并集、`nsh.json` 合并依赖+能力+单实例、`store.ts` 保留全部导入与持久化键。
- 持久化键升级要保留旧键读取路径并在迁移后写回；主题测试曾硬编码 v1 键，集成统一到 `STATE_KEY` v2。
- Android 交叉编译在 Windows 中文用户名下要注意 NDK/lld 的 ASCII 路径限制。
