# MyTranscript → nsh 全量迁移说明

本文记录 MyTranscript 从「Android Kotlin/Compose + Windows Rust/GPUI 两套 UI」迁移到 [nsh](https://nsh.dev)（Rust 运行时 + TSX 界面）的最终架构、能力矩阵、数据迁移、全端打包方式与未完成边界。上一版“纯 TSX 子集”说明已由本文替换。

## 1. 结果摘要

- **一份界面代码**：Windows、Android、Web 共用 `nsh/App.tsx` 与 `nsh/src/**`（TSX + TypeScript），不再维护 Kotlin Compose 与 GPUI 两套 UI。
- **Rust 核心复用**：`nsh/ext/myt-core` 通过 nsh 原生模块（nshm）包装原 `crates/mt-core`，已接入 Hash/Text/Format/Lyrics/Color/Radio/RadioEdit/Theme/Plugin 模块，类型声明由 `nsh check` 生成到 `nsh/.nsh/types/myt-core.d.ts`。
- **Android 原生宿主**：`nsh/android-host/` 提供 Kotlin 宿主库（AAR）+ TS 适配层 `src/platform/android.ts`，接入前台服务、MediaSession/通知播控、桌面小组件、锁屏/灵动岛/AOD 歌词桥接、深链、通知权限、文件选择与分享。
- **桌面壳**：`src/desktop.ts` 接入原生应用菜单、托盘、全局快捷键、窗口标题、任务栏进度与单实例。
- **业务能力**：电台目录与同步、播客 RSS/OPML、音乐首页与 provider 契约、播放队列/倍速/定时关闭、主题 schema v2 与在线样式仓库、插件平台（本地导入/权限/签名/声明式运行时）、AI/转写/学习工具全部在 nsh 端有对应模块与页面。
- **全端产物**：Windows 安装器/便携包、Android APK、Web 静态站点均可由 `nsh package` 构建；Linux/macOS/iOS 目标 nsh CLI 支持但本轮未产出。
- **并行方式**：本轮按 `docs/nsh-rewrite/PLAN.md` 拆成 core/plugins/content/ai/themes/android 六个独立 worktree 工作流并行开发，最终在 `nsh/integration` 汇总并解决共享文件冲突。

## 2. 工程结构

```
nsh/
├── nsh.json                      # 名称/ID/版本 0.1.1 (2)、单实例、myt-core 依赖、平台能力、Android 宿主 AAR
├── nsh.lock                      # myt-core 依赖锁文件
├── App.tsx                       # 根组件：启动、桌面/安卓宿主桥、主题同步、Sidebar/BottomTabs/MiniPlayer/Toast
├── assets/                       # 图标与内置试听「夜航」
├── ext/myt-core/                 # Rust nshm 扩展：包装 crates/mt-core
│   └── src/{lib,color,plugin,radio,radio_edit,theme}.rs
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

- 原生应用菜单：文件（隐藏到后台/关闭/退出）、播放（播放暂停/上一首/下一首/快退 15s/快进 30s/停止）、视图（各页面）、帮助。
- 托盘图标与动态 tooltip；主窗口显示/隐藏/聚焦。
- 全局快捷键：`mod+alt+W` 显示隐藏、`mod+alt+Space` 播放暂停、`mod+alt+←/→` 上/下一首、`mod+alt+shift+←/→` 后退 15s / 前进 30s；快捷键注册状态在「关于」页展示。
- 窗口标题跟随当前曲目/电台，任务栏进度跟随播放进度；`nsh.json` 开启 `singleInstance`。
- 非桌面目标全部 API 走 `isAvailable=false` 降级，不污染 Web/Android 包。

### 3.2 Rust 核心（`ext/myt-core`）

- 真实调用原 `mt-core`，不是 TS 重写占位；当前暴露 Hash/Text/Format/Lyrics 以及 Color/Radio/RadioEdit/Theme/Plugin 模块。
- `nsh check` 检查并构建 Rust crate，生成 TS 类型声明；`nsh test src/core-native.test.ts` 验证基础调用与新增模块。
- 注意：Rust 扩展当前是“可调用的核心能力库”，尚未把原 Android JNI/GPUI 的所有音频解码、ASR、下载、FLAC/转码路径全部搬进 TS 主流程。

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
- 运行时：声明式插件由宿主直接执行（首页插槽 + 声明式音源抓取）；`PluginRuntime` 抽象预留原生 QuickJS 接入点 `registerQuickJsRuntime`；TS 侧 QuickJS 当前为降级实现（`available=false`），启用返回“需 QuickJS 运行时”。宿主桥已注册实现的 provider/source 可按契约调用（`media.home`、`sources.getStream`，仅 HTTPS）。
- 页面：插件列表、状态/权限标签/签名状态/错误、导入、权限确认面板（`plugin-auth-dialog-*`）、移除确认面板（`plugin-remove-dialog-*`）、空态；测试覆盖迁移与交互。

### 3.6 AI / 转写 / 学习（`src/ai`、`src/transcript`、`src/study` 与 6 个页面）

完整能力矩阵见 `docs/nsh-rewrite/workstream-ai-capabilities.md`。摘要：

- AI：7 个服务商/OpenAI·Claude·Gemini 协议、仅 HTTPS/本机 loopback 的 URL 策略、单集与跨集问答检索、概览、思维导图、广告扫描、学习 AI 解析、智能规则；设置页配置模型/Key；无 Key 时明确空态不伪造回答。
- 转写：JSON/VTT 解析、双语合并、时间轴、说话人、翻译 4 引擎与缓存、词典、SRT/VTT/纯文本/Word(docx)/ZIP 导出、Markdown/Obsidian 知识库构建、1080 分享卡片 SVG 与保存；入口为播放器转写页与 `Transcript` 页，导入走剪贴板字幕。
- 学习：生词 SRS 阶梯/到期队列/统计/CSV、练习判分、摘录定位与 Markdown 分组、年度回顾；存储键 `mt.nsh.*`（AI 配置/缓存/问答/历史、study、excerpts、transcript、yearReview）。
- 页面：`Ai`、`AiSettings`、`Transcript`、`Study`、`YearEnd`、`ShareCard`；入口在「我的」与播放器。

### 3.7 Android 原生宿主（`android-host/`、`src/platform/android.ts`）

详见 `nsh/android-host/README.md`。摘要：

- Kotlin 库 `com.myt.nshhost`（compileSdk 36、minSdk 26），连同 `kotlin-stdlib.jar` 由 `nsh.json` 的 `android.libraries` 合入 APK；资源动态 `getIdentifier` 取，不生成 R 类。
- 组件：`HostInitProvider`、`HostFileProvider`、`PlaybackService`（前台服务 + MediaSession + 耳机键 + noisy 暂停）、`TransportReceiver`、`PlaybackWidgetProvider`（桌面小组件）、`DeepLinkActivity`（`myt://`）、`HostPermissionActivity`、`HostPickerActivity`。
- 歌词桥接：`LyricsPublisher` + `HostLyricRules` 支持 HyperOS 焦点通知协议（legacy / focus_v3 探测）及兼容降级；状态接口返回能力与 limitations。
- TS 桥：`App.tsx` 中 `useAndroidHostBridge()` 同步播放会话与歌词、监听 transport/深链、首次播放请求通知权限；`store.ts` 在原生宿主激活时让出 `MediaSession` 所有权，避免与原生会话冲突；非安卓目标无害回退。
- 原生侧 JVM 单测（`HostLyricRulesTest` 等）已由 Android 工作流跑通；真机手感仍需回归。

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
4. 高频播放进度只让叶子组件（`SeekBar`、`LyricsView`、`Controls` 等）订阅，`PlayerScreen` 本身不读 `playback()`，避免整页重建复位 Scroll/封面动画。
5. `nsh/base` 的 `Switch`/`Slider` 无默认尺寸，必须显式给宽高并验证无障碍树与点击区域。
6. 在 effect 里写信号会产生 debug 警告（如 `syncRuntimeTheme`、`MusicHome.loadHome`），新增代码优先用 `computed` 或在事件回调中写入。

## 6. 测试与验证

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
Set-Location D:\gpui-probe\nsh
nsh check
nsh test                 # 全量 headless 测试
```

2027-01-01 集成工程执行 `nsh test`：**126 项全部通过（0 失败，约 1m13s）**。覆盖：

- 页面/流程：`App.test.tsx`、`Themes.test.tsx`、`Content.test.tsx`、`AiFlow.test.tsx`、`PluginsPage.test.tsx`（启动/导航/播放器/主题/插件/外观/宽屏布局、主题仓库与导入导出、内容与音乐宿主、AI/转写/学习流程、插件页迁移）。
- 领域逻辑：`Theme.test.ts`、`src/ai/ai.test.ts`、`src/study/study.test.ts`、`src/transcript/transcript.test.ts`、`src/content/radio.test.ts`、`src/content/podcast.test.ts`、`src/plugins/core.test.ts`、`packaging.test.ts`、`platform.test.ts`、`src/platform/android.test.ts`。
- 原生：`src/core-native.test.ts` 真实调用 `myt-core` nshm 的 Hash/Text/Format/Lyrics/Color/Radio/RadioEdit/Theme/Plugin。
- Android 宿主 Kotlin JVM 单测：`HostLyricRulesTest` 等（`nsh/android-host/build.ps1 -Tests`）。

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

产物位置（集成构建；本轮工作流 6 重新实测 Windows，其余为上一轮集成结果）：

| 平台 | 路径 | 说明 |
| --- | --- | --- |
| Windows | `nsh/dist/windows/MyTranscript-setup.exe`（11.47 MB，2027-01-01 重实测）、`MyTranscript.zip`（14.08 MB）、`MyTranscript/MyTranscript.exe`（31.62 MB）、`MyTranscript.iss`、`package-info.json`、`SHA256SUMS.txt` | Inno Setup 安装器 + 免安装便携版；本机无证书 secrets → 未签名（`signing=unsigned`），nsh 0.12.0 自动编译安装器 |
| Android | `nsh/dist/android/MyTranscript.apk`（约 42.0 MB） | arm64-v8a + armeabi-v7a + x86_64；无 keystore secrets 时 debug key 签名（`signing=debug-key`） |
| Web | `nsh/dist/web/MyTranscript/`（约 6.8 MB）与 `MyTranscript-web.zip`（约 8.6 MB） | 已构建；静态服务器/CDN 部署。含 Rust 扩展时 wasm 侧 C 代码需 PATH 中有 clang 与 `wasm-ld`，并设 `CC_wasm32_unknown_unknown`/`AR_wasm32_unknown_unknown`；CSP 需允许 `script-src 'self' 'wasm-unsafe-eval'`、`img-src 'self' blob: data:` |
| Linux | `nsh/dist/linux/MyTranscript/` + `MyTranscript-linux-x86_64.tar.gz` | **本机未产出**：需 Linux runner（GTK 4.14+），由 `nsh-package.yml` 的 `linux` job 构建 |
| macOS | `nsh/dist/macos/MyTranscript.app`（+ 更新归档） | **本机未产出**：需 macOS runner；无 Developer ID secrets 时 `--sign -` ad-hoc 且不公证 |
| iOS | `nsh/dist/ios/MyTranscript.ipa`（签名）或 unsigned `.app`；`nsh/dist/ios-simulator/*.app` | **本机未产出**：需 macOS runner；真机签名需 Apple 证书 + `com.myt.cover.nsh` 的 Provisioning Profile，缺少时只产出 unsigned `.app` 并记录 skip |
| Android 宿主库 | `nsh/android-host/prebuilt/nsh-android-host.aar`、`kotlin-stdlib.jar` | 改动 Kotlin 后用 `pwsh -File nsh/android-host/build.ps1 -Tests` 重新导出 |

平台适配层（工作流 6）：`nsh/src/platform/adaptation.ts` 集中各 OS 能力矩阵（菜单/托盘/文件对话框/媒体会话/后台播放/通知/深链/安全区）、OS 字体栈与通知权限计划；`runtime.ts` 排版按 OS 选 CJK 回退栈；`App.tsx` 在所有平台（不再只限 Android 宿主）经 `useAppLinkBridge()` 路由 `myt://`，并按平台请求通知权限；`nsh.json` 声明 `schemes:["myt"]` 与 `ios.infoPlist.UIBackgroundModes:["audio"]`。API 缺口与未验证项见 `docs/nsh-rewrite/packaging.md` 第 8 节（Linux 应用菜单栏不可见、移动端/Web 无保存对话框、iOS 后台播放与 AVAudioSession 需真机验收等）。

## 8. 已知限制与后续路线

1. **QuickJS 脚本执行**：TS 侧 `QuickJsFallbackRuntime` 不可用；洛雪/QuickJS 插件可导入、校验、授权、管理，但真正执行脚本需通过 `registerQuickJsRuntime` 接入原生 QuickJS 运行时（`mt-core` 已带 rquickjs，可做 nshm 桥）。声明式插件与宿主桥注册的 provider/source 已可用。
2. **AI/网络外部依赖**：LLM/翻译/词典/问答需要运行时网络与用户 Key，测试只注入假传输；真实网络在 nsh 各平台的可用性需真机验证。
3. **ASR 与音视频解码**：原 `src/asr.rs`、`audiograph.rs`、`video.rs` 等本地解码/语音识别路径未迁；转写目前通过剪贴板字幕与示例数据工作。
4. **桌面高级特性**：原浮窗字幕、桌面壁纸 WorkerW、Ctrl+Alt+M/E/H 等依赖未全部接入（系统媒体控件已走 `MediaSession`：Windows SMTC / macOS Now Playing / Linux MPRIS）；Windows 自动更新沿用旧 GitHub Release 流程，尚未接 nsh updater 签名清单。
5. **分享卡片**：仅 SVG/文本与文件保存，未做 PNG 光栅化；年度回顾当前显示明确标注的示例数据，真实收听历史需接入主流程聚合。
6. **AI 纯逻辑未接 UI**：跨集问答资料库、智能规则、广告自动跳过、说话人重命名、知识库导出规则已实现并有单测，但缺对应真实数据源/界面。
7. **宿主验证**：Android 真机（HyperOS 焦点通知/AOD 歌词、后台保活、小组件、返回手势、边到边）、Windows 安装器安装后运行、Web 真实浏览器 wasm 音频、iOS 真机 `myt://` 深链/后台音频/通知权限需回归验收；本轮以 headless 测试、桌面短启动与 Windows 打包成功为准。各平台适配能力与 nsh 0.12 API 缺口见 `docs/nsh-rewrite/packaging.md` 第 8 节。
8. **Linux/macOS/iOS**：nsh CLI 支持对应 target，`scripts/nsh-package.ps1` 与 `.github/workflows/nsh-package.yml` 已提供各 target 的构建/签名/校验路径；本机为 Windows，尚未在这些平台实际产出安装包，需对应 GitHub runner 执行并验收。已知缺口：Linux GTK 不显示 nsh 应用菜单栏、移动端/Web 无保存对话框、iOS 后台播放依赖 `UIBackgroundModes=audio` 并需真机验证。
9. **性能/警告**：`syncRuntimeTheme` 与 `MusicHome.loadHome` 在 effect 内写信号会在 debug 构建产生 nsh 警告，建议后续改为 `computed`/事件写入；`LyricsView` 仍随 250ms tick 重算当前行。

## 9. 迁移经验

- 输入框保持稳定外层，否则响应式重建会丢焦点/丢字。
- `Switch`/`Slider` 显式尺寸，headless 测试要断言 `accessibility()` 与 `press()`。
- 共享文件（`App.tsx`、`store.ts`、`nsh.json`）是并行工作流的主要冲突点；集成时按语义合并：屏幕路由/导入取并集、`ScreenId` 取并集、`nsh.json` 合并依赖+能力+单实例、`store.ts` 保留全部导入与持久化键。
- 持久化键升级要保留旧键读取路径并在迁移后写回；主题测试曾硬编码 v1 键，集成统一到 `STATE_KEY` v2。
- Android 交叉编译在 Windows 中文用户名下要注意 NDK/lld 的 ASCII 路径限制。
